package com.padmakar.phonesehield.core.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.Rect
import android.media.ExifInterface
import android.media.FaceDetector
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.padmakar.phonesehield.core.notification.PhoneShieldNotificationManager
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

@Singleton
class AndroidUnlockAlertNotifier @Inject constructor(
    private val notificationManager: PhoneShieldNotificationManager,
) : UnlockAlertNotifier {
    override fun notifyStrangerUnlock(title: String, body: String) {
        notificationManager.postSecurityAlert(
            title = title,
            body = body,
        )
    }
}

@Singleton
class AndroidOwnerFaceRecognizer @Inject constructor() : OwnerFaceVerifier {

    private val mlKitDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.15f)
            .build()
        FaceDetection.getClient(options)
    }

    override suspend fun verifyCapturedPhoto(
        filePath: String,
        templates: List<OwnerFaceTemplate>,
        threshold: Float,
    ): OwnerVerificationOutcome = withContext(Dispatchers.Default) {
        if (templates.isEmpty()) return@withContext OwnerVerificationOutcome.NoProfileEnrolled

        val oriented = decodeOrientedArgbBitmap(filePath)
            ?: return@withContext OwnerVerificationOutcome.NoClearFaceDetected

        try {
            val mlFaces = detectMlKitFaces(oriented)
            if (mlFaces != null) {
                if (mlFaces.isEmpty()) {
                    return@withContext OwnerVerificationOutcome.NoClearFaceDetected
                }
                val primaryFace = mlFaces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                    ?: mlFaces.first()
                val features = extractMlKitProbeFeatures(oriented, primaryFace)
                    ?: return@withContext OwnerVerificationOutcome.NoClearFaceDetected

                return@withContext FaceSignatureMatcher.matchFeaturesAgainstTemplates(
                    probe = features,
                    templates = templates,
                    facesDetected = mlFaces.size,
                    threshold = threshold,
                )
            }

            // Defensive fallback to Android framework FaceDetector if ML Kit runtime is unavailable
            val fallbackFeatures = extractLegacyFallbackProbe(oriented)
                ?: return@withContext OwnerVerificationOutcome.NoClearFaceDetected
            FaceSignatureMatcher.matchFeaturesAgainstTemplates(
                probe = fallbackFeatures.first,
                templates = templates,
                facesDetected = fallbackFeatures.second,
                threshold = threshold,
            )
        } finally {
            oriented.recycle()
        }
    }

    override suspend fun extractFaceTemplate(
        filePath: String,
        label: String,
        nowMillis: Long,
    ): OwnerFaceExtractionResult = withContext(Dispatchers.Default) {
        val oriented = decodeOrientedArgbBitmap(filePath)
            ?: return@withContext OwnerFaceExtractionResult.Error("Unable to read front-camera image file.")

        try {
            val mlFaces = detectMlKitFaces(oriented)
            if (mlFaces != null) {
                if (mlFaces.isEmpty()) {
                    return@withContext OwnerFaceExtractionResult.NoFaceDetected
                }
                if (mlFaces.size > 1) {
                    return@withContext OwnerFaceExtractionResult.MultipleFacesDetected(mlFaces.size)
                }

                val face = mlFaces.first()
                val features = extractMlKitProbeFeatures(oriented, face)
                    ?: return@withContext OwnerFaceExtractionResult.NoFaceDetected

                val (lumaVector, edgeVector) = FaceSignatureMatcher.computeVectorsFromLumaGrid(features.lumaGrid16x16)
                val hogVector = features.hogGrid24x24
                    ?.let { FaceSignatureMatcher.computeHogDescriptor24x24(it) }
                    .orEmpty()

                return@withContext OwnerFaceExtractionResult.Success(
                    OwnerFaceTemplate(
                        id = UUID.randomUUID().toString(),
                        label = label,
                        lumaVector = lumaVector,
                        edgeVector = edgeVector,
                        hogVector = hogVector,
                        geometryVector = features.geometryVector,
                        detectorEngine = OwnerFaceTemplate.ENGINE_ML_KIT,
                        enrolledAtMillis = nowMillis,
                    )
                )
            }

            // Fallback path if ML Kit client fails in sandboxed environment
            val fallback = extractLegacyFallbackProbe(oriented)
                ?: return@withContext OwnerFaceExtractionResult.NoFaceDetected
            if (fallback.second > 1) {
                return@withContext OwnerFaceExtractionResult.MultipleFacesDetected(fallback.second)
            }
            val (lumaVector, edgeVector) = FaceSignatureMatcher.computeVectorsFromLumaGrid(fallback.first.lumaGrid16x16)
            val hogVector = fallback.first.hogGrid24x24
                ?.let { FaceSignatureMatcher.computeHogDescriptor24x24(it) }
                .orEmpty()
            OwnerFaceExtractionResult.Success(
                OwnerFaceTemplate(
                    id = UUID.randomUUID().toString(),
                    label = label,
                    lumaVector = lumaVector,
                    edgeVector = edgeVector,
                    hogVector = hogVector,
                    geometryVector = emptyList(),
                    detectorEngine = OwnerFaceTemplate.ENGINE_LEGACY,
                    enrolledAtMillis = nowMillis,
                )
            )
        } finally {
            oriented.recycle()
        }
    }

    private suspend fun detectMlKitFaces(bitmap: Bitmap): List<Face>? = runCatching {
        val image = InputImage.fromBitmap(bitmap, 0)
        suspendCancellableCoroutine<List<Face>?> { continuation ->
            mlKitDetector.process(image)
                .addOnSuccessListener { faces ->
                    if (continuation.isActive) {
                        val valid = faces.filter {
                            it.boundingBox.width() >= 24 && it.boundingBox.height() >= 24
                        }
                        continuation.resume(valid)
                    }
                }
                .addOnFailureListener {
                    if (continuation.isActive) {
                        continuation.resume(null)
                    }
                }
        }
    }.getOrNull()

    private fun extractMlKitProbeFeatures(
        bitmap: Bitmap,
        face: Face,
    ): ProbeFaceFeatures? {
        val box = face.boundingBox
        if (box.width() < 16 || box.height() < 16) return null

        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val noseBase = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val leftCheek = face.getLandmark(FaceLandmark.LEFT_CHEEK)?.position
        val rightCheek = face.getLandmark(FaceLandmark.RIGHT_CHEEK)?.position

        // Compute in-plane eye roll correction angle to align face canonically
        val rollDegrees = if (leftEye != null && rightEye != null) {
            val dx = rightEye.x - leftEye.x
            val dy = rightEye.y - leftEye.y
            val eyeAngle = atan2(dy, dx) * (180f / PI.toFloat())
            // Clamp to sensible angle in case left/right eyes are inverted across roll > 90
            if (eyeAngle in -45f..45f) -eyeAngle else -face.headEulerAngleZ
        } else {
            -face.headEulerAngleZ
        }.coerceIn(-35f, 35f)

        val cropRect = expandAndClampRect(
            box = box,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
        )
        val rawCrop = Bitmap.createBitmap(
            bitmap,
            cropRect.left,
            cropRect.top,
            cropRect.width(),
            cropRect.height(),
        )

        val alignedBitmap = if (kotlin.math.abs(rollDegrees) >= 1.5f) {
            val matrix = Matrix().apply {
                setRotate(rollDegrees, rawCrop.width / 2f, rawCrop.height / 2f)
            }
            val rotated = Bitmap.createBitmap(rawCrop, 0, 0, rawCrop.width, rawCrop.height, matrix, true)
            if (rotated !== rawCrop) rawCrop.recycle()
            // Trim slightly inward after rotation to drop black rotation borders
            val insetX = (rotated.width * 0.10f).roundToInt().coerceAtLeast(1)
            val insetY = (rotated.height * 0.10f).roundToInt().coerceAtLeast(1)
            val safeW = (rotated.width - 2 * insetX).coerceAtLeast(8)
            val safeH = (rotated.height - 2 * insetY).coerceAtLeast(8)
            val trimmed = Bitmap.createBitmap(rotated, insetX, insetY, safeW, safeH)
            if (trimmed !== rotated) rotated.recycle()
            trimmed
        } else {
            rawCrop
        }

        val patch24 = Bitmap.createScaledBitmap(
            alignedBitmap,
            FaceSignatureMatcher.HOG_GRID_SIZE,
            FaceSignatureMatcher.HOG_GRID_SIZE,
            true,
        )
        val grid16 = Bitmap.createScaledBitmap(
            alignedBitmap,
            FaceSignatureMatcher.GRID_SIZE,
            FaceSignatureMatcher.GRID_SIZE,
            true,
        )

        return try {
            val luma16 = readNormalizedLumaArray(grid16, FaceSignatureMatcher.GRID_SIZE)
            val luma24 = readNormalizedLumaArray(patch24, FaceSignatureMatcher.HOG_GRID_SIZE)
            val geometry = computeLandmarkGeometryVector(
                box = box,
                leftEye = leftEye,
                rightEye = rightEye,
                noseBase = noseBase,
                mouthLeft = mouthLeft,
                mouthRight = mouthRight,
                leftCheek = leftCheek,
                rightCheek = rightCheek,
            )
            ProbeFaceFeatures(
                lumaGrid16x16 = luma16,
                hogGrid24x24 = luma24,
                geometryVector = geometry,
                detectorEngine = OwnerFaceTemplate.ENGINE_ML_KIT,
            )
        } finally {
            if (patch24 !== alignedBitmap) patch24.recycle()
            if (grid16 !== alignedBitmap) grid16.recycle()
            alignedBitmap.recycle()
        }
    }

    private fun computeLandmarkGeometryVector(
        box: Rect,
        leftEye: PointF?,
        rightEye: PointF?,
        noseBase: PointF?,
        mouthLeft: PointF?,
        mouthRight: PointF?,
        leftCheek: PointF?,
        rightCheek: PointF?,
    ): List<Float> {
        if (leftEye == null || rightEye == null || noseBase == null) return emptyList()
        val interEye = hypot(rightEye.x - leftEye.x, rightEye.y - leftEye.y)
        if (interEye < 4f) return emptyList()

        val eyeMidX = (leftEye.x + rightEye.x) / 2f
        val eyeMidY = (leftEye.y + rightEye.y) / 2f
        val boxW = box.width().toFloat().coerceAtLeast(interEye)
        val boxH = box.height().toFloat().coerceAtLeast(interEye)

        val eyeToNose = hypot(noseBase.x - eyeMidX, noseBase.y - eyeMidY) / interEye
        val mouthMidX = if (mouthLeft != null && mouthRight != null) (mouthLeft.x + mouthRight.x) / 2f else noseBase.x
        val mouthMidY = if (mouthLeft != null && mouthRight != null) (mouthLeft.y + mouthRight.y) / 2f else (noseBase.y + 0.45f * interEye)
        val eyeToMouth = hypot(mouthMidX - eyeMidX, mouthMidY - eyeMidY) / interEye
        val noseToMouth = hypot(mouthMidX - noseBase.x, mouthMidY - noseBase.y) / interEye
        val mouthWidth = if (mouthLeft != null && mouthRight != null) {
            hypot(mouthRight.x - mouthLeft.x, mouthRight.y - mouthLeft.y) / interEye
        } else {
            0.78f
        }
        val interEyeToBoxW = interEye / boxW
        val boxAspect = boxW / boxH

        val leftDist = if (leftCheek != null) {
            hypot(leftCheek.x - noseBase.x, leftCheek.y - noseBase.y) / interEye
        } else {
            hypot(leftEye.x - noseBase.x, leftEye.y - noseBase.y) / interEye
        }
        val rightDist = if (rightCheek != null) {
            hypot(rightCheek.x - noseBase.x, rightCheek.y - noseBase.y) / interEye
        } else {
            hypot(rightEye.x - noseBase.x, rightEye.y - noseBase.y) / interEye
        }

        return listOf(
            eyeToNose.coerceIn(0f, 3f),
            eyeToMouth.coerceIn(0f, 4f),
            noseToMouth.coerceIn(0f, 3f),
            mouthWidth.coerceIn(0f, 3f),
            interEyeToBoxW.coerceIn(0f, 2f),
            boxAspect.coerceIn(0.3f, 2f),
            leftDist.coerceIn(0f, 3f),
            rightDist.coerceIn(0f, 3f),
        )
    }

    private fun expandAndClampRect(
        box: Rect,
        imageWidth: Int,
        imageHeight: Int,
    ): Rect {
        val padX = (box.width() * 0.08f).roundToInt()
        val padTop = (box.height() * 0.05f).roundToInt()
        val padBottom = (box.height() * 0.05f).roundToInt()
        val left = (box.left - padX).coerceIn(0, (imageWidth - 2).coerceAtLeast(0))
        val top = (box.top - padTop).coerceIn(0, (imageHeight - 2).coerceAtLeast(0))
        val right = (box.right + padX).coerceIn(left + 2, imageWidth)
        val bottom = (box.bottom + padBottom).coerceIn(top + 2, imageHeight)
        return Rect(left, top, right, bottom)
    }

    private fun extractLegacyFallbackProbe(argbBitmap: Bitmap): Pair<ProbeFaceFeatures, Int>? {
        val evenWidth = argbBitmap.width and 1.inv()
        if (evenWidth < 16 || argbBitmap.height < 16) return null
        val evenBitmap = if (evenWidth != argbBitmap.width) {
            Bitmap.createBitmap(argbBitmap, 0, 0, evenWidth, argbBitmap.height)
        } else {
            argbBitmap
        }
        val rgb565 = evenBitmap.copy(Bitmap.Config.RGB_565, false)
        if (evenBitmap !== argbBitmap) evenBitmap.recycle()

        return try {
            val maxFaces = 3
            val candidates = arrayOfNulls<FaceDetector.Face>(maxFaces)
            val detector = FaceDetector(rgb565.width, rgb565.height, maxFaces)
            val count = detector.findFaces(rgb565, candidates)
            val detected = candidates.take(count)
                .filterNotNull()
                .filter { it.confidence() >= 0.35f && it.eyesDistance() >= 6f }
            if (detected.isEmpty()) return null

            val face = detected.maxByOrNull { it.eyesDistance() } ?: detected.first()
            val midPoint = PointF()
            face.getMidPoint(midPoint)
            val eyeDist = face.eyesDistance()
            if (eyeDist <= 0f) return null

            val left = (midPoint.x - eyeDist * 1.15f).roundToInt().coerceIn(0, rgb565.width - 2)
            val top = (midPoint.y - eyeDist * 0.75f).roundToInt().coerceIn(0, rgb565.height - 2)
            val right = (midPoint.x + eyeDist * 1.15f).roundToInt().coerceIn(left + 2, rgb565.width)
            val bottom = (midPoint.y + eyeDist * 1.55f).roundToInt().coerceIn(top + 2, rgb565.height)

            val cropped = Bitmap.createBitmap(rgb565, left, top, right - left, bottom - top)
            val scaled16 = Bitmap.createScaledBitmap(cropped, FaceSignatureMatcher.GRID_SIZE, FaceSignatureMatcher.GRID_SIZE, true)
            val scaled24 = Bitmap.createScaledBitmap(cropped, FaceSignatureMatcher.HOG_GRID_SIZE, FaceSignatureMatcher.HOG_GRID_SIZE, true)
            try {
                val features = ProbeFaceFeatures(
                    lumaGrid16x16 = readNormalizedLumaArray(scaled16, FaceSignatureMatcher.GRID_SIZE),
                    hogGrid24x24 = readNormalizedLumaArray(scaled24, FaceSignatureMatcher.HOG_GRID_SIZE),
                    geometryVector = emptyList(),
                    detectorEngine = OwnerFaceTemplate.ENGINE_LEGACY,
                )
                features to detected.size
            } finally {
                if (scaled16 !== cropped) scaled16.recycle()
                if (scaled24 !== cropped) scaled24.recycle()
                cropped.recycle()
            }
        } finally {
            rgb565.recycle()
        }
    }

    private fun readNormalizedLumaArray(bitmap: Bitmap, side: Int): FloatArray {
        val n = side * side
        val pixels = IntArray(n)
        bitmap.getPixels(pixels, 0, side, 0, 0, side, side)
        return FloatArray(n) { idx ->
            val pixel = pixels[idx]
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }
    }

    private fun decodeOrientedArgbBitmap(filePath: String): Bitmap? {
        val file = File(filePath)
        if (!file.exists() || file.length() <= 0L) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(filePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (maxSide / sampleSize > 960) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = BitmapFactory.decodeFile(filePath, decodeOpts) ?: return null

        val orientation = runCatching {
            ExifInterface(filePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
        }

        val oriented = if (!matrix.isIdentity) {
            Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
                .also { if (it !== rawBitmap) rawBitmap.recycle() }
        } else {
            rawBitmap
        }

        if (oriented.width < 24 || oriented.height < 24) {
            oriented.recycle()
            return null
        }
        return if (oriented.config == Bitmap.Config.ARGB_8888) {
            oriented
        } else {
            oriented.copy(Bitmap.Config.ARGB_8888, false).also { oriented.recycle() }
        }
    }
}
