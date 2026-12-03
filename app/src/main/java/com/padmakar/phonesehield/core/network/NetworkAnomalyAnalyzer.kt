package com.padmakar.phonesehield.core.network

import com.padmakar.phonesehield.domain.model.AppExecutionState
import com.padmakar.phonesehield.domain.model.AppNetworkBaseline
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.NetworkAnomaly
import com.padmakar.phonesehield.domain.model.NetworkDataSample
import com.padmakar.phonesehield.domain.model.formatNetworkBytes
import kotlin.math.max

data class RawAppNetworkObservation(
    val packageName: String,
    val appName: String,
    val uid: Int,
    val isSystemApp: Boolean,
    val windowStartMillis: Long,
    val windowEndMillis: Long,
    val foregroundTxBytes: Long,
    val backgroundTxBytes: Long,
    val killedStateTxBytes: Long,
    val totalRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileTxBytes: Long,
    val isDormantOrKilled: Boolean,
    val localHourOfDay: Int,
    val dayEpoch: Long,
) {
    val totalTxBytes: Long
        get() = foregroundTxBytes + backgroundTxBytes + killedStateTxBytes
}

data class NetworkSweepAnalysisResult(
    val updatedBaselines: List<AppNetworkBaseline>,
    val recordedSamples: List<NetworkDataSample>,
    val detectedAnomalies: List<NetworkAnomaly>,
)

class NetworkAnomalyAnalyzer {

    fun analyzeSweep(
        observations: List<RawAppNetworkObservation>,
        existingBaselines: Map<String, AppNetworkBaseline>,
        latestAnomalyTimestamps: Map<String, Long>,
        trustedPackages: Set<String>,
        nowMillis: Long,
    ): NetworkSweepAnalysisResult {
        if (observations.isEmpty()) {
            return NetworkSweepAnalysisResult(emptyList(), emptyList(), emptyList())
        }

        val updatedBaselines = mutableListOf<AppNetworkBaseline>()
        val recordedSamples = mutableListOf<NetworkDataSample>()
        val detectedAnomalies = mutableListOf<NetworkAnomaly>()

        for (obs in observations) {
            val existing = existingBaselines[obs.packageName]
            if (existing != null && obs.windowEndMillis <= existing.lastWindowEndMillis) {
                continue
            }

            val isAllowlisted = existing?.isAllowlisted == true || obs.packageName in trustedPackages
            val dominantState = resolveDominantState(obs)
            val isNightWindow = obs.localHourOfDay in 0..5

            val lastAnomalyAt = latestAnomalyTimestamps[obs.packageName] ?: 0L
            val withinCooldown = (nowMillis - lastAnomalyAt) < ANOMALY_COOLDOWN_MILLIS

            val candidateAnomaly = if (!isAllowlisted && !withinCooldown) {
                evaluateAnomaly(
                    obs = obs,
                    baseline = existing,
                    isNightWindow = isNightWindow,
                    nowMillis = nowMillis,
                )
            } else {
                null
            }

            val updatedBaseline = updateBaseline(
                obs = obs,
                existing = existing,
                isAllowlisted = isAllowlisted,
                anomalyDetected = candidateAnomaly != null,
            )
            updatedBaselines.add(updatedBaseline)

            if (candidateAnomaly != null || obs.totalTxBytes > 0L || obs.totalRxBytes > 0L) {
                recordedSamples.add(
                    NetworkDataSample(
                        packageName = obs.packageName,
                        appName = obs.appName,
                        windowStartMillis = obs.windowStartMillis,
                        windowEndMillis = obs.windowEndMillis,
                        foregroundTxBytes = obs.foregroundTxBytes,
                        backgroundTxBytes = obs.backgroundTxBytes,
                        killedStateTxBytes = obs.killedStateTxBytes,
                        totalRxBytes = obs.totalRxBytes,
                        wifiTxBytes = obs.wifiTxBytes,
                        mobileTxBytes = obs.mobileTxBytes,
                        dominantState = dominantState,
                    )
                )
            }

            if (candidateAnomaly != null) {
                detectedAnomalies.add(candidateAnomaly)
            }
        }

        return NetworkSweepAnalysisResult(
            updatedBaselines = updatedBaselines,
            recordedSamples = recordedSamples,
            detectedAnomalies = detectedAnomalies,
        )
    }

