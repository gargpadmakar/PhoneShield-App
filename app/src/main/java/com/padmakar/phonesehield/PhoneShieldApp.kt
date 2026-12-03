package com.padmakar.phonesehield

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.padmakar.phonesehield.core.notification.PhoneShieldNotificationManager
import com.padmakar.phonesehield.core.work.DataRetentionWorker
import com.padmakar.phonesehield.core.work.NetworkBehaviorMonitorWorker
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class PhoneShieldApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var notificationManager: PhoneShieldNotificationManager

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        notificationManager.ensureChannelsCreated()
        runCatching {
            DataRetentionWorker.schedulePeriodicCleanup(this)
            NetworkBehaviorMonitorWorker.schedulePeriodicMonitor(this)
        }
    }
}
