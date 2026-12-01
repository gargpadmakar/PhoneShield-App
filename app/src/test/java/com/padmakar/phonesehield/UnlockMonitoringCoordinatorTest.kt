package com.padmakar.phonesehield

import com.padmakar.phonesehield.core.camera.UnlockCaptureAttemptResult
import com.padmakar.phonesehield.core.camera.UnlockCaptureEnvironment
import com.padmakar.phonesehield.core.camera.UnlockMonitoringCoordinator
import com.padmakar.phonesehield.core.camera.UnlockPhotoCapturer
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
    ) : UnlockCaptureEnvironment {
        val deletedPaths = mutableListOf<String>()
        private var counter = 0

        override fun getPermissionSnapshot(): PermissionReadinessSnapshot = currentSnapshot
        override fun isKeyguardLocked(): Boolean = keyguardLocked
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
        var invocations = 0

        override suspend fun captureFrontPhoto(outputFile: File): UnlockCaptureAttemptResult {
            invocations++
            return resultProvider(outputFile)
        }
    }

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
    fun `eligible unlock captures front photo, links event, and enforces cooldown`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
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

        // Within 30s cooldown window -> skipped without calling camera
        val cooledDownEvent = coordinator.handleDeviceUnlock(timestampMillis = 115_000L, isCameraFgsEligible = true)
        assertEquals(CaptureStatus.SKIPPED, cooledDownEvent.captureStatus)
        assertEquals(1, capturer.invocations)
        assertTrue(cooledDownEvent.captureFailureReason?.contains("cooldown", ignoreCase = true) == true)

        // After 30s cooldown expires -> captures second photo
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
    fun `unlock settles transient keyguard lock and captures front photo smoothly`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository().apply {
            setUnlockPhotoMonitoringEnabled(true)
            setIntruderCaptureConsent(true)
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
}
