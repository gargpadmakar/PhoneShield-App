package com.padmakar.phonesehield.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.padmakar.phonesehield.data.local.entity.MonitoringConfigurationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MonitoringConfigurationDao {
    @Query("SELECT * FROM monitoring_configuration WHERE id = 1")
    fun observeConfig(): Flow<MonitoringConfigurationEntity?>

    @Query("SELECT * FROM monitoring_configuration WHERE id = 1")
    suspend fun getConfig(): MonitoringConfigurationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: MonitoringConfigurationEntity)

    @Query("DELETE FROM monitoring_configuration")
    suspend fun clearConfig()
}
