package com.padmakar.phonesehield.service

import android.app.Service
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.padmakar.phonesehield.core.notification.PhoneShieldNotificationManager
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.receiver.EventDeduplicator
import com.padmakar.phonesehield.receiver.ScreenAndUnlockReceiver
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@AndroidEntryPoint
class PhoneShieldMonitoringService : Service() {

    @Inject lateinit var securityRepository: SecurityRepository
    @Inject lateinit var notificationManager: PhoneShieldNotificationManager
    @Inject lateinit var monitoringController: MonitoringController

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var screenReceiver: ScreenAndUnlockReceiver? = null
    private var isMonitoringActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_MONITORING -> {
                stopMonitoringSession(reason = "Stopped by user control")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_MONITORING, null -> {
                startMonitoringSession()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startMonitoringSession() {
        val notification = notificationManager.buildMonitoringNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                PhoneShieldNotificationManager.MONITORING_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(
                PhoneShieldNotificationManager.MONITORING_NOTIFICATION_ID,
                notification,
            )
        }

        if (isMonitoringActive) return
        isMonitoringActive = true
        monitoringController.updateRunningState(true)
        registerScreenReceiver()

        val now = System.currentTimeMillis()
        serviceScope.launch {
            securityRepository.updateMonitoringStarted(now)
            securityRepository.recordSecurityEvent(
                SecurityEvent(
                    title = "Device Monitoring Started",
                    description = "Foreground service listening for Screen ON, Screen OFF, and Unlock broadcasts.",
                    eventType = EventType.MONITORING_STARTED,
                    detectionMethod = DetectionMethod.DETECTED,
                    severity = EventSeverity.INFO,
                    sourceModule = "PhoneShieldMonitoringService",
                    timestampMillis = now,
                )
            )
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = ScreenAndUnlockReceiver(
            deduplicator = EventDeduplicator(debounceWindowMillis = 800L),
            onEventCaptured = { eventType, timestamp ->
                val (title, description) = when (eventType) {
                    EventType.SCREEN_ON ->
                        "Screen Turned ON" to "Android delivered ACTION_SCREEN_ON broadcast."
                    EventType.SCREEN_OFF ->
                        "Screen Turned OFF" to "Android delivered ACTION_SCREEN_OFF broadcast."
                    EventType.DEVICE_UNLOCK ->
                        "Device Unlocked" to "User completed keyguard unlock (ACTION_USER_PRESENT)."
                    else -> eventType.displayName to "Device broadcast recorded."
                }
                serviceScope.launch {
                    securityRepository.recordSecurityEvent(
                        SecurityEvent(
                            title = title,
                            description = description,
                            eventType = eventType,
                            detectionMethod = DetectionMethod.DETECTED,
                            severity = EventSeverity.INFO,
                            sourceModule = "ScreenAndUnlockReceiver",
                            timestampMillis = timestamp,
                        )
                    )
                }
            },
        )

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        screenReceiver = receiver
    }

    private fun stopMonitoringSession(reason: String) {
        screenReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        screenReceiver = null

        if (isMonitoringActive) {
            isMonitoringActive = false
            monitoringController.updateRunningState(false)
            val now = System.currentTimeMillis()
            serviceScope.launch {
                securityRepository.updateMonitoringStopped(now)
                securityRepository.recordSecurityEvent(
                    SecurityEvent(
                        title = "Device Monitoring Stopped",
                        description = reason,
                        eventType = EventType.MONITORING_STOPPED,
                        detectionMethod = DetectionMethod.DETECTED,
                        severity = EventSeverity.INFO,
                        sourceModule = "PhoneShieldMonitoringService",
                        timestampMillis = now,
                    )
                )
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        if (isMonitoringActive) {
            stopMonitoringSession(reason = "Monitoring service destroyed by system or task removal")
        } else {
            screenReceiver?.let { runCatching { unregisterReceiver(it) } }
            screenReceiver = null
            monitoringController.updateRunningState(false)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_MONITORING = "com.padmakar.phonesehield.action.START_MONITORING"
        const val ACTION_STOP_MONITORING = "com.padmakar.phonesehield.action.STOP_MONITORING"
    }
}
