package com.padmakar.phonesehield.domain.model

import com.padmakar.phonesehield.core.camera.OwnerFaceProfileCodec
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate

enum class EventType(val displayName: String) {
    SCREEN_ON("Screen ON"),
    SCREEN_OFF("Screen OFF"),
    DEVICE_UNLOCK("Successful Unlock"),
    FAILED_AUTH("Failed Auth"),
    INTRUDER_CAPTURE("Intruder Photo"),
    APP_USAGE("App Usage"),
    MONITORING_STARTED("Monitoring Started"),
    MONITORING_STOPPED("Monitoring Stopped"),
    CHARGER_DISCONNECTED("Charger Unplugged"),
    EDR_DETECTION("EDR Detection"),
    RESPONSE_ACTION("EDR Response"),
    PERMISSION_ALERT("Permission Alert"),
    OWNER_VERIFIED_WITH_OTHERS("Owner Verified (Others)"),
}

enum class DetectionMethod(val displayName: String, val explanation: String) {
    DETECTED(
        displayName = "Detected",
        explanation = "Directly observed via an Android system broadcast, DeviceAdminReceiver callback, or user-triggered action.",
    ),
    INFERRED(
        displayName = "Inferred",
        explanation = "Derived from UsageStatsManager aggregate intervals or lifecycle transitions rather than a live hook.",
    ),
    UNAVAILABLE(
        displayName = "Unavailable",
        explanation = "Restricted by Android OS version, OEM policy, missing permission, or background execution limits.",
    ),
}

enum class EventSeverity(val displayName: String) {
    INFO("Info"),
    LOW("Low"),
    HIGH("High"),
    CRITICAL("Critical"),
}

enum class CaptureStatus(val displayName: String) {
    CAPTURED("Captured"),
    PHOTO_UNAVAILABLE("Photo Unavailable"),
    FAILED("Failed"),
    SKIPPED("Skipped"),
}

enum class DateRangeFilter(val label: String) {
    ALL_TIME("All Time"),
    TODAY("Today"),
    LAST_7_DAYS("7 Days"),
    LAST_30_DAYS("30 Days"),
}

enum class SortOrder(val label: String) {
    NEWEST_FIRST("Newest"),
    OLDEST_FIRST("Oldest"),
}

enum class ReportPeriod(val label: String, val days: Int) {
    DAILY("Daily", 1),
    WEEKLY("Weekly", 7),
    MONTHLY("Monthly", 30),
}

data class SecurityEvent(
    val id: Long = 0L,
    val title: String,
    val description: String,
    val eventType: EventType,
    val detectionMethod: DetectionMethod = DetectionMethod.DETECTED,
    val severity: EventSeverity,
    val sourceModule: String,
    val timestampMillis: Long,
    val relatedPhotoId: Long? = null,
    val captureStatus: CaptureStatus? = null,
    val captureFailureReason: String? = null,
    val photoPath: String? = null,
    val metadataNote: String? = null,
    val isAcknowledged: Boolean = false,
) {
    val isSuspicious: Boolean
        get() = eventType == EventType.FAILED_AUTH ||
            eventType == EventType.INTRUDER_CAPTURE ||
            eventType == EventType.CHARGER_DISCONNECTED ||
            ((eventType == EventType.EDR_DETECTION || eventType == EventType.PERMISSION_ALERT) &&
                (severity == EventSeverity.HIGH || severity == EventSeverity.CRITICAL)) ||
            severity == EventSeverity.HIGH ||
            severity == EventSeverity.CRITICAL

    val isOwnAppServiceLog: Boolean
        get() = sourceModule == "PhoneShieldMonitoringService" ||
            sourceModule == "BootCompletedReceiver" ||
            (sourceModule == "PermissionMonitor" && !isSuspicious) ||
            eventType == EventType.MONITORING_STARTED ||
            eventType == EventType.MONITORING_STOPPED
}

data class IntruderPhoto(
    val id: Long = 0L,
    val eventId: Long? = null,
    val filePath: String,
    val triggerReason: String,
    val failedAttemptsCount: Int,
    val capturedWithConsent: Boolean,
    val timestampMillis: Long,
    val isReviewed: Boolean = false,
)

data class AppUsageRecord(
    val id: Long = 0L,
    val packageName: String,
    val appName: String,
    val usageDurationMillis: Long,
    val lastTimeUsedMillis: Long,
    val bucketDateEpochDay: Long,
    val syncedAtMillis: Long,
)

data class AppUsageSessionLog(
    val id: String,
    val packageName: String,
    val appName: String,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val durationMillis: Long,
    val bucketDateEpochDay: Long,
)

data class MonitoringConfiguration(
    val isMonitoringEnabled: Boolean = false,
    val monitoringStartedAtMillis: Long? = null,
    val totalAccumulatedMonitoringMillis: Long = 0L,
    val lastStoppedAtMillis: Long? = null,
    val intruderConsentGranted: Boolean = false,
    val retentionDays: Int = 30,
    val updatedAtMillis: Long = 0L,
)

data class SecurityReportSnapshot(
    val id: Long = 0L,
    val title: String,
    val periodLabel: String = "Daily",
    val periodStartMillis: Long = 0L,
    val totalEventsCount: Int,
    val unlockCount: Int = 0,
    val failedAuthCount: Int = 0,
    val screenOnCount: Int = 0,
    val screenOffCount: Int = 0,
    val suspiciousEventsCount: Int,
    val intruderCapturesCount: Int,
    val appUsageCount: Int = 0,
    val monitoringDurationMillis: Long = 0L,
    val postureLabel: String,
    val summaryNotes: String = "",
    val isAutoGenerated: Boolean = false,
    val generatedAtMillis: Long,
)

