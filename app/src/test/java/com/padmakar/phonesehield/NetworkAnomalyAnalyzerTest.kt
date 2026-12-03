package com.padmakar.phonesehield

import com.padmakar.phonesehield.core.network.NetworkAnomalyAnalyzer
import com.padmakar.phonesehield.core.network.RawAppNetworkObservation
import com.padmakar.phonesehield.domain.model.AppExecutionState
import com.padmakar.phonesehield.domain.model.AppNetworkBaseline
import com.padmakar.phonesehield.domain.model.BaselinePhase
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.TrafficDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkAnomalyAnalyzerTest {

    private val analyzer = NetworkAnomalyAnalyzer()

    private fun obs(
        packageName: String = "com.example.chat",
        appName: String = "ChatApp",
        dayEpoch: Long,
        windowEndMillis: Long,
        foregroundTxBytes: Long = 0L,
        backgroundTxBytes: Long = 0L,
        killedStateTxBytes: Long = 0L,
        foregroundRxBytes: Long = 0L,
        backgroundRxBytes: Long = 0L,
        killedStateRxBytes: Long = 0L,
        isDormantOrKilled: Boolean = false,
        localHourOfDay: Int = 14,
    ) = RawAppNetworkObservation(
        packageName = packageName,
        appName = appName,
        uid = 10123,
        isSystemApp = false,
        windowStartMillis = windowEndMillis - 3_600_000L,
        windowEndMillis = windowEndMillis,
        foregroundTxBytes = foregroundTxBytes,
        backgroundTxBytes = backgroundTxBytes,
        killedStateTxBytes = killedStateTxBytes,
        totalRxBytes = foregroundRxBytes + backgroundRxBytes + killedStateRxBytes,
        wifiTxBytes = foregroundTxBytes + backgroundTxBytes + killedStateTxBytes,
        mobileTxBytes = 0L,
        foregroundRxBytes = foregroundRxBytes,
        backgroundRxBytes = backgroundRxBytes,
        killedStateRxBytes = killedStateRxBytes,
        wifiRxBytes = foregroundRxBytes + backgroundRxBytes + killedStateRxBytes,
        mobileRxBytes = 0L,
        isDormantOrKilled = isDormantOrKilled,
        localHourOfDay = localHourOfDay,
        dayEpoch = dayEpoch,
    )

    @Test
    fun `learns baseline over 3 distinct days and 6 samples before entering active guard`() {
        var baselines = emptyMap<String, AppNetworkBaseline>()
        val baseTime = 1_700_000_000_000L

        // 2 samples on Day 1, 2 on Day 2, 2 on Day 3
        val schedule = listOf(
            20_001L to baseTime + 1_000_000L,
            20_001L to baseTime + 5_000_000L,
            20_002L to baseTime + 90_000_000L,
            20_002L to baseTime + 95_000_000L,
            20_003L to baseTime + 180_000_000L,
            20_003L to baseTime + 185_000_000L,
        )

        schedule.forEachIndexed { idx, (day, ts) ->
            val result = analyzer.analyzeSweep(
                observations = listOf(
                    obs(
                        dayEpoch = day,
                        windowEndMillis = ts,
                        backgroundTxBytes = 12_000L + (idx * 500L),
                        killedStateTxBytes = 0L,
                        isDormantOrKilled = true,
                    )
                ),
                existingBaselines = baselines,
                latestAnomalyTimestamps = emptyMap(),
                trustedPackages = emptySet(),
                nowMillis = ts,
            )
            assertTrue(result.detectedAnomalies.isEmpty())
            baselines = baselines + result.updatedBaselines.associateBy { it.packageName }
            val current = baselines.getValue("com.example.chat")
            if (idx < 5) {
                assertFalse(current.isBaselineReady)
                assertEquals(BaselinePhase.CALIBRATING, current.phase)
            } else {
                assertTrue(current.isBaselineReady)
                assertEquals(BaselinePhase.ACTIVE_GUARD, current.phase)
                assertEquals(3, current.distinctDaysCount)
                assertEquals(6, current.sampleCount)
            }
        }
    }

    @Test
    fun `flags unusual killed-state upload after baseline ready without poisoning clean baseline`() {
        var baselines = emptyMap<String, AppNetworkBaseline>()
        val baseTime = 1_700_000_000_000L

        // Train 3 days / 6 clean samples where app transmits 0 B while killed
        for (i in 0 until 6) {
            val day = 20_001L + (i / 2)
            val ts = baseTime + (i + 1) * 45_000_000L
            val res = analyzer.analyzeSweep(
                observations = listOf(
                    obs(
                        packageName = "com.example.notes",
                        appName = "OfflineNotes",
                        dayEpoch = day,
                        windowEndMillis = ts,
                        killedStateTxBytes = 0L,
                        isDormantOrKilled = true,
                    )
                ),
                existingBaselines = baselines,
                latestAnomalyTimestamps = emptyMap(),
                trustedPackages = emptySet(),
                nowMillis = ts,
            )
            baselines = baselines + res.updatedBaselines.associateBy { it.packageName }
        }

        val matureBaseline = baselines.getValue("com.example.notes")
        assertTrue(matureBaseline.isBaselineReady)
        assertEquals(0.0, matureBaseline.meanKilledTxBytes, 0.01)

        // Day 4: sudden 3 MB killed-state upload at 2 AM!
        val spikeTime = baseTime + 320_000_000L
        val spikeResult = analyzer.analyzeSweep(
            observations = listOf(
                obs(
                    packageName = "com.example.notes",
                    appName = "OfflineNotes",
                    dayEpoch = 20_004L,
                    windowEndMillis = spikeTime,
                    killedStateTxBytes = 3L * 1024L * 1024L,
                    isDormantOrKilled = true,
                    localHourOfDay = 2,
                )
            ),
            existingBaselines = baselines,
            latestAnomalyTimestamps = emptyMap(),
            trustedPackages = emptySet(),
            nowMillis = spikeTime,
        )

        assertEquals(1, spikeResult.detectedAnomalies.size)
        val anomaly = spikeResult.detectedAnomalies.single()
        assertEquals(AppExecutionState.KILLED, anomaly.stateAtTransmission)
        assertEquals(EventSeverity.CRITICAL, anomaly.severity)
        assertEquals(3L * 1024L * 1024L, anomaly.observedTxBytes)

        // Clean baseline must NOT fold the anomalous 3 MB spike into mean/max!
        val afterSpikeBaseline = spikeResult.updatedBaselines.single()
        assertEquals(0.0, afterSpikeBaseline.meanKilledTxBytes, 0.01)
        assertEquals(0L, afterSpikeBaseline.maxKilledTxBytes)
        assertEquals(6, afterSpikeBaseline.sampleCount)
        assertEquals(3L * 1024L * 1024L, afterSpikeBaseline.lastKilledTxBytes)
    }

    @Test
    fun `flags unusual background upload spike and respects allowlisted apps`() {
        var baselines = emptyMap<String, AppNetworkBaseline>()
        val baseTime = 1_700_000_000_000L

        for (i in 0 until 6) {
            val day = 20_010L + (i / 2)
            val ts = baseTime + (i + 1) * 45_000_000L
            val res = analyzer.analyzeSweep(
                observations = listOf(
                    obs(
                        packageName = "com.example.sync",
                        appName = "SyncTool",
                        dayEpoch = day,
                        windowEndMillis = ts,
                        backgroundTxBytes = 80_000L,
                        isDormantOrKilled = false,
                    )
                ),
                existingBaselines = baselines,
                latestAnomalyTimestamps = emptyMap(),
                trustedPackages = emptySet(),
                nowMillis = ts,
            )
            baselines = baselines + res.updatedBaselines.associateBy { it.packageName }
        }

        val spikeTs = baseTime + 350_000_000L
        val spikeRes = analyzer.analyzeSweep(
            observations = listOf(
                obs(
                    packageName = "com.example.sync",
                    appName = "SyncTool",
                    dayEpoch = 20_013L,
                    windowEndMillis = spikeTs,
                    backgroundTxBytes = 8L * 1024L * 1024L,
                    isDormantOrKilled = false,
                    localHourOfDay = 15,
                )
            ),
            existingBaselines = baselines,
            latestAnomalyTimestamps = emptyMap(),
            trustedPackages = emptySet(),
            nowMillis = spikeTs,
        )
        assertEquals(1, spikeRes.detectedAnomalies.size)
        assertEquals(AppExecutionState.BACKGROUND, spikeRes.detectedAnomalies.single().stateAtTransmission)
        assertEquals(EventSeverity.HIGH, spikeRes.detectedAnomalies.single().severity)

        // Allowlisted package must suppress anomaly alerts while still capturing sample
        val allowlistedRes = analyzer.analyzeSweep(
            observations = listOf(
                obs(
                    packageName = "com.example.sync",
                    appName = "SyncTool",
                    dayEpoch = 20_014L,
                    windowEndMillis = spikeTs + 10_000_000L,
                    backgroundTxBytes = 8L * 1024L * 1024L,
                    isDormantOrKilled = false,
                )
            ),
            existingBaselines = baselines,
            latestAnomalyTimestamps = emptyMap(),
            trustedPackages = setOf("com.example.sync"),
            nowMillis = spikeTs + 10_000_000L,
        )
        assertTrue(allowlistedRes.detectedAnomalies.isEmpty())
        assertEquals(1, allowlistedRes.recordedSamples.size)
        assertTrue(allowlistedRes.updatedBaselines.single().isAllowlisted)
    }

    @Test
    fun `skips duplicate overlapping windows already processed`() {
        val ts = 1_700_005_000_000L
        val first = analyzer.analyzeSweep(
            observations = listOf(
                obs(dayEpoch = 20_001L, windowEndMillis = ts, backgroundTxBytes = 5_000L)
            ),
            existingBaselines = emptyMap(),
            latestAnomalyTimestamps = emptyMap(),
            trustedPackages = emptySet(),
            nowMillis = ts,
        )
        val baselines = first.updatedBaselines.associateBy { it.packageName }

        val duplicate = analyzer.analyzeSweep(
            observations = listOf(
                obs(dayEpoch = 20_001L, windowEndMillis = ts, backgroundTxBytes = 5_000L)
            ),
            existingBaselines = baselines,
            latestAnomalyTimestamps = emptyMap(),
            trustedPackages = emptySet(),
            nowMillis = ts,
        )
        assertTrue(duplicate.updatedBaselines.isEmpty())
        assertTrue(duplicate.recordedSamples.isEmpty())
    }

    @Test
    fun `flags killed-state inbound rx download spike and bidirectional spikes without poisoning rx baseline`() {
        var baselines = emptyMap<String, AppNetworkBaseline>()
        val baseTime = 1_700_000_000_000L

        // Train 3 days / 6 samples with 0 B killed RX and 20 KB background RX
        for (i in 0 until 6) {
            val day = 20_020L + (i / 2)
            val ts = baseTime + (i + 1) * 45_000_000L
            val res = analyzer.analyzeSweep(
                observations = listOf(
                    obs(
                        packageName = "com.example.updater",
                        appName = "SilentDownloader",
                        dayEpoch = day,
                        windowEndMillis = ts,
                        backgroundRxBytes = 20_000L,
                        killedStateRxBytes = 0L,
                        isDormantOrKilled = true,
                    )
                ),
                existingBaselines = baselines,
                latestAnomalyTimestamps = emptyMap(),
                trustedPackages = emptySet(),
                nowMillis = ts,
            )
            baselines = baselines + res.updatedBaselines.associateBy { it.packageName }
        }

        val mature = baselines.getValue("com.example.updater")
        assertTrue(mature.isBaselineReady)
        assertEquals(0.0, mature.meanKilledRxBytes, 0.01)

        // Sudden 4 MB killed-state INBOUND payload (e.g. silent APK/payload download while killed)
        val rxSpikeTs = baseTime + 320_000_000L
        val rxSpikeRes = analyzer.analyzeSweep(
            observations = listOf(
                obs(
                    packageName = "com.example.updater",
                    appName = "SilentDownloader",
                    dayEpoch = 20_023L,
                    windowEndMillis = rxSpikeTs,
                    killedStateRxBytes = 4L * 1024L * 1024L,
                    isDormantOrKilled = true,
                    localHourOfDay = 3,
                )
            ),
            existingBaselines = baselines,
            latestAnomalyTimestamps = emptyMap(),
            trustedPackages = emptySet(),
            nowMillis = rxSpikeTs,
        )
        assertEquals(1, rxSpikeRes.detectedAnomalies.size)
        val rxAnomaly = rxSpikeRes.detectedAnomalies.single()
        assertEquals(TrafficDirection.INBOUND, rxAnomaly.direction)
        assertEquals(AppExecutionState.KILLED, rxAnomaly.stateAtTransmission)
        assertEquals(EventSeverity.CRITICAL, rxAnomaly.severity)
        assertEquals(4L * 1024L * 1024L, rxAnomaly.observedRxBytes)

        // Baseline must stay unpoisoned
        val afterRxSpike = rxSpikeRes.updatedBaselines.single()
        assertEquals(0.0, afterRxSpike.meanKilledRxBytes, 0.01)
        assertEquals(0L, afterRxSpike.maxKilledRxBytes)
        assertEquals(4L * 1024L * 1024L, afterRxSpike.lastKilledRxBytes)

        // Bidirectional spike (both killed TX and killed RX)
        val bothTs = rxSpikeTs + 10_000_000L
        val bothRes = analyzer.analyzeSweep(
            observations = listOf(
                obs(
                    packageName = "com.example.updater",
                    appName = "SilentDownloader",
                    dayEpoch = 20_024L,
                    windowEndMillis = bothTs,
                    killedStateTxBytes = 2L * 1024L * 1024L,
                    killedStateRxBytes = 3L * 1024L * 1024L,
                    isDormantOrKilled = true,
                )
            ),
            existingBaselines = baselines,
            latestAnomalyTimestamps = emptyMap(),
            trustedPackages = emptySet(),
            nowMillis = bothTs,
        )
        assertEquals(1, bothRes.detectedAnomalies.size)
        assertEquals(TrafficDirection.COMBINED, bothRes.detectedAnomalies.single().direction)
    }
}
