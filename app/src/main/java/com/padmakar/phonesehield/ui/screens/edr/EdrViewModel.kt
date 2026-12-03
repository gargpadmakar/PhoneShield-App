package com.padmakar.phonesehield.ui.screens.edr

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.edr.EndpointEdrScanner
import com.padmakar.phonesehield.core.network.NetworkBehaviorMonitorCoordinator
import com.padmakar.phonesehield.core.network.NetworkSweepRunResult
import com.padmakar.phonesehield.core.security.AntiTheftAlarmManager
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.domain.model.AppNetworkBaseline
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EdrFinding
import com.padmakar.phonesehield.domain.model.EdrRemediationTarget
import com.padmakar.phonesehield.domain.model.EdrSweepReport
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.InstalledAppRiskItem
import com.padmakar.phonesehield.domain.model.NetworkAnomaly
import com.padmakar.phonesehield.domain.model.NetworkDataSample
import com.padmakar.phonesehield.domain.model.NetworkGuardSummary
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.ThreatSeverity
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.service.MonitoringController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class EdrConsoleTab(val label: String) {
    FINDINGS("Findings"),
    DATA_GUARD("Data Guard"),
    NETWORK_OS("Network & OS"),
    APP_RISK("App Risk"),
}

enum class AppRiskFilter(val label: String) {
    FLAGGED("Flagged"),
    SIDELOADED("Sideloaded"),
    TRUSTED("Trusted"),
    ALL("All Apps"),
}

enum class DataGuardFilter(val label: String) {
    ANOMALIES_AND_KILLED("Killed & Active"),
    BASELINED("Active Guard"),
    LEARNING("Learning"),
    ALL("All Apps"),
}

