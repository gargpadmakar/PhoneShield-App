package com.padmakar.phonesehield.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.padmakar.phonesehield.data.local.entity.AppNetworkBaselineEntity
import com.padmakar.phonesehield.data.local.entity.NetworkAnomalyEntity
import com.padmakar.phonesehield.data.local.entity.NetworkDataSampleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NetworkTelemetryDao {
    @Query(
        """
        SELECT * FROM app_network_baselines
        ORDER BY (lastKilledTxBytes + lastKilledRxBytes) DESC, (lastBackgroundTxBytes + lastBackgroundRxBytes) DESC, appName ASC
        """
    )
    fun observeAllBaselines(): Flow<List<AppNetworkBaselineEntity>>

    @Query("SELECT * FROM app_network_baselines")
    suspend fun getAllBaselines(): List<AppNetworkBaselineEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBaselines(baselines: List<AppNetworkBaselineEntity>)

    @Query("UPDATE app_network_baselines SET isAllowlisted = :allowlisted WHERE packageName = :packageName")
    suspend fun setPackageAllowlisted(packageName: String, allowlisted: Boolean)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSamples(samples: List<NetworkDataSampleEntity>)

    @Query(
        """
        SELECT * FROM network_data_samples
        WHERE packageName = :packageName
        ORDER BY windowEndMillis DESC
        LIMIT :limit
        """
    )
    fun observeSamplesForPackage(packageName: String, limit: Int = 30): Flow<List<NetworkDataSampleEntity>>

    @Query("SELECT * FROM network_anomalies ORDER BY detectedAtMillis DESC")
    fun observeAllAnomalies(): Flow<List<NetworkAnomalyEntity>>

    @Query("SELECT COUNT(*) FROM network_anomalies WHERE isAcknowledged = 0")
    fun observeUnacknowledgedAnomaliesCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnomalies(anomalies: List<NetworkAnomalyEntity>)

    @Query("UPDATE network_anomalies SET isAcknowledged = 1 WHERE id = :anomalyId")
    suspend fun acknowledgeAnomaly(anomalyId: Long)

    @Query("UPDATE network_anomalies SET isAcknowledged = 1 WHERE isAcknowledged = 0")
    suspend fun acknowledgeAllAnomalies()

    @Query("SELECT MAX(detectedAtMillis) FROM network_anomalies WHERE packageName = :packageName")
    suspend fun getLatestAnomalyTimestampForPackage(packageName: String): Long?

    @Query("DELETE FROM network_data_samples WHERE windowEndMillis < :cutoffMillis")
    suspend fun deleteSamplesOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM network_anomalies WHERE detectedAtMillis < :cutoffMillis AND isAcknowledged = 1")
    suspend fun deleteOldAcknowledgedAnomalies(cutoffMillis: Long): Int

    @Query("DELETE FROM app_network_baselines")
    suspend fun clearAllBaselines()

    @Query("DELETE FROM network_data_samples")
    suspend fun clearAllSamples()

    @Query("DELETE FROM network_anomalies")
    suspend fun clearAllAnomalies()
}
