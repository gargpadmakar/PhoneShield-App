package com.padmakar.phonesehield.data.mapper

import com.padmakar.phonesehield.data.local.entity.AppUsageRecordEntity
import com.padmakar.phonesehield.data.local.entity.IntruderPhotoEntity
import com.padmakar.phonesehield.data.local.entity.MonitoringConfigurationEntity
import com.padmakar.phonesehield.data.local.entity.SecurityEventEntity
import com.padmakar.phonesehield.data.local.entity.SecurityReportEntity
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.MonitoringConfiguration
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SecurityReportSnapshot

fun SecurityEventEntity.toDomain(): SecurityEvent = SecurityEvent(
    id = id,
    title = title,
    description = description,
    eventType = eventType,
    detectionMethod = detectionMethod,
    severity = severity,
    sourceModule = sourceModule,
    timestampMillis = timestampMillis,
    relatedPhotoId = relatedPhotoId,
    captureStatus = captureStatus,
    captureFailureReason = captureFailureReason,
    photoPath = photoPath,
    metadataNote = metadataNote,
    isAcknowledged = isAcknowledged,
)

fun SecurityEvent.toEntity(): SecurityEventEntity = SecurityEventEntity(
    id = id,
    title = title,
    description = description,
    eventType = eventType,
    detectionMethod = detectionMethod,
    severity = severity,
    sourceModule = sourceModule,
    timestampMillis = timestampMillis,
    relatedPhotoId = relatedPhotoId,
    captureStatus = captureStatus,
    captureFailureReason = captureFailureReason,
    photoPath = photoPath,
    metadataNote = metadataNote,
    isAcknowledged = isAcknowledged,
)

fun IntruderPhotoEntity.toDomain(): IntruderPhoto = IntruderPhoto(
    id = id,
    eventId = eventId,
    filePath = filePath,
    triggerReason = triggerReason,
    failedAttemptsCount = failedAttemptsCount,
    capturedWithConsent = capturedWithConsent,
    timestampMillis = timestampMillis,
    isReviewed = isReviewed,
)

fun IntruderPhoto.toEntity(): IntruderPhotoEntity = IntruderPhotoEntity(
    id = id,
    eventId = eventId,
    filePath = filePath,
    triggerReason = triggerReason,
    failedAttemptsCount = failedAttemptsCount,
    capturedWithConsent = capturedWithConsent,
    timestampMillis = timestampMillis,
    isReviewed = isReviewed,
)

fun AppUsageRecordEntity.toDomain(): AppUsageRecord = AppUsageRecord(
    id = id,
    packageName = packageName,
    appName = appName,
    usageDurationMillis = usageDurationMillis,
    lastTimeUsedMillis = lastTimeUsedMillis,
    bucketDateEpochDay = bucketDateEpochDay,
    syncedAtMillis = syncedAtMillis,
)

fun AppUsageRecord.toEntity(): AppUsageRecordEntity = AppUsageRecordEntity(
    id = id,
    packageName = packageName,
    appName = appName,
    usageDurationMillis = usageDurationMillis,
    lastTimeUsedMillis = lastTimeUsedMillis,
    bucketDateEpochDay = bucketDateEpochDay,
    syncedAtMillis = syncedAtMillis,
)

fun MonitoringConfigurationEntity.toDomain(): MonitoringConfiguration = MonitoringConfiguration(
    isMonitoringEnabled = isMonitoringEnabled,
    monitoringStartedAtMillis = monitoringStartedAtMillis,
    totalAccumulatedMonitoringMillis = totalAccumulatedMonitoringMillis,
    lastStoppedAtMillis = lastStoppedAtMillis,
    intruderConsentGranted = intruderConsentGranted,
    retentionDays = retentionDays,
    updatedAtMillis = updatedAtMillis,
)

fun SecurityReportEntity.toDomain(): SecurityReportSnapshot = SecurityReportSnapshot(
    id = id,
    title = title,
    totalEventsCount = totalEventsCount,
    suspiciousEventsCount = suspiciousEventsCount,
    intruderCapturesCount = intruderCapturesCount,
    postureLabel = postureLabel,
    generatedAtMillis = generatedAtMillis,
)
