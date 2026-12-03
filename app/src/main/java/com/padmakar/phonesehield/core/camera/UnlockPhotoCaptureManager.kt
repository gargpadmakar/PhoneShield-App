package com.padmakar.phonesehield.core.camera

import android.content.Context
import android.hardware.camera2.CameraAccessException
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.core.storage.IntruderImageStorage
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface UnlockCaptureAttemptResult {
    data class Captured(val filePath: String) : UnlockCaptureAttemptResult
    data class Unavailable(val reason: String) : UnlockCaptureAttemptResult
    data class Failed(val reason: String) : UnlockCaptureAttemptResult
}

interface UnlockPhotoCapturer {
    suspend fun captureFrontPhoto(outputFile: File): UnlockCaptureAttemptResult
}

interface UnlockCaptureEnvironment {
    fun getPermissionSnapshot(): PermissionReadinessSnapshot
    fun isKeyguardLocked(): Boolean
    fun createCaptureFile(): File
    fun deleteFileIfExists(path: String)
}

@Singleton
class AndroidUnlockCaptureEnvironment @Inject constructor(
    private val permissionChecker: PermissionStatusChecker,
    private val imageStorage: IntruderImageStorage,
) : UnlockCaptureEnvironment {
    override fun getPermissionSnapshot(): PermissionReadinessSnapshot = permissionChecker.getSnapshot()

    override fun isKeyguardLocked(): Boolean = permissionChecker.isKeyguardLocked()

    override fun createCaptureFile(): File = imageStorage.createCaptureFile()

    override fun deleteFileIfExists(path: String) {
        imageStorage.deleteFileAtPath(path)
    }
}

