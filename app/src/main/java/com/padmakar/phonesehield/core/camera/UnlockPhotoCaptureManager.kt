package com.padmakar.phonesehield.core.camera

import android.content.Context
import android.hardware.camera2.CameraAccessException
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.padmakar.phonesehield.core.security.DeviceDisconnectMotion
import com.padmakar.phonesehield.core.security.DevicePostureSensorReader
import com.padmakar.phonesehield.core.security.DevicePowerStateReader
import com.padmakar.phonesehield.core.security.DeviceTamperPosture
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
import java.util.concurrent.atomic.AtomicInteger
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

sealed interface UnlockBurstCaptureResult {
    data class Captured(val filePaths: List<String>) : UnlockBurstCaptureResult
    data class Unavailable(val reason: String) : UnlockBurstCaptureResult
    data class Failed(val reason: String) : UnlockBurstCaptureResult
}

interface UnlockPhotoCapturer {
    suspend fun captureFrontPhoto(outputFile: File): UnlockCaptureAttemptResult

    suspend fun captureFrontPhotoBurst(
        createOutputFile: () -> File,
        maxFrames: Int = 3,
        intervalMillis: Long = 250L,
        shouldStopAfterFrame: suspend (String) -> Boolean = { false },
    ): UnlockBurstCaptureResult {
        val outputFile = createOutputFile()
        return when (val single = captureFrontPhoto(outputFile)) {
            is UnlockCaptureAttemptResult.Captured -> UnlockBurstCaptureResult.Captured(listOf(single.filePath))
            is UnlockCaptureAttemptResult.Unavailable -> {
                outputFile.delete()
                UnlockBurstCaptureResult.Unavailable(single.reason)
            }
            is UnlockCaptureAttemptResult.Failed -> {
                outputFile.delete()
                UnlockBurstCaptureResult.Failed(single.reason)
            }
        }
    }
}

interface UnlockCaptureEnvironment {
    fun getPermissionSnapshot(): PermissionReadinessSnapshot
    fun isKeyguardLocked(): Boolean
    fun isChargerConnected(): Boolean = false
    fun createCaptureFile(): File
    fun deleteFileIfExists(path: String)
    suspend fun inspectTamperPosture(): DeviceTamperPosture = DeviceTamperPosture()
    suspend fun inspectDisconnectMotion(): DeviceDisconnectMotion = DeviceDisconnectMotion(
        posture = inspectTamperPosture(),
    )
}

@Singleton
class AndroidUnlockCaptureEnvironment @Inject constructor(
    private val permissionChecker: PermissionStatusChecker,
    private val imageStorage: IntruderImageStorage,
    private val postureSensorReader: DevicePostureSensorReader,
    private val powerStateReader: DevicePowerStateReader,
) : UnlockCaptureEnvironment {
    override fun getPermissionSnapshot(): PermissionReadinessSnapshot = permissionChecker.getSnapshot()

    override fun isKeyguardLocked(): Boolean = permissionChecker.isKeyguardLocked()

    override fun isChargerConnected(): Boolean = powerStateReader.isChargerConnected()

    override fun createCaptureFile(): File = imageStorage.createCaptureFile()

    override fun deleteFileIfExists(path: String) {
        imageStorage.deleteFileAtPath(path)
    }

    override suspend fun inspectTamperPosture(): DeviceTamperPosture =
        postureSensorReader.samplePosture()

    override suspend fun inspectDisconnectMotion(): DeviceDisconnectMotion =
        postureSensorReader.sampleDisconnectMotion()
}

