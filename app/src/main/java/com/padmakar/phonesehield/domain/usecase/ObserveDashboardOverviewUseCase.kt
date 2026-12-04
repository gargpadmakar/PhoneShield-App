package com.padmakar.phonesehield.domain.usecase

import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.CameraMonitoringAvailability
import com.padmakar.phonesehield.domain.model.ModuleReadinessState
import com.padmakar.phonesehield.domain.model.MonitoringConfiguration
import com.padmakar.phonesehield.domain.model.NetworkGuardSummary
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import com.padmakar.phonesehield.domain.model.ProtectionModuleStatus
import com.padmakar.phonesehield.domain.model.SecurityCheckItem
import com.padmakar.phonesehield.domain.model.SecurityCheckStatus
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SecurityPostureAudit
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

data class DashboardOverview(
    val summary: SecuritySummary,
    val monitoringConfig: MonitoringConfiguration,
    val recentEvents: List<SecurityEvent>,
    val topAppUsage: List<AppUsageRecord>,
    val modules: List<ProtectionModuleStatus>,
    val preferences: SecurityPreferences,
    val permissions: PermissionReadinessSnapshot,
    val isCameraFgsActive: Boolean = false,
    val cameraAvailability: CameraMonitoringAvailability = CameraMonitoringAvailability.OPTED_OUT,
    val postureAudit: SecurityPostureAudit = SecurityPostureAudit(),
    val todayScreenTimeMillis: Long = 0L,
    val trackedAppsTodayCount: Int = 0,
    val todayUnlockCount: Int = 0,
    val allTodayAppUsage: List<AppUsageRecord> = emptyList(),
    val networkGuardSummary: NetworkGuardSummary = NetworkGuardSummary(),
)

