package com.padmakar.phonesehield.core.camera

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class MultiFacePolicy(
    val label: String,
    val description: String,
) {
    OWNER_PRESENT_WINS(
        label = "Owner Present Wins",
        description = "Allow unlock when the enrolled owner is verified anywhere in frame, even if bystanders appear alongside them (logs an informational event, no intruder photo or alarm).",
    ),
    STRICT_ALL_MUST_BE_OWNER(
        label = "Strict (All Must Be Owner)",
        description = "Trigger Stranger Detected if any clear unrecognized face appears in frame alongside the owner.",
    ),
}

@Serializable
data class FaceQualityMetadata(
    val angleStepKey: String = "",
    val angleGuideTitle: String = "",
    val faceWidthRatio: Float = 0f,
    val yawDegrees: Float = 0f,
    val rollDegrees: Float = 0f,
    val leftEyeOpenProb: Float = 1f,
    val rightEyeOpenProb: Float = 1f,
    val illuminationMean: Float = 0.5f,
    val illuminationContrast: Float = 0.2f,
    val templateIndex: Int = 0,
)

enum class OwnerEnrollmentStep(
    val key: String,
    val shortTitle: String,
    val badgeLabel: String,
    val instruction: String,
) {
    STRAIGHT_FRONT(
        key = "front",
        shortTitle = "Straight Front",
        badgeLabel = "Step 1/7 • Straight Front",
        instruction = "Look straight at the front camera in clear, even light with both eyes open (face >= 25% width).",
    ),
    SLIGHT_LEFT(
        key = "slight_left",
        shortTitle = "Slight Left",
        badgeLabel = "Step 2/7 • Slight Left",
        instruction = "Turn your head slightly left (~10–15°, within ±18°) while keeping both eyes clearly open.",
    ),
    SLIGHT_RIGHT(
        key = "slight_right",
        shortTitle = "Slight Right",
        badgeLabel = "Step 3/7 • Slight Right",
        instruction = "Turn your head slightly right (~10–15°, within ±18°) while keeping both eyes clearly open.",
    ),
    SLIGHT_UP(
        key = "slight_up",
        shortTitle = "Look Up",
        badgeLabel = "Step 4/7 • Look Up",
        instruction = "Tilt your chin slightly up (~8–15°) while keeping both eyes clearly open.",
    ),
    SLIGHT_DOWN(
        key = "slight_down",
        shortTitle = "Look Down",
        badgeLabel = "Step 5/7 • Look Down",
        instruction = "Tilt your chin slightly down (~8–15°, like looking at phone on desk) with eyes open.",
    ),
    DIFFERENT_LIGHTING(
        key = "diff_lighting",
        shortTitle = "Alt Lighting",
        badgeLabel = "Step 6/7 • Different Light",
        instruction = "Move to warmer, dimmer, or side lighting so unlocks stay reliable indoors and outdoors.",
    ),
    NATURAL_EXPRESSION(
        key = "expression",
        shortTitle = "Expression",
        badgeLabel = "Step 7/7 • Expression",
        instruction = "Capture a natural relaxed smile or neutral expression facing forward with both eyes open.",
    ),
}

sealed interface FaceEnrollmentQualityResult {
    data class Accepted(
        val faceWidthRatio: Float,
        val yawDegrees: Float,
        val rollDegrees: Float,
        val leftEyeOpenProb: Float,
        val rightEyeOpenProb: Float,
    ) : FaceEnrollmentQualityResult

    data class Rejected(val reason: String) : FaceEnrollmentQualityResult
}

object FaceEnrollmentQualityGate {
    const val MIN_FACE_WIDTH_RATIO = 0.25f
    const val MAX_HEAD_YAW_DEGREES = 18f
    const val MAX_HEAD_ROLL_DEGREES = 18f
    const val MIN_EYE_OPEN_PROBABILITY = 0.6f

    const val MIN_VERIFICATION_WIDTH_RATIO = 0.15f
    const val RELAXED_MAX_YAW_DEGREES = 38f
    const val RELAXED_MAX_ROLL_DEGREES = 32f

    fun evaluate(
        facesDetected: Int,
        faceBoxWidthPx: Int,
        frameWidthPx: Int,
        yawDegrees: Float,
        rollDegrees: Float,
        leftEyeOpenProb: Float?,
        rightEyeOpenProb: Float?,
        allowRelaxedQuality: Boolean = false,
    ): FaceEnrollmentQualityResult {
        if (facesDetected <= 0) {
            return FaceEnrollmentQualityResult.Rejected("No clear face detected in frame.")
        }
        if (facesDetected > 1) {
            return FaceEnrollmentQualityResult.Rejected("$facesDetected faces detected. Ensure only the owner is in frame.")
        }
        if (frameWidthPx <= 0 || faceBoxWidthPx <= 0) {
            return FaceEnrollmentQualityResult.Rejected("Invalid camera frame dimensions.")
        }

        val minWidthRatio = if (allowRelaxedQuality) MIN_VERIFICATION_WIDTH_RATIO else MIN_FACE_WIDTH_RATIO
        val maxYaw = if (allowRelaxedQuality) RELAXED_MAX_YAW_DEGREES else MAX_HEAD_YAW_DEGREES
        val maxRoll = if (allowRelaxedQuality) RELAXED_MAX_ROLL_DEGREES else MAX_HEAD_ROLL_DEGREES

        val widthRatio = faceBoxWidthPx.toFloat() / frameWidthPx.toFloat()
        if (widthRatio < minWidthRatio) {
            val pct = (widthRatio * 100f).roundToInt()
            val requiredPct = (minWidthRatio * 100f).roundToInt()
            return FaceEnrollmentQualityResult.Rejected(
                "Move closer to the camera so your face fills at least $requiredPct% of frame width (currently $pct%)."
            )
        }

        if (abs(yawDegrees) > maxYaw || abs(rollDegrees) > maxRoll) {
            return FaceEnrollmentQualityResult.Rejected(
                "Keep head yaw within ±${maxYaw.roundToInt()}° and tilt within ±${maxRoll.roundToInt()}° (yaw ${yawDegrees.roundToInt()}°, roll ${rollDegrees.roundToInt()}°)."
            )
        }

        val leftOpen = leftEyeOpenProb ?: -1f
        val rightOpen = rightEyeOpenProb ?: -1f
        if (!allowRelaxedQuality && (leftOpen <= MIN_EYE_OPEN_PROBABILITY || rightOpen <= MIN_EYE_OPEN_PROBABILITY)) {
            return FaceEnrollmentQualityResult.Rejected(
                "Both eyes must be clearly open (>60%) during enrollment — avoid blinking or sunglasses."
            )
        }

        return FaceEnrollmentQualityResult.Accepted(
            faceWidthRatio = widthRatio,
            yawDegrees = yawDegrees,
            rollDegrees = rollDegrees,
            leftEyeOpenProb = if (leftOpen >= 0f) leftOpen else 1f,
            rightEyeOpenProb = if (rightOpen >= 0f) rightOpen else 1f,
        )
    }

