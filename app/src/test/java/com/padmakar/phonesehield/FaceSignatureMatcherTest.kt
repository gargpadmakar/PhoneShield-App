package com.padmakar.phonesehield

import com.padmakar.phonesehield.core.camera.DetectedFaceVerification
import com.padmakar.phonesehield.core.camera.FaceEnrollmentQualityGate
import com.padmakar.phonesehield.core.camera.FaceEnrollmentQualityResult
import com.padmakar.phonesehield.core.camera.FaceQualityMetadata
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.MultiFacePolicy
import com.padmakar.phonesehield.core.camera.OwnerFaceProfileCodec
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import com.padmakar.phonesehield.core.camera.OwnerVerificationOutcome
import com.padmakar.phonesehield.core.camera.ProbeFaceFeatures
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    private fun normalizeEmbedding(values: FloatArray): List<Float> {
        var sq = 0f
        for (v in values) sq += v * v
        val norm = sqrt(sq).coerceAtLeast(1e-6f)
        return List(values.size) { i -> values[i] / norm }
    }

    @Test
    fun `deep embedding L2 cosine supports mirror invariance and calibrated 65pct threshold boundary`() {
        val ownerVec = normalizeEmbedding(FloatArray(128) { idx -> if (idx % 2 == 0) 1f else 0.15f })
        val template = OwnerFaceTemplate(
            id = "tflite-owner",
            label = "Straight Front",
            lumaVector = List(FaceSignatureMatcher.VECTOR_LENGTH) { 0f },
            edgeVector = List(FaceSignatureMatcher.VECTOR_LENGTH) { 0f },
            deepEmbedding = ownerVec,
            detectorEngine = OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT,
            enrolledAtMillis = 10_000L,
            qualityMetadata = FaceQualityMetadata(angleStepKey = "front", templateIndex = 0),
        )

        val decoded = OwnerFaceProfileCodec.decode(OwnerFaceProfileCodec.encode(listOf(template))).single()
        assertEquals(128, decoded.deepEmbedding.size)

        // Mirrored deep embedding matches even when direct embedding is orthogonal
        val strangerVec = normalizeEmbedding(FloatArray(128) { idx -> if (idx % 2 == 1) 1f else -0.15f })
        val mirroredMatch = FaceSignatureMatcher.matchFeaturesAgainstTemplates(
            probe = ProbeFaceFeatures(
                lumaGrid16x16 = FloatArray(FaceSignatureMatcher.VECTOR_LENGTH) { 0.5f },
                deepEmbedding = strangerVec,
                mirroredDeepEmbedding = ownerVec,
            ),
            templates = listOf(decoded),
            threshold = 0.65f,
        )
        assertTrue(mirroredMatch is OwnerVerificationOutcome.OwnerMatched)

        // Threshold boundary calibration: rawCos = 0.69 -> score ~0.673 (>= 0.65 pass) vs rawCos = 0.66 -> score ~0.618 (< 0.65 fail)
        val unitOwner = ownerVec.toFloatArray()
        val unitOrtho = normalizeEmbedding(
            FloatArray(128) { idx -> if (idx % 2 == 0) -0.15f else 1f }
        ).toFloatArray()
        fun blendWithCos(targetCos: Float): List<Float> {
            val sinPart = sqrt((1f - targetCos * targetCos).coerceAtLeast(0f))
            return normalizeEmbedding(FloatArray(128) { idx -> targetCos * unitOwner[idx] + sinPart * unitOrtho[idx] })
        }

        val justAbove = FaceSignatureMatcher.matchFeaturesAgainstTemplates(
            probe = ProbeFaceFeatures(
                lumaGrid16x16 = FloatArray(FaceSignatureMatcher.VECTOR_LENGTH) { 0.5f },
                deepEmbedding = blendWithCos(0.69f),
            ),
            templates = listOf(decoded),
            threshold = 0.65f,
        )
        assertTrue(justAbove is OwnerVerificationOutcome.OwnerMatched)

        val justBelow = FaceSignatureMatcher.matchFeaturesAgainstTemplates(
            probe = ProbeFaceFeatures(
                lumaGrid16x16 = FloatArray(FaceSignatureMatcher.VECTOR_LENGTH) { 0.5f },
                deepEmbedding = blendWithCos(0.66f),
            ),
            templates = listOf(decoded),
            threshold = 0.65f,
        )
        assertTrue(justBelow is OwnerVerificationOutcome.StrangerDetected)
    }

    @Test
    fun `darker lighting shift matches owner while clarity gate filters tiny background or dark or blurry faces`() {
        val enrolled = buildSyntheticFaceGrid()
        val (luma, edge) = FaceSignatureMatcher.computeVectorsFromLumaGrid(enrolled)
        val template = OwnerFaceTemplate(
            id = "owner-1",
            label = "Front",
            lumaVector = luma,
            edgeVector = edge,
            enrolledAtMillis = 1_000L,
        )

        val darkerProbe = buildSyntheticFaceGrid(brightnessOffset = -0.22f, contrastScale = 0.75f)
        val darkOutcome = FaceSignatureMatcher.matchAgainstTemplates(
            probeLuma16x16 = darkerProbe,
            templates = listOf(template),
        )
        assertTrue(darkOutcome is OwnerVerificationOutcome.OwnerMatched)

        // Clear face >= 15% passes
        assertTrue(
            FaceSignatureMatcher.isClearVerificationFace(
                faceBoxWidthPx = 180,
                frameWidthPx = 1000,
                yawDegrees = 12f,
                rollDegrees = -8f,
                lumaGrid = enrolled,
            )
        )
        // Tiny background face < 15% width rejected cleanly
        assertFalse(
            FaceSignatureMatcher.isClearVerificationFace(
                faceBoxWidthPx = 120,
                frameWidthPx = 1000,
                yawDegrees = 0f,
                rollDegrees = 0f,
                lumaGrid = enrolled,
            )
        )
        // Covered lens / near-black pitch dark frame rejected cleanly
        val pitchDark = FloatArray(FaceSignatureMatcher.VECTOR_LENGTH) { 0.02f }
        assertFalse(
            FaceSignatureMatcher.isClearVerificationFace(
                faceBoxWidthPx = 300,
                frameWidthPx = 1000,
                yawDegrees = 0f,
                rollDegrees = 0f,
                lumaGrid = pitchDark,
            )
        )
        // Smooth washed/blurry gradient-less crop rejected cleanly
        val uniformMid = FloatArray(FaceSignatureMatcher.VECTOR_LENGTH) { 0.5f }
        assertFalse(
            FaceSignatureMatcher.isClearVerificationFace(
                faceBoxWidthPx = 300,
                frameWidthPx = 1000,
                yawDegrees = 0f,
                rollDegrees = 0f,
                lumaGrid = uniformMid,
            )
        )
    }

    @Test
    fun `near duplicate enrollment templates are rejected across different steps but allowed when re-capturing same step`() {
        val grid = buildSyntheticFaceGrid()
        val (luma, edge) = FaceSignatureMatcher.computeVectorsFromLumaGrid(grid)
        val existing = OwnerFaceTemplate(
            id = "t1",
            label = "Straight Front",
            lumaVector = luma,
            edgeVector = edge,
            enrolledAtMillis = 1_000L,
            qualityMetadata = FaceQualityMetadata(
                angleStepKey = "front",
                yawDegrees = 1f,
                rollDegrees = 0f,
                illuminationMean = 0.52f,
                templateIndex = 0,
            ),
        )

        val duplicateOtherStep = existing.copy(
            id = "t2",
            label = "Slight Left",
            qualityMetadata = FaceQualityMetadata(
                angleStepKey = "slight_left",
                yawDegrees = 2f,
                rollDegrees = 1f,
                illuminationMean = 0.53f,
            ),
        )
        assertNotNull(FaceSignatureMatcher.findNearDuplicateTemplate(duplicateOtherStep, listOf(existing)))

        val genuineTurnedStep = existing.copy(
            id = "t3",
            label = "Slight Left",
            qualityMetadata = FaceQualityMetadata(
                angleStepKey = "slight_left",
                yawDegrees = 13f,
                rollDegrees = 1f,
                illuminationMean = 0.53f,
            ),
        )
        assertNull(FaceSignatureMatcher.findNearDuplicateTemplate(genuineTurnedStep, listOf(existing)))

        val sameStepRecapture = existing.copy(id = "t4")
        assertNull(FaceSignatureMatcher.findNearDuplicateTemplate(sameStepRecapture, listOf(existing)))
    }

    @Test
    fun `evaluateFrameFaces applies MultiFacePolicy independently of face size and ML Kit ordering`() {
        // Stranger is much closer/larger (48% width) and returned FIRST before smaller owner (22% width)
        val strangerFirstLarger = DetectedFaceVerification(
            bestScore = 0.34f,
            matchedTemplateId = "owner-1",
            faceWidthRatio = 0.48f,
            boxArea = 230_000,
        )
        val ownerSmaller = DetectedFaceVerification(
            bestScore = 0.81f,
            matchedTemplateId = "owner-1",
            faceWidthRatio = 0.22f,
            boxArea = 48_000,
        )

        // OWNER_PRESENT_WINS: owner wins in either face ordering and tracks additionalUnknownFacesCount
        val ownerWinsForward = FaceSignatureMatcher.evaluateFrameFaces(
            faceScores = listOf(strangerFirstLarger, ownerSmaller),
            threshold = 0.65f,
            policy = MultiFacePolicy.OWNER_PRESENT_WINS,
        )
        assertTrue(ownerWinsForward is OwnerVerificationOutcome.OwnerMatched)
        val matched = ownerWinsForward as OwnerVerificationOutcome.OwnerMatched
        assertEquals(1, matched.additionalUnknownFacesCount)
        assertEquals(2, matched.totalClearFacesCount)
        assertEquals(0.81f, matched.bestScore, 0.001f)

        val ownerWinsReversed = FaceSignatureMatcher.evaluateFrameFaces(
            faceScores = listOf(ownerSmaller, strangerFirstLarger),
            threshold = 0.65f,
            policy = MultiFacePolicy.OWNER_PRESENT_WINS,
        )
        assertEquals(matched, ownerWinsReversed)

        // STRICT_ALL_MUST_BE_OWNER: flags StrangerDetected when any unrecognized clear face accompanies owner
        val strictOutcome = FaceSignatureMatcher.evaluateFrameFaces(
            faceScores = listOf(ownerSmaller, strangerFirstLarger),
            threshold = 0.65f,
            policy = MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER,
        )
        assertTrue(strictOutcome is OwnerVerificationOutcome.StrangerDetected)
        val strictStranger = strictOutcome as OwnerVerificationOutcome.StrangerDetected
        assertTrue(strictStranger.ownerPresentInStrictMode)
        assertEquals(1, strictStranger.unknownFacesCount)
        assertEquals(2, strictStranger.facesDetected)

        // Two strangers only -> StrangerDetected under OWNER_PRESENT_WINS
        val twoStrangers = FaceSignatureMatcher.evaluateFrameFaces(
            faceScores = listOf(
                DetectedFaceVerification(bestScore = 0.31f, matchedTemplateId = "owner-1", faceWidthRatio = 0.32f),
                DetectedFaceVerification(bestScore = 0.44f, matchedTemplateId = "owner-1", faceWidthRatio = 0.25f),
            ),
            threshold = 0.65f,
            policy = MultiFacePolicy.OWNER_PRESENT_WINS,
        )
        assertTrue(twoStrangers is OwnerVerificationOutcome.StrangerDetected)
        assertFalse((twoStrangers as OwnerVerificationOutcome.StrangerDetected).ownerPresentInStrictMode)
        assertEquals(2, twoStrangers.unknownFacesCount)
    }

    private fun buildRealisticHumanFace48(
        isStranger: Boolean,
        brightnessOffset: Float = 0f,
        contrastScale: Float = 1f,
        sideShadow: Float = 0f,
    ): FloatArray {
        val n = FaceSignatureMatcher.IDENTITY_GRID_SIZE
        val patch = FloatArray(n * n)
        for (y in 0 until n) {
            val yn = y / n.toFloat()
            for (x in 0 until n) {
                val xn = x / n.toFloat()
                // Background wall (identical for both people in same room!)
                var v = 0.72f
                val faceDx = (xn - 0.50f) / if (isStranger) 0.36f else 0.30f
                val faceDy = (yn - 0.52f) / if (isStranger) 0.41f else 0.43f
                val insideFace = faceDx * faceDx + faceDy * faceDy <= 1.0f
                if (insideFace) {
                    // Skin base + subtle cheek shading
                    v = if (isStranger) 0.54f else 0.62f
                    // Canonical eye centers pinned at (0.30, 0.36) and (0.70, 0.36) for BOTH faces
                    val eyeRx = if (isStranger) 0.085f else 0.062f
                    val eyeRy = if (isStranger) 0.042f else 0.032f
                    val leftEyeD2 = ((xn - 0.30f) / eyeRx).let { it * it } + ((yn - 0.36f) / eyeRy).let { it * it }
                    val rightEyeD2 = ((xn - 0.70f) / eyeRx).let { it * it } + ((yn - 0.36f) / eyeRy).let { it * it }
                    if (leftEyeD2 <= 1f || rightEyeD2 <= 1f) {
                        v -= if (isStranger) 0.22f else 0.34f
                    }
                    // Eyebrows: arched vs straight thick flat brow
                    val browY = if (isStranger) 0.26f else 0.29f - 0.04f * (1f - kotlin.math.abs(xn - 0.50f) * 3f).coerceIn(0f, 1f)
                    if (kotlin.math.abs(yn - browY) < (if (isStranger) 0.035f else 0.018f) &&
                        (xn in 0.18f..0.41f || xn in 0.59f..0.82f)
                    ) {
                        v -= if (isStranger) 0.32f else 0.20f
                    }
                    // Nose bridge & nostril flare: narrow sharp bridge vs wide bulbous nose
                    val noseWidth = if (isStranger) 0.09f else 0.045f
                    if (yn in 0.36f..0.63f && kotlin.math.abs(xn - 0.50f) < noseWidth) {
                        v += if (isStranger) 0.06f else 0.16f
                    }
                    if (yn in 0.59f..0.66f && kotlin.math.abs(xn - 0.50f) in (noseWidth * 0.6f)..(noseWidth * 1.4f)) {
                        v -= 0.16f
                    }
                    // Mouth: wide full lips vs narrower straight mouth
                    val mouthY = if (isStranger) 0.78f else 0.74f
                    val mouthHalfW = if (isStranger) 0.18f else 0.11f
                    if (kotlin.math.abs(yn - mouthY) < (if (isStranger) 0.042f else 0.025f) &&
                        kotlin.math.abs(xn - 0.50f) < mouthHalfW
                    ) {
                        v -= if (isStranger) 0.26f else 0.18f
                    }
                    // Fine facial skin/cheekbone frequency differences
                    v += if (isStranger) {
                        0.05f * sin(xn * 22f) * cos(yn * 18f)
                    } else {
                        0.05f * cos(xn * 15f) * sin(yn * 14f)
                    }
                }
                val shadowBias = sideShadow * (xn - 0.5f)
                patch[y * n + x] = (v * contrastScale + brightnessOffset + shadowBias).coerceIn(0.03f, 0.97f)
            }
        }
        return patch
    }

    private fun downsampleSquare(src: FloatArray, srcSide: Int, dstSide: Int): FloatArray {
        val dst = FloatArray(dstSide * dstSide)
        val scale = srcSide.toFloat() / dstSide.toFloat()
        for (dy in 0 until dstSide) {
            val sy0 = (dy * scale).toInt().coerceIn(0, srcSide - 1)
            val sy1 = (((dy + 1) * scale).toInt()).coerceIn(sy0 + 1, srcSide)
            for (dx in 0 until dstSide) {
                val sx0 = (dx * scale).toInt().coerceIn(0, srcSide - 1)
                val sx1 = (((dx + 1) * scale).toInt()).coerceIn(sx0 + 1, srcSide)
                var sum = 0f
                var c = 0
                for (sy in sy0 until sy1) {
                    for (sx in sx0 until sx1) {
                        sum += src[sy * srcSide + sx]
                        c++
                    }
                }
                dst[dy * dstSide + dx] = sum / c.coerceAtLeast(1)
            }
        }
        return dst
    }

    @Test
    fun `non-tflite matcher rejects realistic eye-aligned stranger while recognizing owner across lighting`() {
        val owner48 = buildRealisticHumanFace48(isStranger = false)
        val owner24 = downsampleSquare(owner48, 48, FaceSignatureMatcher.HOG_GRID_SIZE)
        val owner16 = downsampleSquare(owner48, 48, FaceSignatureMatcher.GRID_SIZE)
        val (ownerLuma, ownerEdge) = FaceSignatureMatcher.computeVectorsFromLumaGrid(owner16)
        val ownerHog = FaceSignatureMatcher.computeHogDescriptor24x24(owner24)
        val ownerIdentity = FaceSignatureMatcher.computeIdentityDescriptor48x48(owner48)
        val ownerGeom = listOf(0.58f, 1.10f, 0.52f, 0.72f, 0.44f, 0.80f, 0.65f, 0.66f)

        val templateWithIdentity = OwnerFaceTemplate(
            id = "owner-identity",
            label = "Front",
            lumaVector = ownerLuma,
            edgeVector = ownerEdge,
            hogVector = ownerHog,
            geometryVector = ownerGeom,
            identityVector = ownerIdentity,
            enrolledAtMillis = 1_000L,
        )

        // Same owner under dim room + side shadow + front-camera mirror -> MUST pass >= 65%
        val ownerProbe48 = FaceSignatureMatcher.mirrorGrid(
            buildRealisticHumanFace48(
                isStranger = false,
                brightnessOffset = -0.15f,
                contrastScale = 0.78f,
                sideShadow = 0.24f,
            ),
            FaceSignatureMatcher.IDENTITY_GRID_SIZE,
        )
        val ownerProbeOutcome = FaceSignatureMatcher.matchFeaturesAgainstTemplates(
            probe = ProbeFaceFeatures(
                lumaGrid16x16 = downsampleSquare(ownerProbe48, 48, FaceSignatureMatcher.GRID_SIZE),
                hogGrid24x24 = downsampleSquare(ownerProbe48, 48, FaceSignatureMatcher.HOG_GRID_SIZE),
                lumaGrid48x48 = ownerProbe48,
                geometryVector = FaceSignatureMatcher.mirrorGeometryVector(ownerGeom),
            ),
            templates = listOf(templateWithIdentity),
            threshold = 0.65f,
        )
        assertTrue(
            "Expected owner under shadow/dim+mirror to match, got $ownerProbeOutcome",
            ownerProbeOutcome is OwnerVerificationOutcome.OwnerMatched,
        )

        // Realistic eye-aligned Stranger in same room -> MUST be rejected strictly below 65%
        val stranger48 = buildRealisticHumanFace48(isStranger = true)
        val strangerGeom = listOf(0.68f, 1.24f, 0.58f, 0.92f, 0.39f, 0.90f, 0.76f, 0.75f)
        val strangerOutcome = FaceSignatureMatcher.matchFeaturesAgainstTemplates(
            probe = ProbeFaceFeatures(
                lumaGrid16x16 = downsampleSquare(stranger48, 48, FaceSignatureMatcher.GRID_SIZE),
                hogGrid24x24 = downsampleSquare(stranger48, 48, FaceSignatureMatcher.HOG_GRID_SIZE),
                lumaGrid48x48 = stranger48,
                geometryVector = strangerGeom,
            ),
            templates = listOf(templateWithIdentity),
            threshold = 0.65f,
        )
        assertTrue(
            "Expected realistic eye-aligned stranger to be rejected (<65%), got $strangerOutcome",
            strangerOutcome is OwnerVerificationOutcome.StrangerDetected,
        )
        assertTrue((strangerOutcome as OwnerVerificationOutcome.StrangerDetected).bestScore < 0.65f)

        // Legacy template without identityVector (pre-upgrade stored template) MUST ALSO reject realistic stranger
        val legacyTemplate = templateWithIdentity.copy(id = "owner-legacy", identityVector = emptyList())
        val strangerLegacyOutcome = FaceSignatureMatcher.matchFeaturesAgainstTemplates(
            probe = ProbeFaceFeatures(
                lumaGrid16x16 = downsampleSquare(stranger48, 48, FaceSignatureMatcher.GRID_SIZE),
                hogGrid24x24 = downsampleSquare(stranger48, 48, FaceSignatureMatcher.HOG_GRID_SIZE),
                geometryVector = strangerGeom,
            ),
            templates = listOf(legacyTemplate),
            threshold = 0.65f,
        )
        assertTrue(
            "Expected legacy non-TFLite template to reject realistic stranger (<65%), got $strangerLegacyOutcome",
            strangerLegacyOutcome is OwnerVerificationOutcome.StrangerDetected,
        )
    }

    @Test
    fun `detectVisualObstruction flags dark lens, flat surface, and finger palm occlusion while allowing normal room scenes`() {
        val darkCovered = FaceSignatureMatcher.detectVisualObstruction(
            meanLuma = 0.05f,
            lumaStdDev = 0.03f,
            meanEdgeEnergy = 0.01f,
            warmSkinRatio = 0.0f,
        )
        assertNotNull(darkCovered)
        assertTrue(darkCovered!!.contains("dark", ignoreCase = true))

        val flatSurface = FaceSignatureMatcher.detectVisualObstruction(
            meanLuma = 0.52f,
            lumaStdDev = 0.04f,
            meanEdgeEnergy = 0.01f,
            warmSkinRatio = 0.02f,
        )
        assertNotNull(flatSurface)
        assertTrue(flatSurface!!.contains("flat surface", ignoreCase = true))

        val warmFingerOcclusion = FaceSignatureMatcher.detectVisualObstruction(
            meanLuma = 0.36f,
            lumaStdDev = 0.14f,
            meanEdgeEnergy = 0.02f,
            warmSkinRatio = 0.68f,
        )
        assertNotNull(warmFingerOcclusion)
        assertTrue(warmFingerOcclusion!!.contains("finger", ignoreCase = true))

        val clearRoomScene = FaceSignatureMatcher.detectVisualObstruction(
            meanLuma = 0.48f,
            lumaStdDev = 0.21f,
            meanEdgeEnergy = 0.08f,
            warmSkinRatio = 0.12f,
        )
        assertNull(clearRoomScene)
    }

    @Test
    fun `poolBurstVerificationOutcomes prioritizes OwnerMatched over StrangerDetected over CameraObstructed over NoClearFaceDetected`() {
        val (ownerWins, ownerPath) = FaceSignatureMatcher.poolBurstVerificationOutcomes(
            frameOutcomes = listOf(
                "/tmp/c1.jpg" to OwnerVerificationOutcome.CameraObstructed("Blocked", isDarkCovered = true),
                "/tmp/c2.jpg" to OwnerVerificationOutcome.StrangerDetected(0.32f, 1, 0.65f),
                "/tmp/c3.jpg" to OwnerVerificationOutcome.OwnerMatched(0.76f, "owner-1", 0.65f),
            ),
            threshold = 0.65f,
        )
        assertTrue(ownerWins is OwnerVerificationOutcome.OwnerMatched)
        assertEquals("/tmp/c3.jpg", ownerPath)

        val (obstructedWins, obstructedPath) = FaceSignatureMatcher.poolBurstVerificationOutcomes(
            frameOutcomes = listOf(
                "/tmp/n1.jpg" to OwnerVerificationOutcome.NoClearFaceDetected,
                "/tmp/o2.jpg" to OwnerVerificationOutcome.CameraObstructed("Finger over camera", isDarkCovered = false),
            ),
            threshold = 0.65f,
        )
        assertTrue(obstructedWins is OwnerVerificationOutcome.CameraObstructed)
        assertEquals("/tmp/o2.jpg", obstructedPath)
    }

    @Test
    fun `relaxed vault quality gate accepts valid real-world unlock frames while strict enrollment blocks them`() {
        val strictRejected = FaceEnrollmentQualityGate.evaluate(
            facesDetected = 1,
            faceBoxWidthPx = 190,
            frameWidthPx = 1000,
            yawDegrees = 24f,
            rollDegrees = -14f,
            leftEyeOpenProb = 0.45f,
            rightEyeOpenProb = 0.50f,
            allowRelaxedQuality = false,
        )
        assertTrue(strictRejected is FaceEnrollmentQualityResult.Rejected)

        val vaultAccepted = FaceEnrollmentQualityGate.evaluate(
            facesDetected = 1,
            faceBoxWidthPx = 190,
            frameWidthPx = 1000,
            yawDegrees = 24f,
            rollDegrees = -14f,
            leftEyeOpenProb = 0.45f,
            rightEyeOpenProb = 0.50f,
            allowRelaxedQuality = true,
        )
        assertTrue(vaultAccepted is FaceEnrollmentQualityResult.Accepted)

        // Multi-face frames are ALWAYS rejected even in relaxed mode
        val vaultMultiRejected = FaceEnrollmentQualityGate.evaluate(
            facesDetected = 2,
            faceBoxWidthPx = 300,
            frameWidthPx = 1000,
            yawDegrees = 0f,
            rollDegrees = 0f,
            leftEyeOpenProb = 0.9f,
            rightEyeOpenProb = 0.9f,
            allowRelaxedQuality = true,
        )
        assertTrue(vaultMultiRejected is FaceEnrollmentQualityResult.Rejected)
    }

    @Test
    fun `tflite cosine calibration, centroid averaging, 128D folding, and pure deep prioritization work accurately`() {
        // Calibration mapping: raw cosine 0.595 -> 0.50, 0.6775 -> 0.65, 0.815 -> 0.90
        assertEquals(0.50f, FaceSignatureMatcher.calibrateTfliteCosineScore(0.595f), 0.001f)
        assertEquals(0.65f, FaceSignatureMatcher.calibrateTfliteCosineScore(0.6775f), 0.001f)
        assertEquals(0.90f, FaceSignatureMatcher.calibrateTfliteCosineScore(0.815f), 0.001f)

        // Centroid averaging produces a unit-length L2 vector
        val vecA = normalizeEmbedding(FloatArray(128) { idx -> if (idx == 0) 1f else 0f })
        val vecB = normalizeEmbedding(FloatArray(128) { idx -> if (idx == 1) 1f else 0f })
        val centroid = FaceSignatureMatcher.averageAndNormalizeEmbeddings(listOf(vecA, vecB))
        assertEquals(128, centroid.size)
        val norm = sqrt(centroid.fold(0f) { acc, v -> acc + v * v })
        assertEquals(1.0f, norm, 0.001f)
        assertTrue(FaceSignatureMatcher.cosineSimilaritySigned(centroid, vecA) > 0.70f)

        // Fallback 128D folding preserves unit norm and separates distinct identities
        val owner48 = buildRealisticHumanFace48(isStranger = false)
        val stranger48 = buildRealisticHumanFace48(isStranger = true)
        val ownerFolded = FaceSignatureMatcher.foldIdentityTo128D(
            identity512 = FaceSignatureMatcher.computeIdentityDescriptor48x48(owner48),
        )
        val strangerFolded = FaceSignatureMatcher.foldIdentityTo128D(
            identity512 = FaceSignatureMatcher.computeIdentityDescriptor48x48(stranger48),
        )
        assertEquals(FaceSignatureMatcher.TFLITE_EMBEDDING_DIMENSION, ownerFolded.size)
        assertTrue(
            FaceSignatureMatcher.cosineSimilaritySigned(ownerFolded, ownerFolded) >
                FaceSignatureMatcher.cosineSimilaritySigned(ownerFolded, strangerFolded)
        )

        // Pure TFLite prioritization: identical deep embeddings score ~1.0 even when structural luma vectors differ
        val enrolled = buildSyntheticFaceGrid()
        val (ownerLuma, ownerEdge) = FaceSignatureMatcher.computeVectorsFromLumaGrid(enrolled)
        val (strangerLuma, strangerEdge) = FaceSignatureMatcher.computeVectorsFromLumaGrid(buildDifferentPersonGrid())
        val template = OwnerFaceTemplate(
            id = "deep-priority",
            label = "Front",
            lumaVector = ownerLuma,
            edgeVector = ownerEdge,
            deepEmbedding = vecA,
            detectorEngine = OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT,
            enrolledAtMillis = 1_000L,
        )
        val deepScore = FaceSignatureMatcher.scoreTemplateEnsemble(
            probeLuma = strangerLuma,
            probeEdge = strangerEdge,
            probeHog = emptyList(),
            probeGeometry = emptyList(),
            template = template,
            probeDeep = vecA,
        )
        assertEquals(1.0f, deepScore, 0.001f)
    }
}
