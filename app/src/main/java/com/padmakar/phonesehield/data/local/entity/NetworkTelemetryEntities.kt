package com.padmakar.phonesehield.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.padmakar.phonesehield.domain.model.AppExecutionState
import com.padmakar.phonesehield.domain.model.EventSeverity

@Entity(
    tableName = "app_network_baselines",
    indices = [
        Index(value = ["lastObservedMillis"]),
        Index(value = ["distinctDaysCount"]),
    ],
)
data class AppNetworkBaselineEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val uid: Int,
    val isSystemApp: Boolean,
    val firstObservedMillis: Long,
    val lastObservedMillis: Long,
    val lastWindowEndMillis: Long,
    val lastDayEpoch: Long,
    val distinctDaysCount: Int,
    val sampleCount: Int,
    val meanBackgroundTxBytes: Double,
    val m2BackgroundTxBytes: Double,
    val maxBackgroundTxBytes: Long,
    val meanKilledTxBytes: Double,
    val m2KilledTxBytes: Double,
    val maxKilledTxBytes: Long,
    val lastForegroundTxBytes: Long,
    val lastBackgroundTxBytes: Long,
    val lastKilledTxBytes: Long,
    val lastRxBytes: Long,
    val totalLearnedTxBytes: Long,
    val isAllowlisted: Boolean = false,
)

@Entity(
    tableName = "network_data_samples",
    indices = [
        Index(value = ["packageName", "windowEndMillis"]),
        Index(value = ["windowEndMillis"]),
    ],
)
data class NetworkDataSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val packageName: String,
    val appName: String,
    val windowStartMillis: Long,
    val windowEndMillis: Long,
    val foregroundTxBytes: Long,
    val backgroundTxBytes: Long,
    val killedStateTxBytes: Long,
    val totalRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileTxBytes: Long,
    val dominantState: AppExecutionState,
)

@Entity(
    tableName = "network_anomalies",
    indices = [
        Index(value = ["detectedAtMillis"]),
        Index(value = ["packageName"]),
        Index(value = ["isAcknowledged"]),
    ],
)
data class NetworkAnomalyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val packageName: String,
    val appName: String,
    val detectedAtMillis: Long,
    val windowStartMillis: Long,
    val windowEndMillis: Long,
    val stateAtTransmission: AppExecutionState,
    val observedTxBytes: Long,
    val baselineMeanTxBytes: Long,
    val baselineMaxTxBytes: Long,
    val severity: EventSeverity,
    val reason: String,
    val isAcknowledged: Boolean = false,
)