@Singleton
class CameraXUnlockPhotoCapturer @Inject constructor(
    @ApplicationContext private val context: Context,
) : UnlockPhotoCapturer {

    private val cameraExecutor = Executors.newSingleThreadExecutor()

    override suspend fun captureFrontPhoto(outputFile: File): UnlockCaptureAttemptResult {
        val firstAttempt = captureSingleAttempt(outputFile)
        if (firstAttempt is UnlockCaptureAttemptResult.Unavailable &&
            shouldRetryTransientContention(firstAttempt.reason)
        ) {
            delay(450L)
            return captureSingleAttempt(outputFile)
        }
        return firstAttempt
    }

    private fun shouldRetryTransientContention(reason: String): Boolean {
        val lower = reason.lowercase()
        return lower.contains("already in use") ||
            lower.contains("closed") ||
            lower.contains("preempted") ||
            lower.contains("in use")
    }

    private suspend fun captureSingleAttempt(outputFile: File): UnlockCaptureAttemptResult {
        var cameraProvider: ProcessCameraProvider? = null
        var lifecycleOwner: ServiceCameraLifecycleOwner? = null

        return try {
            val provider = awaitCameraProvider()
            cameraProvider = provider

            val hasFrontCamera = withContext(Dispatchers.Main.immediate) {
                runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
            }
            if (!hasFrontCamera) {
                return UnlockCaptureAttemptResult.Unavailable(
                    "Front-facing camera is unavailable on this device (rear camera fallback disabled)."
                )
            }

            val imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()

            withContext(Dispatchers.Main.immediate) {
                val owner = ServiceCameraLifecycleOwner().also { it.start() }
                lifecycleOwner = owner
                provider.unbindAll()
                provider.bindToLifecycle(
                    owner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    imageCapture,
                )
            }

            // Allow Camera2/CameraX pipeline & 3A exposure convergence to settle before shutter.
            delay(300L)

            val result = withTimeoutOrNull(8_000L) {
                takePictureAsync(imageCapture, outputFile)
            }
            result ?: UnlockCaptureAttemptResult.Failed(
                "Front-camera capture timed out while waiting for Android camera pipeline."
            )
        } catch (se: SecurityException) {
            UnlockCaptureAttemptResult.Unavailable(
                "Android denied camera access from the background/service state (${se.localizedMessage ?: "SecurityException"})."
            )
        } catch (cae: CameraAccessException) {
            UnlockCaptureAttemptResult.Unavailable(mapCameraAccessException(cae))
        } catch (ise: IllegalStateException) {
            UnlockCaptureAttemptResult.Unavailable(
                "Camera unavailable in current OS state: ${ise.localizedMessage ?: "IllegalStateException"}"
            )
        } catch (t: Throwable) {
            val cause = t.cause
            if (cause is CameraAccessException) {
                UnlockCaptureAttemptResult.Unavailable(mapCameraAccessException(cause))
            } else if (cause is SecurityException) {
                UnlockCaptureAttemptResult.Unavailable(
                    "Android denied camera access (${cause.localizedMessage ?: "SecurityException"})."
                )
            } else {
                UnlockCaptureAttemptResult.Failed(
                    t.localizedMessage ?: "Unexpected front-camera capture error."
                )
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                runCatching { cameraProvider?.unbindAll() }
                lifecycleOwner?.stop()
            }
        }
    }

    private suspend fun awaitCameraProvider(): ProcessCameraProvider =
        suspendCancellableCoroutine { continuation ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    try {
                        if (continuation.isActive) {
                            continuation.resume(future.get())
                        }
                    } catch (t: Throwable) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(t)
                        }
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
        }

    private suspend fun takePictureAsync(
        imageCapture: ImageCapture,
        outputFile: File,
    ): UnlockCaptureAttemptResult = withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { continuation ->
            val options = ImageCapture.OutputFileOptions.Builder(outputFile).build()
            imageCapture.takePicture(
                options,
                cameraExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    if (continuation.isActive) {
                        if (outputFile.exists() && outputFile.length() > 0L) {
                            continuation.resume(UnlockCaptureAttemptResult.Captured(outputFile.absolutePath))
                        } else {
                            continuation.resume(
                                UnlockCaptureAttemptResult.Failed("Captured image file was empty.")
                            )
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    if (continuation.isActive) {
                        val cause = exception.cause
                        val mapped = when {
                            cause is SecurityException -> UnlockCaptureAttemptResult.Unavailable(
                                "Android blocked camera access (${cause.localizedMessage ?: "SecurityException"})."
                            )
                            cause is CameraAccessException -> UnlockCaptureAttemptResult.Unavailable(
                                mapCameraAccessException(cause)
                            )
                            exception.imageCaptureError == ImageCapture.ERROR_CAMERA_CLOSED ->
                                UnlockCaptureAttemptResult.Unavailable(
                                    "Front camera was closed or preempted by the OS or another app."
                                )
                            else -> UnlockCaptureAttemptResult.Failed(
                                exception.localizedMessage ?: "CameraX capture error (${exception.imageCaptureError})."
                            )
                        }
                        continuation.resume(mapped)
                    }
                }
            },
        )
        }
    }

    private fun mapCameraAccessException(exception: CameraAccessException): String =
        when (exception.reason) {
            CameraAccessException.CAMERA_IN_USE,
            CameraAccessException.MAX_CAMERAS_IN_USE ->
                "Front camera is already in use by another application or system service."
            CameraAccessException.CAMERA_DISABLED ->
                "Camera access is disabled by system privacy toggle or device policy."
            CameraAccessException.CAMERA_DISCONNECTED ->
                "Front camera disconnected before capture could complete."
            else ->
                "Camera hardware unavailable (${exception.localizedMessage ?: "CameraAccessException"})."
        }

    private class ServiceCameraLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry

        fun start() {
            registry.currentState = Lifecycle.State.CREATED
            registry.currentState = Lifecycle.State.STARTED
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun stop() {
            runCatching {
                registry.currentState = Lifecycle.State.STARTED
                registry.currentState = Lifecycle.State.CREATED
                registry.currentState = Lifecycle.State.DESTROYED
            }
        }
    }
}

