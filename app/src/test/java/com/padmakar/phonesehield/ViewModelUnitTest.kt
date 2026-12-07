package com.padmakar.phonesehield

import com.padmakar.phonesehield.domain.model.AppNetworkBaseline
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.EdrFinding
import com.padmakar.phonesehield.domain.model.EdrFindingCategory
import com.padmakar.phonesehield.domain.model.EdrSweepReport
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.InstalledAppRiskItem
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.ReportPeriod
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SecurityReportSnapshot
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.model.SortOrder
import com.padmakar.phonesehield.domain.model.ThemeMode
import com.padmakar.phonesehield.domain.model.ThreatSeverity
import com.padmakar.phonesehield.domain.usecase.ObserveActivityHistoryUseCase
import com.padmakar.phonesehield.domain.usecase.ReportsOverview
import com.padmakar.phonesehield.ui.screens.edr.AppRiskFilter
import com.padmakar.phonesehield.ui.screens.edr.DataGuardFilter
import com.padmakar.phonesehield.ui.screens.edr.EdrUiState
import com.padmakar.phonesehield.ui.screens.edr.EdrViewModel
import com.padmakar.phonesehield.ui.screens.gallery.GalleryRecordFilter
import com.padmakar.phonesehield.ui.screens.gallery.IntruderGalleryUiState
import com.padmakar.phonesehield.ui.screens.gallery.IntruderGalleryViewModel
import com.padmakar.phonesehield.ui.screens.gallery.UnlockGalleryItem
import com.padmakar.phonesehield.ui.screens.history.ActivityHistoryViewModel
import com.padmakar.phonesehield.ui.screens.reports.ReportsUiState
import com.padmakar.phonesehield.ui.screens.reports.ReportsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelUnitTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `activity history viewmodel filters, sorts, and opens event details`() = runTest {
        val repo = FakeSecurityRepository()
        val now = System.currentTimeMillis()
        val id1 = repo.recordSecurityEvent(
            SecurityEvent(
                title = "Screen ON",
                description = "First",
                eventType = EventType.SCREEN_ON,
                severity = EventSeverity.INFO,
                sourceModule = "Receiver",
                timestampMillis = now - 5_000L,
            )
        )
        val id2 = repo.recordSecurityEvent(
            SecurityEvent(
                title = "Failed Auth",
                description = "Wrong password",
                eventType = EventType.FAILED_AUTH,
                severity = EventSeverity.HIGH,
                sourceModule = "DeviceAdminReceiver",
                timestampMillis = now - 1_000L,
            )
        )

        val viewModel = ActivityHistoryViewModel(
            observeActivityHistory = ObserveActivityHistoryUseCase(repo),
            securityRepository = repo,
        )

        val job = launch { viewModel.uiState.collect { } }
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.events.size)
        assertEquals(id2, viewModel.uiState.value.events.first().id)

        viewModel.toggleSortOrder()
        advanceUntilIdle()
        assertEquals(SortOrder.OLDEST_FIRST, viewModel.uiState.value.sortOrder)
        assertEquals(id1, viewModel.uiState.value.events.first().id)

        viewModel.selectEventType(EventType.FAILED_AUTH)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.events.size)

        val csv = viewModel.buildCsvExportText()
        assert(csv.contains("id,timestamp_utc,event_type,severity,detection_method"))
        assert(csv.contains("FAILED_AUTH"))
        assert(csv.contains("\"Failed Auth\""))

        viewModel.openEventDetails(id2)
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.selectedEvent)

        viewModel.closeEventDetails()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.selectedEvent)

        job.cancel()
    }

    @Test
    fun `preferences repository persists theme, unlock capture, cooldown, threshold, retention, and reset`() = runTest {
        val prefsRepo = FakePreferencesRepository()
        prefsRepo.setThemeMode(ThemeMode.LIGHT)
        prefsRepo.setFailedUnlockThreshold(5)
        prefsRepo.setReportRetentionDays(90)
        prefsRepo.setBiometricLockEnabled(true)
        prefsRepo.setUnlockPhotoMonitoringEnabled(true)
        prefsRepo.setCaptureCooldownSeconds(180)
        prefsRepo.setChargerUnplugAlertEnabled(true)
        prefsRepo.setIgnoreStationaryPowerOffEnabled(false)
        prefsRepo.setAutoSirenOnFailedAuth(true)
        prefsRepo.setAutoSirenOnStrangerDetected(false)
        prefsRepo.setPackageTrusted("com.example.sideload", true)
        prefsRepo.setOwnerMatchThresholdPercent(80)
        prefsRepo.setMultiFacePolicy(com.padmakar.phonesehield.core.camera.MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER)
        prefsRepo.setAntiTamperOnCoverOrFlipEnabled(false)
        prefsRepo.setStrictOwnerFaceRequiredEnabled(true)
        prefsRepo.setHasCompletedWalkthrough(true)
        prefsRepo.setPermissionMonitorState("{\"com.demo\":[\"LOCATION\"]}", "CAPABLE|false|com.demo")

        val updated = prefsRepo.observePreferences().first()
        assertEquals(ThemeMode.LIGHT, updated.themeMode)
        assertEquals(5, updated.failedUnlockThreshold)
        assertEquals(90, updated.reportRetentionDays)
        assertEquals(true, updated.biometricLockEnabled)
        assertEquals(true, updated.unlockPhotoMonitoringEnabled)
        assertEquals(180, updated.captureCooldownSeconds)
        assertEquals(true, updated.chargerUnplugAlertEnabled)
        assertEquals(false, updated.ignoreStationaryPowerOffEnabled)
        assertEquals(true, updated.autoSirenOnFailedAuth)
        assertEquals(false, updated.autoSirenOnStrangerDetected)
        assertEquals(setOf("com.example.sideload"), updated.trustedPackages)
        assertEquals(80, updated.ownerMatchThresholdPercent)
        assertEquals(com.padmakar.phonesehield.core.camera.MultiFacePolicy.STRICT_ALL_MUST_BE_OWNER, updated.multiFacePolicy)
        assertEquals(false, updated.antiTamperOnCoverOrFlipEnabled)
        assertEquals(true, updated.strictOwnerFaceRequiredEnabled)
        assertEquals(true, updated.hasCompletedWalkthrough)
        assertEquals("{\"com.demo\":[\"LOCATION\"]}", updated.permissionGrantSnapshotJson)
        assertEquals("CAPABLE|false|com.demo", updated.lastSpoofingAlertSignature)

        prefsRepo.resetAllPreferences()
        val reset = prefsRepo.observePreferences().first()
        assertEquals(ThemeMode.DARK, reset.themeMode)
        assertEquals(3, reset.failedUnlockThreshold)
        assertEquals(30, reset.reportRetentionDays)
        assertEquals(false, reset.biometricLockEnabled)
        assertEquals(false, reset.unlockPhotoMonitoringEnabled)
        assertEquals(30, reset.captureCooldownSeconds)
        assertEquals(false, reset.chargerUnplugAlertEnabled)
        assertEquals(true, reset.ignoreStationaryPowerOffEnabled)
        assertEquals(false, reset.autoSirenOnFailedAuth)
        assertEquals(true, reset.autoSirenOnStrangerDetected)
        assertEquals(emptySet<String>(), reset.trustedPackages)
        assertEquals(65, reset.ownerMatchThresholdPercent)
        assertEquals(com.padmakar.phonesehield.core.camera.MultiFacePolicy.OWNER_PRESENT_WINS, reset.multiFacePolicy)
        assertEquals(true, reset.antiTamperOnCoverOrFlipEnabled)
        assertEquals(false, reset.strictOwnerFaceRequiredEnabled)
        assertEquals(false, reset.hasCompletedWalkthrough)
        assertEquals("", reset.permissionGrantSnapshotJson)
        assertEquals("", reset.lastSpoofingAlertSignature)
    }

    @Test
    fun `main viewmodel enforces biometric lock gate when enabled and unlocks on authentication`() = runTest {
        val prefsRepo = FakePreferencesRepository()
        val securityRepo = FakeSecurityRepository()
        val mainViewModel = com.padmakar.phonesehield.ui.navigation.MainViewModel(
            preferencesRepository = prefsRepo,
            securityRepository = securityRepo,
        )

        val job = launch { mainViewModel.shellState.collect { } }
        advanceUntilIdle()

        assertEquals(true, mainViewModel.shellState.value.isBiometricUnlocked)
        assertEquals(true, mainViewModel.shellState.value.isPreferencesLoaded)
        assertEquals(false, mainViewModel.shellState.value.preferences.hasCompletedWalkthrough)

        mainViewModel.setWalkthroughCompleted(true)
        advanceUntilIdle()
        assertEquals(true, mainViewModel.shellState.value.preferences.hasCompletedWalkthrough)

        prefsRepo.setBiometricLockEnabled(true)
        advanceUntilIdle()
        assertEquals(false, mainViewModel.shellState.value.isBiometricUnlocked)

        mainViewModel.onBiometricAuthenticated()
        advanceUntilIdle()
        assertEquals(true, mainViewModel.shellState.value.isBiometricUnlocked)

        mainViewModel.onAppBackgroundedIfLocked()
        advanceUntilIdle()
        assertEquals(false, mainViewModel.shellState.value.isBiometricUnlocked)

        job.cancel()
    }

    @Test
    fun `activity history viewmodel paginates events by 25, resets on filter, and clears unacknowledged alerts`() = runTest {
        val repo = FakeSecurityRepository()
        val now = System.currentTimeMillis()
        repeat(30) { index ->
            repo.recordSecurityEvent(
                SecurityEvent(
                    title = if (index % 2 == 0) "Failed Auth #$index" else "Unlock #$index",
                    description = "Event $index",
                    eventType = if (index % 2 == 0) EventType.FAILED_AUTH else EventType.DEVICE_UNLOCK,
                    severity = if (index % 2 == 0) EventSeverity.HIGH else EventSeverity.INFO,
                    sourceModule = "Test",
                    timestampMillis = now + index * 1_000L,
                )
            )
        }

        val viewModel = ActivityHistoryViewModel(
            observeActivityHistory = ObserveActivityHistoryUseCase(repo),
            securityRepository = repo,
        )

        val job = launch { viewModel.uiState.collect { } }
        advanceUntilIdle()

        val initialState = viewModel.uiState.value
        assertEquals(25, initialState.events.size)
        assertEquals(30, initialState.totalMatchingCount)
        assertEquals(true, initialState.hasMore)
        assertEquals(15, initialState.unacknowledgedAlertsCount)

        viewModel.loadMoreEvents()
        advanceUntilIdle()

        val afterLoadMore = viewModel.uiState.value
        assertEquals(30, afterLoadMore.events.size)
        assertEquals(30, afterLoadMore.totalMatchingCount)
        assertEquals(false, afterLoadMore.hasMore)

        viewModel.selectEventType(EventType.FAILED_AUTH)
        advanceUntilIdle()
        val filteredState = viewModel.uiState.value
        assertEquals(15, filteredState.events.size)
        assertEquals(15, filteredState.totalMatchingCount)
        assertEquals(false, filteredState.hasMore)

        viewModel.acknowledgeAllSuspicious()
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.unacknowledgedAlertsCount)

        job.cancel()
    }

    @Test
    fun `intruder gallery ui state paginates unlock items by 12 and filters cleanly`() {
        val items = (1..16).map { index ->
            val captured = index <= 14
            val photo = if (captured) {
                IntruderPhoto(
                    id = index.toLong(),
                    eventId = index.toLong(),
                    filePath = "/vault/photo_$index.jpg",
                    triggerReason = "Unlock #$index",
                    failedAttemptsCount = 0,
                    capturedWithConsent = true,
                    timestampMillis = index * 1_000L,
                )
            } else {
                null
            }
            UnlockGalleryItem(
                event = SecurityEvent(
                    id = index.toLong(),
                    title = "Unlock #$index",
                    description = "Event $index",
                    eventType = if (captured) EventType.INTRUDER_CAPTURE else EventType.DEVICE_UNLOCK,
                    severity = EventSeverity.INFO,
                    sourceModule = "Test",
                    timestampMillis = index * 1_000L,
                    relatedPhotoId = photo?.id,
                    captureStatus = if (captured) CaptureStatus.CAPTURED else CaptureStatus.PHOTO_UNAVAILABLE,
                    photoPath = photo?.filePath,
                ),
                linkedPhoto = photo,
            )
        }

        val page1 = IntruderGalleryUiState(
            unlockItems = items,
            selectedFilter = GalleryRecordFilter.ALL,
            pageLimit = IntruderGalleryViewModel.PAGE_SIZE,
        )
        assertEquals(12, page1.pagedItems.size)
        assertEquals(16, page1.totalFilteredCount)
        assertEquals(true, page1.hasMore)

        val page2 = page1.copy(pageLimit = IntruderGalleryViewModel.PAGE_SIZE * 2)
        assertEquals(16, page2.pagedItems.size)
        assertEquals(false, page2.hasMore)

        val unavailableOnly = page1.copy(selectedFilter = GalleryRecordFilter.UNAVAILABLE)
        assertEquals(2, unavailableOnly.pagedItems.size)
        assertEquals(2, unavailableOnly.totalFilteredCount)
        assertEquals(false, unavailableOnly.hasMore)
    }

    @Test
    fun `edr and reports ui states paginate findings, app risk audit, usage, and snapshots`() {
        val findings = (1..14).map { idx ->
            EdrFinding(
                id = "f_$idx",
                title = "Finding $idx",
                detail = "Detail",
                category = EdrFindingCategory.INTEGRITY,
                severity = ThreatSeverity.MEDIUM,
                isActiveThreat = true,
                recommendation = "Fix",
            )
        }
        val apps = (1..25).map { idx ->
            InstalledAppRiskItem(
                packageName = "com.app.$idx",
                appName = "App $idx",
                versionName = "1.0",
                installerLabel = "Unknown",
                isSideloaded = idx % 2 == 0,
                isDebuggable = false,
                isSystemApp = false,
                isTrusted = false,
                riskScore = 40,
                severity = ThreatSeverity.MEDIUM,
                riskyPermissions = emptyList(),
                riskReasons = listOf("Sideloaded"),
            )
        }
        val edrState = EdrUiState(
            isScanning = false,
            report = EdrSweepReport(findings = findings, appRisks = apps, totalScannedApps = 25),
            appRiskFilter = AppRiskFilter.FLAGGED,
            findingsLimit = EdrViewModel.FINDINGS_PAGE_SIZE,
            appsLimit = EdrViewModel.APPS_PAGE_SIZE,
        )
        assertEquals(10, edrState.pagedFindings.size)
        assertEquals(true, edrState.hasMoreFindings)
        assertEquals(20, edrState.pagedApps.size)
        assertEquals(true, edrState.hasMoreApps)
        assertEquals(25, edrState.copy(appsLimit = 40).pagedApps.size)
        assertEquals(false, edrState.copy(appsLimit = 40).hasMoreApps)

        val usage = (1..15).map { idx ->
            AppUsageRecord(
                packageName = "com.usage.$idx",
                appName = "Usage $idx",
                usageDurationMillis = 60_000L * idx,
                lastTimeUsedMillis = 1_000L,
                bucketDateEpochDay = 20_000L,
                syncedAtMillis = 1_000L,
            )
        }
        val snapshots = (1..13).map { idx ->
            SecurityReportSnapshot(
                id = idx.toLong(),
                title = "Snapshot $idx",
                totalEventsCount = idx,
                suspiciousEventsCount = 0,
                intruderCapturesCount = 0,
                postureLabel = "Baseline Clean",
                generatedAtMillis = idx * 1_000L,
            )
        }
        val reportsState = ReportsUiState(
            selectedPeriod = ReportPeriod.DAILY,
            overview = ReportsOverview(
                period = ReportPeriod.DAILY,
                summary = SecuritySummary(),
                periodEvents = emptyList(),
                dailyTrends = emptyList(),
                appUsage = usage,
                photos = emptyList(),
                snapshots = snapshots,
            ),
            usageLimit = ReportsViewModel.USAGE_PAGE_SIZE,
            snapshotsLimit = ReportsViewModel.SNAPSHOTS_PAGE_SIZE,
            isLoading = false,
        )
        assertEquals(10, reportsState.pagedAppUsage.size)
        assertEquals(true, reportsState.hasMoreAppUsage)
        assertEquals(10, reportsState.pagedSnapshots.size)
        assertEquals(true, reportsState.hasMoreSnapshots)
        assertEquals(false, reportsState.copy(usageLimit = 20, snapshotsLimit = 20).hasMoreSnapshots)

        val baselines = (1..25).map { idx ->
            AppNetworkBaseline(
                packageName = "com.net.$idx",
                appName = "NetApp $idx",
                uid = 10000 + idx,
                isSystemApp = false,
                firstObservedMillis = 1_000L,
                lastObservedMillis = 2_000L,
                lastWindowEndMillis = 2_000L,
                lastDayEpoch = 20_003L,
                distinctDaysCount = if (idx <= 5) 3 else 1,
                sampleCount = if (idx <= 5) 6 else 2,
                meanBackgroundTxBytes = 100.0,
                m2BackgroundTxBytes = 0.0,
                maxBackgroundTxBytes = 200L,
                meanKilledTxBytes = 0.0,
                m2KilledTxBytes = 0.0,
                maxKilledTxBytes = 0L,
                lastForegroundTxBytes = 0L,
                lastBackgroundTxBytes = if (idx == 25) 0L else 100L,
                lastKilledTxBytes = if (idx <= 2) 50_000L else 0L,
                lastRxBytes = if (idx == 25) 45_000L else 0L,
                totalLearnedTxBytes = if (idx == 25) 0L else 500L,
                lastKilledRxBytes = if (idx == 25) 45_000L else 0L,
                totalLearnedRxBytes = if (idx == 25) 45_000L else 0L,
            )
        }
        val dgState = edrState.copy(
            networkBaselines = baselines,
            dataGuardFilter = DataGuardFilter.ANOMALIES_AND_KILLED,
            baselinesLimit = EdrViewModel.APPS_PAGE_SIZE,
        )
        assertEquals(20, dgState.pagedBaselines.size)
        assertEquals(25, dgState.filteredBaselines.size)
        assertEquals(true, dgState.hasMoreBaselines)
        assertEquals(5, dgState.copy(dataGuardFilter = DataGuardFilter.BASELINED).filteredBaselines.size)
        assertEquals(20, dgState.copy(dataGuardFilter = DataGuardFilter.LEARNING).filteredBaselines.size)
    }

    @Test
    fun `main viewmodel tracks active stranger alarm and stops it cleanly`() = runTest {
        val prefsRepo = FakePreferencesRepository()
        val securityRepo = FakeSecurityRepository()
        val activeFlow = kotlinx.coroutines.flow.MutableStateFlow(false)
        val reasonFlow = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
        val fakeAlarmHandle = object : com.padmakar.phonesehield.core.security.AlarmControlHandle {
            override val isAlarmActive = activeFlow
            override val activeReason = reasonFlow
            override fun stopAlarm() {
                activeFlow.value = false
                reasonFlow.value = null
            }
        }
        val mainViewModel = com.padmakar.phonesehield.ui.navigation.MainViewModel(
            preferencesRepository = prefsRepo,
            securityRepository = securityRepo,
            alarmControlHandle = fakeAlarmHandle,
        )

        val job = launch { mainViewModel.shellState.collect { } }
        advanceUntilIdle()
        assertEquals(false, mainViewModel.shellState.value.isAlarmActive)

        activeFlow.value = true
        reasonFlow.value = "Stranger Unlock (29% ML match < 65%)"
        advanceUntilIdle()
        assertEquals(true, mainViewModel.shellState.value.isAlarmActive)
        assertEquals("Stranger Unlock (29% ML match < 65%)", mainViewModel.shellState.value.alarmReason)

        mainViewModel.stopActiveAlarm()
        advanceUntilIdle()
        assertEquals(false, mainViewModel.shellState.value.isAlarmActive)
        assertNull(mainViewModel.shellState.value.alarmReason)

        job.cancel()
    }
}
