package com.padmakar.phonesehield.core.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.padmakar.phonesehield.core.edr.PermissionMonitorCoordinator
import com.padmakar.phonesehield.core.network.NetworkBehaviorMonitorCoordinator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class NetworkBehaviorMonitorWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val coordinator: NetworkBehaviorMonitorCoordinator,
    private val permissionMonitorCoordinator: PermissionMonitorCoordinator,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = runCatching {
        coordinator.runSweep(force = false)
        runCatching {
            permissionMonitorCoordinator.evaluateAndLogChanges("PeriodicWorker")
        }
        Result.success()
    }.getOrElse {
        Result.retry()
    }

    companion object {
        private const val WORK_NAME = "phoneshield_network_behavior_monitor"

        fun schedulePeriodicMonitor(context: Context) {
            val request = PeriodicWorkRequestBuilder<NetworkBehaviorMonitorWorker>(1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
