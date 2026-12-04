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
    val osUnlockCount: Int = 0,
)

internal data class RawUsageEvent(
    val packageName: String,
    val eventType: Int,
    val timeStamp: Long,
)

internal data class ProcessedDayEvents(
    val totalsByPackage: Map<String, Pair<Long, Long>>,
    val sessions: List<AppUsageSessionLog>,
    val launchCountsByPackage: Map<String, Int>,
    val unlockCount: Int,
)

internal object UsageEventsProcessor {
    const val EVENT_ACTIVITY_RESUMED = 1
    const val EVENT_ACTIVITY_PAUSED = 2
    const val EVENT_SCREEN_NON_INTERACTIVE = 16
    const val EVENT_KEYGUARD_HIDDEN = 18
    const val EVENT_ACTIVITY_STOPPED = 23
    const val EVENT_DEVICE_SHUTDOWN = 26

    private const val SAME_APP_REOPEN_GAP_MS = 15_000L
    private const val SESSION_COALESCE_GAP_MS = 5_000L
    private const val MIN_SESSION_LOG_DURATION_MS = 2_000L
    private const val UNLOCK_DEBOUNCE_MS = 1_500L
    private val IGNORED_UI_PACKAGES = setOf("com.android.systemui")

    private data class MutableInterval(var start: Long, var end: Long)

