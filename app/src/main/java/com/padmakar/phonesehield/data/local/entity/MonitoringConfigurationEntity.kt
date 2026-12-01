package com.padmakar.phonesehield.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "monitoring_configuration")
data class MonitoringConfigurationEntity(
    @PrimaryKey val id: Int = 1,
    val isMonitoringEnabled: Boolean = false,
    val monitoringStartedAtMillis: Long? = null,
    val totalAccumulatedMonitoringMillis: Long = 0L,
    val lastStoppedAtMillis: Long? = null,
    val intruderConsentGranted: Boolean = false,
    val retentionDays: Int = 30,
    val updatedAtMillis: Long = 0L,
)