    /**
     * Checks whether the current head pose matches the target enrollment step's angle so each
     * step captures a genuinely distinct face angle (iPhone Face ID-style guided ring).
     * Returns `null` when aligned, or a short live directional hint otherwise.
     */
    fun evaluateStepPose(
        stepKey: String,
        yawDegrees: Float,
        pitchDegrees: Float,
    ): String? = when (stepKey) {
        OwnerEnrollmentStep.STRAIGHT_FRONT.key -> when {
            abs(yawDegrees) > 8f -> "Look straight at the camera"
            abs(pitchDegrees) > 10f -> "Hold phone at eye level"
            else -> null
        }
        OwnerEnrollmentStep.SLIGHT_LEFT.key -> when {
            yawDegrees < 7f -> "Turn head slightly left (~10°)"
            yawDegrees > MAX_HEAD_YAW_DEGREES -> "Turn back slightly toward center"
            else -> null
        }
        OwnerEnrollmentStep.SLIGHT_RIGHT.key -> when {
            yawDegrees > -7f -> "Turn head slightly right (~10°)"
            yawDegrees < -MAX_HEAD_YAW_DEGREES -> "Turn back slightly toward center"
            else -> null
        }
        OwnerEnrollmentStep.SLIGHT_UP.key -> when {
            pitchDegrees < 6f -> "Tilt chin slightly up (~10°)"
            pitchDegrees > 18f -> "Lower chin slightly toward center"
            else -> null
        }
        OwnerEnrollmentStep.SLIGHT_DOWN.key -> when {
            pitchDegrees > -6f -> "Tilt chin slightly down (~10°)"
            pitchDegrees < -18f -> "Raise chin slightly toward center"
            else -> null
        }
        OwnerEnrollmentStep.DIFFERENT_LIGHTING.key -> when {
            abs(yawDegrees) > 12f -> "Face forward in alternate light"
            else -> null
        }
        OwnerEnrollmentStep.NATURAL_EXPRESSION.key -> when {
            abs(yawDegrees) > 12f -> "Face forward with a relaxed expression"
            else -> null
        }
        else -> null
    }
}

@Serializable
data class OwnerFaceTemplate(
    val id: String,
    val label: String,
    val lumaVector: List<Float>,
    val edgeVector: List<Float>,
    val hogVector: List<Float> = emptyList(),
    val geometryVector: List<Float> = emptyList(),
    val deepEmbedding: List<Float> = emptyList(),
    val identityVector: List<Float> = emptyList(),
    val detectorEngine: String = ENGINE_ML_KIT,
    val enrolledAtMillis: Long,
    val qualityMetadata: FaceQualityMetadata? = null,
    val previewPhotoPath: String = "",
) {
    companion object {
        const val ENGINE_TFLITE_ML_KIT = "TFLITE_ML_KIT"
        const val ENGINE_ML_KIT = "ML_KIT_EYE_ALIGNED_CLAHE"
        const val ENGINE_LEGACY = "LEGACY_GRID"
    }
}

object OwnerFaceProfileCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(templates: List<OwnerFaceTemplate>): String {
        if (templates.isEmpty()) return ""
        return runCatching { json.encodeToString(templates) }.getOrDefault("")
    }

    fun decode(raw: String): List<OwnerFaceTemplate> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<OwnerFaceTemplate>>(raw)
                .filter {
                    it.lumaVector.size == FaceSignatureMatcher.VECTOR_LENGTH &&
                        it.edgeVector.size == FaceSignatureMatcher.VECTOR_LENGTH &&
                        (it.hogVector.isEmpty() || it.hogVector.size == FaceSignatureMatcher.HOG_VECTOR_LENGTH) &&
                        (it.geometryVector.isEmpty() || it.geometryVector.size == FaceSignatureMatcher.GEOMETRY_VECTOR_LENGTH) &&
                        (it.deepEmbedding.isEmpty() || it.deepEmbedding.size >= FaceSignatureMatcher.MIN_DEEP_EMBEDDING_LENGTH) &&
                        (it.identityVector.isEmpty() || it.identityVector.size == FaceSignatureMatcher.IDENTITY_VECTOR_LENGTH)
                }
        }.getOrDefault(emptyList())
    }
}

data class ProbeFaceFeatures(
    val lumaGrid16x16: FloatArray,
    val hogGrid24x24: FloatArray? = null,
    val lumaGrid48x48: FloatArray? = null,
    val geometryVector: List<Float> = emptyList(),
    val deepEmbedding: List<Float> = emptyList(),
    val mirroredDeepEmbedding: List<Float> = emptyList(),
    val detectorEngine: String = OwnerFaceTemplate.ENGINE_ML_KIT,
)

data class DetectedFaceVerification(
    val bestScore: Float,
    val matchedTemplateId: String,
    val faceWidthRatio: Float = 0f,
    val boxArea: Int = 0,
)

sealed interface OwnerVerificationOutcome {
    data object NoProfileEnrolled : OwnerVerificationOutcome
    data object NoClearFaceDetected : OwnerVerificationOutcome
    data class CameraObstructed(
        val reason: String,
        val isDarkCovered: Boolean = false,
    ) : OwnerVerificationOutcome
    data class OwnerMatched(
        val bestScore: Float,
        val matchedTemplateId: String,
        val thresholdUsed: Float = FaceSignatureMatcher.DEFAULT_MATCH_THRESHOLD,
        val additionalUnknownFacesCount: Int = 0,
        val totalClearFacesCount: Int = 1,
    ) : OwnerVerificationOutcome

    data class StrangerDetected(
        val bestScore: Float,
        val facesDetected: Int,
        val thresholdUsed: Float = FaceSignatureMatcher.DEFAULT_MATCH_THRESHOLD,
        val unknownFacesCount: Int = facesDetected,
        val ownerPresentInStrictMode: Boolean = false,
    ) : OwnerVerificationOutcome
}

sealed interface OwnerFaceExtractionResult {
    data class Success(val template: OwnerFaceTemplate) : OwnerFaceExtractionResult
    data object NoFaceDetected : OwnerFaceExtractionResult
    data class MultipleFacesDetected(val count: Int) : OwnerFaceExtractionResult
    data class QualityGateFailed(val reason: String) : OwnerFaceExtractionResult
    data class Error(val reason: String) : OwnerFaceExtractionResult
}

@Serializable
data class FaceBoundingBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

data class ExtractedFaceEmbedding(
    val boundingBox: FaceBoundingBox,
    val embedding: List<Float>,
    val mirroredEmbedding: List<Float> = embedding,
    val qualityScore: Float,
    val isTfliteEmbedding: Boolean,
    val detectorEngine: String,
    val candidateTemplate: OwnerFaceTemplate? = null,
)

interface FaceClusteringIndexer {
    fun scheduleIndexCapturedPhoto(
        photoId: Long,
        filePath: String,
        capturedAtMillis: Long,
    )
}

interface OwnerFaceVerifier {
    suspend fun verifyCapturedPhoto(
        filePath: String,
        templates: List<OwnerFaceTemplate>,
        threshold: Float = FaceSignatureMatcher.DEFAULT_MATCH_THRESHOLD,
        policy: MultiFacePolicy = MultiFacePolicy.OWNER_PRESENT_WINS,
    ): OwnerVerificationOutcome

    suspend fun extractFaceTemplate(
        filePath: String,
        label: String,
        nowMillis: Long = System.currentTimeMillis(),
        stepKey: String = "",
        stepTitle: String = "",
        allowRelaxedQuality: Boolean = false,
    ): OwnerFaceExtractionResult

    suspend fun extractAllFaceEmbeddings(
        filePath: String,
    ): List<ExtractedFaceEmbedding> = emptyList()

    suspend fun cropFaceAvatarToFile(
        filePath: String,
        boundingBox: FaceBoundingBox,
        outputPath: String,
    ): Boolean = false
}

interface UnlockAlertNotifier {
    fun notifyStrangerUnlock(title: String, body: String)

    fun triggerStrangerAlarm(reason: String) {}

    fun stopAlarmOnOwnerVerified() {}
}

object FaceSignatureMatcher {
    const val GRID_SIZE = 16
    const val VECTOR_LENGTH = GRID_SIZE * GRID_SIZE

    const val HOG_GRID_SIZE = 24
    const val HOG_PATCH_LENGTH = HOG_GRID_SIZE * HOG_GRID_SIZE
    const val HOG_CELL_SIZE = 6 // 24 / 6 = 4x4 cells
    const val HOG_CELLS_PER_AXIS = HOG_GRID_SIZE / HOG_CELL_SIZE
    const val HOG_BINS = 9
    const val HOG_VECTOR_LENGTH = HOG_CELLS_PER_AXIS * HOG_CELLS_PER_AXIS * HOG_BINS // 144

    const val GEOMETRY_VECTOR_LENGTH = 8
    const val MIN_DEEP_EMBEDDING_LENGTH = 64
    const val TFLITE_EMBEDDING_DIMENSION = 128
    const val DEFAULT_CLUSTER_COSINE_THRESHOLD = 0.72f

