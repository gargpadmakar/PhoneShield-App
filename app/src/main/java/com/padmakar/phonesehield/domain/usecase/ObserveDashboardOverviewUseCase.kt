package com.padmakar.phonesehield.domain.usecase

import com.padmakar.phonesehield.domain.model.AppUsageRecord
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

data class DashboardOverview(
    val summary: SecuritySummary,
    val monitoringConfig: MonitoringConfiguration,
    val recentEvents: List<SecurityEvent>,
    val topAppUsage: List<AppUsageRecord>,
    val modules: List<ProtectionModuleStatus>,
    val preferences: SecurityPreferences,
    val permissions: PermissionReadinessSnapshot,
)

class ObserveDashboardOverviewUseCase @Inject constructor(
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
) {
    operator fun invoke(
        permissionsFlow: Flow<PermissionReadinessSnapshot>,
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
        ) { usage, prefs, permissions ->
            Triple(usage, prefs, permissions)
        }

        return combine(coreFlow, auxFlow) { core, aux ->
            val summary = core.first
            val config = core.second
            val recentEvents = core.third
            val usage = aux.first.take(4)
            val prefs = aux.second
            val permissions = aux.third

            val modules = listOf(
                ProtectionModuleStatus(
                    id = "monitoring_service",
                    title = "Device Event Monitor",
                    subtitle = if (config.isMonitoringEnabled) {
                        "Listening for Screen ON/OFF & Unlock broadcasts"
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
                    title = "CameraX Intruder Vault",
                    subtitle = when {
                        !permissions.hasCameraHardware -> "No camera hardware detected"
                        !prefs.intruderCaptureConsent -> "Awaiting explicit user capture consent"
                        !permissions.hasCameraPermission -> "Camera permission required for foreground capture"
                        else -> "Foreground CameraX capture ready"
                    },
                    statusLabel = when {
                        !permissions.hasCameraHardware -> "Unavailable"
                        prefs.intruderCaptureConsent && permissions.hasCameraPermission -> "Ready"
                        else -> "Consent/Perm"
                    },
                    readiness = if (permissions.hasCameraHardware && prefs.intruderCaptureConsent && permissions.hasCameraPermission) {
                        ModuleReadinessState.ACTIVE
                    } else {
                        ModuleReadinessState.STANDBY
                    },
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
            )
        }
    }
}
