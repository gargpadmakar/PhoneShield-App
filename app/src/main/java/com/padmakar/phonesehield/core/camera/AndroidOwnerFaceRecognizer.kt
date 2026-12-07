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
import com.padmakar.phonesehield.core.security.AntiTheftAlarmManager
import java.io.File
import java.io.FileOutputStream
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
    private val antiTheftAlarmManager: AntiTheftAlarmManager,
) : UnlockAlertNotifier {
    override fun notifyStrangerUnlock(title: String, body: String) {
        notificationManager.postSecurityAlert(
            title = title,
            body = body,
            notificationId = notificationManager.nextStrangerAlertNotificationId(),
            includeStopAlarmAction = antiTheftAlarmManager.isAlarmActive.value,
        )
    }

    override fun triggerStrangerAlarm(reason: String) {
        antiTheftAlarmManager.startAlarm(reason = reason)
    }

    override fun stopAlarmOnOwnerVerified() {
        if (antiTheftAlarmManager.isAlarmActive.value) {
            antiTheftAlarmManager.stopAlarm()
        }
    }
}

@Singleton
class AndroidOwnerFaceRecognizer @Inject constructor(
    private val tfliteEmbedder: TfliteFaceEmbedder,
) : OwnerFaceVerifier {

    private val mlKitDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.12f)
            .build()
        FaceDetection.getClient(options)
    }

    override suspend fun verifyCapturedPhoto(
        filePath: String,
        templates: List<OwnerFaceTemplate>,
        threshold: Float,
        policy: MultiFacePolicy,
    ): OwnerVerificationOutcome = withContext(Dispatchers.Default) {
        if (templates.isEmpty()) return@withContext OwnerVerificationOutcome.NoProfileEnrolled

        val oriented = decodeOrientedArgbBitmap(filePath)
            ?: return@withContext OwnerVerificationOutcome.NoClearFaceDetected

        try {
            val mlFaces = detectMlKitFaces(oriented)
            if (mlFaces != null) {
                if (mlFaces.isEmpty()) {
                    return@withContext detectObstructionOutcomeOrNoClearFace(oriented)
                }

                val evaluatedFaces = ArrayList<DetectedFaceVerification>(mlFaces.size)
                for (face in mlFaces) {
                    val box = face.boundingBox
                    val probes = extractMlKitProbeVariants(oriented, face)
                    val primary = probes.firstOrNull() ?: continue
                    val clarityGrid = primary.hogGrid24x24 ?: primary.lumaGrid16x16
                    val claritySide = if (primary.hogGrid24x24 != null) {
                        FaceSignatureMatcher.HOG_GRID_SIZE
                    } else {
                        FaceSignatureMatcher.GRID_SIZE
                    }
                    val isClear = FaceSignatureMatcher.isClearVerificationFace(
                        faceBoxWidthPx = box.width(),
                        frameWidthPx = oriented.width,
                        yawDegrees = face.headEulerAngleY,
                        rollDegrees = face.headEulerAngleZ,
                        lumaGrid = clarityGrid,
                        gridSide = claritySide,
                    )
                    if (!isClear) continue

                    var bestScore = 0f
                    var matchedTemplateId = ""
                    for (variant in probes) {
                        val (score, templateId) = FaceSignatureMatcher.scoreProbeAgainstTemplates(
                            probe = variant,
                            templates = templates,
                        )
                        if (score > bestScore) {
                            bestScore = score
                            matchedTemplateId = templateId
                        }
                    }
                    evaluatedFaces += DetectedFaceVerification(
                        bestScore = bestScore,
                        matchedTemplateId = matchedTemplateId,
                        faceWidthRatio = box.width().toFloat() / oriented.width.toFloat(),
                        boxArea = box.width() * box.height(),
                    )
                }

                if (evaluatedFaces.isEmpty()) {
                    return@withContext detectObstructionOutcomeOrNoClearFace(oriented)
                }

                return@withContext FaceSignatureMatcher.evaluateFrameFaces(
                    faceScores = evaluatedFaces,
                    threshold = threshold,
                    policy = policy,
                )
            }

            // Defensive fallback to Android framework FaceDetector if ML Kit runtime is unavailable
            val fallbackFaces = extractLegacyFallbackProbes(oriented)
            if (fallbackFaces.isEmpty()) {
                return@withContext detectObstructionOutcomeOrNoClearFace(oriented)
            }
            val evaluatedFallback = fallbackFaces.mapNotNull { candidate ->
                val clarityGrid = candidate.features.hogGrid24x24 ?: candidate.features.lumaGrid16x16
                val claritySide = if (candidate.features.hogGrid24x24 != null) {
                    FaceSignatureMatcher.HOG_GRID_SIZE
                } else {
                    FaceSignatureMatcher.GRID_SIZE
                }
                val clear = FaceSignatureMatcher.isClearVerificationFace(
                    faceBoxWidthPx = candidate.faceWidthPx,
                    frameWidthPx = oriented.width,
                    yawDegrees = 0f,
                    rollDegrees = 0f,
                    lumaGrid = clarityGrid,
                    gridSide = claritySide,
                )
                if (!clear) return@mapNotNull null
                val (bestScore, matchedTemplateId) = FaceSignatureMatcher.scoreProbeAgainstTemplates(
                    probe = candidate.features,
                    templates = templates,
                )
                DetectedFaceVerification(
                    bestScore = bestScore,
                    matchedTemplateId = matchedTemplateId,
                    faceWidthRatio = candidate.widthRatio,
                    boxArea = candidate.faceWidthPx * candidate.faceWidthPx,
                )
            }
            if (evaluatedFallback.isEmpty()) {
                return@withContext detectObstructionOutcomeOrNoClearFace(oriented)
            }
            FaceSignatureMatcher.evaluateFrameFaces(
                faceScores = evaluatedFallback,
                threshold = threshold,
                policy = policy,
            )
        } finally {
            oriented.recycle()
        }
    }

    private fun detectObstructionOutcomeOrNoClearFace(oriented: Bitmap): OwnerVerificationOutcome {
        val grid = 32
        val scaled = Bitmap.createScaledBitmap(oriented, grid, grid, true)
        return try {
            val luma = FloatArray(grid * grid)
            var warmSkinCount = 0
            for (y in 0 until grid) {
                for (x in 0 until grid) {
                    val px = scaled.getPixel(x, y)
                    val r = Color.red(px) / 255f
                    val g = Color.green(px) / 255f
                    val b = Color.blue(px) / 255f
                    luma[y * grid + x] = 0.299f * r + 0.587f * g + 0.114f * b
                    if (r > b + 0.10f && r > g + 0.02f) {
                        warmSkinCount++
                    }
                }
            }
            val (meanLuma, lumaStdDev) = FaceSignatureMatcher.computeIlluminationStats(luma)
            val edgeEnergy = FaceSignatureMatcher.computeGradientSharpness(luma, grid)
            val warmSkinRatio = warmSkinCount.toFloat() / (grid * grid).toFloat()
            val reason = FaceSignatureMatcher.detectVisualObstruction(
                meanLuma = meanLuma,
                lumaStdDev = lumaStdDev,
                meanEdgeEnergy = edgeEnergy,
                warmSkinRatio = warmSkinRatio,
            )
            if (reason != null) {
                OwnerVerificationOutcome.CameraObstructed(
                    reason = reason,
                    isDarkCovered = meanLuma < 0.14f,
                )
            } else {
                OwnerVerificationOutcome.NoClearFaceDetected
            }
        } finally {
            if (scaled !== oriented) {
                scaled.recycle()
            }
        }
    }

    override suspend fun extractFaceTemplate(
        filePath: String,
        label: String,
        nowMillis: Long,
        stepKey: String,
        stepTitle: String,
        allowRelaxedQuality: Boolean,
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
                    allowRelaxedQuality = allowRelaxedQuality,
                )
                val acceptedQuality = when (qualityGate) {
                    is FaceEnrollmentQualityResult.Accepted -> qualityGate
                    is FaceEnrollmentQualityResult.Rejected -> {
                        return@withContext OwnerFaceExtractionResult.QualityGateFailed(qualityGate.reason)
                    }
                }

                val features = extractMlKitProbeFeatures(oriented, face)
                    ?: return@withContext OwnerFaceExtractionResult.NoFaceDetected

                val clarityGrid = features.hogGrid24x24 ?: features.lumaGrid16x16
                val claritySide = if (features.hogGrid24x24 != null) {
                    FaceSignatureMatcher.HOG_GRID_SIZE
                } else {
                    FaceSignatureMatcher.GRID_SIZE
                }
                val (meanLuma, contrastLuma) = FaceSignatureMatcher.computeIlluminationStats(clarityGrid)
                val sharpness = FaceSignatureMatcher.computeGradientSharpness(
                    clarityGrid,
                    claritySide,
                )
                if (contrastLuma < FaceSignatureMatcher.MIN_CLEAR_FACE_CONTRAST ||
                    meanLuma < FaceSignatureMatcher.MIN_CLEAR_FACE_LUMA ||
                    meanLuma > FaceSignatureMatcher.MAX_CLEAR_FACE_LUMA ||
                    sharpness < FaceSignatureMatcher.MIN_CLEAR_FACE_SHARPNESS
                ) {
                    return@withContext OwnerFaceExtractionResult.QualityGateFailed(
                        "Lighting or focus is too poor/blurry. Hold steady in clearer lighting and try again."
                    )
                }

                val (lumaVector, edgeVector) = FaceSignatureMatcher.computeVectorsFromLumaGrid(features.lumaGrid16x16)
                val hogVector = features.hogGrid24x24
                    ?.let { FaceSignatureMatcher.computeHogDescriptor24x24(it) }
                    .orEmpty()
                val identityVector = features.lumaGrid48x48
                    ?.let { FaceSignatureMatcher.computeIdentityDescriptor48x48(it) }
                    .orEmpty()
                val engineName = if (features.deepEmbedding.isNotEmpty()) {
                    OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT
                } else {
                    OwnerFaceTemplate.ENGINE_ML_KIT
                }

                return@withContext OwnerFaceExtractionResult.Success(
                    OwnerFaceTemplate(
                        id = UUID.randomUUID().toString(),
                        label = label,
                        lumaVector = lumaVector,
                        edgeVector = edgeVector,
                        hogVector = hogVector,
                        geometryVector = features.geometryVector,
                        deepEmbedding = features.deepEmbedding,
                        identityVector = identityVector,
                        detectorEngine = engineName,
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
            val fallbackList = extractLegacyFallbackProbes(oriented)
            if (fallbackList.isEmpty()) {
                return@withContext OwnerFaceExtractionResult.NoFaceDetected
            }
            if (fallbackList.size > 1) {
                return@withContext OwnerFaceExtractionResult.MultipleFacesDetected(fallbackList.size)
            }
            val fallback = fallbackList.first()
            if (fallback.widthRatio < FaceEnrollmentQualityGate.MIN_FACE_WIDTH_RATIO) {
                return@withContext OwnerFaceExtractionResult.QualityGateFailed(
                    "Move closer to the camera so your face fills at least 25% of frame width."
                )
            }
            val (meanLuma, contrastLuma) = FaceSignatureMatcher.computeIlluminationStats(fallback.features.lumaGrid16x16)
            if (contrastLuma < FaceSignatureMatcher.MIN_CLEAR_FACE_CONTRAST) {
                return@withContext OwnerFaceExtractionResult.QualityGateFailed(
                    "Lighting is too dark or washed out. Move to clearer lighting and try again."
                )
            }
            val (lumaVector, edgeVector) = FaceSignatureMatcher.computeVectorsFromLumaGrid(fallback.features.lumaGrid16x16)
            val hogVector = fallback.features.hogGrid24x24
                ?.let { FaceSignatureMatcher.computeHogDescriptor24x24(it) }
                .orEmpty()
            val identityVector = fallback.features.lumaGrid48x48
                ?.let { FaceSignatureMatcher.computeIdentityDescriptor48x48(it) }
                .orEmpty()
            OwnerFaceExtractionResult.Success(
                OwnerFaceTemplate(
                    id = UUID.randomUUID().toString(),
                    label = label,
                    lumaVector = lumaVector,
                    edgeVector = edgeVector,
                    hogVector = hogVector,
                    geometryVector = emptyList(),
                    deepEmbedding = fallback.features.deepEmbedding,
                    identityVector = identityVector,
                    detectorEngine = if (fallback.features.deepEmbedding.isNotEmpty()) {
                        OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT
                    } else {
                        OwnerFaceTemplate.ENGINE_LEGACY
                    },
                    enrolledAtMillis = nowMillis,
                    qualityMetadata = FaceQualityMetadata(
                        angleStepKey = stepKey,
                        angleGuideTitle = stepTitle.ifBlank { label },
                        faceWidthRatio = fallback.widthRatio,
                        illuminationMean = meanLuma,
                        illuminationContrast = contrastLuma,
                    ),
                )
            )
        } finally {
            oriented.recycle()
        }
    }

    override suspend fun extractAllFaceEmbeddings(
        filePath: String,
    ): List<ExtractedFaceEmbedding> = withContext(Dispatchers.Default) {
        val oriented = decodeOrientedArgbBitmap(filePath) ?: return@withContext emptyList()
        try {
            extractAllFaceEmbeddings(oriented)
        } finally {
            oriented.recycle()
        }
    }

    suspend fun extractAllFaceEmbeddings(
        bitmap: Bitmap,
    ): List<ExtractedFaceEmbedding> = withContext(Dispatchers.Default) {
        if (bitmap.width < 24 || bitmap.height < 24) return@withContext emptyList()
        val nowMillis = System.currentTimeMillis()
        val mlFaces = detectMlKitFaces(bitmap)
        if (mlFaces != null) {
            if (mlFaces.isEmpty()) return@withContext emptyList()
            val results = ArrayList<ExtractedFaceEmbedding>(mlFaces.size)
            for (face in mlFaces) {
                val box = face.boundingBox
                val features = extractMlKitProbeFeatures(bitmap, face) ?: continue
                val clarityGrid = features.hogGrid24x24 ?: features.lumaGrid16x16
                val claritySide = if (features.hogGrid24x24 != null) {
                    FaceSignatureMatcher.HOG_GRID_SIZE
                } else {
                    FaceSignatureMatcher.GRID_SIZE
                }
                val isClear = FaceSignatureMatcher.isClearVerificationFace(
                    faceBoxWidthPx = box.width(),
                    frameWidthPx = bitmap.width,
                    yawDegrees = face.headEulerAngleY,
                    rollDegrees = face.headEulerAngleZ,
                    lumaGrid = clarityGrid,
                    gridSide = claritySide,
                )
                if (!isClear) continue

                val (lumaVector, edgeVector) = FaceSignatureMatcher.computeVectorsFromLumaGrid(features.lumaGrid16x16)
                val hogVector = features.hogGrid24x24
                    ?.let { FaceSignatureMatcher.computeHogDescriptor24x24(it) }
                    .orEmpty()
                val identityVector = features.lumaGrid48x48
                    ?.let { FaceSignatureMatcher.computeIdentityDescriptor48x48(it) }
                    .orEmpty()

                val isTflite = features.deepEmbedding.isNotEmpty()
                val embedding128 = if (isTflite) {
                    features.deepEmbedding
                } else {
                    FaceSignatureMatcher.foldIdentityTo128D(
                        identity512 = identityVector,
                        hog144 = hogVector,
                        luma256 = lumaVector,
                    )
                }
                val mirrored128 = if (isTflite) {
                    features.mirroredDeepEmbedding.ifEmpty { embedding128 }
                } else {
                    val mirrored48 = features.lumaGrid48x48?.let {
                        FaceSignatureMatcher.computeIdentityDescriptor48x48(
                            FaceSignatureMatcher.mirrorGrid(it, FaceSignatureMatcher.IDENTITY_GRID_SIZE)
                        )
                    }.orEmpty()
                    val mirroredHog = features.hogGrid24x24?.let {
                        FaceSignatureMatcher.computeHogDescriptor24x24(
                            FaceSignatureMatcher.mirrorGrid(it, FaceSignatureMatcher.HOG_GRID_SIZE)
                        )
                    }.orEmpty()
                    val (mirroredLuma, _) = FaceSignatureMatcher.computeVectorsFromLumaGrid(
                        FaceSignatureMatcher.mirror16x16(features.lumaGrid16x16)
                    )
                    FaceSignatureMatcher.foldIdentityTo128D(
                        identity512 = mirrored48,
                        hog144 = mirroredHog,
                        luma256 = mirroredLuma,
                    )
                }

                val (meanLuma, contrastLuma) = FaceSignatureMatcher.computeIlluminationStats(clarityGrid)
                val sharpness = FaceSignatureMatcher.computeGradientSharpness(clarityGrid, claritySide)
                val widthRatio = (box.width().toFloat() / bitmap.width.toFloat()).coerceIn(0f, 1f)
                val poseScore = (1f - (abs(face.headEulerAngleY) / 55f) * 0.6f - (abs(face.headEulerAngleZ) / 50f) * 0.4f)
                    .coerceIn(0f, 1f)
                val eyeScore = listOfNotNull(face.leftEyeOpenProbability, face.rightEyeOpenProbability)
                    .filter { it >= 0f }
                    .average()
                    .takeIf { !it.isNaN() }
                    ?.toFloat()
                    ?: 0.85f
                val clarityScore = ((contrastLuma / 0.16f).coerceIn(0f, 1f) * 0.5f +
                    (sharpness / 0.06f).coerceIn(0f, 1f) * 0.5f)
                val qualityScore = (
                    widthRatio.coerceIn(0.15f, 0.65f) * 0.30f +
                        poseScore * 0.30f +
                        eyeScore * 0.20f +
                        clarityScore * 0.20f
                    ).coerceIn(0f, 1f)

                val boundedBox = FaceBoundingBox(
                    left = box.left.coerceIn(0, bitmap.width),
                    top = box.top.coerceIn(0, bitmap.height),
                    right = box.right.coerceIn(0, bitmap.width),
                    bottom = box.bottom.coerceIn(0, bitmap.height),
                )
                val template = OwnerFaceTemplate(
                    id = UUID.randomUUID().toString(),
                    label = "Cluster Verified",
                    lumaVector = lumaVector,
                    edgeVector = edgeVector,
                    hogVector = hogVector,
                    geometryVector = features.geometryVector,
                    deepEmbedding = if (isTflite) features.deepEmbedding else emptyList(),
                    identityVector = identityVector,
                    detectorEngine = features.detectorEngine,
                    enrolledAtMillis = nowMillis,
                    qualityMetadata = FaceQualityMetadata(
                        angleStepKey = "",
                        angleGuideTitle = "Auto-Clustered",
                        faceWidthRatio = widthRatio,
                        yawDegrees = face.headEulerAngleY,
                        rollDegrees = face.headEulerAngleZ,
                        leftEyeOpenProb = face.leftEyeOpenProbability?.takeIf { it >= 0f } ?: 1f,
                        rightEyeOpenProb = face.rightEyeOpenProbability?.takeIf { it >= 0f } ?: 1f,
                        illuminationMean = meanLuma,
                        illuminationContrast = contrastLuma,
                    ),
                )

                results += ExtractedFaceEmbedding(
                    boundingBox = boundedBox,
                    embedding = embedding128,
                    mirroredEmbedding = mirrored128,
                    qualityScore = qualityScore,
                    isTfliteEmbedding = isTflite,
                    detectorEngine = features.detectorEngine,
                    candidateTemplate = template,
                )
            }
            return@withContext results
        }

        // Legacy fallback if ML Kit runtime is unavailable
        val fallbackList = extractLegacyFallbackProbes(bitmap)
        fallbackList.mapNotNull { candidate ->
            val clarityGrid = candidate.features.hogGrid24x24 ?: candidate.features.lumaGrid16x16
            val claritySide = if (candidate.features.hogGrid24x24 != null) {
                FaceSignatureMatcher.HOG_GRID_SIZE
            } else {
                FaceSignatureMatcher.GRID_SIZE
            }
            val clear = FaceSignatureMatcher.isClearVerificationFace(
                faceBoxWidthPx = candidate.faceWidthPx,
                frameWidthPx = bitmap.width,
                yawDegrees = 0f,
                rollDegrees = 0f,
                lumaGrid = clarityGrid,
                gridSide = claritySide,
            )
            if (!clear) return@mapNotNull null

            val (lumaVector, edgeVector) = FaceSignatureMatcher.computeVectorsFromLumaGrid(candidate.features.lumaGrid16x16)
            val hogVector = candidate.features.hogGrid24x24
                ?.let { FaceSignatureMatcher.computeHogDescriptor24x24(it) }
                .orEmpty()
            val identityVector = candidate.features.lumaGrid48x48
                ?.let { FaceSignatureMatcher.computeIdentityDescriptor48x48(it) }
                .orEmpty()
            val isTflite = candidate.features.deepEmbedding.isNotEmpty()
            val emb = if (isTflite) {
                candidate.features.deepEmbedding
            } else {
                FaceSignatureMatcher.foldIdentityTo128D(identityVector, hogVector, lumaVector)
            }
            val mirroredEmb = if (isTflite) {
                candidate.features.mirroredDeepEmbedding.ifEmpty { emb }
            } else {
                emb
            }
            val (meanLuma, contrastLuma) = FaceSignatureMatcher.computeIlluminationStats(clarityGrid)
            val template = OwnerFaceTemplate(
                id = UUID.randomUUID().toString(),
                label = "Cluster Verified",
                lumaVector = lumaVector,
                edgeVector = edgeVector,
                hogVector = hogVector,
                geometryVector = emptyList(),
                deepEmbedding = if (isTflite) emb else emptyList(),
                identityVector = identityVector,
                detectorEngine = candidate.features.detectorEngine,
                enrolledAtMillis = nowMillis,
                qualityMetadata = FaceQualityMetadata(
                    faceWidthRatio = candidate.widthRatio,
                    illuminationMean = meanLuma,
                    illuminationContrast = contrastLuma,
                ),
            )
            ExtractedFaceEmbedding(
                boundingBox = candidate.boundingBox,
                embedding = emb,
                mirroredEmbedding = mirroredEmb,
                qualityScore = candidate.widthRatio.coerceIn(0.2f, 0.9f),
                isTfliteEmbedding = isTflite,
                detectorEngine = candidate.features.detectorEngine,
                candidateTemplate = template,
            )
        }
    }

    override suspend fun cropFaceAvatarToFile(
        filePath: String,
        boundingBox: FaceBoundingBox,
        outputPath: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val oriented = decodeOrientedArgbBitmap(filePath) ?: return@withContext false
        var cropped: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            val boxW = boundingBox.width.coerceAtLeast(16)
            val boxH = boundingBox.height.coerceAtLeast(16)
            val centerX = (boundingBox.left + boundingBox.right) / 2f
            val centerY = (boundingBox.top + boundingBox.bottom) / 2f
            val side = (maxOf(boxW, boxH) * 1.45f).roundToInt()
                .coerceAtMost(minOf(oriented.width, oriented.height))
                .coerceAtLeast(24)
            val half = side / 2
            val left = (centerX.roundToInt() - half).coerceIn(0, (oriented.width - side).coerceAtLeast(0))
            val top = (centerY.roundToInt() - half).coerceIn(0, (oriented.height - side).coerceAtLeast(0))
            val cropW = side.coerceAtMost(oriented.width - left).coerceAtLeast(8)
            val cropH = side.coerceAtMost(oriented.height - top).coerceAtLeast(8)

            cropped = Bitmap.createBitmap(oriented, left, top, cropW, cropH)
            scaled = if (cropW == AVATAR_OUTPUT_SIZE && cropH == AVATAR_OUTPUT_SIZE) {
                cropped
            } else {
                Bitmap.createScaledBitmap(cropped, AVATAR_OUTPUT_SIZE, AVATAR_OUTPUT_SIZE, true)
            }
            val outFile = File(outputPath)
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            outFile.exists() && outFile.length() > 0L
        } catch (_: Throwable) {
            false
        } finally {
            if (scaled != null && scaled !== cropped && scaled !== oriented) scaled.recycle()
            if (cropped != null && cropped !== oriented) cropped.recycle()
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

    private fun extractMlKitProbeVariants(
        bitmap: Bitmap,
        face: Face,
    ): List<ProbeFaceFeatures> {
        val box = face.boundingBox
        if (box.width() < 24 || box.height() < 24) return emptyList()

        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val noseBase = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mouthLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mouthRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val leftCheek = face.getLandmark(FaceLandmark.LEFT_CHEEK)?.position
        val rightCheek = face.getLandmark(FaceLandmark.RIGHT_CHEEK)?.position

        val alignedCrop = if (leftEye != null && rightEye != null &&
            hypot(rightEye.x - leftEye.x, rightEye.y - leftEye.y) >= 8f
        ) {
            alignByEyeCenters(bitmap = bitmap, leftEye = leftEye, rightEye = rightEye)
        } else {
            alignByBoundingBox(bitmap = bitmap, box = box, rollDegrees = -face.headEulerAngleZ)
        } ?: return emptyList()

        return try {
            val luma112 = readNormalizedLumaArray(alignedCrop, ALIGNED_CROP_SIZE)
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
            val deepPair = tfliteEmbedder.extractEmbeddingPair(alignedCrop)
            val engine = if (deepPair != null) {
                OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT
            } else {
                OwnerFaceTemplate.ENGINE_ML_KIT
            }
            val baseProbe = ProbeFaceFeatures(
                lumaGrid16x16 = areaDownsample(luma112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.GRID_SIZE),
                hogGrid24x24 = areaDownsample(luma112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.HOG_GRID_SIZE),
                lumaGrid48x48 = areaDownsample(luma112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.IDENTITY_GRID_SIZE),
                geometryVector = geometry,
                deepEmbedding = deepPair?.direct.orEmpty(),
                mirroredDeepEmbedding = deepPair?.mirrored.orEmpty(),
                detectorEngine = engine,
            )
            if (deepPair != null) {
                return listOf(baseProbe)
            }
            // Small sub-pixel alignment jitter variants absorb natural head pitch/nod & eye-landmark jitter (~3% shift)
            val jitterOffsets = listOf(
                0f to -3.5f,
                0f to 3.5f,
                -3.0f to 0f,
                3.0f to 0f,
            )
            buildList(1 + jitterOffsets.size) {
                add(baseProbe)
                for ((dx, dy) in jitterOffsets) {
                    val shifted112 = shiftLuma112(luma112, ALIGNED_CROP_SIZE, dx, dy)
                    add(
                        ProbeFaceFeatures(
                            lumaGrid16x16 = areaDownsample(shifted112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.GRID_SIZE),
                            hogGrid24x24 = areaDownsample(shifted112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.HOG_GRID_SIZE),
                            lumaGrid48x48 = areaDownsample(shifted112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.IDENTITY_GRID_SIZE),
                            geometryVector = geometry,
                            detectorEngine = engine,
                        )
                    )
                }
            }
        } finally {
            alignedCrop.recycle()
        }
    }

    private fun shiftLuma112(
        src: FloatArray,
        side: Int,
        dx: Float,
        dy: Float,
    ): FloatArray {
        val out = FloatArray(side * side)
        val maxIdx = side - 1
        for (y in 0 until side) {
            val sy = (y + dy).coerceIn(0f, maxIdx.toFloat())
            val y0 = sy.toInt().coerceIn(0, maxIdx)
            val y1 = (y0 + 1).coerceAtMost(maxIdx)
            val wy = sy - y0
            for (x in 0 until side) {
                val sx = (x + dx).coerceIn(0f, maxIdx.toFloat())
                val x0 = sx.toInt().coerceIn(0, maxIdx)
                val x1 = (x0 + 1).coerceAtMost(maxIdx)
                val wx = sx - x0
                val v00 = src[y0 * side + x0]
                val v10 = src[y0 * side + x1]
                val v01 = src[y1 * side + x0]
                val v11 = src[y1 * side + x1]
                val top = v00 * (1f - wx) + v10 * wx
                val bottom = v01 * (1f - wx) + v11 * wx
                out[y * side + x] = top * (1f - wy) + bottom * wy
            }
        }
        return out
    }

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

        // True affine eye-center alignment to canonical 112x112 face crop when eye landmarks exist
        val alignedCrop = if (leftEye != null && rightEye != null &&
            hypot(rightEye.x - leftEye.x, rightEye.y - leftEye.y) >= 8f
        ) {
            alignByEyeCenters(bitmap = bitmap, leftEye = leftEye, rightEye = rightEye)
        } else {
            alignByBoundingBox(bitmap = bitmap, box = box, rollDegrees = -face.headEulerAngleZ)
        } ?: return null

        return try {
            val luma112 = readNormalizedLumaArray(alignedCrop, ALIGNED_CROP_SIZE)
            val luma48 = areaDownsample(luma112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.IDENTITY_GRID_SIZE)
            val luma24 = areaDownsample(luma112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.HOG_GRID_SIZE)
            val luma16 = areaDownsample(luma112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.GRID_SIZE)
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
            val deepPair = tfliteEmbedder.extractEmbeddingPair(alignedCrop)
            ProbeFaceFeatures(
                lumaGrid16x16 = luma16,
                hogGrid24x24 = luma24,
                lumaGrid48x48 = luma48,
                geometryVector = geometry,
                deepEmbedding = deepPair?.direct.orEmpty(),
                mirroredDeepEmbedding = deepPair?.mirrored.orEmpty(),
                detectorEngine = if (deepPair != null) {
                    OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT
                } else {
                    OwnerFaceTemplate.ENGINE_ML_KIT
                },
            )
        } finally {
            alignedCrop.recycle()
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
        val features: ProbeFaceFeatures,
        val faceWidthPx: Int,
        val widthRatio: Float,
        val boundingBox: FaceBoundingBox,
    )

    private fun extractLegacyFallbackProbes(argbBitmap: Bitmap): List<LegacyFallbackProbe> {
        val evenWidth = argbBitmap.width and 1.inv()
        if (evenWidth < 16 || argbBitmap.height < 16) return emptyList()
        val evenBitmap = if (evenWidth != argbBitmap.width) {
            Bitmap.createBitmap(argbBitmap, 0, 0, evenWidth, argbBitmap.height)
        } else {
            argbBitmap
        }
        val rgb565 = evenBitmap.copy(Bitmap.Config.RGB_565, false)
        if (evenBitmap !== argbBitmap) evenBitmap.recycle()

        return try {
            val maxFaces = 4
            val candidates = arrayOfNulls<FaceDetector.Face>(maxFaces)
            val detector = FaceDetector(rgb565.width, rgb565.height, maxFaces)
            val count = detector.findFaces(rgb565, candidates)
            val detected = candidates.take(count)
                .filterNotNull()
                .filter { it.confidence() >= 0.35f && it.eyesDistance() >= 6f }
            if (detected.isEmpty()) return emptyList()

            detected.mapNotNull { face ->
                val midPoint = PointF()
                face.getMidPoint(midPoint)
                val eyeDist = face.eyesDistance()
                if (eyeDist <= 0f) return@mapNotNull null

                val left = (midPoint.x - eyeDist * 1.15f).roundToInt().coerceIn(0, rgb565.width - 2)
                val top = (midPoint.y - eyeDist * 0.75f).roundToInt().coerceIn(0, rgb565.height - 2)
                val right = (midPoint.x + eyeDist * 1.15f).roundToInt().coerceIn(left + 2, rgb565.width)
                val bottom = (midPoint.y + eyeDist * 1.55f).roundToInt().coerceIn(top + 2, rgb565.height)

                val cropped = Bitmap.createBitmap(rgb565, left, top, right - left, bottom - top)
                val scaledCrop = Bitmap.createScaledBitmap(cropped, ALIGNED_CROP_SIZE, ALIGNED_CROP_SIZE, true)
                try {
                    val luma112 = readNormalizedLumaArray(scaledCrop, ALIGNED_CROP_SIZE)
                    val deepPair = tfliteEmbedder.extractEmbeddingPair(scaledCrop)
                    val features = ProbeFaceFeatures(
                        lumaGrid16x16 = areaDownsample(luma112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.GRID_SIZE),
                        hogGrid24x24 = areaDownsample(luma112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.HOG_GRID_SIZE),
                        lumaGrid48x48 = areaDownsample(luma112, ALIGNED_CROP_SIZE, FaceSignatureMatcher.IDENTITY_GRID_SIZE),
                        geometryVector = emptyList(),
                        deepEmbedding = deepPair?.direct.orEmpty(),
                        mirroredDeepEmbedding = deepPair?.mirrored.orEmpty(),
                        detectorEngine = if (deepPair != null) {
                            OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT
                        } else {
                            OwnerFaceTemplate.ENGINE_LEGACY
                        },
                    )
                    val boxW = (right - left)
                    LegacyFallbackProbe(
                        features = features,
                        faceWidthPx = boxW,
                        widthRatio = boxW.toFloat() / rgb565.width.toFloat(),
                        boundingBox = FaceBoundingBox(left = left, top = top, right = right, bottom = bottom),
                    )
                } finally {
                    if (scaledCrop !== cropped) scaledCrop.recycle()
                    cropped.recycle()
                }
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
        const val ALIGNED_CROP_SIZE = 112
        const val AVATAR_OUTPUT_SIZE = 160
        const val TARGET_LEFT_EYE_X = ALIGNED_CROP_SIZE * 0.30f
        const val TARGET_RIGHT_EYE_X = ALIGNED_CROP_SIZE * 0.70f
        const val TARGET_EYE_Y = ALIGNED_CROP_SIZE * 0.36f
    }
}