    const val IDENTITY_GRID_SIZE = 48
    const val IDENTITY_PATCH_LENGTH = IDENTITY_GRID_SIZE * IDENTITY_GRID_SIZE
    const val DOG_VECTOR_LENGTH = VECTOR_LENGTH // 256 (16x16 downsampled Tan-Triggs DoG)
    const val CSLBP_CELLS_PER_AXIS = 4
    const val CSLBP_BINS = 16
    const val CSLBP_VECTOR_LENGTH = CSLBP_CELLS_PER_AXIS * CSLBP_CELLS_PER_AXIS * CSLBP_BINS // 256
    const val IDENTITY_VECTOR_LENGTH = DOG_VECTOR_LENGTH + CSLBP_VECTOR_LENGTH // 512

    const val MIN_MATCH_THRESHOLD_PERCENT = 50
    const val DEFAULT_MATCH_THRESHOLD_PERCENT = 65
    const val MAX_MATCH_THRESHOLD_PERCENT = 90
    const val DEFAULT_MATCH_THRESHOLD = DEFAULT_MATCH_THRESHOLD_PERCENT / 100f

    const val MIN_VERIFICATION_FACE_WIDTH_RATIO = 0.15f
    const val MAX_VERIFICATION_YAW_DEGREES = 65f
    const val MAX_VERIFICATION_ROLL_DEGREES = 60f
    const val MIN_CLEAR_FACE_CONTRAST = 0.018f
    const val MIN_CLEAR_FACE_SHARPNESS = 0.004f
    const val MIN_CLEAR_FACE_LUMA = 0.045f
    const val MAX_CLEAR_FACE_LUMA = 0.955f
    const val NEAR_DUPLICATE_SIMILARITY_THRESHOLD = 0.965f

    /**
     * Maps raw L2-normalized MobileFaceNet cosine similarity to [0f..1f] confidence aligned with
     * Settings' `ownerMatchThresholdPercent` slider (50%–90%, default 65%).
     * Raw cos 0.595 -> 50%, 0.678 -> 65%, 0.733 -> 75%, 0.815 -> 90%.
     */
    fun calibrateTfliteCosineScore(rawCosine: Float): Float =
        ((rawCosine - 0.32f) / 0.55f).coerceIn(0f, 1f)

    private val ovalWeights16x16: FloatArray by lazy {
        FloatArray(VECTOR_LENGTH) { idx ->
            val x = idx % GRID_SIZE
            val y = idx / GRID_SIZE
            val dx = (x - 7.5f) / 6.2f
            val dy = (y - 7.8f) / 6.8f
            val d2 = dx * dx + dy * dy
            when {
                d2 <= 1.0f -> 1.0f
                d2 <= 1.45f -> 1.0f - ((d2 - 1.0f) / 0.45f) * 0.85f
                else -> 0.15f
            }
        }
    }

