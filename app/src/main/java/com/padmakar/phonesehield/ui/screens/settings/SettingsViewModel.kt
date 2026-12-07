package com.padmakar.phonesehield.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.MultiFacePolicy
import com.padmakar.phonesehield.core.camera.OwnerEnrollmentStep
import com.padmakar.phonesehield.core.camera.OwnerFaceExtractionResult
import com.padmakar.phonesehield.core.camera.OwnerFaceVerifier
import com.padmakar.phonesehield.core.camera.OwnerVerificationOutcome
import com.padmakar.phonesehield.core.camera.UnlockMonitoringCoordinator
import com.padmakar.phonesehield.core.security.AntiTheftAlarmManager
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
    val activeEnrollmentStep: OwnerEnrollmentStep = OwnerEnrollmentStep.STRAIGHT_FRONT,
    val isProcessingEnrollment: Boolean = false,
    val enrollmentFeedback: String? = null,
    val enrollmentFeedbackIsError: Boolean = false,
    val feedbackMessage: String? = null,
    val isAlarmActive: Boolean = false,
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
    private val antiTheftAlarmManager: AntiTheftAlarmManager,
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(permissionChecker.getSnapshot())
    private val showOwnerEnrollCameraFlow = MutableStateFlow(false)
    private val showOwnerTestCameraFlow = MutableStateFlow(false)
    private val activeEnrollmentStepFlow = MutableStateFlow(OwnerEnrollmentStep.STRAIGHT_FRONT)
    private val isProcessingEnrollmentFlow = MutableStateFlow(false)
    private val enrollmentFeedbackFlow = MutableStateFlow<Pair<String, Boolean>?>(null)
    private val feedbackFlow = MutableStateFlow<String?>(null)

    private val serviceStateFlow = combine(
        monitoringController.isServiceRunning,
        monitoringController.isCameraFgsActive,
    ) { running, cameraFgs -> running to cameraFgs }

    private val overlayFlow = combine(
        showOwnerEnrollCameraFlow,
        showOwnerTestCameraFlow,
        activeEnrollmentStepFlow,
        isProcessingEnrollmentFlow,
        enrollmentFeedbackFlow,
    ) { enrollOpen, testOpen, step, processing, enrollFeedback ->
        OverlaySnapshot(enrollOpen, testOpen, step, processing, enrollFeedback)
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        combine(
            preferencesRepository.observePreferences(),
            securityRepository.observeMonitoringConfiguration(),
            serviceStateFlow,
            permissionsFlow,
        ) { prefs, config, serviceState, perms ->
            CoreSettingsSnapshot(prefs, config, serviceState, perms)
        },
        overlayFlow,
        feedbackFlow,
        antiTheftAlarmManager.isAlarmActive,
    ) { core, overlay, feedback, alarmActive ->
        val (running, cameraFgs) = core.serviceState
        val activeRunning = running && core.config.isMonitoringEnabled
        val availability = permissionChecker.evaluateCameraMonitoringAvailability(
            preferences = core.prefs,
            isServiceRunning = activeRunning,
            isCameraFgsActive = activeRunning && cameraFgs,
            snapshot = core.perms,
        )
        SettingsUiState(
            preferences = core.prefs,
            monitoringConfig = core.config,
            isServiceRunning = activeRunning,
            isCameraFgsActive = activeRunning && cameraFgs,
            permissions = core.perms,
            cameraAvailability = availability,
            showOwnerEnrollCamera = overlay.showEnroll,
            showOwnerTestCamera = overlay.showTest,
            activeEnrollmentStep = overlay.step,
            isProcessingEnrollment = overlay.isProcessing,
            enrollmentFeedback = overlay.feedback?.first,
            enrollmentFeedbackIsError = overlay.feedback?.second == true,
            feedbackMessage = feedback,
            isAlarmActive = alarmActive,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    private data class CoreSettingsSnapshot(
        val prefs: SecurityPreferences,
        val config: MonitoringConfiguration,
        val serviceState: Pair<Boolean, Boolean>,
        val perms: PermissionReadinessSnapshot,
    )

    private data class OverlaySnapshot(
        val showEnroll: Boolean,
        val showTest: Boolean,
        val step: OwnerEnrollmentStep,
        val isProcessing: Boolean,
        val feedback: Pair<String, Boolean>?,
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
        viewModelScope.launch {
            preferencesRepository.setChargerUnplugAlertEnabled(enabled)
            if (enabled) {
                unlockMonitoringCoordinator.syncInitialPowerState()
            }
        }
    }

    fun setIgnoreStationaryPowerOffEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setIgnoreStationaryPowerOffEnabled(enabled) }
    }

    fun setAutoSirenOnFailedAuth(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoSirenOnFailedAuth(enabled) }
    }

    fun setAutoSirenOnStrangerDetected(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoSirenOnStrangerDetected(enabled) }
    }

    fun setAntiTamperOnCoverOrFlipEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAntiTamperOnCoverOrFlipEnabled(enabled) }
    }

    fun setStrictOwnerFaceRequiredEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setStrictOwnerFaceRequiredEnabled(enabled) }
    }

    fun stopActiveAlarm() {
        antiTheftAlarmManager.stopAlarm()
        feedbackFlow.value = "Alert alarm stopped."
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
                if (!snap.hasFrontCamera) {
                    monitoringController.refreshCameraMonitoringMode(false)
                    feedbackFlow.value = "No front camera detected on this device; unlock events will log Photo Unavailable."
                } else if (!snap.hasCameraPermission) {
                    monitoringController.refreshCameraMonitoringMode(false)
                    feedbackFlow.value = "Grant Camera permission below to allow front-camera unlock capture."
                } else if (!consent) {
                    monitoringController.refreshCameraMonitoringMode(false)
                    feedbackFlow.value = "Enable Intruder Photo Capture Consent above before unlock capture can run."
                } else if (monitoringController.isServiceRunning.value) {
                    if (!monitoringController.isCameraFgsActive.value) {
                        monitoringController.stopMonitoring()
                        kotlinx.coroutines.delay(250L)
                        when (val res = monitoringController.startMonitoring(requestCameraFgs = true)) {
                            MonitoringStartResult.Started ->
                                feedbackFlow.value = "Stranger unlock front-camera guard armed."
                            is MonitoringStartResult.Failed ->
                                feedbackFlow.value = res.reason
                        }
                    }
                } else {
                    when (val res = monitoringController.startMonitoring(requestCameraFgs = true)) {
                        MonitoringStartResult.Started ->
                            feedbackFlow.value = "Monitoring started with front-camera unlock guard armed."
                        is MonitoringStartResult.Failed ->
                            feedbackFlow.value = res.reason
                    }
                }
            }
        }
    }

    fun armStrangerGuard() {
        viewModelScope.launch {
            val snap = permissionChecker.getSnapshot()
            permissionsFlow.value = snap
            val prefs = preferencesRepository.observePreferences().first()
            val canArmFgs = prefs.unlockPhotoMonitoringEnabled &&
                prefs.intruderCaptureConsent &&
                snap.hasCameraPermission &&
                snap.hasFrontCamera
            if (!canArmFgs) return@launch
            if (monitoringController.isServiceRunning.value) {
                monitoringController.stopMonitoring()
                kotlinx.coroutines.delay(250L)
            }
            when (val res = monitoringController.startMonitoring(requestCameraFgs = true)) {
                MonitoringStartResult.Started ->
                    feedbackFlow.value = "Stranger unlock guard armed with front-camera foreground access."
                is MonitoringStartResult.Failed ->
                    feedbackFlow.value = res.reason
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
        viewModelScope.launch {
            val enrolledKeys = preferencesRepository.observePreferences().first().ownerFaceTemplates
                .mapNotNull { it.qualityMetadata?.angleStepKey }
                .toSet()
            activeEnrollmentStepFlow.value = OwnerEnrollmentStep.entries.firstOrNull {
                it.key !in enrolledKeys
            } ?: OwnerEnrollmentStep.STRAIGHT_FRONT
            enrollmentFeedbackFlow.value = null
            isProcessingEnrollmentFlow.value = false
            showOwnerEnrollCameraFlow.value = true
        }
    }

    fun selectEnrollmentStep(step: OwnerEnrollmentStep) {
        activeEnrollmentStepFlow.value = step
        enrollmentFeedbackFlow.value = null
    }

    fun closeOwnerFaceEnrollment() {
        showOwnerEnrollCameraFlow.value = false
        isProcessingEnrollmentFlow.value = false
        enrollmentFeedbackFlow.value = null
        val count = uiState.value.preferences.ownerFaceTemplates.size
        if (count > 0) {
            feedbackFlow.value = "Owner face profile updated ($count/${OwnerEnrollmentStep.entries.size} templates enrolled)."
        }
    }

    fun createTempOwnerEnrollFile(): File = imageStorage.createCaptureFile()

    fun onOwnerFaceCaptured(filePath: String) {
        val capturedStep = activeEnrollmentStepFlow.value
        isProcessingEnrollmentFlow.value = true
        enrollmentFeedbackFlow.value = null
        viewModelScope.launch {
            val result = ownerFaceVerifier.extractFaceTemplate(
                filePath = filePath,
                label = capturedStep.shortTitle,
                stepKey = capturedStep.key,
                stepTitle = capturedStep.shortTitle,
            )
            val existingBeforeSave = preferencesRepository.observePreferences().first().ownerFaceTemplates
            val previewPath = if (result is OwnerFaceExtractionResult.Success &&
                FaceSignatureMatcher.findNearDuplicateTemplate(result.template, existingBeforeSave) == null
            ) {
                withContext(Dispatchers.IO) { imageStorage.saveOwnerPreviewPhoto(filePath) }
            } else {
                ""
            }
            withContext(Dispatchers.IO) {
                imageStorage.deleteFileAtPath(filePath)
            }
            isProcessingEnrollmentFlow.value = false
            when (result) {
                is OwnerFaceExtractionResult.Success -> {
                    val duplicate = FaceSignatureMatcher.findNearDuplicateTemplate(result.template, existingBeforeSave)
                    if (duplicate != null) {
                        enrollmentFeedbackFlow.value =
                            "Too similar to '${duplicate.label}'. Turn slightly or vary lighting/expression for a distinct template." to true
                        return@launch
                    }
                    val previousStepPreview = existingBeforeSave
                        .firstOrNull { it.qualityMetadata?.angleStepKey == capturedStep.key }
                        ?.previewPhotoPath
                    val templateWithPreview = if (previewPath.isNotBlank()) {
                        result.template.copy(previewPhotoPath = previewPath)
                    } else {
                        result.template
                    }
                    preferencesRepository.addOwnerFaceTemplate(templateWithPreview)
                    if (!previousStepPreview.isNullOrBlank() && previousStepPreview != previewPath) {
                        withContext(Dispatchers.IO) { imageStorage.deleteFileAtPath(previousStepPreview) }
                    }
                    val templates = preferencesRepository.observePreferences().first().ownerFaceTemplates
                    val enrolledKeys = templates.mapNotNull { it.qualityMetadata?.angleStepKey }.toSet()
                    val nextStep = OwnerEnrollmentStep.entries.firstOrNull { it.key !in enrolledKeys }
                    val totalSteps = OwnerEnrollmentStep.entries.size
                    if (nextStep != null) {
                        activeEnrollmentStepFlow.value = nextStep
                        enrollmentFeedbackFlow.value =
                            "${capturedStep.shortTitle} saved (${templates.size}/$totalSteps). Next: ${nextStep.shortTitle}." to false
                    } else {
                        enrollmentFeedbackFlow.value =
                            "All $totalSteps angles saved (${templates.size}/$totalSteps)! Tap Done to finish or re-capture any step." to false
                    }
                    feedbackFlow.value =
                        "Owner face profile updated (${templates.size}/$totalSteps). Unlocks matching you stay silent."
                }
                is OwnerFaceExtractionResult.QualityGateFailed -> {
                    enrollmentFeedbackFlow.value = result.reason to true
                }
                OwnerFaceExtractionResult.NoFaceDetected -> {
                    enrollmentFeedbackFlow.value =
                        "No clear face detected. Center your face inside the oval in clear light." to true
                }
                is OwnerFaceExtractionResult.MultipleFacesDetected -> {
                    enrollmentFeedbackFlow.value =
                        "${result.count} faces detected. Ensure only the owner is in frame." to true
                }
                is OwnerFaceExtractionResult.Error -> {
                    enrollmentFeedbackFlow.value = result.reason to true
                }
            }
        }
    }

    fun onOwnerEnrollError(error: String) {
        isProcessingEnrollmentFlow.value = false
        showOwnerEnrollCameraFlow.value = false
        enrollmentFeedbackFlow.value = null
        feedbackFlow.value = error
    }

    fun removeOwnerFaceTemplate(templateId: String) {
        viewModelScope.launch {
            val targetPreview = preferencesRepository.observePreferences().first().ownerFaceTemplates
                .firstOrNull { it.id == templateId }
                ?.previewPhotoPath
            preferencesRepository.removeOwnerFaceTemplate(templateId)
            if (!targetPreview.isNullOrBlank()) {
                withContext(Dispatchers.IO) { imageStorage.deleteFileAtPath(targetPreview) }
            }
            val remaining = preferencesRepository.observePreferences().first().ownerFaceTemplates.size
            feedbackFlow.value = "Removed owner face template ($remaining/${OwnerEnrollmentStep.entries.size} remaining)."
        }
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

    fun setMultiFacePolicy(policy: MultiFacePolicy) {
        viewModelScope.launch {
            preferencesRepository.setMultiFacePolicy(policy)
            feedbackFlow.value = "Multi-face policy set to ${policy.label}."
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
                policy = prefs.multiFacePolicy,
            )
            withContext(Dispatchers.IO) {
                imageStorage.deleteFileAtPath(filePath)
            }
            feedbackFlow.value = when (outcome) {
                is OwnerVerificationOutcome.OwnerMatched -> {
                    val pct = (outcome.bestScore * 100f).roundToInt()
                    val extra = if (outcome.additionalUnknownFacesCount > 0) {
                        " (${outcome.additionalUnknownFacesCount} other clear face(s) in frame)"
                    } else {
                        ""
                    }
                    "ML Match Passed: $pct% owner similarity (>= $thresholdPercent% threshold)$extra."
                }
                is OwnerVerificationOutcome.StrangerDetected -> {
                    val pct = (outcome.bestScore * 100f).roundToInt()
                    if (outcome.ownerPresentInStrictMode) {
                        "Strict Policy Alert: ${outcome.unknownFacesCount} unrecognized face(s) alongside owner ($pct% < $thresholdPercent%)."
                    } else {
                        "ML Match Failed (Stranger): $pct% similarity (< $thresholdPercent% threshold)."
                    }
                }
                is OwnerVerificationOutcome.CameraObstructed ->
                    "Camera appears covered or obstructed (${outcome.reason}). Uncover lens for verification."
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
