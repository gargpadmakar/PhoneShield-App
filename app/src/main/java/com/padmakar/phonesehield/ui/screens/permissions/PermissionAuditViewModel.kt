package com.padmakar.phonesehield.ui.screens.permissions

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.edr.PermissionAuditScanner
import com.padmakar.phonesehield.core.edr.PermissionMonitorCoordinator
import com.padmakar.phonesehield.domain.model.AppPermissionAuditItem
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.PermissionAuditReport
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SensitivePermissionType
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PermissionAuditSectionTab(val label: String) {
    APP_AUDIT("App Audit"),
    ALERT_LOG("Alert Log"),
}

enum class PermissionVerdictFilter(val label: String) {
    UNNECESSARY("Not Needed"),
    ALL("All Sensitive"),
    OPTIONAL("Optional"),
    NEEDED("Needed"),
    EXPECTED("Expected"),
}

data class PermissionAuditUiState(
    val isLoading: Boolean = true,
    val report: PermissionAuditReport = PermissionAuditReport(),
    val selectedSectionTab: PermissionAuditSectionTab = PermissionAuditSectionTab.APP_AUDIT,
    val permissionLogs: List<SecurityEvent> = emptyList(),
    val selectedVerdictFilter: PermissionVerdictFilter = PermissionVerdictFilter.UNNECESSARY,
    val selectedPermissionType: SensitivePermissionType? = null,
    val searchQuery: String = "",
    val appsLimit: Int = PermissionAuditViewModel.PAGE_SIZE,
    val statusBanner: String? = null,
) {
    val filteredApps: List<AppPermissionAuditItem>
        get() {
            val q = searchQuery.trim()
            return report.apps.filter { app ->
                val matchesVerdict = when (selectedVerdictFilter) {
                    PermissionVerdictFilter.UNNECESSARY -> !app.isTrusted && app.unnecessaryCount > 0
                    PermissionVerdictFilter.ALL -> true
                    PermissionVerdictFilter.OPTIONAL -> !app.isTrusted && app.optionalCount > 0
                    PermissionVerdictFilter.NEEDED -> !app.isTrusted && app.unnecessaryCount == 0 && app.optionalCount == 0
                    PermissionVerdictFilter.EXPECTED -> app.isTrusted
                }
                val matchesType = selectedPermissionType == null ||
                    app.findings.any { it.type == selectedPermissionType }
                val matchesQuery = q.isEmpty() ||
                    app.appName.contains(q, ignoreCase = true) ||
                    app.packageName.contains(q, ignoreCase = true) ||
                    app.category.label.contains(q, ignoreCase = true)
                matchesVerdict && matchesType && matchesQuery
            }
        }

    val pagedApps: List<AppPermissionAuditItem>
        get() = filteredApps.take(appsLimit)

    val hasMoreApps: Boolean
        get() = filteredApps.size > pagedApps.size
}

@HiltViewModel
class PermissionAuditViewModel @Inject constructor(
    private val scanner: PermissionAuditScanner,
    private val coordinator: PermissionMonitorCoordinator,
    private val preferencesRepository: PreferencesRepository,
    private val securityRepository: SecurityRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PermissionAuditUiState())
    val uiState: StateFlow<PermissionAuditUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            securityRepository.observeFilteredEventsPaged(
                eventType = EventType.PERMISSION_ALERT,
                limit = 60,
            ).collect { logs ->
                _uiState.update { it.copy(permissionLogs = logs) }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val report = coordinator.evaluateAndLogChanges(
                triggerSource = "PermissionAuditScreen",
                forceImmediate = true,
            )
            _uiState.update { current ->
                // If user has default UNNECESSARY selected and 0 apps have unnecessary perms, auto-fallback smoothly only on initial load
                val nextFilter = if (
                    current.isLoading &&
                    current.selectedVerdictFilter == PermissionVerdictFilter.UNNECESSARY &&
                    report.summary.overPrivilegedAppsCount == 0 &&
                    report.apps.isNotEmpty()
                ) {
                    PermissionVerdictFilter.ALL
                } else {
                    current.selectedVerdictFilter
                }
                current.copy(
                    isLoading = false,
                    report = report,
                    selectedVerdictFilter = nextFilter,
                )
            }
        }
    }

    fun selectSectionTab(tab: PermissionAuditSectionTab) {
        _uiState.update { it.copy(selectedSectionTab = tab) }
    }

    fun acknowledgeLogEvent(eventId: Long) {
        viewModelScope.launch {
            securityRepository.acknowledgeEvent(eventId)
        }
    }

    fun selectVerdictFilter(filter: PermissionVerdictFilter) {
        _uiState.update {
            it.copy(
                selectedVerdictFilter = filter,
                appsLimit = PAGE_SIZE,
            )
        }
    }

    fun selectPermissionType(type: SensitivePermissionType?) {
        _uiState.update {
            val toggled = if (it.selectedPermissionType == type) null else type
            it.copy(
                selectedPermissionType = toggled,
                appsLimit = PAGE_SIZE,
            )
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update {
            it.copy(
                searchQuery = query,
                appsLimit = PAGE_SIZE,
            )
        }
    }

    fun loadMoreApps() {
        _uiState.update {
            it.copy(appsLimit = it.appsLimit + PAGE_SIZE)
        }
    }

    fun toggleAppExpected(app: AppPermissionAuditItem) {
        val nextTrusted = !app.isTrusted
        viewModelScope.launch {
            preferencesRepository.setPackageTrusted(app.packageName, nextTrusted)
            securityRepository.recordSecurityEvent(
                SecurityEvent(
                    title = if (nextTrusted) {
                        "Permission Audit Allowlisted: ${app.appName}"
                    } else {
                        "Permission Audit Re-Enabled: ${app.appName}"
                    },
                    description = "${app.packageName} (${app.category.label}) marked ${if (nextTrusted) "expected" else "for active permission review"}.",
                    eventType = EventType.RESPONSE_ACTION,
                    detectionMethod = DetectionMethod.DETECTED,
                    severity = EventSeverity.INFO,
                    sourceModule = "PermissionAudit",
                    timestampMillis = System.currentTimeMillis(),
                )
            )
            _uiState.update {
                it.copy(
                    statusBanner = if (nextTrusted) {
                        "${app.appName} marked expected."
                    } else {
                        "${app.appName} returned to permission review."
                    },
                )
            }
            refresh()
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun createAppSettingsIntent(packageName: String): Intent =
        scanner.createAppPermissionSettingsIntent(packageName)

    fun createDeveloperOptionsIntent(): Intent =
        scanner.createDeveloperOptionsIntent()

    companion object {
        const val PAGE_SIZE = 20
    }
}

