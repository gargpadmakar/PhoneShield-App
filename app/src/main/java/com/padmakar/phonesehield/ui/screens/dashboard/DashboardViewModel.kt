package com.padmakar.phonesehield.ui.screens.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.edr.EndpointEdrScanner
import com.padmakar.phonesehield.core.edr.PermissionMonitorCoordinator
import com.padmakar.phonesehield.core.security.AntiTheftAlarmManager
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.core.usage.UsageStatsReader
import com.padmakar.phonesehield.domain.model.DeviceIntegritySnapshot
import com.padmakar.phonesehield.domain.model.NetworkPostureSnapshot
import com.padmakar.phonesehield.domain.model.PermissionAuditSummary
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
        val isAlarmActive: Boolean = false,
        val alarmReason: String? = null,
        val edrIntegrity: DeviceIntegritySnapshot = DeviceIntegritySnapshot(),
        val edrNetwork: NetworkPostureSnapshot = NetworkPostureSnapshot(),
        val permissionAuditSummary: PermissionAuditSummary = PermissionAuditSummary(),
        val osTodayUnlockCount: Int = 0,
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
    private val antiTheftAlarmManager: AntiTheftAlarmManager,
    private val endpointEdrScanner: EndpointEdrScanner,
    private val permissionMonitorCoordinator: PermissionMonitorCoordinator,
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(permissionChecker.getSnapshot())
    private val errorMessageFlow = MutableStateFlow<String?>(null)
    private val edrTelemetryFlow = MutableStateFlow(
        endpointEdrScanner.inspectDeviceIntegrity() to endpointEdrScanner.inspectNetworkPosture(),
    )
    private val permissionAuditSummaryFlow = MutableStateFlow(PermissionAuditSummary())
    private val osTodayUnlockCountFlow = MutableStateFlow(0)

    private val tickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1_000L)
        }
    }

    private val alarmStateFlow = combine(
        antiTheftAlarmManager.isAlarmActive,
        antiTheftAlarmManager.activeReason,
    ) { active, reason -> active to reason }

    private val liveStatusFlow = combine(
        monitoringController.isServiceRunning,
        monitoringController.isCameraFgsActive,
        tickerFlow,
        errorMessageFlow,
        alarmStateFlow,
    ) { serviceRunning, cameraFgsActive, nowMillis, errorMsg, alarmPair ->
        LiveStatusSnapshot(
            serviceRunning = serviceRunning,
            cameraFgsActive = cameraFgsActive,
            nowMillis = nowMillis,
            errorMsg = errorMsg,
            isAlarmActive = alarmPair.first,
            alarmReason = alarmPair.second,
        )
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        observeDashboardOverview(
            permissionsFlow = permissionsFlow,
            isCameraFgsActiveFlow = monitoringController.isCameraFgsActive,
        ),
        liveStatusFlow,
        edrTelemetryFlow,
        permissionAuditSummaryFlow,
        osTodayUnlockCountFlow,
    ) { overview, live, edrTelemetry, permAuditSummary, osTodayUnlocks ->
        val config = overview.monitoringConfig
        val activeRunning = live.serviceRunning && config.isMonitoringEnabled
        val liveSessionMillis = if (activeRunning && config.monitoringStartedAtMillis != null) {
            (live.nowMillis - config.monitoringStartedAtMillis).coerceAtLeast(0L)
        } else {
            0L
        }
        DashboardUiState.Ready(
            overview = overview,
            isServiceRunning = activeRunning,
            isCameraFgsActive = activeRunning && live.cameraFgsActive,
            liveMonitoringDurationMillis = config.totalAccumulatedMonitoringMillis + liveSessionMillis,
            isAlarmActive = live.isAlarmActive,
            alarmReason = live.alarmReason,
            edrIntegrity = edrTelemetry.first,
            edrNetwork = edrTelemetry.second,
            permissionAuditSummary = permAuditSummary,
            osTodayUnlockCount = osTodayUnlocks,
            monitoringErrorMessage = live.errorMsg,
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
            val prefs = preferencesRepository.observePreferences().first()
            val freshEdr = withContext(Dispatchers.IO) {
                endpointEdrScanner.inspectDeviceIntegrity() to endpointEdrScanner.inspectNetworkPosture()
            }
            edrTelemetryFlow.value = freshEdr
            val permReport = permissionMonitorCoordinator.evaluateAndLogChanges("DashboardRefresh")
            permissionAuditSummaryFlow.value = permReport.summary
            if (monitoringController.isServiceRunning.value) {
                val shouldArmCameraFgs = prefs.unlockPhotoMonitoringEnabled &&
                    prefs.intruderCaptureConsent &&
                    snapshot.hasCameraPermission &&
                    snapshot.hasFrontCamera
                if (shouldArmCameraFgs != monitoringController.isCameraFgsActive.value) {
                    monitoringController.refreshCameraMonitoringMode(shouldArmCameraFgs)
                }
            }
            if (snapshot.hasUsageAccess) {
                val todayEpochDay = LocalDate.now().toEpochDay()
                val detailed = withContext(Dispatchers.IO) {
                    usageStatsReader.readDetailedUsageSnapshot(daysBack = 1)
                }
                val todayRecords = detailed.recordsByDay.values
                    .flatten()
                    .groupBy { it.packageName }
                    .map { (_, list) ->
                        val latest = list.maxByOrNull { it.lastTimeUsedMillis } ?: list.first()
                        latest.copy(
                            usageDurationMillis = list.sumOf { it.usageDurationMillis },
                            bucketDateEpochDay = todayEpochDay,
                        )
                    }
                    .sortedByDescending { it.usageDurationMillis }
                osTodayUnlockCountFlow.value = detailed.osUnlockCount
                securityRepository.syncAppUsageRecords(
                    records = todayRecords,
                    bucketDateEpochDay = todayEpochDay,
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

    fun toggleAlarm() {
        if (antiTheftAlarmManager.isAlarmActive.value) {
            antiTheftAlarmManager.stopAlarm()
        } else {
            antiTheftAlarmManager.startAlarm(
                reason = "Manual anti-theft siren & strobe check triggered from Dashboard.",
            )
        }
    }

    fun setChargerUnplugAlertEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setChargerUnplugAlertEnabled(enabled)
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

    private data class LiveStatusSnapshot(
        val serviceRunning: Boolean,
        val cameraFgsActive: Boolean,
        val nowMillis: Long,
        val errorMsg: String?,
        val isAlarmActive: Boolean,
        val alarmReason: String?,
    )
}
