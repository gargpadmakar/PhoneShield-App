package com.padmakar.phonesehield.core.network

import com.padmakar.phonesehield.core.notification.PhoneShieldNotificationManager
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.NetworkAnomaly
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.formatNetworkBytes
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface NetworkSweepRunResult {
    data object PermissionRequired : NetworkSweepRunResult
    data object SkippedTooRecent : NetworkSweepRunResult
    data class Completed(
        val sampledAppsCount: Int,
        val anomaliesDetected: List<NetworkAnomaly>,
    ) : NetworkSweepRunResult
}

@Singleton
class NetworkBehaviorMonitorCoordinator @Inject constructor(
    private val telemetryReader: NetworkTelemetryReader,
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
    private val notificationManager: PhoneShieldNotificationManager,
) {
    private val analyzer = NetworkAnomalyAnalyzer()
    private val sweepMutex = Mutex()

    suspend fun runSweepIfStale(staleAfterMillis: Long): NetworkSweepRunResult {
        val lastSweep = preferencesRepository.observePreferences().first().lastNetworkSweepMillis ?: 0L
        val now = System.currentTimeMillis()
        if (lastSweep > 0L && (now - lastSweep) < staleAfterMillis) {
            return NetworkSweepRunResult.SkippedTooRecent
        }
        return runSweep(force = false)
    }

    suspend fun runSweep(force: Boolean = false): NetworkSweepRunResult = sweepMutex.withLock {
        val prefs = preferencesRepository.observePreferences().first()
        val now = System.currentTimeMillis()
        val lastSweep = prefs.lastNetworkSweepMillis

        if (lastSweep != null) {
            val minGap = if (force) MIN_MANUAL_SWEEP_GAP_MILLIS else MIN_AUTOMATIC_SWEEP_GAP_MILLIS
            if ((now - lastSweep) < minGap) {
                return@withLock NetworkSweepRunResult.SkippedTooRecent
            }
        }

        val windowStart = if (lastSweep != null && lastSweep < now) {
            maxOf(lastSweep, now - MAX_SWEEP_SPAN_MILLIS)
        } else {
            now - INITIAL_SWEEP_LOOKBACK_MILLIS
        }

        val readResult = withContext(Dispatchers.IO) {
            telemetryReader.readWindowObservations(
                windowStartMillis = windowStart,
                windowEndMillis = now,
            )
        }
        if (!readResult.hasUsagePermission) {
            return@withLock NetworkSweepRunResult.PermissionRequired
        }

        val existingBaselines = securityRepository.getNetworkBaselines().associateBy { it.packageName }
        val latestAnomalyMap = mutableMapOf<String, Long>()
        for (obs in readResult.observations) {
            val latest = securityRepository.getLatestAnomalyTimestampForPackage(obs.packageName)
            if (latest != null) {
                latestAnomalyMap[obs.packageName] = latest
            }
        }

        val analysis = analyzer.analyzeSweep(
            observations = readResult.observations,
            existingBaselines = existingBaselines,
            latestAnomalyTimestamps = latestAnomalyMap,
            trustedPackages = prefs.trustedPackages,
            nowMillis = now,
        )

        securityRepository.saveNetworkSweepResults(
            baselines = analysis.updatedBaselines,
            samples = analysis.recordedSamples,
            anomalies = analysis.detectedAnomalies,
        )
        preferencesRepository.setLastNetworkSweepMillis(now)

        for (anomaly in analysis.detectedAnomalies) {
            securityRepository.recordSecurityEvent(
                SecurityEvent(
                    title = "Data Guard Alert: ${anomaly.appName}",
                    description = anomaly.reason,
                    eventType = EventType.EDR_DETECTION,
                    detectionMethod = DetectionMethod.INFERRED,
                    severity = anomaly.severity,
                    sourceModule = "NetworkDataGuard",
                    timestampMillis = anomaly.detectedAtMillis,
                    metadataNote = "package=${anomaly.packageName};dir=${anomaly.direction.name};state=${anomaly.stateAtTransmission.name};tx=${anomaly.observedTxBytes};rx=${anomaly.observedRxBytes}",
                )
            )
        }

        if (analysis.detectedAnomalies.isNotEmpty() && prefs.notificationsEnabled && prefs.suspiciousAlertsEnabled) {
            val top = analysis.detectedAnomalies.first()
            val extraCount = analysis.detectedAnomalies.size - 1
            val primaryBytes = when (top.direction) {
                com.padmakar.phonesehield.domain.model.TrafficDirection.INBOUND ->
                    "Rx ${formatNetworkBytes(top.observedRxBytes)}"
                com.padmakar.phonesehield.domain.model.TrafficDirection.OUTBOUND ->
                    "Tx ${formatNetworkBytes(top.observedTxBytes)}"
                com.padmakar.phonesehield.domain.model.TrafficDirection.COMBINED ->
                    "Tx ${formatNetworkBytes(top.observedTxBytes)} / Rx ${formatNetworkBytes(top.observedRxBytes)}"
            }
            val title = if (extraCount > 0) {
                "Unusual Background Data (${analysis.detectedAnomalies.size} apps)"
            } else {
                "Unusual ${top.stateAtTransmission.label} ${top.direction.label}: ${top.appName}"
            }
            val body = if (extraCount > 0) {
                "${top.appName} had $primaryBytes (${top.stateAtTransmission.label}) + $extraCount more app(s)."
            } else {
                "${top.appName} recorded $primaryBytes while ${top.stateAtTransmission.label.lowercase()}."
            }
            notificationManager.postSecurityAlert(
                title = title,
                body = body,
                notificationId = PhoneShieldNotificationManager.NETWORK_GUARD_NOTIFICATION_ID,
            )
        }

        NetworkSweepRunResult.Completed(
            sampledAppsCount = analysis.updatedBaselines.size,
            anomaliesDetected = analysis.detectedAnomalies,
        )
    }

    companion object {
        private const val INITIAL_SWEEP_LOOKBACK_MILLIS = 60L * 60L * 1000L
        private const val MAX_SWEEP_SPAN_MILLIS = 12L * 60L * 60L * 1000L
        private const val MIN_AUTOMATIC_SWEEP_GAP_MILLIS = 15L * 60L * 1000L
        private const val MIN_MANUAL_SWEEP_GAP_MILLIS = 5_000L
    }
}
