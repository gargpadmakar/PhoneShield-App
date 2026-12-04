package com.padmakar.phonesehield.ui.screens.screentime

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.core.usage.UsageStatsReader
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.AppUsageSessionLog
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.ReportPeriod
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ScreenTimeLogTab(val label: String) {
    APPS_BREAKDOWN("By App"),
    SESSION_TIMELINE("Session Log"),
}

data class AppScreenTimeBreakdownItem(
    val record: AppUsageRecord,
    val sessionCount: Int,
    val sharePercent: Int,
)

data class ScreenTimeDetailUiState(
    val isLoading: Boolean = true,
    val hasUsageAccess: Boolean = false,
    val selectedPeriod: ReportPeriod = ReportPeriod.DAILY,
    val selectedTab: ScreenTimeLogTab = ScreenTimeLogTab.APPS_BREAKDOWN,
    val searchQuery: String = "",
    val selectedPackageFilter: String? = null,
    val selectedAppFilterName: String? = null,
    val totalScreenTimeMillis: Long = 0L,
    val totalOpensCount: Int = 0,
    val unlockCount: Int = 0,
    val appBreakdowns: List<AppScreenTimeBreakdownItem> = emptyList(),
    val sessionLogs: List<AppUsageSessionLog> = emptyList(),
    val appsLimit: Int = ScreenTimeDetailViewModel.APPS_PAGE_SIZE,
    val sessionsLimit: Int = ScreenTimeDetailViewModel.SESSIONS_PAGE_SIZE,
)

