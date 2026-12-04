package com.padmakar.phonesehield.ui.screens.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.core.usage.UsageStatsReader
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.ReportPeriod
import com.padmakar.phonesehield.domain.model.SecurityReportSnapshot
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.domain.usecase.CreateReportSnapshotUseCase
import com.padmakar.phonesehield.domain.usecase.DeleteReportSnapshotUseCase
import com.padmakar.phonesehield.domain.usecase.ObserveReportsUseCase
import com.padmakar.phonesehield.domain.usecase.ReportsOverview
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReportsUiState(
    val selectedPeriod: ReportPeriod = ReportPeriod.DAILY,
    val overview: ReportsOverview = ReportsOverview(
        period = ReportPeriod.DAILY,
        summary = SecuritySummary(),
        periodEvents = emptyList(),
        dailyTrends = emptyList(),
        appUsage = emptyList(),
        photos = emptyList(),
        snapshots = emptyList(),
    ),
    val usageLimit: Int = ReportsViewModel.USAGE_PAGE_SIZE,
    val snapshotsLimit: Int = ReportsViewModel.SNAPSHOTS_PAGE_SIZE,
    val hasUsageAccess: Boolean = false,
    val osUnlockCount: Int = 0,
    val isSaving: Boolean = false,
    val isLoading: Boolean = true,
    val selectedSnapshot: SecurityReportSnapshot? = null,
    val statusMessage: String? = null,
) {
    val pagedAppUsage: List<AppUsageRecord>
        get() = overview.appUsage.take(usageLimit)

    val hasMoreAppUsage: Boolean
        get() = overview.appUsage.size > pagedAppUsage.size

    val pagedSnapshots: List<SecurityReportSnapshot>
        get() = overview.snapshots.take(snapshotsLimit)

    val hasMoreSnapshots: Boolean
        get() = overview.snapshots.size > pagedSnapshots.size
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReportsViewModel @Inject constructor(
    private val observeReports: ObserveReportsUseCase,
    private val createReportSnapshot: CreateReportSnapshotUseCase,
    private val deleteReportSnapshot: DeleteReportSnapshotUseCase,
    private val securityRepository: SecurityRepository,
    private val permissionChecker: PermissionStatusChecker,
    private val usageStatsReader: UsageStatsReader,
) : ViewModel() {

    private val selectedPeriod = MutableStateFlow(ReportPeriod.DAILY)
    private val hasUsageAccess = MutableStateFlow(permissionChecker.getSnapshot().hasUsageAccess)
    private val osUnlockCountFlow = MutableStateFlow(0)
    private val isSaving = MutableStateFlow(false)
    private val selectedSnapshot = MutableStateFlow<SecurityReportSnapshot?>(null)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val usageLimitFlow = MutableStateFlow(USAGE_PAGE_SIZE)
    private val snapshotsLimitFlow = MutableStateFlow(SNAPSHOTS_PAGE_SIZE)

    private val limitsAndFlagsFlow = combine(
        combine(hasUsageAccess, osUnlockCountFlow) { usageGranted, osUnlocks -> usageGranted to osUnlocks },
        isSaving,
        selectedSnapshot,
        statusMessage,
        combine(usageLimitFlow, snapshotsLimitFlow) { uLimit, sLimit -> uLimit to sLimit },
    ) { usageMeta, saving, selected, message, limits ->
        ReportsUiControls(usageMeta.first, usageMeta.second, saving, selected, message, limits.first, limits.second)
    }

    val uiState: StateFlow<ReportsUiState> = selectedPeriod.flatMapLatest { period ->
        combine(
            observeReports(period),
            limitsAndFlagsFlow,
        ) { overview, controls ->
            ReportsUiState(
                selectedPeriod = period,
                overview = overview,
                usageLimit = controls.usageLimit,
                snapshotsLimit = controls.snapshotsLimit,
                hasUsageAccess = controls.hasUsageAccess,
                osUnlockCount = controls.osUnlockCount,
                isSaving = controls.isSaving,
                isLoading = false,
                selectedSnapshot = controls.selectedSnapshot,
                statusMessage = controls.statusMessage,
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ReportsUiState(),
    )

    init {
        refreshUsageStats()
    }

    fun selectPeriod(period: ReportPeriod) {
        if (selectedPeriod.value != period) {
            selectedPeriod.value = period
            usageLimitFlow.value = USAGE_PAGE_SIZE
        }
        refreshUsageStats()
    }

    fun loadMoreAppUsage() {
        val total = uiState.value.overview.appUsage.size
        if (usageLimitFlow.value < total) {
            usageLimitFlow.value += USAGE_PAGE_SIZE
        }
    }

    fun loadMoreSnapshots() {
        val total = uiState.value.overview.snapshots.size
        if (snapshotsLimitFlow.value < total) {
            snapshotsLimitFlow.value += SNAPSHOTS_PAGE_SIZE
        }
    }

    fun refreshUsageStats() {
        val granted = permissionChecker.getSnapshot().hasUsageAccess
        hasUsageAccess.value = granted
        if (granted) {
            val days = selectedPeriod.value.days.coerceAtMost(7)
            viewModelScope.launch {
                val detailed = withContext(Dispatchers.IO) {
                    usageStatsReader.readDetailedUsageSnapshot(daysBack = days)
                }
                osUnlockCountFlow.value = detailed.osUnlockCount
                detailed.recordsByDay.forEach { (epochDay, records) ->
                    securityRepository.syncAppUsageRecords(
                        records = records,
                        bucketDateEpochDay = epochDay,
                    )
                }
            }
        }
    }

    fun saveReportSnapshot(customTitle: String? = null) {
        if (isSaving.value) return
        viewModelScope.launch {
            isSaving.value = true
            try {
                val current = uiState.value
                val count = current.overview.snapshots.size + 1
                val period = current.selectedPeriod
                val title = customTitle
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: "${period.label} Audit Snapshot #$count"
                createReportSnapshot(title = title, period = period)
                statusMessage.value = "Saved \"$title\" to audit archive."
            } finally {
                isSaving.value = false
            }
        }
    }

    fun openSnapshotDetails(snapshot: SecurityReportSnapshot) {
        selectedSnapshot.value = snapshot
    }

    fun closeSnapshotDetails() {
        selectedSnapshot.value = null
    }

    fun deleteSnapshot(snapshotId: Long) {
        viewModelScope.launch {
            deleteReportSnapshot(snapshotId)
            if (selectedSnapshot.value?.id == snapshotId) {
                selectedSnapshot.value = null
            }
            statusMessage.value = "Removed audit snapshot from archive."
        }
    }

    fun dismissStatusMessage() {
        statusMessage.value = null
    }

    fun formatShareableAuditText(snapshot: SecurityReportSnapshot): String {
        val formatter = DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm:ss", Locale.getDefault())
        val generatedText = Instant.ofEpochMilli(snapshot.generatedAtMillis)
            .atZone(ZoneId.systemDefault())
            .format(formatter)
        val periodStartText = if (snapshot.periodStartMillis > 0L) {
            Instant.ofEpochMilli(snapshot.periodStartMillis)
                .atZone(ZoneId.systemDefault())
                .format(formatter)
        } else {
            "N/A"
        }
        return buildString {
            appendLine("PhoneShield Security Audit Snapshot")
            appendLine("====================================")
            appendLine("Title: ${snapshot.title}")
            appendLine("Posture: ${snapshot.postureLabel}")
            appendLine("Window: ${snapshot.periodLabel} (Since $periodStartText)")
            appendLine("Generated: $generatedText")
            appendLine("Origin: ${if (snapshot.isAutoGenerated) "Automatic Daily Archive" else "Manual Snapshot"}")
            appendLine()
            appendLine("Breakdown:")
            appendLine("- Total Logged Events: ${snapshot.totalEventsCount}")
            appendLine("- Successful Unlocks: ${snapshot.unlockCount}")
            appendLine("- Failed Auth Attempts: ${snapshot.failedAuthCount}")
            appendLine("- Screen ON / OFF: ${snapshot.screenOnCount} / ${snapshot.screenOffCount}")
            appendLine("- Suspicious Incidents: ${snapshot.suspiciousEventsCount}")
            appendLine("- Intruder Vault Photos: ${snapshot.intruderCapturesCount}")
            appendLine("- Tracked Foreground Apps: ${snapshot.appUsageCount}")
            if (snapshot.summaryNotes.isNotBlank()) {
                appendLine()
                appendLine("Notes: ${snapshot.summaryNotes}")
            }
        }
    }

    private data class ReportsUiControls(
        val hasUsageAccess: Boolean,
        val osUnlockCount: Int,
        val isSaving: Boolean,
        val selectedSnapshot: SecurityReportSnapshot?,
        val statusMessage: String?,
        val usageLimit: Int,
        val snapshotsLimit: Int,
    )

    companion object {
        const val USAGE_PAGE_SIZE = 10
        const val SNAPSHOTS_PAGE_SIZE = 10
    }
}
