package com.padmakar.phonesehield.domain.model

enum class ThreatSeverity(val label: String, val weight: Int) {
    CRITICAL("Critical", 4),
    HIGH("High", 3),
    MEDIUM("Medium", 2),
    LOW("Low", 1),
    INFO("Clean", 0),
}

enum class EdrFindingCategory(val label: String) {
    INTEGRITY("OS Integrity"),
    NETWORK("Network Shield"),
    SYSTEM_HARDENING("Hardening"),
    APP_RISK("App Risk"),
}

enum class EdrRemediationTarget {
    NONE,
    DEVELOPER_SETTINGS,
    SECURITY_SETTINGS,
    NETWORK_SETTINGS,
    DISPLAY_SETTINGS,
    SYSTEM_UPDATE_SETTINGS,
    APP_DETAILS,
}

data class EdrFinding(
    val id: String,
    val title: String,
    val detail: String,
    val category: EdrFindingCategory,
    val severity: ThreatSeverity,
    val isActiveThreat: Boolean,
    val recommendation: String,
    val remediationTarget: EdrRemediationTarget = EdrRemediationTarget.NONE,
    val remediationLabel: String? = null,
    val targetPackage: String? = null,
)

data class NetworkPostureSnapshot(
    val isConnected: Boolean = false,
    val transportLabel: String = "Offline",
    val isVpnActive: Boolean = false,
    val isPrivateDnsActive: Boolean = false,
    val privateDnsHost: String? = null,
    val isCaptivePortal: Boolean = false,
    val isValidated: Boolean = true,
    val riskSummary: String = "No active network",
)

data class DeviceIntegritySnapshot(
    val isUsbDebuggingEnabled: Boolean = false,
    val isDeveloperOptionsEnabled: Boolean = false,
    val hasRootIndicators: Boolean = false,
    val isTestKeysBuild: Boolean = false,
    val securityPatchLevel: String = "Unknown",
    val securityPatchAgeDays: Long? = null,
    val screenTimeoutMillis: Long = 60_000L,
    val isStorageEncrypted: Boolean = true,
)

data class InstalledAppRiskItem(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val installerLabel: String,
    val isSideloaded: Boolean,
    val isDebuggable: Boolean,
    val isSystemApp: Boolean,
    val isTrusted: Boolean,
    val riskScore: Int,
    val severity: ThreatSeverity,
    val riskyPermissions: List<String>,
    val riskReasons: List<String>,
)

data class EdrSweepReport(
    val scannedAtMillis: Long = 0L,
    val postureScore: Int = 100,
    val threatLevelLabel: String = "Secure",
    val integrity: DeviceIntegritySnapshot = DeviceIntegritySnapshot(),
    val network: NetworkPostureSnapshot = NetworkPostureSnapshot(),
    val findings: List<EdrFinding> = emptyList(),
    val appRisks: List<InstalledAppRiskItem> = emptyList(),
    val totalScannedApps: Int = 0,
    val flaggedAppsCount: Int = 0,
    val sideloadedAppsCount: Int = 0,
)