@HiltViewModel
class ScreenTimeDetailViewModel @Inject constructor(
    private val usageStatsReader: UsageStatsReader,
    private val permissionChecker: PermissionStatusChecker,
    private val securityRepository: SecurityRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScreenTimeDetailUiState())
    val uiState: StateFlow<ScreenTimeDetailUiState> = _uiState.asStateFlow()

    init {
        refresh(ReportPeriod.DAILY)
    }

    fun refresh(period: ReportPeriod = _uiState.value.selectedPeriod) {
        viewModelScope.launch {
            val shouldShowLoading = _uiState.value.appBreakdowns.isEmpty() ||
                _uiState.value.selectedPeriod != period
            _uiState.update {
                it.copy(
                    isLoading = shouldShowLoading,
                    selectedPeriod = period,
                )
            }
            val hasAccess = permissionChecker.getSnapshot().hasUsageAccess
            if (!hasAccess) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        hasUsageAccess = false,
                        totalScreenTimeMillis = 0L,
                        totalOpensCount = 0,
                        appBreakdowns = emptyList(),
                        sessionLogs = emptyList(),
                    )
                }
                return@launch
            }

            val zone = ZoneId.systemDefault()
            val sinceMillis = LocalDate.now(zone)
                .minusDays((period.days - 1).toLong())
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()

            val (snapshot, roomUnlocksInPeriod) = withContext(Dispatchers.IO) {
                val detailed = usageStatsReader.readDetailedUsageSnapshot(daysBack = period.days)
                detailed.recordsByDay.forEach { (epochDay, dayRecords) ->
                    securityRepository.syncAppUsageRecords(dayRecords, epochDay)
                }
                val periodEvents = securityRepository.observeEventsSince(sinceMillis).first()
                val unlocks = periodEvents.count { it.eventType == EventType.DEVICE_UNLOCK }
                detailed to unlocks
            }
            val unlocksInPeriod = maxOf(roomUnlocksInPeriod, snapshot.osUnlockCount)

            val aggregatedApps = snapshot.recordsByDay.values
                .flatten()
                .filterNot { it.packageName == SELF_PACKAGE_NAME }
                .groupBy { it.packageName }
                .map { (_, records) ->
                    val latest = records.maxByOrNull { it.lastTimeUsedMillis } ?: records.first()
                    latest.copy(usageDurationMillis = records.sumOf { it.usageDurationMillis })
                }
                .sortedByDescending { it.usageDurationMillis }

            val totalMillis = aggregatedApps.sumOf { it.usageDurationMillis }
            val safeTotal = totalMillis.coerceAtLeast(1L)
            val breakdowns = aggregatedApps.map { record ->
                val sessionCountForApp = snapshot.sessions.count { it.packageName == record.packageName }
                val opens = (snapshot.launchCountsByPackage[record.packageName] ?: sessionCountForApp)
                    .coerceAtLeast(if (sessionCountForApp > 0) 1 else 0)
                val pct = ((record.usageDurationMillis * 100f) / safeTotal).toInt().coerceIn(0, 100)
                AppScreenTimeBreakdownItem(
                    record = record,
                    sessionCount = opens,
                    sharePercent = pct,
                )
            }
            val totalOpens = breakdowns.sumOf { it.sessionCount }

            _uiState.update {
                it.copy(
                    isLoading = false,
                    hasUsageAccess = true,
                    totalScreenTimeMillis = totalMillis,
                    totalOpensCount = totalOpens,
                    unlockCount = unlocksInPeriod,
                    appBreakdowns = breakdowns,
                    sessionLogs = snapshot.sessions,
                )
            }
        }
    }

    fun selectPeriod(period: ReportPeriod) {
        if (period != _uiState.value.selectedPeriod) {
            _uiState.update {
                it.copy(
                    appsLimit = APPS_PAGE_SIZE,
                    sessionsLimit = SESSIONS_PAGE_SIZE,
                )
            }
            refresh(period)
        }
    }

    fun selectTab(tab: ScreenTimeLogTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update {
            it.copy(
                searchQuery = query,
                appsLimit = APPS_PAGE_SIZE,
                sessionsLimit = SESSIONS_PAGE_SIZE,
            )
        }
    }

    fun inspectAppSessions(packageName: String, appName: String) {
        _uiState.update {
            it.copy(
                selectedPackageFilter = packageName,
                selectedAppFilterName = appName,
                selectedTab = ScreenTimeLogTab.SESSION_TIMELINE,
                sessionsLimit = SESSIONS_PAGE_SIZE,
            )
        }
    }

    fun clearPackageFilter() {
        _uiState.update {
            it.copy(
                selectedPackageFilter = null,
                selectedAppFilterName = null,
                sessionsLimit = SESSIONS_PAGE_SIZE,
            )
        }
    }

    fun loadMoreApps() {
        _uiState.update { it.copy(appsLimit = it.appsLimit + APPS_PAGE_SIZE) }
    }

    fun loadMoreSessions() {
        _uiState.update { it.copy(sessionsLimit = it.sessionsLimit + SESSIONS_PAGE_SIZE) }
    }

    fun buildCsvLogText(): String {
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
            .withZone(ZoneId.systemDefault())
        val state = _uiState.value
        val builder = StringBuilder()
        builder.appendLine("Type,App Name,Package Name,Start / Last Used,End Time,Duration (sec),Share / Notes")
        if (state.selectedTab == ScreenTimeLogTab.APPS_BREAKDOWN) {
            state.appBreakdowns.forEach { item ->
                val sec = item.record.usageDurationMillis / 1_000L
                val lastUsed = if (item.record.lastTimeUsedMillis > 0L) {
                    formatter.format(Instant.ofEpochMilli(item.record.lastTimeUsedMillis))
                } else {
                    "N/A"
                }
                builder.appendLine(
                    "APP_SUMMARY,\"${item.record.appName.replace("\"", "\"\"")}\"," +
                        "\"${item.record.packageName}\",\"$lastUsed\",,${sec}," +
                        "\"${item.sharePercent}% share (${item.sessionCount} opens)\""
                )
            }
        } else {
            val filteredSessions = state.sessionLogs.filter { session ->
                (state.selectedPackageFilter == null || session.packageName == state.selectedPackageFilter) &&
                    (state.searchQuery.isBlank() ||
                        session.appName.contains(state.searchQuery, ignoreCase = true) ||
                        session.packageName.contains(state.searchQuery, ignoreCase = true))
            }
            filteredSessions.forEach { session ->
                val startStr = formatter.format(Instant.ofEpochMilli(session.startTimeMillis))
                val endStr = formatter.format(Instant.ofEpochMilli(session.endTimeMillis))
                val sec = session.durationMillis / 1_000L
                builder.appendLine(
                    "SESSION,\"${session.appName.replace("\"", "\"\"")}\"," +
                        "\"${session.packageName}\",\"$startStr\",\"$endStr\",${sec},Foreground Session"
                )
            }
        }
        return builder.toString()
    }

    companion object {
        const val APPS_PAGE_SIZE = 20
        const val SESSIONS_PAGE_SIZE = 30
        const val SELF_PACKAGE_NAME = "com.padmakar.phonesehield"
    }
}
