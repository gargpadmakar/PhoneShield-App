package com.padmakar.phonesehield.core.camera

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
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
        badgeLabel = "Step 1/5 • Straight Front",
        instruction = "Look straight at the front camera in clear, even light with both eyes open (face >= 25% width).",
    ),
    SLIGHT_LEFT(
        key = "slight_left",
        shortTitle = "Slight Left",
        badgeLabel = "Step 2/5 • Slight Left",
        instruction = "Turn your head slightly left (~10–15°, within ±18°) while keeping both eyes clearly open.",
    ),
    SLIGHT_RIGHT(
        key = "slight_right",
        shortTitle = "Slight Right",
        badgeLabel = "Step 3/5 • Slight Right",
        instruction = "Turn your head slightly right (~10–15°, within ±18°) while keeping both eyes clearly open.",
    ),
    DIFFERENT_LIGHTING(
        key = "diff_lighting",
        shortTitle = "Alt Lighting",
        badgeLabel = "Step 4/5 • Different Light",
        instruction = "Move to warmer, dimmer, or side lighting so unlocks stay reliable indoors and outdoors.",
    ),
    NATURAL_EXPRESSION(
        key = "expression",
        shortTitle = "Expression",
        badgeLabel = "Step 5/5 • Expression",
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

    fun evaluate(
        facesDetected: Int,
        faceBoxWidthPx: Int,
        frameWidthPx: Int,
        yawDegrees: Float,
        rollDegrees: Float,
        leftEyeOpenProb: Float?,
        rightEyeOpenProb: Float?,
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

        val widthRatio = faceBoxWidthPx.toFloat() / frameWidthPx.toFloat()
        if (widthRatio < MIN_FACE_WIDTH_RATIO) {
            val pct = (widthRatio * 100f).roundToInt()
            return FaceEnrollmentQualityResult.Rejected(
                "Move closer to the camera so your face fills at least 25% of frame width (currently $pct%)."
            )
        }

        if (abs(yawDegrees) > MAX_HEAD_YAW_DEGREES || abs(rollDegrees) > MAX_HEAD_ROLL_DEGREES) {
            return FaceEnrollmentQualityResult.Rejected(
                "Keep head yaw and tilt within ±18° (yaw ${yawDegrees.roundToInt()}°, roll ${rollDegrees.roundToInt()}°)."
            )
        }

        val leftOpen = leftEyeOpenProb ?: -1f
        val rightOpen = rightEyeOpenProb ?: -1f
        if (leftOpen <= MIN_EYE_OPEN_PROBABILITY || rightOpen <= MIN_EYE_OPEN_PROBABILITY) {
            return FaceEnrollmentQualityResult.Rejected(
                "Both eyes must be clearly open (>60%) during enrollment — avoid blinking or sunglasses."
            )
        }

        return FaceEnrollmentQualityResult.Accepted(
            faceWidthRatio = widthRatio,
            yawDegrees = yawDegrees,
            rollDegrees = rollDegrees,
            leftEyeOpenProb = leftOpen,
            rightEyeOpenProb = rightOpen,
        )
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
    val detectorEngine: String = ENGINE_ML_KIT,
    val enrolledAtMillis: Long,
    val qualityMetadata: FaceQualityMetadata? = null,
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
                        (it.deepEmbedding.isEmpty() || it.deepEmbedding.size >= FaceSignatureMatcher.MIN_DEEP_EMBEDDING_LENGTH)
                }
        }.getOrDefault(emptyList())
    }
}

data class ProbeFaceFeatures(
    val lumaGrid16x16: FloatArray,
    val hogGrid24x24: FloatArray? = null,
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
    ): OwnerFaceExtractionResult
}

interface UnlockAlertNotifier {
    fun notifyStrangerUnlock(title: String, body: String)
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

    const val MIN_MATCH_THRESHOLD_PERCENT = 50
    const val DEFAULT_MATCH_THRESHOLD_PERCENT = 65
    const val MAX_MATCH_THRESHOLD_PERCENT = 90
    const val DEFAULT_MATCH_THRESHOLD = DEFAULT_MATCH_THRESHOLD_PERCENT / 100f

