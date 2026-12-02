package com.padmakar.phonesehield.core.usage

import android.app.usage.UsageEvents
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
        val byDay = readUsageRecordsByDay(daysBack = daysBack)
        if (byDay.isEmpty()) return emptyList()
        val zone = ZoneId.systemDefault()
        val todayEpochDay = LocalDate.now(zone).toEpochDay()
        return byDay.values
            .flatten()
            .groupBy { it.packageName }
            .map { (_, list) ->
                val latest = list.maxByOrNull { it.lastTimeUsedMillis } ?: list.first()
                latest.copy(
                    usageDurationMillis = list.sumOf { it.usageDurationMillis },
                    bucketDateEpochDay = todayEpochDay,
                )
            }
            .sortedByDescending { it.usageDurationMillis }
    }

    fun readUsageRecordsByDay(daysBack: Int = 1): Map<Long, List<AppUsageRecord>> {
        if (!permissionChecker.getSnapshot().hasUsageAccess) return emptyMap()

        return runCatching {
            val usageStatsManager =
                context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                    ?: return emptyMap()
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val nowMillis = System.currentTimeMillis()
            val pm = context.packageManager
            val count = daysBack.coerceIn(1, 30)
            val result = linkedMapOf<Long, List<AppUsageRecord>>()

            for (offset in (count - 1) downTo 0) {
                val date = today.minusDays(offset.toLong())
                val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
                val dayEnd = if (offset == 0) {
                    nowMillis
                } else {
                    date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                }
                if (dayEnd <= dayStart) continue

                val durationsFromEvents = computeDurationsFromUsageEvents(
                    usageStatsManager = usageStatsManager,
                    startMillis = dayStart,
                    endMillis = dayEnd,
                    isToday = offset == 0,
                )

                val dayMap: Map<String, Pair<Long, Long>> = if (durationsFromEvents.isNotEmpty()) {
                    durationsFromEvents
                } else {
                    val aggregated = usageStatsManager.queryAndAggregateUsageStats(dayStart, dayEnd)
                    aggregated.values
                        .filter { it.totalTimeInForeground > 0L }
                        .associate { it.packageName to (it.totalTimeInForeground to it.lastTimeUsed) }
                }

                val bucketEpochDay = date.toEpochDay()
                val records = dayMap.entries
                    .filter { (_, pair) -> pair.first > 0L }
                    .map { (pkg, pair) ->
                        val appLabel = runCatching {
                            val appInfo = pm.getApplicationInfo(pkg, 0)
                            pm.getApplicationLabel(appInfo).toString()
                        }.getOrElse { pkg }

                        AppUsageRecord(
                            packageName = pkg,
                            appName = appLabel,
                            usageDurationMillis = pair.first,
                            lastTimeUsedMillis = pair.second,
                            bucketDateEpochDay = bucketEpochDay,
                            syncedAtMillis = nowMillis,
                        )
                    }
                    .sortedByDescending { it.usageDurationMillis }

                result[bucketEpochDay] = records
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun computeDurationsFromUsageEvents(
        usageStatsManager: UsageStatsManager,
        startMillis: Long,
        endMillis: Long,
        isToday: Boolean,
    ): Map<String, Pair<Long, Long>> {
        // Query slightly before midnight so apps resumed before 00:00 and paused after 00:00 count cleanly
        val queryStart = (startMillis - MIDNIGHT_LOOKBACK_MS).coerceAtLeast(0L)
        val events = runCatching { usageStatsManager.queryEvents(queryStart, endMillis) }.getOrNull()
            ?: return emptyMap()
        val event = UsageEvents.Event()
        val activeStarts = HashMap<String, Long>()
        val totals = HashMap<String, Long>()
        val lastUsed = HashMap<String, Long>()

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            val ts = event.timeStamp
            when (event.eventType) {
                EVENT_ACTIVITY_RESUMED -> {
                    activeStarts[pkg] = ts
                    if (ts >= startMillis) {
                        lastUsed[pkg] = maxOf(lastUsed[pkg] ?: 0L, ts)
                    }
                }
                EVENT_ACTIVITY_PAUSED, EVENT_ACTIVITY_STOPPED -> {
                    val rawStart = activeStarts.remove(pkg) ?: continue
                    val clampedStart = maxOf(rawStart, startMillis)
                    val clampedEnd = minOf(ts, endMillis)
                    if (clampedEnd > clampedStart) {
                        totals[pkg] = (totals[pkg] ?: 0L) + (clampedEnd - clampedStart)
                        lastUsed[pkg] = maxOf(lastUsed[pkg] ?: 0L, clampedEnd)
                    }
                }
                EVENT_SCREEN_NON_INTERACTIVE, EVENT_DEVICE_SHUTDOWN -> {
                    activeStarts.forEach { (activePkg, rawStart) ->
                        val clampedStart = maxOf(rawStart, startMillis)
                        val clampedEnd = minOf(ts, endMillis)
                        if (clampedEnd > clampedStart) {
                            totals[activePkg] = (totals[activePkg] ?: 0L) + (clampedEnd - clampedStart)
                            lastUsed[activePkg] = maxOf(lastUsed[activePkg] ?: 0L, clampedEnd)
                        }
                    }
                    activeStarts.clear()
                }
            }
        }

        if (activeStarts.isNotEmpty()) {
            activeStarts.forEach { (activePkg, rawStart) ->
                val clampedStart = maxOf(rawStart, startMillis)
                if (endMillis > clampedStart && (isToday || rawStart >= startMillis)) {
                    totals[activePkg] = (totals[activePkg] ?: 0L) + (endMillis - clampedStart)
                    lastUsed[activePkg] = maxOf(lastUsed[activePkg] ?: 0L, endMillis)
                }
            }
        }

        return totals.entries.associate { (pkg, total) ->
            pkg to (total to (lastUsed[pkg] ?: endMillis))
        }
    }

    fun loadAppIcon(packageName: String): Drawable? = runCatching {
        context.packageManager.getApplicationIcon(packageName)
    }.getOrNull()

    private companion object {
        const val MIDNIGHT_LOOKBACK_MS = 6 * 60 * 60 * 1000L
        const val EVENT_ACTIVITY_RESUMED = 1
        const val EVENT_ACTIVITY_PAUSED = 2
        const val EVENT_SCREEN_NON_INTERACTIVE = 16
        const val EVENT_ACTIVITY_STOPPED = 23
        const val EVENT_DEVICE_SHUTDOWN = 26
    }
}