class ObserveDashboardOverviewUseCase @Inject constructor(
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
) {
    operator fun invoke(
        permissionsFlow: Flow<PermissionReadinessSnapshot>,
        isCameraFgsActiveFlow: Flow<Boolean> = flowOf(false),
    ): Flow<DashboardOverview> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todayEpochDay = today.toEpochDay()
        val todayStartMillis = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val coreFlow = combine(
            securityRepository.observeSecuritySummary(),
            securityRepository.observeMonitoringConfiguration(),
            securityRepository.observeRecentEvents(limit = 6),
            securityRepository.observeUnlockCountSince(todayStartMillis),
        ) { summary, config, recentEvents, todayUnlocks ->
            CoreSnapshot(summary, config, recentEvents, todayUnlocks)
        }

        val networkGuardFlow = securityRepository.observeNetworkGuardSummary(
            lastSweepMillisFlow = preferencesRepository.observePreferences().map { it.lastNetworkSweepMillis },
        )

        val auxFlow = combine(
            securityRepository.observeAppUsageRecords(sinceEpochDay = todayEpochDay),
            preferencesRepository.observePreferences(),
            permissionsFlow,
            isCameraFgsActiveFlow,
            networkGuardFlow,
        ) { usage, prefs, permissions, cameraFgsActive, networkGuard ->
            AuxSnapshot(usage, prefs, permissions, cameraFgsActive, networkGuard)
        }

        return combine(coreFlow, auxFlow) { core, aux ->
            val summary = core.summary
            val config = core.config
            val recentEvents = core.recentEvents
            val todayUnlockCount = core.todayUnlocks
            val allUsageToday = aux.usage.filterNot { it.packageName == "com.padmakar.phonesehield" }
            val todayScreenTimeMillis = allUsageToday.sumOf { it.usageDurationMillis }
            val trackedAppsTodayCount = allUsageToday.size
            val usage = allUsageToday.take(4)
            val prefs = aux.prefs
            val permissions = aux.permissions
            val cameraFgsActive = aux.cameraFgsActive

            val cameraAvailability = when {
                !prefs.unlockPhotoMonitoringEnabled -> CameraMonitoringAvailability.OPTED_OUT
                !prefs.intruderCaptureConsent -> CameraMonitoringAvailability.CONSENT_REQUIRED
                !permissions.hasFrontCamera -> CameraMonitoringAvailability.FRONT_CAMERA_UNAVAILABLE
                !permissions.hasCameraPermission -> CameraMonitoringAvailability.PERMISSION_REQUIRED
                !config.isMonitoringEnabled -> CameraMonitoringAvailability.MONITORING_STOPPED
                !cameraFgsActive -> CameraMonitoringAvailability.FGS_CAMERA_REBIND_REQUIRED
                else -> CameraMonitoringAvailability.READY_FOREGROUND_SERVICE
            }

            val intruderSubtitle = when {
                prefs.unlockPhotoMonitoringEnabled -> when (cameraAvailability) {
                    CameraMonitoringAvailability.READY_FOREGROUND_SERVICE ->
                        "Armed (FGS) • Front camera on unlock (${prefs.captureCooldownSeconds}s cooldown)"
                    CameraMonitoringAvailability.CONSENT_REQUIRED ->
                        "Unlock capture enabled • Grant explicit camera consent"
                    CameraMonitoringAvailability.FRONT_CAMERA_UNAVAILABLE ->
                        "No front camera available (rear fallback disabled)"
                    CameraMonitoringAvailability.PERMISSION_REQUIRED ->
                        "Grant CAMERA permission to arm unlock photo capture"
                    CameraMonitoringAvailability.MONITORING_STOPPED ->
                        "Start monitoring from PhoneShield to arm camera FGS"
                    CameraMonitoringAvailability.FGS_CAMERA_REBIND_REQUIRED ->
                        "Stop & restart monitoring from foreground to arm camera FGS"
                    CameraMonitoringAvailability.OPTED_OUT ->
                        "Unlock photo capture disabled"
                }
                !permissions.hasCameraHardware -> "No camera hardware detected"
                !prefs.intruderCaptureConsent -> "Awaiting explicit user capture consent"
                !permissions.hasCameraPermission -> "Camera permission required for foreground capture"
                else -> "Foreground CameraX ready • Unlock auto-capture off"
            }

            val intruderStatusLabel = when {
                prefs.unlockPhotoMonitoringEnabled -> when (cameraAvailability) {
                    CameraMonitoringAvailability.READY_FOREGROUND_SERVICE -> "Armed"
                    CameraMonitoringAvailability.FRONT_CAMERA_UNAVAILABLE -> "No Front Cam"
                    CameraMonitoringAvailability.CONSENT_REQUIRED,
                    CameraMonitoringAvailability.PERMISSION_REQUIRED,
                    CameraMonitoringAvailability.FGS_CAMERA_REBIND_REQUIRED -> "Action"
                    else -> "Standby"
                }
                !permissions.hasCameraHardware -> "Unavailable"
                prefs.intruderCaptureConsent && permissions.hasCameraPermission -> "Ready"
                else -> "Consent/Perm"
            }

            val intruderReadiness = when {
                prefs.unlockPhotoMonitoringEnabled -> when (cameraAvailability) {
                    CameraMonitoringAvailability.READY_FOREGROUND_SERVICE -> ModuleReadinessState.ACTIVE
                    CameraMonitoringAvailability.MONITORING_STOPPED -> ModuleReadinessState.STANDBY
                    else -> ModuleReadinessState.ATTENTION
                }
                permissions.hasCameraHardware && prefs.intruderCaptureConsent && permissions.hasCameraPermission ->
                    ModuleReadinessState.ACTIVE
                else -> ModuleReadinessState.STANDBY
            }

            val modules = listOf(
                ProtectionModuleStatus(
                    id = "monitoring_service",
                    title = "Device Event Monitor",
                    subtitle = if (config.isMonitoringEnabled) {
                        if (cameraFgsActive) {
                            "Foreground service + camera FGS active for Screen & Unlock events"
                        } else {
                            "Listening for Screen ON/OFF & Unlock broadcasts"
                        }
                    } else {
                        "Tap Start Monitoring to observe screen & unlock events"
                    },
                    statusLabel = if (config.isMonitoringEnabled) "Active" else "Stopped",
                    readiness = if (config.isMonitoringEnabled) {
                        ModuleReadinessState.ACTIVE
                    } else {
                        ModuleReadinessState.STANDBY
                    },
                ),
                ProtectionModuleStatus(
                    id = "device_admin",
                    title = "Device Admin Guard",
                    subtitle = if (permissions.isDeviceAdminActive) {
                        "Active • Watching supported failed login callbacks"
                    } else {
                        "Inactive • Enable Device Admin for failed-auth callbacks"
                    },
                    statusLabel = if (permissions.isDeviceAdminActive) "Active" else "Disabled",
                    readiness = if (permissions.isDeviceAdminActive) {
                        ModuleReadinessState.ACTIVE
                    } else {
                        ModuleReadinessState.ATTENTION
                    },
                ),
                ProtectionModuleStatus(
                    id = "intruder_camera",
                    title = "Front Camera Unlock & Vault",
                    subtitle = intruderSubtitle,
                    statusLabel = intruderStatusLabel,
                    readiness = intruderReadiness,
                ),
                ProtectionModuleStatus(
                    id = "usage_stats",
                    title = "App Usage Insights",
                    subtitle = if (permissions.hasUsageAccess) {
                        "UsageStatsManager granted • Daily & weekly summaries active"
                    } else {
                        "Grant Usage Access in Android Settings for app usage stats"
                    },
                    statusLabel = if (permissions.hasUsageAccess) "Active" else "No Access",
                    readiness = if (permissions.hasUsageAccess) {
                        ModuleReadinessState.ACTIVE
                    } else {
                        ModuleReadinessState.STANDBY
                    },
                ),
            )

            val checks = listOf(
                SecurityCheckItem(
                    id = "screen_lock",
                    title = "Device Screen Lock",
                    detail = if (permissions.isDeviceSecure) {
                        "PIN, pattern, or password lockscreen is active"
                    } else {
                        "Set a lockscreen PIN/password so Android can protect unlocks"
                    },
                    pointsAwarded = if (permissions.isDeviceSecure) 25 else 0,
                    maxPoints = 25,
                    status = if (permissions.isDeviceSecure) SecurityCheckStatus.PASS else SecurityCheckStatus.ACTION_REQUIRED,
                    actionLabel = if (permissions.isDeviceSecure) null else "Lock Settings",
                ),
                SecurityCheckItem(
                    id = "biometric",
                    title = "Biometric / Credential Gate",
                    detail = if (permissions.isBiometricAvailable) {
                        "Biometric or device credential authentication ready"
                    } else {
                        "No enrolled biometric or strong credential detected"
                    },
                    pointsAwarded = if (permissions.isBiometricAvailable) 15 else 0,
                    maxPoints = 15,
                    status = if (permissions.isBiometricAvailable) SecurityCheckStatus.PASS else SecurityCheckStatus.RECOMMENDED,
                ),
                SecurityCheckItem(
                    id = "monitoring",
                    title = "Foreground Event Monitor",
                    detail = if (config.isMonitoringEnabled) {
                        "Actively listening for screen, unlock, and power events"
                    } else {
                        "Start monitoring above to capture live device events"
                    },
                    pointsAwarded = if (config.isMonitoringEnabled) 20 else 0,
                    maxPoints = 20,
                    status = if (config.isMonitoringEnabled) SecurityCheckStatus.PASS else SecurityCheckStatus.ACTION_REQUIRED,
                ),
                SecurityCheckItem(
                    id = "device_admin",
                    title = "Failed-Unlock Watch Policy",
                    detail = if (permissions.isDeviceAdminActive) {
                        "Device Admin active for failed password callbacks"
                    } else {
                        "Activate Device Admin in Settings to monitor wrong PINs"
                    },
                    pointsAwarded = if (permissions.isDeviceAdminActive) 15 else 0,
                    maxPoints = 15,
                    status = if (permissions.isDeviceAdminActive) SecurityCheckStatus.PASS else SecurityCheckStatus.RECOMMENDED,
                ),
                SecurityCheckItem(
                    id = "camera_guard",
                    title = "Front-Camera Unlock Guard",
                    detail = if (cameraAvailability == CameraMonitoringAvailability.READY_FOREGROUND_SERVICE) {
                        "Camera FGS armed for unlock photo verification"
                    } else {
                        cameraAvailability.label
                    },
                    pointsAwarded = if (cameraAvailability == CameraMonitoringAvailability.READY_FOREGROUND_SERVICE) 15 else 0,
                    maxPoints = 15,
                    status = if (cameraAvailability == CameraMonitoringAvailability.READY_FOREGROUND_SERVICE) {
                        SecurityCheckStatus.PASS
                    } else {
                        SecurityCheckStatus.RECOMMENDED
                    },
                    actionLabel = if (cameraAvailability == CameraMonitoringAvailability.READY_FOREGROUND_SERVICE) {
                        null
                    } else {
                        "Open Vault"
                    },
                ),
                SecurityCheckItem(
                    id = "vault_hygiene",
                    title = "Unreviewed Capture Hygiene",
                    detail = if (summary.unreviewedPhotoCount == 0) {
                        "No pending unreviewed intruder captures"
                    } else {
                        "${summary.unreviewedPhotoCount} unreviewed photo(s) awaiting inspection"
                    },
                    pointsAwarded = if (summary.unreviewedPhotoCount == 0) 10 else 0,
                    maxPoints = 10,
                    status = if (summary.unreviewedPhotoCount == 0) SecurityCheckStatus.PASS else SecurityCheckStatus.ACTION_REQUIRED,
                    actionLabel = if (summary.unreviewedPhotoCount == 0) null else "Review",
                ),
            )
            val totalScore = checks.sumOf { it.pointsAwarded }.coerceIn(0, 100)
            val gradeLabel = when {
                totalScore >= 85 -> "Hardened"
                totalScore >= 60 -> "Protected"
                totalScore >= 35 -> "Basic"
                else -> "Needs Attention"
            }

            DashboardOverview(
                summary = summary,
                monitoringConfig = config,
                recentEvents = recentEvents,
                topAppUsage = usage,
                modules = modules,
                preferences = prefs,
                permissions = permissions,
                isCameraFgsActive = cameraFgsActive,
                cameraAvailability = cameraAvailability,
                postureAudit = SecurityPostureAudit(
                    score = totalScore,
                    gradeLabel = gradeLabel,
                    checks = checks,
                ),
                todayScreenTimeMillis = todayScreenTimeMillis,
                trackedAppsTodayCount = trackedAppsTodayCount,
                todayUnlockCount = todayUnlockCount,
                allTodayAppUsage = allUsageToday,
                networkGuardSummary = aux.networkGuard,
            )
        }
    }

    private data class CoreSnapshot(
        val summary: SecuritySummary,
        val config: MonitoringConfiguration,
        val recentEvents: List<SecurityEvent>,
        val todayUnlocks: Int,
    )

    private data class AuxSnapshot(
        val usage: List<AppUsageRecord>,
        val prefs: SecurityPreferences,
        val permissions: PermissionReadinessSnapshot,
        val cameraFgsActive: Boolean,
        val networkGuard: NetworkGuardSummary,
    )
}
