package com.padmakar.phonesehield.ui.screens.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.core.usage.UsageStatsReader
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.domain.usecase.DashboardOverview
import com.padmakar.phonesehield.domain.usecase.ObserveDashboardOverviewUseCase
import com.padmakar.phonesehield.service.MonitoringController
import com.padmakar.phonesehield.service.MonitoringStartResult
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface DashboardUiState {
    data object Loading : DashboardUiState
    data class Ready(
        val overview: DashboardOverview,
        val isServiceRunning: Boolean,
        val isCameraFgsActive: Boolean,
        val liveMonitoringDurationMillis: Long,
        val monitoringErrorMessage: String? = null,
    ) : DashboardUiState
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    observeDashboardOverview: ObserveDashboardOverviewUseCase,
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
    private val permissionChecker: PermissionStatusChecker,
    private val usageStatsReader: UsageStatsReader,
    private val monitoringController: MonitoringController,
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(permissionChecker.getSnapshot())
    private val errorMessageFlow = MutableStateFlow<String?>(null)

    private val tickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1_000L)
        }
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        observeDashboardOverview(
            permissionsFlow = permissionsFlow,
            isCameraFgsActiveFlow = monitoringController.isCameraFgsActive,
        ),
        monitoringController.isServiceRunning,
        monitoringController.isCameraFgsActive,
        tickerFlow,
        errorMessageFlow,
    ) { overview, serviceRunning, cameraFgsActive, nowMillis, errorMsg ->
        val config = overview.monitoringConfig
        val activeRunning = serviceRunning && config.isMonitoringEnabled
        val liveSessionMillis = if (activeRunning && config.monitoringStartedAtMillis != null) {
            (nowMillis - config.monitoringStartedAtMillis).coerceAtLeast(0L)
        } else {
            0L
        }
        DashboardUiState.Ready(
            overview = overview,
            isServiceRunning = activeRunning,
            isCameraFgsActive = activeRunning && cameraFgsActive,
            liveMonitoringDurationMillis = config.totalAccumulatedMonitoringMillis + liveSessionMillis,
            monitoringErrorMessage = errorMsg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState.Loading,
    )

    init {
        viewModelScope.launch {
            monitoringController.reconcileStaleStateIfNeeded()
            refreshPermissionsAndUsage()
        }
    }

    fun refreshPermissionsAndUsage() {
        val snapshot: PermissionReadinessSnapshot = permissionChecker.getSnapshot()
        permissionsFlow.value = snapshot
        viewModelScope.launch {
            if (monitoringController.isServiceRunning.value) {
                val prefs = preferencesRepository.observePreferences().first()
                val shouldArmCameraFgs = prefs.unlockPhotoMonitoringEnabled &&
                    prefs.intruderCaptureConsent &&
                    snapshot.hasCameraPermission &&
                    snapshot.hasFrontCamera
                if (shouldArmCameraFgs != monitoringController.isCameraFgsActive.value) {
                    monitoringController.refreshCameraMonitoringMode(shouldArmCameraFgs)
                }
            }
            if (snapshot.hasUsageAccess) {
                val records = withContext(Dispatchers.IO) {
                    usageStatsReader.readUsageRecords(daysBack = 1)
                }
                securityRepository.syncAppUsageRecords(
                    records = records,
                    bucketDateEpochDay = LocalDate.now().toEpochDay(),
                )
            }
        }
    }

    fun toggleMonitoring() {
        errorMessageFlow.value = null
        val currentlyRunning = monitoringController.isServiceRunning.value
        if (currentlyRunning) {
            monitoringController.stopMonitoring()
        } else {
            viewModelScope.launch {
                val freshPerms = permissionChecker.getSnapshot()
                permissionsFlow.value = freshPerms
                val prefs = preferencesRepository.observePreferences().first()
                val requestCameraFgs = prefs.unlockPhotoMonitoringEnabled &&
                    prefs.intruderCaptureConsent &&
                    freshPerms.hasCameraPermission &&
                    freshPerms.hasFrontCamera

                when (val result = monitoringController.startMonitoring(requestCameraFgs = requestCameraFgs)) {
                    MonitoringStartResult.Started -> Unit
                    is MonitoringStartResult.Failed -> {
                        errorMessageFlow.value = result.reason
                    }
                }
            }
        }
    }

    fun dismissError() {
        errorMessageFlow.value = null
    }

    fun acknowledgeEvent(eventId: Long) {
        viewModelScope.launch {
            securityRepository.acknowledgeEvent(eventId)
        }
    }
}