@Singleton
class UnlockMonitoringCoordinator @Inject constructor(
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
    private val environment: UnlockCaptureEnvironment,
    private val capturer: UnlockPhotoCapturer,
    private val ownerFaceVerifier: OwnerFaceVerifier = NoOpOwnerFaceVerifier,
    private val alertNotifier: UnlockAlertNotifier = NoOpUnlockAlertNotifier,
) {
    private val captureMutex = Mutex()
    private var lastCaptureAttemptMillis: Long = 0L

    fun resetCooldown() {
        lastCaptureAttemptMillis = 0L
    }

    suspend fun handleDeviceUnlock(
        timestampMillis: Long,
        isCameraFgsEligible: Boolean,
    ): SecurityEvent = captureMutex.withLock {
        val prefs = preferencesRepository.observePreferences().first()
        val perms = environment.getPermissionSnapshot()

        if (!prefs.unlockPhotoMonitoringEnabled) {
            return@withLock recordNonCapturedUnlock(
                timestampMillis = timestampMillis,
                status = CaptureStatus.SKIPPED,
                reason = "Unlock photo monitoring is disabled in Settings.",
            )
        }

        if (!prefs.intruderCaptureConsent) {
            return@withLock recordNonCapturedUnlock(
                timestampMillis = timestampMillis,
                status = CaptureStatus.SKIPPED,
                reason = "Explicit camera capture consent has not been granted.",
            )
        }

        val ownerTemplates = prefs.ownerFaceTemplates
        val failedAt = prefs.lastFailedAuthAtMillis
        val hasRecentFailedAuth = failedAt != null &&
            failedAt > 0L &&
            (timestampMillis - failedAt) in 0L..FAILED_AUTH_SUSPICIOUS_WINDOW_MILLIS

        // When owner-only filtering is active, no owner face profile is enrolled yet, and no failed auth
        // preceded this unlock, treat a clean first-try unlock as the device owner and suppress false alerts.
        if (prefs.ignoreOwnerUnlocksEnabled && ownerTemplates.isEmpty() && !hasRecentFailedAuth) {
            return@withLock recordNonCapturedUnlock(
                timestampMillis = timestampMillis,
                status = CaptureStatus.SKIPPED,
                title = "Device Unlocked (Owner Mode)",
                description = "Clean unlock with 0 failed attempts. Alert suppressed because Ignore Owner Unlocks is active (enroll your Owner Face to verify strangers even on PIN/biometric unlocks).",
                reason = "Owner unlock alert suppressed (0 failed attempts, no Owner Face enrolled yet).",
            )
        }

        if (!perms.hasCameraHardware || !perms.hasFrontCamera) {
            return@withLock recordNonCapturedUnlock(
                timestampMillis = timestampMillis,
                status = CaptureStatus.PHOTO_UNAVAILABLE,
                reason = "No front-facing camera available on this device (rear camera fallback disabled).",
            )
        }

        if (!perms.hasCameraPermission) {
            return@withLock recordNonCapturedUnlock(
                timestampMillis = timestampMillis,
                status = CaptureStatus.PHOTO_UNAVAILABLE,
                reason = "Camera permission is denied or not granted.",
            )
        }

        if (waitUntilKeyguardSettlesLocked()) {
            return@withLock recordNonCapturedUnlock(
                timestampMillis = timestampMillis,
                status = CaptureStatus.PHOTO_UNAVAILABLE,
                reason = "Device keyguard remained locked when unlock broadcast fired.",
            )
        }

        if (!isCameraFgsEligible) {
            return@withLock recordNonCapturedUnlock(
                timestampMillis = timestampMillis,
                status = CaptureStatus.PHOTO_UNAVAILABLE,
                reason = "Android blocked or did not arm camera foreground-service access. Stop and restart monitoring from PhoneShield foreground.",
            )
        }

        val cooldownMillis = prefs.captureCooldownSeconds.coerceIn(5, 3600) * 1_000L
        val elapsedSinceLast = timestampMillis - lastCaptureAttemptMillis
        if (lastCaptureAttemptMillis > 0L && elapsedSinceLast in 0L until cooldownMillis) {
            val remainingSeconds = ((cooldownMillis - elapsedSinceLast + 999L) / 1_000L).coerceAtLeast(1L)
            return@withLock recordNonCapturedUnlock(
                timestampMillis = timestampMillis,
                status = CaptureStatus.SKIPPED,
                reason = "Capture cooldown active (${remainingSeconds}s remaining).",
            )
        }

        lastCaptureAttemptMillis = timestampMillis
        val outputFile = environment.createCaptureFile()
        when (val result = capturer.captureFrontPhoto(outputFile)) {
            is UnlockCaptureAttemptResult.Captured -> {
                if (!prefs.ignoreOwnerUnlocksEnabled) {
                    return@withLock saveVaultPhotoEvent(
                        filePath = result.filePath,
                        timestampMillis = timestampMillis,
                        title = "Device Unlocked",
                        description = "User completed keyguard unlock (ACTION_USER_PRESENT) and front-camera vault photo was saved.",
                        eventType = EventType.DEVICE_UNLOCK,
                        severity = EventSeverity.INFO,
                        triggerReason = "Device Unlocked (Front Camera)",
                        failedAttemptsCount = if (hasRecentFailedAuth) 1 else 0,
                        metadataNote = "Front camera capture stored in private vault",
                        notifyUser = false,
                        prefs = prefs,
                    )
                }

                val thresholdPercent = prefs.ownerMatchThresholdPercent.coerceIn(
                    FaceSignatureMatcher.MIN_MATCH_THRESHOLD_PERCENT,
                    FaceSignatureMatcher.MAX_MATCH_THRESHOLD_PERCENT,
                )
                val threshold = thresholdPercent / 100f
                when (val outcome = ownerFaceVerifier.verifyCapturedPhoto(result.filePath, ownerTemplates, threshold)) {
                    is OwnerVerificationOutcome.OwnerMatched -> {
                        environment.deleteFileIfExists(result.filePath)
                        if (hasRecentFailedAuth) {
                            preferencesRepository.setLastFailedAuthAtMillis(0L)
                        }
                        val scorePct = (outcome.bestScore * 100f).toInt().coerceIn(0, 100)
                        recordNonCapturedUnlock(
                            timestampMillis = timestampMillis,
                            status = CaptureStatus.SKIPPED,
                            title = "Owner Unlock Verified",
                            description = "Enrolled owner face recognized ($scorePct% ML accuracy ≥ $thresholdPercent% threshold). Intruder alert and vault photo were suppressed.",
                            reason = "Owner recognized ($scorePct% ≥ $thresholdPercent% accuracy) — alert suppressed.",
                        )
                    }

                    is OwnerVerificationOutcome.StrangerDetected -> {
                        if (hasRecentFailedAuth) {
                            preferencesRepository.setLastFailedAuthAtMillis(0L)
                        }
                        val scorePct = (outcome.bestScore * 100f).toInt().coerceIn(0, 100)
                        saveVaultPhotoEvent(
                            filePath = result.filePath,
                            timestampMillis = timestampMillis,
                            title = "Stranger Unlock Detected",
                            description = "Device unlocked by an unrecognized face ($scorePct% ML match < $thresholdPercent% accuracy threshold across ${outcome.facesDetected} face(s)).",
                            eventType = EventType.INTRUDER_CAPTURE,
                            severity = EventSeverity.HIGH,
                            triggerReason = "Stranger Unlock ($scorePct% ML match < $thresholdPercent%)",
                            failedAttemptsCount = if (hasRecentFailedAuth) 1 else 0,
                            metadataNote = "ML Face Accuracy: $scorePct% (Required: $thresholdPercent%)",
                            notifyUser = true,
                            prefs = prefs,
                        )
                    }

                    OwnerVerificationOutcome.NoClearFaceDetected -> {
                        if (hasRecentFailedAuth) {
                            preferencesRepository.setLastFailedAuthAtMillis(0L)
                            saveVaultPhotoEvent(
                                filePath = result.filePath,
                                timestampMillis = timestampMillis,
                                title = "Suspicious Unlock After Failed Auth",
                                description = "Device unlocked shortly after a failed password/PIN attempt, though no clear face was visible in frame.",
                                eventType = EventType.INTRUDER_CAPTURE,
                                severity = EventSeverity.HIGH,
                                triggerReason = "Unlock After Failed Auth (Face Unclear)",
                                failedAttemptsCount = 1,
                                metadataNote = "Captured after recent failed authentication",
                                notifyUser = true,
                                prefs = prefs,
                            )
                        } else {
                            environment.deleteFileIfExists(result.filePath)
                            recordNonCapturedUnlock(
                                timestampMillis = timestampMillis,
                                status = CaptureStatus.SKIPPED,
                                title = "Device Unlocked (Owner Mode)",
                                description = "Clean unlock with 0 failed attempts and no clear stranger face in front-camera frame. Alert suppressed.",
                                reason = "No clear face visible after clean unlock — alert suppressed.",
                            )
                        }
                    }

                    OwnerVerificationOutcome.NoProfileEnrolled -> {
                        if (hasRecentFailedAuth) {
                            preferencesRepository.setLastFailedAuthAtMillis(0L)
                            saveVaultPhotoEvent(
                                filePath = result.filePath,
                                timestampMillis = timestampMillis,
                                title = "Intruder Unlock After Failed Auth",
                                description = "Device unlocked shortly after a failed authentication attempt. Front-camera photo saved to Intruder Vault.",
                                eventType = EventType.INTRUDER_CAPTURE,
                                severity = EventSeverity.HIGH,
                                triggerReason = "Unlock After Failed Auth Attempt",
                                failedAttemptsCount = 1,
                                metadataNote = "Captured after failed authentication attempt",
                                notifyUser = true,
                                prefs = prefs,
                            )
                        } else {
                            environment.deleteFileIfExists(result.filePath)
                            recordNonCapturedUnlock(
                                timestampMillis = timestampMillis,
                                status = CaptureStatus.SKIPPED,
                                title = "Device Unlocked (Owner Mode)",
                                description = "Clean unlock with 0 failed attempts. Alert suppressed.",
                                reason = "Owner unlock alert suppressed (0 failed attempts).",
                            )
                        }
                    }
                }
            }

            is UnlockCaptureAttemptResult.Unavailable -> {
                environment.deleteFileIfExists(outputFile.absolutePath)
                recordNonCapturedUnlock(
                    timestampMillis = timestampMillis,
                    status = CaptureStatus.PHOTO_UNAVAILABLE,
                    reason = result.reason,
                )
            }

            is UnlockCaptureAttemptResult.Failed -> {
                environment.deleteFileIfExists(outputFile.absolutePath)
                recordNonCapturedUnlock(
                    timestampMillis = timestampMillis,
                    status = CaptureStatus.FAILED,
                    reason = result.reason,
                )
            }
        }
    }

    private suspend fun saveVaultPhotoEvent(
        filePath: String,
        timestampMillis: Long,
        title: String,
        description: String,
        eventType: EventType,
        severity: EventSeverity,
        triggerReason: String,
        failedAttemptsCount: Int,
        metadataNote: String,
        notifyUser: Boolean,
        prefs: com.padmakar.phonesehield.domain.model.SecurityPreferences,
    ): SecurityEvent {
        val event = SecurityEvent(
            title = title,
            description = description,
            eventType = eventType,
            detectionMethod = DetectionMethod.DETECTED,
            severity = severity,
            sourceModule = "ScreenAndUnlockReceiver",
            timestampMillis = timestampMillis,
            captureStatus = CaptureStatus.CAPTURED,
            captureFailureReason = null,
            photoPath = filePath,
            metadataNote = metadataNote,
        )
        val photo = IntruderPhoto(
            filePath = filePath,
            triggerReason = triggerReason,
            failedAttemptsCount = failedAttemptsCount,
            capturedWithConsent = true,
            timestampMillis = timestampMillis,
            isReviewed = false,
        )
        val (photoId, eventId) = securityRepository.recordIntruderPhotoWithEvent(
            photo = photo,
            event = event,
        )
        if (notifyUser && prefs.suspiciousAlertsEnabled && prefs.notificationsEnabled) {
            alertNotifier.notifyStrangerUnlock(
                title = title,
                body = description,
            )
        }
        return event.copy(id = eventId, relatedPhotoId = photoId)
    }

    private suspend fun recordNonCapturedUnlock(
        timestampMillis: Long,
        status: CaptureStatus,
        reason: String,
        title: String = "Device Unlocked",
        description: String = "User completed keyguard unlock (ACTION_USER_PRESENT). Photo status: ${status.displayName}.",
    ): SecurityEvent {
        val event = SecurityEvent(
            title = title,
            description = description,
            eventType = EventType.DEVICE_UNLOCK,
            detectionMethod = DetectionMethod.DETECTED,
            severity = EventSeverity.INFO,
            sourceModule = "ScreenAndUnlockReceiver",
            timestampMillis = timestampMillis,
            captureStatus = status,
            captureFailureReason = reason,
            photoPath = null,
            metadataNote = reason,
        )
        val id = securityRepository.recordSecurityEvent(event)
        return event.copy(id = id)
    }

    private suspend fun waitUntilKeyguardSettlesLocked(): Boolean {
        if (!environment.isKeyguardLocked()) return false
        repeat(3) {
            delay(150L)
            if (!environment.isKeyguardLocked()) return false
        }
        return environment.isKeyguardLocked()
    }

    private object NoOpOwnerFaceVerifier : OwnerFaceVerifier {
        override suspend fun verifyCapturedPhoto(
            filePath: String,
            templates: List<OwnerFaceTemplate>,
            threshold: Float,
        ): OwnerVerificationOutcome = OwnerVerificationOutcome.NoProfileEnrolled

        override suspend fun extractFaceTemplate(
            filePath: String,
            label: String,
            nowMillis: Long,
        ): OwnerFaceExtractionResult = OwnerFaceExtractionResult.NoFaceDetected
    }

    private object NoOpUnlockAlertNotifier : UnlockAlertNotifier {
        override fun notifyStrangerUnlock(title: String, body: String) = Unit
    }

    companion object {
        const val FAILED_AUTH_SUSPICIOUS_WINDOW_MILLIS = 120_000L
    }
}
