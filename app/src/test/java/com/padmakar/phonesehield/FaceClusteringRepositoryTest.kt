package com.padmakar.phonesehield

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.padmakar.phonesehield.core.camera.ExtractedFaceEmbedding
import com.padmakar.phonesehield.core.camera.FaceBoundingBox
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.MultiFacePolicy
import com.padmakar.phonesehield.core.camera.OwnerFaceExtractionResult
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import com.padmakar.phonesehield.core.camera.OwnerFaceVerifier
import com.padmakar.phonesehield.core.camera.OwnerVerificationOutcome
import com.padmakar.phonesehield.core.storage.IntruderImageStorage
import com.padmakar.phonesehield.data.local.PhoneShieldDatabase
import com.padmakar.phonesehield.data.local.entity.IntruderPhotoEntity
import com.padmakar.phonesehield.data.repository.FaceClusteringRepository
import com.padmakar.phonesehield.data.repository.PromoteOwnerResult
import java.io.File
import kotlin.math.sqrt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FaceClusteringRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: PhoneShieldDatabase
    private lateinit var prefsRepo: FakePreferencesRepository
    private lateinit var imageStorage: IntruderImageStorage
    private lateinit var fakeVerifier: SyntheticVectorFaceVerifier
    private lateinit var repository: FaceClusteringRepository
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PhoneShieldDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsRepo = FakePreferencesRepository()
        imageStorage = IntruderImageStorage(context)
        fakeVerifier = SyntheticVectorFaceVerifier()
        repository = FaceClusteringRepository(
            database = db,
            faceClusteringDao = db.faceClusteringDao(),
            preferencesRepository = prefsRepo,
            ownerFaceVerifier = fakeVerifier,
            imageStorage = imageStorage,
        )
    }

    @After
    fun tearDown() {
        db.close()
        imageStorage.clearAllFaceAvatars()
        tempFiles.forEach { it.delete() }
    }

    private fun createDummyPhotoFile(name: String): File {
        val file = File(context.cacheDir, name).apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
        }
        tempFiles += file
        return file
    }

    private suspend fun insertPhoto(filePath: String, timestamp: Long): Long {
        return db.intruderPhotoDao().insertPhoto(
            IntruderPhotoEntity(
                eventId = null,
                filePath = filePath,
                triggerReason = "Test capture",
                failedAttemptsCount = 0,
                capturedWithConsent = true,
                timestampMillis = timestamp,
                isReviewed = false,
            )
        )
    }

    private fun basisVector(dominantIndex: Int, secondaryIndex: Int = dominantIndex, weight2: Float = 0f): List<Float> {
        val raw = FloatArray(128)
        raw[dominantIndex] = 1f
        if (weight2 != 0f) {
            raw[secondaryIndex] += weight2
        }
        var sq = 0f
        for (v in raw) sq += v * v
        val norm = sqrt(sq)
        return List(128) { i -> raw[i] / norm }
    }

    private fun makeTemplate(id: String, label: String, deepVec: List<Float>): OwnerFaceTemplate {
        return OwnerFaceTemplate(
            id = id,
            label = label,
            lumaVector = List(FaceSignatureMatcher.VECTOR_LENGTH) { 0f },
            edgeVector = List(FaceSignatureMatcher.VECTOR_LENGTH) { 0f },
            deepEmbedding = deepVec,
            detectorEngine = OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT,
            enrolledAtMillis = 1_000L,
        )
    }

    @Test
    fun `clusters matching embeddings, assigns Owner automatically, and supports rename merge promote and prune`() = runTest {
        val ownerVec = basisVector(0)
        val strangerAVec1 = basisVector(10)
        val strangerAVec2 = basisVector(10, 11, 0.25f) // cosine ~0.97 with strangerAVec1
        val strangerBVec = basisVector(40)

        prefsRepo.addOwnerFaceTemplate(makeTemplate("owner-t1", "Front", ownerVec))

        val p1File = createDummyPhotoFile("p1.jpg")
        val p2File = createDummyPhotoFile("p2.jpg")
        val p3File = createDummyPhotoFile("p3.jpg")
        val p4File = createDummyPhotoFile("p4.jpg")

        fakeVerifier.embeddingsByPath[p1File.absolutePath] = listOf(
            ExtractedFaceEmbedding(
                boundingBox = FaceBoundingBox(10, 10, 90, 90),
                embedding = strangerAVec1,
                qualityScore = 0.85f,
                isTfliteEmbedding = true,
                detectorEngine = OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT,
                candidateTemplate = makeTemplate("cand-a1", "Cand A1", strangerAVec1),
            )
        )
        fakeVerifier.embeddingsByPath[p2File.absolutePath] = listOf(
            ExtractedFaceEmbedding(
                boundingBox = FaceBoundingBox(12, 12, 92, 92),
                embedding = strangerAVec2,
                qualityScore = 0.88f,
                isTfliteEmbedding = true,
                detectorEngine = OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT,
                candidateTemplate = makeTemplate("cand-a2", "Cand A2", strangerAVec2),
            )
        )
        fakeVerifier.embeddingsByPath[p3File.absolutePath] = listOf(
            ExtractedFaceEmbedding(
                boundingBox = FaceBoundingBox(20, 20, 100, 100),
                embedding = ownerVec,
                qualityScore = 0.92f,
                isTfliteEmbedding = true,
                detectorEngine = OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT,
                candidateTemplate = makeTemplate("cand-owner", "Cand Owner", ownerVec),
            )
        )
        fakeVerifier.embeddingsByPath[p4File.absolutePath] = listOf(
            ExtractedFaceEmbedding(
                boundingBox = FaceBoundingBox(15, 15, 95, 95),
                embedding = strangerBVec,
                qualityScore = 0.82f,
                isTfliteEmbedding = true,
                detectorEngine = OwnerFaceTemplate.ENGINE_TFLITE_ML_KIT,
                candidateTemplate = makeTemplate("cand-b", "Cand B", strangerBVec),
            )
        )

        val photoId1 = insertPhoto(p1File.absolutePath, 1_000L)
        val photoId2 = insertPhoto(p2File.absolutePath, 2_000L)
        val photoId3 = insertPhoto(p3File.absolutePath, 3_000L)
        val photoId4 = insertPhoto(p4File.absolutePath, 4_000L)

        repository.indexPhotoNow(photoId1, p1File.absolutePath, 1_000L)
        repository.indexPhotoNow(photoId2, p2File.absolutePath, 2_000L)
        repository.indexPhotoNow(photoId3, p3File.absolutePath, 3_000L)
        repository.indexPhotoNow(photoId4, p4File.absolutePath, 4_000L)

        var persons = repository.observeAllPersons().first()
        assertEquals(3, persons.size)

        val ownerPerson = persons.firstOrNull { it.isOwner }
        val person1 = persons.firstOrNull { it.name == "Person #1" }
        val person2 = persons.firstOrNull { it.name == "Person #2" }
        assertNotNull(ownerPerson)
        assertNotNull(person1)
        assertNotNull(person2)
        assertEquals(1, ownerPerson!!.photoCount)
        assertEquals(2, person1!!.photoCount)
        assertEquals(1, person2!!.photoCount)
        assertTrue(person1.avatarCropPath.isNotBlank() && File(person1.avatarCropPath).exists())

        // Filter query returns exact photo IDs for Person #1
        assertEquals(setOf(photoId1, photoId2), repository.observePhotoIdsForPerson(person1.personId).first())

        // Rename Person #1 -> "Roommate"
        assertTrue(repository.renamePerson(person1.personId, "Roommate"))
        persons = repository.observeAllPersons().first()
        assertEquals("Roommate", persons.first { it.personId == person1.personId }.name)

        // Merge Person #2 into Roommate
        assertTrue(repository.mergePersons(sourcePersonId = person2.personId, targetPersonId = person1.personId))
        persons = repository.observeAllPersons().first()
        assertEquals(2, persons.size)
        assertEquals(3, persons.first { it.personId == person1.personId }.photoCount)
        assertEquals(setOf(photoId1, photoId2, photoId4), repository.observePhotoIdsForPerson(person1.personId).first())

        // Promote Roommate to Owner -> merges cleanly into existing Owner cluster and syncs new template(s)
        val beforeTemplateCount = prefsRepo.observePreferences().first().ownerFaceTemplates.size
        val promoteResult = repository.promotePersonToOwner(person1.personId)
        assertTrue(promoteResult is PromoteOwnerResult.Promoted)
        val promoted = promoteResult as PromoteOwnerResult.Promoted
        assertTrue(promoted.mergedIntoExistingOwner)
        assertTrue(promoted.templatesAdded >= 1)
        assertTrue(prefsRepo.observePreferences().first().ownerFaceTemplates.size > beforeTemplateCount)

        persons = repository.observeAllPersons().first()
        assertEquals(1, persons.size)
        assertTrue(persons.single().isOwner)
        assertEquals(4, persons.single().photoCount)

        // Delete one photo and sync counts
        db.intruderPhotoDao().deletePhotoById(photoId4)
        repository.syncPersonCountsAndPruneOrphans()
        persons = repository.observeAllPersons().first()
        assertFalse(persons.single().photoCount == 4)
        assertEquals(3, persons.single().photoCount)
    }

    private class SyntheticVectorFaceVerifier : OwnerFaceVerifier {
        val embeddingsByPath = mutableMapOf<String, List<ExtractedFaceEmbedding>>()

        override suspend fun verifyCapturedPhoto(
            filePath: String,
            templates: List<OwnerFaceTemplate>,
            threshold: Float,
            policy: MultiFacePolicy,
        ): OwnerVerificationOutcome = OwnerVerificationOutcome.NoClearFaceDetected

        override suspend fun extractFaceTemplate(
            filePath: String,
            label: String,
            nowMillis: Long,
            stepKey: String,
            stepTitle: String,
            allowRelaxedQuality: Boolean,
        ): OwnerFaceExtractionResult {
            val first = embeddingsByPath[filePath]?.firstOrNull()?.candidateTemplate
                ?: return OwnerFaceExtractionResult.NoFaceDetected
            return OwnerFaceExtractionResult.Success(first.copy(label = label, enrolledAtMillis = nowMillis))
        }

        override suspend fun extractAllFaceEmbeddings(filePath: String): List<ExtractedFaceEmbedding> =
            embeddingsByPath[filePath].orEmpty()

        override suspend fun cropFaceAvatarToFile(
            filePath: String,
            boundingBox: FaceBoundingBox,
            outputPath: String,
        ): Boolean {
            File(outputPath).apply {
                parentFile?.mkdirs()
                writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()))
            }
            return true
        }
    }
}