@Singleton
class CameraXUnlockPhotoCapturer @Inject constructor(
    @ApplicationContext private val context: Context,
) : UnlockPhotoCapturer {

    private val cameraExecutor = Executors.newSingleThreadExecutor()

    override suspend fun captureFrontPhoto(outputFile: File): UnlockCaptureAttemptResult {
        var attempt = captureSingleAttempt(outputFile)
        var retries = 0
        while (attempt is UnlockCaptureAttemptResult.Unavailable &&
            shouldRetryTransientContention(attempt.reason) &&
            retries < MAX_TRANSIENT_RETRIES
        ) {
            retries++
            delay(500L)
            attempt = captureSingleAttempt(outputFile)
        }
        return attempt
    }

    override suspend fun captureFrontPhotoBurst(
        createOutputFile: () -> File,
        maxFrames: Int,
        intervalMillis: Long,
        shouldStopAfterFrame: suspend (String) -> Boolean,
    ): UnlockBurstCaptureResult {
        val targetFrames = maxFrames.coerceIn(1, 5)
        var attempt = captureBurstAttempt(
            createOutputFile = createOutputFile,
            maxFrames = targetFrames,
            intervalMillis = intervalMillis.coerceAtLeast(100L),
            shouldStopAfterFrame = shouldStopAfterFrame,
        )
        var retries = 0
        while ((attempt is UnlockBurstCaptureResult.Unavailable || attempt is UnlockBurstCaptureResult.Failed) &&
            shouldRetryTransientContention(
                when (attempt) {
                    is UnlockBurstCaptureResult.Unavailable -> attempt.reason
                    is UnlockBurstCaptureResult.Failed -> attempt.reason
                }
            ) &&
            retries < MAX_TRANSIENT_RETRIES
        ) {
            retries++
            delay(500L)
            attempt = captureBurstAttempt(
                createOutputFile = createOutputFile,
                maxFrames = targetFrames,
                intervalMillis = intervalMillis.coerceAtLeast(100L),
                shouldStopAfterFrame = shouldStopAfterFrame,
            )
        }
        return attempt
    }

    private fun shouldRetryTransientContention(reason: String): Boolean {
        val lower = reason.lowercase()
        return lower.contains("already in use") ||
            lower.contains("closed") ||
            lower.contains("preempted") ||
            lower.contains("in use") ||
            lower.contains("busy") ||
            lower.contains("disconnected") ||
            lower.contains("not bound") ||
            lower.contains("timed out") ||
            lower.contains("capture failed") ||
            lower.contains("capture error") ||
            lower.contains("unavailable in current os state")
    }

    private suspend fun captureSingleAttempt(outputFile: File): UnlockCaptureAttemptResult {
        return when (
            val burst = captureBurstAttempt(
                createOutputFile = { outputFile },
                maxFrames = 1,
                intervalMillis = 0L,
                shouldStopAfterFrame = { true },
            )
        ) {
            is UnlockBurstCaptureResult.Captured -> UnlockCaptureAttemptResult.Captured(burst.filePaths.first())
            is UnlockBurstCaptureResult.Unavailable -> UnlockCaptureAttemptResult.Unavailable(burst.reason)
            is UnlockBurstCaptureResult.Failed -> UnlockCaptureAttemptResult.Failed(burst.reason)
        }
    }

    private suspend fun captureBurstAttempt(
        createOutputFile: () -> File,
        maxFrames: Int,
        intervalMillis: Long,
        shouldStopAfterFrame: suspend (String) -> Boolean,
    ): UnlockBurstCaptureResult {
        var cameraProvider: ProcessCameraProvider? = null
        var lifecycleOwner: ServiceCameraLifecycleOwner? = null
        var imageAnalysis: ImageAnalysis? = null
        val capturedPaths = mutableListOf<String>()

        return try {
            val provider = awaitCameraProvider()
            cameraProvider = provider

            val hasFrontCamera = withContext(Dispatchers.Main.immediate) {
                runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
            }
            if (!hasFrontCamera) {
                return UnlockBurstCaptureResult.Unavailable(
                    "Front-facing camera is unavailable on this device (rear camera fallback disabled)."
                )
            }

            val imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()

            val framesArrived = AtomicInteger(0)
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { ia ->
                    ia.setAnalyzer(cameraExecutor) { image ->
                        framesArrived.incrementAndGet()
                        image.close()
                    }
                }
            imageAnalysis = analysis

            withContext(Dispatchers.Main.immediate) {
                val owner = ServiceCameraLifecycleOwner().also { it.start() }
                lifecycleOwner = owner
                provider.unbindAll()
                // Bind ImageAnalysis alongside ImageCapture so Camera2 runs a repeating 3A (AE/AWB) stream
                // and frame #0 is properly exposed instead of pitch-dark.
                runCatching {
                    provider.bindToLifecycle(
                        owner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        analysis,
                        imageCapture,
                    )
                }.getOrElse {
                    provider.unbindAll()
                    provider.bindToLifecycle(
                        owner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        imageCapture,
                    )
                }
            }

            // Wait for Camera2 repeating 3A pipeline to deliver at least 2 frames (or max 350ms) so AE/AWB converges quickly
            var waited = 0L
            while (framesArrived.get() < 2 && waited < 350L) {
                delay(25L)
                waited += 25L
            }
            delay(80L)

            var lastNonSuccess: UnlockCaptureAttemptResult? = null
            for (frameIdx in 0 until maxFrames) {
                if (frameIdx > 0 && intervalMillis > 0L) {
                    delay(intervalMillis)
                }
                val outputFile = createOutputFile()
                val result = withTimeoutOrNull(8_000L) {
                    takePictureAsync(imageCapture, outputFile)
                } ?: UnlockCaptureAttemptResult.Failed(
                    "Front-camera capture timed out while waiting for Android camera pipeline."
                )

                when (result) {
                    is UnlockCaptureAttemptResult.Captured -> {
                        capturedPaths += result.filePath
                        if (shouldStopAfterFrame(result.filePath)) {
                            break
                        }
                    }
                    is UnlockCaptureAttemptResult.Unavailable,
                    is UnlockCaptureAttemptResult.Failed -> {
                        outputFile.delete()
                        lastNonSuccess = result
                        if (result is UnlockCaptureAttemptResult.Unavailable && capturedPaths.isEmpty()) {
                            return UnlockBurstCaptureResult.Unavailable(result.reason)
                        }
                    }
                }
            }

            if (capturedPaths.isNotEmpty()) {
                UnlockBurstCaptureResult.Captured(capturedPaths)
            } else {
                when (val failure = lastNonSuccess) {
                    is UnlockCaptureAttemptResult.Unavailable -> UnlockBurstCaptureResult.Unavailable(failure.reason)
                    is UnlockCaptureAttemptResult.Failed -> UnlockBurstCaptureResult.Failed(failure.reason)
                    else -> UnlockBurstCaptureResult.Failed("Front-camera burst captured no valid frames.")
                }
            }
        } catch (se: SecurityException) {
            UnlockBurstCaptureResult.Unavailable(
                "Android denied camera access from the background/service state (${se.localizedMessage ?: "SecurityException"})."
            )
        } catch (cae: CameraAccessException) {
            UnlockBurstCaptureResult.Unavailable(mapCameraAccessException(cae))
        } catch (ise: IllegalStateException) {
            UnlockBurstCaptureResult.Unavailable(
                "Camera unavailable in current OS state: ${ise.localizedMessage ?: "IllegalStateException"}"
            )
        } catch (t: Throwable) {
            val cause = t.cause
            if (cause is CameraAccessException) {
                UnlockBurstCaptureResult.Unavailable(mapCameraAccessException(cause))
            } else if (cause is SecurityException) {
                UnlockBurstCaptureResult.Unavailable(
                    "Android denied camera access (${cause.localizedMessage ?: "SecurityException"})."
                )
            } else {
                UnlockBurstCaptureResult.Failed(
                    t.localizedMessage ?: "Unexpected front-camera capture error."
                )
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                runCatching { imageAnalysis?.clearAnalyzer() }
                runCatching { cameraProvider?.unbindAll() }
                lifecycleOwner?.stop()
            }
        }
    }

    private companion object {
        const val MAX_TRANSIENT_RETRIES = 3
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
    private val faceClusteringIndexer: FaceClusteringIndexer = NoOpFaceClusteringIndexer,
) {
    private val captureMutex = Mutex()
    private var lastCaptureAttemptMillis: Long = 0L
    private var lastFailedAuthCaptureMillis: Long = 0L
    @Volatile
    private var lastOwnerVerifiedAtMillis: Long = 0L

    fun resetCooldown() {
        lastCaptureAttemptMillis = 0L
        lastFailedAuthCaptureMillis = 0L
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
        val hadPendingChargerTamper = prefs.pendingChargerTamperPhotoCapture
        if (hadPendingChargerTamper) {
            preferencesRepository.setChargerPowerSnapshot(
                armedWhilePlugged = environment.isChargerConnected() && prefs.chargerUnplugAlertEnabled,
                shutdownWhileChargingAtMillis = 0L,
                pendingTamperPhotoCapture = false,
            )
        }
        val tamperEarly = if (prefs.antiTamperOnCoverOrFlipEnabled) {
            environment.inspectTamperPosture()
        } else {
            DeviceTamperPosture()
        }

        // When owner-only filtering is active, no owner face profile is enrolled yet, no failed auth
        // or pending charger tamper preceded this unlock, and posture isn't tampered, suppress false alerts.
        if (prefs.ignoreOwnerUnlocksEnabled &&
            ownerTemplates.isEmpty() &&
            !hasRecentFailedAuth &&
            !hadPendingChargerTamper &&
            !tamperEarly.isTamperedPosture
        ) {
            return@withLock recordNonCapturedUnlock(
                timestampMillis = timestampMillis,
                status = CaptureStatus.SKIPPED,
                title = "Device Unlocked (Owner Mode)",
                description = "Clean unlock with 0 failed attempts. Alert suppressed because Ignore Owner Unlocks is active (enroll your Owner Face to verify strangers even on PIN/biometric unlocks).",
                reason = "Owner unlock alert suppressed (0 failed attempts, no Owner Face enrolled yet).",
            )
        }

        if (!perms.hasCameraHardware || !perms.hasFrontCamera) {
            if (prefs.antiTamperOnCoverOrFlipEnabled && tamperEarly.isTamperedPosture) {
                return@withLock recordTamperWithoutPhotoEvent(
                    timestampMillis = timestampMillis,
                    title = "Intruder Alert: Device Flipped or Sensor Covered",
                    description = "Device unlocked in tampered posture (${tamperEarly.describeReason()}) with no front camera available.",
                    reason = "Tamper detected (${tamperEarly.describeReason()}).",
                    prefs = prefs,
                )
            }
            return@withLock recordNonCapturedUnlock(
                timestampMillis = timestampMillis,
                status = CaptureStatus.PHOTO_UNAVAILABLE,
                reason = "No front-facing camera available on this device (rear camera fallback disabled).",
            )
        }

        if (!perms.hasCameraPermission) {
            if (prefs.antiTamperOnCoverOrFlipEnabled && tamperEarly.isTamperedPosture) {
                return@withLock recordTamperWithoutPhotoEvent(
                    timestampMillis = timestampMillis,
                    title = "Intruder Alert: Device Flipped or Sensor Covered",
                    description = "Device unlocked in tampered posture (${tamperEarly.describeReason()}) while Camera permission was missing.",
                    reason = "Tamper detected (${tamperEarly.describeReason()}).",
                    prefs = prefs,
                )
            }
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
            if (prefs.antiTamperOnCoverOrFlipEnabled && tamperEarly.isTamperedPosture) {
                return@withLock recordTamperWithoutPhotoEvent(
                    timestampMillis = timestampMillis,
                    title = "Intruder Alert: Device Flipped or Sensor Covered",
                    description = "Device unlocked in tampered posture (${tamperEarly.describeReason()}). Re-arm camera guard in Settings for photo evidence.",
                    reason = "Tamper detected (${tamperEarly.describeReason()}).",
                    prefs = prefs,
                )
            }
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

        if (ownerTemplates.isEmpty()) {
            val outputFile = environment.createCaptureFile()
            return@withLock when (val result = capturer.captureFrontPhoto(outputFile)) {
                is UnlockCaptureAttemptResult.Captured -> {
                    if (prefs.antiTamperOnCoverOrFlipEnabled && tamperEarly.isTamperedPosture) {
                        saveVaultPhotoEvent(
                            filePath = result.filePath,
                            timestampMillis = timestampMillis,
                            title = "Intruder Alert: Device Flipped or Sensor Covered",
                            description = "Device unlocked while ${tamperEarly.describeReason()}. Evidence photo captured and alarm triggered.",
                            eventType = EventType.INTRUDER_CAPTURE,
                            severity = EventSeverity.HIGH,
                            triggerReason = "Tamper Unlock (${tamperEarly.describeReason()})",
                            failedAttemptsCount = if (hasRecentFailedAuth) 1 else 0,
                            metadataNote = "Sensor anti-tamper triggered (${tamperEarly.describeReason()})",
                            notifyUser = true,
                            triggerAlarm = true,
                            prefs = prefs,
                        )
                    } else if (hasRecentFailedAuth || hadPendingChargerTamper) {
                        if (hasRecentFailedAuth) {
                            preferencesRepository.setLastFailedAuthAtMillis(0L)
                        }
                        val isChargerFollowUp = hadPendingChargerTamper && !hasRecentFailedAuth
                        saveVaultPhotoEvent(
                            filePath = result.filePath,
                            timestampMillis = timestampMillis,
                            title = if (isChargerFollowUp) {
                                "Post Power-Off / Charger Unplug Photo"
                            } else {
                                "Intruder Unlock After Failed Auth"
                            },
                            description = if (isChargerFollowUp) {
                                "Device unlocked after a charger unplug or power-off event while armed. Front-camera evidence photo saved to Intruder Vault."
                            } else {
                                "Device unlocked shortly after a failed authentication attempt. Front-camera photo saved to Intruder Vault."
                            },
                            eventType = EventType.INTRUDER_CAPTURE,
                            severity = EventSeverity.HIGH,
                            triggerReason = if (isChargerFollowUp) {
                                "Unlock After Charger Unplug / Power-Off"
                            } else {
                                "Unlock After Failed Auth Attempt"
                            },
                            failedAttemptsCount = if (hasRecentFailedAuth) 1 else 0,
                            metadataNote = if (isChargerFollowUp) {
                                "Follow-up photo captured after charger unplug/power-off"
                            } else {
                                "Captured after failed authentication attempt"
                            },
                            notifyUser = true,
                            prefs = prefs,
                        )
                    } else if (!prefs.ignoreOwnerUnlocksEnabled) {
                        saveVaultPhotoEvent(
                            filePath = result.filePath,
                            timestampMillis = timestampMillis,
                            title = "Device Unlocked",
                            description = "User completed keyguard unlock (ACTION_USER_PRESENT) and front-camera vault photo was saved.",
                            eventType = EventType.DEVICE_UNLOCK,
                            severity = EventSeverity.INFO,
                            triggerReason = "Device Unlocked (Front Camera)",
                            failedAttemptsCount = 0,
                            metadataNote = "Front camera capture stored in private vault",
                            notifyUser = false,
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

                is UnlockCaptureAttemptResult.Unavailable -> {
                    environment.deleteFileIfExists(outputFile.absolutePath)
                    if (prefs.antiTamperOnCoverOrFlipEnabled && tamperEarly.isTamperedPosture) {
                        recordTamperWithoutPhotoEvent(
                            timestampMillis = timestampMillis,
                            title = "Intruder Alert: Device Flipped or Sensor Covered",
                            description = "Tampered unlock (${tamperEarly.describeReason()}) and camera unavailable (${result.reason}).",
                            reason = "Tamper detected (${tamperEarly.describeReason()})",
                            prefs = prefs,
                        )
                    } else {
                        recordNonCapturedUnlock(
                            timestampMillis = timestampMillis,
                            status = CaptureStatus.PHOTO_UNAVAILABLE,
                            reason = result.reason,
                        )
                    }
                }

                is UnlockCaptureAttemptResult.Failed -> {
                    environment.deleteFileIfExists(outputFile.absolutePath)
                    if (prefs.antiTamperOnCoverOrFlipEnabled && tamperEarly.isTamperedPosture) {
                        recordTamperWithoutPhotoEvent(
                            timestampMillis = timestampMillis,
                            title = "Intruder Alert: Device Flipped or Sensor Covered",
                            description = "Tampered unlock (${tamperEarly.describeReason()}) and camera capture failed (${result.reason}).",
                            reason = "Tamper detected (${tamperEarly.describeReason()})",
                            prefs = prefs,
                        )
                    } else {
                        recordNonCapturedUnlock(
                            timestampMillis = timestampMillis,
                            status = CaptureStatus.FAILED,
                            reason = result.reason,
                        )
                    }
                }
            }
        }

        val thresholdPercent = prefs.ownerMatchThresholdPercent.coerceIn(
            FaceSignatureMatcher.MIN_MATCH_THRESHOLD_PERCENT,
            FaceSignatureMatcher.MAX_MATCH_THRESHOLD_PERCENT,
        )
        val threshold = thresholdPercent / 100f
        val policy = prefs.multiFacePolicy

        var attempts = 0
        var totalFramesEvaluated = 0
        var resolvedOutcome: OwnerVerificationOutcome? = null
        var resolvedSelectedPath: String? = null
        var resolvedBurstPaths: List<String> = emptyList()
        var pendingNearMiss: Pair<OwnerVerificationOutcome.StrangerDetected, String>? = null
        var lastBurstError: UnlockBurstCaptureResult? = null

        try {
            while (attempts <= MAX_VERIFICATION_BURST_RETRIES) {
                val verifiedByPath = linkedMapOf<String, OwnerVerificationOutcome>()
                val burstResult = capturer.captureFrontPhotoBurst(
                    createOutputFile = environment::createCaptureFile,
                    maxFrames = BURST_MAX_FRAMES,
                    intervalMillis = BURST_INTERVAL_MILLIS,
                    shouldStopAfterFrame = { path ->
                        val frameOutcome = ownerFaceVerifier.verifyCapturedPhoto(
                            filePath = path,
                            templates = ownerTemplates,
                            threshold = threshold,
                            policy = policy,
                        )
                        verifiedByPath[path] = frameOutcome
                        when (policy) {
                            MultiFacePolicy.OWNER_PRESENT_WINS ->
                                frameOutcome is OwnerVerificationOutcome.OwnerMatched
                            MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER ->
                                frameOutcome is OwnerVerificationOutcome.StrangerDetected &&
                                    frameOutcome.ownerPresentInStrictMode
                        }
                    },
                )

                when (burstResult) {
                    is UnlockBurstCaptureResult.Captured -> {
                        val allPaths = burstResult.filePaths
                        val frameOutcomes = allPaths.map { path ->
                            val outcome = verifiedByPath[path]
                                ?: ownerFaceVerifier.verifyCapturedPhoto(
                                    filePath = path,
                                    templates = ownerTemplates,
                                    threshold = threshold,
                                    policy = policy,
                                )
                            path to outcome
                        }
                        totalFramesEvaluated += frameOutcomes.size

                        val (pooledOutcome, selectedPath) = FaceSignatureMatcher.poolBurstVerificationOutcomes(
                            frameOutcomes = frameOutcomes,
                            threshold = threshold,
                            policy = policy,
                        )

                        val isNearThresholdMiss = pooledOutcome is OwnerVerificationOutcome.StrangerDetected &&
                            !pooledOutcome.ownerPresentInStrictMode &&
                            pooledOutcome.bestScore >= (threshold - NEAR_THRESHOLD_RETRY_MARGIN).coerceAtLeast(0f)
                        val isNoFaceOrObstructed = pooledOutcome is OwnerVerificationOutcome.NoClearFaceDetected ||
                            pooledOutcome is OwnerVerificationOutcome.CameraObstructed
                        val canRetry = attempts < MAX_VERIFICATION_BURST_RETRIES &&
                            (isNoFaceOrObstructed || isNearThresholdMiss)

                        if (canRetry) {
                            if (pooledOutcome is OwnerVerificationOutcome.StrangerDetected && selectedPath != null) {
                                val prev = pendingNearMiss
                                if (prev == null || pooledOutcome.bestScore > prev.first.bestScore) {
                                    prev?.second?.let { environment.deleteFileIfExists(it) }
                                    pendingNearMiss = pooledOutcome to selectedPath
                                    allPaths.filterNot { it == selectedPath }.forEach {
                                        environment.deleteFileIfExists(it)
                                    }
                                } else {
                                    allPaths.forEach { environment.deleteFileIfExists(it) }
                                }
                            } else {
                                allPaths.forEach { environment.deleteFileIfExists(it) }
                            }
                            attempts++
                            delay(if (isNoFaceOrObstructed) 600L else BURST_RETRY_DELAY_MILLIS)
                            continue
                        }

                        if (isNoFaceOrObstructed && pendingNearMiss != null) {
                            allPaths.forEach { environment.deleteFileIfExists(it) }
                            resolvedOutcome = pendingNearMiss.first
                            resolvedSelectedPath = pendingNearMiss.second
                            resolvedBurstPaths = listOf(pendingNearMiss.second)
                            pendingNearMiss = null
                        } else if (pooledOutcome is OwnerVerificationOutcome.StrangerDetected &&
                            pendingNearMiss != null &&
                            pendingNearMiss.first.bestScore > pooledOutcome.bestScore
                        ) {
                            allPaths.forEach { environment.deleteFileIfExists(it) }
                            resolvedOutcome = pendingNearMiss.first
                            resolvedSelectedPath = pendingNearMiss.second
                            resolvedBurstPaths = listOf(pendingNearMiss.second)
                            pendingNearMiss = null
                        } else {
                            resolvedOutcome = pooledOutcome
                            resolvedSelectedPath = selectedPath
                            resolvedBurstPaths = allPaths
                        }
                        break
                    }

                    is UnlockBurstCaptureResult.Unavailable,
                    is UnlockBurstCaptureResult.Failed -> {
                        lastBurstError = burstResult
                        break
                    }
                }
            }

            if (resolvedOutcome == null) {
                val priorNear = pendingNearMiss
                if (priorNear != null) {
                    resolvedOutcome = priorNear.first
                    resolvedSelectedPath = priorNear.second
                    resolvedBurstPaths = listOf(priorNear.second)
                    pendingNearMiss = null
                } else {
                    val tamperOnFailure = if (prefs.antiTamperOnCoverOrFlipEnabled) {
                        val after = environment.inspectTamperPosture()
                        DeviceTamperPosture(
                            isProximityCovered = tamperEarly.isProximityCovered || after.isProximityCovered,
                            isFaceDown = tamperEarly.isFaceDown || after.isFaceDown,
                            isUpsideDown = tamperEarly.isUpsideDown || after.isUpsideDown,
                        )
                    } else {
                        DeviceTamperPosture()
                    }
                    if (tamperOnFailure.isTamperedPosture) {
                        return@withLock recordTamperWithoutPhotoEvent(
                            timestampMillis = timestampMillis,
                            title = "Intruder Alert: Device Flipped or Camera Covered",
                            description = "Unlock verification could not capture a face (${tamperOnFailure.describeReason()}). Alarm triggered.",
                            reason = "Tamper detected (${tamperOnFailure.describeReason()}).",
                            prefs = prefs,
                        )
                    }
                    return@withLock when (val failure = lastBurstError) {
                        is UnlockBurstCaptureResult.Unavailable -> {
                            lastCaptureAttemptMillis = 0L
                            recordNonCapturedUnlock(
                                timestampMillis = timestampMillis,
                                status = CaptureStatus.PHOTO_UNAVAILABLE,
                                reason = failure.reason,
                            )
                        }
                        is UnlockBurstCaptureResult.Failed -> {
                            lastCaptureAttemptMillis = 0L
                            recordNonCapturedUnlock(
                                timestampMillis = timestampMillis,
                                status = CaptureStatus.FAILED,
                                reason = failure.reason,
                            )
                        }
                        else -> {
                            lastCaptureAttemptMillis = 0L
                            recordNonCapturedUnlock(
                                timestampMillis = timestampMillis,
                                status = CaptureStatus.PHOTO_UNAVAILABLE,
                                reason = "No clear face detected across unlock verification retries.",
                            )
                        }
                    }
                }
            }

            // Clean up any held near-miss file if current burst reached a definitive conclusion
            pendingNearMiss?.second?.let { heldPath ->
                if (heldPath != resolvedSelectedPath) {
                    environment.deleteFileIfExists(heldPath)
                }
            }

            val finalOutcome = resolvedOutcome
            val allPaths = resolvedBurstPaths
            val framesCount = totalFramesEvaluated.coerceAtLeast(allPaths.size)

            val tamperCombined = if (finalOutcome !is OwnerVerificationOutcome.OwnerMatched &&
                prefs.antiTamperOnCoverOrFlipEnabled
            ) {
                val tamperPost = environment.inspectTamperPosture()
                DeviceTamperPosture(
                    isProximityCovered = tamperEarly.isProximityCovered || tamperPost.isProximityCovered,
                    isFaceDown = tamperEarly.isFaceDown || tamperPost.isFaceDown,
                    isUpsideDown = tamperEarly.isUpsideDown || tamperPost.isUpsideDown,
                )
            } else {
                DeviceTamperPosture()
            }

            when (finalOutcome) {
                is OwnerVerificationOutcome.OwnerMatched -> {
                    lastOwnerVerifiedAtMillis = timestampMillis
                    alertNotifier.stopAlarmOnOwnerVerified()
                    if (hasRecentFailedAuth) {
                        preferencesRepository.setLastFailedAuthAtMillis(0L)
                    }
                    val scorePct = (finalOutcome.bestScore * 100f).toInt().coerceIn(0, 100)
                    val othersCount = finalOutcome.additionalUnknownFacesCount.coerceAtLeast(0)
                    if (!prefs.ignoreOwnerUnlocksEnabled) {
                        val keepPath = resolvedSelectedPath ?: allPaths.first()
                        allPaths.filterNot { it == keepPath }.forEach { environment.deleteFileIfExists(it) }
                        saveVaultPhotoEvent(
                            filePath = keepPath,
                            timestampMillis = timestampMillis,
                            title = if (hasRecentFailedAuth) {
                                "Owner Unlock After Failed Auth"
                            } else {
                                "Device Unlocked (Owner Verified)"
                            },
                            description = "Owner face verified ($scorePct% ≥ $thresholdPercent% threshold) and photo saved because Ignore Owner Unlocks is disabled.",
                            eventType = if (hasRecentFailedAuth) EventType.INTRUDER_CAPTURE else EventType.DEVICE_UNLOCK,
                            severity = if (hasRecentFailedAuth) EventSeverity.HIGH else EventSeverity.INFO,
                            triggerReason = "Unlock Capture ($scorePct% owner match)",
                            failedAttemptsCount = if (hasRecentFailedAuth) 1 else 0,
                            metadataNote = "ML Face Accuracy: $scorePct% (Required: $thresholdPercent% • Frames: $framesCount)",
                            notifyUser = hasRecentFailedAuth,
                            prefs = prefs,
                        )
                    } else if (othersCount > 0) {
                        allPaths.forEach { environment.deleteFileIfExists(it) }
                        val infoNote = "additionalUnknownFacesCount=$othersCount; ownerScore=$scorePct%; threshold=$thresholdPercent%; frames=$framesCount; policy=${policy.name}"
                        recordInformationalUnlockEvent(
                            timestampMillis = timestampMillis,
                            eventType = EventType.OWNER_VERIFIED_WITH_OTHERS,
                            status = CaptureStatus.SKIPPED,
                            title = "Owner Verified (With $othersCount Other${if (othersCount == 1) "" else "s"})",
                            description = "Enrolled owner face recognized ($scorePct% ≥ $thresholdPercent% threshold) alongside $othersCount unrecognized clear face(s). Unlock permitted under ${policy.label}; no intruder photo saved.",
                            reason = infoNote,
                        )
                    } else {
                        allPaths.forEach { environment.deleteFileIfExists(it) }
                        recordNonCapturedUnlock(
                            timestampMillis = timestampMillis,
                            status = CaptureStatus.SKIPPED,
                            title = "Owner Unlock Verified",
                            description = "Enrolled owner face recognized ($scorePct% ML accuracy ≥ $thresholdPercent% threshold across $framesCount frame(s)). Intruder alert and vault photo were suppressed.",
                            reason = "Owner recognized ($scorePct% ≥ $thresholdPercent% accuracy across $framesCount frame(s)) — alert suppressed.",
                        )
                    }
                }

                is OwnerVerificationOutcome.StrangerDetected -> {
                    val keepPath = resolvedSelectedPath ?: allPaths.first()
                    allPaths.filterNot { it == keepPath }.forEach { environment.deleteFileIfExists(it) }
                    if (hasRecentFailedAuth) {
                        preferencesRepository.setLastFailedAuthAtMillis(0L)
                    }
                    val scorePct = (finalOutcome.bestScore * 100f).toInt().coerceIn(0, 100)
                    val strictSuffix = if (finalOutcome.ownerPresentInStrictMode) {
                        " • Strict Policy: ${finalOutcome.unknownFacesCount} unrecognized face(s) in frame"
                    } else {
                        ""
                    }
                    saveVaultPhotoEvent(
                        filePath = keepPath,
                        timestampMillis = timestampMillis,
                        title = if (finalOutcome.ownerPresentInStrictMode) {
                            "Unrecognized Person Near Owner"
                        } else {
                            "Stranger Unlock Detected"
                        },
                        description = if (finalOutcome.ownerPresentInStrictMode) {
                            "Strict multi-face policy detected ${finalOutcome.unknownFacesCount} unrecognized face(s) alongside the owner ($scorePct% < $thresholdPercent% threshold)."
                        } else {
                            "Device unlocked by an unrecognized face ($scorePct% best ML match across $framesCount burst frame(s) < $thresholdPercent% accuracy threshold)."
                        },
                        eventType = EventType.INTRUDER_CAPTURE,
                        severity = EventSeverity.HIGH,
                        triggerReason = "Stranger Unlock ($scorePct% ML match < $thresholdPercent%$strictSuffix)",
                        failedAttemptsCount = if (hasRecentFailedAuth) 1 else 0,
                        metadataNote = "ML Face Accuracy: $scorePct% (Required: $thresholdPercent% • Frames: $framesCount$strictSuffix)",
                        notifyUser = true,
                        triggerAlarm = true,
                        prefs = prefs,
                    )
                }

                is OwnerVerificationOutcome.CameraObstructed -> {
                    val tamperActive = prefs.antiTamperOnCoverOrFlipEnabled || tamperCombined.isTamperedPosture
                    if (tamperActive || prefs.strictOwnerFaceRequiredEnabled) {
                        if (hasRecentFailedAuth) {
                            preferencesRepository.setLastFailedAuthAtMillis(0L)
                        }
                        val keepPath = resolvedSelectedPath ?: allPaths.firstOrNull()
                        val detail = buildString {
                            append(finalOutcome.reason)
                            if (tamperCombined.isTamperedPosture) {
                                append(" Posture: ${tamperCombined.describeReason()}.")
                            }
                        }
                        if (keepPath != null) {
                            allPaths.filterNot { it == keepPath }.forEach { environment.deleteFileIfExists(it) }
                            saveVaultPhotoEvent(
                                filePath = keepPath,
                                timestampMillis = timestampMillis,
                                title = "Intruder Alert: Camera Covered",
                                description = "Unlock blocked from verifying Owner because camera was obstructed ($detail). Evidence saved and siren triggered.",
                                eventType = EventType.INTRUDER_CAPTURE,
                                severity = EventSeverity.HIGH,
                                triggerReason = "Camera Covered / Obstructed on Unlock",
                                failedAttemptsCount = if (hasRecentFailedAuth) 1 else 0,
                                metadataNote = "Anti-Tamper Triggered • Frames: $framesCount • $detail",
                                notifyUser = true,
                                triggerAlarm = true,
                                prefs = prefs,
                            )
                        } else {
                            recordTamperWithoutPhotoEvent(
                                timestampMillis = timestampMillis,
                                title = "Intruder Alert: Camera Covered",
                                description = detail,
                                reason = detail,
                                prefs = prefs,
                            )
                        }
                    } else {
                        allPaths.forEach { environment.deleteFileIfExists(it) }
                        recordNonCapturedUnlock(
                            timestampMillis = timestampMillis,
                            status = CaptureStatus.SKIPPED,
                            title = "Device Unlocked (Owner Mode)",
                            description = "No clear face detected across $framesCount frame(s). Intruder alert suppressed.",
                            reason = "No clear face visible across $framesCount frame(s) — skipped.",
                        )
                    }
                }

                OwnerVerificationOutcome.NoClearFaceDetected -> {
                    val tamperDetected = prefs.antiTamperOnCoverOrFlipEnabled && tamperCombined.isTamperedPosture
                    val strictViolation = prefs.strictOwnerFaceRequiredEnabled && ownerTemplates.isNotEmpty()
                    if (tamperDetected || strictViolation) {
                        if (hasRecentFailedAuth) {
                            preferencesRepository.setLastFailedAuthAtMillis(0L)
                        }
                        val keepPath = allPaths.firstOrNull()
                        val title = if (tamperDetected) {
                            "Intruder Alert: Device Flipped or Camera Covered"
                        } else {
                            "Intruder Alert: No Owner Face Visible"
                        }
                        val detail = if (tamperDetected) {
                            "Device unlocked while ${tamperCombined.describeReason()} across $framesCount frame(s)."
                        } else {
                            "Strict Owner Face Required mode is active, and no matching owner face appeared across $framesCount frame(s)."
                        }
                        if (keepPath != null) {
                            allPaths.filterNot { it == keepPath }.forEach { environment.deleteFileIfExists(it) }
                            saveVaultPhotoEvent(
                                filePath = keepPath,
                                timestampMillis = timestampMillis,
                                title = title,
                                description = detail,
                                eventType = EventType.INTRUDER_CAPTURE,
                                severity = EventSeverity.HIGH,
                                triggerReason = if (tamperDetected) {
                                    "Anti-Tamper Unlock (${tamperCombined.describeReason()})"
                                } else {
                                    "Strict Mode: No Owner Face Detected"
                                },
                                failedAttemptsCount = if (hasRecentFailedAuth) 1 else 0,
                                metadataNote = "$detail (Frames: $framesCount)",
                                notifyUser = true,
                                triggerAlarm = true,
                                prefs = prefs,
                            )
                        } else {
                            recordTamperWithoutPhotoEvent(
                                timestampMillis = timestampMillis,
                                title = title,
                                description = detail,
                                reason = detail,
                                prefs = prefs,
                            )
                        }
                    } else {
                        allPaths.forEach { environment.deleteFileIfExists(it) }
                        if (hasRecentFailedAuth) {
                            preferencesRepository.setLastFailedAuthAtMillis(0L)
                            recordNonCapturedUnlock(
                                timestampMillis = timestampMillis,
                                status = CaptureStatus.PHOTO_UNAVAILABLE,
                                title = "Unlock After Failed Auth (Face Unclear)",
                                description = "Device unlocked after failed authentication, but camera was covered or too dark to detect a clear face across $framesCount frame(s).",
                                reason = "PHOTO_UNAVAILABLE: No clear face visible across $framesCount frame(s) (camera covered, blurry, or too dark).",
                            )
                        } else {
                            recordNonCapturedUnlock(
                                timestampMillis = timestampMillis,
                                status = CaptureStatus.SKIPPED,
                                title = "Device Unlocked (Owner Mode)",
                                description = "Clean unlock with no clear face visible across $framesCount frame(s) (covered lens or low light). Intruder alert suppressed.",
                                reason = "No clear face visible across $framesCount frame(s) — skipped without false intruder alert.",
                            )
                        }
                    }
                }

                OwnerVerificationOutcome.NoProfileEnrolled -> {
                    allPaths.forEach { environment.deleteFileIfExists(it) }
                    recordNonCapturedUnlock(
                        timestampMillis = timestampMillis,
                        status = CaptureStatus.SKIPPED,
                        reason = "No owner face templates available during verification.",
                    )
                }
            }
        } catch (t: Throwable) {
            pendingNearMiss?.second?.let { environment.deleteFileIfExists(it) }
            resolvedBurstPaths.forEach { environment.deleteFileIfExists(it) }
            throw t
        }
    }

    suspend fun handleFailedAuthAttempt(
        timestampMillis: Long,
        failedCount: Int,
        isCameraFgsEligible: Boolean,
    ): SecurityEvent = captureMutex.withLock {
        preferencesRepository.setLastFailedAuthAtMillis(timestampMillis)
        val prefs = preferencesRepository.observePreferences().first()
        val perms = environment.getPermissionSnapshot()
        val ownerTemplates = prefs.ownerFaceTemplates
        val reachedThreshold = failedCount >= prefs.failedUnlockThreshold
        val severity = if (reachedThreshold) EventSeverity.CRITICAL else EventSeverity.HIGH
        val title = "Failed Authentication Callback"
        val description = "Android reported a failed device unlock attempt (#$failedCount). No PIN, password, or pattern data was accessed."
        val metadata = "Consecutive failed attempts reported by DevicePolicyManager: $failedCount"

        val canAttemptPhoto = prefs.unlockPhotoMonitoringEnabled &&
            prefs.intruderCaptureConsent &&
            perms.hasCameraHardware &&
            perms.hasFrontCamera &&
            perms.hasCameraPermission &&
            isCameraFgsEligible
        val cooldownActive = lastFailedAuthCaptureMillis > 0L &&
            (timestampMillis - lastFailedAuthCaptureMillis) in 0L until FAILED_AUTH_CAPTURE_COOLDOWN_MILLIS &&
            !(reachedThreshold && ownerTemplates.isNotEmpty())

        if (canAttemptPhoto && !cooldownActive) {
            lastFailedAuthCaptureMillis = timestampMillis
            if (ownerTemplates.isEmpty()) {
                val outputFile = environment.createCaptureFile()
                when (val result = capturer.captureFrontPhoto(outputFile)) {
                    is UnlockCaptureAttemptResult.Captured -> {
                        val event = SecurityEvent(
                            title = title,
                            description = "Failed unlock attempt (#$failedCount). Front-camera intruder photo saved to Intruder Vault.",
                            eventType = EventType.FAILED_AUTH,
                            detectionMethod = DetectionMethod.DETECTED,
                            severity = severity,
                            sourceModule = "DeviceAdminReceiver",
                            timestampMillis = timestampMillis,
                            captureStatus = CaptureStatus.CAPTURED,
                            photoPath = result.filePath,
                            metadataNote = metadata,
                        )
                        val photo = IntruderPhoto(
                            filePath = result.filePath,
                            triggerReason = "Failed Auth Attempt #$failedCount",
                            failedAttemptsCount = failedCount,
                            capturedWithConsent = true,
                            timestampMillis = timestampMillis,
                            isReviewed = false,
                        )
                        val (photoId, eventId) = securityRepository.recordIntruderPhotoWithEvent(
                            photo = photo,
                            event = event,
                        )
                        faceClusteringIndexer.scheduleIndexCapturedPhoto(
                            photoId = photoId,
                            filePath = photo.filePath,
                            capturedAtMillis = photo.timestampMillis,
                        )
                        if (reachedThreshold && prefs.autoSirenOnFailedAuth) {
                            alertNotifier.triggerStrangerAlarm(
                                reason = "Failed unlock threshold ($failedCount attempts) exceeded.",
                            )
                        }
                        if (reachedThreshold && prefs.suspiciousAlertsEnabled && prefs.notificationsEnabled) {
                            alertNotifier.notifyStrangerUnlock(
                                title = "Suspicious Unlock Attempts ($failedCount)",
                                body = "DeviceAdminReceiver captured intruder photo after $failedCount failed unlock attempts.",
                            )
                        }
                        return@withLock event.copy(id = eventId, relatedPhotoId = photoId)
                    }

                    is UnlockCaptureAttemptResult.Unavailable -> {
                        environment.deleteFileIfExists(outputFile.absolutePath)
                        return@withLock recordNonCapturedFailedAuth(
                            timestampMillis = timestampMillis,
                            failedCount = failedCount,
                            severity = severity,
                            captureStatus = CaptureStatus.PHOTO_UNAVAILABLE,
                            reason = result.reason,
                            metadata = metadata,
                            reachedThreshold = reachedThreshold,
                            prefs = prefs,
                        )
                    }

                    is UnlockCaptureAttemptResult.Failed -> {
                        environment.deleteFileIfExists(outputFile.absolutePath)
                        return@withLock recordNonCapturedFailedAuth(
                            timestampMillis = timestampMillis,
                            failedCount = failedCount,
                            severity = severity,
                            captureStatus = CaptureStatus.FAILED,
                            reason = result.reason,
                            metadata = metadata,
                            reachedThreshold = reachedThreshold,
                            prefs = prefs,
                        )
                    }
                }
            } else {
                val thresholdPercent = prefs.ownerMatchThresholdPercent.coerceIn(
                    FaceSignatureMatcher.MIN_MATCH_THRESHOLD_PERCENT,
                    FaceSignatureMatcher.MAX_MATCH_THRESHOLD_PERCENT,
                )
                val threshold = thresholdPercent / 100f
                val verifiedByPath = linkedMapOf<String, OwnerVerificationOutcome>()
                val burstResult = capturer.captureFrontPhotoBurst(
                    createOutputFile = environment::createCaptureFile,
                    maxFrames = 2,
                    intervalMillis = 160L,
                    shouldStopAfterFrame = { path ->
                        val outcome = ownerFaceVerifier.verifyCapturedPhoto(
                            filePath = path,
                            templates = ownerTemplates,
                            threshold = threshold,
                            policy = prefs.multiFacePolicy,
                        )
                        verifiedByPath[path] = outcome
                        outcome is OwnerVerificationOutcome.OwnerMatched
                    },
                )
                when (burstResult) {
                    is UnlockBurstCaptureResult.Captured -> {
                        val allPaths = burstResult.filePaths
                        val frameOutcomes = allPaths.map { path ->
                            path to (verifiedByPath[path] ?: ownerFaceVerifier.verifyCapturedPhoto(
                                filePath = path,
                                templates = ownerTemplates,
                                threshold = threshold,
                                policy = prefs.multiFacePolicy,
                            ))
                        }
                        val (pooledOutcome, selectedPath) = FaceSignatureMatcher.poolBurstVerificationOutcomes(
                            frameOutcomes = frameOutcomes,
                            threshold = threshold,
                            policy = prefs.multiFacePolicy,
                        )

                        if (pooledOutcome is OwnerVerificationOutcome.OwnerMatched) {
                            lastOwnerVerifiedAtMillis = timestampMillis
                            alertNotifier.stopAlarmOnOwnerVerified()
                            preferencesRepository.setLastFailedAuthAtMillis(0L)
                            val scorePct = (pooledOutcome.bestScore * 100f).toInt().coerceIn(0, 100)
                            if (prefs.ignoreOwnerUnlocksEnabled) {
                                allPaths.forEach { environment.deleteFileIfExists(it) }
                                val event = SecurityEvent(
                                    title = "Failed Auth Attempt (Owner Verified)",
                                    description = "Failed unlock attempt (#$failedCount) matched enrolled Owner Face ($scorePct% ≥ $thresholdPercent%). Alarm and intruder alert suppressed.",
                                    eventType = EventType.FAILED_AUTH,
                                    detectionMethod = DetectionMethod.DETECTED,
                                    severity = EventSeverity.INFO,
                                    sourceModule = "DeviceAdminReceiver",
                                    timestampMillis = timestampMillis,
                                    captureStatus = CaptureStatus.SKIPPED,
                                    captureFailureReason = "Owner verified ($scorePct%) — siren and intruder photo suppressed.",
                                    metadataNote = "$metadata • Owner verified ($scorePct%)",
                                )
                                val id = securityRepository.recordSecurityEvent(event)
                                return@withLock event.copy(id = id)
                            } else {
                                val keepPath = selectedPath ?: allPaths.first()
                                allPaths.filterNot { it == keepPath }.forEach { environment.deleteFileIfExists(it) }
                                val event = SecurityEvent(
                                    title = "Failed Auth Attempt (Owner Verified)",
                                    description = "Failed unlock attempt (#$failedCount) matched enrolled Owner Face ($scorePct% ≥ $thresholdPercent%). Photo saved without alarm.",
                                    eventType = EventType.FAILED_AUTH,
                                    detectionMethod = DetectionMethod.DETECTED,
                                    severity = EventSeverity.INFO,
                                    sourceModule = "DeviceAdminReceiver",
                                    timestampMillis = timestampMillis,
                                    captureStatus = CaptureStatus.CAPTURED,
                                    photoPath = keepPath,
                                    metadataNote = "$metadata • Owner verified ($scorePct%)",
                                )
                                val photo = IntruderPhoto(
                                    filePath = keepPath,
                                    triggerReason = "Failed Auth #$failedCount (Owner Verified)",
                                    failedAttemptsCount = failedCount,
                                    capturedWithConsent = true,
                                    timestampMillis = timestampMillis,
                                    isReviewed = true,
                                )
                                val (photoId, eventId) = securityRepository.recordIntruderPhotoWithEvent(
                                    photo = photo,
                                    event = event,
                                )
                                faceClusteringIndexer.scheduleIndexCapturedPhoto(
                                    photoId = photoId,
                                    filePath = photo.filePath,
                                    capturedAtMillis = photo.timestampMillis,
                                )
                                return@withLock event.copy(id = eventId, relatedPhotoId = photoId)
                            }
                        }

                        val keepPath = selectedPath ?: allPaths.first()
                        allPaths.filterNot { it == keepPath }.forEach { environment.deleteFileIfExists(it) }
                        val verificationDetail = when (pooledOutcome) {
                            is OwnerVerificationOutcome.StrangerDetected -> {
                                val pct = (pooledOutcome.bestScore * 100f).toInt().coerceIn(0, 100)
                                "Stranger detected ($pct% < $thresholdPercent%)"
                            }
                            is OwnerVerificationOutcome.CameraObstructed -> pooledOutcome.reason
                            else -> "Owner face not verified"
                        }
                        val event = SecurityEvent(
                            title = if (pooledOutcome is OwnerVerificationOutcome.StrangerDetected) {
                                "Failed Auth: Stranger Detected"
                            } else {
                                title
                            },
                            description = "Failed unlock attempt (#$failedCount • $verificationDetail). Front-camera intruder photo saved to Intruder Vault.",
                            eventType = EventType.FAILED_AUTH,
                            detectionMethod = DetectionMethod.DETECTED,
                            severity = severity,
                            sourceModule = "DeviceAdminReceiver",
                            timestampMillis = timestampMillis,
                            captureStatus = CaptureStatus.CAPTURED,
                            photoPath = keepPath,
                            metadataNote = "$metadata • $verificationDetail",
                        )
                        val photo = IntruderPhoto(
                            filePath = keepPath,
                            triggerReason = "Failed Auth Attempt #$failedCount ($verificationDetail)",
                            failedAttemptsCount = failedCount,
                            capturedWithConsent = true,
                            timestampMillis = timestampMillis,
                            isReviewed = false,
                        )
                        val (photoId, eventId) = securityRepository.recordIntruderPhotoWithEvent(
                            photo = photo,
                            event = event,
                        )
                        faceClusteringIndexer.scheduleIndexCapturedPhoto(
                            photoId = photoId,
                            filePath = photo.filePath,
                            capturedAtMillis = photo.timestampMillis,
                        )
                        if (reachedThreshold && prefs.autoSirenOnFailedAuth) {
                            alertNotifier.triggerStrangerAlarm(
                                reason = "Failed unlock threshold ($failedCount attempts) exceeded ($verificationDetail).",
                            )
                        }
                        if (reachedThreshold && prefs.suspiciousAlertsEnabled && prefs.notificationsEnabled) {
                            alertNotifier.notifyStrangerUnlock(
                                title = "Suspicious Unlock Attempts ($failedCount)",
                                body = "DeviceAdminReceiver captured intruder photo after $failedCount failed unlock attempts ($verificationDetail).",
                            )
                        }
                        return@withLock event.copy(id = eventId, relatedPhotoId = photoId)
                    }

                    is UnlockBurstCaptureResult.Unavailable -> {
                        return@withLock recordNonCapturedFailedAuth(
                            timestampMillis = timestampMillis,
                            failedCount = failedCount,
                            severity = severity,
                            captureStatus = CaptureStatus.PHOTO_UNAVAILABLE,
                            reason = burstResult.reason,
                            metadata = metadata,
                            reachedThreshold = reachedThreshold,
                            prefs = prefs,
                        )
                    }

                    is UnlockBurstCaptureResult.Failed -> {
                        return@withLock recordNonCapturedFailedAuth(
                            timestampMillis = timestampMillis,
                            failedCount = failedCount,
                            severity = severity,
                            captureStatus = CaptureStatus.FAILED,
                            reason = burstResult.reason,
                            metadata = metadata,
                            reachedThreshold = reachedThreshold,
                            prefs = prefs,
                        )
                    }
                }
            }
        }

        val unavailableStatus = when {
            !prefs.unlockPhotoMonitoringEnabled || !prefs.intruderCaptureConsent || cooldownActive ->
                CaptureStatus.SKIPPED
            else -> CaptureStatus.PHOTO_UNAVAILABLE
        }
        val unavailableReason = when {
            !prefs.unlockPhotoMonitoringEnabled ->
                "Unlock photo monitoring is disabled in Settings."
            !prefs.intruderCaptureConsent ->
                "Explicit camera capture consent has not been granted."
            !perms.hasCameraHardware || !perms.hasFrontCamera ->
                "No front-facing camera available on this device."
            !perms.hasCameraPermission ->
                "Camera permission is not granted."
            !isCameraFgsEligible ->
                "Start monitoring from PhoneShield foreground to arm Camera FGS for lock-screen failed-auth photo capture."
            else ->
                "Failed-auth capture cooldown active."
        }
        return@withLock recordNonCapturedFailedAuth(
            timestampMillis = timestampMillis,
            failedCount = failedCount,
            severity = severity,
            captureStatus = unavailableStatus,
            reason = unavailableReason,
            metadata = metadata,
            reachedThreshold = reachedThreshold,
            prefs = prefs,
            descriptionOverride = description,
        )
    }

    suspend fun syncInitialPowerState() = captureMutex.withLock {
        val prefs = preferencesRepository.observePreferences().first()
        val isCharging = environment.isChargerConnected()
        if (prefs.chargerUnplugAlertEnabled && isCharging && !prefs.chargerArmedWhilePlugged) {
            preferencesRepository.setChargerPowerSnapshot(
                armedWhilePlugged = true,
                shutdownWhileChargingAtMillis = 0L,
                pendingTamperPhotoCapture = prefs.pendingChargerTamperPhotoCapture,
            )
        }
    }

    suspend fun handleChargerConnected(timestampMillis: Long) = captureMutex.withLock {
        val prefs = preferencesRepository.observePreferences().first()
        if (!prefs.chargerUnplugAlertEnabled) return@withLock
        preferencesRepository.setChargerPowerSnapshot(
            armedWhilePlugged = true,
            shutdownWhileChargingAtMillis = 0L,
            pendingTamperPhotoCapture = prefs.pendingChargerTamperPhotoCapture,
        )
    }

    suspend fun handleDeviceShutdown(
        timestampMillis: Long,
        isCameraFgsEligible: Boolean,
    ): SecurityEvent? = captureMutex.withLock {
        val prefs = preferencesRepository.observePreferences().first()
        val isCharging = environment.isChargerConnected()
        if (!prefs.chargerUnplugAlertEnabled && !isCharging) return@withLock null
        if (prefs.shutdownWhileChargingAtMillis > 0L &&
            (timestampMillis - prefs.shutdownWhileChargingAtMillis) in 0L..5_000L
        ) {
            return@withLock null
        }

        val keyguardLocked = environment.isKeyguardLocked()
        val armed = isCharging && prefs.chargerUnplugAlertEnabled
        preferencesRepository.setChargerPowerSnapshot(
            armedWhilePlugged = armed,
            shutdownWhileChargingAtMillis = if (isCharging) timestampMillis else 0L,
            pendingTamperPhotoCapture = prefs.pendingChargerTamperPhotoCapture || (armed && keyguardLocked),
        )
        if (!armed) return@withLock null

        val perms = environment.getPermissionSnapshot()
        if (keyguardLocked &&
            isCameraFgsEligible &&
            perms.hasCameraPermission &&
            perms.hasFrontCamera &&
            prefs.intruderCaptureConsent
        ) {
            val outputFile = environment.createCaptureFile()
            when (val result = capturer.captureFrontPhoto(outputFile)) {
                is UnlockCaptureAttemptResult.Captured -> {
                    preferencesRepository.setChargerPowerSnapshot(
                        armedWhilePlugged = true,
                        shutdownWhileChargingAtMillis = timestampMillis,
                        pendingTamperPhotoCapture = false,
                    )
                    return@withLock saveChargerIntruderEvent(
                        filePath = result.filePath,
                        timestampMillis = timestampMillis,
                        title = "Device Powered Off While Charging & Locked",
                        description = "Power-off initiated on a locked device while Charger Unplug Guard was armed. Evidence photo saved.",
                        triggerReason = "Power-Off While Charging & Locked",
                        metadataNote = "Shutdown detected while charging (locked)",
                        prefs = prefs,
                    )
                }
                else -> environment.deleteFileIfExists(outputFile.absolutePath)
            }
        }

        val severity = if (keyguardLocked) EventSeverity.HIGH else EventSeverity.INFO
        val title = if (keyguardLocked) {
            "Device Powered Off While Charging & Locked"
        } else {
            "Charger Guard Persisted Across Power-Off"
        }
        val description = if (keyguardLocked) {
            "Phone was powered off while locked and connected to charger. Boot guard armed for unplug check."
        } else {
            "Device shutting down while charging. PhoneShield will verify charger connection on next boot."
        }
        val event = SecurityEvent(
            title = title,
            description = description,
            eventType = EventType.CHARGER_DISCONNECTED,
            detectionMethod = DetectionMethod.DETECTED,
            severity = severity,
            sourceModule = "ChargerGuardReceiver",
            timestampMillis = timestampMillis,
            captureStatus = if (keyguardLocked) CaptureStatus.PHOTO_UNAVAILABLE else CaptureStatus.SKIPPED,
            captureFailureReason = if (keyguardLocked) {
                "Shutdown occurred before camera capture; follow-up photo queued."
            } else {
                "Owner initiated shutdown while unlocked."
            },
            metadataNote = description,
        )
        val id = securityRepository.recordSecurityEvent(event)
        return@withLock event.copy(id = id)
    }

    suspend fun handleChargerDisconnected(
        timestampMillis: Long,
        isCameraFgsEligible: Boolean,
    ): SecurityEvent? = captureMutex.withLock {
        val prefs = preferencesRepository.observePreferences().first()
        if (!prefs.chargerUnplugAlertEnabled) return@withLock null

        preferencesRepository.setChargerPowerSnapshot(
            armedWhilePlugged = false,
            shutdownWhileChargingAtMillis = 0L,
            pendingTamperPhotoCapture = false,
        )

        val perms = environment.getPermissionSnapshot()
        val keyguardLocked = environment.isKeyguardLocked()
        val disconnectMotion = if (prefs.ignoreStationaryPowerOffEnabled) {
            environment.inspectDisconnectMotion()
        } else {
            val posture = if (prefs.antiTamperOnCoverOrFlipEnabled) {
                environment.inspectTamperPosture()
            } else {
                DeviceTamperPosture()
            }
            DeviceDisconnectMotion(
                wasMoved = true,
                hasMotionSample = true,
                posture = posture,
            )
        }
        val tamperPosture = if (prefs.antiTamperOnCoverOrFlipEnabled) {
            disconnectMotion.posture
        } else {
            DeviceTamperPosture()
        }

        val isOwnerSessionSafe = !keyguardLocked && !tamperPosture.isTamperedPosture
        if (isOwnerSessionSafe && prefs.ownerFaceTemplates.isEmpty()) {
            return@withLock recordChargerEvent(
                timestampMillis = timestampMillis,
                severity = EventSeverity.INFO,
                title = "Charger Unplugged (Device Unlocked)",
                description = "Power disconnected while device was already unlocked in normal orientation. Anti-theft alarm suppressed for owner convenience.",
                captureStatus = CaptureStatus.SKIPPED,
                metadataNote = "Unlocked device owner session; alarm suppressed",
            )
        }

        val isStationaryPowerCut = prefs.ignoreStationaryPowerOffEnabled &&
            !disconnectMotion.wasMoved &&
            !tamperPosture.isTamperedPosture

        val ownerTemplates = prefs.ownerFaceTemplates
        val canUseCamera = isCameraFgsEligible &&
            perms.hasCameraPermission &&
            perms.hasFrontCamera &&
            prefs.intruderCaptureConsent
        val shouldAttemptCapture = canUseCamera &&
            (keyguardLocked || tamperPosture.isTamperedPosture || ownerTemplates.isNotEmpty())

        if (shouldAttemptCapture) {
            val verifiedByPath = linkedMapOf<String, OwnerVerificationOutcome>()
            val burstResult = capturer.captureFrontPhotoBurst(
                createOutputFile = environment::createCaptureFile,
                maxFrames = 2,
                intervalMillis = 180L,
                shouldStopAfterFrame = { path ->
                    if (ownerTemplates.isEmpty()) {
                        true
                    } else {
                        val frameOutcome = ownerFaceVerifier.verifyCapturedPhoto(
                            filePath = path,
                            templates = ownerTemplates,
                            threshold = prefs.ownerMatchThresholdPercent.coerceIn(
                                FaceSignatureMatcher.MIN_MATCH_THRESHOLD_PERCENT,
                                FaceSignatureMatcher.MAX_MATCH_THRESHOLD_PERCENT,
                            ) / 100f,
                            policy = prefs.multiFacePolicy,
                        )
                        verifiedByPath[path] = frameOutcome
                        frameOutcome is OwnerVerificationOutcome.OwnerMatched
                    }
                },
            )
            if (burstResult is UnlockBurstCaptureResult.Captured) {
                if (ownerTemplates.isEmpty()) {
                    if (isStationaryPowerCut && keyguardLocked) {
                        burstResult.filePaths.forEach { environment.deleteFileIfExists(it) }
                        return@withLock recordChargerEvent(
                            timestampMillis = timestampMillis,
                            severity = EventSeverity.INFO,
                            title = "Charger Power Off (Phone Stationary)",
                            description = "Power cut while phone sat completely stationary and untouched (no pickup/cable movement). Wall switch or power outage ignored without siren.",
                            captureStatus = CaptureStatus.SKIPPED,
                            metadataNote = "Stationary power off detected (no motion); alarm suppressed",
                        )
                    }
                    val keepPath = burstResult.filePaths.first()
                    burstResult.filePaths.filterNot { it == keepPath }.forEach { environment.deleteFileIfExists(it) }
                    return@withLock saveChargerIntruderEvent(
                        filePath = keepPath,
                        timestampMillis = timestampMillis,
                        title = "Charger Unplugged While Armed",
                        description = if (tamperPosture.isTamperedPosture) {
                            "Power disconnected while ${tamperPosture.describeReason()}. Front-camera photo saved and siren triggered."
                        } else {
                            "Power disconnected while device was moved/unplugged under Charger Unplug Guard. Evidence photo saved and siren triggered."
                        },
                        triggerReason = "Charger Unplugged While Locked",
                        metadataNote = "Front-camera photo captured on charger unplug",
                        prefs = prefs,
                    )
                }

                val threshold = prefs.ownerMatchThresholdPercent.coerceIn(
                    FaceSignatureMatcher.MIN_MATCH_THRESHOLD_PERCENT,
                    FaceSignatureMatcher.MAX_MATCH_THRESHOLD_PERCENT,
                ) / 100f
                val frameOutcomes = burstResult.filePaths.map { path ->
                    path to (verifiedByPath[path] ?: ownerFaceVerifier.verifyCapturedPhoto(
                        filePath = path,
                        templates = ownerTemplates,
                        threshold = threshold,
                        policy = prefs.multiFacePolicy,
                    ))
                }
                val (pooledOutcome, selectedPath) = FaceSignatureMatcher.poolBurstVerificationOutcomes(
                    frameOutcomes = frameOutcomes,
                    threshold = threshold,
                    policy = prefs.multiFacePolicy,
                )
                when (pooledOutcome) {
                    is OwnerVerificationOutcome.OwnerMatched -> {
                        burstResult.filePaths.forEach { environment.deleteFileIfExists(it) }
                        lastOwnerVerifiedAtMillis = timestampMillis
                        alertNotifier.stopAlarmOnOwnerVerified()
                        val scorePct = (pooledOutcome.bestScore * 100f).toInt().coerceIn(0, 100)
                        return@withLock recordChargerEvent(
                            timestampMillis = timestampMillis,
                            severity = EventSeverity.INFO,
                            title = "Charger Unplugged (Owner Verified)",
                            description = "Charger disconnected while Owner Face matched ($scorePct%). Anti-theft alarm suppressed.",
                            captureStatus = CaptureStatus.SKIPPED,
                            metadataNote = "Owner verified ($scorePct%); alarm suppressed",
                        )
                    }

                    is OwnerVerificationOutcome.StrangerDetected -> {
                        val keepPath = selectedPath ?: burstResult.filePaths.first()
                        burstResult.filePaths.filterNot { it == keepPath }.forEach { environment.deleteFileIfExists(it) }
                        val scorePct = (pooledOutcome.bestScore * 100f).toInt().coerceIn(0, 100)
                        return@withLock saveChargerIntruderEvent(
                            filePath = keepPath,
                            timestampMillis = timestampMillis,
                            title = "Intruder Unplugged Charger",
                            description = "Power disconnected by an unrecognized person ($scorePct% owner match). Photo saved and anti-theft siren sounded.",
                            triggerReason = "Stranger Unplugged Charger ($scorePct% ML match)",
                            metadataNote = "Stranger detected on charger unplug ($scorePct%)",
                            prefs = prefs,
                        )
                    }

                    is OwnerVerificationOutcome.CameraObstructed -> {
                        if (isStationaryPowerCut && pooledOutcome.isDarkCovered) {
                            burstResult.filePaths.forEach { environment.deleteFileIfExists(it) }
                            return@withLock recordChargerEvent(
                                timestampMillis = timestampMillis,
                                severity = EventSeverity.INFO,
                                title = "Charger Power Off (Phone Stationary)",
                                description = "Power stopped in a dark room with zero phone movement or proximity cover. Adapter switch-off ignored without siren.",
                                captureStatus = CaptureStatus.SKIPPED,
                                metadataNote = "Stationary power off in dark room; alarm suppressed",
                            )
                        }
                        if (keyguardLocked || prefs.antiTamperOnCoverOrFlipEnabled) {
                            val keepPath = selectedPath ?: burstResult.filePaths.first()
                            burstResult.filePaths.filterNot { it == keepPath }.forEach { environment.deleteFileIfExists(it) }
                            return@withLock saveChargerIntruderEvent(
                                filePath = keepPath,
                                timestampMillis = timestampMillis,
                                title = "Intruder Unplugged Charger (Camera Covered)",
                                description = "Charger unplugged while camera was covered (${pooledOutcome.reason}). Siren triggered.",
                                triggerReason = "Charger Unplugged With Covered Camera",
                                metadataNote = pooledOutcome.reason,
                                prefs = prefs,
                            )
                        }
                    }

                    is OwnerVerificationOutcome.NoClearFaceDetected,
                    OwnerVerificationOutcome.NoProfileEnrolled -> {
                        if (isStationaryPowerCut) {
                            burstResult.filePaths.forEach { environment.deleteFileIfExists(it) }
                            return@withLock recordChargerEvent(
                                timestampMillis = timestampMillis,
                                severity = EventSeverity.INFO,
                                title = "Charger Power Off (Phone Stationary)",
                                description = "Power disconnected while phone sat motionless on surface with no intruder present. Wall adapter switch-off or power cut ignored.",
                                captureStatus = CaptureStatus.SKIPPED,
                                metadataNote = "Stationary power off detected (no motion, no face); alarm suppressed",
                            )
                        }
                        if (keyguardLocked || tamperPosture.isTamperedPosture || prefs.strictOwnerFaceRequiredEnabled) {
                            val keepPath = burstResult.filePaths.first()
                            burstResult.filePaths.filterNot { it == keepPath }.forEach { environment.deleteFileIfExists(it) }
                            return@withLock saveChargerIntruderEvent(
                                filePath = keepPath,
                                timestampMillis = timestampMillis,
                                title = "Charger Unplugged While Armed",
                                description = "Power disconnected while moved/locked and no verified owner face was seen. Evidence photo saved and siren triggered.",
                                triggerReason = "Charger Unplugged Without Owner Verification",
                                metadataNote = "Locked charger unplug evidence photo saved",
                                prefs = prefs,
                            )
                        }
                    }
                }
                burstResult.filePaths.forEach { environment.deleteFileIfExists(it) }
            }
        }

        if (isOwnerSessionSafe) {
            return@withLock recordChargerEvent(
                timestampMillis = timestampMillis,
                severity = EventSeverity.INFO,
                title = "Charger Unplugged (Device Unlocked)",
                description = "Power disconnected while device was already unlocked in normal orientation. Anti-theft alarm suppressed for owner convenience.",
                captureStatus = CaptureStatus.SKIPPED,
                metadataNote = "Unlocked device owner session; alarm suppressed",
            )
        }

        if (isStationaryPowerCut) {
            return@withLock recordChargerEvent(
                timestampMillis = timestampMillis,
                severity = EventSeverity.INFO,
                title = "Charger Power Off (Phone Stationary)",
                description = "Power cut while phone sat stationary without being picked up or unplugged. Wall switch / adapter power-off ignored without siren.",
                captureStatus = CaptureStatus.SKIPPED,
                metadataNote = "Stationary power off (no motion); alarm suppressed",
            )
        }

        preferencesRepository.setChargerPowerSnapshot(
            armedWhilePlugged = false,
            shutdownWhileChargingAtMillis = 0L,
            pendingTamperPhotoCapture = true,
        )

        val reason = if (tamperPosture.isTamperedPosture) {
            "Charger unplugged while ${tamperPosture.describeReason()}."
        } else {
            "Power disconnected while device was moved/unplugged under Charger Unplug Guard."
        }
        val title = "Charger Unplugged While Armed"
        val event = SecurityEvent(
            title = title,
            description = "$reason Follow-up photo queued for next unlock.",
            eventType = EventType.CHARGER_DISCONNECTED,
            detectionMethod = DetectionMethod.DETECTED,
            severity = EventSeverity.HIGH,
            sourceModule = "ChargerGuardReceiver",
            timestampMillis = timestampMillis,
            captureStatus = CaptureStatus.PHOTO_UNAVAILABLE,
            captureFailureReason = "Camera FGS unavailable at instant of unplug; follow-up photo queued.",
            metadataNote = reason,
        )
        val id = securityRepository.recordSecurityEvent(event)
        alertNotifier.triggerStrangerAlarm(reason = reason)
        if (prefs.notificationsEnabled) {
            alertNotifier.notifyStrangerUnlock(title = title, body = reason)
        }
        return@withLock event.copy(id = id)
    }

    private suspend fun recordNonCapturedFailedAuth(
        timestampMillis: Long,
        failedCount: Int,
        severity: EventSeverity,
        captureStatus: CaptureStatus,
        reason: String,
        metadata: String,
        reachedThreshold: Boolean,
        prefs: com.padmakar.phonesehield.domain.model.SecurityPreferences,
        descriptionOverride: String? = null,
    ): SecurityEvent {
        val event = SecurityEvent(
            title = "Failed Authentication Callback",
            description = descriptionOverride ?: "Failed unlock attempt (#$failedCount). Photo status: ${captureStatus.displayName} ($reason).",
            eventType = EventType.FAILED_AUTH,
            detectionMethod = DetectionMethod.DETECTED,
            severity = severity,
            sourceModule = "DeviceAdminReceiver",
            timestampMillis = timestampMillis,
            captureStatus = captureStatus,
            captureFailureReason = reason,
            metadataNote = metadata,
        )
        val id = securityRepository.recordSecurityEvent(event)
        if (reachedThreshold && prefs.autoSirenOnFailedAuth) {
            alertNotifier.triggerStrangerAlarm(
                reason = "Failed unlock threshold ($failedCount attempts) exceeded.",
            )
        }
        if (reachedThreshold && prefs.suspiciousAlertsEnabled && prefs.notificationsEnabled) {
            alertNotifier.notifyStrangerUnlock(
                title = "Suspicious Unlock Attempts ($failedCount)",
                body = "DeviceAdminReceiver reported $failedCount failed unlock attempts. Open PhoneShield to review activity.",
            )
        }
        return event.copy(id = id)
    }

    private suspend fun recordChargerEvent(
        timestampMillis: Long,
        severity: EventSeverity,
        title: String,
        description: String,
        captureStatus: CaptureStatus,
        metadataNote: String,
    ): SecurityEvent {
        val event = SecurityEvent(
            title = title,
            description = description,
            eventType = EventType.CHARGER_DISCONNECTED,
            detectionMethod = DetectionMethod.DETECTED,
            severity = severity,
            sourceModule = "ChargerGuardReceiver",
            timestampMillis = timestampMillis,
            captureStatus = captureStatus,
            metadataNote = metadataNote,
        )
        val id = securityRepository.recordSecurityEvent(event)
        return event.copy(id = id)
    }

    private suspend fun saveChargerIntruderEvent(
        filePath: String,
        timestampMillis: Long,
        title: String,
        description: String,
        triggerReason: String,
        metadataNote: String,
        prefs: com.padmakar.phonesehield.domain.model.SecurityPreferences,
    ): SecurityEvent {
        val event = SecurityEvent(
            title = title,
            description = description,
            eventType = EventType.CHARGER_DISCONNECTED,
            detectionMethod = DetectionMethod.DETECTED,
            severity = EventSeverity.HIGH,
            sourceModule = "ChargerGuardReceiver",
            timestampMillis = timestampMillis,
            captureStatus = CaptureStatus.CAPTURED,
            photoPath = filePath,
            metadataNote = metadataNote,
        )
        val photo = IntruderPhoto(
            filePath = filePath,
            triggerReason = triggerReason,
            failedAttemptsCount = 0,
            capturedWithConsent = true,
            timestampMillis = timestampMillis,
            isReviewed = false,
        )
        val (photoId, eventId) = securityRepository.recordIntruderPhotoWithEvent(
            photo = photo,
            event = event,
        )
        faceClusteringIndexer.scheduleIndexCapturedPhoto(
            photoId = photoId,
            filePath = photo.filePath,
            capturedAtMillis = photo.timestampMillis,
        )
        alertNotifier.triggerStrangerAlarm(reason = triggerReason)
        if (prefs.notificationsEnabled) {
            alertNotifier.notifyStrangerUnlock(title = title, body = description)
        }
        return event.copy(id = eventId, relatedPhotoId = photoId)
    }

    private suspend fun recordTamperWithoutPhotoEvent(
        timestampMillis: Long,
        title: String,
        description: String,
        reason: String,
        prefs: com.padmakar.phonesehield.domain.model.SecurityPreferences,
    ): SecurityEvent {
        val event = SecurityEvent(
            title = title,
            description = description,
            eventType = EventType.INTRUDER_CAPTURE,
            detectionMethod = DetectionMethod.DETECTED,
            severity = EventSeverity.HIGH,
            sourceModule = "ScreenAndUnlockReceiver",
            timestampMillis = timestampMillis,
            captureStatus = CaptureStatus.PHOTO_UNAVAILABLE,
            captureFailureReason = reason,
            metadataNote = reason,
        )
        val id = securityRepository.recordSecurityEvent(event)
        if (prefs.autoSirenOnStrangerDetected) {
            alertNotifier.triggerStrangerAlarm(reason = reason)
        }
        if (prefs.suspiciousAlertsEnabled && prefs.notificationsEnabled) {
            alertNotifier.notifyStrangerUnlock(title = title, body = description)
        }
        return event.copy(id = id)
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
        triggerAlarm: Boolean = false,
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
        faceClusteringIndexer.scheduleIndexCapturedPhoto(
            photoId = photoId,
            filePath = photo.filePath,
            capturedAtMillis = photo.timestampMillis,
        )
        if (triggerAlarm && prefs.autoSirenOnStrangerDetected) {
            alertNotifier.triggerStrangerAlarm(reason = triggerReason)
        }
        if (notifyUser && prefs.suspiciousAlertsEnabled && prefs.notificationsEnabled) {
            alertNotifier.notifyStrangerUnlock(
                title = title,
                body = description,
            )
        }
        return event.copy(id = eventId, relatedPhotoId = photoId)
    }

    private suspend fun recordInformationalUnlockEvent(
        timestampMillis: Long,
        eventType: EventType,
        status: CaptureStatus,
        title: String,
        description: String,
        reason: String,
    ): SecurityEvent {
        val event = SecurityEvent(
            title = title,
            description = description,
            eventType = eventType,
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

    private suspend fun recordNonCapturedUnlock(
        timestampMillis: Long,
        status: CaptureStatus,
        reason: String,
        title: String = "Device Unlocked",
        description: String = "User completed keyguard unlock (ACTION_USER_PRESENT). Photo status: ${status.displayName}.",
    ): SecurityEvent = recordInformationalUnlockEvent(
        timestampMillis = timestampMillis,
        eventType = EventType.DEVICE_UNLOCK,
        status = status,
        title = title,
        description = description,
        reason = reason,
    )

    private suspend fun waitUntilKeyguardSettlesLocked(): Boolean {
        if (!environment.isKeyguardLocked()) return false
        repeat(10) {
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

    private object NoOpUnlockAlertNotifier : UnlockAlertNotifier {
        override fun notifyStrangerUnlock(title: String, body: String) = Unit
    }

    private object NoOpFaceClusteringIndexer : FaceClusteringIndexer {
        override fun scheduleIndexCapturedPhoto(
            photoId: Long,
            filePath: String,
            capturedAtMillis: Long,
        ) = Unit
    }

    companion object {
        const val FAILED_AUTH_SUSPICIOUS_WINDOW_MILLIS = 120_000L
        const val FAILED_AUTH_CAPTURE_COOLDOWN_MILLIS = 3_000L
        const val BURST_MAX_FRAMES = 3
        const val BURST_INTERVAL_MILLIS = 250L
        const val MAX_VERIFICATION_BURST_RETRIES = 2
        const val BURST_RETRY_DELAY_MILLIS = 180L
        const val NEAR_THRESHOLD_RETRY_MARGIN = 0.12f
    }
}