    /**
     * Contrast-Limited Adaptive Histogram Equalization (CLAHE) with bilinear tile interpolation
     * on normalized [0f..1f] luminance grids. Eliminates directional shadows and uneven room lighting
     * while clipping flat regions to prevent noise amplification.
     */
    fun applyClahe(
        lumaGrid: FloatArray,
        width: Int,
        height: Int = width,
        tilesX: Int = 4,
        tilesY: Int = 4,
        clipLimitFactor: Float = 2.2f,
        bins: Int = 64,
    ): FloatArray {
        require(lumaGrid.size == width * height) {
            "Expected ${width * height} luminance values, got ${lumaGrid.size}"
        }
        if (width < 4 || height < 4) return lumaGrid.copyOf()

        // Guard nearly-flat inputs so completely uniform patches stay flat instead of amplifying noise.
        var minVal = 1f
        var maxVal = 0f
        for (v in lumaGrid) {
            val c = v.coerceIn(0f, 1f)
            if (c < minVal) minVal = c
            if (c > maxVal) maxVal = c
        }
        if (maxVal - minVal < 1e-3f) return lumaGrid.copyOf()

        val txCount = tilesX.coerceIn(1, width)
        val tyCount = tilesY.coerceIn(1, height)
        val cdfs = Array(tyCount) { Array(txCount) { FloatArray(bins) } }

        for (ty in 0 until tyCount) {
            val yStart = (ty * height) / tyCount
            val yEnd = (((ty + 1) * height) / tyCount).coerceAtLeast(yStart + 1)
            for (tx in 0 until txCount) {
                val xStart = (tx * width) / txCount
                val xEnd = (((tx + 1) * width) / txCount).coerceAtLeast(xStart + 1)

                val hist = IntArray(bins)
                var count = 0
                for (y in yStart until yEnd) {
                    val row = y * width
                    for (x in xStart until xEnd) {
                        val norm = ((lumaGrid[row + x].coerceIn(0f, 1f) - minVal) / (maxVal - minVal))
                            .coerceIn(0f, 1f)
                        val bin = (norm * (bins - 1)).roundToInt().coerceIn(0, bins - 1)
                        hist[bin]++
                        count++
                    }
                }

                if (count == 0) continue
                val clipLimit = ((clipLimitFactor * count) / bins).roundToInt().coerceAtLeast(1)
                var excess = 0
                for (b in 0 until bins) {
                    if (hist[b] > clipLimit) {
                        excess += hist[b] - clipLimit
                        hist[b] = clipLimit
                    }
                }
                val bonus = excess / bins
                val remainder = excess % bins
                for (b in 0 until bins) {
                    hist[b] += bonus + if (b < remainder) 1 else 0
                }

                val cdf = cdfs[ty][tx]
                var cumulative = 0
                for (b in 0 until bins) {
                    cumulative += hist[b]
                    cdf[b] = cumulative.toFloat() / count.toFloat()
                }
            }
        }

        val tileW = width.toFloat() / txCount
        val tileH = height.toFloat() / tyCount
        val output = FloatArray(lumaGrid.size)

        for (y in 0 until height) {
            val fy = ((y + 0.5f) / tileH) - 0.5f
            val ty0 = fy.toInt().coerceIn(0, tyCount - 1)
            val ty1 = (ty0 + 1).coerceIn(0, tyCount - 1)
            val wy = if (ty0 == ty1) 0f else (fy - ty0).coerceIn(0f, 1f)

            for (x in 0 until width) {
                val fx = ((x + 0.5f) / tileW) - 0.5f
                val tx0 = fx.toInt().coerceIn(0, txCount - 1)
                val tx1 = (tx0 + 1).coerceIn(0, txCount - 1)
                val wx = if (tx0 == tx1) 0f else (fx - tx0).coerceIn(0f, 1f)

                val idx = y * width + x
                val norm = ((lumaGrid[idx].coerceIn(0f, 1f) - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
                val bin = (norm * (bins - 1)).roundToInt().coerceIn(0, bins - 1)

                val v00 = cdfs[ty0][tx0][bin]
                val v10 = cdfs[ty0][tx1][bin]
                val v01 = cdfs[ty1][tx0][bin]
                val v11 = cdfs[ty1][tx1][bin]

                val top = v00 * (1f - wx) + v10 * wx
                val bottom = v01 * (1f - wx) + v11 * wx
                val claheVal = top * (1f - wy) + bottom * wy
                // Blend 80% CLAHE + 20% global min-max normalized luma to keep fine micro-shading
                output[idx] = (0.80f * claheVal + 0.20f * norm).coerceIn(0f, 1f)
            }
        }
        return output
    }

    fun computeVectorsFromLumaGrid(lumaGrid16x16: FloatArray): Pair<List<Float>, List<Float>> {
        require(lumaGrid16x16.size == VECTOR_LENGTH) {
            "Expected $VECTOR_LENGTH luminance samples, got ${lumaGrid16x16.size}"
        }

        val equalized = applyClahe(lumaGrid16x16, GRID_SIZE, GRID_SIZE)
        val lumaNorm = zAndL2Normalize(equalized)

        val gradient = FloatArray(VECTOR_LENGTH)
        for (y in 0 until GRID_SIZE) {
            for (x in 0 until GRID_SIZE) {
                val left = equalized[y * GRID_SIZE + (x - 1).coerceAtLeast(0)]
                val right = equalized[y * GRID_SIZE + (x + 1).coerceAtMost(GRID_SIZE - 1)]
                val up = equalized[(y - 1).coerceAtLeast(0) * GRID_SIZE + x]
                val down = equalized[(y + 1).coerceAtMost(GRID_SIZE - 1) * GRID_SIZE + x]
                val gx = right - left
                val gy = down - up
                gradient[y * GRID_SIZE + x] = hypot(gx, gy)
            }
        }
        val edgeNorm = zAndL2Normalize(gradient)

        return lumaNorm.toList() to edgeNorm.toList()
    }

    /**
     * Computes a 144-dimension Histogram of Oriented Gradients (HOG) descriptor over 4x4 spatial cells
     * (6x6 px each) and 9 unsigned orientation bins [0..180 deg] from a CLAHE-normalized 24x24 patch.
     */
    fun computeHogDescriptor24x24(lumaPatch24x24: FloatArray): List<Float> {
        require(lumaPatch24x24.size == HOG_PATCH_LENGTH) {
            "Expected $HOG_PATCH_LENGTH luminance samples, got ${lumaPatch24x24.size}"
        }
        val equalized = applyClahe(lumaPatch24x24, HOG_GRID_SIZE, HOG_GRID_SIZE)
        val hog = FloatArray(HOG_VECTOR_LENGTH)
        val piFloat = PI.toFloat()

        for (cellY in 0 until HOG_CELLS_PER_AXIS) {
            for (cellX in 0 until HOG_CELLS_PER_AXIS) {
                val baseIndex = (cellY * HOG_CELLS_PER_AXIS + cellX) * HOG_BINS
                for (py in 0 until HOG_CELL_SIZE) {
                    val y = cellY * HOG_CELL_SIZE + py
                    val yUp = (y - 1).coerceAtLeast(0)
                    val yDown = (y + 1).coerceAtMost(HOG_GRID_SIZE - 1)
                    for (px in 0 until HOG_CELL_SIZE) {
                        val x = cellX * HOG_CELL_SIZE + px
                        val xLeft = (x - 1).coerceAtLeast(0)
                        val xRight = (x + 1).coerceAtMost(HOG_GRID_SIZE - 1)

                        val gx = equalized[y * HOG_GRID_SIZE + xRight] -
                            equalized[y * HOG_GRID_SIZE + xLeft]
                        val gy = equalized[yDown * HOG_GRID_SIZE + x] -
                            equalized[yUp * HOG_GRID_SIZE + x]

                        val magnitude = hypot(gx, gy)
                        if (magnitude <= 1e-5f) continue

                        var angleDeg = atan2(gy, gx) * (180f / piFloat)
                        if (angleDeg < 0f) angleDeg += 180f
                        if (angleDeg >= 180f) angleDeg -= 180f

                        val binFloat = (angleDeg / 20f).coerceIn(0f, HOG_BINS - 1e-4f)
                        val bin0 = binFloat.toInt()
                        val bin1 = (bin0 + 1) % HOG_BINS
                        val weight1 = binFloat - bin0
                        val weight0 = 1f - weight1

                        hog[baseIndex + bin0] += magnitude * weight0
                        hog[baseIndex + bin1] += magnitude * weight1
                    }
                }
            }
        }

        var sqSum = 0f
        for (v in hog) sqSum += v * v
        val norm = sqrt(sqSum)
        if (norm < 1e-5f) return List(HOG_VECTOR_LENGTH) { 0f }
        // Contrast-clipped L2-Hys normalization for illumination stability
        var sqClipped = 0f
        for (i in hog.indices) {
            val clipped = (hog[i] / norm).coerceAtMost(0.25f)
            hog[i] = clipped
            sqClipped += clipped * clipped
        }
        val norm2 = sqrt(sqClipped)
        if (norm2 < 1e-5f) return List(HOG_VECTOR_LENGTH) { 0f }
        for (i in hog.indices) {
            hog[i] = hog[i] / norm2
        }
        return hog.toList()
    }

    /**
     * Computes a 512-D lighting-invariant, identity-discriminative facial descriptor from a 48x48
     * eye-aligned luminance patch:
     * - 256-D oval-masked Tan-Triggs Difference-of-Gaussians (DoG) map removing low-frequency room lighting
     *   and average-face shading so individual eye/brow/nose/mouth contours stand out cleanly.
     * - 256-D weighted Center-Symmetric Local Binary Pattern (CS-LBP) histogram over 4x4 inner facial cells.
     */
    fun computeIdentityDescriptor48x48(lumaPatch48x48: FloatArray): List<Float> {
        require(lumaPatch48x48.size == IDENTITY_PATCH_LENGTH) {
            "Expected $IDENTITY_PATCH_LENGTH luminance samples, got ${lumaPatch48x48.size}"
        }
        val n = IDENTITY_GRID_SIZE
        val blurSmall = FloatArray(IDENTITY_PATCH_LENGTH)
        val blurLarge = FloatArray(IDENTITY_PATCH_LENGTH)

        // Pass 1: 3x3 Gaussian-weighted smoothing (sigma ~0.85)
        for (y in 0 until n) {
            val yUp = (y - 1).coerceAtLeast(0)
            val yDown = (y + 1).coerceAtMost(n - 1)
            for (x in 0 until n) {
                val xLeft = (x - 1).coerceAtLeast(0)
                val xRight = (x + 1).coerceAtMost(n - 1)
                val c = 4f * lumaPatch48x48[y * n + x]
                val axial = 2f * (
                    lumaPatch48x48[y * n + xLeft] +
                        lumaPatch48x48[y * n + xRight] +
                        lumaPatch48x48[yUp * n + x] +
                        lumaPatch48x48[yDown * n + x]
                    )
                val diag = lumaPatch48x48[yUp * n + xLeft] +
                    lumaPatch48x48[yUp * n + xRight] +
                    lumaPatch48x48[yDown * n + xLeft] +
                    lumaPatch48x48[yDown * n + xRight]
                blurSmall[y * n + x] = (c + axial + diag) / 16f
            }
        }

        // Pass 2: 9x9 separable box blur to strip global illumination and shared face-brightness envelope
        val horiz = FloatArray(IDENTITY_PATCH_LENGTH)
        for (y in 0 until n) {
            val row = y * n
            for (x in 0 until n) {
                var sum = 0f
                for (dx in -4..4) {
                    sum += lumaPatch48x48[row + (x + dx).coerceIn(0, n - 1)]
                }
                horiz[row + x] = sum / 9f
            }
        }
        for (y in 0 until n) {
            for (x in 0 until n) {
                var sum = 0f
                for (dy in -4..4) {
                    sum += horiz[(y + dy).coerceIn(0, n - 1) * n + x]
                }
                blurLarge[y * n + x] = sum / 9f
            }
        }

        val rawDog = FloatArray(IDENTITY_PATCH_LENGTH)
        var sqDog = 0f
        for (i in rawDog.indices) {
            val d = blurSmall[i] - blurLarge[i]
            rawDog[i] = d
            sqDog += d * d
        }
        val rmsDog = sqrt(sqDog / rawDog.size).coerceAtLeast(1e-4f)
        val scale = 1.6f * rmsDog

        // Tanh compression + elliptical inner-face mask (zeros out wall/hair corners)
        val maskedDog = FloatArray(IDENTITY_PATCH_LENGTH)
        for (y in 0 until n) {
            val dy = (y - 25.0f) / 19.5f
            for (x in 0 until n) {
                val dx = (x - 23.5f) / 16.5f
                val d2 = dx * dx + dy * dy
                val mask = when {
                    d2 <= 1.0f -> 1.0f
                    d2 <= 1.25f -> 1.0f - ((d2 - 1.0f) / 0.25f)
                    else -> 0.0f
                }
                val idx = y * n + x
                val compressed = tanh((rawDog[idx] / scale).toDouble()).toFloat()
                maskedDog[idx] = compressed * mask
            }
        }

        val dog16 = FloatArray(DOG_VECTOR_LENGTH)
        for (gy in 0 until GRID_SIZE) {
            val sy0 = gy * 3
            for (gx in 0 until GRID_SIZE) {
                val sx0 = gx * 3
                var sum = 0f
                for (yy in sy0 until sy0 + 3) {
                    val row = yy * n
                    for (xx in sx0 until sx0 + 3) {
                        sum += maskedDog[row + xx]
                    }
                }
                dog16[gy * GRID_SIZE + gx] = sum / 9f
            }
        }
        val dogNorm = zAndL2Normalize(dog16)

        // Part 2: Weighted Inner-Face CS-LBP (4x4 spatial cells x 16 pattern bins = 256)
        // Mildly 3x3 Gaussian-smooth the CLAHE patch before CS-LBP so camera sensor / JPEG grain
        // does not flip binary comparisons on real low-light unlock photos.
        val equalizedRaw48 = applyClahe(lumaPatch48x48, n, n, tilesX = 6, tilesY = 6)
        val equalized48 = FloatArray(IDENTITY_PATCH_LENGTH)
        for (y in 0 until n) {
            val yUp = (y - 1).coerceAtLeast(0)
            val yDown = (y + 1).coerceAtMost(n - 1)
            for (x in 0 until n) {
                val xLeft = (x - 1).coerceAtLeast(0)
                val xRight = (x + 1).coerceAtMost(n - 1)
                val c = 4f * equalizedRaw48[y * n + x]
                val axial = 2f * (
                    equalizedRaw48[y * n + xLeft] +
                        equalizedRaw48[y * n + xRight] +
                        equalizedRaw48[yUp * n + x] +
                        equalizedRaw48[yDown * n + x]
                    )
                val diag = equalizedRaw48[yUp * n + xLeft] +
                    equalizedRaw48[yUp * n + xRight] +
                    equalizedRaw48[yDown * n + xLeft] +
                    equalizedRaw48[yDown * n + xRight]
                equalized48[y * n + x] = (c + axial + diag) / 16f
            }
        }
        val csLbp = FloatArray(CSLBP_VECTOR_LENGTH)
        val cellSize = 9 // 4 * 9 = 36 inner box [6 until 42]
        val startOffset = 6
        val thresh = 0.014f

        for (cy in 0 until CSLBP_CELLS_PER_AXIS) {
            val rowWeight = when (cy) {
                0 -> 1.15f // Eyebrow / upper bridge
                1 -> 1.35f // Eyes & bridge
                2 -> 1.10f // Nose & upper cheeks
                else -> 1.20f // Mouth & chin
            }
            for (cx in 0 until CSLBP_CELLS_PER_AXIS) {
                val colWeight = if (cx == 1 || cx == 2) 1.15f else 0.85f
                val cellWeight = rowWeight * colWeight
                val baseBin = (cy * CSLBP_CELLS_PER_AXIS + cx) * CSLBP_BINS
                val y0 = startOffset + cy * cellSize
                val x0 = startOffset + cx * cellSize
                for (py in 0 until cellSize) {
                    val y = y0 + py
                    for (px in 0 until cellSize) {
                        val x = x0 + px
                        var code = 0
                        if (equalized48[y * n + (x + 2)] - equalized48[y * n + (x - 2)] > thresh) code = code or 1
                        if (equalized48[(y + 2) * n + (x + 2)] - equalized48[(y - 2) * n + (x - 2)] > thresh) code = code or 2
                        if (equalized48[(y + 2) * n + x] - equalized48[(y - 2) * n + x] > thresh) code = code or 4
                        if (equalized48[(y + 2) * n + (x - 2)] - equalized48[(y - 2) * n + (x + 2)] > thresh) code = code or 8
                        csLbp[baseBin + code] += cellWeight
                    }
                }
            }
        }
        val csLbpCentered = zAndL2Normalize(csLbp)

        return buildList(IDENTITY_VECTOR_LENGTH) {
            for (v in dogNorm) add(v)
            for (v in csLbpCentered) add(v)
        }
    }

    fun mirrorGrid(grid: FloatArray, width: Int): FloatArray {
        require(grid.size == width * width) {
            "Expected ${width * width} samples, got ${grid.size}"
        }
        val mirrored = FloatArray(grid.size)
        for (y in 0 until width) {
            val rowOffset = y * width
            for (x in 0 until width) {
                mirrored[rowOffset + x] = grid[rowOffset + (width - 1 - x)]
            }
        }
        return mirrored
    }

    fun mirror16x16(lumaGrid16x16: FloatArray): FloatArray = mirrorGrid(lumaGrid16x16, GRID_SIZE)

    fun mirrorGeometryVector(geometry: List<Float>): List<Float> {
        if (geometry.size != GEOMETRY_VECTOR_LENGTH) return geometry
        val copy = geometry.toMutableList()
        val leftSym = copy[6]
        val rightSym = copy[7]
        copy[6] = rightSym
        copy[7] = leftSym
        return copy
    }

    fun computeIlluminationStats(grid: FloatArray): Pair<Float, Float> {
        if (grid.isEmpty()) return 0f to 0f
        var sum = 0f
        for (v in grid) sum += v
        val mean = sum / grid.size
        var sq = 0f
        for (v in grid) {
            val d = v - mean
            sq += d * d
        }
        return mean to sqrt(sq / grid.size)
    }

    fun computeGradientSharpness(
        lumaGrid: FloatArray,
        width: Int,
        height: Int = width,
    ): Float {
        if (lumaGrid.size != width * height || width < 3 || height < 3) return 0f
        var sumGrad = 0f
        var count = 0
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val gx = lumaGrid[row + x + 1] - lumaGrid[row + x - 1]
                val gy = lumaGrid[(y + 1) * width + x] - lumaGrid[(y - 1) * width + x]
                sumGrad += hypot(gx, gy)
                count++
            }
        }
        return if (count > 0) sumGrad / count.toFloat() else 0f
    }