    private fun resolveDominantState(obs: RawAppNetworkObservation): AppExecutionState = when {
        obs.killedStateTxBytes > 0L &&
            obs.killedStateTxBytes >= obs.backgroundTxBytes &&
            obs.killedStateTxBytes >= obs.foregroundTxBytes -> AppExecutionState.KILLED
        obs.backgroundTxBytes > 0L &&
            obs.backgroundTxBytes >= obs.foregroundTxBytes -> AppExecutionState.BACKGROUND
        obs.foregroundTxBytes > 0L -> AppExecutionState.FOREGROUND
        obs.isDormantOrKilled -> AppExecutionState.KILLED
        else -> AppExecutionState.BACKGROUND
    }

    private fun evaluateAnomaly(
        obs: RawAppNetworkObservation,
        baseline: AppNetworkBaseline?,
        isNightWindow: Boolean,
        nowMillis: Long,
    ): NetworkAnomaly? {
        // Emergency guard even during calibration so massive unexpected exfiltration is caught immediately.
        if (baseline == null || !baseline.isBaselineReady) {
            if (obs.killedStateTxBytes >= EMERGENCY_KILLED_SPIKE_BYTES) {
                return NetworkAnomaly(
                    packageName = obs.packageName,
                    appName = obs.appName,
                    detectedAtMillis = nowMillis,
                    windowStartMillis = obs.windowStartMillis,
                    windowEndMillis = obs.windowEndMillis,
                    stateAtTransmission = AppExecutionState.KILLED,
                    observedTxBytes = obs.killedStateTxBytes,
                    baselineMeanTxBytes = baseline?.meanKilledTxBytes?.toLong() ?: 0L,
                    baselineMaxTxBytes = baseline?.maxKilledTxBytes ?: 0L,
                    severity = EventSeverity.CRITICAL,
                    reason = "Extreme silent upload (${formatNetworkBytes(obs.killedStateTxBytes)}) while killed/dormant during baseline calibration.",
                )
            }
            if (obs.backgroundTxBytes >= EMERGENCY_BACKGROUND_SPIKE_BYTES) {
                return NetworkAnomaly(
                    packageName = obs.packageName,
                    appName = obs.appName,
                    detectedAtMillis = nowMillis,
                    windowStartMillis = obs.windowStartMillis,
                    windowEndMillis = obs.windowEndMillis,
                    stateAtTransmission = AppExecutionState.BACKGROUND,
                    observedTxBytes = obs.backgroundTxBytes,
                    baselineMeanTxBytes = baseline?.meanBackgroundTxBytes?.toLong() ?: 0L,
                    baselineMaxTxBytes = baseline?.maxBackgroundTxBytes ?: 0L,
                    severity = EventSeverity.HIGH,
                    reason = "Massive background upload (${formatNetworkBytes(obs.backgroundTxBytes)}) detected during baseline learning phase.",
                )
            }
            return null
        }

        // Active Guard: baseline is mature (>= 3 distinct days and >= 6 samples).
        if (obs.killedStateTxBytes > 0L) {
            val baseLimit = max(
                (baseline.meanKilledTxBytes * 4.0 + 3.0 * baseline.killedStdDev).toLong(),
                (baseline.maxKilledTxBytes * 2.5).toLong(),
            )
            val silentDormantThreshold = if (baseline.maxKilledTxBytes <= SILENT_BASELINE_CEILING_BYTES) {
                SILENT_KILLED_UPLOAD_BYTES
            } else {
                KILLED_SPIKE_FLOOR_BYTES
            }
            val effectiveThreshold = max(
                silentDormantThreshold,
                if (isNightWindow) (baseLimit * 0.8).toLong() else baseLimit,
            )

            if (obs.killedStateTxBytes >= effectiveThreshold) {
                val severity = if (
                    obs.killedStateTxBytes >= CRITICAL_KILLED_UPLOAD_BYTES ||
                    (isNightWindow && obs.killedStateTxBytes >= NIGHT_CRITICAL_UPLOAD_BYTES) ||
                    baseline.maxKilledTxBytes <= SILENT_BASELINE_CEILING_BYTES && obs.killedStateTxBytes >= 2L * 1024L * 1024L
                ) {
                    EventSeverity.CRITICAL
                } else {
                    EventSeverity.HIGH
                }
                val nightTag = if (isNightWindow) " during overnight window" else ""
                val baselineNote = if (baseline.maxKilledTxBytes <= SILENT_BASELINE_CEILING_BYTES) {
                    "App previously had near-zero dormant uploads (max ${formatNetworkBytes(baseline.maxKilledTxBytes)})."
                } else {
                    "Baseline dormant avg ${formatNetworkBytes(baseline.meanKilledTxBytes.toLong())}, max ${formatNetworkBytes(baseline.maxKilledTxBytes)}."
                }
                return NetworkAnomaly(
                    packageName = obs.packageName,
                    appName = obs.appName,
                    detectedAtMillis = nowMillis,
                    windowStartMillis = obs.windowStartMillis,
                    windowEndMillis = obs.windowEndMillis,
                    stateAtTransmission = AppExecutionState.KILLED,
                    observedTxBytes = obs.killedStateTxBytes,
                    baselineMeanTxBytes = baseline.meanKilledTxBytes.toLong(),
                    baselineMaxTxBytes = baseline.maxKilledTxBytes,
                    severity = severity,
                    reason = "Unusual transmission of ${formatNetworkBytes(obs.killedStateTxBytes)} while killed/dormant$nightTag. $baselineNote",
                )
            }
        }

        if (obs.backgroundTxBytes > 0L) {
            val baseLimit = max(
                (baseline.meanBackgroundTxBytes * 4.0 + 3.0 * baseline.backgroundStdDev).toLong(),
                (baseline.maxBackgroundTxBytes * 2.5).toLong(),
            )
            val floor = if (isNightWindow) NIGHT_BACKGROUND_FLOOR_BYTES else BACKGROUND_SPIKE_FLOOR_BYTES
            val effectiveThreshold = max(floor, baseLimit)

            if (obs.backgroundTxBytes >= effectiveThreshold) {
                val severity = if (obs.backgroundTxBytes >= CRITICAL_BACKGROUND_UPLOAD_BYTES || isNightWindow) {
                    EventSeverity.CRITICAL
                } else {
                    EventSeverity.HIGH
                }
                return NetworkAnomaly(
                    packageName = obs.packageName,
                    appName = obs.appName,
                    detectedAtMillis = nowMillis,
                    windowStartMillis = obs.windowStartMillis,
                    windowEndMillis = obs.windowEndMillis,
                    stateAtTransmission = AppExecutionState.BACKGROUND,
                    observedTxBytes = obs.backgroundTxBytes,
                    baselineMeanTxBytes = baseline.meanBackgroundTxBytes.toLong(),
                    baselineMaxTxBytes = baseline.maxBackgroundTxBytes,
                    severity = severity,
                    reason = "Background upload spike of ${formatNetworkBytes(obs.backgroundTxBytes)} vs learned baseline avg ${formatNetworkBytes(baseline.meanBackgroundTxBytes.toLong())} (max ${formatNetworkBytes(baseline.maxBackgroundTxBytes)}).",
                )
            }
        }

        return null
    }

