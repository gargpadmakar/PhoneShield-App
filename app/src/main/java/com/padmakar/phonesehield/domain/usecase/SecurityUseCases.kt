package com.padmakar.phonesehield.domain.usecase

import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.DailyTrendPoint
import com.padmakar.phonesehield.domain.model.DateRangeFilter
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.ReportPeriod
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SecurityReportSnapshot
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.model.SortOrder
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class ObserveActivityHistoryUseCase @Inject constructor(
    private val securityRepository: SecurityRepository,
) {
    operator fun invoke(
        eventType: EventType? = null,
        searchQuery: String = "",
        dateRange: DateRangeFilter = DateRangeFilter.ALL_TIME,
        sortOrder: SortOrder = SortOrder.NEWEST_FIRST,
    ): Flow<List<SecurityEvent>> = securityRepository.observeFilteredEvents(
        eventType = eventType,
        searchQuery = searchQuery,
        dateRange = dateRange,
        sortOrder = sortOrder,
    )

    fun observePaged(
        eventType: EventType? = null,
        searchQuery: String = "",
        dateRange: DateRangeFilter = DateRangeFilter.ALL_TIME,
        sortOrder: SortOrder = SortOrder.NEWEST_FIRST,
        limit: Int = 25,
    ): Flow<List<SecurityEvent>> = securityRepository.observeFilteredEventsPaged(
        eventType = eventType,
        searchQuery = searchQuery,
        dateRange = dateRange,
        sortOrder = sortOrder,
        limit = limit,
    )

    fun observeCount(
        eventType: EventType? = null,
        searchQuery: String = "",
        dateRange: DateRangeFilter = DateRangeFilter.ALL_TIME,
    ): Flow<Int> = securityRepository.observeFilteredEventsCount(
        eventType = eventType,
        searchQuery = searchQuery,
        dateRange = dateRange,
    )
}

class ObserveIntruderGalleryUseCase @Inject constructor(
    private val securityRepository: SecurityRepository,
) {
    operator fun invoke(): Flow<List<IntruderPhoto>> = securityRepository.observeIntruderPhotos()
}

data class DailyScreenTimePoint(
    val label: String,
    val epochDay: Long,
    val durationMillis: Long,
)

data class ReportsOverview(
    val period: ReportPeriod,
    val summary: SecuritySummary,
    val periodEvents: List<SecurityEvent>,
    val dailyTrends: List<DailyTrendPoint>,
    val appUsage: List<AppUsageRecord>,
    val photos: List<IntruderPhoto>,
    val snapshots: List<SecurityReportSnapshot>,
    val dailyScreenTime: List<DailyScreenTimePoint> = emptyList(),
    val totalPeriodScreenTimeMillis: Long = 0L,
)

class ObserveReportsUseCase @Inject constructor(
    private val securityRepository: SecurityRepository,
) {
    private val dayLabelFormatter = DateTimeFormatter.ofPattern("MM/dd", Locale.getDefault())

    operator fun invoke(period: ReportPeriod): Flow<ReportsOverview> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startDate = today.minusDays((period.days - 1).toLong())
        val sinceMillis = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val sinceEpochDay = startDate.toEpochDay()

        val dataFlow = combine(
            securityRepository.observeSecuritySummary(),
            securityRepository.observeEventsSince(sinceMillis),
            securityRepository.observeAppUsageRecords(sinceEpochDay),
        ) { summary, events, usage ->
            Triple(summary, events, usage)
        }

        val vaultFlow = combine(
            securityRepository.observeIntruderPhotos(),
            securityRepository.observeReports(),
        ) { photos, snapshots ->
            photos to snapshots
        }

        return combine(dataFlow, vaultFlow) { data, vault ->
            val events = data.second
            val eventsByDay = events.groupBy { event ->
                Instant.ofEpochMilli(event.timestampMillis).atZone(zone).toLocalDate().toEpochDay()
            }

            val bucketDays = period.days.coerceAtMost(7)
            val trendStart = today.minusDays((bucketDays - 1).toLong())
            val trends = (0 until bucketDays).map { offset ->
                val date = trendStart.plusDays(offset.toLong())
                val dayEvents = eventsByDay[date.toEpochDay()].orEmpty()
                DailyTrendPoint(
                    label = date.format(dayLabelFormatter),
                    epochDay = date.toEpochDay(),
                    failedAuthCount = dayEvents.count { it.eventType == EventType.FAILED_AUTH },
                    unlockCount = dayEvents.count { it.eventType == EventType.DEVICE_UNLOCK },
                    screenEventsCount = dayEvents.count {
                        it.eventType == EventType.SCREEN_ON || it.eventType == EventType.SCREEN_OFF
                    },
                )
            }

            val filteredUsage = data.third.filterNot { it.packageName == "com.padmakar.phonesehield" }
            val aggregatedUsage = filteredUsage
                .groupBy { it.packageName }
                .map { (pkg, records) ->
                    val latest = records.maxByOrNull { it.lastTimeUsedMillis } ?: records.first()
                    latest.copy(
                        usageDurationMillis = records.sumOf { it.usageDurationMillis }
                    )
                }
                .sortedByDescending { it.usageDurationMillis }

            val usageByDay = filteredUsage.groupBy { it.bucketDateEpochDay }
            val dailyScreenTime = (0 until bucketDays).map { offset ->
                val date = trendStart.plusDays(offset.toLong())
                val dayRecords = usageByDay[date.toEpochDay()].orEmpty()
                DailyScreenTimePoint(
                    label = date.format(dayLabelFormatter),
                    epochDay = date.toEpochDay(),
                    durationMillis = dayRecords.sumOf { it.usageDurationMillis },
                )
            }
            val totalScreenTimeMillis = aggregatedUsage.sumOf { it.usageDurationMillis }

            ReportsOverview(
                period = period,
                summary = data.first,
                periodEvents = events,
                dailyTrends = trends,
                appUsage = aggregatedUsage,
                photos = vault.first.filter { it.timestampMillis >= sinceMillis },
                snapshots = vault.second,
                dailyScreenTime = dailyScreenTime,
                totalPeriodScreenTimeMillis = totalScreenTimeMillis,
            )
        }
    }
}

class CreateReportSnapshotUseCase @Inject constructor(
    private val securityRepository: SecurityRepository,
) {
    suspend operator fun invoke(
        title: String,
        period: ReportPeriod = ReportPeriod.DAILY,
    ): Long = securityRepository.createReportSnapshot(
        title = title,
        period = period,
    )
}

class DeleteReportSnapshotUseCase @Inject constructor(
    private val securityRepository: SecurityRepository,
) {
    suspend operator fun invoke(reportId: Long) =
        securityRepository.deleteReportSnapshot(reportId)
}
