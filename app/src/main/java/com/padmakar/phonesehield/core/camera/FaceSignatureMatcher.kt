package com.padmakar.phonesehield.core.camera

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class OwnerFaceTemplate(
    val id: String,
    val label: String,
    val lumaVector: List<Float>,
    val edgeVector: List<Float>,
    val hogVector: List<Float> = emptyList(),
    val geometryVector: List<Float> = emptyList(),
    val detectorEngine: String = ENGINE_ML_KIT,
    val enrolledAtMillis: Long,
) {
    companion object {
        const val ENGINE_ML_KIT = "ML_KIT_ENSEMBLE"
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
                        (it.geometryVector.isEmpty() || it.geometryVector.size == FaceSignatureMatcher.GEOMETRY_VECTOR_LENGTH)
                }
        }.getOrDefault(emptyList())
    }
}

data class ProbeFaceFeatures(
    val lumaGrid16x16: FloatArray,
    val hogGrid24x24: FloatArray? = null,
    val geometryVector: List<Float> = emptyList(),
    val detectorEngine: String = OwnerFaceTemplate.ENGINE_ML_KIT,
)

sealed interface OwnerVerificationOutcome {
    data object NoProfileEnrolled : OwnerVerificationOutcome
    data object NoClearFaceDetected : OwnerVerificationOutcome
    data class OwnerMatched(
        val bestScore: Float,
        val matchedTemplateId: String,
        val thresholdUsed: Float = FaceSignatureMatcher.DEFAULT_MATCH_THRESHOLD,
    ) : OwnerVerificationOutcome

    data class StrangerDetected(
        val bestScore: Float,
        val facesDetected: Int,
        val thresholdUsed: Float = FaceSignatureMatcher.DEFAULT_MATCH_THRESHOLD,
    ) : OwnerVerificationOutcome
}

sealed interface OwnerFaceExtractionResult {
    data class Success(val template: OwnerFaceTemplate) : OwnerFaceExtractionResult
    data object NoFaceDetected : OwnerFaceExtractionResult
    data class MultipleFacesDetected(val count: Int) : OwnerFaceExtractionResult
    data class Error(val reason: String) : OwnerFaceExtractionResult
}

interface OwnerFaceVerifier {
    suspend fun verifyCapturedPhoto(
        filePath: String,
        templates: List<OwnerFaceTemplate>,
        threshold: Float = FaceSignatureMatcher.DEFAULT_MATCH_THRESHOLD,
    ): OwnerVerificationOutcome

