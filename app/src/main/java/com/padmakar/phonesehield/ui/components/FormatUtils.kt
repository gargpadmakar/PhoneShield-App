package com.padmakar.phonesehield.ui.components

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM dd, HH:mm", Locale.getDefault())

private val fullDateTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM dd, yyyy • HH:mm:ss", Locale.getDefault())

fun formatSecurityTimestamp(timestampMillis: Long): String =
    Instant.ofEpochMilli(timestampMillis)
        .atZone(ZoneId.systemDefault())
        .format(dateTimeFormatter)

fun formatFullSecurityTimestamp(timestampMillis: Long): String =
    Instant.ofEpochMilli(timestampMillis)
        .atZone(ZoneId.systemDefault())
        .format(fullDateTimeFormatter)

fun formatMonitoringDuration(durationMillis: Long): String {
    val totalSeconds = (durationMillis / 1_000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

fun formatUsageDuration(durationMillis: Long): String {
    val totalMinutes = durationMillis / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0 -> "${hours}h ${minutes}m"
        totalMinutes > 0 -> "${minutes}m"
        durationMillis > 0 -> "<1m"
        else -> "0m"
    }
}

fun formatWellbeingDuration(durationMillis: Long): String {
    val safeMillis = durationMillis.coerceAtLeast(0L)
    val totalMinutes = safeMillis / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "$hours hr, $minutes min"
        hours > 0L -> "$hours hr"
        totalMinutes > 0L -> "$minutes min"
        safeMillis > 0L -> "< 1 min"
        else -> "0 min"
    }
}

