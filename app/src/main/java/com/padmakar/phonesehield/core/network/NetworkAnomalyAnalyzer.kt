package com.padmakar.phonesehield.core.network

import com.padmakar.phonesehield.domain.model.AppExecutionState
import com.padmakar.phonesehield.domain.model.AppNetworkBaseline
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.NetworkAnomaly
import com.padmakar.phonesehield.domain.model.NetworkDataSample
import com.padmakar.phonesehield.domain.model.TrafficDirection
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
    val foregroundRxBytes: Long = 0L,
    val backgroundRxBytes: Long = 0L,
    val killedStateRxBytes: Long = 0L,
    val totalRxBytes: Long = foregroundRxBytes + backgroundRxBytes + killedStateRxBytes,
    val wifiTxBytes: Long,
    val mobileTxBytes: Long,
    val wifiRxBytes: Long = 0L,
    val mobileRxBytes: Long = 0L,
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
                        foregroundRxBytes = obs.foregroundRxBytes,
                        backgroundRxBytes = obs.backgroundRxBytes,
                        killedStateRxBytes = obs.killedStateRxBytes,
                        wifiRxBytes = obs.wifiRxBytes,
                        mobileRxBytes = obs.mobileRxBytes,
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

    private fun resolveDominantState(obs: RawAppNetworkObservation): AppExecutionState {
        val killedTotal = obs.killedStateTxBytes + obs.killedStateRxBytes
        val bgTotal = obs.backgroundTxBytes + obs.backgroundRxBytes
        val fgTotal = obs.foregroundTxBytes + obs.foregroundRxBytes
        return when {
            killedTotal > 0L && killedTotal >= bgTotal && killedTotal >= fgTotal -> AppExecutionState.KILLED
            bgTotal > 0L && bgTotal >= fgTotal -> AppExecutionState.BACKGROUND
            fgTotal > 0L -> AppExecutionState.FOREGROUND
            obs.isDormantOrKilled -> AppExecutionState.KILLED
            else -> AppExecutionState.BACKGROUND
        }
    }

    private fun evaluateAnomaly(
        obs: RawAppNetworkObservation,
        baseline: AppNetworkBaseline?,
        isNightWindow: Boolean,
        nowMillis: Long,
    ): NetworkAnomaly? {
        // Emergency guard even during calibration so massive unexpected exfiltration or covert downloads are caught immediately.
        if (baseline == null || !baseline.isBaselineReady) {
            val emergencyKilledTx = obs.killedStateTxBytes >= EMERGENCY_KILLED_SPIKE_BYTES
            val emergencyKilledRx = obs.killedStateRxBytes >= EMERGENCY_KILLED_RX_SPIKE_BYTES
            if (emergencyKilledTx || emergencyKilledRx) {
                val direction = when {
                    emergencyKilledTx && emergencyKilledRx -> TrafficDirection.COMBINED
                    emergencyKilledTx -> TrafficDirection.OUTBOUND
                    else -> TrafficDirection.INBOUND
                }
                val reason = when (direction) {
                    TrafficDirection.COMBINED ->
                        "Extreme silent traffic while killed/dormant during calibration (Outbound ${formatNetworkBytes(obs.killedStateTxBytes)}, Inbound ${formatNetworkBytes(obs.killedStateRxBytes)})."
                    TrafficDirection.OUTBOUND ->
                        "Extreme silent outbound upload (${formatNetworkBytes(obs.killedStateTxBytes)}) while killed/dormant during baseline calibration."
                    TrafficDirection.INBOUND ->
                        "Extreme silent inbound download (${formatNetworkBytes(obs.killedStateRxBytes)}) while killed/dormant during baseline calibration."
                }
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
                    reason = reason,
                    direction = direction,
                    observedRxBytes = obs.killedStateRxBytes,
                    baselineMeanRxBytes = baseline?.meanKilledRxBytes?.toLong() ?: 0L,
                    baselineMaxRxBytes = baseline?.maxKilledRxBytes ?: 0L,
                )
            }

            val emergencyBgTx = obs.backgroundTxBytes >= EMERGENCY_BACKGROUND_SPIKE_BYTES
            val emergencyBgRx = obs.backgroundRxBytes >= EMERGENCY_BACKGROUND_RX_SPIKE_BYTES
            if (emergencyBgTx || emergencyBgRx) {
                val direction = when {
                    emergencyBgTx && emergencyBgRx -> TrafficDirection.COMBINED
                    emergencyBgTx -> TrafficDirection.OUTBOUND
                    else -> TrafficDirection.INBOUND
                }
                val reason = when (direction) {
                    TrafficDirection.COMBINED ->
                        "Massive background traffic during calibration (Outbound ${formatNetworkBytes(obs.backgroundTxBytes)}, Inbound ${formatNetworkBytes(obs.backgroundRxBytes)})."
                    TrafficDirection.OUTBOUND ->
                        "Massive background outbound upload (${formatNetworkBytes(obs.backgroundTxBytes)}) detected during baseline learning phase."
                    TrafficDirection.INBOUND ->
                        "Massive background inbound download (${formatNetworkBytes(obs.backgroundRxBytes)}) detected during baseline learning phase."
                }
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
                    reason = reason,
                    direction = direction,
                    observedRxBytes = obs.backgroundRxBytes,
                    baselineMeanRxBytes = baseline?.meanBackgroundRxBytes?.toLong() ?: 0L,
                    baselineMaxRxBytes = baseline?.maxBackgroundRxBytes ?: 0L,
                )
            }
            return null
        }

        // Active Guard: baseline is mature (>= 3 distinct days and >= 6 samples).
        val killedTxSpike = isKilledTxSpike(obs.killedStateTxBytes, baseline, isNightWindow)
        val killedRxSpike = isKilledRxSpike(obs.killedStateRxBytes, baseline, isNightWindow)
        if (killedTxSpike || killedRxSpike) {
            val direction = when {
                killedTxSpike && killedRxSpike -> TrafficDirection.COMBINED
                killedTxSpike -> TrafficDirection.OUTBOUND
                else -> TrafficDirection.INBOUND
            }
            val criticalTx = killedTxSpike && (
                obs.killedStateTxBytes >= CRITICAL_KILLED_UPLOAD_BYTES ||
                    (isNightWindow && obs.killedStateTxBytes >= NIGHT_CRITICAL_UPLOAD_BYTES) ||
                    (baseline.maxKilledTxBytes <= SILENT_BASELINE_CEILING_BYTES && obs.killedStateTxBytes >= 2L * 1024L * 1024L)
                )
            val criticalRx = killedRxSpike && (
                obs.killedStateRxBytes >= CRITICAL_KILLED_DOWNLOAD_BYTES ||
                    (isNightWindow && obs.killedStateRxBytes >= NIGHT_CRITICAL_DOWNLOAD_BYTES) ||
                    (baseline.maxKilledRxBytes <= SILENT_BASELINE_RX_CEILING_BYTES && obs.killedStateRxBytes >= 4L * 1024L * 1024L)
                )
            val severity = if (criticalTx || criticalRx) EventSeverity.CRITICAL else EventSeverity.HIGH
            val nightTag = if (isNightWindow) " during overnight window" else ""

            val reason = when (direction) {
                TrafficDirection.COMBINED ->
                    "Unusual bidirectional activity while killed/dormant$nightTag: Outbound ${formatNetworkBytes(obs.killedStateTxBytes)} (avg ${formatNetworkBytes(baseline.meanKilledTxBytes.toLong())}), Inbound ${formatNetworkBytes(obs.killedStateRxBytes)} (avg ${formatNetworkBytes(baseline.meanKilledRxBytes.toLong())})."
                TrafficDirection.OUTBOUND -> {
                    val baselineNote = if (baseline.maxKilledTxBytes <= SILENT_BASELINE_CEILING_BYTES) {
                        "App previously had near-zero dormant uploads (max ${formatNetworkBytes(baseline.maxKilledTxBytes)})."
                    } else {
                        "Baseline dormant out avg ${formatNetworkBytes(baseline.meanKilledTxBytes.toLong())}, max ${formatNetworkBytes(baseline.maxKilledTxBytes)}."
                    }
                    "Unusual outbound upload of ${formatNetworkBytes(obs.killedStateTxBytes)} while killed/dormant$nightTag. $baselineNote"
                }
                TrafficDirection.INBOUND -> {
                    val baselineNote = if (baseline.maxKilledRxBytes <= SILENT_BASELINE_RX_CEILING_BYTES) {
                        "App previously had near-zero dormant downloads (max ${formatNetworkBytes(baseline.maxKilledRxBytes)})."
                    } else {
                        "Baseline dormant in avg ${formatNetworkBytes(baseline.meanKilledRxBytes.toLong())}, max ${formatNetworkBytes(baseline.maxKilledRxBytes)}."
                    }
                    "Unusual inbound download of ${formatNetworkBytes(obs.killedStateRxBytes)} while killed/dormant$nightTag. $baselineNote"
                }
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
                reason = reason,
                direction = direction,
                observedRxBytes = obs.killedStateRxBytes,
                baselineMeanRxBytes = baseline.meanKilledRxBytes.toLong(),
                baselineMaxRxBytes = baseline.maxKilledRxBytes,
            )
        }

        val bgTxSpike = isBackgroundTxSpike(obs.backgroundTxBytes, baseline, isNightWindow)
        val bgRxSpike = isBackgroundRxSpike(obs.backgroundRxBytes, baseline, isNightWindow)
        if (bgTxSpike || bgRxSpike) {
            val direction = when {
                bgTxSpike && bgRxSpike -> TrafficDirection.COMBINED
                bgTxSpike -> TrafficDirection.OUTBOUND
                else -> TrafficDirection.INBOUND
            }
            val severity = if (
                (bgTxSpike && obs.backgroundTxBytes >= CRITICAL_BACKGROUND_UPLOAD_BYTES) ||
                (bgRxSpike && obs.backgroundRxBytes >= CRITICAL_BACKGROUND_DOWNLOAD_BYTES) ||
                isNightWindow
            ) {
                EventSeverity.CRITICAL
            } else {
                EventSeverity.HIGH
            }
            val reason = when (direction) {
                TrafficDirection.COMBINED ->
                    "Background Outbound (${formatNetworkBytes(obs.backgroundTxBytes)} vs avg ${formatNetworkBytes(baseline.meanBackgroundTxBytes.toLong())}) & Inbound (${formatNetworkBytes(obs.backgroundRxBytes)} vs avg ${formatNetworkBytes(baseline.meanBackgroundRxBytes.toLong())}) traffic spiked together."
                TrafficDirection.OUTBOUND ->
                    "Background outbound spike of ${formatNetworkBytes(obs.backgroundTxBytes)} vs learned baseline avg ${formatNetworkBytes(baseline.meanBackgroundTxBytes.toLong())} (max ${formatNetworkBytes(baseline.maxBackgroundTxBytes)})."
                TrafficDirection.INBOUND ->
                    "Background inbound spike of ${formatNetworkBytes(obs.backgroundRxBytes)} vs learned baseline avg ${formatNetworkBytes(baseline.meanBackgroundRxBytes.toLong())} (max ${formatNetworkBytes(baseline.maxBackgroundRxBytes)})."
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
                reason = reason,
                direction = direction,
                observedRxBytes = obs.backgroundRxBytes,
                baselineMeanRxBytes = baseline.meanBackgroundRxBytes.toLong(),
                baselineMaxRxBytes = baseline.maxBackgroundRxBytes,
            )
        }

        return null
    }

    private fun isKilledTxSpike(
        killedTxBytes: Long,
        baseline: AppNetworkBaseline,
        isNightWindow: Boolean,
    ): Boolean {
        if (killedTxBytes <= 0L) return false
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
        return killedTxBytes >= effectiveThreshold
    }

    private fun isKilledRxSpike(
        killedRxBytes: Long,
        baseline: AppNetworkBaseline,
        isNightWindow: Boolean,
    ): Boolean {
        if (killedRxBytes <= 0L) return false
        val baseLimit = max(
            (baseline.meanKilledRxBytes * 4.0 + 3.0 * baseline.killedRxStdDev).toLong(),
            (baseline.maxKilledRxBytes * 2.5).toLong(),
        )
        val silentDormantThreshold = if (baseline.maxKilledRxBytes <= SILENT_BASELINE_RX_CEILING_BYTES) {
            SILENT_KILLED_DOWNLOAD_BYTES
        } else {
            KILLED_RX_SPIKE_FLOOR_BYTES
        }
        val effectiveThreshold = max(
            silentDormantThreshold,
            if (isNightWindow) (baseLimit * 0.8).toLong() else baseLimit,
        )
        return killedRxBytes >= effectiveThreshold
    }

    private fun isBackgroundTxSpike(
        bgTxBytes: Long,
        baseline: AppNetworkBaseline,
        isNightWindow: Boolean,
    ): Boolean {
        if (bgTxBytes <= 0L) return false
        val baseLimit = max(
            (baseline.meanBackgroundTxBytes * 4.0 + 3.0 * baseline.backgroundStdDev).toLong(),
            (baseline.maxBackgroundTxBytes * 2.5).toLong(),
        )
        val floor = if (isNightWindow) NIGHT_BACKGROUND_FLOOR_BYTES else BACKGROUND_SPIKE_FLOOR_BYTES
        return bgTxBytes >= max(floor, baseLimit)
    }

    private fun isBackgroundRxSpike(
        bgRxBytes: Long,
        baseline: AppNetworkBaseline,
        isNightWindow: Boolean,
    ): Boolean {
        if (bgRxBytes <= 0L) return false
        val baseLimit = max(
            (baseline.meanBackgroundRxBytes * 4.0 + 3.0 * baseline.backgroundRxStdDev).toLong(),
            (baseline.maxBackgroundRxBytes * 2.5).toLong(),
        )
        val floor = if (isNightWindow) NIGHT_BACKGROUND_RX_FLOOR_BYTES else BACKGROUND_RX_SPIKE_FLOOR_BYTES
        return bgRxBytes >= max(floor, baseLimit)
    }

    private fun updateBaseline(
        obs: RawAppNetworkObservation,
        existing: AppNetworkBaseline?,
        isAllowlisted: Boolean,
        anomalyDetected: Boolean,
    ): AppNetworkBaseline {
        if (existing == null) {
            val bgTx = if (anomalyDetected) 0.0 else obs.backgroundTxBytes.toDouble()
            val killedTx = if (anomalyDetected) 0.0 else obs.killedStateTxBytes.toDouble()
            val bgRx = if (anomalyDetected) 0.0 else obs.backgroundRxBytes.toDouble()
            val killedRx = if (anomalyDetected) 0.0 else obs.killedStateRxBytes.toDouble()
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
                meanBackgroundTxBytes = bgTx,
                m2BackgroundTxBytes = 0.0,
                maxBackgroundTxBytes = if (anomalyDetected) 0L else obs.backgroundTxBytes,
                meanKilledTxBytes = killedTx,
                m2KilledTxBytes = 0.0,
                maxKilledTxBytes = if (anomalyDetected) 0L else obs.killedStateTxBytes,
                lastForegroundTxBytes = obs.foregroundTxBytes,
                lastBackgroundTxBytes = obs.backgroundTxBytes,
                lastKilledTxBytes = obs.killedStateTxBytes,
                lastRxBytes = obs.totalRxBytes,
                totalLearnedTxBytes = if (anomalyDetected) 0L else obs.totalTxBytes,
                meanBackgroundRxBytes = bgRx,
                m2BackgroundRxBytes = 0.0,
                maxBackgroundRxBytes = if (anomalyDetected) 0L else obs.backgroundRxBytes,
                meanKilledRxBytes = killedRx,
                m2KilledRxBytes = 0.0,
                maxKilledRxBytes = if (anomalyDetected) 0L else obs.killedStateRxBytes,
                lastForegroundRxBytes = obs.foregroundRxBytes,
                lastBackgroundRxBytes = obs.backgroundRxBytes,
                lastKilledRxBytes = obs.killedStateRxBytes,
                totalLearnedRxBytes = if (anomalyDetected) 0L else obs.totalRxBytes,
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
                lastForegroundRxBytes = obs.foregroundRxBytes,
                lastBackgroundRxBytes = obs.backgroundRxBytes,
                lastKilledRxBytes = obs.killedStateRxBytes,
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
        val bgTxX = obs.backgroundTxBytes.toDouble()
        val bgTxDelta = bgTxX - existing.meanBackgroundTxBytes
        val nextBgTxMean = existing.meanBackgroundTxBytes + bgTxDelta / nextCount
        val nextBgTxM2 = existing.m2BackgroundTxBytes + bgTxDelta * (bgTxX - nextBgTxMean)

        // Welford online mean + M2 update for killed/dormant Tx
        val killedTxX = obs.killedStateTxBytes.toDouble()
        val killedTxDelta = killedTxX - existing.meanKilledTxBytes
        val nextKilledTxMean = existing.meanKilledTxBytes + killedTxDelta / nextCount
        val nextKilledTxM2 = existing.m2KilledTxBytes + killedTxDelta * (killedTxX - nextKilledTxMean)

        // Welford online mean + M2 update for background Rx
        val bgRxX = obs.backgroundRxBytes.toDouble()
        val bgRxDelta = bgRxX - existing.meanBackgroundRxBytes
        val nextBgRxMean = existing.meanBackgroundRxBytes + bgRxDelta / nextCount
        val nextBgRxM2 = existing.m2BackgroundRxBytes + bgRxDelta * (bgRxX - nextBgRxMean)

        // Welford online mean + M2 update for killed/dormant Rx
        val killedRxX = obs.killedStateRxBytes.toDouble()
        val killedRxDelta = killedRxX - existing.meanKilledRxBytes
        val nextKilledRxMean = existing.meanKilledRxBytes + killedRxDelta / nextCount
        val nextKilledRxM2 = existing.m2KilledRxBytes + killedRxDelta * (killedRxX - nextKilledRxMean)

        return existing.copy(
            appName = obs.appName,
            uid = obs.uid,
            isSystemApp = obs.isSystemApp,
            lastObservedMillis = obs.windowEndMillis,
            lastWindowEndMillis = obs.windowEndMillis,
            lastDayEpoch = max(existing.lastDayEpoch, obs.dayEpoch),
            distinctDaysCount = nextDistinctDays,
            sampleCount = nextCount,
            meanBackgroundTxBytes = nextBgTxMean,
            m2BackgroundTxBytes = nextBgTxM2,
            maxBackgroundTxBytes = max(existing.maxBackgroundTxBytes, obs.backgroundTxBytes),
            meanKilledTxBytes = nextKilledTxMean,
            m2KilledTxBytes = nextKilledTxM2,
            maxKilledTxBytes = max(existing.maxKilledTxBytes, obs.killedStateTxBytes),
            lastForegroundTxBytes = obs.foregroundTxBytes,
            lastBackgroundTxBytes = obs.backgroundTxBytes,
            lastKilledTxBytes = obs.killedStateTxBytes,
            lastRxBytes = obs.totalRxBytes,
            totalLearnedTxBytes = existing.totalLearnedTxBytes + obs.totalTxBytes,
            meanBackgroundRxBytes = nextBgRxMean,
            m2BackgroundRxBytes = nextBgRxM2,
            maxBackgroundRxBytes = max(existing.maxBackgroundRxBytes, obs.backgroundRxBytes),
            meanKilledRxBytes = nextKilledRxMean,
            m2KilledRxBytes = nextKilledRxM2,
            maxKilledRxBytes = max(existing.maxKilledRxBytes, obs.killedStateRxBytes),
            lastForegroundRxBytes = obs.foregroundRxBytes,
            lastBackgroundRxBytes = obs.backgroundRxBytes,
            lastKilledRxBytes = obs.killedStateRxBytes,
            totalLearnedRxBytes = existing.totalLearnedRxBytes + obs.totalRxBytes,
            isAllowlisted = isAllowlisted,
        )
    }

    companion object {
        const val ANOMALY_COOLDOWN_MILLIS = 30L * 60L * 1000L

        // Outbound (TX) thresholds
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

        // Inbound (RX) thresholds
        const val SILENT_BASELINE_RX_CEILING_BYTES = 64L * 1024L
        const val SILENT_KILLED_DOWNLOAD_BYTES = 1024L * 1024L
        const val KILLED_RX_SPIKE_FLOOR_BYTES = 2L * 1024L * 1024L
        const val NIGHT_CRITICAL_DOWNLOAD_BYTES = 8L * 1024L * 1024L
        const val CRITICAL_KILLED_DOWNLOAD_BYTES = 15L * 1024L * 1024L
        const val NIGHT_BACKGROUND_RX_FLOOR_BYTES = 3L * 1024L * 1024L
        const val BACKGROUND_RX_SPIKE_FLOOR_BYTES = 5L * 1024L * 1024L
        const val CRITICAL_BACKGROUND_DOWNLOAD_BYTES = 25L * 1024L * 1024L
        const val EMERGENCY_KILLED_RX_SPIKE_BYTES = 50L * 1024L * 1024L
        const val EMERGENCY_BACKGROUND_RX_SPIKE_BYTES = 100L * 1024L * 1024L
    }
}
