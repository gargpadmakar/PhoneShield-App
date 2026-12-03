package com.padmakar.phonesehield.core.usage

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.drawable.Drawable
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.model.AppUsageSessionLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class UsageDetailedSnapshot(
    val recordsByDay: Map<Long, List<AppUsageRecord>> = emptyMap(),
    val sessions: List<AppUsageSessionLog> = emptyList(),
    val launchCountsByPackage: Map<String, Int> = emptyMap(),
)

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

    fun readUsageRecordsByDay(daysBack: Int = 1): Map<Long, List<AppUsageRecord>> =
        readDetailedUsageSnapshot(daysBack = daysBack).recordsByDay

    fun readDetailedUsageSnapshot(daysBack: Int = 1): UsageDetailedSnapshot {
        if (!permissionChecker.getSnapshot().hasUsageAccess) return UsageDetailedSnapshot()

        return runCatching {
            val usageStatsManager =
                context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                    ?: return UsageDetailedSnapshot()
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val nowMillis = System.currentTimeMillis()
            val pm = context.packageManager
            val labelCache = HashMap<String, String>()
            fun resolveAppLabel(pkg: String): String = labelCache.getOrPut(pkg) {
                runCatching {
                    val appInfo = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(appInfo).toString()
                }.getOrElse { pkg }
            }

            val count = daysBack.coerceIn(1, 30)
            val recordsByDay = linkedMapOf<Long, List<AppUsageRecord>>()
            val allSessions = mutableListOf<AppUsageSessionLog>()
            val totalLaunchCounts = HashMap<String, Int>()

            for (offset in (count - 1) downTo 0) {
                val date = today.minusDays(offset.toLong())
                val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
                val dayEnd = if (offset == 0) {
                    nowMillis
                } else {
                    date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                }
                if (dayEnd <= dayStart) continue

                val bucketEpochDay = date.toEpochDay()
                val dayComputation = computeDurationsAndSessionsFromEvents(
                    usageStatsManager = usageStatsManager,
                    startMillis = dayStart,
                    endMillis = dayEnd,
                    bucketEpochDay = bucketEpochDay,
                    isToday = offset == 0,
                    resolveAppLabel = ::resolveAppLabel,
                )

                val dayMap: Map<String, Pair<Long, Long>> = if (dayComputation.totalsByPackage.isNotEmpty()) {
                    dayComputation.totalsByPackage
                } else {
                    val aggregated = usageStatsManager.queryAndAggregateUsageStats(dayStart, dayEnd)
                    aggregated.values
                        .filter { it.totalTimeInForeground > 0L }
                        .associate { it.packageName to (it.totalTimeInForeground to it.lastTimeUsed) }
                }

                allSessions.addAll(dayComputation.sessions)
                dayComputation.launchCountsByPackage.forEach { (pkg, opens) ->
                    totalLaunchCounts[pkg] = (totalLaunchCounts[pkg] ?: 0) + opens
                }

                val records = dayMap.entries
                    .filter { (_, pair) -> pair.first > 0L }
                    .map { (pkg, pair) ->
                        AppUsageRecord(
                            packageName = pkg,
                            appName = resolveAppLabel(pkg),
                            usageDurationMillis = pair.first,
                            lastTimeUsedMillis = pair.second,
                            bucketDateEpochDay = bucketEpochDay,
                            syncedAtMillis = nowMillis,
                        )
                    }
                    .sortedByDescending { it.usageDurationMillis }

                recordsByDay[bucketEpochDay] = records
            }

            UsageDetailedSnapshot(
                recordsByDay = recordsByDay,
                sessions = allSessions.sortedByDescending { it.startTimeMillis },
                launchCountsByPackage = totalLaunchCounts,
            )
        }.getOrDefault(UsageDetailedSnapshot())
    }

    private data class DayEventsComputation(
        val totalsByPackage: Map<String, Pair<Long, Long>>,
        val sessions: List<AppUsageSessionLog>,
        val launchCountsByPackage: Map<String, Int>,
    )

    private fun computeDurationsAndSessionsFromEvents(
        usageStatsManager: UsageStatsManager,
        startMillis: Long,
        endMillis: Long,
        bucketEpochDay: Long,
        isToday: Boolean,
        resolveAppLabel: (String) -> String,
    ): DayEventsComputation {
        // Query slightly before midnight so apps resumed before 00:00 and paused after 00:00 count cleanly
        val queryStart = (startMillis - MIDNIGHT_LOOKBACK_MS).coerceAtLeast(0L)
        val events = runCatching { usageStatsManager.queryEvents(queryStart, endMillis) }.getOrNull()
            ?: return DayEventsComputation(emptyMap(), emptyList(), emptyMap())
        val event = UsageEvents.Event()
        val activeStarts = HashMap<String, Long>()
        val totals = HashMap<String, Long>()
        val lastUsed = HashMap<String, Long>()
        val launchCounts = HashMap<String, Int>()
        val sessions = mutableListOf<AppUsageSessionLog>()

        fun recordInterval(pkg: String, rawStart: Long, rawEnd: Long) {
            val clampedStart = maxOf(rawStart, startMillis)
            val clampedEnd = minOf(rawEnd, endMillis)
            val duration = clampedEnd - clampedStart
            if (duration > 0L) {
                totals[pkg] = (totals[pkg] ?: 0L) + duration
                lastUsed[pkg] = maxOf(lastUsed[pkg] ?: 0L, clampedEnd)
                if (duration >= MIN_SESSION_LOG_DURATION_MS) {
                    sessions.add(
                        AppUsageSessionLog(
                            id = "${pkg}_${clampedStart}_${clampedEnd}",
                            packageName = pkg,
                            appName = resolveAppLabel(pkg),
                            startTimeMillis = clampedStart,
                            endTimeMillis = clampedEnd,
                            durationMillis = duration,
                            bucketDateEpochDay = bucketEpochDay,
                        )
                    )
                }
            }
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            val ts = event.timeStamp
            when (event.eventType) {
                EVENT_ACTIVITY_RESUMED -> {
                    activeStarts[pkg] = ts
                    if (ts >= startMillis) {
                        lastUsed[pkg] = maxOf(lastUsed[pkg] ?: 0L, ts)
                        launchCounts[pkg] = (launchCounts[pkg] ?: 0) + 1
                    }
                }
                EVENT_ACTIVITY_PAUSED, EVENT_ACTIVITY_STOPPED -> {
                    val rawStart = activeStarts.remove(pkg) ?: continue
                    recordInterval(pkg = pkg, rawStart = rawStart, rawEnd = ts)
                }
                EVENT_SCREEN_NON_INTERACTIVE, EVENT_DEVICE_SHUTDOWN -> {
                    activeStarts.forEach { (activePkg, rawStart) ->
                        recordInterval(pkg = activePkg, rawStart = rawStart, rawEnd = ts)
                    }
                    activeStarts.clear()
                }
            }
        }

        if (activeStarts.isNotEmpty()) {
            activeStarts.forEach { (activePkg, rawStart) ->
                if (isToday || rawStart >= startMillis) {
                    recordInterval(pkg = activePkg, rawStart = rawStart, rawEnd = endMillis)
                }
            }
        }

        val totalsWithLastUsed = totals.entries.associate { (pkg, total) ->
            pkg to (total to (lastUsed[pkg] ?: endMillis))
        }
        return DayEventsComputation(
            totalsByPackage = totalsWithLastUsed,
            sessions = sessions,
            launchCountsByPackage = launchCounts,
        )
    }

    fun loadAppIcon(packageName: String): Drawable? = runCatching {
        context.packageManager.getApplicationIcon(packageName)
    }.getOrNull()

    private companion object {
        const val MIDNIGHT_LOOKBACK_MS = 6 * 60 * 60 * 1000L
        const val MIN_SESSION_LOG_DURATION_MS = 1_000L
        const val EVENT_ACTIVITY_RESUMED = 1
        const val EVENT_ACTIVITY_PAUSED = 2
        const val EVENT_SCREEN_NON_INTERACTIVE = 16
        const val EVENT_ACTIVITY_STOPPED = 23
        const val EVENT_DEVICE_SHUTDOWN = 26
    }
}