    /**
     * Rejects tiny background faces (< 15% of frame width), occluded/dark lenses, blown-out glare,
     * motion blur, and extreme head angles so non-clear faces neither false-match nor trigger
     * spurious StrangerDetected alerts.
     */
    fun isClearVerificationFace(
        faceBoxWidthPx: Int,
        frameWidthPx: Int,
        yawDegrees: Float,
        rollDegrees: Float,
        lumaGrid: FloatArray,
        gridSide: Int = GRID_SIZE,
    ): Boolean {
        if (frameWidthPx <= 0 || faceBoxWidthPx <= 0) return false
        val widthRatio = faceBoxWidthPx.toFloat() / frameWidthPx.toFloat()
        if (widthRatio < MIN_VERIFICATION_FACE_WIDTH_RATIO) return false
        if (abs(yawDegrees) > MAX_VERIFICATION_YAW_DEGREES) return false
        if (abs(rollDegrees) > MAX_VERIFICATION_ROLL_DEGREES) return false

        val (meanLuma, contrast) = computeIlluminationStats(lumaGrid)
        if (meanLuma < MIN_CLEAR_FACE_LUMA || meanLuma > MAX_CLEAR_FACE_LUMA) return false
        if (contrast < MIN_CLEAR_FACE_CONTRAST) return false

        val sharpness = computeGradientSharpness(lumaGrid, gridSide, gridSide)
        return sharpness >= MIN_CLEAR_FACE_SHARPNESS
    }

