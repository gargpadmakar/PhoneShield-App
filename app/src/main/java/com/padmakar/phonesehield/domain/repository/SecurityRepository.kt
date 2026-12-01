package com.padmakar.phonesehield.domain.repository

import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.DateRangeFilter
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.MonitoringConfiguration
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SecurityReportSnapshot
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.model.SortOrder
import kotlinx.coroutines.flow.Flow

interface SecurityRepository {
    fun observeSecuritySummary(): Flow<SecuritySummary>

    fun observeRecentEvents(limit: Int = 6): Flow<List<SecurityEvent>>

    fun observeFilteredEvents(
        eventType: EventType? = null,
        searchQuery: String = "",
        dateRange: DateRangeFilter = DateRangeFilter.ALL_TIME,
        sortOrder: SortOrder = SortOrder.NEWEST_FIRST,
    ): Flow<List<SecurityEvent>>

    fun observeEventsSince(sinceMillis: Long): Flow<List<SecurityEvent>>

    fun observeEventById(eventId: Long): Flow<SecurityEvent?>

    fun observeIntruderPhotos(): Flow<List<IntruderPhoto>>

    fun observeUnlockAndCaptureEvents(): Flow<List<SecurityEvent>>

    fun observePhotoById(photoId: Long): Flow<IntruderPhoto?>

    fun observeAppUsageRecords(sinceEpochDay: Long): Flow<List<AppUsageRecord>>

    fun observeMonitoringConfiguration(): Flow<MonitoringConfiguration>

    fun observeReports(): Flow<List<SecurityReportSnapshot>>

    suspend fun getMonitoringConfiguration(): MonitoringConfiguration

    suspend fun recordSecurityEvent(event: SecurityEvent): Long

    suspend fun recordIntruderPhotoWithEvent(
        photo: IntruderPhoto,
        event: SecurityEvent,
    ): Pair<Long, Long>

    suspend fun syncAppUsageRecords(records: List<AppUsageRecord>, bucketDateEpochDay: Long)

    suspend fun updateMonitoringStarted(startedAtMillis: Long)

    suspend fun updateMonitoringStopped(stoppedAtMillis: Long)

    suspend fun updateIntruderConsent(granted: Boolean)

    suspend fun updateRetentionDays(days: Int)

    suspend fun acknowledgeEvent(eventId: Long)

    suspend fun markPhotoReviewed(photoId: Long)

    suspend fun deleteIntruderPhoto(photoId: Long): String?

    suspend fun deleteAllIntruderPhotos(): List<String>

    suspend fun createReportSnapshot(title: String): Long

    suspend fun enforceRetentionCleanup(cutoffMillis: Long, cutoffEpochDay: Long): List<String>

    suspend fun clearAllEvents()

    suspend fun clearAllReports()

    suspend fun clearAllAppData(): List<String>
}
