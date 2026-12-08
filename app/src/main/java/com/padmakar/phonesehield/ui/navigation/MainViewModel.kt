package com.padmakar.phonesehield.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.camera.FaceClusteringIndexer
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.MultiFacePolicy
import com.padmakar.phonesehield.core.camera.OwnerFaceExtractionResult
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import com.padmakar.phonesehield.core.camera.OwnerFaceVerifier
import com.padmakar.phonesehield.core.camera.OwnerVerificationOutcome
import com.padmakar.phonesehield.core.security.AlarmControlHandle
import com.padmakar.phonesehield.core.storage.IntruderImageStorage
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppShellState(
    val preferences: SecurityPreferences = SecurityPreferences(),
    val summary: SecuritySummary = SecuritySummary(),
    val isBiometricUnlocked: Boolean = false,
    val isOwnerFaceUnlocked: Boolean = false,
    val isPreferencesLoaded: Boolean = false,
    val isAlarmActive: Boolean = false,
    val alarmReason: String? = null,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val securityRepository: SecurityRepository,
    private val alarmControlHandle: AlarmControlHandle = NoOpAlarmControlHandle,
    private val ownerFaceVerifier: OwnerFaceVerifier = NoOpOwnerFaceVerifier,
    private val imageStorage: IntruderImageStorage? = null,
    private val faceClusteringIndexer: FaceClusteringIndexer = NoOpFaceClusteringIndexer,
) : ViewModel() {

    private val isBiometricUnlocked = MutableStateFlow(false)
    private val isOwnerFaceUnlocked = MutableStateFlow(false)

    val shellState: StateFlow<AppShellState> = combine(
        preferencesRepository.observePreferences(),
        securityRepository.observeSecuritySummary(),
        isBiometricUnlocked,
        isOwnerFaceUnlocked,
        alarmControlHandle.isAlarmActive,
        alarmControlHandle.activeReason,
    ) { values ->
        val prefs = values[0] as SecurityPreferences
        val summary = values[1] as SecuritySummary
        val unlocked = values[2] as Boolean
        val ownerUnlocked = values[3] as Boolean
        val alarmActive = values[4] as Boolean
        val alarmReason = values[5] as String?
        AppShellState(
            preferences = prefs,
            summary = summary,
            isBiometricUnlocked = !prefs.biometricLockEnabled || unlocked,
            isOwnerFaceUnlocked = prefs.ownerFaceTemplates.isEmpty() || ownerUnlocked,
            isPreferencesLoaded = true,
            isAlarmActive = alarmActive,
            alarmReason = alarmReason,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppShellState(),
    )

    fun onBiometricAuthenticated() {
        isBiometricUnlocked.value = true
    }

    fun createAppLockCaptureFile(): File =
        imageStorage?.createCaptureFile()
            ?: File.createTempFile("applock_", ".jpg")

    fun verifyOwnerFaceForAppUnlock(
        filePath: String,
        onResult: (OwnerVerificationOutcome) -> Unit,
    ) {
        viewModelScope.launch {
            val prefs = shellState.value.preferences
            val templates = prefs.ownerFaceTemplates
            if (templates.isEmpty()) {
                withContext(Dispatchers.IO) { File(filePath).delete() }
                isOwnerFaceUnlocked.value = true
                onResult(OwnerVerificationOutcome.NoProfileEnrolled)
                return@launch
            }
            val threshold = prefs.ownerMatchThresholdPercent.coerceIn(
                FaceSignatureMatcher.MIN_MATCH_THRESHOLD_PERCENT,
                FaceSignatureMatcher.MAX_MATCH_THRESHOLD_PERCENT,
            ) / 100f
            val outcome = ownerFaceVerifier.verifyCapturedPhoto(
                filePath = filePath,
                templates = templates,
                threshold = threshold,
                policy = prefs.multiFacePolicy,
            )
            when (outcome) {
                is OwnerVerificationOutcome.OwnerMatched -> {
                    withContext(Dispatchers.IO) { File(filePath).delete() }
                    isOwnerFaceUnlocked.value = true
                    isBiometricUnlocked.value = true
                }
                is OwnerVerificationOutcome.StrangerDetected -> {
                    val now = System.currentTimeMillis()
                    val pct = (outcome.bestScore * 100f).toInt().coerceIn(0, 100)
                    val reqPct = (threshold * 100f).toInt().coerceIn(50, 90)
                    val event = SecurityEvent(
                        title = "Unauthorized App Access Attempt",
                        description = "Unrecognized face ($pct% < $reqPct%) tried to open PhoneShield.",
                        eventType = EventType.INTRUDER_CAPTURE,
                        detectionMethod = DetectionMethod.DETECTED,
                        severity = EventSeverity.HIGH,
                        sourceModule = "OwnerFaceAppLock",
                        timestampMillis = now,
                        captureStatus = CaptureStatus.CAPTURED,
                        photoPath = filePath,
                        metadataNote = "App lock stranger attempt ($pct% < $reqPct%)",
                    )
                    val photo = IntruderPhoto(
                        filePath = filePath,
                        triggerReason = "PhoneShield App Lock Stranger ($pct%)",
                        failedAttemptsCount = 0,
                        capturedWithConsent = true,
                        timestampMillis = now,
                        isReviewed = false,
                    )
                    val (photoId, _) = securityRepository.recordIntruderPhotoWithEvent(
                        photo = photo,
                        event = event,
                    )
                    faceClusteringIndexer.scheduleIndexCapturedPhoto(
                        photoId = photoId,
                        filePath = photo.filePath,
                        capturedAtMillis = photo.timestampMillis,
                    )
                }
                else -> {
                    withContext(Dispatchers.IO) { File(filePath).delete() }
                }
            }
            onResult(outcome)
        }
    }

    fun onAppBackgroundedIfLocked() {
        if (shellState.value.preferences.biometricLockEnabled) {
            isBiometricUnlocked.value = false
        }
        if (shellState.value.preferences.ownerFaceTemplates.isNotEmpty()) {
            isOwnerFaceUnlocked.value = false
        }
    }

    fun setWalkthroughCompleted(completed: Boolean = true) {
        viewModelScope.launch {
            preferencesRepository.setHasCompletedWalkthrough(completed)
        }
    }

    fun stopActiveAlarm() {
        alarmControlHandle.stopAlarm()
    }

    private object NoOpAlarmControlHandle : AlarmControlHandle {
        private val active = MutableStateFlow(false).asStateFlow()
        private val reason = MutableStateFlow<String?>(null).asStateFlow()
        override val isAlarmActive: StateFlow<Boolean> = active
        override val activeReason: StateFlow<String?> = reason
        override fun stopAlarm() = Unit
    }

    private object NoOpOwnerFaceVerifier : OwnerFaceVerifier {
        override suspend fun verifyCapturedPhoto(
            filePath: String,
            templates: List<OwnerFaceTemplate>,
            threshold: Float,
            policy: MultiFacePolicy,
        ): OwnerVerificationOutcome = OwnerVerificationOutcome.NoProfileEnrolled

        override suspend fun extractFaceTemplate(
            filePath: String,
            label: String,
            nowMillis: Long,
            stepKey: String,
            stepTitle: String,
            allowRelaxedQuality: Boolean,
        ): OwnerFaceExtractionResult = OwnerFaceExtractionResult.NoFaceDetected
    }

    private object NoOpFaceClusteringIndexer : FaceClusteringIndexer {
        override fun scheduleIndexCapturedPhoto(
            photoId: Long,
            filePath: String,
            capturedAtMillis: Long,
        ) = Unit
    }
}
