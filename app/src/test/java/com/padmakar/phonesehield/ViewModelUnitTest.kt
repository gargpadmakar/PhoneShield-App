package com.padmakar.phonesehield

import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SortOrder
import com.padmakar.phonesehield.domain.model.ThemeMode
import com.padmakar.phonesehield.domain.usecase.ObserveActivityHistoryUseCase
import com.padmakar.phonesehield.ui.screens.history.ActivityHistoryViewModel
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
        prefsRepo.setAutoSirenOnFailedAuth(true)
        prefsRepo.setPackageTrusted("com.example.sideload", true)

        val updated = prefsRepo.observePreferences().first()
        assertEquals(ThemeMode.LIGHT, updated.themeMode)
        assertEquals(5, updated.failedUnlockThreshold)
        assertEquals(90, updated.reportRetentionDays)
        assertEquals(true, updated.biometricLockEnabled)
        assertEquals(true, updated.unlockPhotoMonitoringEnabled)
        assertEquals(180, updated.captureCooldownSeconds)
        assertEquals(true, updated.chargerUnplugAlertEnabled)
        assertEquals(true, updated.autoSirenOnFailedAuth)
        assertEquals(setOf("com.example.sideload"), updated.trustedPackages)

        prefsRepo.resetAllPreferences()
        val reset = prefsRepo.observePreferences().first()
        assertEquals(ThemeMode.DARK, reset.themeMode)
        assertEquals(3, reset.failedUnlockThreshold)
        assertEquals(30, reset.reportRetentionDays)
        assertEquals(false, reset.biometricLockEnabled)
        assertEquals(false, reset.unlockPhotoMonitoringEnabled)
        assertEquals(30, reset.captureCooldownSeconds)
        assertEquals(false, reset.chargerUnplugAlertEnabled)
        assertEquals(false, reset.autoSirenOnFailedAuth)
        assertEquals(emptySet<String>(), reset.trustedPackages)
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
}
