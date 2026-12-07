package com.padmakar.phonesehield.data.repository

import androidx.room.withTransaction
import com.padmakar.phonesehield.data.local.PhoneShieldDatabase
import com.padmakar.phonesehield.data.local.dao.AppUsageRecordDao
import com.padmakar.phonesehield.data.local.dao.FaceClusteringDao
import com.padmakar.phonesehield.data.local.dao.IntruderPhotoDao
import com.padmakar.phonesehield.data.local.dao.MonitoringConfigurationDao
import com.padmakar.phonesehield.data.local.dao.NetworkTelemetryDao
import com.padmakar.phonesehield.data.local.dao.SecurityEventDao
import com.padmakar.phonesehield.data.local.dao.SecurityReportDao
import com.padmakar.phonesehield.data.local.entity.MonitoringConfigurationEntity
import com.padmakar.phonesehield.data.local.entity.SecurityReportEntity
import com.padmakar.phonesehield.data.mapper.toDomain
import com.padmakar.phonesehield.data.mapper.toEntity
import com.padmakar.phonesehield.domain.model.AppNetworkBaseline
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.DateRangeFilter
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.MonitoringConfiguration
import com.padmakar.phonesehield.domain.model.NetworkAnomaly
import com.padmakar.phonesehield.domain.model.NetworkDataSample
import com.padmakar.phonesehield.domain.model.NetworkGuardSummary
import com.padmakar.phonesehield.domain.model.ReportPeriod
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SecurityReportSnapshot
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.model.SortOrder
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class SecurityRepositoryImpl @Inject constructor(
    private val database: PhoneShieldDatabase,
    private val securityEventDao: SecurityEventDao,
    private val intruderPhotoDao: IntruderPhotoDao,
    private val appUsageRecordDao: AppUsageRecordDao,
    private val monitoringConfigurationDao: MonitoringConfigurationDao,
    private val securityReportDao: SecurityReportDao,
    private val networkTelemetryDao: NetworkTelemetryDao,
    private val faceClusteringDao: FaceClusteringDao,
) : SecurityRepository {

    override fun observeSecuritySummary(): Flow<SecuritySummary> {
        val countsPartA = combine(
            securityEventDao.observeTotalEventsCount(),
            securityEventDao.observeFailedAuthCount(),
            securityEventDao.observeUnlockCount(),
            securityEventDao.observeScreenOnCount(),
            securityEventDao.observeScreenOffCount(),
        ) { total, failedAuth, unlocks, screenOn, screenOff ->
            EventCountsPart(total, failedAuth, unlocks, screenOn, screenOff)
        }

        val countsPartB = combine(
            securityEventDao.observeSuspiciousEventsCount(),
            securityEventDao.observeUnacknowledgedSuspiciousEventsCount(),
            intruderPhotoDao.observeTotalPhotosCount(),
            intruderPhotoDao.observeUnreviewedPhotosCount(),
            securityReportDao.observeTotalReportsCount(),
            securityEventDao.observeLatestSuspiciousEvent(),
            securityEventDao.observeLatestEventTimestamp(),
        ) { arr ->
            @Suppress("UNCHECKED_CAST")
            val suspicious = arr[0] as Int
            val unacknowledged = arr[1] as Int
            val totalPhotos = arr[2] as Int
            val unreviewedPhotos = arr[3] as Int
            val reports = arr[4] as Int
            val latestSuspicious = (arr[5] as? com.padmakar.phonesehield.data.local.entity.SecurityEventEntity)?.toDomain()
            val latestTimestamp = arr[6] as Long?
            VaultCountsPart(suspicious, unacknowledged, totalPhotos, unreviewedPhotos, reports, latestSuspicious, latestTimestamp)
        }

        return combine(countsPartA, countsPartB) { a, b ->
            SecuritySummary(
                totalEventsCount = a.total,
                failedAuthCount = a.failedAuth,
                unlockCount = a.unlocks,
                screenOnCount = a.screenOn,
                screenOffCount = a.screenOff,
                suspiciousEventsCount = b.suspicious,
                unacknowledgedSuspiciousCount = b.unacknowledged,
                intruderPhotoCount = b.totalPhotos,
                unreviewedPhotoCount = b.unreviewedPhotos,
                totalReportsCount = b.reports,
                lastSuspiciousEvent = b.latestSuspicious,
                lastEventTimestampMillis = b.latestTimestamp,
            )
        }
    }

    override fun observeRecentEvents(limit: Int): Flow<List<SecurityEvent>> =
        securityEventDao.observeRecentEvents(limit).map { list -> list.map { it.toDomain() } }

    override fun observeFilteredEvents(
        eventType: EventType?,
        searchQuery: String,
        dateRange: DateRangeFilter,
        sortOrder: SortOrder,
    ): Flow<List<SecurityEvent>> {
        val sinceMillis = computeSinceMillis(dateRange)
        return securityEventDao.observeFilteredEvents(
            eventType = eventType,
            query = searchQuery.trim(),
            sinceMillis = sinceMillis,
            newestFirst = sortOrder == SortOrder.NEWEST_FIRST,
        ).map { list -> list.map { it.toDomain() } }
    }

    override fun observeFilteredEventsPaged(
        eventType: EventType?,
        searchQuery: String,
        dateRange: DateRangeFilter,
        sortOrder: SortOrder,
        limit: Int,
    ): Flow<List<SecurityEvent>> {
        val sinceMillis = computeSinceMillis(dateRange)
        return securityEventDao.observeFilteredEventsPaged(
            eventType = eventType,
            query = searchQuery.trim(),
            sinceMillis = sinceMillis,
            newestFirst = sortOrder == SortOrder.NEWEST_FIRST,
            limit = limit.coerceAtLeast(1),
        ).map { list -> list.map { it.toDomain() } }
    }

    override fun observeFilteredEventsCount(
        eventType: EventType?,
        searchQuery: String,
        dateRange: DateRangeFilter,
    ): Flow<Int> = securityEventDao.observeFilteredEventsCount(
        eventType = eventType,
        query = searchQuery.trim(),
        sinceMillis = computeSinceMillis(dateRange),
    )

    private fun computeSinceMillis(dateRange: DateRangeFilter): Long {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        return when (dateRange) {
            DateRangeFilter.ALL_TIME -> 0L
            DateRangeFilter.TODAY -> today.atStartOfDay(zone).toInstant().toEpochMilli()
            DateRangeFilter.LAST_7_DAYS -> today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
            DateRangeFilter.LAST_30_DAYS -> today.minusDays(29).atStartOfDay(zone).toInstant().toEpochMilli()
        }
    }

    override fun observeEventsSince(sinceMillis: Long): Flow<List<SecurityEvent>> =
        securityEventDao.observeEventsSince(sinceMillis).map { list -> list.map { it.toDomain() } }

    override fun observeUnlockCountSince(sinceMillis: Long): Flow<Int> =
        securityEventDao.observeUnlockCountSince(sinceMillis)

    override fun observeEventById(eventId: Long): Flow<SecurityEvent?> =
        securityEventDao.observeEventById(eventId).map { it?.toDomain() }

    override fun observeIntruderPhotos(): Flow<List<IntruderPhoto>> =
        intruderPhotoDao.observeAllPhotos().map { list -> list.map { it.toDomain() } }

    override fun observeUnlockAndCaptureEvents(): Flow<List<SecurityEvent>> =
        securityEventDao.observeUnlockAndCaptureEvents().map { list -> list.map { it.toDomain() } }

    override fun observePhotoById(photoId: Long): Flow<IntruderPhoto?> =
        intruderPhotoDao.observePhotoById(photoId).map { it?.toDomain() }

    override fun observeAppUsageRecords(sinceEpochDay: Long): Flow<List<AppUsageRecord>> =
        appUsageRecordDao.observeUsageSince(sinceEpochDay).map { list ->
            list.filterNot { it.packageName == SELF_PACKAGE_NAME }.map { it.toDomain() }
        }

    override fun observeMonitoringConfiguration(): Flow<MonitoringConfiguration> =
        monitoringConfigurationDao.observeConfig().map { it?.toDomain() ?: MonitoringConfiguration() }

    override fun observeReports(): Flow<List<SecurityReportSnapshot>> =
        securityReportDao.observeAllReports().map { list -> list.map { it.toDomain() } }

    override suspend fun getMonitoringConfiguration(): MonitoringConfiguration =
        monitoringConfigurationDao.getConfig()?.toDomain() ?: MonitoringConfiguration()

    override suspend fun recordSecurityEvent(event: SecurityEvent): Long =
        securityEventDao.insertEvent(event.toEntity())

    override suspend fun recordIntruderPhotoWithEvent(
        photo: IntruderPhoto,
        event: SecurityEvent,
    ): Pair<Long, Long> = database.withTransaction {
        val eventId = securityEventDao.insertEvent(
            event.copy(
                captureStatus = com.padmakar.phonesehield.domain.model.CaptureStatus.CAPTURED,
                captureFailureReason = null,
                photoPath = photo.filePath,
            ).toEntity()
        )
        val photoId = intruderPhotoDao.insertPhoto(photo.copy(eventId = eventId).toEntity())
        securityEventDao.updatePhotoAssociation(
            eventId = eventId,
            photoId = photoId,
            photoPath = photo.filePath,
        )
        photoId to eventId
    }

    override suspend fun syncAppUsageRecords(
        records: List<AppUsageRecord>,
        bucketDateEpochDay: Long,
    ) = database.withTransaction {
        appUsageRecordDao.deleteBucket(bucketDateEpochDay)
        val filtered = records.filterNot { it.packageName == SELF_PACKAGE_NAME }
        if (filtered.isNotEmpty()) {
            appUsageRecordDao.upsertRecords(filtered.map { it.toEntity() })
        }
    }

    override suspend fun updateMonitoringStarted(startedAtMillis: Long) = database.withTransaction {
        val current = monitoringConfigurationDao.getConfig() ?: MonitoringConfigurationEntity()
        if (!current.isMonitoringEnabled) {
            monitoringConfigurationDao.upsertConfig(
                current.copy(
                    isMonitoringEnabled = true,
                    monitoringStartedAtMillis = startedAtMillis,
                    updatedAtMillis = startedAtMillis,
                )
            )
        }
    }

    override suspend fun updateMonitoringStopped(stoppedAtMillis: Long) = database.withTransaction {
        val current = monitoringConfigurationDao.getConfig() ?: MonitoringConfigurationEntity()
        val sessionElapsed = current.monitoringStartedAtMillis
            ?.takeIf { current.isMonitoringEnabled && stoppedAtMillis > it }
            ?.let { stoppedAtMillis - it }
            ?: 0L
        monitoringConfigurationDao.upsertConfig(
            current.copy(
                isMonitoringEnabled = false,
                monitoringStartedAtMillis = null,
                totalAccumulatedMonitoringMillis = current.totalAccumulatedMonitoringMillis + sessionElapsed,
                lastStoppedAtMillis = stoppedAtMillis,
                updatedAtMillis = stoppedAtMillis,
            )
        )
    }

    override suspend fun updateIntruderConsent(granted: Boolean) = database.withTransaction {
        val current = monitoringConfigurationDao.getConfig() ?: MonitoringConfigurationEntity()
        monitoringConfigurationDao.upsertConfig(
            current.copy(
                intruderConsentGranted = granted,
                updatedAtMillis = System.currentTimeMillis(),
            )
        )
    }

    override suspend fun updateRetentionDays(days: Int) = database.withTransaction {
        val current = monitoringConfigurationDao.getConfig() ?: MonitoringConfigurationEntity()
        monitoringConfigurationDao.upsertConfig(
            current.copy(
                retentionDays = days.coerceIn(7, 365),
                updatedAtMillis = System.currentTimeMillis(),
            )
        )
    }

    override suspend fun acknowledgeEvent(eventId: Long) {
        securityEventDao.acknowledgeEvent(eventId)
    }

    override suspend fun acknowledgeAllSuspiciousEvents() {
        securityEventDao.acknowledgeAllSuspiciousEvents()
    }

    override suspend fun markPhotoReviewed(photoId: Long) {
        intruderPhotoDao.markPhotoReviewed(photoId)
    }

    override suspend fun deleteIntruderPhoto(photoId: Long): String? = database.withTransaction {
        val path = intruderPhotoDao.getFilePathById(photoId)
        securityEventDao.clearPhotoReferenceByPhotoId(
            photoId = photoId,
            reason = "Photo deleted by user from Intruder Vault.",
        )
        intruderPhotoDao.deletePhotoById(photoId)
        path
    }

    override suspend fun deleteAllIntruderPhotos(): List<String> = database.withTransaction {
        val paths = intruderPhotoDao.getAllFilePaths()
        securityEventDao.clearAllPhotoReferences(
            reason = "All intruder vault photos deleted by user.",
        )
        faceClusteringDao.clearAllEmbeddings()
        faceClusteringDao.clearAllPersons()
        intruderPhotoDao.clearAllPhotos()
        paths
    }

    override suspend fun createReportSnapshot(
        title: String,
        period: ReportPeriod,
        isAutoGenerated: Boolean,
    ): Long = database.withTransaction {
        insertPeriodSnapshot(
            title = title,
            period = period,
            isAutoGenerated = isAutoGenerated,
        )
    }

    override suspend fun deleteReportSnapshot(reportId: Long) {
        securityReportDao.deleteReportById(reportId)
    }

    override suspend fun ensureDailyAutoSnapshotIfEligible(): Boolean = database.withTransaction {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todayStartMillis = today.atStartOfDay(zone).toInstant().toEpochMilli()
        if (securityReportDao.getLatestReportSince(todayStartMillis, isAutoGenerated = true) != null) {
            return@withTransaction false
        }
        val allEvents = securityEventDao.getTotalEventsCount()
        val allPhotos = intruderPhotoDao.getTotalPhotosCount()
        val config = monitoringConfigurationDao.getConfig()
        val hasRealActivity = allEvents > 0 ||
            allPhotos > 0 ||
            config?.isMonitoringEnabled == true ||
            (config?.totalAccumulatedMonitoringMillis ?: 0L) > 0L
        if (!hasRealActivity) {
            return@withTransaction false
        }
        insertPeriodSnapshot(
            title = "Daily Auto Audit • $today",
            period = ReportPeriod.DAILY,
            isAutoGenerated = true,
        )
        true
    }

    private suspend fun insertPeriodSnapshot(
        title: String,
        period: ReportPeriod,
        isAutoGenerated: Boolean,
    ): Long {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startDate = today.minusDays((period.days - 1).toLong())
        val sinceMillis = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val sinceEpochDay = startDate.toEpochDay()
        val now = System.currentTimeMillis()

        val totalEvents = securityEventDao.getTotalEventsCountSince(sinceMillis)
        val unlockCount = securityEventDao.getCountByTypeSince(EventType.DEVICE_UNLOCK, sinceMillis)
        val failedAuthCount = securityEventDao.getCountByTypeSince(EventType.FAILED_AUTH, sinceMillis)
        val screenOnCount = securityEventDao.getCountByTypeSince(EventType.SCREEN_ON, sinceMillis)
        val screenOffCount = securityEventDao.getCountByTypeSince(EventType.SCREEN_OFF, sinceMillis)
        val suspiciousEvents = securityEventDao.getSuspiciousEventsCountSince(sinceMillis)
        val totalPhotos = intruderPhotoDao.getPhotosCountSince(sinceMillis)
        val appUsageCount = appUsageRecordDao.getDistinctAppsCountSince(sinceEpochDay)
        val config = monitoringConfigurationDao.getConfig()
        val activeElapsed = config?.monitoringStartedAtMillis
            ?.takeIf { config.isMonitoringEnabled && now > it }
            ?.let { now - it }
            ?: 0L
        val monitoringDurationMillis = (config?.totalAccumulatedMonitoringMillis ?: 0L) + activeElapsed

        val postureLabel = when {
            suspiciousEvents > 0 || totalPhotos > 0 -> "Attention Required"
            totalEvents > 0 -> "Active Ledger"
            else -> "Baseline Clean"
        }

        val sourceLabel = if (isAutoGenerated) "WorkManager daily schedule" else "Manual report archive"
        val summaryNotes = buildString {
            append("${period.label} window (${period.days}d) archived via $sourceLabel. ")
            append("Recorded $totalEvents events ($unlockCount unlocks, $failedAuthCount failed auth, ")
            append("$screenOnCount screen ON, $screenOffCount screen OFF), ")
            append("$totalPhotos vault photos, and $appUsageCount tracked apps.")
        }

        return securityReportDao.insertReport(
            SecurityReportEntity(
                title = title,
                periodLabel = period.label,
                periodStartMillis = sinceMillis,
                totalEventsCount = totalEvents,
                unlockCount = unlockCount,
                failedAuthCount = failedAuthCount,
                screenOnCount = screenOnCount,
                screenOffCount = screenOffCount,
                suspiciousEventsCount = suspiciousEvents,
                intruderCapturesCount = totalPhotos,
                appUsageCount = appUsageCount,
                monitoringDurationMillis = monitoringDurationMillis,
                postureLabel = postureLabel,
                summaryNotes = summaryNotes,
                isAutoGenerated = isAutoGenerated,
                generatedAtMillis = now,
            )
        )
    }

    override suspend fun enforceRetentionCleanup(
        cutoffMillis: Long,
        cutoffEpochDay: Long,
    ): List<String> = database.withTransaction {
        val expiredPaths = intruderPhotoDao.getFilePathsOlderThan(cutoffMillis)
        intruderPhotoDao.deletePhotosOlderThan(cutoffMillis)
        securityEventDao.deleteEventsOlderThan(cutoffMillis)
        appUsageRecordDao.deleteRecordsOlderThan(cutoffEpochDay)
        networkTelemetryDao.deleteSamplesOlderThan(cutoffMillis)
        networkTelemetryDao.deleteOldAcknowledgedAnomalies(cutoffMillis)
        expiredPaths
    }

    override suspend fun clearAllEvents() {
        securityEventDao.clearAllEvents()
    }

    override suspend fun clearAllReports() {
        securityReportDao.clearAllReports()
    }

    override suspend fun clearAllAppData(): List<String> = database.withTransaction {
        val paths = intruderPhotoDao.getAllFilePaths()
        intruderPhotoDao.clearAllPhotos()
        securityEventDao.clearAllEvents()
        appUsageRecordDao.clearAllUsageRecords()
        securityReportDao.clearAllReports()
        monitoringConfigurationDao.clearConfig()
        networkTelemetryDao.clearAllBaselines()
        networkTelemetryDao.clearAllSamples()
        networkTelemetryDao.clearAllAnomalies()
        faceClusteringDao.clearAllEmbeddings()
        faceClusteringDao.clearAllPersons()
        paths
    }

    override fun observeNetworkBaselines(): Flow<List<AppNetworkBaseline>> =
        networkTelemetryDao.observeAllBaselines().map { list -> list.map { it.toDomain() } }

    override fun observeNetworkSamplesForPackage(packageName: String): Flow<List<NetworkDataSample>> =
        networkTelemetryDao.observeSamplesForPackage(packageName).map { list -> list.map { it.toDomain() } }

    override fun observeNetworkAnomalies(): Flow<List<NetworkAnomaly>> =
        networkTelemetryDao.observeAllAnomalies().map { list -> list.map { it.toDomain() } }

    override fun observeNetworkGuardSummary(lastSweepMillisFlow: Flow<Long?>): Flow<NetworkGuardSummary> =
        combine(
            networkTelemetryDao.observeAllBaselines(),
            networkTelemetryDao.observeUnacknowledgedAnomaliesCount(),
            lastSweepMillisFlow,
        ) { baselines, unackAnomalies, lastSweepMillis ->
            val maxDays = baselines.maxOfOrNull { it.distinctDaysCount } ?: 0
            val baselinedCount = baselines.count {
                it.distinctDaysCount >= AppNetworkBaseline.REQUIRED_LEARNING_DAYS &&
                    it.sampleCount >= AppNetworkBaseline.MIN_SAMPLES_FOR_BASELINE
            }
            NetworkGuardSummary(
                monitoredAppsCount = baselines.size,
                baselinedAppsCount = baselinedCount,
                learningProgressDays = maxDays.coerceAtMost(AppNetworkBaseline.REQUIRED_LEARNING_DAYS),
                requiredLearningDays = AppNetworkBaseline.REQUIRED_LEARNING_DAYS,
                totalSamplesCollected = baselines.sumOf { it.sampleCount },
                unacknowledgedAnomaliesCount = unackAnomalies,
                lastSweepMillis = lastSweepMillis,
            )
        }

    override suspend fun getNetworkBaselines(): List<AppNetworkBaseline> =
        networkTelemetryDao.getAllBaselines().map { it.toDomain() }

    override suspend fun getLatestAnomalyTimestampForPackage(packageName: String): Long? =
        networkTelemetryDao.getLatestAnomalyTimestampForPackage(packageName)

    override suspend fun saveNetworkSweepResults(
        baselines: List<AppNetworkBaseline>,
        samples: List<NetworkDataSample>,
        anomalies: List<NetworkAnomaly>,
    ) = database.withTransaction {
        if (baselines.isNotEmpty()) {
            networkTelemetryDao.upsertBaselines(baselines.map { it.toEntity() })
        }
        if (samples.isNotEmpty()) {
            networkTelemetryDao.insertSamples(samples.map { it.toEntity() })
        }
        if (anomalies.isNotEmpty()) {
            networkTelemetryDao.insertAnomalies(anomalies.map { it.toEntity() })
        }
    }

    override suspend fun setNetworkPackageAllowlisted(packageName: String, allowlisted: Boolean) {
        networkTelemetryDao.setPackageAllowlisted(packageName, allowlisted)
    }

    override suspend fun acknowledgeNetworkAnomaly(anomalyId: Long) {
        networkTelemetryDao.acknowledgeAnomaly(anomalyId)
    }

    override suspend fun acknowledgeAllNetworkAnomalies() {
        networkTelemetryDao.acknowledgeAllAnomalies()
    }

    private data class EventCountsPart(
        val total: Int,
        val failedAuth: Int,
        val unlocks: Int,
        val screenOn: Int,
        val screenOff: Int,
    )

    private data class VaultCountsPart(
        val suspicious: Int,
        val unacknowledged: Int,
        val totalPhotos: Int,
        val unreviewedPhotos: Int,
        val reports: Int,
        val latestSuspicious: SecurityEvent?,
        val latestTimestamp: Long?,
    )

    companion object {
        const val SELF_PACKAGE_NAME = "com.padmakar.phonesehield"
    }
}
