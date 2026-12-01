package com.padmakar.phonesehield.ui.screens.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.core.usage.UsageStatsReader
import com.padmakar.phonesehield.domain.model.ReportPeriod
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.domain.usecase.CreateReportSnapshotUseCase
import com.padmakar.phonesehield.domain.usecase.ObserveReportsUseCase
import com.padmakar.phonesehield.domain.usecase.ReportsOverview
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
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
    val hasUsageAccess: Boolean = false,
    val isSaving: Boolean = false,
    val isLoading: Boolean = true,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReportsViewModel @Inject constructor(
    private val observeReports: ObserveReportsUseCase,
    private val createReportSnapshot: CreateReportSnapshotUseCase,
    private val securityRepository: SecurityRepository,
    private val permissionChecker: PermissionStatusChecker,
    private val usageStatsReader: UsageStatsReader,
) : ViewModel() {

    private val selectedPeriod = MutableStateFlow(ReportPeriod.DAILY)
    private val hasUsageAccess = MutableStateFlow(permissionChecker.getSnapshot().hasUsageAccess)
    private val isSaving = MutableStateFlow(false)

    val uiState: StateFlow<ReportsUiState> = selectedPeriod.flatMapLatest { period ->
        combine(
            observeReports(period),
            hasUsageAccess,
            isSaving,
        ) { overview, usageGranted, saving ->
            ReportsUiState(
                selectedPeriod = period,
                overview = overview,
                hasUsageAccess = usageGranted,
                isSaving = saving,
                isLoading = false,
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
        selectedPeriod.value = period
        refreshUsageStats()
    }

    fun refreshUsageStats() {
        val granted = permissionChecker.getSnapshot().hasUsageAccess
        hasUsageAccess.value = granted
        if (granted) {
            val days = selectedPeriod.value.days.coerceAtMost(7)
            viewModelScope.launch {
                val records = withContext(Dispatchers.IO) {
                    usageStatsReader.readUsageRecords(daysBack = days)
                }
                securityRepository.syncAppUsageRecords(
                    records = records,
                    bucketDateEpochDay = LocalDate.now().toEpochDay(),
                )
            }
        }
    }

    fun saveReportSnapshot() {
        if (isSaving.value) return
        viewModelScope.launch {
            isSaving.value = true
            try {
                val count = uiState.value.overview.snapshots.size + 1
                val periodLabel = uiState.value.selectedPeriod.label
                createReportSnapshot("$periodLabel Audit Snapshot #$count")
            } finally {
                isSaving.value = false
            }
        }
    }
}