    fun findNearDuplicateTemplate(
        candidate: OwnerFaceTemplate,
        existing: List<OwnerFaceTemplate>,
    ): OwnerFaceTemplate? {
        val candidateKey = candidate.qualityMetadata?.angleStepKey.orEmpty()
        for (other in existing) {
            val otherKey = other.qualityMetadata?.angleStepKey.orEmpty()
            // Re-capturing the exact same enrollment step intentionally replaces it.
            if (candidateKey.isNotBlank() && otherKey == candidateKey) continue

            val useDeep = candidate.deepEmbedding.size >= MIN_DEEP_EMBEDDING_LENGTH &&
                other.deepEmbedding.size == candidate.deepEmbedding.size
            val useIdentity = candidate.identityVector.size == IDENTITY_VECTOR_LENGTH &&
                other.identityVector.size == IDENTITY_VECTOR_LENGTH
            val similarity = when {
                useDeep -> {
                    val cos = cosineSimilaritySigned(candidate.deepEmbedding, other.deepEmbedding)
                    ((cos + 0.15f) / 0.80f).coerceIn(0f, 1f)
                }
                useIdentity -> {
                    val dogCos = cosineSimilarity(
                        candidate.identityVector.subList(0, DOG_VECTOR_LENGTH),
                        other.identityVector.subList(0, DOG_VECTOR_LENGTH),
                    )
                    val lbpCos = cosineSimilarity(
                        candidate.identityVector.subList(DOG_VECTOR_LENGTH, IDENTITY_VECTOR_LENGTH),
                        other.identityVector.subList(DOG_VECTOR_LENGTH, IDENTITY_VECTOR_LENGTH),
                    )
                    val hogCos = if (candidate.hogVector.size == HOG_VECTOR_LENGTH &&
                        other.hogVector.size == HOG_VECTOR_LENGTH
                    ) {
                        centeredHogSimilarity(candidate.hogVector, other.hogVector)
                    } else {
                        dogCos
                    }
                    (0.45f * dogCos + 0.30f * lbpCos + 0.25f * hogCos).coerceIn(0f, 1f)
                }
                else -> {
                    val lumaCos = ovalMaskedCosine16(candidate.lumaVector, other.lumaVector)
                    val edgeCos = ovalMaskedCosine16(candidate.edgeVector, other.edgeVector)
                    val hasHog = candidate.hogVector.size == HOG_VECTOR_LENGTH &&
                        other.hogVector.size == HOG_VECTOR_LENGTH
                    if (hasHog) {
                        val hogCos = centeredHogSimilarity(candidate.hogVector, other.hogVector)
                        (0.32f * lumaCos + 0.24f * edgeCos + 0.44f * hogCos).coerceIn(0f, 1f)
                    } else {
                        (0.58f * lumaCos + 0.42f * edgeCos).coerceIn(0f, 1f)
                    }
                }
            }

            if (similarity < NEAR_DUPLICATE_SIMILARITY_THRESHOLD) continue

            val candMeta = candidate.qualityMetadata
            val otherMeta = other.qualityMetadata
            val samePoseAndLight = if (candMeta != null && otherMeta != null) {
                abs(candMeta.yawDegrees - otherMeta.yawDegrees) <= 4.5f &&
                    abs(candMeta.rollDegrees - otherMeta.rollDegrees) <= 4.5f &&
                    abs(candMeta.illuminationMean - otherMeta.illuminationMean) <= 0.05f
            } else {
                similarity >= 0.985f
            }
            if (samePoseAndLight) {
                return other
            }
        }
        return null
    }

    fun scoreTemplateEnsemble(
        probeLuma: List<Float>,
        probeEdge: List<Float>,
        probeHog: List<Float>,
        probeGeometry: List<Float>,
        template: OwnerFaceTemplate,
        probeDeep: List<Float> = emptyList(),
        probeIdentity: List<Float> = emptyList(),
    ): Float {
        val hasDeep = probeDeep.size >= MIN_DEEP_EMBEDDING_LENGTH &&
            template.deepEmbedding.size == probeDeep.size
        val deepScore = if (hasDeep) {
            val rawCos = cosineSimilaritySigned(probeDeep, template.deepEmbedding)
            calibrateTfliteCosineScore(rawCos)
        } else {
            null
        }

        val hasClassicVectors = probeLuma.size == VECTOR_LENGTH &&
            probeEdge.size == VECTOR_LENGTH &&
            template.lumaVector.size == VECTOR_LENGTH &&
            template.edgeVector.size == VECTOR_LENGTH
        val hasIdentity = probeIdentity.size == IDENTITY_VECTOR_LENGTH &&
            template.identityVector.size == IDENTITY_VECTOR_LENGTH

        val structuralScore = if (hasClassicVectors) {
            val lumaCosine = ovalMaskedCosine16(probeLuma, template.lumaVector)
            val edgeCosine = ovalMaskedCosine16(probeEdge, template.edgeVector)
            val hasHog = probeHog.size == HOG_VECTOR_LENGTH && template.hogVector.size == HOG_VECTOR_LENGTH
            val hasGeometry = probeGeometry.size == GEOMETRY_VECTOR_LENGTH &&
                template.geometryVector.size == GEOMETRY_VECTOR_LENGTH
            val hogCosine = if (hasHog) centeredHogSimilarity(probeHog, template.hogVector) else 0f
            val geomSimilarity = if (hasGeometry) rbfGeometrySimilarity(probeGeometry, template.geometryVector) else 0f

            if (hasIdentity) {
                val dogCosine = cosineSimilarity(
                    probeIdentity.subList(0, DOG_VECTOR_LENGTH),
                    template.identityVector.subList(0, DOG_VECTOR_LENGTH),
                )
                val csLbpCosine = cosineSimilarity(
                    probeIdentity.subList(DOG_VECTOR_LENGTH, IDENTITY_VECTOR_LENGTH),
                    template.identityVector.subList(DOG_VECTOR_LENGTH, IDENTITY_VECTOR_LENGTH),
                )
                val rawIdentityBlend = when {
                    hasHog && hasGeometry ->
                        (0.36f * dogCosine) +
                            (0.22f * csLbpCosine) +
                            (0.22f * hogCosine) +
                            (0.10f * lumaCosine) +
                            (0.10f * geomSimilarity)
                    hasHog ->
                        (0.38f * dogCosine) +
                            (0.24f * csLbpCosine) +
                            (0.26f * hogCosine) +
                            (0.12f * lumaCosine)
                    hasGeometry ->
                        (0.44f * dogCosine) +
                            (0.26f * csLbpCosine) +
                            (0.16f * lumaCosine) +
                            (0.14f * geomSimilarity)
                    else ->
                        (0.50f * dogCosine) +
                            (0.34f * csLbpCosine) +
                            (0.16f * lumaCosine)
                }.coerceIn(0f, 1f)
                // Balanced calibration: keeps strangers below ~62% while preventing real-world
                // angle/lighting shifts on the Owner from collapsing below threshold.
                (rawIdentityBlend / 0.84f).coerceIn(0f, 1f)
            } else {
                when {
                    hasHog && hasGeometry ->
                        (0.24f * lumaCosine) +
                            (0.18f * edgeCosine) +
                            (0.36f * hogCosine) +
                            (0.22f * geomSimilarity)
                    hasHog ->
                        (0.30f * lumaCosine) +
                            (0.22f * edgeCosine) +
                            (0.48f * hogCosine)
                    else ->
                        (0.58f * lumaCosine) + (0.42f * edgeCosine)
                }.coerceIn(0f, 1f)
            }
        } else {
            0f
        }

        // Prioritize the TFLite deep embedding whenever mobile_face_net.tflite is available on both
        // template and probe; keep the pure-Kotlin structural ensemble strictly as fallback.
        val score = deepScore ?: structuralScore
        return score.coerceIn(0f, 1f)
    }