data class EdrUiState(
    val isScanning: Boolean = true,
    val isSamplingNetwork: Boolean = false,
    val hasUsageAccess: Boolean = false,
    val report: EdrSweepReport? = null,
    val selectedTab: EdrConsoleTab = EdrConsoleTab.FINDINGS,
    val appRiskFilter: AppRiskFilter = AppRiskFilter.FLAGGED,
    val dataGuardFilter: DataGuardFilter = DataGuardFilter.ANOMALIES_AND_KILLED,
    val findingsLimit: Int = EdrViewModel.FINDINGS_PAGE_SIZE,
    val appsLimit: Int = EdrViewModel.APPS_PAGE_SIZE,
    val baselinesLimit: Int = EdrViewModel.APPS_PAGE_SIZE,
    val isAlarmActive: Boolean = false,
    val isMonitoringActive: Boolean = false,
    val recentEvents: List<SecurityEvent> = emptyList(),
    val networkGuardSummary: NetworkGuardSummary = NetworkGuardSummary(),
    val networkAnomalies: List<NetworkAnomaly> = emptyList(),
    val networkBaselines: List<AppNetworkBaseline> = emptyList(),
    val selectedBaselineApp: AppNetworkBaseline? = null,
    val selectedAppSamples: List<NetworkDataSample> = emptyList(),
    val actionBanner: String? = null,
) {
    val allFindings: List<EdrFinding>
        get() = report?.findings.orEmpty()

    val pagedFindings: List<EdrFinding>
        get() = allFindings.take(findingsLimit)

    val hasMoreFindings: Boolean
        get() = allFindings.size > pagedFindings.size

    val filteredApps: List<InstalledAppRiskItem>
        get() {
            val apps = report?.appRisks.orEmpty()
            return when (appRiskFilter) {
                AppRiskFilter.FLAGGED -> apps.filter {
                    !it.isTrusted && it.severity != ThreatSeverity.INFO
                }
                AppRiskFilter.SIDELOADED -> apps.filter { it.isSideloaded && !it.isSystemApp }
                AppRiskFilter.TRUSTED -> apps.filter { it.isTrusted }
                AppRiskFilter.ALL -> apps
            }
        }

    val pagedApps: List<InstalledAppRiskItem>
        get() = filteredApps.take(appsLimit)

    val hasMoreApps: Boolean
        get() = filteredApps.size > pagedApps.size

    val filteredBaselines: List<AppNetworkBaseline>
        get() = when (dataGuardFilter) {
            DataGuardFilter.ANOMALIES_AND_KILLED -> networkBaselines.filter {
                it.lastKilledTxBytes > 0L ||
                    it.lastKilledRxBytes > 0L ||
                    it.lastBackgroundTxBytes > 0L ||
                    it.lastBackgroundRxBytes > 0L ||
                    it.totalLearnedTxBytes > 0L ||
                    it.totalLearnedRxBytes > 0L
            }
            DataGuardFilter.BASELINED -> networkBaselines.filter { it.isBaselineReady }
            DataGuardFilter.LEARNING -> networkBaselines.filter { !it.isBaselineReady }
            DataGuardFilter.ALL -> networkBaselines
        }

    val pagedBaselines: List<AppNetworkBaseline>
        get() = filteredBaselines.take(baselinesLimit)

    val hasMoreBaselines: Boolean
        get() = filteredBaselines.size > pagedBaselines.size
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EdrViewModel @Inject constructor(
    private val edrScanner: EndpointEdrScanner,
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
    private val antiTheftAlarmManager: AntiTheftAlarmManager,
    private val monitoringController: MonitoringController,
    private val networkBehaviorMonitorCoordinator: NetworkBehaviorMonitorCoordinator,
    private val permissionChecker: PermissionStatusChecker,
) : ViewModel() {

    private val isScanningFlow = MutableStateFlow(true)
    private val isSamplingNetworkFlow = MutableStateFlow(false)
    private val hasUsageAccessFlow = MutableStateFlow(permissionChecker.getSnapshot().hasUsageAccess)
    private val reportFlow = MutableStateFlow<EdrSweepReport?>(null)
    private val selectedTabFlow = MutableStateFlow(EdrConsoleTab.FINDINGS)
    private val appRiskFilterFlow = MutableStateFlow(AppRiskFilter.FLAGGED)
    private val dataGuardFilterFlow = MutableStateFlow(DataGuardFilter.ANOMALIES_AND_KILLED)
    private val findingsLimitFlow = MutableStateFlow(FINDINGS_PAGE_SIZE)
    private val appsLimitFlow = MutableStateFlow(APPS_PAGE_SIZE)
    private val baselinesLimitFlow = MutableStateFlow(APPS_PAGE_SIZE)
    private val selectedNetworkPkgFlow = MutableStateFlow<String?>(null)
    private val actionBannerFlow = MutableStateFlow<String?>(null)

    private val selectionFlow = combine(
        selectedTabFlow,
        appRiskFilterFlow,
        dataGuardFilterFlow,
        actionBannerFlow,
        combine(findingsLimitFlow, appsLimitFlow, baselinesLimitFlow) { f, a, b -> Triple(f, a, b) },
    ) { tab, appFilter, dgFilter, banner, limits ->
        EdrSelectionState(tab, appFilter, dgFilter, banner, limits.first, limits.second, limits.third)
    }

    private val dataGuardFlow = combine(
        securityRepository.observeNetworkGuardSummary(
            lastSweepMillisFlow = preferencesRepository.observePreferences().map { it.lastNetworkSweepMillis },
        ),
        securityRepository.observeNetworkAnomalies(),
        securityRepository.observeNetworkBaselines(),
        selectedNetworkPkgFlow.flatMapLatest { pkg ->
            if (pkg == null) flowOf(emptyList()) else securityRepository.observeNetworkSamplesForPackage(pkg)
        },
        combine(isSamplingNetworkFlow, hasUsageAccessFlow, selectedNetworkPkgFlow) { s, u, pkg -> Triple(s, u, pkg) },
    ) { summary, anomalies, baselines, samples, meta ->
        DataGuardUiSlice(
            summary = summary,
            anomalies = anomalies,
            baselines = baselines,
            selectedBaseline = meta.third?.let { pkg -> baselines.firstOrNull { it.packageName == pkg } },
            selectedSamples = samples,
            isSampling = meta.first,
            hasUsageAccess = meta.second,
        )
    }

    val uiState: StateFlow<EdrUiState> = combine(
        isScanningFlow,
        reportFlow,
        selectionFlow,
        combine(
            antiTheftAlarmManager.isAlarmActive,
            monitoringController.isServiceRunning,
            securityRepository.observeRecentEvents(limit = 20),
        ) { alarm, monitoring, events -> Triple(alarm, monitoring, events) },
        dataGuardFlow,
    ) { scanning, report, selection, live, dataGuard ->
        EdrUiState(
            isScanning = scanning,
            isSamplingNetwork = dataGuard.isSampling,
            hasUsageAccess = dataGuard.hasUsageAccess,
            report = report,
            selectedTab = selection.tab,
            appRiskFilter = selection.appFilter,
            dataGuardFilter = selection.dataGuardFilter,
            findingsLimit = selection.findingsLimit,
            appsLimit = selection.appsLimit,
            baselinesLimit = selection.baselinesLimit,
            actionBanner = selection.banner,
            isAlarmActive = live.first,
            isMonitoringActive = live.second,
            recentEvents = live.third,
            networkGuardSummary = dataGuard.summary,
            networkAnomalies = dataGuard.anomalies,
            networkBaselines = dataGuard.baselines,
            selectedBaselineApp = dataGuard.selectedBaseline,
            selectedAppSamples = dataGuard.selectedSamples,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = EdrUiState(),
    )

    init {
        runSweep(logFindingsToLedger = false)
    }

    fun selectTab(tab: EdrConsoleTab) {
        selectedTabFlow.value = tab
    }

    fun selectAppRiskFilter(filter: AppRiskFilter) {
        if (appRiskFilterFlow.value != filter) {
            appRiskFilterFlow.value = filter
            appsLimitFlow.value = APPS_PAGE_SIZE
        }
    }

    fun selectDataGuardFilter(filter: DataGuardFilter) {
        if (dataGuardFilterFlow.value != filter) {
            dataGuardFilterFlow.value = filter
            baselinesLimitFlow.value = APPS_PAGE_SIZE
        }
    }

    fun loadMoreFindings() {
        val total = uiState.value.allFindings.size
        if (findingsLimitFlow.value < total) {
            findingsLimitFlow.value += FINDINGS_PAGE_SIZE
        }
    }

    fun loadMoreApps() {
        val total = uiState.value.filteredApps.size
        if (appsLimitFlow.value < total) {
            appsLimitFlow.value += APPS_PAGE_SIZE
        }
    }

    fun loadMoreBaselines() {
        val total = uiState.value.filteredBaselines.size
        if (baselinesLimitFlow.value < total) {
            baselinesLimitFlow.value += APPS_PAGE_SIZE
        }
    }

    fun dismissBanner() {
        actionBannerFlow.value = null
    }

    fun runSweep(logFindingsToLedger: Boolean = true) {
        hasUsageAccessFlow.value = permissionChecker.getSnapshot().hasUsageAccess
        viewModelScope.launch {
            isScanningFlow.value = true
            val trusted = preferencesRepository.observePreferences().first().trustedPackages
            val result = withContext(Dispatchers.IO) {
                edrScanner.runFullSweep(trustedPackages = trusted)
            }
            reportFlow.value = result
            isScanningFlow.value = false

            if (hasUsageAccessFlow.value) {
                runCatching {
                    networkBehaviorMonitorCoordinator.runSweepIfStale(30L * 60L * 1000L)
                }
            }

            if (logFindingsToLedger) {
                val highFindings = result.findings.filter {
                    it.isActiveThreat &&
                        (it.severity == ThreatSeverity.CRITICAL || it.severity == ThreatSeverity.HIGH)
                }
                val now = System.currentTimeMillis()
                if (highFindings.isNotEmpty()) {
                    securityRepository.recordSecurityEvent(
                        SecurityEvent(
                            title = "EDR Sweep: ${highFindings.size} High-Priority Finding(s)",
                            description = highFindings.joinToString(" • ") { it.title },
                            eventType = EventType.EDR_DETECTION,
                            detectionMethod = DetectionMethod.DETECTED,
                            severity = EventSeverity.HIGH,
                            sourceModule = "EndpointEdrScanner",
                            timestampMillis = now,
                        )
                    )
                    actionBannerFlow.value = "Sweep complete: ${highFindings.size} high-priority risk(s) detected."
                } else {
                    securityRepository.recordSecurityEvent(
                        SecurityEvent(
                            title = "EDR Sweep Completed (${result.threatLevelLabel})",
                            description = "Score ${result.postureScore}/100 across OS integrity, network transport, and ${result.totalScannedApps} launcher apps.",
                            eventType = EventType.RESPONSE_ACTION,
                            detectionMethod = DetectionMethod.DETECTED,
                            severity = EventSeverity.INFO,
                            sourceModule = "EndpointEdrScanner",
                            timestampMillis = now,
                        )
                    )
                    actionBannerFlow.value = "Endpoint sweep completed (${result.postureScore}/100 • ${result.threatLevelLabel})."
                }
            }
        }
    }

    fun runDataGuardSampleSweep() {
        hasUsageAccessFlow.value = permissionChecker.getSnapshot().hasUsageAccess
        viewModelScope.launch {
            isSamplingNetworkFlow.value = true
            val outcome = networkBehaviorMonitorCoordinator.runSweep(force = true)
            isSamplingNetworkFlow.value = false
            actionBannerFlow.value = when (outcome) {
                NetworkSweepRunResult.PermissionRequired ->
                    "Usage Access permission is required to read per-app NetworkStatsManager data."
                NetworkSweepRunResult.SkippedTooRecent ->
                    "Network telemetry was just sampled seconds ago. Try again shortly."
                is NetworkSweepRunResult.Completed -> {
                    if (outcome.anomaliesDetected.isNotEmpty()) {
                        "Data Guard detected ${outcome.anomaliesDetected.size} unusual inbound/outbound spike(s) across ${outcome.sampledAppsCount} apps."
                    } else {
                        "Sampled ${outcome.sampledAppsCount} apps (Inbound Rx & Outbound Tx) into Data Guard baseline."
                    }
                }
            }
        }
    }

    fun acknowledgeNetworkAnomaly(anomalyId: Long) {
        viewModelScope.launch {
            securityRepository.acknowledgeNetworkAnomaly(anomalyId)
        }
    }

    fun acknowledgeAllNetworkAnomalies() {
        viewModelScope.launch {
            securityRepository.acknowledgeAllNetworkAnomalies()
            actionBannerFlow.value = "All Data Guard anomalies acknowledged."
        }
    }

    fun toggleNetworkPackageAllowlisted(packageName: String, appName: String, currentlyAllowlisted: Boolean) {
        val nextAllowlisted = !currentlyAllowlisted
        viewModelScope.launch {
            securityRepository.setNetworkPackageAllowlisted(packageName, nextAllowlisted)
            preferencesRepository.setPackageTrusted(packageName, nextAllowlisted)
            actionBannerFlow.value = if (nextAllowlisted) {
                "$appName allowlisted in Data Guard."
            } else {
                "$appName returned to active Data Guard screening."
            }
        }
    }

    fun openNetworkAppDetails(packageName: String) {
        selectedNetworkPkgFlow.value = packageName
    }

    fun closeNetworkAppDetails() {
        selectedNetworkPkgFlow.value = null
    }

    fun createUsageAccessIntent(): Intent = permissionChecker.createUsageAccessSettingsIntent()

    fun togglePackageTrusted(app: InstalledAppRiskItem) {
        val nextTrusted = !app.isTrusted
        viewModelScope.launch {
            preferencesRepository.setPackageTrusted(app.packageName, nextTrusted)
            securityRepository.setNetworkPackageAllowlisted(app.packageName, nextTrusted)
            securityRepository.recordSecurityEvent(
                SecurityEvent(
                    title = if (nextTrusted) {
                        "EDR Allowlisted: ${app.appName}"
                    } else {
                        "EDR Removed Trust: ${app.appName}"
                    },
                    description = "Package ${app.packageName} updated in user trust allowlist.",
                    eventType = EventType.RESPONSE_ACTION,
                    detectionMethod = DetectionMethod.DETECTED,
                    severity = EventSeverity.INFO,
                    sourceModule = "EdrResponsePlaybook",
                    timestampMillis = System.currentTimeMillis(),
                )
            )
            actionBannerFlow.value = if (nextTrusted) {
                "${app.appName} marked trusted in EDR allowlist."
            } else {
                "${app.appName} returned to active risk screening."
            }
            runSweep(logFindingsToLedger = false)
        }
    }

    fun createRemediationIntent(target: EdrRemediationTarget, packageName: String? = null): Intent =
        edrScanner.createRemediationIntent(target = target, packageName = packageName)

    fun logRemediationTriggered(label: String) {
        viewModelScope.launch {
            securityRepository.recordSecurityEvent(
                SecurityEvent(
                    title = "EDR Playbook: $label",
                    description = "Opened Android system remediation screen for endpoint hardening.",
                    eventType = EventType.RESPONSE_ACTION,
                    detectionMethod = DetectionMethod.DETECTED,
                    severity = EventSeverity.INFO,
                    sourceModule = "EdrResponsePlaybook",
                    timestampMillis = System.currentTimeMillis(),
                )
            )
        }
    }

    fun toggleEmergencyDeterrent() {
        val currentlyActive = antiTheftAlarmManager.isAlarmActive.value
        if (currentlyActive) {
            antiTheftAlarmManager.stopAlarm()
        } else {
            antiTheftAlarmManager.startAlarm(
                reason = "EDR Emergency Lockdown deterrent triggered from Endpoint Console.",
            )
        }
        viewModelScope.launch {
            securityRepository.recordSecurityEvent(
                SecurityEvent(
                    title = if (currentlyActive) {
                        "EDR Lockdown Siren Stopped"
                    } else {
                        "EDR Lockdown Siren Activated"
                    },
                    description = "Manual endpoint containment siren & strobe toggled by user.",
                    eventType = EventType.RESPONSE_ACTION,
                    detectionMethod = DetectionMethod.DETECTED,
                    severity = if (currentlyActive) EventSeverity.INFO else EventSeverity.HIGH,
                    sourceModule = "EdrResponsePlaybook",
                    timestampMillis = System.currentTimeMillis(),
                )
            )
        }
    }

    fun buildForensicReportText(): String? {
        val currentReport = reportFlow.value ?: return null
        return edrScanner.buildForensicBundleText(currentReport, uiState.value.recentEvents)
    }

    private data class EdrSelectionState(
        val tab: EdrConsoleTab,
        val appFilter: AppRiskFilter,
        val dataGuardFilter: DataGuardFilter,
        val banner: String?,
        val findingsLimit: Int,
        val appsLimit: Int,
        val baselinesLimit: Int,
    )

    private data class DataGuardUiSlice(
        val summary: NetworkGuardSummary,
        val anomalies: List<NetworkAnomaly>,
        val baselines: List<AppNetworkBaseline>,
        val selectedBaseline: AppNetworkBaseline?,
        val selectedSamples: List<NetworkDataSample>,
        val isSampling: Boolean,
        val hasUsageAccess: Boolean,
    )

    companion object {
        const val FINDINGS_PAGE_SIZE = 10
        const val APPS_PAGE_SIZE = 20
    }
}
