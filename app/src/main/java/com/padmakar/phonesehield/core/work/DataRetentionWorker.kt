package com.padmakar.phonesehield.core.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.padmakar.phonesehield.core.storage.IntruderImageStorage
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

@HiltWorker
class DataRetentionWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
    private val imageStorage: IntruderImageStorage,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = runCatching {
        securityRepository.ensureDailyAutoSnapshotIfEligible()
        val prefs = preferencesRepository.observePreferences().first()
        val retentionDays = prefs.reportRetentionDays.coerceIn(7, 365)
        val cutoffMillis = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(retentionDays.toLong())
        val cutoffEpochDay = LocalDate.now().minusDays(retentionDays.toLong()).toEpochDay()

        val expiredPaths = securityRepository.enforceRetentionCleanup(
            cutoffMillis = cutoffMillis,
            cutoffEpochDay = cutoffEpochDay,
        )
        imageStorage.deleteFilesAtPaths(expiredPaths)
        Result.success()
    }.getOrElse {
        Result.retry()
    }

    companion object {
        private const val WORK_NAME = "phoneshield_retention_cleanup"

        fun schedulePeriodicCleanup(context: Context) {
            val request = PeriodicWorkRequestBuilder<DataRetentionWorker>(24, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
