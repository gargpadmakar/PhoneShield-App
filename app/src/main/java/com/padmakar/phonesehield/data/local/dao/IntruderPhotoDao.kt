package com.padmakar.phonesehield.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.padmakar.phonesehield.data.local.entity.IntruderPhotoEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface IntruderPhotoDao {
    @Query("SELECT * FROM intruder_photos ORDER BY timestampMillis DESC")
    fun observeAllPhotos(): Flow<List<IntruderPhotoEntity>>

    @Query("SELECT * FROM intruder_photos WHERE id = :photoId")
    fun observePhotoById(photoId: Long): Flow<IntruderPhotoEntity?>

    @Query("SELECT COUNT(*) FROM intruder_photos")
    fun observeTotalPhotosCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM intruder_photos WHERE isReviewed = 0")
    fun observeUnreviewedPhotosCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM intruder_photos")
    suspend fun getTotalPhotosCount(): Int

    @Query("SELECT COUNT(*) FROM intruder_photos WHERE timestampMillis >= :sinceMillis")
    suspend fun getPhotosCountSince(sinceMillis: Long): Int

    @Query("SELECT filePath FROM intruder_photos WHERE id = :photoId")
    suspend fun getFilePathById(photoId: Long): String?

    @Query("SELECT filePath FROM intruder_photos")
    suspend fun getAllFilePaths(): List<String>

    @Query("SELECT filePath FROM intruder_photos WHERE timestampMillis < :cutoffMillis")
    suspend fun getFilePathsOlderThan(cutoffMillis: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPhoto(photo: IntruderPhotoEntity): Long

    @Query("UPDATE intruder_photos SET isReviewed = 1 WHERE id = :photoId")
    suspend fun markPhotoReviewed(photoId: Long)

    @Query("DELETE FROM intruder_photos WHERE id = :photoId")
    suspend fun deletePhotoById(photoId: Long)

    @Query("DELETE FROM intruder_photos WHERE timestampMillis < :cutoffMillis")
    suspend fun deletePhotosOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM intruder_photos")
    suspend fun clearAllPhotos()
}
