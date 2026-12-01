package com.padmakar.phonesehield

import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.receiver.EventDeduplicator
import com.padmakar.phonesehield.ui.components.formatMonitoringDuration
import com.padmakar.phonesehield.ui.components.formatUsageDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventMonitoringUnitTest {

    @Test
    fun `deduplicator suppresses duplicate identical events within debounce window`() {
        val deduplicator = EventDeduplicator(debounceWindowMillis = 800L)

        assertTrue(deduplicator.shouldRecord(EventType.SCREEN_ON, 1_000L))
        assertFalse(deduplicator.shouldRecord(EventType.SCREEN_ON, 1_400L))
        assertFalse(deduplicator.shouldRecord(EventType.SCREEN_ON, 1_800L))
        assertTrue(deduplicator.shouldRecord(EventType.SCREEN_ON, 1_801L))
    }

    @Test
    fun `deduplicator suppresses duplicate unlock even when screen events interleave`() {
        val deduplicator = EventDeduplicator(debounceWindowMillis = 1_200L)

        assertTrue(deduplicator.shouldRecord(EventType.DEVICE_UNLOCK, 1_000L))
        assertTrue(deduplicator.shouldRecord(EventType.SCREEN_ON, 1_200L))
        assertFalse(deduplicator.shouldRecord(EventType.DEVICE_UNLOCK, 1_500L))
        assertTrue(deduplicator.shouldRecord(EventType.DEVICE_UNLOCK, 2_250L))
    }

    @Test
    fun `deduplicator allows different event types immediately`() {
        val deduplicator = EventDeduplicator(debounceWindowMillis = 800L)

        assertTrue(deduplicator.shouldRecord(EventType.SCREEN_ON, 1_000L))
        assertTrue(deduplicator.shouldRecord(EventType.DEVICE_UNLOCK, 1_050L))
        assertTrue(deduplicator.shouldRecord(EventType.SCREEN_OFF, 1_100L))
    }

    @Test
    fun `suspicious classification accurately distinguishes auth failures and captures`() {
        val failedAuth = SecurityEvent(
            title = "Failed Auth",
            description = "Callback",
            eventType = EventType.FAILED_AUTH,
            detectionMethod = DetectionMethod.DETECTED,
            severity = EventSeverity.HIGH,
            sourceModule = "DeviceAdminReceiver",
            timestampMillis = 100L,
        )
        val intruderPhoto = SecurityEvent(
            title = "Photo",
            description = "Captured",
            eventType = EventType.INTRUDER_CAPTURE,
            detectionMethod = DetectionMethod.DETECTED,
            severity = EventSeverity.HIGH,
            sourceModule = "CameraX",
            timestampMillis = 200L,
        )
        val unlock = SecurityEvent(
            title = "Unlock",
            description = "Unlocked",
            eventType = EventType.DEVICE_UNLOCK,
            detectionMethod = DetectionMethod.DETECTED,
            severity = EventSeverity.INFO,
            sourceModule = "ScreenAndUnlockReceiver",
            timestampMillis = 300L,
        )

        assertTrue(failedAuth.isSuspicious)
        assertTrue(intruderPhoto.isSuspicious)
        assertFalse(unlock.isSuspicious)
    }

    @Test
    fun `duration formatters render monitoring and app usage strings accurately`() {
        assertEquals("00:00:00", formatMonitoringDuration(0L))
        assertEquals("01:02:05", formatMonitoringDuration(3_725_000L))
        assertEquals("1h 15m", formatUsageDuration(4_500_000L))
        assertEquals("5m", formatUsageDuration(300_000L))
        assertEquals("<1m", formatUsageDuration(15_000L))
        assertEquals("0m", formatUsageDuration(0L))
    }
}
