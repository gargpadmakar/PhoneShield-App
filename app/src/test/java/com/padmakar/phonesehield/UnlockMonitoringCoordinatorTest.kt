package com.padmakar.phonesehield

import com.padmakar.phonesehield.core.camera.MultiFacePolicy
import com.padmakar.phonesehield.core.camera.OwnerFaceExtractionResult
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import com.padmakar.phonesehield.core.camera.OwnerFaceVerifier
import com.padmakar.phonesehield.core.camera.OwnerVerificationOutcome
import com.padmakar.phonesehield.core.camera.UnlockAlertNotifier
import com.padmakar.phonesehield.core.camera.UnlockBurstCaptureResult
import com.padmakar.phonesehield.core.camera.UnlockCaptureAttemptResult
import com.padmakar.phonesehield.core.camera.UnlockCaptureEnvironment
import com.padmakar.phonesehield.core.camera.UnlockMonitoringCoordinator
import com.padmakar.phonesehield.core.camera.UnlockPhotoCapturer
import com.padmakar.phonesehield.core.security.DeviceDisconnectMotion
import com.padmakar.phonesehield.core.security.DeviceTamperPosture
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UnlockMonitoringCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeCaptureEnvironment(
        private val tempFolder: TemporaryFolder,
        var currentSnapshot: PermissionReadinessSnapshot = PermissionReadinessSnapshot(
            hasCameraPermission = true,
            hasCameraHardware = true,
            hasFrontCamera = true,
            hasNotificationPermission = true,
        ),
        var keyguardLocked: Boolean = false,
        var tamperPosture: DeviceTamperPosture = DeviceTamperPosture(),
        var disconnectMotion: DeviceDisconnectMotion = DeviceDisconnectMotion(),
        var chargerConnected: Boolean = false,
    ) : UnlockCaptureEnvironment {
        val deletedPaths = mutableListOf<String>()
        private var counter = 0

        override fun getPermissionSnapshot(): PermissionReadinessSnapshot = currentSnapshot
        override fun isKeyguardLocked(): Boolean = keyguardLocked
        override fun isChargerConnected(): Boolean = chargerConnected
        override suspend fun inspectTamperPosture(): DeviceTamperPosture = tamperPosture
        override suspend fun inspectDisconnectMotion(): DeviceDisconnectMotion =
            disconnectMotion.copy(posture = tamperPosture)
        override fun createCaptureFile(): File {
            counter++
            return tempFolder.newFile("unlock_$counter.jpg")
        }

        override fun deleteFileIfExists(path: String) {
            deletedPaths.add(path)
            File(path).delete()
        }
    }

    private class FakePhotoCapturer(
        var resultProvider: (File) -> UnlockCaptureAttemptResult = { file ->
            file.writeBytes(byteArrayOf(1, 2, 3, 4))
            UnlockCaptureAttemptResult.Captured(file.absolutePath)
        },
    ) : UnlockPhotoCapturer {
        var customBurstProvider: (suspend (() -> File, Int, Long, suspend (String) -> Boolean) -> UnlockBurstCaptureResult)? = null
        var invocations = 0
        var burstInvocations = 0

        override suspend fun captureFrontPhoto(outputFile: File): UnlockCaptureAttemptResult {
            invocations++
            return resultProvider(outputFile)
        }

        override suspend fun captureFrontPhotoBurst(
            createOutputFile: () -> File,
            maxFrames: Int,
            intervalMillis: Long,
            shouldStopAfterFrame: suspend (String) -> Boolean,
        ): UnlockBurstCaptureResult {
            burstInvocations++
            val custom = customBurstProvider
            return if (custom != null) {
                custom(createOutputFile, maxFrames, intervalMillis, shouldStopAfterFrame)
            } else {
                super.captureFrontPhotoBurst(createOutputFile, maxFrames, intervalMillis, shouldStopAfterFrame)
            }
        }
    }

    private class FakeOwnerFaceVerifier(
        var outcomeProvider: (String, List<OwnerFaceTemplate>, Float) -> OwnerVerificationOutcome = { _, _, _ ->
            OwnerVerificationOutcome.NoProfileEnrolled
        },
    ) : OwnerFaceVerifier {
        var policyAwareOutcomeProvider: ((String, List<OwnerFaceTemplate>, Float, MultiFacePolicy) -> OwnerVerificationOutcome)? = null
        var lastThresholdUsed: Float? = null
        var lastPolicyUsed: MultiFacePolicy? = null

        override suspend fun verifyCapturedPhoto(
            filePath: String,
            templates: List<OwnerFaceTemplate>,
            threshold: Float,
            policy: MultiFacePolicy,
        ): OwnerVerificationOutcome {
            lastThresholdUsed = threshold
            lastPolicyUsed = policy
            return policyAwareOutcomeProvider?.invoke(filePath, templates, threshold, policy)
                ?: outcomeProvider(filePath, templates, threshold)
        }

        override suspend fun extractFaceTemplate(
            filePath: String,
            label: String,
            nowMillis: Long,
            stepKey: String,
            stepTitle: String,
            allowRelaxedQuality: Boolean,
        ): OwnerFaceExtractionResult = OwnerFaceExtractionResult.NoFaceDetected
    }

    private class RecordingAlertNotifier : UnlockAlertNotifier {
        val alerts = mutableListOf<Pair<String, String>>()
        val alarms = mutableListOf<String>()
        var ownerStopCount = 0

        override fun notifyStrangerUnlock(title: String, body: String) {
            alerts.add(title to body)
        }

        override fun triggerStrangerAlarm(reason: String) {
            alarms.add(reason)
        }

        override fun stopAlarmOnOwnerVerified() {
            ownerStopCount++
        }
    }

    private fun sampleTemplate(id: String = "owner-1") = OwnerFaceTemplate(
        id = id,
        label = "Angle 1",
        lumaVector = List(256) { 0.05f },
        edgeVector = List(256) { 0.05f },
        enrolledAtMillis = 1_000L,
    )

    @Test
    fun `unlock with opt-in disabled logs SKIPPED and does not invoke camera`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository()
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val coordinator = UnlockMonitoringCoordinator(securityRepo, prefsRepo, env, capturer)

        val event = coordinator.handleDeviceUnlock(timestampMillis = 10_000L, isCameraFgsEligible = true)

        assertEquals(0, capturer.invocations)
        assertEquals(EventType.DEVICE_UNLOCK, event.eventType)
        assertEquals(CaptureStatus.SKIPPED, event.captureStatus)
        assertNull(event.photoPath)
        assertTrue(event.captureFailureReason?.contains("disabled", ignoreCase = true) == true)
    }

    @Test
    fun `unlock without explicit consent logs SKIPPED`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(false)
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val coordinator = UnlockMonitoringCoordinator(securityRepo, prefsRepo, env, capturer)

        val event = coordinator.handleDeviceUnlock(timestampMillis = 10_000L, isCameraFgsEligible = true)

        assertEquals(0, capturer.invocations)
        assertEquals(CaptureStatus.SKIPPED, event.captureStatus)
        assertTrue(event.captureFailureReason?.contains("consent", ignoreCase = true) == true)
    }

    @Test
    fun `unlock without front camera logs PHOTO_UNAVAILABLE without rear fallback`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(false)
        }
        val env = FakeCaptureEnvironment(
            tempFolder = tempFolder,
            currentSnapshot = PermissionReadinessSnapshot(
                hasCameraPermission = true,
                hasCameraHardware = true,
                hasFrontCamera = false,
            ),
        )
        val capturer = FakePhotoCapturer()
        val coordinator = UnlockMonitoringCoordinator(securityRepo, prefsRepo, env, capturer)

        val event = coordinator.handleDeviceUnlock(timestampMillis = 10_000L, isCameraFgsEligible = true)

        assertEquals(0, capturer.invocations)
        assertEquals(CaptureStatus.PHOTO_UNAVAILABLE, event.captureStatus)
        assertTrue(event.captureFailureReason?.contains("front", ignoreCase = true) == true)
    }

    @Test
    fun `unlock with camera permission denied logs PHOTO_UNAVAILABLE`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(false)
        }
        val env = FakeCaptureEnvironment(
            tempFolder = tempFolder,
            currentSnapshot = PermissionReadinessSnapshot(
                hasCameraPermission = false,
                hasCameraHardware = true,
                hasFrontCamera = true,
            ),
        )
        val capturer = FakePhotoCapturer()
        val coordinator = UnlockMonitoringCoordinator(securityRepo, prefsRepo, env, capturer)

        val event = coordinator.handleDeviceUnlock(timestampMillis = 10_000L, isCameraFgsEligible = true)

        assertEquals(0, capturer.invocations)
        assertEquals(CaptureStatus.PHOTO_UNAVAILABLE, event.captureStatus)
        assertTrue(event.captureFailureReason?.contains("permission", ignoreCase = true) == true)
    }

    @Test
    fun `unlock while keyguard locked or without camera FGS logs PHOTO_UNAVAILABLE`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(false)
        }
        val env = FakeCaptureEnvironment(tempFolder, keyguardLocked = true)
        val capturer = FakePhotoCapturer()
        val coordinator = UnlockMonitoringCoordinator(securityRepo, prefsRepo, env, capturer)

        val lockedEvent = coordinator.handleDeviceUnlock(timestampMillis = 10_000L, isCameraFgsEligible = true)
        assertEquals(CaptureStatus.PHOTO_UNAVAILABLE, lockedEvent.captureStatus)
        assertTrue(lockedEvent.captureFailureReason?.contains("keyguard", ignoreCase = true) == true)

        env.keyguardLocked = false
        val noFgsEvent = coordinator.handleDeviceUnlock(timestampMillis = 12_000L, isCameraFgsEligible = false)
        assertEquals(CaptureStatus.PHOTO_UNAVAILABLE, noFgsEvent.captureStatus)
        assertTrue(noFgsEvent.captureFailureReason?.contains("foreground", ignoreCase = true) == true)
        assertEquals(0, capturer.invocations)
    }

    @Test
    fun `unconditional unlock mode captures front photo, links event, and enforces cooldown`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(false)
            setCaptureCooldownSeconds(30)
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val coordinator = UnlockMonitoringCoordinator(securityRepo, prefsRepo, env, capturer)

        val firstEvent = coordinator.handleDeviceUnlock(timestampMillis = 100_000L, isCameraFgsEligible = true)
        assertEquals(CaptureStatus.CAPTURED, firstEvent.captureStatus)
        assertNotNull(firstEvent.photoPath)
        assertNotNull(firstEvent.relatedPhotoId)
        assertEquals(1, capturer.invocations)
        assertEquals(1, securityRepo.observeIntruderPhotos().first().size)

        val cooledDownEvent = coordinator.handleDeviceUnlock(timestampMillis = 115_000L, isCameraFgsEligible = true)
        assertEquals(CaptureStatus.SKIPPED, cooledDownEvent.captureStatus)
        assertEquals(1, capturer.invocations)
        assertTrue(cooledDownEvent.captureFailureReason?.contains("cooldown", ignoreCase = true) == true)

        val afterCooldownEvent = coordinator.handleDeviceUnlock(timestampMillis = 131_000L, isCameraFgsEligible = true)
        assertEquals(CaptureStatus.CAPTURED, afterCooldownEvent.captureStatus)
        assertEquals(2, capturer.invocations)
        assertEquals(2, securityRepo.observeIntruderPhotos().first().size)
    }

    @Test
    fun `camera unavailable or capture failure deletes temp file and logs status reason`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(false)
            setCaptureCooldownSeconds(5)
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer {
            UnlockCaptureAttemptResult.Unavailable("Front camera is already in use by another application.")
        }
        val coordinator = UnlockMonitoringCoordinator(securityRepo, prefsRepo, env, capturer)

        val unavailableEvent = coordinator.handleDeviceUnlock(timestampMillis = 10_000L, isCameraFgsEligible = true)
        assertEquals(CaptureStatus.PHOTO_UNAVAILABLE, unavailableEvent.captureStatus)
        assertNull(unavailableEvent.photoPath)
        assertEquals(1, env.deletedPaths.size)

        capturer.resultProvider = {
            UnlockCaptureAttemptResult.Failed("CameraX capture timed out.")
        }
        val failedEvent = coordinator.handleDeviceUnlock(timestampMillis = 20_000L, isCameraFgsEligible = true)
        assertEquals(CaptureStatus.FAILED, failedEvent.captureStatus)
        assertNull(failedEvent.photoPath)
        assertEquals(2, env.deletedPaths.size)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)
    }

    @Test
    fun `clean owner unlock without enrolled face skips capture and raises no alert`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 50_000L, isCameraFgsEligible = true)

        assertEquals(0, capturer.invocations)
        assertEquals(CaptureStatus.SKIPPED, event.captureStatus)
        assertEquals(EventSeverity.INFO, event.severity)
        assertFalse(event.isSuspicious)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(0, notifier.alerts.size)
    }

    @Test
    fun `matched owner face deletes temp photo, creates zero vault entries, and sends no alert`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier { _, _, threshold ->
            OwnerVerificationOutcome.OwnerMatched(bestScore = 0.88f, matchedTemplateId = "owner-1", thresholdUsed = threshold)
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 60_000L, isCameraFgsEligible = true)

        assertEquals(1, capturer.invocations)
        assertEquals(1, env.deletedPaths.size)
        assertEquals(CaptureStatus.SKIPPED, event.captureStatus)
        assertEquals(EventType.DEVICE_UNLOCK, event.eventType)
        assertEquals(EventSeverity.INFO, event.severity)
        assertFalse(event.isSuspicious)
        assertNull(event.photoPath)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(0, notifier.alerts.size)
    }

    @Test
    fun `stranger face mismatch saves intruder photo, logs HIGH event, and sends stranger alert`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier { _, _, threshold ->
            OwnerVerificationOutcome.StrangerDetected(bestScore = 0.31f, facesDetected = 1, thresholdUsed = threshold)
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 70_000L, isCameraFgsEligible = true)

        assertEquals(1, capturer.invocations)
        assertEquals(0, env.deletedPaths.size)
        assertEquals(CaptureStatus.CAPTURED, event.captureStatus)
        assertEquals(EventType.INTRUDER_CAPTURE, event.eventType)
        assertEquals(EventSeverity.HIGH, event.severity)
        assertTrue(event.isSuspicious)
        assertNotNull(event.photoPath)
        assertEquals(1, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(1, notifier.alerts.size)
        assertTrue(notifier.alerts.first().first.contains("Stranger", ignoreCase = true))
    }

    @Test
    fun `recent failed auth triggers intruder capture even without enrolled face and clears window afterwards`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            setCaptureCooldownSeconds(5)
            setLastFailedAuthAtMillis(95_000L)
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            alertNotifier = notifier,
        )

        val suspiciousEvent = coordinator.handleDeviceUnlock(timestampMillis = 100_000L, isCameraFgsEligible = true)
        assertEquals(CaptureStatus.CAPTURED, suspiciousEvent.captureStatus)
        assertEquals(EventType.INTRUDER_CAPTURE, suspiciousEvent.eventType)
        assertEquals(EventSeverity.HIGH, suspiciousEvent.severity)
        assertEquals(1, notifier.alerts.size)
        assertEquals(0L, prefsRepo.observePreferences().first().lastFailedAuthAtMillis)

        // Subsequent clean unlock after cooldown should once again stay silent
        val cleanOwnerEvent = coordinator.handleDeviceUnlock(timestampMillis = 120_000L, isCameraFgsEligible = true)
        assertEquals(CaptureStatus.SKIPPED, cleanOwnerEvent.captureStatus)
        assertEquals(1, capturer.invocations)
    }

    @Test
    fun `unlock settles transient keyguard lock and captures front photo smoothly`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(false)
        }
        var checks = 0
        val env = object : UnlockCaptureEnvironment {
            override fun getPermissionSnapshot() = PermissionReadinessSnapshot(
                hasCameraPermission = true,
                hasCameraHardware = true,
                hasFrontCamera = true,
                hasNotificationPermission = true,
            )

            override fun isKeyguardLocked(): Boolean {
                checks++
                return checks <= 2
            }

            override fun createCaptureFile(): File = tempFolder.newFile("settled.jpg")
            override fun deleteFileIfExists(path: String) {
                File(path).delete()
            }
        }
        val capturer = FakePhotoCapturer()
        val coordinator = UnlockMonitoringCoordinator(securityRepo, prefsRepo, env, capturer)

        val event = coordinator.handleDeviceUnlock(timestampMillis = 50_000L, isCameraFgsEligible = true)
        assertEquals(CaptureStatus.CAPTURED, event.captureStatus)
        assertEquals(1, capturer.invocations)
        assertNotNull(event.photoPath)
    }

    @Test
    fun `custom ml accuracy threshold is forwarded to verifier and logged in metadata`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            setOwnerMatchThresholdPercent(80)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier { _, _, threshold ->
            OwnerVerificationOutcome.StrangerDetected(
                bestScore = 0.72f,
                facesDetected = 1,
                thresholdUsed = threshold,
            )
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 90_000L, isCameraFgsEligible = true)
        assertEquals(0.80f, verifier.lastThresholdUsed ?: -1f, 0.001f)
        assertTrue(event.metadataNote?.contains("80%") == true)
        assertTrue(event.metadataNote?.contains("72%") == true)
    }

    @Test
    fun `burst unlock recovers owner match on later frame and deletes all burst files without alert`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        var framesCaptured = 0
        val capturer = FakePhotoCapturer().apply {
            customBurstProvider = { createFile, maxFrames, _, shouldStop ->
                val paths = mutableListOf<String>()
                for (i in 0 until maxFrames) {
                    val file = createFile()
                    file.writeBytes(byteArrayOf(1, 2, 3))
                    paths += file.absolutePath
                    framesCaptured++
                    if (shouldStop(file.absolutePath)) break
                }
                UnlockBurstCaptureResult.Captured(paths)
            }
        }
        var verifyCall = 0
        val verifier = FakeOwnerFaceVerifier { _, _, threshold ->
            verifyCall++
            if (verifyCall == 1) {
                OwnerVerificationOutcome.NoClearFaceDetected
            } else {
                OwnerVerificationOutcome.OwnerMatched(bestScore = 0.74f, matchedTemplateId = "owner-1", thresholdUsed = threshold)
            }
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 120_000L, isCameraFgsEligible = true)
        assertEquals(1, capturer.burstInvocations)
        assertEquals(2, framesCaptured) // Stopped early once frame 2 matched owner
        assertEquals(2, env.deletedPaths.size)
        assertEquals(CaptureStatus.SKIPPED, event.captureStatus)
        assertFalse(event.isSuspicious)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(0, notifier.alerts.size)
    }

    @Test
    fun `covered or dark burst logs PHOTO_UNAVAILABLE after failed auth without false intruder photo`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            setLastFailedAuthAtMillis(125_000L)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer().apply {
            customBurstProvider = { createFile, maxFrames, _, _ ->
                val paths = List(maxFrames) {
                    createFile().apply { writeBytes(byteArrayOf(0, 0)) }.absolutePath
                }
                UnlockBurstCaptureResult.Captured(paths)
            }
        }
        val verifier = FakeOwnerFaceVerifier { _, _, _ ->
            OwnerVerificationOutcome.NoClearFaceDetected
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 130_000L, isCameraFgsEligible = true)
        assertEquals(3, capturer.burstInvocations) // 1 initial burst + 2 retries
        assertEquals(9, env.deletedPaths.size)
        assertEquals(CaptureStatus.PHOTO_UNAVAILABLE, event.captureStatus)
        assertFalse(event.isSuspicious)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(0, notifier.alerts.size)
        assertEquals(0L, prefsRepo.observePreferences().first().lastFailedAuthAtMillis)
    }

    @Test
    fun `stranger burst keeps highest scoring frame and deletes remaining frames`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val producedPaths = mutableListOf<String>()
        val capturer = FakePhotoCapturer().apply {
            customBurstProvider = { createFile, maxFrames, _, _ ->
                val paths = List(maxFrames) {
                    val f = createFile().apply { writeBytes(byteArrayOf(7, 8, 9)) }
                    producedPaths += f.absolutePath
                    f.absolutePath
                }
                UnlockBurstCaptureResult.Captured(paths)
            }
        }
        val scoresByIndex = listOf(0.22f, 0.51f, 0.38f)
        var verifyIdx = 0
        val verifier = FakeOwnerFaceVerifier { _, _, threshold ->
            val score = scoresByIndex[verifyIdx.coerceAtMost(scoresByIndex.lastIndex)]
            verifyIdx++
            OwnerVerificationOutcome.StrangerDetected(bestScore = score, facesDetected = 1, thresholdUsed = threshold)
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 140_000L, isCameraFgsEligible = true)
        assertEquals(3, producedPaths.size)
        assertEquals(producedPaths[1], event.photoPath) // Best score (0.51) kept
        assertEquals(2, env.deletedPaths.size)
        assertEquals(CaptureStatus.CAPTURED, event.captureStatus)
        assertEquals(EventType.INTRUDER_CAPTURE, event.eventType)
        assertTrue(event.metadataNote?.contains("51%") == true)
        assertEquals(1, notifier.alerts.size)
    }

    @Test
    fun `near threshold miss retries burst and recovers owner match without saving intruder photo`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer().apply {
            customBurstProvider = { createFile, maxFrames, _, shouldStop ->
                val paths = mutableListOf<String>()
                for (i in 0 until maxFrames) {
                    val f = createFile().apply { writeBytes(byteArrayOf(4, 5)) }
                    paths += f.absolutePath
                    if (shouldStop(f.absolutePath)) break
                }
                UnlockBurstCaptureResult.Captured(paths)
            }
        }
        var calls = 0
        val verifier = FakeOwnerFaceVerifier { _, _, threshold ->
            calls++
            if (calls <= 3) {
                // Burst 1 returns near-threshold miss (0.61 < 0.65)
                OwnerVerificationOutcome.StrangerDetected(bestScore = 0.61f, facesDetected = 1, thresholdUsed = threshold)
            } else {
                // Retry burst 2 cleanly verifies owner
                OwnerVerificationOutcome.OwnerMatched(bestScore = 0.78f, matchedTemplateId = "owner-1", thresholdUsed = threshold)
            }
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 160_000L, isCameraFgsEligible = true)
        assertEquals(2, capturer.burstInvocations)
        assertEquals(4, env.deletedPaths.size) // 3 frames from burst 1 + 1 frame from burst 2
        assertEquals(CaptureStatus.SKIPPED, event.captureStatus)
        assertEquals(EventType.DEVICE_UNLOCK, event.eventType)
        assertFalse(event.isSuspicious)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(0, notifier.alerts.size)
    }

    @Test
    fun `owner with stranger in same frame under OWNER_PRESENT_WINS logs OWNER_VERIFIED_WITH_OTHERS and no intruder photo`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier().apply {
            policyAwareOutcomeProvider = { _, _, threshold, policy ->
                assertEquals(MultiFacePolicy.OWNER_PRESENT_WINS, policy)
                OwnerVerificationOutcome.OwnerMatched(
                    bestScore = 0.84f,
                    matchedTemplateId = "owner-1",
                    thresholdUsed = threshold,
                    additionalUnknownFacesCount = 1,
                    totalClearFacesCount = 2,
                )
            }
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 180_000L, isCameraFgsEligible = true)
        assertEquals(MultiFacePolicy.OWNER_PRESENT_WINS, verifier.lastPolicyUsed)
        assertEquals(EventType.OWNER_VERIFIED_WITH_OTHERS, event.eventType)
        assertEquals(EventSeverity.INFO, event.severity)
        assertEquals(CaptureStatus.SKIPPED, event.captureStatus)
        assertFalse(event.isSuspicious)
        assertNull(event.photoPath)
        assertTrue(event.metadataNote?.contains("additionalUnknownFacesCount=1") == true)
        assertEquals(1, env.deletedPaths.size)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(0, notifier.alerts.size)
        assertEquals(1, securityRepo.observeUnlockAndCaptureEvents().first().size)
    }

    @Test
    fun `owner with stranger under STRICT_ALL_MUST_BE_OWNER triggers StrangerDetected and saves intruder photo`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            setMultiFacePolicy(MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier().apply {
            policyAwareOutcomeProvider = { _, _, threshold, policy ->
                assertEquals(MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER, policy)
                OwnerVerificationOutcome.StrangerDetected(
                    bestScore = 0.37f,
                    facesDetected = 2,
                    thresholdUsed = threshold,
                    unknownFacesCount = 1,
                    ownerPresentInStrictMode = true,
                )
            }
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 200_000L, isCameraFgsEligible = true)
        assertEquals(MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER, verifier.lastPolicyUsed)
        assertEquals(EventType.INTRUDER_CAPTURE, event.eventType)
        assertEquals(EventSeverity.HIGH, event.severity)
        assertEquals(CaptureStatus.CAPTURED, event.captureStatus)
        assertTrue(event.isSuspicious)
        assertNotNull(event.photoPath)
        assertTrue(event.metadataNote?.contains("Strict Policy") == true)
        assertEquals(1, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(1, notifier.alerts.size)
    }

    @Test
    fun `recent failed auth with ignoreOwnerUnlocksEnabled false still triggers intruder capture and alert`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(false)
            setLastFailedAuthAtMillis(95_000L)
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 100_000L, isCameraFgsEligible = true)
        assertEquals(EventType.INTRUDER_CAPTURE, event.eventType)
        assertEquals(EventSeverity.HIGH, event.severity)
        assertEquals(CaptureStatus.CAPTURED, event.captureStatus)
        assertEquals(1, notifier.alerts.size)
        assertEquals(0L, prefsRepo.observePreferences().first().lastFailedAuthAtMillis)
    }

    @Test
    fun `stranger unlock still alerts even when ignoreOwnerUnlocksEnabled is false if owner profile is enrolled`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(false)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier { _, _, threshold ->
            OwnerVerificationOutcome.StrangerDetected(bestScore = 0.32f, facesDetected = 1, thresholdUsed = threshold)
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 100_000L, isCameraFgsEligible = true)
        assertEquals(EventType.INTRUDER_CAPTURE, event.eventType)
        assertEquals(EventSeverity.HIGH, event.severity)
        assertEquals(1, notifier.alerts.size)
        assertEquals(1, notifier.alarms.size)
        assertTrue(notifier.alerts.first().first.contains("Stranger", ignoreCase = true))
    }

    @Test
    fun `stranger alarm fires on StrangerDetected even when notifications are disabled, and respects autoSirenOnStrangerDetected false`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setNotificationsEnabled(false)
            setAutoSirenOnStrangerDetected(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier { _, _, threshold ->
            OwnerVerificationOutcome.StrangerDetected(bestScore = 0.29f, facesDetected = 1, thresholdUsed = threshold)
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        coordinator.handleDeviceUnlock(timestampMillis = 100_000L, isCameraFgsEligible = true)
        assertEquals(1, notifier.alarms.size)
        assertEquals(0, notifier.alerts.size)

        prefsRepo.setAutoSirenOnStrangerDetected(false)
        prefsRepo.setNotificationsEnabled(true)
        coordinator.handleDeviceUnlock(timestampMillis = 200_000L, isCameraFgsEligible = true)
        assertEquals(1, notifier.alarms.size)
        assertEquals(1, notifier.alerts.size)
    }

    @Test
    fun `owner matched and no clear face outcomes never trigger stranger alarm`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setAutoSirenOnStrangerDetected(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        var currentOutcome: OwnerVerificationOutcome = OwnerVerificationOutcome.OwnerMatched(
            bestScore = 0.88f,
            matchedTemplateId = "owner-1",
            thresholdUsed = 0.65f,
        )
        val verifier = FakeOwnerFaceVerifier { _, _, _ -> currentOutcome }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        coordinator.handleDeviceUnlock(timestampMillis = 100_000L, isCameraFgsEligible = true)
        assertEquals(0, notifier.alarms.size)
        assertEquals(1, notifier.ownerStopCount)

        currentOutcome = OwnerVerificationOutcome.NoClearFaceDetected
        coordinator.handleDeviceUnlock(timestampMillis = 200_000L, isCameraFgsEligible = true)
        assertEquals(0, notifier.alarms.size)
    }

    @Test
    fun `unlock with camera obstructed saves vault photo, raises HIGH alert, and sounds alarm`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setAntiTamperOnCoverOrFlipEnabled(true)
            setAutoSirenOnStrangerDetected(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier { _, _, _ ->
            OwnerVerificationOutcome.CameraObstructed(
                reason = "Close-up hand/finger obstruction detected over front camera lens.",
                isDarkCovered = false,
            )
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 150_000L, isCameraFgsEligible = true)
        assertEquals(EventType.INTRUDER_CAPTURE, event.eventType)
        assertEquals(EventSeverity.HIGH, event.severity)
        assertEquals(CaptureStatus.CAPTURED, event.captureStatus)
        assertNotNull(event.photoPath)
        assertEquals(1, notifier.alarms.size)
        assertEquals(1, notifier.alerts.size)
        assertTrue(event.title.contains("Covered", ignoreCase = true))
    }

    @Test
    fun `unlock while device flipped face-down or upside-down triggers tamper intruder alarm even without camera`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setAntiTamperOnCoverOrFlipEnabled(true)
            setAutoSirenOnStrangerDetected(true)
        }
        val env = FakeCaptureEnvironment(
            tempFolder = tempFolder,
            currentSnapshot = PermissionReadinessSnapshot(
                hasCameraPermission = false,
                hasCameraHardware = true,
                hasFrontCamera = true,
            ),
            tamperPosture = DeviceTamperPosture(isFaceDown = true, isProximityCovered = true),
        )
        val capturer = FakePhotoCapturer()
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 160_000L, isCameraFgsEligible = true)
        assertEquals(EventType.INTRUDER_CAPTURE, event.eventType)
        assertEquals(EventSeverity.HIGH, event.severity)
        assertEquals(1, notifier.alarms.size)
        assertEquals(1, notifier.alerts.size)
        assertTrue(event.description.contains("face-down", ignoreCase = true))
    }

    @Test
    fun `unlock with strictOwnerFaceRequiredEnabled and NoClearFaceDetected triggers siren and intruder alert`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setStrictOwnerFaceRequiredEnabled(true)
            setAutoSirenOnStrangerDetected(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier { _, _, _ -> OwnerVerificationOutcome.NoClearFaceDetected }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val event = coordinator.handleDeviceUnlock(timestampMillis = 170_000L, isCameraFgsEligible = true)
        assertEquals(EventType.INTRUDER_CAPTURE, event.eventType)
        assertEquals(EventSeverity.HIGH, event.severity)
        assertEquals(CaptureStatus.CAPTURED, event.captureStatus)
        assertEquals(1, notifier.alarms.size)
        assertEquals(1, notifier.alerts.size)
    }

    @Test
    fun `smart charger guard stays silent when unlocked owner unplugs or owner face matches, and sounds siren for intruders`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setChargerUnplugAlertEnabled(true)
            setIntruderCaptureConsent(true)
            setAutoSirenOnStrangerDetected(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder, keyguardLocked = false)
        val capturer = FakePhotoCapturer()
        var currentOutcome: OwnerVerificationOutcome = OwnerVerificationOutcome.OwnerMatched(
            bestScore = 0.85f,
            matchedTemplateId = "owner-1",
            thresholdUsed = 0.65f,
        )
        val verifier = FakeOwnerFaceVerifier { _, _, _ -> currentOutcome }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        // 1. Locked device, but Owner Face verified -> silent + stops alarm
        env.keyguardLocked = true
        val ownerVerifiedUnplug = coordinator.handleChargerDisconnected(timestampMillis = 200_000L, isCameraFgsEligible = true)
        assertEquals(EventSeverity.INFO, ownerVerifiedUnplug?.severity)
        assertEquals(0, notifier.alarms.size)
        assertEquals(1, notifier.ownerStopCount)

        // 2. Unlocked device, normal posture, camera unavailable -> owner session stays silent
        env.keyguardLocked = false
        val unlockedOwnerUnplug = coordinator.handleChargerDisconnected(timestampMillis = 210_000L, isCameraFgsEligible = false)
        assertEquals(EventSeverity.INFO, unlockedOwnerUnplug?.severity)
        assertEquals(0, notifier.alarms.size)

        // 3. Stranger face detected during charger unplug -> saves photo + sounds siren
        currentOutcome = OwnerVerificationOutcome.StrangerDetected(bestScore = 0.25f, facesDetected = 1, thresholdUsed = 0.65f)
        val strangerUnplug = coordinator.handleChargerDisconnected(timestampMillis = 220_000L, isCameraFgsEligible = true)
        assertEquals(EventSeverity.HIGH, strangerUnplug?.severity)
        assertEquals(CaptureStatus.CAPTURED, strangerUnplug?.captureStatus)
        assertNotNull(strangerUnplug?.photoPath)
        assertEquals(1, notifier.alarms.size)
        assertEquals(1, notifier.alerts.size)

        // 4. Device locked, moved/unplugged & camera FGS ineligible -> locked charger unplug sounds siren
        env.keyguardLocked = true
        env.disconnectMotion = DeviceDisconnectMotion(wasMoved = true)
        val lockedUnplug = coordinator.handleChargerDisconnected(timestampMillis = 230_000L, isCameraFgsEligible = false)
        assertEquals(EventSeverity.HIGH, lockedUnplug?.severity)
        assertEquals(2, notifier.alarms.size)
        assertEquals(2, notifier.alerts.size)

        // 5. Device unlocked, but flipped upside-down (tampered posture) -> treats as tamper unplug & sounds siren
        env.keyguardLocked = false
        env.tamperPosture = DeviceTamperPosture(isUpsideDown = true)
        val tamperedUnplug = coordinator.handleChargerDisconnected(timestampMillis = 240_000L, isCameraFgsEligible = false)
        assertEquals(EventSeverity.HIGH, tamperedUnplug?.severity)
        assertEquals(3, notifier.alarms.size)
        assertEquals(3, notifier.alerts.size)
    }

    @Test
    fun `failed auth attempt immediately captures front photo to Intruder Vault and fires threshold siren`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setAutoSirenOnFailedAuth(true)
            setFailedUnlockThreshold(2)
        }
        val env = FakeCaptureEnvironment(tempFolder, keyguardLocked = true)
        val capturer = FakePhotoCapturer()
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            alertNotifier = notifier,
        )

        val firstAttempt = coordinator.handleFailedAuthAttempt(
            timestampMillis = 10_000L,
            failedCount = 1,
            isCameraFgsEligible = true,
        )
        assertEquals(EventType.FAILED_AUTH, firstAttempt.eventType)
        assertEquals(EventSeverity.HIGH, firstAttempt.severity)
        assertEquals(CaptureStatus.CAPTURED, firstAttempt.captureStatus)
        assertNotNull(firstAttempt.photoPath)
        assertNotNull(firstAttempt.relatedPhotoId)
        assertEquals(1, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(0, notifier.alarms.size)

        // Attempt 2 after cooldown hits threshold -> CRITICAL + photo + siren + alert
        val secondAttempt = coordinator.handleFailedAuthAttempt(
            timestampMillis = 14_000L,
            failedCount = 2,
            isCameraFgsEligible = true,
        )
        assertEquals(EventSeverity.CRITICAL, secondAttempt.severity)
        assertEquals(CaptureStatus.CAPTURED, secondAttempt.captureStatus)
        assertEquals(2, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(2, securityRepo.observeUnlockAndCaptureEvents().first().size)
        assertEquals(1, notifier.alarms.size)
        assertEquals(1, notifier.alerts.size)
    }

    @Test
    fun `charger disconnected while locked saves photo even without Owner Face or unclear frame`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setChargerUnplugAlertEnabled(true)
            setIntruderCaptureConsent(true)
            setAutoSirenOnStrangerDetected(true)
        }
        val env = FakeCaptureEnvironment(
            tempFolder = tempFolder,
            keyguardLocked = true,
            disconnectMotion = DeviceDisconnectMotion(wasMoved = true),
        )
        val capturer = FakePhotoCapturer()
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            alertNotifier = notifier,
        )

        // No Owner Face enrolled yet, locked phone unplugged -> saves photo & sounds siren
        val unplugNoProfile = coordinator.handleChargerDisconnected(timestampMillis = 50_000L, isCameraFgsEligible = true)
        assertEquals(EventType.CHARGER_DISCONNECTED, unplugNoProfile?.eventType)
        assertEquals(EventSeverity.HIGH, unplugNoProfile?.severity)
        assertEquals(CaptureStatus.CAPTURED, unplugNoProfile?.captureStatus)
        assertNotNull(unplugNoProfile?.photoPath)
        assertEquals(1, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(1, notifier.alarms.size)

        // Owner Face enrolled, locked phone unplugged, face unclear (off-angle) -> still preserves photo
        prefsRepo.addOwnerFaceTemplate(sampleTemplate("owner-1"))
        val verifier = FakeOwnerFaceVerifier { _, _, _ -> OwnerVerificationOutcome.NoClearFaceDetected }
        val coordinatorWithVerifier = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )
        val unplugUnclearFace = coordinatorWithVerifier.handleChargerDisconnected(
            timestampMillis = 60_000L,
            isCameraFgsEligible = true,
        )
        assertEquals(CaptureStatus.CAPTURED, unplugUnclearFace?.captureStatus)
        assertNotNull(unplugUnclearFace?.photoPath)
        assertEquals(2, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(2, notifier.alarms.size)
    }

    @Test
    fun `device shutdown while charging persists state, captures if locked, and pending boot unplug triggers follow-up photo`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setChargerUnplugAlertEnabled(true)
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
        }
        val env = FakeCaptureEnvironment(
            tempFolder = tempFolder,
            keyguardLocked = false,
            chargerConnected = true,
        )
        val capturer = FakePhotoCapturer()
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            alertNotifier = notifier,
        )

        coordinator.handleChargerConnected(timestampMillis = 10_000L)
        assertTrue(prefsRepo.observePreferences().first().chargerArmedWhilePlugged)

        // Unlocked shutdown while charging -> persists shutdownWhileChargingAtMillis cleanly
        coordinator.handleDeviceShutdown(timestampMillis = 20_000L, isCameraFgsEligible = true)
        val persisted = prefsRepo.observePreferences().first()
        assertEquals(20_000L, persisted.shutdownWhileChargingAtMillis)
        assertTrue(persisted.chargerArmedWhilePlugged)

        // Simulate BootCompletedReceiver detecting charger removed while powered off -> queues follow-up photo
        prefsRepo.setChargerPowerSnapshot(
            armedWhilePlugged = false,
            shutdownWhileChargingAtMillis = 0L,
            pendingTamperPhotoCapture = true,
        )
        env.keyguardLocked = false
        env.chargerConnected = false
        val followUpUnlock = coordinator.handleDeviceUnlock(timestampMillis = 90_000L, isCameraFgsEligible = true)
        assertEquals(EventType.INTRUDER_CAPTURE, followUpUnlock.eventType)
        assertEquals(EventSeverity.HIGH, followUpUnlock.severity)
        assertEquals(CaptureStatus.CAPTURED, followUpUnlock.captureStatus)
        assertNotNull(followUpUnlock.photoPath)
        assertEquals(false, prefsRepo.observePreferences().first().pendingChargerTamperPhotoCapture)
    }

    @Test
    fun `wall adapter power off with stationary phone suppresses alarm across no-face, dark room, and no-camera`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setChargerUnplugAlertEnabled(true)
            setIgnoreStationaryPowerOffEnabled(true)
            setIntruderCaptureConsent(true)
            setAutoSirenOnStrangerDetected(true)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(
            tempFolder = tempFolder,
            keyguardLocked = true,
            disconnectMotion = DeviceDisconnectMotion(wasMoved = false, hasMotionSample = true),
        )
        val capturer = FakePhotoCapturer()
        var currentOutcome: OwnerVerificationOutcome = OwnerVerificationOutcome.NoClearFaceDetected
        val verifier = FakeOwnerFaceVerifier { _, _, _ -> currentOutcome }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        // 1. Stationary table + ceiling visible (NoClearFaceDetected) -> INFO log, no siren, no vault photo
        val ceilingEvent = coordinator.handleChargerDisconnected(timestampMillis = 30_000L, isCameraFgsEligible = true)
        assertEquals(EventSeverity.INFO, ceilingEvent?.severity)
        assertEquals(CaptureStatus.SKIPPED, ceilingEvent?.captureStatus)
        assertTrue(ceilingEvent?.title?.contains("Stationary", ignoreCase = true) == true)
        assertEquals(0, notifier.alarms.size)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)

        // 2. Stationary table in dark bedroom (isDarkCovered = true) -> INFO log, no siren, no vault photo
        currentOutcome = OwnerVerificationOutcome.CameraObstructed(reason = "Dark lens", isDarkCovered = true)
        val darkEvent = coordinator.handleChargerDisconnected(timestampMillis = 40_000L, isCameraFgsEligible = true)
        assertEquals(EventSeverity.INFO, darkEvent?.severity)
        assertEquals(CaptureStatus.SKIPPED, darkEvent?.captureStatus)
        assertEquals(0, notifier.alarms.size)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)

        // 3. Stationary table + camera FGS ineligible -> INFO log, no siren, no pending tamper queued
        val noCameraEvent = coordinator.handleChargerDisconnected(timestampMillis = 50_000L, isCameraFgsEligible = false)
        assertEquals(EventSeverity.INFO, noCameraEvent?.severity)
        assertEquals(CaptureStatus.SKIPPED, noCameraEvent?.captureStatus)
        assertEquals(0, notifier.alarms.size)
        assertFalse(prefsRepo.observePreferences().first().pendingChargerTamperPhotoCapture)

        // 4. Stationary table + warm finger placed directly on camera lens -> genuine tamper -> alarms!
        currentOutcome = OwnerVerificationOutcome.CameraObstructed(reason = "Finger over camera", isDarkCovered = false)
        val fingerTamperEvent = coordinator.handleChargerDisconnected(timestampMillis = 60_000L, isCameraFgsEligible = true)
        assertEquals(EventSeverity.HIGH, fingerTamperEvent?.severity)
        assertEquals(CaptureStatus.CAPTURED, fingerTamperEvent?.captureStatus)
        assertEquals(1, notifier.alarms.size)
    }

    @Test
    fun `failed auth attempt suppresses siren and clears pending alert when enrolled owner face matches`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            setAutoSirenOnFailedAuth(true)
            setFailedUnlockThreshold(2)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder, keyguardLocked = true)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier { _, _, _ ->
            OwnerVerificationOutcome.OwnerMatched(
                bestScore = 0.89f,
                matchedTemplateId = "owner-1",
                thresholdUsed = 0.65f,
            )
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        // Attempt 1: owner matched -> INFO + SKIPPED + alarm suppressed + pending failed-auth cleared
        val firstAttempt = coordinator.handleFailedAuthAttempt(
            timestampMillis = 10_000L,
            failedCount = 1,
            isCameraFgsEligible = true,
        )
        assertEquals(EventType.FAILED_AUTH, firstAttempt.eventType)
        assertEquals(EventSeverity.INFO, firstAttempt.severity)
        assertEquals(CaptureStatus.SKIPPED, firstAttempt.captureStatus)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(0, notifier.alarms.size)
        assertEquals(0, notifier.alerts.size)
        assertEquals(1, notifier.ownerStopCount)
        assertEquals(0L, prefsRepo.observePreferences().first().lastFailedAuthAtMillis)

        // Attempt 2 rapidly crosses threshold (within 3s cooldown) -> bypasses cooldown to verify face, still suppresses siren for Owner
        val secondAttempt = coordinator.handleFailedAuthAttempt(
            timestampMillis = 11_500L,
            failedCount = 2,
            isCameraFgsEligible = true,
        )
        assertEquals(EventSeverity.INFO, secondAttempt.severity)
        assertEquals(CaptureStatus.SKIPPED, secondAttempt.captureStatus)
        assertEquals(0, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(0, notifier.alarms.size)
        assertEquals(0, notifier.alerts.size)
        assertEquals(2, notifier.ownerStopCount)
        assertEquals(0L, prefsRepo.observePreferences().first().lastFailedAuthAtMillis)

        // Attempt 3 with ignoreOwnerUnlocksEnabled = false -> saves reviewed INFO photo, still zero alarms
        prefsRepo.setIgnoreOwnerUnlocksEnabled(false)
        val thirdAttempt = coordinator.handleFailedAuthAttempt(
            timestampMillis = 15_000L,
            failedCount = 3,
            isCameraFgsEligible = true,
        )
        assertEquals(EventSeverity.INFO, thirdAttempt.severity)
        assertEquals(CaptureStatus.CAPTURED, thirdAttempt.captureStatus)
        assertNotNull(thirdAttempt.photoPath)
        val savedPhotos = securityRepo.observeIntruderPhotos().first()
        assertEquals(1, savedPhotos.size)
        assertTrue(savedPhotos.first().isReviewed)
        assertEquals(0, notifier.alarms.size)
        assertEquals(0, notifier.alerts.size)
    }

    @Test
    fun `failed auth attempt with enrolled owner face fires siren and saves photo when stranger is detected`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
            setIgnoreOwnerUnlocksEnabled(true)
            setAutoSirenOnFailedAuth(true)
            setFailedUnlockThreshold(2)
            addOwnerFaceTemplate(sampleTemplate("owner-1"))
        }
        val env = FakeCaptureEnvironment(tempFolder, keyguardLocked = true)
        val capturer = FakePhotoCapturer()
        val verifier = FakeOwnerFaceVerifier { _, _, _ ->
            OwnerVerificationOutcome.StrangerDetected(
                bestScore = 0.28f,
                facesDetected = 1,
                thresholdUsed = 0.65f,
            )
        }
        val notifier = RecordingAlertNotifier()
        val coordinator = UnlockMonitoringCoordinator(
            securityRepository = securityRepo,
            preferencesRepository = prefsRepo,
            environment = env,
            capturer = capturer,
            ownerFaceVerifier = verifier,
            alertNotifier = notifier,
        )

        val firstAttempt = coordinator.handleFailedAuthAttempt(
            timestampMillis = 20_000L,
            failedCount = 1,
            isCameraFgsEligible = true,
        )
        assertEquals(EventSeverity.HIGH, firstAttempt.severity)
        assertEquals(CaptureStatus.CAPTURED, firstAttempt.captureStatus)
        assertEquals("Failed Auth: Stranger Detected", firstAttempt.title)
        assertEquals(1, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(0, notifier.alarms.size)

        val secondAttempt = coordinator.handleFailedAuthAttempt(
            timestampMillis = 21_500L,
            failedCount = 2,
            isCameraFgsEligible = true,
        )
        assertEquals(EventSeverity.CRITICAL, secondAttempt.severity)
        assertEquals(CaptureStatus.CAPTURED, secondAttempt.captureStatus)
        assertEquals("Failed Auth: Stranger Detected", secondAttempt.title)
        assertEquals(2, securityRepo.observeIntruderPhotos().first().size)
        assertEquals(1, notifier.alarms.size)
        assertEquals(1, notifier.alerts.size)
    }
}

