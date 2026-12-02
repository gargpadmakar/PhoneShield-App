package com.padmakar.phonesehield.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.padmakar.phonesehield.data.local.entity.AppUsageRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AppUsageRecordDao {
    @Query(
        """
        SELECT * FROM app_usage_records
        WHERE bucketDateEpochDay >= :sinceEpochDay
        ORDER BY usageDurationMillis DESC
        """
    )
    fun observeUsageSince(sinceEpochDay: Long): Flow<List<AppUsageRecordEntity>>

    @Query("SELECT COUNT(DISTINCT packageName) FROM app_usage_records WHERE bucketDateEpochDay >= :sinceEpochDay")
    suspend fun getDistinctAppsCountSince(sinceEpochDay: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecords(records: List<AppUsageRecordEntity>)

    @Query("DELETE FROM app_usage_records WHERE bucketDateEpochDay = :bucketDateEpochDay")
    suspend fun deleteBucket(bucketDateEpochDay: Long)

    @Query("DELETE FROM app_usage_records WHERE bucketDateEpochDay < :cutoffEpochDay")
    suspend fun deleteRecordsOlderThan(cutoffEpochDay: Long): Int

    @Query("DELETE FROM app_usage_records")
    suspend fun clearAllUsageRecords()
}