    const val MIN_VERIFICATION_FACE_WIDTH_RATIO = 0.15f
    const val MAX_VERIFICATION_YAW_DEGREES = 55f
    const val MAX_VERIFICATION_ROLL_DEGREES = 50f
    const val MIN_CLEAR_FACE_CONTRAST = 0.025f
    const val MIN_CLEAR_FACE_SHARPNESS = 0.012f
    const val MIN_CLEAR_FACE_LUMA = 0.055f
    const val MAX_CLEAR_FACE_LUMA = 0.945f
    const val NEAR_DUPLICATE_SIMILARITY_THRESHOLD = 0.965f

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
            val similarity = if (useDeep) {
                val cos = cosineSimilaritySigned(candidate.deepEmbedding, other.deepEmbedding)
                ((cos + 0.15f) / 0.80f).coerceIn(0f, 1f)
            } else {
                val lumaCos = cosineSimilarity(candidate.lumaVector, other.lumaVector)
                val edgeCos = cosineSimilarity(candidate.edgeVector, other.edgeVector)
                val hasHog = candidate.hogVector.size == HOG_VECTOR_LENGTH &&
                    other.hogVector.size == HOG_VECTOR_LENGTH
                if (hasHog) {
                    val hogCos = cosineSimilarity(candidate.hogVector, other.hogVector)
                    (0.34f * lumaCos + 0.26f * edgeCos + 0.40f * hogCos).coerceIn(0f, 1f)
                } else {
                    (0.58f * lumaCos + 0.42f * edgeCos).coerceIn(0f, 1f)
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
    ): Float {
        val hasDeep = probeDeep.size >= MIN_DEEP_EMBEDDING_LENGTH &&
            template.deepEmbedding.size == probeDeep.size
        val deepScore = if (hasDeep) {
            val rawCos = cosineSimilaritySigned(probeDeep, template.deepEmbedding)
            ((rawCos + 0.15f) / 0.80f).coerceIn(0f, 1f)
        } else {
            null
        }

        val hasClassicVectors = probeLuma.size == VECTOR_LENGTH &&
            probeEdge.size == VECTOR_LENGTH &&
            template.lumaVector.size == VECTOR_LENGTH &&
            template.edgeVector.size == VECTOR_LENGTH

        val structuralScore = if (hasClassicVectors) {
            val lumaCosine = cosineSimilarity(probeLuma, template.lumaVector)
            val edgeCosine = cosineSimilarity(probeEdge, template.edgeVector)
            val hasHog = probeHog.size == HOG_VECTOR_LENGTH && template.hogVector.size == HOG_VECTOR_LENGTH
            val hasGeometry = probeGeometry.size == GEOMETRY_VECTOR_LENGTH &&
                template.geometryVector.size == GEOMETRY_VECTOR_LENGTH
            when {
                hasHog && hasGeometry -> {
                    val hogCosine = cosineSimilarity(probeHog, template.hogVector)
                    val geomSimilarity = rbfGeometrySimilarity(probeGeometry, template.geometryVector)
                    (0.28f * lumaCosine) +
                        (0.22f * edgeCosine) +
                        (0.32f * hogCosine) +
                        (0.18f * geomSimilarity)
                }
                hasHog -> {
                    val hogCosine = cosineSimilarity(probeHog, template.hogVector)
                    (0.34f * lumaCosine) +
                        (0.26f * edgeCosine) +
                        (0.40f * hogCosine)
                }
                else -> {
                    (0.58f * lumaCosine) + (0.42f * edgeCosine)
                }
            }.coerceIn(0f, 1f)
        } else {
            0f
        }

        val score = if (deepScore != null) {
            val hasStructuralSignal = hasClassicVectors &&
                template.lumaVector.any { abs(it) > 1e-4f } &&
                probeLuma.any { abs(it) > 1e-4f }
            if (hasStructuralSignal) {
                (0.85f * deepScore) + (0.15f * structuralScore)
            } else {
                deepScore
            }
        } else {
            structuralScore
        }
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
            )
            val mirroredScore = scoreTemplateEnsemble(
                probeLuma = mirroredLuma,
                probeEdge = mirroredEdge,
                probeHog = mirroredHog,
                probeGeometry = mirroredGeometry,
                template = template,
                probeDeep = mirroredDeep,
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
        return OwnerVerificationOutcome.NoClearFaceDetected to null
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

    private fun cosineSimilarity(a: List<Float>, b: List<Float>): Float =
        cosineSimilaritySigned(a, b).coerceIn(0f, 1f)

    private fun cosineSimilaritySigned(a: List<Float>, b: List<Float>): Float {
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

    private fun rbfGeometrySimilarity(a: List<Float>, b: List<Float>): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var sqDist = 0f
        for (i in a.indices) {
            val d = a[i] - b[i]
            sqDist += d * d
        }
        val rms = sqrt(sqDist / a.size)
        // Gaussian RBF kernel calibrated so ~0.04 ratio drift stays >0.85, while >0.25 structural shift drops <0.30
        return exp(-(rms * rms) / 0.032f).coerceIn(0f, 1f)
    }
}

