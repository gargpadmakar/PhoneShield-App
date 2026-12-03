package com.padmakar.phonesehield.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.OwnerFaceExtractionResult
import com.padmakar.phonesehield.core.camera.OwnerFaceVerifier
import com.padmakar.phonesehield.core.camera.OwnerVerificationOutcome
import com.padmakar.phonesehield.core.camera.UnlockMonitoringCoordinator
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.core.storage.IntruderImageStorage
import com.padmakar.phonesehield.domain.model.CameraMonitoringAvailability
import com.padmakar.phonesehield.domain.model.MonitoringConfiguration
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.ThemeMode
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.service.MonitoringController
import com.padmakar.phonesehield.service.MonitoringStartResult
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val preferences: SecurityPreferences = SecurityPreferences(),
    val monitoringConfig: MonitoringConfiguration = MonitoringConfiguration(),
    val isServiceRunning: Boolean = false,
    val isCameraFgsActive: Boolean = false,
    val permissions: PermissionReadinessSnapshot = PermissionReadinessSnapshot(),
    val cameraAvailability: CameraMonitoringAvailability = CameraMonitoringAvailability.OPTED_OUT,
    val showOwnerEnrollCamera: Boolean = false,
    val showOwnerTestCamera: Boolean = false,
    val feedbackMessage: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val securityRepository: SecurityRepository,
    private val permissionChecker: PermissionStatusChecker,
    private val monitoringController: MonitoringController,
    private val imageStorage: IntruderImageStorage,
    private val unlockMonitoringCoordinator: UnlockMonitoringCoordinator,
    private val ownerFaceVerifier: OwnerFaceVerifier,
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(permissionChecker.getSnapshot())
    private val showOwnerEnrollCameraFlow = MutableStateFlow(false)
    private val showOwnerTestCameraFlow = MutableStateFlow(false)
    private val feedbackFlow = MutableStateFlow<String?>(null)

    private val serviceStateFlow = combine(
        monitoringController.isServiceRunning,
        monitoringController.isCameraFgsActive,
    ) { running, cameraFgs -> running to cameraFgs }

    private val overlayFlow = combine(
        showOwnerEnrollCameraFlow,
        showOwnerTestCameraFlow,
        feedbackFlow,
    ) { enrollOpen, testOpen, feedback -> Triple(enrollOpen, testOpen, feedback) }

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.observePreferences(),
        securityRepository.observeMonitoringConfiguration(),
        serviceStateFlow,
        permissionsFlow,
        overlayFlow,
    ) { prefs, config, (running, cameraFgs), perms, (enrollOpen, testOpen, feedback) ->
        val activeRunning = running && config.isMonitoringEnabled
        val availability = permissionChecker.evaluateCameraMonitoringAvailability(
            preferences = prefs,
            isServiceRunning = activeRunning,
            isCameraFgsActive = activeRunning && cameraFgs,
            snapshot = perms,
        )
        SettingsUiState(
            preferences = prefs,
            monitoringConfig = config,
            isServiceRunning = activeRunning,
            isCameraFgsActive = activeRunning && cameraFgs,
            permissions = perms,
            cameraAvailability = availability,
            showOwnerEnrollCamera = enrollOpen,
            showOwnerTestCamera = testOpen,
            feedbackMessage = feedback,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    fun refreshPermissions() {
        val snap = permissionChecker.getSnapshot()
        permissionsFlow.value = snap
        viewModelScope.launch {
            if (monitoringController.isServiceRunning.value) {
                val prefs = preferencesRepository.observePreferences().first()
                val shouldArmCameraFgs = prefs.unlockPhotoMonitoringEnabled &&
                    prefs.intruderCaptureConsent &&
                    snap.hasCameraPermission &&
                    snap.hasFrontCamera
                if (shouldArmCameraFgs != monitoringController.isCameraFgsActive.value) {
                    monitoringController.refreshCameraMonitoringMode(shouldArmCameraFgs)
                }
            }
        }
    }

    fun setMonitoringEnabled(enabled: Boolean) {
        if (enabled) {
            viewModelScope.launch {
                val freshPerms = permissionChecker.getSnapshot()
                permissionsFlow.value = freshPerms
                val prefs = preferencesRepository.observePreferences().first()
                val requestCameraFgs = prefs.unlockPhotoMonitoringEnabled &&
                    prefs.intruderCaptureConsent &&
                    freshPerms.hasCameraPermission &&
                    freshPerms.hasFrontCamera
                when (val res = monitoringController.startMonitoring(requestCameraFgs = requestCameraFgs)) {
                    MonitoringStartResult.Started -> Unit
                    is MonitoringStartResult.Failed -> feedbackFlow.value = res.reason
                }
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

    fun setChargerUnplugAlertEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setChargerUnplugAlertEnabled(enabled) }
    }

    fun setAutoSirenOnFailedAuth(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoSirenOnFailedAuth(enabled) }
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
            val snap = permissionChecker.getSnapshot()
            permissionsFlow.value = snap
            val enableCameraFgs = granted &&
                uiState.value.preferences.unlockPhotoMonitoringEnabled &&
                snap.hasCameraPermission &&
                snap.hasFrontCamera
            monitoringController.refreshCameraMonitoringMode(enableCameraFgs)
        }
    }

    fun setUnlockPhotoMonitoringEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUnlockPhotoMonitoringEnabled(enabled)
            val snap = permissionChecker.getSnapshot()
            permissionsFlow.value = snap
            if (!enabled) {
                unlockMonitoringCoordinator.resetCooldown()
                monitoringController.refreshCameraMonitoringMode(false)
            } else {
                val consent = uiState.value.preferences.intruderCaptureConsent
                val canArmFgs = consent && snap.hasCameraPermission && snap.hasFrontCamera
                monitoringController.refreshCameraMonitoringMode(canArmFgs)
                if (!snap.hasFrontCamera) {
                    feedbackFlow.value = "No front camera detected on this device; unlock events will log Photo Unavailable."
                } else if (!snap.hasCameraPermission) {
                    feedbackFlow.value = "Grant Camera permission below to allow front-camera unlock capture."
                } else if (!consent) {
                    feedbackFlow.value = "Enable Intruder Photo Capture Consent above before unlock capture can run."
                } else if (uiState.value.isServiceRunning) {
                    feedbackFlow.value = "Attempting to arm foreground camera session. If OS restricts it, stop and restart monitoring."
                }
            }
        }
    }

    fun setCaptureCooldownSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setCaptureCooldownSeconds(seconds)
            unlockMonitoringCoordinator.resetCooldown()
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

    fun deleteAllStoredPhotos() {
        viewModelScope.launch {
            val paths = securityRepository.deleteAllIntruderPhotos()
            withContext(Dispatchers.IO) {
                imageStorage.deleteFilesAtPaths(paths)
                imageStorage.clearAllStoredImages()
            }
            feedbackFlow.value = "All stored intruder photos deleted from app-private vault."
        }
    }

    fun deleteAllApplicationData() {
        viewModelScope.launch {
            monitoringController.stopMonitoring()
            unlockMonitoringCoordinator.resetCooldown()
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

    fun setIgnoreOwnerUnlocksEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setIgnoreOwnerUnlocksEnabled(enabled)
            feedbackFlow.value = if (enabled) {
                "Owner Protection enabled: routine owner unlocks will no longer trigger intruder alerts."
            } else {
                "Owner Protection disabled: all unlock captures will log to Intruder Vault."
            }
        }
    }

    fun openOwnerFaceEnrollment() {
        val snap = permissionChecker.getSnapshot()
        permissionsFlow.value = snap
        if (!snap.hasFrontCamera) {
            feedbackFlow.value = "Front camera unavailable on this device."
            return
        }
        if (!snap.hasCameraPermission) {
            feedbackFlow.value = "Grant Camera permission first to enroll your Owner Face."
            return
        }
        showOwnerEnrollCameraFlow.value = true
    }

    fun closeOwnerFaceEnrollment() {
        showOwnerEnrollCameraFlow.value = false
    }

    fun createTempOwnerEnrollFile(): File = imageStorage.createCaptureFile()

    fun onOwnerFaceCaptured(filePath: String) {
        showOwnerEnrollCameraFlow.value = false
        viewModelScope.launch {
            val currentCount = preferencesRepository.observePreferences().first().ownerFaceTemplates.size
            val result = ownerFaceVerifier.extractFaceTemplate(
                filePath = filePath,
                label = "Owner Angle ${currentCount + 1}",
            )
            withContext(Dispatchers.IO) {
                imageStorage.deleteFileAtPath(filePath)
            }
            when (result) {
                is OwnerFaceExtractionResult.Success -> {
                    preferencesRepository.addOwnerFaceTemplate(result.template)
                    val newCount = preferencesRepository.observePreferences().first().ownerFaceTemplates.size
                    feedbackFlow.value =
                        "Owner face template saved ($newCount/5). Unlocks matching you will stay silent."
                }
                OwnerFaceExtractionResult.NoFaceDetected -> {
                    feedbackFlow.value =
                        "No clear face detected. Face the front camera in good light and try again."
                }
                is OwnerFaceExtractionResult.MultipleFacesDetected -> {
                    feedbackFlow.value =
                        "${result.count} faces detected. Ensure only your face is in frame during enrollment."
                }
                is OwnerFaceExtractionResult.Error -> {
                    feedbackFlow.value = result.reason
                }
            }
        }
    }

    fun onOwnerEnrollError(error: String) {
        showOwnerEnrollCameraFlow.value = false
        feedbackFlow.value = error
    }

    fun setOwnerMatchThresholdPercent(percent: Int) {
        val clamped = percent.coerceIn(
            FaceSignatureMatcher.MIN_MATCH_THRESHOLD_PERCENT,
            FaceSignatureMatcher.MAX_MATCH_THRESHOLD_PERCENT,
        )
        viewModelScope.launch {
            preferencesRepository.setOwnerMatchThresholdPercent(clamped)
            feedbackFlow.value = "ML Owner Match Accuracy threshold set to $clamped%."
        }
    }

    fun openOwnerFaceTest() {
        val snap = permissionChecker.getSnapshot()
        permissionsFlow.value = snap
        if (!snap.hasFrontCamera) {
            feedbackFlow.value = "Front camera unavailable on this device."
            return
        }
        if (!snap.hasCameraPermission) {
            feedbackFlow.value = "Grant Camera permission first to run an ML Face Match test."
            return
        }
        viewModelScope.launch {
            val enrolled = preferencesRepository.observePreferences().first().ownerFaceTemplates
            if (enrolled.isEmpty()) {
                feedbackFlow.value = "Enroll at least 1 Owner Face angle before running Test Match."
            } else {
                showOwnerTestCameraFlow.value = true
            }
        }
    }

    fun closeOwnerFaceTest() {
        showOwnerTestCameraFlow.value = false
    }

    fun onOwnerFaceTestCaptured(filePath: String) {
        showOwnerTestCameraFlow.value = false
        viewModelScope.launch {
            val prefs = preferencesRepository.observePreferences().first()
            val thresholdPercent = prefs.ownerMatchThresholdPercent.coerceIn(
                FaceSignatureMatcher.MIN_MATCH_THRESHOLD_PERCENT,
                FaceSignatureMatcher.MAX_MATCH_THRESHOLD_PERCENT,
            )
            val outcome = ownerFaceVerifier.verifyCapturedPhoto(
                filePath = filePath,
                templates = prefs.ownerFaceTemplates,
                threshold = thresholdPercent / 100f,
            )
            withContext(Dispatchers.IO) {
                imageStorage.deleteFileAtPath(filePath)
            }
            feedbackFlow.value = when (outcome) {
                is OwnerVerificationOutcome.OwnerMatched -> {
                    val pct = (outcome.bestScore * 100f).roundToInt()
                    "ML Match Passed: $pct% owner similarity (>= $thresholdPercent% threshold)."
                }
                is OwnerVerificationOutcome.StrangerDetected -> {
                    val pct = (outcome.bestScore * 100f).roundToInt()
                    "ML Match Failed (Stranger): $pct% similarity (< $thresholdPercent% threshold)."
                }
                OwnerVerificationOutcome.NoClearFaceDetected ->
                    "No clear face detected in test frame. Try brighter lighting."
                OwnerVerificationOutcome.NoProfileEnrolled ->
                    "Enroll an Owner Face angle first."
            }
        }
    }

    fun onOwnerTestError(error: String) {
        showOwnerTestCameraFlow.value = false
        feedbackFlow.value = error
    }

    fun clearOwnerFaceProfile() {
        viewModelScope.launch {
            preferencesRepository.clearOwnerFaceTemplates()
            feedbackFlow.value = "Owner face profile cleared."
        }
    }

    fun showFeedback(message: String) {
        feedbackFlow.value = message
    }

    fun dismissFeedback() {
        feedbackFlow.value = null
    }
}
