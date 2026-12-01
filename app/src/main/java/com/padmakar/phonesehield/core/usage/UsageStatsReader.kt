package com.padmakar.phonesehield.core.usage

import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.drawable.Drawable
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UsageStatsReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionChecker: PermissionStatusChecker,
) {
    fun readUsageRecords(daysBack: Int = 1): List<AppUsageRecord> {
        if (!permissionChecker.getSnapshot().hasUsageAccess) return emptyList()

        return runCatching {
            val usageStatsManager =
                context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                    ?: return emptyList()
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val startMillis = today
                .minusDays((daysBack - 1).coerceAtLeast(0).toLong())
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
            val nowMillis = System.currentTimeMillis()

            val aggregated = usageStatsManager.queryAndAggregateUsageStats(startMillis, nowMillis)
            val pm = context.packageManager
            val bucketEpochDay = today.toEpochDay()

            aggregated.values
                .filter { stats ->
                    stats.totalTimeInForeground > 0L && stats.packageName != context.packageName
                }
                .map { stats ->
                    val appLabel = runCatching {
                        val appInfo = pm.getApplicationInfo(stats.packageName, 0)
                        pm.getApplicationLabel(appInfo).toString()
                    }.getOrElse { stats.packageName }

                    AppUsageRecord(
                        packageName = stats.packageName,
                        appName = appLabel,
                        usageDurationMillis = stats.totalTimeInForeground,
                        lastTimeUsedMillis = stats.lastTimeUsed,
                        bucketDateEpochDay = bucketEpochDay,
                        syncedAtMillis = nowMillis,
                    )
                }
                .sortedByDescending { it.usageDurationMillis }
        }.getOrDefault(emptyList())
    }

    fun loadAppIcon(packageName: String): Drawable? = runCatching {
        context.packageManager.getApplicationIcon(packageName)
    }.getOrNull()
}
