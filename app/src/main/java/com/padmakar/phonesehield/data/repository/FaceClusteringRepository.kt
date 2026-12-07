package com.padmakar.phonesehield.data.repository

import androidx.room.withTransaction
import com.padmakar.phonesehield.core.camera.ExtractedFaceEmbedding
import com.padmakar.phonesehield.core.camera.FaceBoundingBox
import com.padmakar.phonesehield.core.camera.FaceClusteringIndexer
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.OwnerFaceExtractionResult
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import com.padmakar.phonesehield.core.camera.OwnerFaceVerifier
import com.padmakar.phonesehield.core.storage.IntruderImageStorage
import com.padmakar.phonesehield.data.local.PhoneShieldDatabase
import com.padmakar.phonesehield.data.local.dao.FaceClusteringDao
import com.padmakar.phonesehield.data.local.entity.FaceEmbeddingEntity
import com.padmakar.phonesehield.data.local.entity.RecognizedPersonEntity
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

sealed interface PromoteOwnerResult {
    data class Promoted(
        val ownerPersonId: Long,
        val templatesAdded: Int,
        val mergedIntoExistingOwner: Boolean,
    ) : PromoteOwnerResult

    data class Failed(val reason: String) : PromoteOwnerResult
}

@Singleton
class FaceClusteringRepository @Inject constructor(
    private val database: PhoneShieldDatabase,
    private val faceClusteringDao: FaceClusteringDao,
    private val preferencesRepository: PreferencesRepository,
    private val ownerFaceVerifier: OwnerFaceVerifier,
    private val imageStorage: IntruderImageStorage,
) : FaceClusteringIndexer {

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clusteringMutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun observeAllPersons(): Flow<List<RecognizedPersonEntity>> =
        faceClusteringDao.observeAllPersons()

    fun observePhotoIdsForPerson(personId: Long): Flow<Set<Long>> =
        faceClusteringDao.observePhotoIdsForPerson(personId).map { it.toSet() }

    override fun scheduleIndexCapturedPhoto(
        photoId: Long,
        filePath: String,
        capturedAtMillis: Long,
    ) {
        if (photoId <= 0L || filePath.isBlank()) return
        backgroundScope.launch {
            runCatching {
                indexPhotoNow(
                    photoId = photoId,
                    filePath = filePath,
                    capturedAtMillis = capturedAtMillis,
                )
            }
        }
    }

    suspend fun indexPhotoNow(
        photoId: Long,
        filePath: String,
        capturedAtMillis: Long,
        cosineThreshold: Float = FaceSignatureMatcher.DEFAULT_CLUSTER_COSINE_THRESHOLD,
    ): Int = withContext(Dispatchers.IO) {
        if (photoId <= 0L || filePath.isBlank()) return@withContext 0

        // Extract embeddings outside the DB mutex wait if possible? Keep under mutex so sequential
        // batch photos reuse newly created Person #N clusters without duplicate cluster creation.
        clusteringMutex.withLock {
            if (faceClusteringDao.getPhotoById(photoId) == null) return@withLock 0
            if (faceClusteringDao.countEmbeddingsForPhoto(photoId) > 0) return@withLock 0

            val extractedFaces = ownerFaceVerifier.extractAllFaceEmbeddings(filePath)
            if (extractedFaces.isEmpty()) return@withLock 0

            val prefs = preferencesRepository.observePreferences().first()
            val ownerTemplates = prefs.ownerFaceTemplates
            val ownerMatchThreshold = prefs.ownerMatchThresholdPercent.coerceIn(
                FaceSignatureMatcher.MIN_MATCH_THRESHOLD_PERCENT,
                FaceSignatureMatcher.MAX_MATCH_THRESHOLD_PERCENT,
            ) / 100f
            val existingPersons = faceClusteringDao.getAllPersons().toMutableList()
            val existingEmbeddings = faceClusteringDao.getAllEmbeddings()

            val vectorsByPerson = HashMap<Long, MutableList<List<Float>>>()
            for (entity in existingEmbeddings) {
                val vec = decodeVector(entity.embeddingJson)
                if (vec.isNotEmpty()) {
                    vectorsByPerson.getOrPut(entity.personId) { mutableListOf() }.add(vec)
                }
            }
            val centroidsByPerson = HashMap<Long, List<Float>>()
            for ((personId, vectors) in vectorsByPerson) {
                val centroid = FaceSignatureMatcher.averageAndNormalizeEmbeddings(vectors)
                if (centroid.isNotEmpty()) {
                    centroidsByPerson[personId] = centroid
                }
            }

            var nextPersonSequence = computeNextPersonNumber(existingPersons)
            val affectedPersonIds = linkedSetOf<Long>()
            var indexedCount = 0

            for (face in extractedFaces) {
                if (face.embedding.isEmpty()) continue

                val ownerMatched = isFaceMatchedToOwner(
                    face = face,
                    ownerTemplates = ownerTemplates,
                    ownerMatchThreshold = ownerMatchThreshold,
                    fallbackCosineThreshold = cosineThreshold,
                )

                val resolvedPersonId = if (ownerMatched) {
                    val existingOwner = existingPersons.firstOrNull { it.isOwner }
                    if (existingOwner != null) {
                        if (existingOwner.avatarCropPath.isBlank() || !File(existingOwner.avatarCropPath).exists()) {
                            val avatarPath = cropAvatarIfPossible(filePath, face.boundingBox)
                            if (avatarPath.isNotBlank()) {
                                faceClusteringDao.updatePersonAvatar(
                                    personId = existingOwner.personId,
                                    avatarCropPath = avatarPath,
                                    updatedAt = capturedAtMillis,
                                )
                                val idx = existingPersons.indexOfFirst { it.personId == existingOwner.personId }
                                if (idx >= 0) {
                                    existingPersons[idx] = existingOwner.copy(avatarCropPath = avatarPath)
                                }
                            }
                        }
                        existingOwner.personId
                    } else {
                        val avatarPath = cropAvatarIfPossible(filePath, face.boundingBox)
                        val createdOwner = RecognizedPersonEntity(
                            name = OWNER_DEFAULT_NAME,
                            isOwner = true,
                            avatarCropPath = avatarPath,
                            photoCount = 0,
                            createdAt = capturedAtMillis,
                            updatedAt = capturedAtMillis,
                        )
                        val insertedId = faceClusteringDao.insertPerson(createdOwner)
                        existingPersons += createdOwner.copy(personId = insertedId)
                        insertedId
                    }
                } else {
                    val bestClusterMatch = findBestMatchingPerson(
                        face = face,
                        existingPersons = existingPersons,
                        centroidsByPerson = centroidsByPerson,
                        vectorsByPerson = vectorsByPerson,
                        cosineThreshold = cosineThreshold,
                    )
                    if (bestClusterMatch != null) {
                        val matchedPerson = existingPersons.firstOrNull { it.personId == bestClusterMatch }
                        if (matchedPerson != null &&
                            (matchedPerson.avatarCropPath.isBlank() || !File(matchedPerson.avatarCropPath).exists())
                        ) {
                            val avatarPath = cropAvatarIfPossible(filePath, face.boundingBox)
                            if (avatarPath.isNotBlank()) {
                                faceClusteringDao.updatePersonAvatar(
                                    personId = matchedPerson.personId,
                                    avatarCropPath = avatarPath,
                                    updatedAt = capturedAtMillis,
                                )
                                val idx = existingPersons.indexOfFirst { it.personId == matchedPerson.personId }
                                if (idx >= 0) {
                                    existingPersons[idx] = matchedPerson.copy(avatarCropPath = avatarPath)
                                }
                            }
                        }
                        bestClusterMatch
                    } else {
                        val avatarPath = cropAvatarIfPossible(filePath, face.boundingBox)
                        val assignedNumber = nextPersonSequence++
                        val createdPerson = RecognizedPersonEntity(
                            name = "Person #$assignedNumber",
                            isOwner = false,
                            avatarCropPath = avatarPath,
                            photoCount = 0,
                            createdAt = capturedAtMillis,
                            updatedAt = capturedAtMillis,
                        )
                        val insertedId = faceClusteringDao.insertPerson(createdPerson)
                        existingPersons += createdPerson.copy(personId = insertedId)
                        insertedId
                    }
                }

                val boxJson = runCatching { json.encodeToString(face.boundingBox) }.getOrDefault("")
                val embJson = runCatching { json.encodeToString(face.embedding) }.getOrDefault("")
                if (embJson.isBlank()) continue

                faceClusteringDao.insertEmbedding(
                    FaceEmbeddingEntity(
                        personId = resolvedPersonId,
                        photoId = photoId,
                        faceBoxJson = boxJson,
                        embeddingJson = embJson,
                        qualityScore = face.qualityScore,
                        capturedAt = capturedAtMillis,
                    )
                )

                val personVecs = vectorsByPerson.getOrPut(resolvedPersonId) { mutableListOf() }
                personVecs.add(face.embedding)
                val updatedCentroid = FaceSignatureMatcher.averageAndNormalizeEmbeddings(personVecs)
                if (updatedCentroid.isNotEmpty()) {
                    centroidsByPerson[resolvedPersonId] = updatedCentroid
                }
                affectedPersonIds += resolvedPersonId
                indexedCount++
            }

            for (personId in affectedPersonIds) {
                val distinctPhotos = faceClusteringDao.countDistinctPhotosForPerson(personId)
                faceClusteringDao.updatePersonPhotoCount(
                    personId = personId,
                    photoCount = distinctPhotos,
                    updatedAt = capturedAtMillis,
                )
            }
            indexedCount
        }
    }

    suspend fun backfillUnindexedPhotos(limit: Int = 80): Int = withContext(Dispatchers.IO) {
        val unindexed = clusteringMutex.withLock {
            faceClusteringDao.getUnindexedPhotos(limit = limit)
        }
        var totalFacesIndexed = 0
        for (photo in unindexed) {
            if (File(photo.filePath).exists()) {
                totalFacesIndexed += indexPhotoNow(
                    photoId = photo.id,
                    filePath = photo.filePath,
                    capturedAtMillis = photo.timestampMillis,
                )
            }
        }
        syncPersonCountsAndPruneOrphans()
        totalFacesIndexed
    }

    suspend fun syncPersonCountsAndPruneOrphans() = withContext(Dispatchers.IO) {
        clusteringMutex.withLock {
            val now = System.currentTimeMillis()
            val allPersons = faceClusteringDao.getAllPersons()
            for (person in allPersons) {
                val count = faceClusteringDao.countDistinctPhotosForPerson(person.personId)
                if (count == 0 && !person.isOwner) {
                    faceClusteringDao.deletePersonById(person.personId)
                    if (person.avatarCropPath.isNotBlank()) {
                        imageStorage.deleteFileAtPath(person.avatarCropPath)
                    }
                } else if (count != person.photoCount) {
                    faceClusteringDao.updatePersonPhotoCount(
                        personId = person.personId,
                        photoCount = count,
                        updatedAt = now,
                    )
                }
            }
        }
    }

    suspend fun renamePerson(
        personId: Long,
        newName: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) return@withContext false
        clusteringMutex.withLock {
            if (faceClusteringDao.getPersonById(personId) == null) return@withLock false
            faceClusteringDao.renamePerson(
                personId = personId,
                name = trimmed,
                updatedAt = System.currentTimeMillis(),
            )
            true
        }
    }

    suspend fun mergePersons(
        sourcePersonId: Long,
        targetPersonId: Long,
    ): Boolean = withContext(Dispatchers.IO) {
        if (sourcePersonId == targetPersonId) return@withContext false
        clusteringMutex.withLock {
            val source = faceClusteringDao.getPersonById(sourcePersonId) ?: return@withLock false
            val target = faceClusteringDao.getPersonById(targetPersonId) ?: return@withLock false
            val now = System.currentTimeMillis()
            var obsoleteAvatarToDelete: String? = null

            database.withTransaction {
                faceClusteringDao.reassignEmbeddings(
                    sourcePersonId = sourcePersonId,
                    targetPersonId = targetPersonId,
                )

                val targetHasOwner = target.isOwner || source.isOwner
                val resolvedName = when {
                    target.isOwner -> target.name
                    source.isOwner && target.name.startsWith("Person #") -> source.name
                    else -> target.name
                }
                if (targetHasOwner != target.isOwner || resolvedName != target.name) {
                    faceClusteringDao.updatePersonIdentity(
                        personId = targetPersonId,
                        isOwner = targetHasOwner,
                        name = resolvedName,
                        updatedAt = now,
                    )
                }

                val targetAvatarMissing = target.avatarCropPath.isBlank() || !File(target.avatarCropPath).exists()
                val sourceAvatarValid = source.avatarCropPath.isNotBlank() && File(source.avatarCropPath).exists()
                if (targetAvatarMissing && sourceAvatarValid) {
                    faceClusteringDao.updatePersonAvatar(
                        personId = targetPersonId,
                        avatarCropPath = source.avatarCropPath,
                        updatedAt = now,
                    )
                } else if (source.avatarCropPath.isNotBlank() && source.avatarCropPath != target.avatarCropPath) {
                    obsoleteAvatarToDelete = source.avatarCropPath
                }

                faceClusteringDao.deletePersonById(sourcePersonId)
                val distinctPhotos = faceClusteringDao.countDistinctPhotosForPerson(targetPersonId)
                faceClusteringDao.updatePersonPhotoCount(
                    personId = targetPersonId,
                    photoCount = distinctPhotos,
                    updatedAt = now,
                )
            }

            obsoleteAvatarToDelete?.let { imageStorage.deleteFileAtPath(it) }
            true
        }
    }

    suspend fun promotePersonToOwner(personId: Long): PromoteOwnerResult = withContext(Dispatchers.IO) {
        clusteringMutex.withLock {
            val person = faceClusteringDao.getPersonById(personId)
                ?: return@withLock PromoteOwnerResult.Failed("Person cluster no longer exists.")

            val embeddings = faceClusteringDao.getEmbeddingsForPerson(personId)
            var templatesAdded = 0
            val processedPhotoIds = mutableSetOf<Long>()

            for (emb in embeddings) {
                if (templatesAdded >= 5) break
                if (!processedPhotoIds.add(emb.photoId)) continue
                val photo = faceClusteringDao.getPhotoById(emb.photoId) ?: continue
                if (!File(photo.filePath).exists()) continue

                val extracted = extractBestTemplateForEmbedding(
                    photoPath = photo.filePath,
                    storedBoxJson = emb.faceBoxJson,
                    templateIndex = templatesAdded,
                ) ?: continue

                preferencesRepository.addOwnerFaceTemplate(extracted)
                templatesAdded++
            }

            if (templatesAdded == 0) {
                return@withLock PromoteOwnerResult.Failed(
                    "Could not extract a clear Owner Face template from this person's photos. Enroll via Settings camera instead."
                )
            }

            val now = System.currentTimeMillis()
            val existingOwner = faceClusteringDao.getOwnerPerson()?.takeIf { it.personId != personId }
            if (existingOwner != null) {
                var obsoleteAvatar: String? = null
                database.withTransaction {
                    faceClusteringDao.reassignEmbeddings(
                        sourcePersonId = personId,
                        targetPersonId = existingOwner.personId,
                    )
                    if (person.avatarCropPath.isNotBlank() && person.avatarCropPath != existingOwner.avatarCropPath) {
                        if (existingOwner.avatarCropPath.isBlank()) {
                            faceClusteringDao.updatePersonAvatar(
                                personId = existingOwner.personId,
                                avatarCropPath = person.avatarCropPath,
                                updatedAt = now,
                            )
                        } else {
                            obsoleteAvatar = person.avatarCropPath
                        }
                    }
                    faceClusteringDao.deletePersonById(personId)
                    val newCount = faceClusteringDao.countDistinctPhotosForPerson(existingOwner.personId)
                    faceClusteringDao.updatePersonPhotoCount(
                        personId = existingOwner.personId,
                        photoCount = newCount,
                        updatedAt = now,
                    )
                }
                obsoleteAvatar?.let { imageStorage.deleteFileAtPath(it) }
                PromoteOwnerResult.Promoted(
                    ownerPersonId = existingOwner.personId,
                    templatesAdded = templatesAdded,
                    mergedIntoExistingOwner = true,
                )
            } else {
                val updatedName = if (person.name.startsWith("Person #")) OWNER_DEFAULT_NAME else person.name
                faceClusteringDao.updatePersonIdentity(
                    personId = personId,
                    isOwner = true,
                    name = updatedName,
                    updatedAt = now,
                )
                PromoteOwnerResult.Promoted(
                    ownerPersonId = personId,
                    templatesAdded = templatesAdded,
                    mergedIntoExistingOwner = false,
                )
            }
        }
    }

    suspend fun promotePhotoClusterToOwnerBeforeDismiss(photoId: Long) = withContext(Dispatchers.IO) {
        val personIds = clusteringMutex.withLock {
            faceClusteringDao.getEmbeddingsForPhoto(photoId).map { it.personId }.distinct()
        }
        val primaryNonOwner = clusteringMutex.withLock {
            personIds.mapNotNull { faceClusteringDao.getPersonById(it) }.firstOrNull { !it.isOwner }
        }
        if (primaryNonOwner != null && primaryNonOwner.photoCount > 1) {
            promotePersonToOwner(primaryNonOwner.personId)
        }
    }

    suspend fun clearAllClusters() = withContext(Dispatchers.IO) {
        clusteringMutex.withLock {
            database.withTransaction {
                faceClusteringDao.clearAllEmbeddings()
                faceClusteringDao.clearAllPersons()
            }
            imageStorage.clearAllFaceAvatars()
        }
    }

    private suspend fun extractBestTemplateForEmbedding(
        photoPath: String,
        storedBoxJson: String,
        templateIndex: Int,
    ): OwnerFaceTemplate? {
        val label = "Vault Person #${templateIndex + 1}"
        val singleResult = ownerFaceVerifier.extractFaceTemplate(
            filePath = photoPath,
            label = label,
            stepKey = "",
            stepTitle = "Promoted Owner",
            allowRelaxedQuality = true,
        )
        if (singleResult is OwnerFaceExtractionResult.Success) {
            return singleResult.template
        }

        val allFaces = ownerFaceVerifier.extractAllFaceEmbeddings(photoPath)
        if (allFaces.isEmpty()) return null
        val targetBox = runCatching { json.decodeFromString<FaceBoundingBox>(storedBoxJson) }.getOrNull()
        val matchedFace = if (targetBox != null) {
            allFaces.minByOrNull { face ->
                val dx = (face.boundingBox.left + face.boundingBox.right) - (targetBox.left + targetBox.right)
                val dy = (face.boundingBox.top + face.boundingBox.bottom) - (targetBox.top + targetBox.bottom)
                dx * dx + dy * dy
            }
        } else {
            allFaces.maxByOrNull { it.qualityScore }
        }
        return matchedFace?.candidateTemplate?.copy(label = label)
    }

    private fun isFaceMatchedToOwner(
        face: ExtractedFaceEmbedding,
        ownerTemplates: List<OwnerFaceTemplate>,
        ownerMatchThreshold: Float,
        fallbackCosineThreshold: Float,
    ): Boolean {
        if (ownerTemplates.isEmpty() || face.embedding.isEmpty()) return false
        for (template in ownerTemplates) {
            if (face.isTfliteEmbedding && template.deepEmbedding.size == face.embedding.size) {
                val directCos = FaceSignatureMatcher.cosineSimilaritySigned(face.embedding, template.deepEmbedding)
                val mirroredCos = FaceSignatureMatcher.cosineSimilaritySigned(face.mirroredEmbedding, template.deepEmbedding)
                val calibrated = FaceSignatureMatcher.calibrateTfliteCosineScore(maxOf(directCos, mirroredCos))
                if (calibrated >= ownerMatchThreshold) return true
                continue
            }

            val candTemplate = face.candidateTemplate
            if (candTemplate != null &&
                candTemplate.lumaVector.size == FaceSignatureMatcher.VECTOR_LENGTH &&
                template.lumaVector.size == FaceSignatureMatcher.VECTOR_LENGTH
            ) {
                val directScore = FaceSignatureMatcher.scoreTemplateEnsemble(
                    probeLuma = candTemplate.lumaVector,
                    probeEdge = candTemplate.edgeVector,
                    probeHog = candTemplate.hogVector,
                    probeGeometry = candTemplate.geometryVector,
                    template = template,
                    probeDeep = candTemplate.deepEmbedding,
                    probeIdentity = candTemplate.identityVector,
                )
                if (directScore >= ownerMatchThreshold) return true
                continue
            }

            val templateVec = when {
                !face.isTfliteEmbedding && template.identityVector.size == FaceSignatureMatcher.IDENTITY_VECTOR_LENGTH ->
                    FaceSignatureMatcher.foldIdentityTo128D(
                        identity512 = template.identityVector,
                        hog144 = template.hogVector,
                        luma256 = template.lumaVector,
                    )
                template.deepEmbedding.size == face.embedding.size ->
                    template.deepEmbedding
                else -> emptyList()
            }
            if (templateVec.size != face.embedding.size) continue
            val directCos = FaceSignatureMatcher.cosineSimilaritySigned(face.embedding, templateVec)
            val mirroredCos = FaceSignatureMatcher.cosineSimilaritySigned(face.mirroredEmbedding, templateVec)
            if (maxOf(directCos, mirroredCos) >= fallbackCosineThreshold) return true
        }
        return false
    }

    private fun findBestMatchingPerson(
        face: ExtractedFaceEmbedding,
        existingPersons: List<RecognizedPersonEntity>,
        centroidsByPerson: Map<Long, List<Float>>,
        vectorsByPerson: Map<Long, List<List<Float>>>,
        cosineThreshold: Float,
    ): Long? {
        var bestPersonId: Long? = null
        var bestSim = cosineThreshold

        for (person in existingPersons) {
            val centroid = centroidsByPerson[person.personId]
            var personScore = if (centroid != null && centroid.size == face.embedding.size) {
                maxOf(
                    FaceSignatureMatcher.cosineSimilaritySigned(face.embedding, centroid),
                    FaceSignatureMatcher.cosineSimilaritySigned(face.mirroredEmbedding, centroid),
                )
            } else {
                -1f
            }

            val records = vectorsByPerson[person.personId].orEmpty()
            for (vec in records) {
                if (vec.size != face.embedding.size) continue
                val recordScore = maxOf(
                    FaceSignatureMatcher.cosineSimilaritySigned(face.embedding, vec),
                    FaceSignatureMatcher.cosineSimilaritySigned(face.mirroredEmbedding, vec),
                )
                if (recordScore > personScore) {
                    personScore = recordScore
                }
            }

            if (personScore >= bestSim) {
                bestSim = personScore
                bestPersonId = person.personId
            }
        }
        return bestPersonId
    }

    private suspend fun cropAvatarIfPossible(
        filePath: String,
        boundingBox: FaceBoundingBox,
    ): String {
        val avatarFile = imageStorage.createFaceAvatarFile()
        val ok = ownerFaceVerifier.cropFaceAvatarToFile(
            filePath = filePath,
            boundingBox = boundingBox,
            outputPath = avatarFile.absolutePath,
        )
        return if (ok) {
            avatarFile.absolutePath
        } else {
            avatarFile.delete()
            ""
        }
    }

    private fun computeNextPersonNumber(existingPersons: List<RecognizedPersonEntity>): Int {
        var maxNum = 0
        for (person in existingPersons) {
            val match = PERSON_NUMBER_REGEX.matchEntire(person.name.trim())
            val num = match?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (num != null && num > maxNum) {
                maxNum = num
            }
        }
        return maxNum + 1
    }

    private fun decodeVector(rawJson: String): List<Float> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<Float>>(rawJson) }.getOrDefault(emptyList())
    }

    companion object {
        const val OWNER_DEFAULT_NAME = "Owner"
        private val PERSON_NUMBER_REGEX = Regex("^Person #(\\d+)$")
    }
}
