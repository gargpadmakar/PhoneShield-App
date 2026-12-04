package com.padmakar.phonesehield.core.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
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
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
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

                // Reject near-black / covered-lens hallucinations if face patch has almost zero contrast
                val features = extractMlKitProbeFeatures(oriented, primaryFace)
                    ?: return@withContext OwnerVerificationOutcome.NoClearFaceDetected
                if (computeIlluminationContrast(features.lumaGrid16x16) < MIN_CLEAR_FACE_CONTRAST) {
                    return@withContext OwnerVerificationOutcome.NoClearFaceDetected
                }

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
            if (computeIlluminationContrast(fallbackFeatures.first.lumaGrid16x16) < MIN_CLEAR_FACE_CONTRAST) {
                return@withContext OwnerVerificationOutcome.NoClearFaceDetected
            }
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
        stepKey: String,
        stepTitle: String,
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
                val qualityGate = FaceEnrollmentQualityGate.evaluate(
                    facesDetected = mlFaces.size,
                    faceBoxWidthPx = face.boundingBox.width(),
                    frameWidthPx = oriented.width,
                    yawDegrees = face.headEulerAngleY,
                    rollDegrees = face.headEulerAngleZ,
                    leftEyeOpenProb = face.leftEyeOpenProbability,
                    rightEyeOpenProb = face.rightEyeOpenProbability,
                )
                val acceptedQuality = when (qualityGate) {
                    is FaceEnrollmentQualityResult.Accepted -> qualityGate
                    is FaceEnrollmentQualityResult.Rejected -> {
                        return@withContext OwnerFaceExtractionResult.QualityGateFailed(qualityGate.reason)
                    }
                }

                val features = extractMlKitProbeFeatures(oriented, face)
                    ?: return@withContext OwnerFaceExtractionResult.NoFaceDetected

                val (meanLuma, contrastLuma) = computeIlluminationStats(features.lumaGrid16x16)
                if (contrastLuma < MIN_CLEAR_FACE_CONTRAST) {
                    return@withContext OwnerFaceExtractionResult.QualityGateFailed(
                        "Lighting is too dark or washed out. Move to clearer lighting and try again."
                    )
                }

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
                        qualityMetadata = FaceQualityMetadata(
                            angleStepKey = stepKey,
                            angleGuideTitle = stepTitle.ifBlank { label },
                            faceWidthRatio = acceptedQuality.faceWidthRatio,
                            yawDegrees = acceptedQuality.yawDegrees,
                            rollDegrees = acceptedQuality.rollDegrees,
                            leftEyeOpenProb = acceptedQuality.leftEyeOpenProb,
                            rightEyeOpenProb = acceptedQuality.rightEyeOpenProb,
                            illuminationMean = meanLuma,
                            illuminationContrast = contrastLuma,
                        ),
                    )
                )
            }

            // Fallback path if ML Kit client fails in sandboxed environment
            val fallback = extractLegacyFallbackProbe(oriented)
                ?: return@withContext OwnerFaceExtractionResult.NoFaceDetected
            if (fallback.second > 1) {
                return@withContext OwnerFaceExtractionResult.MultipleFacesDetected(fallback.second)
            }
            val (meanLuma, contrastLuma) = computeIlluminationStats(fallback.first.lumaGrid16x16)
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
                    qualityMetadata = FaceQualityMetadata(
                        angleStepKey = stepKey,
                        angleGuideTitle = stepTitle.ifBlank { label },
                        faceWidthRatio = fallback.third,
                        illuminationMean = meanLuma,
                        illuminationContrast = contrastLuma,
                    ),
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
        if (box.width() < 24 || box.height() < 24) return null

        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val noseBase = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val leftCheek = face.getLandmark(FaceLandmark.LEFT_CHEEK)?.position
        val rightCheek = face.getLandmark(FaceLandmark.RIGHT_CHEEK)?.position

        // True affine eye-center alignment to canonical 96x96 face crop when eye landmarks exist
        val aligned96 = if (leftEye != null && rightEye != null &&
            hypot(rightEye.x - leftEye.x, rightEye.y - leftEye.y) >= 8f
        ) {
            alignByEyeCenters(bitmap = bitmap, leftEye = leftEye, rightEye = rightEye)
        } else {
            alignByBoundingBox(bitmap = bitmap, box = box, rollDegrees = -face.headEulerAngleZ)
        } ?: return null

        return try {
            val luma96 = readNormalizedLumaArray(aligned96, ALIGNED_CROP_SIZE)
            val luma24 = areaDownsample(luma96, ALIGNED_CROP_SIZE, FaceSignatureMatcher.HOG_GRID_SIZE)
            val luma16 = areaDownsample(luma96, ALIGNED_CROP_SIZE, FaceSignatureMatcher.GRID_SIZE)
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
            aligned96.recycle()
        }
    }

    /**
     * Builds a 2-point similarity affine transform (translation + isotropic scale + in-plane rotation)
     * mapping both detected eye centers to canonical coordinates in a [ALIGNED_CROP_SIZE]x[ALIGNED_CROP_SIZE] bitmap.
     */
    private fun alignByEyeCenters(
        bitmap: Bitmap,
        leftEye: PointF,
        rightEye: PointF,
    ): Bitmap? {
        // Order landmarks left-to-right in image space for deterministic alignment across mirrored/unmirrored cameras
        val viewerLeft = if (leftEye.x <= rightEye.x) leftEye else rightEye
        val viewerRight = if (leftEye.x <= rightEye.x) rightEye else leftEye

        val src = floatArrayOf(
            viewerLeft.x, viewerLeft.y,
            viewerRight.x, viewerRight.y,
        )
        val dst = floatArrayOf(
            TARGET_LEFT_EYE_X, TARGET_EYE_Y,
            TARGET_RIGHT_EYE_X, TARGET_EYE_Y,
        )
        val matrix = Matrix()
        if (!matrix.setPolyToPoly(src, 0, dst, 0, 2)) {
            return null
        }

        val aligned = Bitmap.createBitmap(ALIGNED_CROP_SIZE, ALIGNED_CROP_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(aligned)
        canvas.drawColor(Color.rgb(128, 128, 128))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, matrix, paint)
        return aligned
    }

    private fun alignByBoundingBox(
        bitmap: Bitmap,
        box: Rect,
        rollDegrees: Float,
    ): Bitmap? {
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
        val clampedRoll = rollDegrees.coerceIn(-35f, 35f)
        val rotated = if (abs(clampedRoll) >= 1.5f) {
            val matrix = Matrix().apply {
                setRotate(clampedRoll, rawCrop.width / 2f, rawCrop.height / 2f)
            }
            val r = Bitmap.createBitmap(rawCrop, 0, 0, rawCrop.width, rawCrop.height, matrix, true)
            if (r !== rawCrop) rawCrop.recycle()
            val insetX = (r.width * 0.10f).roundToInt().coerceAtLeast(1)
            val insetY = (r.height * 0.10f).roundToInt().coerceAtLeast(1)
            val safeW = (r.width - 2 * insetX).coerceAtLeast(8)
            val safeH = (r.height - 2 * insetY).coerceAtLeast(8)
            Bitmap.createBitmap(r, insetX, insetY, safeW, safeH).also {
                if (it !== r) r.recycle()
            }
        } else {
            rawCrop
        }
        return Bitmap.createScaledBitmap(rotated, ALIGNED_CROP_SIZE, ALIGNED_CROP_SIZE, true).also {
            if (it !== rotated) rotated.recycle()
        }
    }

    private fun areaDownsample(
        src: FloatArray,
        srcSide: Int,
        dstSide: Int,
    ): FloatArray {
        val dst = FloatArray(dstSide * dstSide)
        val scale = srcSide.toFloat() / dstSide.toFloat()
        for (dy in 0 until dstSide) {
            val sy0 = (dy * scale).toInt().coerceIn(0, srcSide - 1)
            val sy1 = (((dy + 1) * scale).toInt()).coerceIn(sy0 + 1, srcSide)
            for (dx in 0 until dstSide) {
                val sx0 = (dx * scale).toInt().coerceIn(0, srcSide - 1)
                val sx1 = (((dx + 1) * scale).toInt()).coerceIn(sx0 + 1, srcSide)
                var sum = 0f
                var count = 0
                for (sy in sy0 until sy1) {
                    val row = sy * srcSide
                    for (sx in sx0 until sx1) {
                        sum += src[row + sx]
                        count++
                    }
                }
                dst[dy * dstSide + dx] = if (count > 0) sum / count else 0f
            }
        }
        return dst
    }

    private fun computeIlluminationStats(grid: FloatArray): Pair<Float, Float> {
        if (grid.isEmpty()) return 0f to 0f
        var sum = 0f
        for (v in grid) sum += v
        val mean = sum / grid.size
        var sq = 0f
        for (v in grid) {
            val d = v - mean
            sq += d * d
        }
        val stdDev = sqrt(sq / grid.size)
        return mean to stdDev
    }

    private fun computeIlluminationContrast(grid: FloatArray): Float =
        computeIlluminationStats(grid).second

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

    private data class LegacyFallbackProbe(
        val first: ProbeFaceFeatures,
        val second: Int,
        val third: Float,
    )

    private fun extractLegacyFallbackProbe(argbBitmap: Bitmap): LegacyFallbackProbe? {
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
            val scaled96 = Bitmap.createScaledBitmap(cropped, ALIGNED_CROP_SIZE, ALIGNED_CROP_SIZE, true)
            try {
                val luma96 = readNormalizedLumaArray(scaled96, ALIGNED_CROP_SIZE)
                val features = ProbeFaceFeatures(
                    lumaGrid16x16 = areaDownsample(luma96, ALIGNED_CROP_SIZE, FaceSignatureMatcher.GRID_SIZE),
                    hogGrid24x24 = areaDownsample(luma96, ALIGNED_CROP_SIZE, FaceSignatureMatcher.HOG_GRID_SIZE),
                    geometryVector = emptyList(),
                    detectorEngine = OwnerFaceTemplate.ENGINE_LEGACY,
                )
                val widthRatio = (right - left).toFloat() / rgb565.width.toFloat()
                LegacyFallbackProbe(features, detected.size, widthRatio)
            } finally {
                if (scaled96 !== cropped) scaled96.recycle()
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

    private companion object {
        const val ALIGNED_CROP_SIZE = 96
        const val TARGET_LEFT_EYE_X = ALIGNED_CROP_SIZE * 0.30f
        const val TARGET_RIGHT_EYE_X = ALIGNED_CROP_SIZE * 0.70f
        const val TARGET_EYE_Y = ALIGNED_CROP_SIZE * 0.36f
        const val MIN_CLEAR_FACE_CONTRAST = 0.025f
    }
}

