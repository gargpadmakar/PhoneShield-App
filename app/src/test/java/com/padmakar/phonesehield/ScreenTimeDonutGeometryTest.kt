package com.padmakar.phonesehield

import androidx.compose.ui.geometry.Offset
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.ui.components.buildScreenTimeDonutSegments
import com.padmakar.phonesehield.ui.components.computeDonutArcGeometries
import com.padmakar.phonesehield.ui.components.findTappedDonutSegmentIndex
import com.padmakar.phonesehield.ui.components.formatWellbeingDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTimeDonutGeometryTest {

    @Test
    fun `formatWellbeingDuration formats hours and minutes cleanly`() {
        assertEquals("1 hr, 25 min", formatWellbeingDuration((85L * 60_000L)))
        assertEquals("2 hr", formatWellbeingDuration((120L * 60_000L)))
        assertEquals("25 min", formatWellbeingDuration((25L * 60_000L)))
        assertEquals("< 1 min", formatWellbeingDuration(15_000L))
        assertEquals("0 min", formatWellbeingDuration(0L))
    }

    @Test
    fun `buildScreenTimeDonutSegments keeps top 6 apps and groups remaining into Other`() {
        val apps = (1..8).map { idx ->
            AppUsageRecord(
                packageName = "com.app.$idx",
                appName = "App $idx",
                usageDurationMillis = (9 - idx) * 600_000L, // 80m, 70m, ... 10m
                lastTimeUsedMillis = 1_000L,
                bucketDateEpochDay = 20_000L,
                syncedAtMillis = 2_000L,
            )
        }
        val total = apps.sumOf { it.usageDurationMillis } // 360m
        val segments = buildScreenTimeDonutSegments(apps = apps, totalScreenTimeMillis = total, maxNamedSegments = 6)

        assertEquals(7, segments.size)
        assertEquals("App 1", segments.first().label)
        assertFalse(segments.first().isOther)
        assertTrue(segments.last().isOther)
        assertEquals("Other", segments.last().label)
        assertEquals(1_800_000L, segments.last().durationMillis) // 20m + 10m = 30m
    }

    @Test
    fun `computeDonutArcGeometries and tap hit testing resolve expected slices`() {
        val apps = listOf(
            AppUsageRecord(
                packageName = "com.whatsapp",
                appName = "WhatsApp",
                usageDurationMillis = 3_000_000L, // 50%
                lastTimeUsedMillis = 1L,
                bucketDateEpochDay = 1L,
                syncedAtMillis = 1L,
            ),
            AppUsageRecord(
                packageName = "com.gpay",
                appName = "GPay",
                usageDurationMillis = 1_500_000L, // 25%
                lastTimeUsedMillis = 1L,
                bucketDateEpochDay = 1L,
                syncedAtMillis = 1L,
            ),
            AppUsageRecord(
                packageName = "com.uber",
                appName = "Uber",
                usageDurationMillis = 1_500_000L, // 25%
                lastTimeUsedMillis = 1L,
                bucketDateEpochDay = 1L,
                syncedAtMillis = 1L,
            ),
        )
        val segments = buildScreenTimeDonutSegments(apps, 6_000_000L)
        val geoms = computeDonutArcGeometries(segments)

        assertEquals(3, geoms.size)
        assertEquals(0f, geoms[0].startFromTwelveDeg, 0.01f)
        assertTrue(geoms[0].sweepDeg > geoms[1].sweepDeg)

        val center = Offset(200f, 200f)
        // Right side (3 o'clock -> 90 deg from 12) should hit segment 0 (0..~177 deg)
        val hitRight = findTappedDonutSegmentIndex(
            tapOffset = Offset(300f, 200f),
            center = center,
            innerTapRadius = 60f,
            outerTapRadius = 140f,
            geometries = geoms,
        )
        assertEquals(0, hitRight)

        // Bottom-left (~7:30 -> ~225 deg from 12) should hit segment 1 (180..~268 deg)
        val hitBottomLeft = findTappedDonutSegmentIndex(
            tapOffset = Offset(130f, 270f),
            center = center,
            innerTapRadius = 60f,
            outerTapRadius = 140f,
            geometries = geoms,
        )
        assertEquals(1, hitBottomLeft)

        // Center tap clears selection (-1)
        val hitCenter = findTappedDonutSegmentIndex(
            tapOffset = Offset(205f, 195f),
            center = center,
            innerTapRadius = 60f,
            outerTapRadius = 140f,
            geometries = geoms,
        )
        assertEquals(-1, hitCenter)
    }

    @Test
    fun `usage events processor deduplicates internal activity switches, ignores systemui, and counts unlocks`() {
        val dayStart = 1_000_000L
        val events = listOf(
            // Unlock #1 -> open WhatsApp (2 internal activities back-to-back within 2s = 1 open, coalesced session)
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "com.android.systemui",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_KEYGUARD_HIDDEN,
                timeStamp = dayStart + 1_000L,
            ),
            // Duplicate debounced keyguard_hidden within 1s -> should NOT double-count unlock
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "com.android.systemui",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_KEYGUARD_HIDDEN,
                timeStamp = dayStart + 1_800L,
            ),
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "com.android.systemui",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_ACTIVITY_RESUMED,
                timeStamp = dayStart + 1_900L,
            ),
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "com.whatsapp",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_ACTIVITY_RESUMED,
                timeStamp = dayStart + 2_000L,
            ),
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "com.whatsapp",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_ACTIVITY_PAUSED,
                timeStamp = dayStart + 12_000L,
            ),
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "com.whatsapp",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_ACTIVITY_RESUMED,
                timeStamp = dayStart + 13_500L,
            ),
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "com.whatsapp",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_ACTIVITY_PAUSED,
                timeStamp = dayStart + 25_500L,
            ),
            // Unlock #2 after screen off -> reopens WhatsApp (genuine 2nd open)
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "android",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_SCREEN_NON_INTERACTIVE,
                timeStamp = dayStart + 30_000L,
            ),
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "com.android.systemui",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_KEYGUARD_HIDDEN,
                timeStamp = dayStart + 60_000L,
            ),
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "com.whatsapp",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_ACTIVITY_RESUMED,
                timeStamp = dayStart + 61_000L,
            ),
            com.padmakar.phonesehield.core.usage.RawUsageEvent(
                packageName = "com.whatsapp",
                eventType = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.EVENT_ACTIVITY_PAUSED,
                timeStamp = dayStart + 71_000L,
            ),
        )

        val processed = com.padmakar.phonesehield.core.usage.UsageEventsProcessor.processEvents(
            events = events,
            startMillis = dayStart,
            endMillis = dayStart + 120_000L,
            bucketEpochDay = 20_000L,
            isToday = false,
            resolveAppLabel = { pkg -> if (pkg == "com.whatsapp") "WhatsApp" else pkg },
        )

        assertEquals(2, processed.unlockCount)
        assertFalse(processed.totalsByPackage.containsKey("com.android.systemui"))
        assertEquals(2, processed.launchCountsByPackage["com.whatsapp"])
        assertEquals(2, processed.sessions.size) // coalesced 10s+12s session + 2nd unlock 10s session
        assertEquals(32_000L, processed.totalsByPackage["com.whatsapp"]?.first)
    }
}
