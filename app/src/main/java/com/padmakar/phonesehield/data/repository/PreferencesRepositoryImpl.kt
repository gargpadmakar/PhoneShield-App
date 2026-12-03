package com.padmakar.phonesehield.data.repository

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

    override suspend fun setChargerUnplugAlertEnabled(enabled: Boolean) =
        dataSource.setChargerUnplugAlertEnabled(enabled)

    override suspend fun setPackageTrusted(packageName: String, trusted: Boolean) =
        dataSource.setPackageTrusted(packageName, trusted)

    override suspend fun setLastNetworkSweepMillis(timestampMillis: Long) =
        dataSource.setLastNetworkSweepMillis(timestampMillis)

    override suspend fun resetAllPreferences() = dataSource.resetAllPreferences()
}