    fun processEvents(
        events: List<RawUsageEvent>,
        startMillis: Long,
        endMillis: Long,
        bucketEpochDay: Long,
        isToday: Boolean,
        resolveAppLabel: (String) -> String,
        excludedPackages: Set<String> = IGNORED_UI_PACKAGES,
    ): ProcessedDayEvents {
        if (events.isEmpty() || endMillis <= startMillis) {
            return ProcessedDayEvents(emptyMap(), emptyList(), emptyMap(), 0)
        }

        val sortedEvents = events.sortedBy { it.timeStamp }
        val activeStarts = HashMap<String, Long>()
        val totals = HashMap<String, Long>()
        val lastUsed = HashMap<String, Long>()
        val lastClosedAtByPkg = HashMap<String, Long>()
        val launchCounts = HashMap<String, Int>()
        val mergedIntervalsByPkg = HashMap<String, MutableList<MutableInterval>>()

        var lastResumedNonSysPkg: String? = null
        var resetReopenTracking = false
        var unlockCount = 0
        var lastUnlockTimestamp = Long.MIN_VALUE

        fun recordInterval(pkg: String, rawStart: Long, rawEnd: Long) {
            if (pkg in excludedPackages || pkg in IGNORED_UI_PACKAGES) return
            val clampedStart = maxOf(rawStart, startMillis)
            val clampedEnd = minOf(rawEnd, endMillis)
            val duration = clampedEnd - clampedStart
            if (duration <= 0L) return

            totals[pkg] = (totals[pkg] ?: 0L) + duration
            lastUsed[pkg] = maxOf(lastUsed[pkg] ?: 0L, clampedEnd)

            val list = mergedIntervalsByPkg.getOrPut(pkg) { mutableListOf() }
            val previous = list.lastOrNull()
            if (previous != null && clampedStart - previous.end <= SESSION_COALESCE_GAP_MS) {
                previous.end = maxOf(previous.end, clampedEnd)
            } else {
                list.add(MutableInterval(clampedStart, clampedEnd))
            }
        }

        for (ev in sortedEvents) {
            val pkg = ev.packageName
            val ts = ev.timeStamp
            when (ev.eventType) {
                EVENT_KEYGUARD_HIDDEN -> {
                    val pastDebounce = lastUnlockTimestamp == Long.MIN_VALUE ||
                        (ts - lastUnlockTimestamp) >= UNLOCK_DEBOUNCE_MS
                    if (ts in startMillis..endMillis && pastDebounce) {
                        unlockCount++
                        lastUnlockTimestamp = ts
                    }
                    resetReopenTracking = true
                }
                EVENT_ACTIVITY_RESUMED -> {
                    if (pkg in excludedPackages || pkg in IGNORED_UI_PACKAGES) continue
                    val alreadyActive = pkg in activeStarts
                    if (!alreadyActive) {
                        activeStarts[pkg] = ts
                    }
                    if (ts >= startMillis) {
                        lastUsed[pkg] = maxOf(lastUsed[pkg] ?: 0L, ts)
                        if (!alreadyActive) {
                            val lastClosed = lastClosedAtByPkg[pkg] ?: 0L
                            val isGenuineReopen = resetReopenTracking ||
                                pkg != lastResumedNonSysPkg ||
                                (ts - lastClosed) > SAME_APP_REOPEN_GAP_MS
                            if (isGenuineReopen) {
                                launchCounts[pkg] = (launchCounts[pkg] ?: 0) + 1
                            }
                            lastResumedNonSysPkg = pkg
                            resetReopenTracking = false
                        }
                    }
                }
                EVENT_ACTIVITY_PAUSED, EVENT_ACTIVITY_STOPPED -> {
                    if (pkg in excludedPackages || pkg in IGNORED_UI_PACKAGES) continue
                    val rawStart = activeStarts.remove(pkg) ?: continue
                    recordInterval(pkg = pkg, rawStart = rawStart, rawEnd = ts)
                    lastClosedAtByPkg[pkg] = maxOf(lastClosedAtByPkg[pkg] ?: 0L, ts)
                }
                EVENT_SCREEN_NON_INTERACTIVE, EVENT_DEVICE_SHUTDOWN -> {
                    activeStarts.forEach { (activePkg, rawStart) ->
                        recordInterval(pkg = activePkg, rawStart = rawStart, rawEnd = ts)
                        lastClosedAtByPkg[activePkg] = maxOf(lastClosedAtByPkg[activePkg] ?: 0L, ts)
                    }
                    activeStarts.clear()
                    resetReopenTracking = true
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

        val sessions = mutableListOf<AppUsageSessionLog>()
        mergedIntervalsByPkg.forEach { (pkg, intervals) ->
            val label = resolveAppLabel(pkg)
            intervals.forEach { interval ->
                val dur = interval.end - interval.start
                if (dur >= MIN_SESSION_LOG_DURATION_MS) {
                    sessions.add(
                        AppUsageSessionLog(
                            id = "${pkg}_${interval.start}_${interval.end}",
                            packageName = pkg,
                            appName = label,
                            startTimeMillis = interval.start,
                            endTimeMillis = interval.end,
                            durationMillis = dur,
                            bucketDateEpochDay = bucketEpochDay,
                        )
                    )
                }
            }
        }

        val totalsWithLastUsed = totals.entries.associate { (pkg, total) ->
            pkg to (total to (lastUsed[pkg] ?: endMillis))
        }
        return ProcessedDayEvents(
            totalsByPackage = totalsWithLastUsed,
            sessions = sessions,
            launchCountsByPackage = launchCounts,
            unlockCount = unlockCount,
        )
    }
}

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
            var totalOsUnlocks = 0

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
                val selfPackage = context.packageName
                val excluded = setOf("com.android.systemui", selfPackage)
                val dayComputation = computeDurationsAndSessionsFromEvents(
                    usageStatsManager = usageStatsManager,
                    startMillis = dayStart,
                    endMillis = dayEnd,
                    bucketEpochDay = bucketEpochDay,
                    isToday = offset == 0,
                    resolveAppLabel = ::resolveAppLabel,
                    excludedPackages = excluded,
                )

                val dayMap: Map<String, Pair<Long, Long>> = if (dayComputation.totalsByPackage.isNotEmpty()) {
                    dayComputation.totalsByPackage
                } else {
                    val aggregated = usageStatsManager.queryAndAggregateUsageStats(dayStart, dayEnd)
                    aggregated.values
                        .filter { it.totalTimeInForeground > 0L && it.packageName !in excluded }
                        .associate { it.packageName to (it.totalTimeInForeground to it.lastTimeUsed) }
                }

                allSessions.addAll(dayComputation.sessions)
                dayComputation.launchCountsByPackage.forEach { (pkg, opens) ->
                    totalLaunchCounts[pkg] = (totalLaunchCounts[pkg] ?: 0) + opens
                }
                totalOsUnlocks += dayComputation.unlockCount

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
                osUnlockCount = totalOsUnlocks,
            )
        }.getOrDefault(UsageDetailedSnapshot())
    }

    private fun computeDurationsAndSessionsFromEvents(
        usageStatsManager: UsageStatsManager,
        startMillis: Long,
        endMillis: Long,
        bucketEpochDay: Long,
        isToday: Boolean,
        resolveAppLabel: (String) -> String,
        excludedPackages: Set<String> = setOf("com.android.systemui", context.packageName),
    ): ProcessedDayEvents {
        val queryStart = (startMillis - MIDNIGHT_LOOKBACK_MS).coerceAtLeast(0L)
        val events = runCatching { usageStatsManager.queryEvents(queryStart, endMillis) }.getOrNull()
            ?: return ProcessedDayEvents(emptyMap(), emptyList(), emptyMap(), 0)
        val event = UsageEvents.Event()
        val rawEvents = mutableListOf<RawUsageEvent>()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            rawEvents.add(
                RawUsageEvent(
                    packageName = pkg,
                    eventType = event.eventType,
                    timeStamp = event.timeStamp,
                )
            )
        }
        return UsageEventsProcessor.processEvents(
            events = rawEvents,
            startMillis = startMillis,
            endMillis = endMillis,
            bucketEpochDay = bucketEpochDay,
            isToday = isToday,
            resolveAppLabel = resolveAppLabel,
            excludedPackages = excludedPackages,
        )
    }

    fun loadAppIcon(packageName: String): Drawable? = runCatching {
        context.packageManager.getApplicationIcon(packageName)
    }.getOrNull()

    private companion object {
        const val MIDNIGHT_LOOKBACK_MS = 6 * 60 * 60 * 1000L
    }
}
