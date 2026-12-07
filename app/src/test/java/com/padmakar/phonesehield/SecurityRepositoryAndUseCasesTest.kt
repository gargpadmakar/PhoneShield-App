package com.padmakar.phonesehield

import com.padmakar.phonesehield.core.camera.FaceQualityMetadata
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.MultiFacePolicy
import com.padmakar.phonesehield.core.camera.OwnerFaceProfileCodec
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import com.padmakar.phonesehield.domain.model.AppNetworkBaseline
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.CameraMonitoringAvailability
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.DateRangeFilter
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.ModuleReadinessState
import com.padmakar.phonesehield.domain.model.MonitoringConfiguration
import com.padmakar.phonesehield.domain.model.NetworkAnomaly
import com.padmakar.phonesehield.domain.model.NetworkDataSample
import com.padmakar.phonesehield.domain.model.NetworkGuardSummary
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import com.padmakar.phonesehield.domain.model.ReportPeriod
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.SecurityReportSnapshot
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.model.SortOrder
import com.padmakar.phonesehield.domain.model.ThemeMode
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.domain.usecase.CreateReportSnapshotUseCase
import com.padmakar.phonesehield.domain.usecase.DeleteReportSnapshotUseCase
import com.padmakar.phonesehield.domain.usecase.ObserveActivityHistoryUseCase
import com.padmakar.phonesehield.domain.usecase.ObserveDashboardOverviewUseCase
import com.padmakar.phonesehield.domain.usecase.ObserveReportsUseCase
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeSecurityRepository : SecurityRepository {
    val eventsFlow = MutableStateFlow<List<SecurityEvent>>(emptyList())
    val photosFlow = MutableStateFlow<List<IntruderPhoto>>(emptyList())
    val usageFlow = MutableStateFlow<List<AppUsageRecord>>(emptyList())
    val configFlow = MutableStateFlow(MonitoringConfiguration())
    val reportsFlow = MutableStateFlow<List<SecurityReportSnapshot>>(emptyList())
    val networkBaselinesFlow = MutableStateFlow<List<AppNetworkBaseline>>(emptyList())
    val networkSamplesFlow = MutableStateFlow<List<NetworkDataSample>>(emptyList())
    val networkAnomaliesFlow = MutableStateFlow<List<NetworkAnomaly>>(emptyList())
    private var nextEventId = 1L
    private var nextPhotoId = 1L
    private var nextReportId = 1L
    private var nextSampleId = 1L
    private var nextAnomalyId = 1L

    override fun observeSecuritySummary(): Flow<SecuritySummary> =
        eventsFlow.map { events ->
            val photos = photosFlow.value
            SecuritySummary(
                totalEventsCount = events.size,
                failedAuthCount = events.count { it.eventType == EventType.FAILED_AUTH },
                unlockCount = events.count { it.eventType == EventType.DEVICE_UNLOCK },
                screenOnCount = events.count { it.eventType == EventType.SCREEN_ON },
                screenOffCount = events.count { it.eventType == EventType.SCREEN_OFF },
                suspiciousEventsCount = events.count { it.isSuspicious },
                unacknowledgedSuspiciousCount = events.count { it.isSuspicious && !it.isAcknowledged },
                intruderPhotoCount = photos.size,
                unreviewedPhotoCount = photos.count { !it.isReviewed },
                totalReportsCount = reportsFlow.value.size,
                lastSuspiciousEvent = events.filter { it.isSuspicious }.maxByOrNull { it.timestampMillis },
                lastEventTimestampMillis = events.maxOfOrNull { it.timestampMillis },
            )
        }

    override fun observeRecentEvents(limit: Int): Flow<List<SecurityEvent>> =
        eventsFlow.map { it.sortedByDescending { e -> e.timestampMillis }.take(limit) }

    override fun observeFilteredEvents(
        eventType: EventType?,
        searchQuery: String,
        dateRange: DateRangeFilter,
        sortOrder: SortOrder,
    ): Flow<List<SecurityEvent>> = eventsFlow.map { list ->
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val sinceMillis = when (dateRange) {
            DateRangeFilter.ALL_TIME -> 0L
            DateRangeFilter.TODAY -> today.atStartOfDay(zone).toInstant().toEpochMilli()
            DateRangeFilter.LAST_7_DAYS -> today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
            DateRangeFilter.LAST_30_DAYS -> today.minusDays(29).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        val filtered = list.filter { event ->
            (eventType == null || event.eventType == eventType) &&
                event.timestampMillis >= sinceMillis &&
                (searchQuery.isBlank() ||
                    event.title.contains(searchQuery, ignoreCase = true) ||
                    event.description.contains(searchQuery, ignoreCase = true))
        }
        if (sortOrder == SortOrder.NEWEST_FIRST) {
            filtered.sortedByDescending { it.timestampMillis }
        } else {
            filtered.sortedBy { it.timestampMillis }
        }
    }

    override fun observeEventsSince(sinceMillis: Long): Flow<List<SecurityEvent>> =
        eventsFlow.map { list -> list.filter { it.timestampMillis >= sinceMillis } }

    override fun observeEventById(eventId: Long): Flow<SecurityEvent?> =
        eventsFlow.map { list -> list.firstOrNull { it.id == eventId } }

    override fun observeIntruderPhotos(): Flow<List<IntruderPhoto>> = photosFlow

    override fun observeUnlockAndCaptureEvents(): Flow<List<SecurityEvent>> =
        eventsFlow.map { list ->
            list.filter {
                it.eventType == EventType.DEVICE_UNLOCK ||
                    it.eventType == EventType.INTRUDER_CAPTURE ||
                    it.eventType == EventType.OWNER_VERIFIED_WITH_OTHERS ||
                    ((it.eventType == EventType.FAILED_AUTH || it.eventType == EventType.CHARGER_DISCONNECTED) &&
                        (it.relatedPhotoId != null || it.captureStatus != null))
            }.sortedByDescending { it.timestampMillis }
        }

    override fun observePhotoById(photoId: Long): Flow<IntruderPhoto?> =
        photosFlow.map { list -> list.firstOrNull { it.id == photoId } }

    override fun observeAppUsageRecords(sinceEpochDay: Long): Flow<List<AppUsageRecord>> =
        usageFlow.map { list -> list.filter { it.bucketDateEpochDay >= sinceEpochDay } }

    override fun observeMonitoringConfiguration(): Flow<MonitoringConfiguration> = configFlow

    override fun observeReports(): Flow<List<SecurityReportSnapshot>> = reportsFlow

    override suspend fun getMonitoringConfiguration(): MonitoringConfiguration = configFlow.value

    override suspend fun recordSecurityEvent(event: SecurityEvent): Long {
        val id = nextEventId++
        eventsFlow.value = eventsFlow.value + event.copy(id = id)
        return id
    }

    override suspend fun recordIntruderPhotoWithEvent(
        photo: IntruderPhoto,
        event: SecurityEvent,
    ): Pair<Long, Long> {
        val eventId = nextEventId++
        val photoId = nextPhotoId++
        eventsFlow.value = eventsFlow.value + event.copy(
            id = eventId,
            relatedPhotoId = photoId,
            captureStatus = CaptureStatus.CAPTURED,
            captureFailureReason = null,
            photoPath = photo.filePath,
        )
        photosFlow.value = photosFlow.value + photo.copy(id = photoId, eventId = eventId)
        return photoId to eventId
    }

    override suspend fun syncAppUsageRecords(records: List<AppUsageRecord>, bucketDateEpochDay: Long) {
        usageFlow.value = usageFlow.value.filterNot { it.bucketDateEpochDay == bucketDateEpochDay } + records
    }

    override suspend fun updateMonitoringStarted(startedAtMillis: Long) {
        configFlow.value = configFlow.value.copy(
            isMonitoringEnabled = true,
            monitoringStartedAtMillis = startedAtMillis,
            updatedAtMillis = startedAtMillis,
        )
    }

    override suspend fun updateMonitoringStopped(stoppedAtMillis: Long) {
        val current = configFlow.value
        val elapsed = current.monitoringStartedAtMillis?.let { (stoppedAtMillis - it).coerceAtLeast(0L) } ?: 0L
        configFlow.value = current.copy(
            isMonitoringEnabled = false,
            monitoringStartedAtMillis = null,
            totalAccumulatedMonitoringMillis = current.totalAccumulatedMonitoringMillis + elapsed,
            lastStoppedAtMillis = stoppedAtMillis,
            updatedAtMillis = stoppedAtMillis,
        )
    }

    override suspend fun updateIntruderConsent(granted: Boolean) {
        configFlow.value = configFlow.value.copy(intruderConsentGranted = granted)
    }

    override suspend fun updateRetentionDays(days: Int) {
        configFlow.value = configFlow.value.copy(retentionDays = days)
    }

    override suspend fun acknowledgeEvent(eventId: Long) {
        eventsFlow.value = eventsFlow.value.map {
            if (it.id == eventId) it.copy(isAcknowledged = true) else it
        }
    }

    override suspend fun acknowledgeAllSuspiciousEvents() {
        eventsFlow.value = eventsFlow.value.map {
            if (it.isSuspicious && !it.isAcknowledged) it.copy(isAcknowledged = true) else it
        }
    }

    override suspend fun markPhotoReviewed(photoId: Long) {
        photosFlow.value = photosFlow.value.map {
            if (it.id == photoId) it.copy(isReviewed = true) else it
        }
    }

    override suspend fun deleteIntruderPhoto(photoId: Long): String? {
        val path = photosFlow.value.firstOrNull { it.id == photoId }?.filePath
        photosFlow.value = photosFlow.value.filterNot { it.id == photoId }
        eventsFlow.value = eventsFlow.value.map { event ->
            if (event.relatedPhotoId == photoId) {
                event.copy(
                    relatedPhotoId = null,
                    photoPath = null,
                    captureStatus = CaptureStatus.PHOTO_UNAVAILABLE,
                    captureFailureReason = "Photo deleted by user from Intruder Vault.",
                )
            } else {
                event
            }
        }
        return path
    }

    override suspend fun deleteAllIntruderPhotos(): List<String> {
        val paths = photosFlow.value.map { it.filePath }
        photosFlow.value = emptyList()
        eventsFlow.value = eventsFlow.value.map { event ->
            if (event.relatedPhotoId != null || event.photoPath != null) {
                event.copy(
                    relatedPhotoId = null,
                    photoPath = null,
                    captureStatus = if (event.captureStatus == CaptureStatus.CAPTURED) {
                        CaptureStatus.PHOTO_UNAVAILABLE
                    } else {
                        event.captureStatus
                    },
                    captureFailureReason = "All intruder vault photos deleted by user.",
                )
            } else {
                event
            }
        }
        return paths
    }

    override suspend fun createReportSnapshot(
        title: String,
        period: ReportPeriod,
        isAutoGenerated: Boolean,
    ): Long {
        val id = nextReportId++
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startDate = today.minusDays((period.days - 1).toLong())
        val sinceMillis = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val sinceEpochDay = startDate.toEpochDay()
        val now = System.currentTimeMillis()

        val events = eventsFlow.value.filter { it.timestampMillis >= sinceMillis }
        val unlocks = events.count { it.eventType == EventType.DEVICE_UNLOCK }
        val failedAuth = events.count { it.eventType == EventType.FAILED_AUTH }
        val screenOn = events.count { it.eventType == EventType.SCREEN_ON }
        val screenOff = events.count { it.eventType == EventType.SCREEN_OFF }
        val suspicious = events.count { it.isSuspicious }
        val photos = photosFlow.value.count { it.timestampMillis >= sinceMillis }
        val apps = usageFlow.value.filter { it.bucketDateEpochDay >= sinceEpochDay }
            .map { it.packageName }
            .distinct()
            .size
        val postureLabel = when {
            suspicious > 0 || photos > 0 -> "Attention Required"
            events.isNotEmpty() -> "Active Ledger"
            else -> "Baseline Clean"
        }

        reportsFlow.value = listOf(
            SecurityReportSnapshot(
                id = id,
                title = title,
                periodLabel = period.label,
                periodStartMillis = sinceMillis,
                totalEventsCount = events.size,
                unlockCount = unlocks,
                failedAuthCount = failedAuth,
                screenOnCount = screenOn,
                screenOffCount = screenOff,
                suspiciousEventsCount = suspicious,
                intruderCapturesCount = photos,
                appUsageCount = apps,
                monitoringDurationMillis = configFlow.value.totalAccumulatedMonitoringMillis,
                postureLabel = postureLabel,
                summaryNotes = "${period.label} audit archived with ${events.size} events.",
                isAutoGenerated = isAutoGenerated,
                generatedAtMillis = now,
            )
        ) + reportsFlow.value
        return id
    }

    override suspend fun deleteReportSnapshot(reportId: Long) {
        reportsFlow.value = reportsFlow.value.filterNot { it.id == reportId }
    }

    override suspend fun ensureDailyAutoSnapshotIfEligible(): Boolean {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todayStartMillis = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val alreadyExists = reportsFlow.value.any {
            it.isAutoGenerated && it.generatedAtMillis >= todayStartMillis
        }
        if (alreadyExists) return false
        val hasActivity = eventsFlow.value.isNotEmpty() ||
            photosFlow.value.isNotEmpty() ||
            configFlow.value.isMonitoringEnabled ||
            configFlow.value.totalAccumulatedMonitoringMillis > 0L
        if (!hasActivity) return false
        createReportSnapshot(
            title = "Daily Auto Audit • $today",
            period = ReportPeriod.DAILY,
            isAutoGenerated = true,
        )
        return true
    }

    override suspend fun enforceRetentionCleanup(cutoffMillis: Long, cutoffEpochDay: Long): List<String> {
        val expiredPaths = photosFlow.value.filter { it.timestampMillis < cutoffMillis }.map { it.filePath }
        photosFlow.value = photosFlow.value.filter { it.timestampMillis >= cutoffMillis }
        eventsFlow.value = eventsFlow.value.filter { it.timestampMillis >= cutoffMillis }
        usageFlow.value = usageFlow.value.filter { it.bucketDateEpochDay >= cutoffEpochDay }
        return expiredPaths
    }

    override suspend fun clearAllEvents() {
        eventsFlow.value = emptyList()
    }

    override suspend fun clearAllReports() {
        reportsFlow.value = emptyList()
    }

    override suspend fun clearAllAppData(): List<String> {
        val paths = photosFlow.value.map { it.filePath }
        eventsFlow.value = emptyList()
        photosFlow.value = emptyList()
        usageFlow.value = emptyList()
        reportsFlow.value = emptyList()
        configFlow.value = MonitoringConfiguration()
        networkBaselinesFlow.value = emptyList()
        networkSamplesFlow.value = emptyList()
        networkAnomaliesFlow.value = emptyList()
        return paths
    }

    override fun observeNetworkBaselines(): Flow<List<AppNetworkBaseline>> = networkBaselinesFlow

    override fun observeNetworkSamplesForPackage(packageName: String): Flow<List<NetworkDataSample>> =
        networkSamplesFlow.map { list ->
            list.filter { it.packageName == packageName }.sortedByDescending { it.windowEndMillis }
        }

    override fun observeNetworkAnomalies(): Flow<List<NetworkAnomaly>> =
        networkAnomaliesFlow.map { list -> list.sortedByDescending { it.detectedAtMillis } }

    override fun observeNetworkGuardSummary(lastSweepMillisFlow: Flow<Long?>): Flow<NetworkGuardSummary> =
        kotlinx.coroutines.flow.combine(
            networkBaselinesFlow,
            networkAnomaliesFlow,
            lastSweepMillisFlow,
        ) { baselines, anomalies, lastSweep ->
            NetworkGuardSummary(
                monitoredAppsCount = baselines.size,
                baselinedAppsCount = baselines.count { it.isBaselineReady },
                learningProgressDays = (baselines.maxOfOrNull { it.distinctDaysCount } ?: 0)
                    .coerceAtMost(AppNetworkBaseline.REQUIRED_LEARNING_DAYS),
                requiredLearningDays = AppNetworkBaseline.REQUIRED_LEARNING_DAYS,
                totalSamplesCollected = baselines.sumOf { it.sampleCount },
                unacknowledgedAnomaliesCount = anomalies.count { !it.isAcknowledged },
                lastSweepMillis = lastSweep,
            )
        }

    override suspend fun getNetworkBaselines(): List<AppNetworkBaseline> = networkBaselinesFlow.value

    override suspend fun getLatestAnomalyTimestampForPackage(packageName: String): Long? =
        networkAnomaliesFlow.value.filter { it.packageName == packageName }.maxOfOrNull { it.detectedAtMillis }

    override suspend fun saveNetworkSweepResults(
        baselines: List<AppNetworkBaseline>,
        samples: List<NetworkDataSample>,
        anomalies: List<NetworkAnomaly>,
    ) {
        val byPkg = networkBaselinesFlow.value.associateBy { it.packageName }.toMutableMap()
        baselines.forEach { byPkg[it.packageName] = it }
        networkBaselinesFlow.value = byPkg.values.toList()
        networkSamplesFlow.value = networkSamplesFlow.value + samples.map {
            if (it.id == 0L) it.copy(id = nextSampleId++) else it
        }
        networkAnomaliesFlow.value = networkAnomaliesFlow.value + anomalies.map {
            if (it.id == 0L) it.copy(id = nextAnomalyId++) else it
        }
    }

    override suspend fun setNetworkPackageAllowlisted(packageName: String, allowlisted: Boolean) {
        networkBaselinesFlow.value = networkBaselinesFlow.value.map {
            if (it.packageName == packageName) it.copy(isAllowlisted = allowlisted) else it
        }
    }

    override suspend fun acknowledgeNetworkAnomaly(anomalyId: Long) {
        networkAnomaliesFlow.value = networkAnomaliesFlow.value.map {
            if (it.id == anomalyId) it.copy(isAcknowledged = true) else it
        }
    }

    override suspend fun acknowledgeAllNetworkAnomalies() {
        networkAnomaliesFlow.value = networkAnomaliesFlow.value.map { it.copy(isAcknowledged = true) }
    }
}

class FakePreferencesRepository : PreferencesRepository {
    val prefsFlow = MutableStateFlow(SecurityPreferences())

    override fun observePreferences(): Flow<SecurityPreferences> = prefsFlow

    override suspend fun setThemeMode(themeMode: ThemeMode) {
        prefsFlow.value = prefsFlow.value.copy(themeMode = themeMode)
    }

    override suspend fun setSuspiciousAlertsEnabled(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(suspiciousAlertsEnabled = enabled)
    }

    override suspend fun setNotificationsEnabled(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(notificationsEnabled = enabled)
    }

    override suspend fun setHighContrastAlerts(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(highContrastAlerts = enabled)
    }

    override suspend fun setBiometricLockEnabled(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(biometricLockEnabled = enabled)
    }

    override suspend fun setIntruderCaptureConsent(granted: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(intruderCaptureConsent = granted)
    }

    override suspend fun setUnlockPhotoMonitoringEnabled(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(unlockPhotoMonitoringEnabled = enabled)
    }

    override suspend fun setCaptureCooldownSeconds(seconds: Int) {
        prefsFlow.value = prefsFlow.value.copy(captureCooldownSeconds = seconds.coerceIn(5, 3600))
    }

    override suspend fun setFailedUnlockThreshold(threshold: Int) {
        prefsFlow.value = prefsFlow.value.copy(failedUnlockThreshold = threshold)
    }

    override suspend fun setReportRetentionDays(days: Int) {
        prefsFlow.value = prefsFlow.value.copy(reportRetentionDays = days)
    }

    override suspend fun setAutoSirenOnFailedAuth(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(autoSirenOnFailedAuth = enabled)
    }

    override suspend fun setAutoSirenOnStrangerDetected(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(autoSirenOnStrangerDetected = enabled)
    }

    override suspend fun setAntiTamperOnCoverOrFlipEnabled(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(antiTamperOnCoverOrFlipEnabled = enabled)
    }

    override suspend fun setStrictOwnerFaceRequiredEnabled(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(strictOwnerFaceRequiredEnabled = enabled)
    }

    override suspend fun setChargerUnplugAlertEnabled(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(
            chargerUnplugAlertEnabled = enabled,
            chargerArmedWhilePlugged = if (enabled) prefsFlow.value.chargerArmedWhilePlugged else false,
            shutdownWhileChargingAtMillis = if (enabled) prefsFlow.value.shutdownWhileChargingAtMillis else 0L,
            pendingChargerTamperPhotoCapture = if (enabled) prefsFlow.value.pendingChargerTamperPhotoCapture else false,
        )
    }

    override suspend fun setIgnoreStationaryPowerOffEnabled(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(ignoreStationaryPowerOffEnabled = enabled)
    }

    override suspend fun setChargerPowerSnapshot(
        armedWhilePlugged: Boolean,
        shutdownWhileChargingAtMillis: Long,
        pendingTamperPhotoCapture: Boolean,
    ) {
        prefsFlow.value = prefsFlow.value.copy(
            chargerArmedWhilePlugged = armedWhilePlugged,
            shutdownWhileChargingAtMillis = shutdownWhileChargingAtMillis,
            pendingChargerTamperPhotoCapture = pendingTamperPhotoCapture,
        )
    }

    override suspend fun setPackageTrusted(packageName: String, trusted: Boolean) {
        val current = prefsFlow.value.trustedPackages
        prefsFlow.value = prefsFlow.value.copy(
            trustedPackages = if (trusted) current + packageName else current - packageName,
        )
    }

    override suspend fun setLastNetworkSweepMillis(timestampMillis: Long) {
        prefsFlow.value = prefsFlow.value.copy(lastNetworkSweepMillis = timestampMillis)
    }

    override suspend fun setIgnoreOwnerUnlocksEnabled(enabled: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(ignoreOwnerUnlocksEnabled = enabled)
    }

    override suspend fun setOwnerMatchThresholdPercent(percent: Int) {
        prefsFlow.value = prefsFlow.value.copy(ownerMatchThresholdPercent = percent.coerceIn(50, 90))
    }

    override suspend fun setMultiFacePolicy(policy: MultiFacePolicy) {
        prefsFlow.value = prefsFlow.value.copy(multiFacePolicy = policy)
    }

    override suspend fun addOwnerFaceTemplate(template: OwnerFaceTemplate) {
        val current = prefsFlow.value.ownerFaceTemplates
        if (FaceSignatureMatcher.findNearDuplicateTemplate(template, current) != null) {
            return
        }
        val stepKey = template.qualityMetadata?.angleStepKey.orEmpty()
        val deduped = if (stepKey.isNotBlank()) {
            current.filterNot { it.qualityMetadata?.angleStepKey == stepKey }
        } else {
            current
        }
        val updated = (deduped + template)
            .takeLast(5)
            .mapIndexed { idx, item ->
                val meta = item.qualityMetadata ?: FaceQualityMetadata()
                item.copy(qualityMetadata = meta.copy(templateIndex = idx))
            }
        prefsFlow.value = prefsFlow.value.copy(
            ownerFaceTemplatesJson = OwnerFaceProfileCodec.encode(updated),
            ownerFaceLastEnrolledAtMillis = template.enrolledAtMillis,
        )
    }

    override suspend fun removeOwnerFaceTemplate(templateId: String) {
        val updated = prefsFlow.value.ownerFaceTemplates
            .filterNot { it.id == templateId }
            .mapIndexed { idx, item ->
                val meta = item.qualityMetadata ?: FaceQualityMetadata()
                item.copy(qualityMetadata = meta.copy(templateIndex = idx))
            }
        prefsFlow.value = prefsFlow.value.copy(
            ownerFaceTemplatesJson = OwnerFaceProfileCodec.encode(updated),
            ownerFaceLastEnrolledAtMillis = updated.maxOfOrNull { it.enrolledAtMillis },
        )
    }

    override suspend fun clearOwnerFaceTemplates() {
        prefsFlow.value = prefsFlow.value.copy(
            ownerFaceTemplatesJson = "",
            ownerFaceLastEnrolledAtMillis = null,
        )
    }

    override suspend fun setLastFailedAuthAtMillis(timestampMillis: Long) {
        prefsFlow.value = prefsFlow.value.copy(lastFailedAuthAtMillis = timestampMillis)
    }

    override suspend fun setHasCompletedWalkthrough(completed: Boolean) {
        prefsFlow.value = prefsFlow.value.copy(hasCompletedWalkthrough = completed)
    }

    override suspend fun setPermissionMonitorState(
        snapshotJson: String,
        spoofingAlertSignature: String,
    ) {
        prefsFlow.value = prefsFlow.value.copy(
            permissionGrantSnapshotJson = snapshotJson,
            lastSpoofingAlertSignature = spoofingAlertSignature,
        )
    }

    override suspend fun resetAllPreferences() {
        prefsFlow.value = SecurityPreferences()
    }
}

class SecurityRepositoryAndUseCasesTest {

    @Test
    fun `dashboard overview reflects real monitoring, camera FGS, and permission readiness`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository()
        securityRepo.updateMonitoringStarted(1_000L)
        prefsRepo.setIntruderCaptureConsent(true)
        prefsRepo.setUnlockPhotoMonitoringEnabled(true)

        val permsFlow = MutableStateFlow(
            PermissionReadinessSnapshot(
                hasCameraPermission = true,
                hasCameraHardware = true,
                hasFrontCamera = true,
                hasUsageAccess = false,
                isDeviceAdminActive = true,
                hasNotificationPermission = true,
            )
        )

        val useCase = ObserveDashboardOverviewUseCase(securityRepo, prefsRepo)
        val overview = useCase(permsFlow, flowOf(true)).first()

        val monitorModule = overview.modules.first { it.id == "monitoring_service" }
        val adminModule = overview.modules.first { it.id == "device_admin" }
        val cameraModule = overview.modules.first { it.id == "intruder_camera" }
        val usageModule = overview.modules.first { it.id == "usage_stats" }

        assertEquals(ModuleReadinessState.ACTIVE, monitorModule.readiness)
        assertEquals(ModuleReadinessState.ACTIVE, adminModule.readiness)
        assertEquals(ModuleReadinessState.ACTIVE, cameraModule.readiness)
        assertEquals(ModuleReadinessState.STANDBY, usageModule.readiness)
        assertEquals(CameraMonitoringAvailability.READY_FOREGROUND_SERVICE, overview.cameraAvailability)
        assertEquals(60, overview.postureAudit.score)
        assertEquals("Protected", overview.postureAudit.gradeLabel)
    }

    @Test
    fun `posture audit reaches 100 hardened when all checks pass and drops on unreviewed photos`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository()
        securityRepo.updateMonitoringStarted(1_000L)
        prefsRepo.setIntruderCaptureConsent(true)
        prefsRepo.setUnlockPhotoMonitoringEnabled(true)

        val fullPermsFlow = MutableStateFlow(
            PermissionReadinessSnapshot(
                hasCameraPermission = true,
                hasCameraHardware = true,
                hasFrontCamera = true,
                hasUsageAccess = true,
                isDeviceAdminActive = true,
                hasNotificationPermission = true,
                isBiometricAvailable = true,
                isDeviceSecure = true,
            )
        )

        val useCase = ObserveDashboardOverviewUseCase(securityRepo, prefsRepo)
        val hardened = useCase(fullPermsFlow, flowOf(true)).first()
        assertEquals(100, hardened.postureAudit.score)
        assertEquals("Hardened", hardened.postureAudit.gradeLabel)

        securityRepo.recordIntruderPhotoWithEvent(
            photo = IntruderPhoto(
                filePath = "/private/unreviewed.jpg",
                triggerReason = "Unlock",
                failedAttemptsCount = 0,
                capturedWithConsent = true,
                timestampMillis = 2_000L,
                isReviewed = false,
            ),
            event = SecurityEvent(
                title = "Unlock",
                description = "Captured",
                eventType = EventType.DEVICE_UNLOCK,
                severity = EventSeverity.INFO,
                sourceModule = "CameraX",
                timestampMillis = 2_000L,
            ),
        )
        val withUnreviewed = useCase(fullPermsFlow, flowOf(true)).first()
        assertEquals(90, withUnreviewed.postureAudit.score)
    }

    @Test
    fun `deleting photo clears event photoPath and marks event photo unavailable cleanly`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val (photoId, _) = securityRepo.recordIntruderPhotoWithEvent(
            photo = IntruderPhoto(
                filePath = "/private/unlock_123.jpg",
                triggerReason = "Device Unlocked",
                failedAttemptsCount = 0,
                capturedWithConsent = true,
                timestampMillis = 5_000L,
            ),
            event = SecurityEvent(
                title = "Device Unlocked",
                description = "User present",
                eventType = EventType.DEVICE_UNLOCK,
                severity = EventSeverity.INFO,
                sourceModule = "ScreenAndUnlockReceiver",
                timestampMillis = 5_000L,
            ),
        )

        val deletedPath = securityRepo.deleteIntruderPhoto(photoId)
        assertEquals("/private/unlock_123.jpg", deletedPath)
        assertEquals(0, securityRepo.photosFlow.value.size)

        val updatedEvent = securityRepo.observeUnlockAndCaptureEvents().first().single()
        assertNull(updatedEvent.relatedPhotoId)
        assertNull(updatedEvent.photoPath)
        assertEquals(CaptureStatus.PHOTO_UNAVAILABLE, updatedEvent.captureStatus)
    }

    @Test
    fun `activity history filters by event type, search query, and sort order`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val now = System.currentTimeMillis()
        securityRepo.recordSecurityEvent(
            SecurityEvent(
                title = "Screen Turned ON",
                description = "Broadcast",
                eventType = EventType.SCREEN_ON,
                severity = EventSeverity.INFO,
                sourceModule = "Receiver",
                timestampMillis = now - 2_000L,
            )
        )
        securityRepo.recordSecurityEvent(
            SecurityEvent(
                title = "Failed Authentication Callback",
                description = "Wrong PIN callback",
                eventType = EventType.FAILED_AUTH,
                severity = EventSeverity.HIGH,
                sourceModule = "DeviceAdminReceiver",
                timestampMillis = now - 1_000L,
            )
        )

        val useCase = ObserveActivityHistoryUseCase(securityRepo)
        val failedOnly = useCase(eventType = EventType.FAILED_AUTH).first()
        assertEquals(1, failedOnly.size)
        assertEquals(EventType.FAILED_AUTH, failedOnly.first().eventType)

        val oldestFirst = useCase(sortOrder = SortOrder.OLDEST_FIRST).first()
        assertEquals(EventType.SCREEN_ON, oldestFirst.first().eventType)
    }

    @Test
    fun `reports use case computes real trends and snapshots`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val now = System.currentTimeMillis()
        securityRepo.recordSecurityEvent(
            SecurityEvent(
                title = "Unlock",
                description = "User present",
                eventType = EventType.DEVICE_UNLOCK,
                detectionMethod = DetectionMethod.DETECTED,
                severity = EventSeverity.INFO,
                sourceModule = "Receiver",
                timestampMillis = now,
            )
        )
        securityRepo.recordSecurityEvent(
            SecurityEvent(
                title = "Failed Auth",
                description = "Callback",
                eventType = EventType.FAILED_AUTH,
                detectionMethod = DetectionMethod.DETECTED,
                severity = EventSeverity.HIGH,
                sourceModule = "DeviceAdminReceiver",
                timestampMillis = now,
            )
        )

        val reportsUseCase = ObserveReportsUseCase(securityRepo)
        val createSnapshot = CreateReportSnapshotUseCase(securityRepo)
        val deleteSnapshot = DeleteReportSnapshotUseCase(securityRepo)
        val snapshotId = createSnapshot("Weekly Audit", ReportPeriod.WEEKLY)

        val report = reportsUseCase(ReportPeriod.WEEKLY).first()
        assertEquals(7, report.dailyTrends.size)
        assertEquals(1, report.dailyTrends.last().unlockCount)
        assertEquals(1, report.dailyTrends.last().failedAuthCount)
        assertEquals(1, report.snapshots.size)
        val snap = report.snapshots.first()
        assertEquals("Attention Required", snap.postureLabel)
        assertEquals("Weekly", snap.periodLabel)
        assertEquals(1, snap.unlockCount)
        assertEquals(1, snap.failedAuthCount)

        deleteSnapshot(snapshotId)
        assertEquals(0, reportsUseCase(ReportPeriod.WEEKLY).first().snapshots.size)
    }

    @Test
    fun `dashboard and reports compute per-day and period screen time accurately`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val prefsRepo = FakePreferencesRepository()
        val today = LocalDate.now()
        val todayEpoch = today.toEpochDay()
        val yesterdayEpoch = today.minusDays(1).toEpochDay()

        val now = System.currentTimeMillis()
        securityRepo.syncAppUsageRecords(
            records = listOf(
                AppUsageRecord(
                    packageName = "com.whatsapp",
                    appName = "WhatsApp",
                    usageDurationMillis = 1_800_000L, // 30m
                    lastTimeUsedMillis = now,
                    bucketDateEpochDay = todayEpoch,
                    syncedAtMillis = now,
                ),
                AppUsageRecord(
                    packageName = "com.android.chrome",
                    appName = "Chrome",
                    usageDurationMillis = 900_000L, // 15m
                    lastTimeUsedMillis = now - 10_000L,
                    bucketDateEpochDay = todayEpoch,
                    syncedAtMillis = now,
                ),
            ),
            bucketDateEpochDay = todayEpoch,
        )
        securityRepo.syncAppUsageRecords(
            records = listOf(
                AppUsageRecord(
                    packageName = "com.whatsapp",
                    appName = "WhatsApp",
                    usageDurationMillis = 1_200_000L, // 20m yesterday
                    lastTimeUsedMillis = now - 86_400_000L,
                    bucketDateEpochDay = yesterdayEpoch,
                    syncedAtMillis = now,
                ),
            ),
            bucketDateEpochDay = yesterdayEpoch,
        )

        val permsFlow = MutableStateFlow(PermissionReadinessSnapshot(hasUsageAccess = true))
        val dashboardOverview = ObserveDashboardOverviewUseCase(securityRepo, prefsRepo)(
            permissionsFlow = permsFlow,
            isCameraFgsActiveFlow = flowOf(false),
        ).first()

        assertEquals(2_700_000L, dashboardOverview.todayScreenTimeMillis)
        assertEquals(2, dashboardOverview.trackedAppsTodayCount)

        val weeklyReport = ObserveReportsUseCase(securityRepo)(ReportPeriod.WEEKLY).first()
        assertEquals(3_900_000L, weeklyReport.totalPeriodScreenTimeMillis)
        assertEquals(7, weeklyReport.dailyScreenTime.size)
        assertEquals(2_700_000L, weeklyReport.dailyScreenTime.last().durationMillis)
        assertEquals(1_200_000L, weeklyReport.dailyScreenTime[weeklyReport.dailyScreenTime.size - 2].durationMillis)
        assertEquals(2, weeklyReport.appUsage.size)
        assertEquals(3_000_000L, weeklyReport.appUsage.first().usageDurationMillis)
    }

    @Test
    fun `daily auto audit snapshot skips idle device and creates once per day when active`() = runTest {
        val securityRepo = FakeSecurityRepository()
        assertFalse(securityRepo.ensureDailyAutoSnapshotIfEligible())
        assertEquals(0, securityRepo.reportsFlow.value.size)

        securityRepo.recordSecurityEvent(
            SecurityEvent(
                title = "Unlock",
                description = "User present",
                eventType = EventType.DEVICE_UNLOCK,
                detectionMethod = DetectionMethod.DETECTED,
                severity = EventSeverity.INFO,
                sourceModule = "Receiver",
                timestampMillis = System.currentTimeMillis(),
            )
        )

        assertTrue(securityRepo.ensureDailyAutoSnapshotIfEligible())
        assertEquals(1, securityRepo.reportsFlow.value.size)
        assertTrue(securityRepo.reportsFlow.value.first().isAutoGenerated)

        // Calling again on the same day must not duplicate the daily auto snapshot
        assertFalse(securityRepo.ensureDailyAutoSnapshotIfEligible())
        assertEquals(1, securityRepo.reportsFlow.value.size)
    }

    @Test
    fun `retention cleanup removes expired events and photos while preserving recent ones`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val now = System.currentTimeMillis()
        val oldTimestamp = now - 40L * 24L * 60L * 60L * 1000L

        securityRepo.recordIntruderPhotoWithEvent(
            photo = IntruderPhoto(
                filePath = "/private/old.jpg",
                triggerReason = "Old",
                failedAttemptsCount = 1,
                capturedWithConsent = true,
                timestampMillis = oldTimestamp,
            ),
            event = SecurityEvent(
                title = "Old Photo",
                description = "Expired",
                eventType = EventType.INTRUDER_CAPTURE,
                severity = EventSeverity.HIGH,
                sourceModule = "CameraX",
                timestampMillis = oldTimestamp,
            ),
        )
        securityRepo.recordSecurityEvent(
            SecurityEvent(
                title = "Recent Unlock",
                description = "Valid",
                eventType = EventType.DEVICE_UNLOCK,
                severity = EventSeverity.INFO,
                sourceModule = "Receiver",
                timestampMillis = now,
            )
        )

        val cutoffMillis = now - 30L * 24L * 60L * 60L * 1000L
        val deletedPaths = securityRepo.enforceRetentionCleanup(
            cutoffMillis = cutoffMillis,
            cutoffEpochDay = LocalDate.now().minusDays(30).toEpochDay(),
        )

        assertEquals(listOf("/private/old.jpg"), deletedPaths)
        assertEquals(0, securityRepo.photosFlow.value.size)
        assertEquals(1, securityRepo.eventsFlow.value.size)
        assertTrue(securityRepo.eventsFlow.value.first().title == "Recent Unlock")
    }

    @Test
    fun `acknowledging individual or all suspicious alerts clears unacknowledged badge count while keeping history`() = runTest {
        val securityRepo = FakeSecurityRepository()
        val now = System.currentTimeMillis()
        val id1 = securityRepo.recordSecurityEvent(
            SecurityEvent(
                title = "Failed Auth 1",
                description = "Wrong PIN",
                eventType = EventType.FAILED_AUTH,
                severity = EventSeverity.HIGH,
                sourceModule = "DeviceAdminReceiver",
                timestampMillis = now - 2_000L,
            )
        )
        securityRepo.recordSecurityEvent(
            SecurityEvent(
                title = "Charger Disconnected",
                description = "Unplugged while armed",
                eventType = EventType.CHARGER_DISCONNECTED,
                severity = EventSeverity.HIGH,
                sourceModule = "MonitoringService",
                timestampMillis = now - 1_000L,
            )
        )
        securityRepo.recordSecurityEvent(
            SecurityEvent(
                title = "Normal Unlock",
                description = "User present",
                eventType = EventType.DEVICE_UNLOCK,
                severity = EventSeverity.INFO,
                sourceModule = "ScreenAndUnlockReceiver",
                timestampMillis = now,
            )
        )

        val initial = securityRepo.observeSecuritySummary().first()
        assertEquals(2, initial.suspiciousEventsCount)
        assertEquals(2, initial.unacknowledgedSuspiciousCount)

        securityRepo.acknowledgeEvent(id1)
        val afterOne = securityRepo.observeSecuritySummary().first()
        assertEquals(2, afterOne.suspiciousEventsCount)
        assertEquals(1, afterOne.unacknowledgedSuspiciousCount)

        securityRepo.acknowledgeAllSuspiciousEvents()
        val afterAll = securityRepo.observeSecuritySummary().first()
        assertEquals(2, afterAll.suspiciousEventsCount)
        assertEquals(0, afterAll.unacknowledgedSuspiciousCount)
    }
}