    fun scoreProbeAgainstTemplates(
        probe: ProbeFaceFeatures,
        templates: List<OwnerFaceTemplate>,
    ): Pair<Float, String> {
        if (templates.isEmpty()) return 0f to ""

        val (directLuma, directEdge) = computeVectorsFromLumaGrid(probe.lumaGrid16x16)
        val mirroredGrid16 = mirror16x16(probe.lumaGrid16x16)
        val (mirroredLuma, mirroredEdge) = computeVectorsFromLumaGrid(mirroredGrid16)

        val directHog = probe.hogGrid24x24?.takeIf { it.size == HOG_PATCH_LENGTH }
            ?.let { computeHogDescriptor24x24(it) }
            ?: emptyList()
        val mirroredHog = probe.hogGrid24x24?.takeIf { it.size == HOG_PATCH_LENGTH }
            ?.let { computeHogDescriptor24x24(mirrorGrid(it, HOG_GRID_SIZE)) }
            ?: emptyList()

        val valid48 = probe.lumaGrid48x48?.takeIf { it.size == IDENTITY_PATCH_LENGTH }
        val directIdentity = valid48?.let { computeIdentityDescriptor48x48(it) }.orEmpty()
        val mirroredIdentity = valid48?.let { computeIdentityDescriptor48x48(mirrorGrid(it, IDENTITY_GRID_SIZE)) }.orEmpty()

        val mirroredGeometry = mirrorGeometryVector(probe.geometryVector)
        val mirroredDeep = probe.mirroredDeepEmbedding.ifEmpty { probe.deepEmbedding }

        var bestScore = 0f
        var bestTemplateId = ""
        for (template in templates) {
            val directScore = scoreTemplateEnsemble(
                probeLuma = directLuma,
                probeEdge = directEdge,
                probeHog = directHog,
                probeGeometry = probe.geometryVector,
                template = template,
                probeDeep = probe.deepEmbedding,
                probeIdentity = directIdentity,
            )
            val mirroredScore = scoreTemplateEnsemble(
                probeLuma = mirroredLuma,
                probeEdge = mirroredEdge,
                probeHog = mirroredHog,
                probeGeometry = mirroredGeometry,
                template = template,
                probeDeep = mirroredDeep,
                probeIdentity = mirroredIdentity,
            )
            val candidateScore = maxOf(directScore, mirroredScore)
            if (candidateScore > bestScore) {
                bestScore = candidateScore
                bestTemplateId = template.id
            }
        }
        return bestScore to bestTemplateId
    }

    fun matchAgainstTemplates(
        probeLuma16x16: FloatArray,
        templates: List<OwnerFaceTemplate>,
        facesDetected: Int = 1,
        threshold: Float = DEFAULT_MATCH_THRESHOLD,
        probeHog24x24: FloatArray? = null,
        probeGeometry: List<Float> = emptyList(),
    ): OwnerVerificationOutcome {
        return matchFeaturesAgainstTemplates(
            probe = ProbeFaceFeatures(
                lumaGrid16x16 = probeLuma16x16,
                hogGrid24x24 = probeHog24x24,
                geometryVector = probeGeometry,
            ),
            templates = templates,
            facesDetected = facesDetected,
            threshold = threshold,
        )
    }

    fun matchFeaturesAgainstTemplates(
        probe: ProbeFaceFeatures,
        templates: List<OwnerFaceTemplate>,
        facesDetected: Int = 1,
        threshold: Float = DEFAULT_MATCH_THRESHOLD,
    ): OwnerVerificationOutcome {
        if (templates.isEmpty()) return OwnerVerificationOutcome.NoProfileEnrolled

        val clampedThreshold = threshold.coerceIn(
            MIN_MATCH_THRESHOLD_PERCENT / 100f,
            MAX_MATCH_THRESHOLD_PERCENT / 100f,
        )

        val (bestScore, bestTemplateId) = scoreProbeAgainstTemplates(probe, templates)

        return if (bestScore >= clampedThreshold && bestTemplateId.isNotEmpty()) {
            OwnerVerificationOutcome.OwnerMatched(
                bestScore = bestScore,
                matchedTemplateId = bestTemplateId,
                thresholdUsed = clampedThreshold,
                additionalUnknownFacesCount = 0,
                totalClearFacesCount = facesDetected.coerceAtLeast(1),
            )
        } else {
            OwnerVerificationOutcome.StrangerDetected(
                bestScore = bestScore,
                facesDetected = facesDetected,
                thresholdUsed = clampedThreshold,
                unknownFacesCount = facesDetected.coerceAtLeast(1),
                ownerPresentInStrictMode = false,
            )
        }
    }

    /**
     * Evaluates ALL independently-scored clear faces from a single frame regardless of bounding-box
     * size or ML Kit return ordering.
     * - Under [MultiFacePolicy.OWNER_PRESENT_WINS]: if ANY clear face meets [threshold], returns
     *   [OwnerVerificationOutcome.OwnerMatched] with `additionalUnknownFacesCount` equal to the
     *   count of remaining clear faces below threshold.
     * - Under [MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER]: if ANY clear face scores below [threshold],
     *   returns [OwnerVerificationOutcome.StrangerDetected] even if the owner is also present.
     */
    fun evaluateFrameFaces(
        faceScores: List<DetectedFaceVerification>,
        threshold: Float = DEFAULT_MATCH_THRESHOLD,
        policy: MultiFacePolicy = MultiFacePolicy.OWNER_PRESENT_WINS,
    ): OwnerVerificationOutcome {
        if (faceScores.isEmpty()) return OwnerVerificationOutcome.NoClearFaceDetected

        val clampedThreshold = threshold.coerceIn(
            MIN_MATCH_THRESHOLD_PERCENT / 100f,
            MAX_MATCH_THRESHOLD_PERCENT / 100f,
        )

        val ownerFaces = faceScores.filter {
            it.bestScore >= clampedThreshold && it.matchedTemplateId.isNotEmpty()
        }
        val unknownFaces = faceScores.filter {
            it.bestScore < clampedThreshold || it.matchedTemplateId.isEmpty()
        }

        if (ownerFaces.isNotEmpty()) {
            val bestOwner = ownerFaces.maxBy { it.bestScore }
            if (policy == MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER && unknownFaces.isNotEmpty()) {
                val highestUnknown = unknownFaces.maxBy { it.bestScore }
                return OwnerVerificationOutcome.StrangerDetected(
                    bestScore = highestUnknown.bestScore,
                    facesDetected = faceScores.size,
                    thresholdUsed = clampedThreshold,
                    unknownFacesCount = unknownFaces.size,
                    ownerPresentInStrictMode = true,
                )
            }
            return OwnerVerificationOutcome.OwnerMatched(
                bestScore = bestOwner.bestScore,
                matchedTemplateId = bestOwner.matchedTemplateId,
                thresholdUsed = clampedThreshold,
                additionalUnknownFacesCount = unknownFaces.size,
                totalClearFacesCount = faceScores.size,
            )
        }

        val bestUnknown = faceScores.maxBy { it.bestScore }
        return OwnerVerificationOutcome.StrangerDetected(
            bestScore = bestUnknown.bestScore,
            facesDetected = faceScores.size,
            thresholdUsed = clampedThreshold,
            unknownFacesCount = faceScores.size,
            ownerPresentInStrictMode = false,
        )
    }

