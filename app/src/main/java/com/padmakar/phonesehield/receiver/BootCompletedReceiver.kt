package com.padmakar.phonesehield.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.padmakar.phonesehield.core.camera.UnlockMonitoringCoordinator
import com.padmakar.phonesehield.core.notification.PhoneShieldNotificationManager
import com.padmakar.phonesehield.core.security.AntiTheftAlarmManager
import com.padmakar.phonesehield.core.security.DevicePowerStateReader
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.service.MonitoringController
import com.padmakar.phonesehield.service.MonitoringStartResult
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

class BootCompletedReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface BootReceiverEntryPoint {
        fun securityRepository(): SecurityRepository
        fun preferencesRepository(): PreferencesRepository
        fun notificationManager(): PhoneShieldNotificationManager
        fun unlockMonitoringCoordinator(): UnlockMonitoringCoordinator
        fun monitoringController(): MonitoringController
        fun powerStateReader(): DevicePowerStateReader
        fun antiTheftAlarmManager(): AntiTheftAlarmManager
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        val appContext = context?.applicationContext ?: return
        val pendingResult = goAsync()
        val ep = EntryPointAccessors.fromApplication(appContext, BootReceiverEntryPoint::class.java)

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                when (action) {
                    Intent.ACTION_SHUTDOWN,
                    ACTION_QUICKBOOT_POWEROFF -> {
                        withTimeoutOrNull(4_000L) {
                            ep.unlockMonitoringCoordinator().handleDeviceShutdown(
                                timestampMillis = now,
                                isCameraFgsEligible = ep.monitoringController().isCameraFgsActive.value,
                            )
                        }
                    }

                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        val repo = ep.securityRepository()
                        val prefsRepo = ep.preferencesRepository()
                        val prefs = prefsRepo.observePreferences().first()
                        val config = repo.getMonitoringConfiguration()
                        val isChargingNow = ep.powerStateReader().isChargerConnected()

                        val wasChargingBeforeOff = prefs.chargerUnplugAlertEnabled &&
                            (prefs.shutdownWhileChargingAtMillis > 0L || prefs.chargerArmedWhilePlugged)

                        if (wasChargingBeforeOff) {
                            if (!isChargingNow) {
                                prefsRepo.setChargerPowerSnapshot(
                                    armedWhilePlugged = false,
                                    shutdownWhileChargingAtMillis = 0L,
                                    pendingTamperPhotoCapture = true,
                                )
                                val title = "Charger Unplugged While Powered Off"
                                val body = "Device was charging before power-off, and charger is now disconnected after reboot. Evidence photo queued for next unlock."
                                repo.recordSecurityEvent(
                                    SecurityEvent(
                                        title = title,
                                        description = body,
                                        eventType = EventType.CHARGER_DISCONNECTED,
                                        detectionMethod = DetectionMethod.DETECTED,
                                        severity = EventSeverity.CRITICAL,
                                        sourceModule = "ChargerGuardReceiver",
                                        timestampMillis = now,
                                        captureStatus = CaptureStatus.PHOTO_UNAVAILABLE,
                                        captureFailureReason = "Charger removed while device was powered off; photo queued for next unlock.",
                                        metadataNote = "Action: $action",
                                    )
                                )
                                ep.antiTheftAlarmManager().startAlarm(
                                    reason = "Charger was unplugged while device was powered off.",
                                )
                                if (prefs.notificationsEnabled) {
                                    ep.notificationManager().postSecurityAlert(
                                        title = title,
                                        body = body,
                                        notificationId = PhoneShieldNotificationManager.REBOOT_NOTIFICATION_ID,
                                        includeStopAlarmAction = true,
                                    )
                                }
                            } else {
                                prefsRepo.setChargerPowerSnapshot(
                                    armedWhilePlugged = true,
                                    shutdownWhileChargingAtMillis = 0L,
                                    pendingTamperPhotoCapture = prefs.pendingChargerTamperPhotoCapture,
                                )
                                repo.recordSecurityEvent(
                                    SecurityEvent(
                                        title = "Charger Guard Armed After Reboot",
                                        description = "Device restarted while still plugged in. Charger Unplug Guard remains active until unplugged.",
                                        eventType = EventType.MONITORING_STARTED,
                                        detectionMethod = DetectionMethod.DETECTED,
                                        severity = EventSeverity.INFO,
                                        sourceModule = "BootCompletedReceiver",
                                        timestampMillis = now,
                                        metadataNote = "Still charging after reboot",
                                    )
                                )
                            }
                        }

                        if (config.isMonitoringEnabled || (prefs.chargerUnplugAlertEnabled && isChargingNow)) {
                            val restartResult = ep.monitoringController().startMonitoring(requestCameraFgs = false)
                            if (restartResult is MonitoringStartResult.Failed) {
                                repo.updateMonitoringStopped(now)
                                repo.recordSecurityEvent(
                                    SecurityEvent(
                                        title = "Monitoring Stopped After Reboot",
                                        description = "Device restarted or app updated. Per Android foreground service restrictions, open PhoneShield to resume live monitoring.",
                                        eventType = EventType.MONITORING_STOPPED,
                                        detectionMethod = DetectionMethod.DETECTED,
                                        severity = EventSeverity.LOW,
                                        sourceModule = "BootCompletedReceiver",
                                        timestampMillis = now,
                                        metadataNote = "Action: $action",
                                    )
                                )
                                if (prefs.notificationsEnabled && !(wasChargingBeforeOff && !isChargingNow)) {
                                    ep.notificationManager().postSecurityAlert(
                                        title = "PhoneShield Monitoring Paused",
                                        body = "Your device restarted. Tap to reopen PhoneShield and resume device event monitoring.",
                                        notificationId = PhoneShieldNotificationManager.REBOOT_NOTIFICATION_ID,
                                    )
                                }
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val ACTION_QUICKBOOT_POWEROFF = "android.intent.action.QUICKBOOT_POWEROFF"
    }
}
