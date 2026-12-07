package com.padmakar.phonesehield.receiver

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import com.padmakar.phonesehield.core.camera.UnlockMonitoringCoordinator
import com.padmakar.phonesehield.core.notification.PhoneShieldNotificationManager
import com.padmakar.phonesehield.core.security.AntiTheftAlarmManager
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.service.MonitoringController
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class PhoneShieldDeviceAdminReceiver : DeviceAdminReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface DeviceAdminEntryPoint {
        fun securityRepository(): SecurityRepository
        fun preferencesRepository(): PreferencesRepository
        fun notificationManager(): PhoneShieldNotificationManager
        fun antiTheftAlarmManager(): AntiTheftAlarmManager
        fun unlockMonitoringCoordinator(): UnlockMonitoringCoordinator
        fun monitoringController(): MonitoringController
    }

    private fun entryPoint(context: Context): DeviceAdminEntryPoint =
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            DeviceAdminEntryPoint::class.java,
        )

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        val pendingResult = goAsync()
        val ep = entryPoint(context)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ep.securityRepository().recordSecurityEvent(
                    SecurityEvent(
                        title = "Device Administrator Enabled",
                        description = "PhoneShield watch-login callback activated. Supported failed unlock events will be logged without accessing credentials.",
                        eventType = EventType.MONITORING_STARTED,
                        detectionMethod = DetectionMethod.DETECTED,
                        severity = EventSeverity.INFO,
                        sourceModule = "DeviceAdminReceiver",
                        timestampMillis = System.currentTimeMillis(),
                    )
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        val pendingResult = goAsync()
        val ep = entryPoint(context)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ep.securityRepository().recordSecurityEvent(
                    SecurityEvent(
                        title = "Device Administrator Disabled",
                        description = "PhoneShield watch-login policy deactivated. Failed unlock callbacks are no longer delivered by Android.",
                        eventType = EventType.MONITORING_STOPPED,
                        detectionMethod = DetectionMethod.DETECTED,
                        severity = EventSeverity.LOW,
                        sourceModule = "DeviceAdminReceiver",
                        timestampMillis = System.currentTimeMillis(),
                    )
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onPasswordFailed(context: Context, intent: Intent, user: UserHandle) {
        super.onPasswordFailed(context, intent, user)
        val pendingResult = goAsync()
        val ep = entryPoint(context)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val nowMillis = System.currentTimeMillis()
                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                val failedCount = runCatching { dpm?.currentFailedPasswordAttempts ?: 1 }.getOrDefault(1)
                val handled = withTimeoutOrNull(7_500L) {
                    ep.unlockMonitoringCoordinator().handleFailedAuthAttempt(
                        timestampMillis = nowMillis,
                        failedCount = failedCount,
                        isCameraFgsEligible = ep.monitoringController().isCameraFgsActive.value,
                    )
                }
                if (handled == null) {
                    ep.preferencesRepository().setLastFailedAuthAtMillis(nowMillis)
                    val prefs = ep.preferencesRepository().observePreferences().first()
                    val reachedThreshold = failedCount >= prefs.failedUnlockThreshold
                    ep.securityRepository().recordSecurityEvent(
                        SecurityEvent(
                            title = "Failed Authentication Callback",
                            description = "Android reported a failed device unlock attempt (#$failedCount). No PIN, password, or pattern data was accessed.",
                            eventType = EventType.FAILED_AUTH,
                            detectionMethod = DetectionMethod.DETECTED,
                            severity = if (reachedThreshold) EventSeverity.CRITICAL else EventSeverity.HIGH,
                            sourceModule = "DeviceAdminReceiver",
                            timestampMillis = nowMillis,
                            metadataNote = "Consecutive failed attempts reported by DevicePolicyManager: $failedCount",
                        )
                    )
                    if (reachedThreshold && prefs.autoSirenOnFailedAuth) {
                        ep.antiTheftAlarmManager().startAlarm(
                            reason = "Failed unlock threshold ($failedCount attempts) exceeded.",
                        )
                    }
                    if (reachedThreshold && prefs.suspiciousAlertsEnabled && prefs.notificationsEnabled) {
                        ep.notificationManager().postSecurityAlert(
                            title = "Suspicious Unlock Attempts ($failedCount)",
                            body = "DeviceAdminReceiver reported $failedCount failed unlock attempts. Open PhoneShield to review activity.",
                            includeStopAlarmAction = prefs.autoSirenOnFailedAuth,
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onPasswordSucceeded(context: Context, intent: Intent, user: UserHandle) {
        super.onPasswordSucceeded(context, intent, user)
        val pendingResult = goAsync()
        val ep = entryPoint(context)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ep.securityRepository().recordSecurityEvent(
                    SecurityEvent(
                        title = "Device Authentication Succeeded",
                        description = "DevicePolicyManager reported a successful authentication.",
                        eventType = EventType.DEVICE_UNLOCK,
                        detectionMethod = DetectionMethod.DETECTED,
                        severity = EventSeverity.INFO,
                        sourceModule = "DeviceAdminReceiver",
                        timestampMillis = System.currentTimeMillis(),
                    )
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
