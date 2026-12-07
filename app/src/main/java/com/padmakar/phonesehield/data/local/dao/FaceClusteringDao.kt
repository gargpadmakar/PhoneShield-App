package com.padmakar.phonesehield.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.padmakar.phonesehield.data.local.entity.FaceEmbeddingEntity
import com.padmakar.phonesehield.data.local.entity.IntruderPhotoEntity
import com.padmakar.phonesehield.data.local.entity.RecognizedPersonEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FaceClusteringDao {
    @Query(
        "SELECT * FROM recognized_persons ORDER BY isOwner DESC, photoCount DESC, updatedAt DESC, personId ASC"
    )
    fun observeAllPersons(): Flow<List<RecognizedPersonEntity>>

    @Query(
        "SELECT DISTINCT photoId FROM face_embeddings WHERE personId = :personId"
    )
    fun observePhotoIdsForPerson(personId: Long): Flow<List<Long>>

    @Query(
        "SELECT * FROM recognized_persons ORDER BY isOwner DESC, photoCount DESC, updatedAt DESC, personId ASC"
    )
    suspend fun getAllPersons(): List<RecognizedPersonEntity>

    @Query("SELECT * FROM recognized_persons WHERE personId = :personId LIMIT 1")
    suspend fun getPersonById(personId: Long): RecognizedPersonEntity?

    @Query("SELECT * FROM recognized_persons WHERE isOwner = 1 ORDER BY personId ASC LIMIT 1")
    suspend fun getOwnerPerson(): RecognizedPersonEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPerson(person: RecognizedPersonEntity): Long

    @Query("UPDATE recognized_persons SET name = :name, updatedAt = :updatedAt WHERE personId = :personId")
    suspend fun renamePerson(personId: Long, name: String, updatedAt: Long)

    @Query(
        "UPDATE recognized_persons SET isOwner = :isOwner, name = :name, updatedAt = :updatedAt WHERE personId = :personId"
    )
    suspend fun updatePersonIdentity(personId: Long, isOwner: Boolean, name: String, updatedAt: Long)

    @Query(
        "UPDATE recognized_persons SET avatarCropPath = :avatarCropPath, updatedAt = :updatedAt WHERE personId = :personId"
    )
    suspend fun updatePersonAvatar(personId: Long, avatarCropPath: String, updatedAt: Long)

    @Query(
        "UPDATE recognized_persons SET photoCount = :photoCount, updatedAt = :updatedAt WHERE personId = :personId"
    )
    suspend fun updatePersonPhotoCount(personId: Long, photoCount: Int, updatedAt: Long)

    @Query("DELETE FROM recognized_persons WHERE personId = :personId")
    suspend fun deletePersonById(personId: Long)

    @Query("DELETE FROM recognized_persons")
    suspend fun clearAllPersons()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEmbedding(embedding: FaceEmbeddingEntity): Long

    @Query("SELECT * FROM face_embeddings ORDER BY capturedAt DESC, embeddingId DESC")
    suspend fun getAllEmbeddings(): List<FaceEmbeddingEntity>

    @Query(
        "SELECT * FROM face_embeddings WHERE personId = :personId ORDER BY qualityScore DESC, capturedAt DESC"
    )
    suspend fun getEmbeddingsForPerson(personId: Long): List<FaceEmbeddingEntity>

    @Query("SELECT * FROM face_embeddings WHERE photoId = :photoId")
    suspend fun getEmbeddingsForPhoto(photoId: Long): List<FaceEmbeddingEntity>

    @Query("SELECT COUNT(*) FROM face_embeddings WHERE photoId = :photoId")
    suspend fun countEmbeddingsForPhoto(photoId: Long): Int

    @Query("SELECT COUNT(DISTINCT photoId) FROM face_embeddings WHERE personId = :personId")
    suspend fun countDistinctPhotosForPerson(personId: Long): Int

    @Query("UPDATE face_embeddings SET personId = :targetPersonId WHERE personId = :sourcePersonId")
    suspend fun reassignEmbeddings(sourcePersonId: Long, targetPersonId: Long)

    @Query(
        "SELECT p.* FROM intruder_photos p WHERE NOT EXISTS (SELECT 1 FROM face_embeddings fe WHERE fe.photoId = p.id) ORDER BY p.timestampMillis DESC LIMIT :limit"
    )
    suspend fun getUnindexedPhotos(limit: Int = 100): List<IntruderPhotoEntity>

    @Query("SELECT * FROM intruder_photos WHERE id = :photoId LIMIT 1")
    suspend fun getPhotoById(photoId: Long): IntruderPhotoEntity?

    @Query("DELETE FROM face_embeddings")
    suspend fun clearAllEmbeddings()
}