data class SecuritySummary(
    val totalEventsCount: Int = 0,
    val failedAuthCount: Int = 0,
    val unlockCount: Int = 0,
    val screenOnCount: Int = 0,
    val screenOffCount: Int = 0,
    val suspiciousEventsCount: Int = 0,
    val unacknowledgedSuspiciousCount: Int = 0,
    val intruderPhotoCount: Int = 0,
    val unreviewedPhotoCount: Int = 0,
    val totalReportsCount: Int = 0,
    val lastSuspiciousEvent: SecurityEvent? = null,
    val lastEventTimestampMillis: Long? = null,
) {
    val hasSuspiciousActivity: Boolean
        get() = unacknowledgedSuspiciousCount > 0 || unreviewedPhotoCount > 0
}

data class DailyTrendPoint(
    val label: String,
    val epochDay: Long,
    val failedAuthCount: Int,
    val unlockCount: Int,
    val screenEventsCount: Int,
)

data class PermissionReadinessSnapshot(
    val hasCameraPermission: Boolean = false,
    val hasCameraHardware: Boolean = false,
    val hasFrontCamera: Boolean = false,
    val hasUsageAccess: Boolean = false,
    val isDeviceAdminActive: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val isBatteryOptimizationIgnored: Boolean = false,
    val isBiometricAvailable: Boolean = false,
    val isDeviceSecure: Boolean = false,
)

enum class SecurityCheckStatus {
    PASS,
    RECOMMENDED,
    ACTION_REQUIRED,
}

data class SecurityCheckItem(
    val id: String,
    val title: String,
    val detail: String,
    val pointsAwarded: Int,
    val maxPoints: Int,
    val status: SecurityCheckStatus,
    val actionLabel: String? = null,
)

data class SecurityPostureAudit(
    val score: Int = 0,
    val gradeLabel: String = "Needs Attention",
    val checks: List<SecurityCheckItem> = emptyList(),
)

enum class CameraMonitoringAvailability(val label: String, val detail: String) {
    READY_FOREGROUND_SERVICE(
        label = "Armed (Foreground Service)",
        detail = "Front-camera foreground session is active. Unlock attempts will try CameraX capture when permitted by Android OS.",
    ),
    OPTED_OUT(
        label = "Disabled (Opt-In)",
        detail = "Unlock photo monitoring is disabled. Enable it in Settings to arm front-camera unlock capture.",
    ),
    CONSENT_REQUIRED(
        label = "Consent Required",
        detail = "Explicit user camera capture consent is required before unlock photo monitoring can run.",
    ),
    FRONT_CAMERA_UNAVAILABLE(
        label = "No Front Camera",
        detail = "This device does not report a front-facing camera. Rear camera fallback is disabled for privacy.",
    ),
    PERMISSION_REQUIRED(
        label = "Camera Permission Needed",
        detail = "Grant CAMERA permission in Settings or Intruder Vault before arming unlock photo monitoring.",
    ),
    MONITORING_STOPPED(
        label = "Service Stopped",
        detail = "Start Device Event Monitoring from the Dashboard while PhoneShield is open so Android permits camera FGS capability.",
    ),
    FGS_CAMERA_REBIND_REQUIRED(
        label = "Restart Service to Arm",
        detail = "Monitoring service is running without camera FGS capability. Stop and restart monitoring from the foreground app.",
    ),
}

enum class ModuleReadinessState {
    ACTIVE,
    STANDBY,
    ATTENTION,
}

data class ProtectionModuleStatus(
    val id: String,
    val title: String,
    val subtitle: String,
    val statusLabel: String,
    val readiness: ModuleReadinessState,
)

enum class ThemeMode(val label: String) {
    DARK("Dark Navy"),
    LIGHT("Light"),
    SYSTEM("System"),
}

data class SecurityPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val suspiciousAlertsEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val highContrastAlerts: Boolean = true,
    val biometricLockEnabled: Boolean = false,
    val intruderCaptureConsent: Boolean = false,
    val unlockPhotoMonitoringEnabled: Boolean = false,
    val captureCooldownSeconds: Int = 30,
    val failedUnlockThreshold: Int = 3,
    val reportRetentionDays: Int = 30,
    val autoSirenOnFailedAuth: Boolean = false,
    val autoSirenOnStrangerDetected: Boolean = true,
    val antiTamperOnCoverOrFlipEnabled: Boolean = true,
    val strictOwnerFaceRequiredEnabled: Boolean = false,
    val chargerUnplugAlertEnabled: Boolean = false,
    val ignoreStationaryPowerOffEnabled: Boolean = true,
    val chargerArmedWhilePlugged: Boolean = false,
    val shutdownWhileChargingAtMillis: Long = 0L,
    val pendingChargerTamperPhotoCapture: Boolean = false,
    val trustedPackages: Set<String> = emptySet(),
    val lastNetworkSweepMillis: Long? = null,
    val ignoreOwnerUnlocksEnabled: Boolean = true,
    val ownerFaceTemplatesJson: String = "",
    val ownerFaceLastEnrolledAtMillis: Long? = null,
    val lastFailedAuthAtMillis: Long? = null,
    val ownerMatchThresholdPercent: Int = 65,
    val multiFacePolicy: com.padmakar.phonesehield.core.camera.MultiFacePolicy =
        com.padmakar.phonesehield.core.camera.MultiFacePolicy.OWNER_PRESENT_WINS,
    val hasCompletedWalkthrough: Boolean = false,
    val permissionGrantSnapshotJson: String = "",
    val lastSpoofingAlertSignature: String = "",
) {
    val ownerFaceTemplates: List<OwnerFaceTemplate>
        get() = OwnerFaceProfileCodec.decode(ownerFaceTemplatesJson)

    val hasOwnerFaceProfile: Boolean
        get() = ownerFaceTemplates.isNotEmpty()
}
