package com.padmakar.phonesehield.domain.model

enum class SensitivePermissionType(
    val label: String,
    val shortLabel: String,
) {
    CONTACTS("Contacts", "Contacts"),
    CAMERA("Camera", "Camera"),
    LOCATION("Location", "Location"),
    AUDIO("Audio / Mic", "Audio"),
    VIDEO_MEDIA("Video / Media", "Video & Media"),
    SMS_CALL("SMS / Call Log", "SMS & Calls"),
}

enum class PermissionNeedVerdict(val label: String, val weight: Int) {
    UNNECESSARY("Not Needed", 3),
    OPTIONAL_REVIEW("Optional", 2),
    NEEDED("Needed", 1),
}

enum class AppFunctionalCategory(val label: String) {
    GAME("Game"),
    AUDIO_MUSIC("Audio & Music"),
    VIDEO_STREAMING("Video & Player"),
    PHOTO_CAMERA("Photo & Camera"),
    MAPS_TRAVEL("Maps & Travel"),
    SOCIAL_MESSAGING("Social & Messaging"),
    FINANCE_SHOPPING("Finance & Shopping"),
    NEWS_BOOKS("News & Reading"),
    UTILITY_TOOLS("Utility & Tools"),
    GENERAL_APP("General App"),
}

data class SensitivePermissionFinding(
    val type: SensitivePermissionType,
    val androidPermission: String,
    val verdict: PermissionNeedVerdict,
    val reason: String,
)

data class AppPermissionAuditItem(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val category: AppFunctionalCategory,
    val installerLabel: String,
    val isSystemApp: Boolean,
    val isTrusted: Boolean,
    val findings: List<SensitivePermissionFinding>,
    val unnecessaryCount: Int,
    val optionalCount: Int,
    val neededCount: Int,
    val excessRiskScore: Int,
) {
    val overallStatusLabel: String
        get() = when {
            isTrusted -> "Expected"
            unnecessaryCount > 0 -> "Not Needed ($unnecessaryCount)"
            optionalCount > 0 -> "Optional ($optionalCount)"
            else -> "Needed"
        }
}

enum class LocationSpoofingRiskLevel(val label: String) {
    CLEAN("No Spoofing"),
    CAPABLE("Mock Permission Found"),
    ACTIVE("Active Spoofer"),
}

data class LocationSpoofingAppFinding(
    val packageName: String,
    val appName: String,
    val installerLabel: String,
    val isSystemApp: Boolean,
    val isActiveMockLocationOp: Boolean,
    val declaresMockLocationPermission: Boolean,
    val matchesSpooferSignature: Boolean,
    val reason: String,
)

data class LocationSpoofingAuditReport(
    val auditedAtMillis: Long = 0L,
    val isDeveloperOptionsEnabled: Boolean = false,
    val legacyMockSettingEnabled: Boolean = false,
    val riskLevel: LocationSpoofingRiskLevel = LocationSpoofingRiskLevel.CLEAN,
    val flaggedApps: List<LocationSpoofingAppFinding> = emptyList(),
) {
    val isSpoofingDetected: Boolean
        get() = flaggedApps.isNotEmpty() || legacyMockSettingEnabled
}

data class PermissionAuditSummary(
    val scannedAtMillis: Long = 0L,
    val totalAppsAudited: Int = 0,
    val appsWithSensitivePermissions: Int = 0,
    val overPrivilegedAppsCount: Int = 0,
    val optionalReviewAppsCount: Int = 0,
    val contactsCount: Int = 0,
    val cameraCount: Int = 0,
    val locationCount: Int = 0,
    val audioCount: Int = 0,
    val videoMediaCount: Int = 0,
    val smsCallCount: Int = 0,
    val locationSpoofingCount: Int = 0,
    val hasActiveLocationSpoofer: Boolean = false,
)

data class PermissionAuditReport(
    val summary: PermissionAuditSummary = PermissionAuditSummary(),
    val apps: List<AppPermissionAuditItem> = emptyList(),
    val locationSpoofing: LocationSpoofingAuditReport = LocationSpoofingAuditReport(),
)