    suspend fun extractFaceTemplate(
        filePath: String,
        label: String,
        nowMillis: Long = System.currentTimeMillis(),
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

    const val MIN_MATCH_THRESHOLD_PERCENT = 50
    const val DEFAULT_MATCH_THRESHOLD_PERCENT = 65
    const val MAX_MATCH_THRESHOLD_PERCENT = 90
    const val DEFAULT_MATCH_THRESHOLD = DEFAULT_MATCH_THRESHOLD_PERCENT / 100f

    fun computeVectorsFromLumaGrid(lumaGrid16x16: FloatArray): Pair<List<Float>, List<Float>> {
        require(lumaGrid16x16.size == VECTOR_LENGTH) {
            "Expected $VECTOR_LENGTH luminance samples, got ${lumaGrid16x16.size}"
        }

        val lumaNorm = zAndL2Normalize(lumaGrid16x16)

        val gradient = FloatArray(VECTOR_LENGTH)
        for (y in 0 until GRID_SIZE) {
            for (x in 0 until GRID_SIZE) {
                val left = lumaGrid16x16[y * GRID_SIZE + (x - 1).coerceAtLeast(0)]
                val right = lumaGrid16x16[y * GRID_SIZE + (x + 1).coerceAtMost(GRID_SIZE - 1)]
                val up = lumaGrid16x16[(y - 1).coerceAtLeast(0) * GRID_SIZE + x]
                val down = lumaGrid16x16[(y + 1).coerceAtMost(GRID_SIZE - 1) * GRID_SIZE + x]
                val gx = right - left
                val gy = down - up
                gradient[y * GRID_SIZE + x] = abs(gx) + abs(gy)
            }
        }
        val edgeNorm = zAndL2Normalize(gradient)

        return lumaNorm.toList() to edgeNorm.toList()
    }

    /**
     * Computes a 144-dimension Histogram of Oriented Gradients (HOG) descriptor over 4x4 spatial cells
     * (6x6 px each) and 9 unsigned orientation bins [0..180 deg] from a 24x24 aligned face patch.
     */
    fun computeHogDescriptor24x24(lumaPatch24x24: FloatArray): List<Float> {
        require(lumaPatch24x24.size == HOG_PATCH_LENGTH) {
            "Expected $HOG_PATCH_LENGTH luminance samples, got ${lumaPatch24x24.size}"
        }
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

                        val gx = lumaPatch24x24[y * HOG_GRID_SIZE + xRight] -
                            lumaPatch24x24[y * HOG_GRID_SIZE + xLeft]
                        val gy = lumaPatch24x24[yDown * HOG_GRID_SIZE + x] -
                            lumaPatch24x24[yUp * HOG_GRID_SIZE + x]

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
        // Swap left-right symmetric ratios at indices (6, 7) if stored as left/right cheek ratios
        val copy = geometry.toMutableList()
        val leftSym = copy[6]
        val rightSym = copy[7]
        copy[6] = rightSym
        copy[7] = leftSym
        return copy
    }

    fun scoreTemplateEnsemble(
        probeLuma: List<Float>,
        probeEdge: List<Float>,
        probeHog: List<Float>,
        probeGeometry: List<Float>,
        template: OwnerFaceTemplate,
    ): Float {
        if (probeLuma.size != VECTOR_LENGTH ||
            probeEdge.size != VECTOR_LENGTH ||
            template.lumaVector.size != VECTOR_LENGTH ||
            template.edgeVector.size != VECTOR_LENGTH
        ) {
            return 0f
        }
        val lumaCosine = cosineSimilarity(probeLuma, template.lumaVector)
        val edgeCosine = cosineSimilarity(probeEdge, template.edgeVector)

        val hasHog = probeHog.size == HOG_VECTOR_LENGTH && template.hogVector.size == HOG_VECTOR_LENGTH
        val hasGeometry = probeGeometry.size == GEOMETRY_VECTOR_LENGTH &&
            template.geometryVector.size == GEOMETRY_VECTOR_LENGTH

        val score = when {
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
        }
        return score.coerceIn(0f, 1f)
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

        var bestScore = 0f
        var bestTemplateId = ""
        for (template in templates) {
            val directScore = scoreTemplateEnsemble(
                probeLuma = directLuma,
                probeEdge = directEdge,
                probeHog = directHog,
                probeGeometry = probe.geometryVector,
                template = template,
            )
            val mirroredScore = scoreTemplateEnsemble(
                probeLuma = mirroredLuma,
                probeEdge = mirroredEdge,
                probeHog = mirroredHog,
                probeGeometry = mirroredGeometry,
                template = template,
            )
            val candidateScore = maxOf(directScore, mirroredScore)
            if (candidateScore > bestScore) {
                bestScore = candidateScore
                bestTemplateId = template.id
            }
        }

        return if (bestScore >= clampedThreshold && bestTemplateId.isNotEmpty()) {
            OwnerVerificationOutcome.OwnerMatched(
                bestScore = bestScore,
                matchedTemplateId = bestTemplateId,
                thresholdUsed = clampedThreshold,
            )
        } else {
            OwnerVerificationOutcome.StrangerDetected(
                bestScore = bestScore,
                facesDetected = facesDetected,
                thresholdUsed = clampedThreshold,
            )
        }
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

    private fun cosineSimilarity(a: List<Float>, b: List<Float>): Float {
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
        return (dot / denom).coerceIn(0f, 1f)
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
