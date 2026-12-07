package com.padmakar.phonesehield.receiver

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.padmakar.phonesehield.core.security.AntiTheftAlarmManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

class AlarmControlReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface AlarmControlEntryPoint {
        fun antiTheftAlarmManager(): AntiTheftAlarmManager
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent?.action != ACTION_STOP_ALARM) return
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            AlarmControlEntryPoint::class.java,
        )
        entryPoint.antiTheftAlarmManager().stopAlarm()

        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        if (notificationId != -1) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(notificationId)
        }
    }

    companion object {
        const val ACTION_STOP_ALARM = "com.padmakar.phonesehield.action.STOP_ALARM"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }
}
