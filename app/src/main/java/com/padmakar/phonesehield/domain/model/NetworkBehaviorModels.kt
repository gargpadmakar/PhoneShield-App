package com.padmakar.phonesehield.domain.model

import kotlin.math.sqrt

enum class AppExecutionState(val label: String) {
    FOREGROUND("Foreground"),
    BACKGROUND("Background"),
    KILLED("Killed / Dormant"),
}

enum class BaselinePhase(val label: String) {
    CALIBRATING("Learning Baseline"),
    ACTIVE_GUARD("Active Guard"),
}

data class AppNetworkBaseline(
    val packageName: String,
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
) {
    val backgroundStdDev: Double
        get() = if (sampleCount > 1) sqrt((m2BackgroundTxBytes / (sampleCount - 1)).coerceAtLeast(0.0)) else 0.0

    val killedStdDev: Double
        get() = if (sampleCount > 1) sqrt((m2KilledTxBytes / (sampleCount - 1)).coerceAtLeast(0.0)) else 0.0

    val isBaselineReady: Boolean
        get() = distinctDaysCount >= REQUIRED_LEARNING_DAYS && sampleCount >= MIN_SAMPLES_FOR_BASELINE

    val phase: BaselinePhase
        get() = if (isBaselineReady) BaselinePhase.ACTIVE_GUARD else BaselinePhase.CALIBRATING

    companion object {
        const val REQUIRED_LEARNING_DAYS = 3
        const val MIN_SAMPLES_FOR_BASELINE = 6
    }
}

data class NetworkDataSample(
    val id: Long = 0L,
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
) {
    val nonForegroundTxBytes: Long
        get() = backgroundTxBytes + killedStateTxBytes
}

data class NetworkAnomaly(
    val id: Long = 0L,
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

data class NetworkGuardSummary(
    val monitoredAppsCount: Int = 0,
    val baselinedAppsCount: Int = 0,
    val learningProgressDays: Int = 0,
    val requiredLearningDays: Int = AppNetworkBaseline.REQUIRED_LEARNING_DAYS,
    val totalSamplesCollected: Int = 0,
    val unacknowledgedAnomaliesCount: Int = 0,
    val lastSweepMillis: Long? = null,
) {
    val isGuardActive: Boolean
        get() = baselinedAppsCount > 0
}

fun formatNetworkBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KB", safe / 1024.0)
        safe < 1024L * 1024L * 1024L -> String.format(java.util.Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
        else -> String.format(java.util.Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
    }
}
