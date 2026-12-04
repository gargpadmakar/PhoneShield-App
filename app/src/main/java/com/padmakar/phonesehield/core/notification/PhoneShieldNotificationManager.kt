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
            description = "Alerts for supported failed unlock callbacks and monitoring interruptions."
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

    fun postSecurityAlert(
        title: String,
        body: String,
        notificationId: Int = ALERT_NOTIFICATION_ID,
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

        val notification = NotificationCompat.Builder(context, CHANNEL_SECURITY_ALERTS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        notificationManager.notify(notificationId, notification)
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
    }
}
