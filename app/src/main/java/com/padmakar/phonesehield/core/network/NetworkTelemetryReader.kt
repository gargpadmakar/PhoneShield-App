package com.padmakar.phonesehield.core.network

import android.app.ActivityManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class NetworkTelemetryReadResult(
    val hasUsagePermission: Boolean,
    val observations: List<RawAppNetworkObservation>,
)

@Singleton
class NetworkTelemetryReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionChecker: PermissionStatusChecker,
) {
    fun readWindowObservations(
        windowStartMillis: Long,
        windowEndMillis: Long,
    ): NetworkTelemetryReadResult {
        if (!permissionChecker.getSnapshot().hasUsageAccess) {
            return NetworkTelemetryReadResult(
                hasUsagePermission = false,
                observations = emptyList(),
            )
        }
        if (windowEndMillis <= windowStartMillis) {
            return NetworkTelemetryReadResult(
                hasUsagePermission = true,
                observations = emptyList(),
            )
        }

        val networkStatsManager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return NetworkTelemetryReadResult(hasUsagePermission = true, observations = emptyList())
        val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val packageManager = context.packageManager

        val uidTotals = mutableMapOf<Int, MutableUidTraffic>()
        @Suppress("DEPRECATION")
        collectTransportBuckets(
            networkStatsManager = networkStatsManager,
            networkType = ConnectivityManager.TYPE_WIFI,
            isWifi = true,
            startMillis = windowStartMillis,
            endMillis = windowEndMillis,
            sink = uidTotals,
        )
        @Suppress("DEPRECATION")
        collectTransportBuckets(
            networkStatsManager = networkStatsManager,
            networkType = ConnectivityManager.TYPE_MOBILE,
            isWifi = false,
            startMillis = windowStartMillis,
            endMillis = windowEndMillis,
            sink = uidTotals,
        )

        val lastUsedByPkg = readRecentLastUsedTimestamps(
            usageStatsManager = usageStatsManager,
            nowMillis = windowEndMillis,
        )
        val runningPackages = readRunningProcessPackages(activityManager)
        val installedApps = readInstalledAppsSafely(packageManager)

        val zone = ZoneId.systemDefault()
        val zonedNow = Instant.ofEpochMilli(windowEndMillis).atZone(zone)
        val localHour = zonedNow.hour
        val dayEpoch = zonedNow.toLocalDate().toEpochDay()

        val appsByUid = installedApps.groupBy { it.uid }
        val observations = mutableListOf<RawAppNetworkObservation>()

        for ((uid, appsForUid) in appsByUid) {
            val traffic = uidTotals[uid]
            val representative = appsForUid.firstOrNull { !it.isSystemApp } ?: appsForUid.first()
            val anyRunning = appsForUid.any { it.packageName in runningPackages }
            val latestUsedMillis = appsForUid.maxOfOrNull { lastUsedByPkg[it.packageName] ?: 0L } ?: 0L
            val isDormantOrKilled = !anyRunning &&
                (latestUsedMillis == 0L || (windowEndMillis - latestUsedMillis) >= DORMANT_THRESHOLD_MILLIS)

            val fgTx = traffic?.foregroundTxBytes ?: 0L
            val nonFgTx = traffic?.backgroundOrDefaultTxBytes ?: 0L
            val fgRx = traffic?.foregroundRxBytes ?: 0L
            val nonFgRx = traffic?.backgroundOrDefaultRxBytes ?: 0L

            val hasNonZeroTraffic = (fgTx + nonFgTx + fgRx + nonFgRx) > 0L
            val includeApp = !representative.isSystemApp || hasNonZeroTraffic
            if (!includeApp) continue

            val bgTx = if (isDormantOrKilled) 0L else nonFgTx
            val killedTx = if (isDormantOrKilled) nonFgTx else 0L
            val bgRx = if (isDormantOrKilled) 0L else nonFgRx
            val killedRx = if (isDormantOrKilled) nonFgRx else 0L

            observations.add(
                RawAppNetworkObservation(
                    packageName = representative.packageName,
                    appName = representative.appName,
                    uid = uid,
                    isSystemApp = representative.isSystemApp,
                    windowStartMillis = windowStartMillis,
                    windowEndMillis = windowEndMillis,
                    foregroundTxBytes = fgTx,
                    backgroundTxBytes = bgTx,
                    killedStateTxBytes = killedTx,
                    foregroundRxBytes = fgRx,
                    backgroundRxBytes = bgRx,
                    killedStateRxBytes = killedRx,
                    totalRxBytes = fgRx + bgRx + killedRx,
                    wifiTxBytes = traffic?.wifiTxBytes ?: 0L,
                    mobileTxBytes = traffic?.mobileTxBytes ?: 0L,
                    wifiRxBytes = traffic?.wifiRxBytes ?: 0L,
                    mobileRxBytes = traffic?.mobileRxBytes ?: 0L,
                    isDormantOrKilled = isDormantOrKilled,
                    localHourOfDay = localHour,
                    dayEpoch = dayEpoch,
                )
            )
        }

        return NetworkTelemetryReadResult(
            hasUsagePermission = true,
            observations = observations,
        )
    }

    private fun collectTransportBuckets(
        networkStatsManager: NetworkStatsManager,
        networkType: Int,
        isWifi: Boolean,
        startMillis: Long,
        endMillis: Long,
        sink: MutableMap<Int, MutableUidTraffic>,
    ) {
        val stats = runCatching {
            networkStatsManager.querySummary(networkType, null, startMillis, endMillis)
        }.getOrNull() ?: return

        try {
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                if (!stats.getNextBucket(bucket)) break
                val uid = bucket.uid
                if (uid < 0) continue

                val tx = bucket.txBytes.coerceAtLeast(0L)
                val rx = bucket.rxBytes.coerceAtLeast(0L)
                if (tx == 0L && rx == 0L) continue

                val entry = sink.getOrPut(uid) { MutableUidTraffic() }
                if (bucket.state == NetworkStats.Bucket.STATE_FOREGROUND) {
                    entry.foregroundTxBytes += tx
                    entry.foregroundRxBytes += rx
                } else {
                    entry.backgroundOrDefaultTxBytes += tx
                    entry.backgroundOrDefaultRxBytes += rx
                }
                if (isWifi) {
                    entry.wifiTxBytes += tx
                    entry.wifiRxBytes += rx
                } else {
                    entry.mobileTxBytes += tx
                    entry.mobileRxBytes += rx
                }
            }
        } catch (_: SecurityException) {
            // Usage access revoked concurrently.
        } catch (_: Throwable) {
            // Guard against OEM NetworkStats cursor issues.
        } finally {
            runCatching { stats.close() }
        }
    }

    private fun readRecentLastUsedTimestamps(
        usageStatsManager: UsageStatsManager?,
        nowMillis: Long,
    ): Map<String, Long> {
        if (usageStatsManager == null) return emptyMap()
        val lookbackStart = (nowMillis - USAGE_LOOKBACK_MILLIS).coerceAtLeast(0L)
        return runCatching {
            val aggregated = usageStatsManager.queryAndAggregateUsageStats(lookbackStart, nowMillis)
            aggregated.mapValues { (_, stats) -> stats.lastTimeUsed }
        }.getOrDefault(emptyMap())
    }

    private fun readRunningProcessPackages(activityManager: ActivityManager?): Set<String> {
        if (activityManager == null) return emptySet()
        return runCatching {
            activityManager.runningAppProcesses
                ?.flatMap { proc -> proc.pkgList?.toList().orEmpty() }
                ?.toSet()
                .orEmpty()
        }.getOrDefault(emptySet())
    }

    private fun readInstalledAppsSafely(packageManager: PackageManager): List<InstalledUidApp> {
        val ownPackage = context.packageName
        val apps = runCatching {
            packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
        }.getOrDefault(emptyList())

        return apps.mapNotNull { info ->
            if (info.packageName == ownPackage) return@mapNotNull null
            val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val label = runCatching {
                packageManager.getApplicationLabel(info)?.toString()?.takeIf { it.isNotBlank() }
            }.getOrNull() ?: info.packageName
            InstalledUidApp(
                packageName = info.packageName,
                appName = label,
                uid = info.uid,
                isSystemApp = isSystem,
            )
        }
    }

    private data class MutableUidTraffic(
        var foregroundTxBytes: Long = 0L,
        var backgroundOrDefaultTxBytes: Long = 0L,
        var foregroundRxBytes: Long = 0L,
        var backgroundOrDefaultRxBytes: Long = 0L,
        var wifiTxBytes: Long = 0L,
        var mobileTxBytes: Long = 0L,
        var wifiRxBytes: Long = 0L,
        var mobileRxBytes: Long = 0L,
    )

    private data class InstalledUidApp(
        val packageName: String,
        val appName: String,
        val uid: Int,
        val isSystemApp: Boolean,
    )

    companion object {
        const val DORMANT_THRESHOLD_MILLIS = 2L * 60L * 60L * 1000L
        private const val USAGE_LOOKBACK_MILLIS = 24L * 60L * 60L * 1000L
    }
}
