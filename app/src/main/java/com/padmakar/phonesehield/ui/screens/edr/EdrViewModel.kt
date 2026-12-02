package com.padmakar.phonesehield.ui.screens.edr

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.edr.EndpointEdrScanner
import com.padmakar.phonesehield.core.security.AntiTheftAlarmManager
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EdrFinding
import com.padmakar.phonesehield.domain.model.EdrRemediationTarget
import com.padmakar.phonesehield.domain.model.EdrSweepReport
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.InstalledAppRiskItem
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.ThreatSeverity
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.service.MonitoringController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class EdrConsoleTab(val label: String) {
    FINDINGS("Findings & Playbooks"),
    NETWORK_OS("Network & OS"),
    APP_RISK("App Risk Audit"),
}

enum class AppRiskFilter(val label: String) {
    FLAGGED("Flagged"),
    SIDELOADED("Sideloaded"),
    TRUSTED("Trusted"),
    ALL("All Apps"),
}

data class EdrUiState(
    val isScanning: Boolean = true,
    val report: EdrSweepReport? = null,
    val selectedTab: EdrConsoleTab = EdrConsoleTab.FINDINGS,
    val appRiskFilter: AppRiskFilter = AppRiskFilter.FLAGGED,
    val isAlarmActive: Boolean = false,
    val isMonitoringActive: Boolean = false,
    val recentEvents: List<SecurityEvent> = emptyList(),
    val actionBanner: String? = null,
)

@HiltViewModel
class EdrViewModel @Inject constructor(
    private val edrScanner: EndpointEdrScanner,
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
    private val antiTheftAlarmManager: AntiTheftAlarmManager,
    private val monitoringController: MonitoringController,
) : ViewModel() {

    private val isScanningFlow = MutableStateFlow(true)
    private val reportFlow = MutableStateFlow<EdrSweepReport?>(null)
    private val selectedTabFlow = MutableStateFlow(EdrConsoleTab.FINDINGS)
    private val appRiskFilterFlow = MutableStateFlow(AppRiskFilter.FLAGGED)
    private val actionBannerFlow = MutableStateFlow<String?>(null)

    private val selectionFlow = combine(
        selectedTabFlow,
        appRiskFilterFlow,
        actionBannerFlow,
    ) { tab, filter, banner -> Triple(tab, filter, banner) }

    val uiState: StateFlow<EdrUiState> = combine(
        isScanningFlow,
        reportFlow,
        selectionFlow,
        combine(
            antiTheftAlarmManager.isAlarmActive,
            monitoringController.isServiceRunning,
            securityRepository.observeRecentEvents(limit = 20),
        ) { alarm, monitoring, events -> Triple(alarm, monitoring, events) },
    ) { scanning, report, selection, live ->
        EdrUiState(
            isScanning = scanning,
            report = report,
            selectedTab = selection.first,
            appRiskFilter = selection.second,
            actionBanner = selection.third,
            isAlarmActive = live.first,
            isMonitoringActive = live.second,
            recentEvents = live.third,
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
        appRiskFilterFlow.value = filter
    }

    fun dismissBanner() {
        actionBannerFlow.value = null
    }

    fun runSweep(logFindingsToLedger: Boolean = true) {
        viewModelScope.launch {
            isScanningFlow.value = true
            val trusted = preferencesRepository.observePreferences().first().trustedPackages
            val result = withContext(Dispatchers.IO) {
                edrScanner.runFullSweep(trustedPackages = trusted)
            }
            reportFlow.value = result
            isScanningFlow.value = false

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

    fun togglePackageTrusted(app: InstalledAppRiskItem) {
        val nextTrusted = !app.isTrusted
        viewModelScope.launch {
            preferencesRepository.setPackageTrusted(app.packageName, nextTrusted)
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
}
