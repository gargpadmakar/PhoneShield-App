package com.padmakar.phonesehield.ui.screens.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.domain.model.DateRangeFilter
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SortOrder
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.domain.usecase.ObserveActivityHistoryUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ActivityHistoryUiState(
    val selectedEventType: EventType? = null,
    val selectedDateRange: DateRangeFilter = DateRangeFilter.ALL_TIME,
    val sortOrder: SortOrder = SortOrder.NEWEST_FIRST,
    val searchQuery: String = "",
    val events: List<SecurityEvent> = emptyList(),
    val totalMatchingCount: Int = 0,
    val unacknowledgedAlertsCount: Int = 0,
    val hasMore: Boolean = false,
    val selectedEvent: SecurityEvent? = null,
    val selectedEventPhoto: IntruderPhoto? = null,
    val isLoading: Boolean = true,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ActivityHistoryViewModel @Inject constructor(
    private val observeActivityHistory: ObserveActivityHistoryUseCase,
    private val securityRepository: SecurityRepository,
) : ViewModel() {

    private val selectedEventType = MutableStateFlow<EventType?>(null)
    private val selectedDateRange = MutableStateFlow(DateRangeFilter.ALL_TIME)
    private val sortOrder = MutableStateFlow(SortOrder.NEWEST_FIRST)
    private val searchQuery = MutableStateFlow("")
    private val pageLimit = MutableStateFlow(PAGE_SIZE)
    private val selectedEventId = MutableStateFlow<Long?>(null)

    private data class FilterCriteria(
        val eventType: EventType?,
        val dateRange: DateRangeFilter,
        val sortOrder: SortOrder,
        val query: String,
        val limit: Int,
    )

    private val filterCriteriaFlow = combine(
        selectedEventType,
        selectedDateRange,
        sortOrder,
        searchQuery,
        pageLimit,
    ) { type, range, sort, query, limit ->
        FilterCriteria(type, range, sort, query, limit)
    }

    private val selectedDetailFlow = selectedEventId.flatMapLatest { id ->
        if (id == null) {
            flowOf(null to null)
        } else {
            securityRepository.observeEventById(id).flatMapLatest { event ->
                val photoId = event?.relatedPhotoId
                if (photoId == null) {
                    flowOf(event to null)
                } else {
                    securityRepository.observePhotoById(photoId).combine(flowOf(event)) { photo, ev ->
                        ev to photo
                    }
                }
            }
        }
    }

    private val unacknowledgedAlertsFlow = securityRepository.observeSecuritySummary()
        .map { it.unacknowledgedSuspiciousCount }

    val uiState: StateFlow<ActivityHistoryUiState> = filterCriteriaFlow.flatMapLatest { criteria ->
        combine(
            observeActivityHistory.observePaged(
                eventType = criteria.eventType,
                searchQuery = criteria.query,
                dateRange = criteria.dateRange,
                sortOrder = criteria.sortOrder,
                limit = criteria.limit,
            ),
            observeActivityHistory.observeCount(
                eventType = criteria.eventType,
                searchQuery = criteria.query,
                dateRange = criteria.dateRange,
            ),
            unacknowledgedAlertsFlow,
            selectedDetailFlow,
        ) { events, totalCount, unackedAlerts, detail ->
            ActivityHistoryUiState(
                selectedEventType = criteria.eventType,
                selectedDateRange = criteria.dateRange,
                sortOrder = criteria.sortOrder,
                searchQuery = criteria.query,
                events = events,
                totalMatchingCount = totalCount,
                unacknowledgedAlertsCount = unackedAlerts,
                hasMore = events.size < totalCount,
                selectedEvent = detail.first,
                selectedEventPhoto = detail.second,
                isLoading = false,
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ActivityHistoryUiState(),
    )

    fun selectEventType(eventType: EventType?) {
        selectedEventType.value = eventType
        pageLimit.value = PAGE_SIZE
    }

    fun selectDateRange(dateRange: DateRangeFilter) {
        selectedDateRange.value = dateRange
        pageLimit.value = PAGE_SIZE
    }

    fun toggleSortOrder() {
        sortOrder.value = if (sortOrder.value == SortOrder.NEWEST_FIRST) {
            SortOrder.OLDEST_FIRST
        } else {
            SortOrder.NEWEST_FIRST
        }
        pageLimit.value = PAGE_SIZE
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
        pageLimit.value = PAGE_SIZE
    }

    fun loadMoreEvents() {
        pageLimit.value = pageLimit.value + PAGE_SIZE
    }

    fun openEventDetails(eventId: Long) {
        selectedEventId.value = eventId
    }

    fun closeEventDetails() {
        selectedEventId.value = null
    }

    fun acknowledgeEvent(eventId: Long) {
        viewModelScope.launch {
            securityRepository.acknowledgeEvent(eventId)
        }
    }

    fun acknowledgeAllSuspicious() {
        viewModelScope.launch {
            securityRepository.acknowledgeAllSuspiciousEvents()
        }
    }

    fun buildCsvExportText(): String {
        val currentEvents = uiState.value.events
        return buildString {
            appendLine("id,timestamp_utc,event_type,severity,detection_method,title,description,source_module,capture_status,is_acknowledged")
            currentEvents.forEach { event ->
                val row = listOf(
                    event.id.toString(),
                    Instant.ofEpochMilli(event.timestampMillis).toString(),
                    event.eventType.name,
                    event.severity.name,
                    event.detectionMethod.name,
                    csvEscape(event.title),
                    csvEscape(event.description),
                    csvEscape(event.sourceModule),
                    event.captureStatus?.name.orEmpty(),
                    event.isAcknowledged.toString(),
                )
                appendLine(row.joinToString(","))
            }
        }
    }

    private fun csvEscape(raw: String): String {
        val clean = raw.replace('\n', ' ').replace('\r', ' ')
        return "\"${clean.replace("\"", "\"\"")}\""
    }

    companion object {
        const val PAGE_SIZE = 25
    }
}
