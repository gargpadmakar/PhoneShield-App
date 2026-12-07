package com.padmakar.phonesehield.data.repository

import com.padmakar.phonesehield.core.camera.MultiFacePolicy
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import com.padmakar.phonesehield.data.local.datastore.SecurityPreferencesDataSource
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.ThemeMode
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class PreferencesRepositoryImpl @Inject constructor(
    private val dataSource: SecurityPreferencesDataSource,
) : PreferencesRepository {

    override fun observePreferences(): Flow<SecurityPreferences> = dataSource.preferencesFlow

    override suspend fun setThemeMode(themeMode: ThemeMode) = dataSource.setThemeMode(themeMode)

    override suspend fun setSuspiciousAlertsEnabled(enabled: Boolean) =
        dataSource.setSuspiciousAlertsEnabled(enabled)

    override suspend fun setNotificationsEnabled(enabled: Boolean) =
        dataSource.setNotificationsEnabled(enabled)

    override suspend fun setHighContrastAlerts(enabled: Boolean) =
        dataSource.setHighContrastAlerts(enabled)

    override suspend fun setBiometricLockEnabled(enabled: Boolean) =
        dataSource.setBiometricLockEnabled(enabled)

    override suspend fun setIntruderCaptureConsent(granted: Boolean) =
        dataSource.setIntruderCaptureConsent(granted)

    override suspend fun setUnlockPhotoMonitoringEnabled(enabled: Boolean) =
        dataSource.setUnlockPhotoMonitoringEnabled(enabled)

    override suspend fun setCaptureCooldownSeconds(seconds: Int) =
        dataSource.setCaptureCooldownSeconds(seconds)

    override suspend fun setFailedUnlockThreshold(threshold: Int) =
        dataSource.setFailedUnlockThreshold(threshold)

    override suspend fun setReportRetentionDays(days: Int) =
        dataSource.setReportRetentionDays(days)

    override suspend fun setAutoSirenOnFailedAuth(enabled: Boolean) =
        dataSource.setAutoSirenOnFailedAuth(enabled)

    override suspend fun setAutoSirenOnStrangerDetected(enabled: Boolean) =
        dataSource.setAutoSirenOnStrangerDetected(enabled)

    override suspend fun setAntiTamperOnCoverOrFlipEnabled(enabled: Boolean) =
        dataSource.setAntiTamperOnCoverOrFlipEnabled(enabled)

    override suspend fun setStrictOwnerFaceRequiredEnabled(enabled: Boolean) =
        dataSource.setStrictOwnerFaceRequiredEnabled(enabled)

    override suspend fun setChargerUnplugAlertEnabled(enabled: Boolean) =
        dataSource.setChargerUnplugAlertEnabled(enabled)

    override suspend fun setIgnoreStationaryPowerOffEnabled(enabled: Boolean) =
        dataSource.setIgnoreStationaryPowerOffEnabled(enabled)

    override suspend fun setChargerPowerSnapshot(
        armedWhilePlugged: Boolean,
        shutdownWhileChargingAtMillis: Long,
        pendingTamperPhotoCapture: Boolean,
    ) = dataSource.setChargerPowerSnapshot(
        armedWhilePlugged = armedWhilePlugged,
        shutdownWhileChargingAtMillis = shutdownWhileChargingAtMillis,
        pendingTamperPhotoCapture = pendingTamperPhotoCapture,
    )

    override suspend fun setPackageTrusted(packageName: String, trusted: Boolean) =
        dataSource.setPackageTrusted(packageName, trusted)

    override suspend fun setLastNetworkSweepMillis(timestampMillis: Long) =
        dataSource.setLastNetworkSweepMillis(timestampMillis)

    override suspend fun setIgnoreOwnerUnlocksEnabled(enabled: Boolean) =
        dataSource.setIgnoreOwnerUnlocksEnabled(enabled)

    override suspend fun addOwnerFaceTemplate(template: OwnerFaceTemplate) =
        dataSource.addOwnerFaceTemplate(template)

    override suspend fun removeOwnerFaceTemplate(templateId: String) =
        dataSource.removeOwnerFaceTemplate(templateId)

    override suspend fun clearOwnerFaceTemplates() =
        dataSource.clearOwnerFaceTemplates()

    override suspend fun setLastFailedAuthAtMillis(timestampMillis: Long) =
        dataSource.setLastFailedAuthAtMillis(timestampMillis)

    override suspend fun setOwnerMatchThresholdPercent(percent: Int) =
        dataSource.setOwnerMatchThresholdPercent(percent)

    override suspend fun setMultiFacePolicy(policy: MultiFacePolicy) =
        dataSource.setMultiFacePolicy(policy)

    override suspend fun setHasCompletedWalkthrough(completed: Boolean) =
        dataSource.setHasCompletedWalkthrough(completed)

    override suspend fun setPermissionMonitorState(snapshotJson: String, spoofingAlertSignature: String) =
        dataSource.setPermissionMonitorState(snapshotJson, spoofingAlertSignature)

    override suspend fun resetAllPreferences() = dataSource.resetAllPreferences()
}
