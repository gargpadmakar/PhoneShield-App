package com.padmakar.phonesehield.domain.repository

import com.padmakar.phonesehield.core.camera.MultiFacePolicy
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow

interface PreferencesRepository {
    fun observePreferences(): Flow<SecurityPreferences>

    suspend fun setThemeMode(themeMode: ThemeMode)

    suspend fun setSuspiciousAlertsEnabled(enabled: Boolean)

    suspend fun setNotificationsEnabled(enabled: Boolean)

    suspend fun setHighContrastAlerts(enabled: Boolean)

    suspend fun setBiometricLockEnabled(enabled: Boolean)

    suspend fun setIntruderCaptureConsent(granted: Boolean)

    suspend fun setUnlockPhotoMonitoringEnabled(enabled: Boolean)

    suspend fun setCaptureCooldownSeconds(seconds: Int)

    suspend fun setFailedUnlockThreshold(threshold: Int)

    suspend fun setReportRetentionDays(days: Int)

    suspend fun setAutoSirenOnFailedAuth(enabled: Boolean)

    suspend fun setAutoSirenOnStrangerDetected(enabled: Boolean) {}

    suspend fun setAntiTamperOnCoverOrFlipEnabled(enabled: Boolean) {}

    suspend fun setStrictOwnerFaceRequiredEnabled(enabled: Boolean) {}

    suspend fun setChargerUnplugAlertEnabled(enabled: Boolean)

    suspend fun setIgnoreStationaryPowerOffEnabled(enabled: Boolean) {}

    suspend fun setChargerPowerSnapshot(
        armedWhilePlugged: Boolean,
        shutdownWhileChargingAtMillis: Long,
        pendingTamperPhotoCapture: Boolean,
    ) {}

    suspend fun setPackageTrusted(packageName: String, trusted: Boolean)

    suspend fun setLastNetworkSweepMillis(timestampMillis: Long)

    suspend fun setIgnoreOwnerUnlocksEnabled(enabled: Boolean)

    suspend fun addOwnerFaceTemplate(template: OwnerFaceTemplate)

    suspend fun removeOwnerFaceTemplate(templateId: String) {}

    suspend fun clearOwnerFaceTemplates()

    suspend fun setLastFailedAuthAtMillis(timestampMillis: Long)

    suspend fun setOwnerMatchThresholdPercent(percent: Int)

    suspend fun setMultiFacePolicy(policy: MultiFacePolicy) {}

    suspend fun setHasCompletedWalkthrough(completed: Boolean) {}

    suspend fun setPermissionMonitorState(snapshotJson: String, spoofingAlertSignature: String) {}

    suspend fun resetAllPreferences()
}