    private fun updateBaseline(
        obs: RawAppNetworkObservation,
        existing: AppNetworkBaseline?,
        isAllowlisted: Boolean,
        anomalyDetected: Boolean,
    ): AppNetworkBaseline {
        if (existing == null) {
            val bg = if (anomalyDetected) 0.0 else obs.backgroundTxBytes.toDouble()
            val killed = if (anomalyDetected) 0.0 else obs.killedStateTxBytes.toDouble()
            return AppNetworkBaseline(
                packageName = obs.packageName,
                appName = obs.appName,
                uid = obs.uid,
                isSystemApp = obs.isSystemApp,
                firstObservedMillis = obs.windowEndMillis,
                lastObservedMillis = obs.windowEndMillis,
                lastWindowEndMillis = obs.windowEndMillis,
                lastDayEpoch = obs.dayEpoch,
                distinctDaysCount = 1,
                sampleCount = if (anomalyDetected) 0 else 1,
                meanBackgroundTxBytes = bg,
                m2BackgroundTxBytes = 0.0,
                maxBackgroundTxBytes = if (anomalyDetected) 0L else obs.backgroundTxBytes,
                meanKilledTxBytes = killed,
                m2KilledTxBytes = 0.0,
                maxKilledTxBytes = if (anomalyDetected) 0L else obs.killedStateTxBytes,
                lastForegroundTxBytes = obs.foregroundTxBytes,
                lastBackgroundTxBytes = obs.backgroundTxBytes,
                lastKilledTxBytes = obs.killedStateTxBytes,
                lastRxBytes = obs.totalRxBytes,
                totalLearnedTxBytes = if (anomalyDetected) 0L else obs.totalTxBytes,
                isAllowlisted = isAllowlisted,
            )
        }

        // Preserve clean statistical baseline when an outlier anomaly is flagged.
        if (anomalyDetected) {
            return existing.copy(
                appName = obs.appName,
                uid = obs.uid,
                lastObservedMillis = obs.windowEndMillis,
                lastWindowEndMillis = obs.windowEndMillis,
                lastForegroundTxBytes = obs.foregroundTxBytes,
                lastBackgroundTxBytes = obs.backgroundTxBytes,
                lastKilledTxBytes = obs.killedStateTxBytes,
                lastRxBytes = obs.totalRxBytes,
                isAllowlisted = isAllowlisted,
            )
        }

        val nextCount = existing.sampleCount + 1
        val nextDistinctDays = if (obs.dayEpoch > existing.lastDayEpoch) {
            existing.distinctDaysCount + 1
        } else {
            existing.distinctDaysCount
        }

        // Welford online mean + M2 update for background Tx
        val bgX = obs.backgroundTxBytes.toDouble()
        val bgDelta = bgX - existing.meanBackgroundTxBytes
        val nextBgMean = existing.meanBackgroundTxBytes + bgDelta / nextCount
        val bgDelta2 = bgX - nextBgMean
        val nextBgM2 = existing.m2BackgroundTxBytes + bgDelta * bgDelta2

        // Welford online mean + M2 update for killed/dormant Tx
        val killedX = obs.killedStateTxBytes.toDouble()
        val killedDelta = killedX - existing.meanKilledTxBytes
        val nextKilledMean = existing.meanKilledTxBytes + killedDelta / nextCount
        val killedDelta2 = killedX - nextKilledMean
        val nextKilledM2 = existing.m2KilledTxBytes + killedDelta * killedDelta2

        return existing.copy(
            appName = obs.appName,
            uid = obs.uid,
            isSystemApp = obs.isSystemApp,
            lastObservedMillis = obs.windowEndMillis,
            lastWindowEndMillis = obs.windowEndMillis,
            lastDayEpoch = max(existing.lastDayEpoch, obs.dayEpoch),
            distinctDaysCount = nextDistinctDays,
            sampleCount = nextCount,
            meanBackgroundTxBytes = nextBgMean,
            m2BackgroundTxBytes = nextBgM2,
            maxBackgroundTxBytes = max(existing.maxBackgroundTxBytes, obs.backgroundTxBytes),
            meanKilledTxBytes = nextKilledMean,
            m2KilledTxBytes = nextKilledM2,
            maxKilledTxBytes = max(existing.maxKilledTxBytes, obs.killedStateTxBytes),
            lastForegroundTxBytes = obs.foregroundTxBytes,
            lastBackgroundTxBytes = obs.backgroundTxBytes,
            lastKilledTxBytes = obs.killedStateTxBytes,
            lastRxBytes = obs.totalRxBytes,
            totalLearnedTxBytes = existing.totalLearnedTxBytes + obs.totalTxBytes,
            isAllowlisted = isAllowlisted,
        )
    }

    companion object {
        const val ANOMALY_COOLDOWN_MILLIS = 30L * 60L * 1000L
        const val SILENT_BASELINE_CEILING_BYTES = 32L * 1024L
        const val SILENT_KILLED_UPLOAD_BYTES = 256L * 1024L
        const val KILLED_SPIKE_FLOOR_BYTES = 512L * 1024L
        const val NIGHT_CRITICAL_UPLOAD_BYTES = 5L * 1024L * 1024L
        const val CRITICAL_KILLED_UPLOAD_BYTES = 10L * 1024L * 1024L
        const val NIGHT_BACKGROUND_FLOOR_BYTES = 1_536L * 1024L
        const val BACKGROUND_SPIKE_FLOOR_BYTES = 2L * 1024L * 1024L
        const val CRITICAL_BACKGROUND_UPLOAD_BYTES = 15L * 1024L * 1024L
        const val EMERGENCY_KILLED_SPIKE_BYTES = 25L * 1024L * 1024L
        const val EMERGENCY_BACKGROUND_SPIKE_BYTES = 50L * 1024L * 1024L
    }
}