    /**
     * Pools verification outcomes across a multi-frame unlock burst according to [policy].
     * - [MultiFacePolicy.OWNER_PRESENT_WINS]: any frame matching the owner wins (preferring highest
     *   score); no intruder photo is kept.
     * - [MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER]: if any frame flagged a clear unrecognized face
     *   alongside the owner (or only strangers appeared across all frames), [StrangerDetected] wins.
     * - If no frame contained a clear human face, returns [OwnerVerificationOutcome.NoClearFaceDetected]
     *   so covered-camera or pitch-dark frames never trigger false intruder alerts.
     */
    fun poolBurstVerificationOutcomes(
        frameOutcomes: List<Pair<String, OwnerVerificationOutcome>>,
        threshold: Float = DEFAULT_MATCH_THRESHOLD,
        policy: MultiFacePolicy = MultiFacePolicy.OWNER_PRESENT_WINS,
    ): Pair<OwnerVerificationOutcome, String?> {
        if (frameOutcomes.isEmpty()) return OwnerVerificationOutcome.NoClearFaceDetected to null

        if (policy == MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER) {
            val strictViolation = frameOutcomes
                .mapNotNull { (path, out) ->
                    (out as? OwnerVerificationOutcome.StrangerDetected)
                        ?.takeIf { it.ownerPresentInStrictMode }
                        ?.let { path to it }
                }
                .maxByOrNull { it.second.bestScore }
            if (strictViolation != null) {
                return strictViolation.second to strictViolation.first
            }
        }

        val bestMatch = frameOutcomes
            .mapNotNull { (path, out) -> (out as? OwnerVerificationOutcome.OwnerMatched)?.let { path to it } }
            .maxWithOrNull(
                compareBy<Pair<String, OwnerVerificationOutcome.OwnerMatched>> { it.second.bestScore }
                    .thenBy { it.second.additionalUnknownFacesCount }
            )
        if (bestMatch != null) {
            return bestMatch.second to bestMatch.first
        }

        val bestStranger = frameOutcomes
            .mapNotNull { (path, out) -> (out as? OwnerVerificationOutcome.StrangerDetected)?.let { path to it } }
            .maxByOrNull { it.second.bestScore }
        if (bestStranger != null) {
            return bestStranger.second to bestStranger.first
        }

        if (frameOutcomes.any { it.second is OwnerVerificationOutcome.NoProfileEnrolled }) {
            return OwnerVerificationOutcome.NoProfileEnrolled to frameOutcomes.firstOrNull()?.first
        }

        val obstructedFrame = frameOutcomes
            .mapNotNull { (path, out) -> (out as? OwnerVerificationOutcome.CameraObstructed)?.let { path to it } }
            .firstOrNull()
        if (obstructedFrame != null) {
            return obstructedFrame.second to obstructedFrame.first
        }
        return OwnerVerificationOutcome.NoClearFaceDetected to null
    }

    /**
     * Classifies whether a full captured frame indicates deliberate front-camera lens occlusion
     * (e.g., hand/finger placed over the camera or pressed flat face-down against a surface)
     * when zero faces were detected.
     */
    fun detectVisualObstruction(
        meanLuma: Float,
        lumaStdDev: Float,
        meanEdgeEnergy: Float,
        warmSkinRatio: Float,
    ): String? = when {
        meanLuma < 0.14f && lumaStdDev < 0.10f && meanEdgeEnergy < 0.025f ->
            "Front camera lens covered or blocked (dark occluded frame)."
        lumaStdDev < 0.065f && meanEdgeEnergy < 0.018f ->
            "Front camera view obstructed against a flat surface or hand."
        warmSkinRatio >= 0.45f && meanEdgeEnergy < 0.032f ->
            "Close-up hand/finger obstruction detected over front camera lens."
        else -> null
    }

    private fun zAndL2Normalize(values: FloatArray): FloatArray {
        val n = values.size.toFloat()
        var sum = 0f
        for (v in values) sum += v
        val mean = sum / n

        var sqSum = 0f
        val centered = FloatArray(values.size)
        for (i in values.indices) {
            val diff = values[i] - mean
            centered[i] = diff
            sqSum += diff * diff
        }
        val norm = sqrt(sqSum)
        if (norm < 1e-5f) {
            return FloatArray(values.size)
        }
        for (i in centered.indices) {
            centered[i] = centered[i] / norm
        }
        return centered
    }

    fun l2NormalizeList(values: List<Float>): List<Float> {
        if (values.isEmpty()) return emptyList()
        var sq = 0f
        for (v in values) sq += v * v
        val norm = sqrt(sq)
        if (norm < 1e-6f) return List(values.size) { 0f }
        return List(values.size) { i -> values[i] / norm }
    }

    fun averageAndNormalizeEmbeddings(vectors: List<List<Float>>): List<Float> {
        val valid = vectors.filter { it.isNotEmpty() }
        if (valid.isEmpty()) return emptyList()
        val dim = valid.first().size
        val accum = FloatArray(dim)
        var count = 0
        for (vec in valid) {
            if (vec.size != dim) continue
            for (i in 0 until dim) {
                accum[i] += vec[i]
            }
            count++
        }
        if (count == 0) return emptyList()
        for (i in 0 until dim) accum[i] /= count.toFloat()
        return l2NormalizeList(accum.toList())
    }

    /**
     * Deterministic fallback 128-D L2-normalized embedding built from 512-D DoG/CS-LBP identity
     * descriptor (plus optional 144-D HOG / 256-D luma) when `mobile_face_net.tflite` is not bundled.
     */
    fun foldIdentityTo128D(
        identity512: List<Float>,
        hog144: List<Float> = emptyList(),
        luma256: List<Float> = emptyList(),
    ): List<Float> {
        val out = FloatArray(TFLITE_EMBEDDING_DIMENSION)
        if (identity512.size == IDENTITY_VECTOR_LENGTH) {
            // Fold 256-D DoG (4:1 -> 64) + 256-D CS-LBP (4:1 -> 64) with slight HOG emphasis
            for (i in 0 until 64) {
                val dogSlice = (identity512[i * 4] + identity512[i * 4 + 1] + identity512[i * 4 + 2] + identity512[i * 4 + 3]) * 0.25f
                val lbpBase = DOG_VECTOR_LENGTH + i * 4
                val lbpSlice = (identity512[lbpBase] + identity512[lbpBase + 1] + identity512[lbpBase + 2] + identity512[lbpBase + 3]) * 0.25f
                out[i] = dogSlice
                out[64 + i] = lbpSlice * 0.85f
            }
        } else if (luma256.size == VECTOR_LENGTH) {
            for (i in 0 until TFLITE_EMBEDDING_DIMENSION) {
                out[i] = (luma256[i * 2] + luma256[i * 2 + 1]) * 0.5f
            }
        }
        if (hog144.size == HOG_VECTOR_LENGTH) {
            for (i in hog144.indices) {
                out[i % TFLITE_EMBEDDING_DIMENSION] += hog144[i] * 0.35f
            }
        }
        return l2NormalizeList(out.toList())
    }

    private fun cosineSimilarity(a: List<Float>, b: List<Float>): Float =
        cosineSimilaritySigned(a, b).coerceIn(0f, 1f)

    fun cosineSimilaritySigned(a: List<Float>, b: List<Float>): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        var magA = 0f
        var magB = 0f
        for (i in a.indices) {
            val av = a[i]
            val bv = b[i]
            dot += av * bv
            magA += av * av
            magB += bv * bv
        }
        val denom = sqrt(magA) * sqrt(magB)
        if (denom < 1e-5f) return 0f
        return (dot / denom).coerceIn(-1f, 1f)
    }

    private fun ovalMaskedCosine16(a: List<Float>, b: List<Float>): Float {
        if (a.size != VECTOR_LENGTH || b.size != VECTOR_LENGTH) return cosineSimilarity(a, b)
        val w = ovalWeights16x16
        val wa = FloatArray(VECTOR_LENGTH) { idx -> a[idx] * w[idx] }
        val wb = FloatArray(VECTOR_LENGTH) { idx -> b[idx] * w[idx] }
        val na = zAndL2Normalize(wa)
        val nb = zAndL2Normalize(wb)
        var dot = 0f
        for (i in 0 until VECTOR_LENGTH) dot += na[i] * nb[i]
        return dot.coerceIn(0f, 1f)
    }

    private fun centeredHogSimilarity(a: List<Float>, b: List<Float>): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        val na = zAndL2Normalize(a.toFloatArray())
        val nb = zAndL2Normalize(b.toFloatArray())
        var dot = 0f
        for (i in na.indices) dot += na[i] * nb[i]
        return dot.coerceIn(0f, 1f)
    }

    private fun rbfGeometrySimilarity(a: List<Float>, b: List<Float>): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var sqDist = 0f
        for (i in a.indices) {
            val d = a[i] - b[i]
            sqDist += d * d
        }
        val rms = sqrt(sqDist / a.size)
        // Calibrated RBF allowing natural expression/pitch drift on Owner while rejecting distinct proportions
        return exp(-(rms * rms) / 0.028f).coerceIn(0f, 1f)
    }
}

