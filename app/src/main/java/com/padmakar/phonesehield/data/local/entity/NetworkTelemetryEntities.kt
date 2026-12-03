package com.padmakar.phonesehield.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.padmakar.phonesehield.domain.model.AppExecutionState
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.TrafficDirection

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
    val meanBackgroundRxBytes: Double = 0.0,
    val m2BackgroundRxBytes: Double = 0.0,
    val maxBackgroundRxBytes: Long = 0L,
    val meanKilledRxBytes: Double = 0.0,
    val m2KilledRxBytes: Double = 0.0,
    val maxKilledRxBytes: Long = 0L,
    val lastForegroundRxBytes: Long = 0L,
    val lastBackgroundRxBytes: Long = 0L,
    val lastKilledRxBytes: Long = 0L,
    val totalLearnedRxBytes: Long = 0L,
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
    val foregroundRxBytes: Long = 0L,
    val backgroundRxBytes: Long = 0L,
    val killedStateRxBytes: Long = 0L,
    val wifiRxBytes: Long = 0L,
    val mobileRxBytes: Long = 0L,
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
    val direction: TrafficDirection = TrafficDirection.OUTBOUND,
    val observedRxBytes: Long = 0L,
    val baselineMeanRxBytes: Long = 0L,
    val baselineMaxRxBytes: Long = 0L,
    val isAcknowledged: Boolean = false,
)
