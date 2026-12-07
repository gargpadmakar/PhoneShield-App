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
        var attempt = captureSingleAttempt(outputFile)
        var retries = 0
        while (attempt is UnlockCaptureAttemptResult.Unavailable &&
            shouldRetryTransientContention(attempt.reason) &&
            retries < MAX_TRANSIENT_RETRIES
        ) {
            retries++
            delay(350L)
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
            delay(400L)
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
            lower.contains("timed out") ||
            lower.contains("capture failed") ||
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

            // Wait for Camera2 repeating 3A pipeline to deliver at least 3 frames (or max 550ms) so AE/AWB converges
            var waited = 0L
            while (framesArrived.get() < 3 && waited < 550L) {
                delay(25L)
                waited += 25L
            }
            delay(150L)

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
        const val MAX_TRANSIENT_RETRIES = 2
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

        if (ownerTemplates.isEmpty()) {
            val outputFile = environment.createCaptureFile()
            return@withLock when (val result = capturer.captureFrontPhoto(outputFile)) {
                is UnlockCaptureAttemptResult.Captured -> {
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

                        val canRetry = attempts < MAX_VERIFICATION_BURST_RETRIES &&
                            (pooledOutcome is OwnerVerificationOutcome.NoClearFaceDetected || isNearThresholdMiss)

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
                            delay(BURST_RETRY_DELAY_MILLIS)
                            continue
                        }

                        if (pooledOutcome is OwnerVerificationOutcome.NoClearFaceDetected && pendingNearMiss != null) {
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
                    return@withLock when (val failure = lastBurstError) {
                        is UnlockBurstCaptureResult.Unavailable -> recordNonCapturedUnlock(
                            timestampMillis = timestampMillis,
                            status = CaptureStatus.PHOTO_UNAVAILABLE,
                            reason = failure.reason,
                        )
                        is UnlockBurstCaptureResult.Failed -> recordNonCapturedUnlock(
                            timestampMillis = timestampMillis,
                            status = CaptureStatus.FAILED,
                            reason = failure.reason,
                        )
                        else -> recordNonCapturedUnlock(
                            timestampMillis = timestampMillis,
                            status = CaptureStatus.PHOTO_UNAVAILABLE,
                            reason = "No clear face detected across unlock verification retries.",
                        )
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

            when (finalOutcome) {
                is OwnerVerificationOutcome.OwnerMatched -> {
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

                OwnerVerificationOutcome.NoClearFaceDetected -> {
                    // Covered-camera, pitch-dark, or <15% background-only burst: NEVER falsely flag intruder.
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
        repeat(6) {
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
        ): OwnerFaceExtractionResult = OwnerFaceExtractionResult.NoFaceDetected
    }

    private object NoOpUnlockAlertNotifier : UnlockAlertNotifier {
        override fun notifyStrangerUnlock(title: String, body: String) = Unit
    }

    companion object {
        const val FAILED_AUTH_SUSPICIOUS_WINDOW_MILLIS = 120_000L
        const val BURST_MAX_FRAMES = 3
        const val BURST_INTERVAL_MILLIS = 250L
        const val MAX_VERIFICATION_BURST_RETRIES = 2
        const val BURST_RETRY_DELAY_MILLIS = 180L
        const val NEAR_THRESHOLD_RETRY_MARGIN = 0.08f
    }
}
