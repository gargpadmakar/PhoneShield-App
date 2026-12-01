package com.padmakar.phonesehield.domain.usecase

import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.CameraMonitoringAvailability
import com.padmakar.phonesehield.domain.model.ModuleReadinessState
import com.padmakar.phonesehield.domain.model.MonitoringConfiguration
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import com.padmakar.phonesehield.domain.model.ProtectionModuleStatus
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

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
)

class ObserveDashboardOverviewUseCase @Inject constructor(
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
) {
    operator fun invoke(
        permissionsFlow: Flow<PermissionReadinessSnapshot>,
        isCameraFgsActiveFlow: Flow<Boolean> = flowOf(false),
    ): Flow<DashboardOverview> {
        val todayEpochDay = LocalDate.now().toEpochDay()
        val coreFlow = combine(
            securityRepository.observeSecuritySummary(),
            securityRepository.observeMonitoringConfiguration(),
            securityRepository.observeRecentEvents(limit = 6),
        ) { summary, config, recentEvents ->
            Triple(summary, config, recentEvents)
        }

        val auxFlow = combine(
            securityRepository.observeAppUsageRecords(sinceEpochDay = todayEpochDay),
            preferencesRepository.observePreferences(),
            permissionsFlow,
            isCameraFgsActiveFlow,
        ) { usage, prefs, permissions, cameraFgsActive ->
            AuxSnapshot(usage, prefs, permissions, cameraFgsActive)
        }

        return combine(coreFlow, auxFlow) { core, aux ->
            val summary = core.first
            val config = core.second
            val recentEvents = core.third
            val usage = aux.usage.take(4)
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
            )
        }
    }

    private data class AuxSnapshot(
        val usage: List<AppUsageRecord>,
        val prefs: SecurityPreferences,
        val permissions: PermissionReadinessSnapshot,
        val cameraFgsActive: Boolean,
    )
}
