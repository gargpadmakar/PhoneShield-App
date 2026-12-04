package com.padmakar.phonesehield

import com.padmakar.phonesehield.core.camera.FaceEnrollmentQualityGate
import com.padmakar.phonesehield.core.camera.FaceEnrollmentQualityResult
import com.padmakar.phonesehield.core.camera.FaceQualityMetadata
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.OwnerFaceProfileCodec
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import com.padmakar.phonesehield.core.camera.OwnerVerificationOutcome
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceSignatureMatcherTest {

    private fun buildSyntheticFaceGrid(
        eyeDrop: Float = 0.25f,
        nosePeak: Float = 0.85f,
        brightnessOffset: Float = 0f,
        contrastScale: Float = 1f,
    ): FloatArray {
        val grid = FloatArray(FaceSignatureMatcher.VECTOR_LENGTH)
        for (y in 0 until FaceSignatureMatcher.GRID_SIZE) {
            for (x in 0 until FaceSignatureMatcher.GRID_SIZE) {
                var value = 0.55f + 0.05f * sin(x * 0.4f) + 0.04f * cos(y * 0.4f)
                // Left & right eyes
                if (y in 4..6 && (x in 3..5 || x in 10..12)) value -= eyeDrop
                // Nose bridge
                if (y in 5..10 && x in 7..8) value += (nosePeak - 0.55f)
                // Mouth region
                if (y in 12..13 && x in 5..10) value -= 0.18f
                grid[y * FaceSignatureMatcher.GRID_SIZE + x] =
                    (value * contrastScale + brightnessOffset).coerceIn(0.02f, 0.98f)
            }
        }
        return grid
    }

    private fun buildDifferentPersonGrid(): FloatArray {
        val grid = FloatArray(FaceSignatureMatcher.VECTOR_LENGTH)
        for (y in 0 until FaceSignatureMatcher.GRID_SIZE) {
            for (x in 0 until FaceSignatureMatcher.GRID_SIZE) {
                // Distinct structural pattern (heavy brow + wide horizontal bands)
                var value = 0.45f + 0.22f * cos(y * 0.8f) - 0.15f * sin(x * 0.7f)
                if (y in 2..3 && x in 2..13) value -= 0.30f
                if (y in 9..11 && x in 3..12) value += 0.25f
                grid[y * FaceSignatureMatcher.GRID_SIZE + x] = value.coerceIn(0.02f, 0.98f)
            }
        }
        return grid
    }

    @Test
    fun `matches same face across illumination shift and horizontal mirror`() {
        val enrolledGrid = buildSyntheticFaceGrid()
        val (luma, edge) = FaceSignatureMatcher.computeVectorsFromLumaGrid(enrolledGrid)
        val template = OwnerFaceTemplate(
            id = "owner-1",
            label = "Front",
            lumaVector = luma,
            edgeVector = edge,
            enrolledAtMillis = 1_000L,
        )

        // Brighter lighting + horizontally mirrored front-camera frame
        val brightMirroredProbe = FaceSignatureMatcher.mirror16x16(
            buildSyntheticFaceGrid(brightnessOffset = 0.16f, contrastScale = 0.82f)
        )
        val outcome = FaceSignatureMatcher.matchAgainstTemplates(
            probeLuma16x16 = brightMirroredProbe,
            templates = listOf(template),
        )

        assertTrue(outcome is OwnerVerificationOutcome.OwnerMatched)
        val matched = outcome as OwnerVerificationOutcome.OwnerMatched
        assertEquals("owner-1", matched.matchedTemplateId)
        assertTrue(matched.bestScore >= FaceSignatureMatcher.DEFAULT_MATCH_THRESHOLD)
    }

    @Test
    fun `flags distinct face structure as stranger`() {
        val enrolledGrid = buildSyntheticFaceGrid()
        val (luma, edge) = FaceSignatureMatcher.computeVectorsFromLumaGrid(enrolledGrid)
        val template = OwnerFaceTemplate(
            id = "owner-1",
            label = "Front",
            lumaVector = luma,
            edgeVector = edge,
            enrolledAtMillis = 1_000L,
        )

        val strangerGrid = buildDifferentPersonGrid()
        val outcome = FaceSignatureMatcher.matchAgainstTemplates(
            probeLuma16x16 = strangerGrid,
            templates = listOf(template),
            facesDetected = 1,
        )

        assertTrue(outcome is OwnerVerificationOutcome.StrangerDetected)
        val stranger = outcome as OwnerVerificationOutcome.StrangerDetected
        assertEquals(1, stranger.facesDetected)
        assertTrue(stranger.bestScore < FaceSignatureMatcher.DEFAULT_MATCH_THRESHOLD)
    }

    @Test
    fun `codec roundtrips templates cleanly and rejects malformed payloads`() {
        val grid = buildSyntheticFaceGrid()
        val (luma, edge) = FaceSignatureMatcher.computeVectorsFromLumaGrid(grid)
        val template = OwnerFaceTemplate(
            id = "t1",
            label = "Angle 1",
            lumaVector = luma,
            edgeVector = edge,
            enrolledAtMillis = 42_000L,
        )

        val encoded = OwnerFaceProfileCodec.encode(listOf(template))
        val decoded = OwnerFaceProfileCodec.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals("t1", decoded.first().id)
        assertEquals(FaceSignatureMatcher.VECTOR_LENGTH, decoded.first().lumaVector.size)

        assertTrue(OwnerFaceProfileCodec.decode("not-valid-json").isEmpty())
        assertTrue(OwnerFaceProfileCodec.decode("").isEmpty())
    }

    @Test
    fun `ml ensemble with hog and landmark geometry matches mirrored same face and enforces strict thresholds`() {
        val grid16 = buildSyntheticFaceGrid()
        val patch24 = FloatArray(FaceSignatureMatcher.HOG_PATCH_LENGTH) { idx ->
            val y = idx / FaceSignatureMatcher.HOG_GRID_SIZE
            val x = idx % FaceSignatureMatcher.HOG_GRID_SIZE
            val gx = (x * FaceSignatureMatcher.GRID_SIZE) / FaceSignatureMatcher.HOG_GRID_SIZE
            val gy = (y * FaceSignatureMatcher.GRID_SIZE) / FaceSignatureMatcher.HOG_GRID_SIZE
            grid16[gy * FaceSignatureMatcher.GRID_SIZE + gx]
        }
        val (luma, edge) = FaceSignatureMatcher.computeVectorsFromLumaGrid(grid16)
        val hog = FaceSignatureMatcher.computeHogDescriptor24x24(patch24)
        val geometry = listOf(0.50f, 0.36f, 0.50f, 0.56f, 0.50f, 0.78f, 0.24f, 0.28f)

        val template = OwnerFaceTemplate(
            id = "ml-1",
            label = "ML Front",
            lumaVector = luma,
            edgeVector = edge,
            hogVector = hog,
            geometryVector = geometry,
            detectorEngine = OwnerFaceTemplate.ENGINE_ML_KIT,
            enrolledAtMillis = 5_000L,
        )

        val encoded = OwnerFaceProfileCodec.encode(listOf(template))
        val decoded = OwnerFaceProfileCodec.decode(encoded).single()
        assertEquals(FaceSignatureMatcher.HOG_VECTOR_LENGTH, decoded.hogVector.size)
        assertEquals(FaceSignatureMatcher.GEOMETRY_VECTOR_LENGTH, decoded.geometryVector.size)

        // Mirrored probe + swapped left/right cheek ratios should still clear 85% high threshold
        val mirroredPatch24 = FaceSignatureMatcher.mirrorGrid(patch24, FaceSignatureMatcher.HOG_GRID_SIZE)
        val mirroredGeom = FaceSignatureMatcher.mirrorGeometryVector(geometry)
        val highPass = FaceSignatureMatcher.matchAgainstTemplates(
            probeLuma16x16 = FaceSignatureMatcher.mirror16x16(grid16),
            templates = listOf(decoded),
            threshold = 0.85f,
            probeHog24x24 = mirroredPatch24,
            probeGeometry = mirroredGeom,
        )
        assertTrue(highPass is OwnerVerificationOutcome.OwnerMatched)

        // Shifted geometry + altered texture: passes relaxed 55% or fails strict 85% cleanly
        val shiftedGeom = listOf(0.50f, 0.36f, 0.44f, 0.56f, 0.50f, 0.78f, 0.12f, 0.42f)
        val strangerGrid = buildDifferentPersonGrid()
        val strangerPatch24 = FloatArray(FaceSignatureMatcher.HOG_PATCH_LENGTH) { idx ->
            val y = idx / FaceSignatureMatcher.HOG_GRID_SIZE
            val x = idx % FaceSignatureMatcher.HOG_GRID_SIZE
            val gx = (x * FaceSignatureMatcher.GRID_SIZE) / FaceSignatureMatcher.HOG_GRID_SIZE
            val gy = (y * FaceSignatureMatcher.GRID_SIZE) / FaceSignatureMatcher.HOG_GRID_SIZE
            strangerGrid[gy * FaceSignatureMatcher.GRID_SIZE + gx]
        }
        val strictReject = FaceSignatureMatcher.matchAgainstTemplates(
            probeLuma16x16 = strangerGrid,
            templates = listOf(decoded),
            threshold = 0.85f,
            probeHog24x24 = strangerPatch24,
            probeGeometry = shiftedGeom,
        )
        assertTrue(strictReject is OwnerVerificationOutcome.StrangerDetected)
        assertEquals(0.85f, (strictReject as OwnerVerificationOutcome.StrangerDetected).thresholdUsed, 0.001f)
    }

    @Test
    fun `clahe equalizes strong directional side shadow on same face`() {
        val enrolledGrid = buildSyntheticFaceGrid()
        val (luma, edge) = FaceSignatureMatcher.computeVectorsFromLumaGrid(enrolledGrid)
        val template = OwnerFaceTemplate(
            id = "owner-clahe",
            label = "Straight Front",
            lumaVector = luma,
            edgeVector = edge,
            enrolledAtMillis = 2_000L,
        )

        // Apply harsh left-to-right directional lighting gradient (heavy shadow on left, glare on right)
        val shadowedGrid = FloatArray(FaceSignatureMatcher.VECTOR_LENGTH) { idx ->
            val x = idx % FaceSignatureMatcher.GRID_SIZE
            val shadingFactor = 0.45f + (x.toFloat() / (FaceSignatureMatcher.GRID_SIZE - 1)) * 0.70f
            val bias = -0.18f + (x.toFloat() / (FaceSignatureMatcher.GRID_SIZE - 1)) * 0.32f
            (enrolledGrid[idx] * shadingFactor + bias).coerceIn(0.02f, 0.98f)
        }

        val outcome = FaceSignatureMatcher.matchAgainstTemplates(
            probeLuma16x16 = shadowedGrid,
            templates = listOf(template),
            threshold = FaceSignatureMatcher.DEFAULT_MATCH_THRESHOLD,
        )
        assertTrue(outcome is OwnerVerificationOutcome.OwnerMatched)
        assertEquals(0.65f, FaceSignatureMatcher.DEFAULT_MATCH_THRESHOLD, 0.001f)
    }

    @Test
    fun `enrollment quality gate validates face count, 25pct width, 18deg yaw roll, and open eyes`() {
        val accepted = FaceEnrollmentQualityGate.evaluate(
            facesDetected = 1,
            faceBoxWidthPx = 300,
            frameWidthPx = 1000,
            yawDegrees = -14f,
            rollDegrees = 10f,
            leftEyeOpenProb = 0.92f,
            rightEyeOpenProb = 0.88f,
        )
        assertTrue(accepted is FaceEnrollmentQualityResult.Accepted)

        val tooSmall = FaceEnrollmentQualityGate.evaluate(
            facesDetected = 1,
            faceBoxWidthPx = 200,
            frameWidthPx = 1000,
            yawDegrees = 0f,
            rollDegrees = 0f,
            leftEyeOpenProb = 0.95f,
            rightEyeOpenProb = 0.95f,
        )
        assertTrue(tooSmall is FaceEnrollmentQualityResult.Rejected)

        val turnedTooFar = FaceEnrollmentQualityGate.evaluate(
            facesDetected = 1,
            faceBoxWidthPx = 350,
            frameWidthPx = 1000,
            yawDegrees = 22f,
            rollDegrees = 2f,
            leftEyeOpenProb = 0.95f,
            rightEyeOpenProb = 0.95f,
        )
        assertTrue(turnedTooFar is FaceEnrollmentQualityResult.Rejected)

        val blinking = FaceEnrollmentQualityGate.evaluate(
            facesDetected = 1,
            faceBoxWidthPx = 350,
            frameWidthPx = 1000,
            yawDegrees = 2f,
            rollDegrees = 1f,
            leftEyeOpenProb = 0.35f,
            rightEyeOpenProb = 0.95f,
        )
        assertTrue(blinking is FaceEnrollmentQualityResult.Rejected)

        val multiple = FaceEnrollmentQualityGate.evaluate(
            facesDetected = 2,
            faceBoxWidthPx = 350,
            frameWidthPx = 1000,
            yawDegrees = 0f,
            rollDegrees = 0f,
            leftEyeOpenProb = 0.9f,
            rightEyeOpenProb = 0.9f,
        )
        assertTrue(multiple is FaceEnrollmentQualityResult.Rejected)
    }

    @Test
    fun `multi template max pooling picks best matching angle template and burst pools clear frames`() {
        val straightGrid = buildSyntheticFaceGrid(eyeDrop = 0.25f, nosePeak = 0.85f)
        val slightLeftGrid = buildDifferentPersonGrid()
        val (l1, e1) = FaceSignatureMatcher.computeVectorsFromLumaGrid(slightLeftGrid)
        val (l2, e2) = FaceSignatureMatcher.computeVectorsFromLumaGrid(straightGrid)

        val templates = listOf(
            OwnerFaceTemplate(
                id = "angle-front",
                label = "Front",
                lumaVector = l1,
                edgeVector = e1,
                enrolledAtMillis = 1_000L,
                qualityMetadata = FaceQualityMetadata(angleStepKey = "front", faceWidthRatio = 0.38f),
            ),
            OwnerFaceTemplate(
                id = "angle-left",
                label = "Slight Left",
                lumaVector = l2,
                edgeVector = e2,
                enrolledAtMillis = 2_000L,
                qualityMetadata = FaceQualityMetadata(angleStepKey = "slight_left", faceWidthRatio = 0.36f),
            ),
        )

        val outcome = FaceSignatureMatcher.matchAgainstTemplates(
            probeLuma16x16 = straightGrid,
            templates = templates,
        )
        assertTrue(outcome is OwnerVerificationOutcome.OwnerMatched)
        assertEquals("angle-left", (outcome as OwnerVerificationOutcome.OwnerMatched).matchedTemplateId)

        // Burst pooling: Frame 1 unclear, Frame 2 blurry stranger, Frame 3 clear owner -> OwnerMatched wins
        val (pooledMatch, winningPath) = FaceSignatureMatcher.poolBurstVerificationOutcomes(
            frameOutcomes = listOf(
                "/tmp/f1.jpg" to OwnerVerificationOutcome.NoClearFaceDetected,
                "/tmp/f2.jpg" to OwnerVerificationOutcome.StrangerDetected(bestScore = 0.42f, facesDetected = 1, thresholdUsed = 0.65f),
                "/tmp/f3.jpg" to OwnerVerificationOutcome.OwnerMatched(bestScore = 0.79f, matchedTemplateId = "angle-left", thresholdUsed = 0.65f),
            ),
            threshold = 0.65f,
        )
        assertTrue(pooledMatch is OwnerVerificationOutcome.OwnerMatched)
        assertEquals("/tmp/f3.jpg", winningPath)

        // Burst pooling: all frames covered/dark -> NoClearFaceDetected (no false intruder alert)
        val (pooledDark, darkPath) = FaceSignatureMatcher.poolBurstVerificationOutcomes(
            frameOutcomes = listOf(
                "/tmp/d1.jpg" to OwnerVerificationOutcome.NoClearFaceDetected,
                "/tmp/d2.jpg" to OwnerVerificationOutcome.NoClearFaceDetected,
                "/tmp/d3.jpg" to OwnerVerificationOutcome.NoClearFaceDetected,
            ),
            threshold = 0.65f,
        )
        assertTrue(pooledDark is OwnerVerificationOutcome.NoClearFaceDetected)
        assertEquals(null, darkPath)
    }
}
