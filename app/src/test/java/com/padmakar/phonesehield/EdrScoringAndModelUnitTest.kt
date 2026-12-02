package com.padmakar.phonesehield

import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.ThreatSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdrScoringAndModelUnitTest {

    @Test
    fun `edr detection is suspicious only on high or critical severity while response action is clean`() {
        val highEdr = SecurityEvent(
            title = "EDR Alert: USB Debugging Active",
            description = "ADB active",
            eventType = EventType.EDR_DETECTION,
            detectionMethod = DetectionMethod.DETECTED,
            severity = EventSeverity.HIGH,
            sourceModule = "EndpointEdrScanner",
            timestampMillis = 1_000L,
        )
        val infoEdr = SecurityEvent(
            title = "EDR Telemetry Note",
            description = "Informational check",
            eventType = EventType.EDR_DETECTION,
            detectionMethod = DetectionMethod.DETECTED,
            severity = EventSeverity.INFO,
            sourceModule = "EndpointEdrScanner",
            timestampMillis = 2_000L,
        )
        val responseAction = SecurityEvent(
            title = "EDR Allowlisted App",
            description = "User marked app trusted",
            eventType = EventType.RESPONSE_ACTION,
            detectionMethod = DetectionMethod.DETECTED,
            severity = EventSeverity.INFO,
            sourceModule = "EdrResponsePlaybook",
            timestampMillis = 3_000L,
        )

        assertTrue(highEdr.isSuspicious)
        assertFalse(infoEdr.isSuspicious)
        assertFalse(responseAction.isSuspicious)
    }

    @Test
    fun `threat severity weights order critical above high medium low and info`() {
        val sorted = listOf(
            ThreatSeverity.INFO,
            ThreatSeverity.MEDIUM,
            ThreatSeverity.CRITICAL,
            ThreatSeverity.LOW,
            ThreatSeverity.HIGH,
        ).sortedByDescending { it.weight }

        assertEquals(
            listOf(
                ThreatSeverity.CRITICAL,
                ThreatSeverity.HIGH,
                ThreatSeverity.MEDIUM,
                ThreatSeverity.LOW,
                ThreatSeverity.INFO,
            ),
            sorted,
        )
    }
}
