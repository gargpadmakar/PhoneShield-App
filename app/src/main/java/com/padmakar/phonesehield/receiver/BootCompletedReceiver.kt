package com.padmakar.phonesehield.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.padmakar.phonesehield.core.notification.PhoneShieldNotificationManager
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface BootReceiverEntryPoint {
        fun securityRepository(): SecurityRepository
        fun preferencesRepository(): PreferencesRepository
        fun notificationManager(): PhoneShieldNotificationManager
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val appContext = context?.applicationContext ?: return
        val pendingResult = goAsync()
        val ep = EntryPointAccessors.fromApplication(appContext, BootReceiverEntryPoint::class.java)

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repo = ep.securityRepository()
                val config = repo.getMonitoringConfiguration()
                if (config.isMonitoringEnabled) {
                    val now = System.currentTimeMillis()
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
                    val prefs = ep.preferencesRepository().observePreferences().first()
                    if (prefs.notificationsEnabled) {
                        ep.notificationManager().postSecurityAlert(
                            title = "PhoneShield Monitoring Paused",
                            body = "Your device restarted. Tap to reopen PhoneShield and resume device event monitoring.",
                            notificationId = PhoneShieldNotificationManager.REBOOT_NOTIFICATION_ID,
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
