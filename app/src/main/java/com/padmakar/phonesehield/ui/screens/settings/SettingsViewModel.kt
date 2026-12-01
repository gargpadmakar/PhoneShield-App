package com.padmakar.phonesehield.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.core.storage.IntruderImageStorage
import com.padmakar.phonesehield.domain.model.MonitoringConfiguration
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.ThemeMode
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.service.MonitoringController
import com.padmakar.phonesehield.service.MonitoringStartResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val preferences: SecurityPreferences = SecurityPreferences(),
    val monitoringConfig: MonitoringConfiguration = MonitoringConfiguration(),
    val isServiceRunning: Boolean = false,
    val permissions: PermissionReadinessSnapshot = PermissionReadinessSnapshot(),
    val feedbackMessage: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val securityRepository: SecurityRepository,
    private val permissionChecker: PermissionStatusChecker,
    private val monitoringController: MonitoringController,
    private val imageStorage: IntruderImageStorage,
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(permissionChecker.getSnapshot())
    private val feedbackFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.observePreferences(),
        securityRepository.observeMonitoringConfiguration(),
        monitoringController.isServiceRunning,
        permissionsFlow,
        feedbackFlow,
    ) { prefs, config, running, perms, feedback ->
        SettingsUiState(
            preferences = prefs,
            monitoringConfig = config,
            isServiceRunning = running && config.isMonitoringEnabled,
            permissions = perms,
            feedbackMessage = feedback,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    fun refreshPermissions() {
        permissionsFlow.value = permissionChecker.getSnapshot()
    }

    fun setMonitoringEnabled(enabled: Boolean) {
        if (enabled) {
            when (val res = monitoringController.startMonitoring()) {
                MonitoringStartResult.Started -> Unit
                is MonitoringStartResult.Failed -> feedbackFlow.value = res.reason
            }
        } else {
            monitoringController.stopMonitoring()
        }
    }

    fun setThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(themeMode) }
    }

    fun setSuspiciousAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setSuspiciousAlertsEnabled(enabled) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setNotificationsEnabled(enabled) }
    }

    fun setHighContrastAlerts(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setHighContrastAlerts(enabled) }
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled && !permissionChecker.getSnapshot().isBiometricAvailable) {
                feedbackFlow.value = "Enroll a screen lock or biometric credential in Android Settings first."
                return@launch
            }
            preferencesRepository.setBiometricLockEnabled(enabled)
        }
    }

    fun setIntruderCaptureConsent(granted: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setIntruderCaptureConsent(granted)
            securityRepository.updateIntruderConsent(granted)
        }
    }

    fun setFailedUnlockThreshold(threshold: Int) {
        viewModelScope.launch { preferencesRepository.setFailedUnlockThreshold(threshold) }
    }

    fun setReportRetentionDays(days: Int) {
        viewModelScope.launch {
            preferencesRepository.setReportRetentionDays(days)
            securityRepository.updateRetentionDays(days)
        }
    }

    fun deactivateDeviceAdmin() {
        val removed = permissionChecker.deactivateDeviceAdmin()
        refreshPermissions()
        feedbackFlow.value = if (removed) {
            "Device Administrator deactivated."
        } else {
            "Device Administrator is not currently active."
        }
    }

    fun clearActivityHistory() {
        viewModelScope.launch {
            securityRepository.clearAllEvents()
            feedbackFlow.value = "Activity history deleted."
        }
    }

    fun deleteAllApplicationData() {
        viewModelScope.launch {
            monitoringController.stopMonitoring()
            val paths = securityRepository.clearAllAppData()
            withContext(Dispatchers.IO) {
                imageStorage.deleteFilesAtPaths(paths)
                imageStorage.clearAllStoredImages()
            }
            preferencesRepository.resetAllPreferences()
            refreshPermissions()
            feedbackFlow.value = "All PhoneShield local data and stored intruder photos deleted."
        }
    }

    fun dismissFeedback() {
        feedbackFlow.value = null
    }
}
