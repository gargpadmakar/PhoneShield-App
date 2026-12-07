package com.padmakar.phonesehield.core.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.receiver.AlarmControlReceiver
import com.padmakar.phonesehield.service.PhoneShieldMonitoringService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PhoneShieldNotificationManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionChecker: PermissionStatusChecker,
) {
    private val notificationManager: NotificationManager
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun ensureChannelsCreated() {
        val statusChannel = NotificationChannel(
            CHANNEL_MONITORING_STATUS,
            "Monitoring Status",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Persistent status notification while PhoneShield device event monitoring is active."
            setShowBadge(false)
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_SECURITY_ALERTS,
            "Security Alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alerts for stranger unlocks, failed unlock callbacks, and monitoring interruptions."
            enableVibration(true)
            enableLights(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        notificationManager.createNotificationChannel(statusChannel)
        notificationManager.createNotificationChannel(alertsChannel)
    }

    fun buildMonitoringNotification(isCameraMonitoringActive: Boolean = false): Notification {
        ensureChannelsCreated()
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(context, PhoneShieldMonitoringService::class.java).apply {
            action = PhoneShieldMonitoringService.ACTION_STOP_MONITORING
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val contentText = if (isCameraMonitoringActive) {
            "Monitoring screen/unlock events • Front-camera unlock capture armed (OS rules apply)."
        } else {
            "Listening for screen ON/OFF and device unlock broadcasts."
        }

        return NotificationCompat.Builder(context, CHANNEL_MONITORING_STATUS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("PhoneShield Monitoring Active")
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Stop", stopPendingIntent)
            .build()
    }

    fun nextStrangerAlertNotificationId(): Int {
        val seq = strangerAlertCounter.getAndIncrement()
        return STRANGER_ALERT_NOTIFICATION_BASE_ID + (seq % 100)
    }

    fun postSecurityAlert(
        title: String,
        body: String,
        notificationId: Int = ALERT_NOTIFICATION_ID,
        includeStopAlarmAction: Boolean = false,
    ) {
        if (!permissionChecker.getSnapshot().hasNotificationPermission) return
        ensureChannelsCreated()

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_SECURITY_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        if (includeStopAlarmAction) {
            val stopAlarmPendingIntent = buildStopAlarmPendingIntent(notificationId)
            builder.addAction(0, "Stop Alarm", stopAlarmPendingIntent)
        }

        notificationManager.notify(notificationId, builder.build())
    }

    fun postActiveAlarmNotification(reason: String) {
        if (!permissionChecker.getSnapshot().hasNotificationPermission) return
        ensureChannelsCreated()

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            ALARM_ACTIVE_NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopAlarmPendingIntent = buildStopAlarmPendingIntent(ALARM_ACTIVE_NOTIFICATION_ID)

        val notification = NotificationCompat.Builder(context, CHANNEL_SECURITY_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Intruder Alarm Ringing")
            .setContentText(reason)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$reason • Tap Stop Alarm to silence the siren and flash strobe."
                )
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Stop Alarm", stopAlarmPendingIntent)
            .build()

        notificationManager.notify(ALARM_ACTIVE_NOTIFICATION_ID, notification)
    }

    fun cancelActiveAlarmNotification() {
        runCatching {
            notificationManager.cancel(ALARM_ACTIVE_NOTIFICATION_ID)
        }
    }

    private fun buildStopAlarmPendingIntent(notificationId: Int): PendingIntent {
        val stopAlarmIntent = Intent(context, AlarmControlReceiver::class.java).apply {
            action = AlarmControlReceiver.ACTION_STOP_ALARM
            putExtra(AlarmControlReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        return PendingIntent.getBroadcast(
            context,
            notificationId + 10_000,
            stopAlarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_MONITORING_STATUS = "phoneshield_monitoring_status"
        const val CHANNEL_SECURITY_ALERTS = "phoneshield_security_alerts"
        const val MONITORING_NOTIFICATION_ID = 4101
        const val ALERT_NOTIFICATION_ID = 4201
        const val REBOOT_NOTIFICATION_ID = 4202
        const val NETWORK_GUARD_NOTIFICATION_ID = 4203
        const val PERMISSION_ALERT_NOTIFICATION_ID = 4204
        const val SPOOFING_ALERT_NOTIFICATION_ID = 4205
        const val ALARM_ACTIVE_NOTIFICATION_ID = 4299
        const val STRANGER_ALERT_NOTIFICATION_BASE_ID = 4300
        private val strangerAlertCounter = java.util.concurrent.atomic.AtomicInteger(0)
    }
}
