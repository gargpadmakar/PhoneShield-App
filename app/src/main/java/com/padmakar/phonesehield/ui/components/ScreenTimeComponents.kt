package com.padmakar.phonesehield.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.usecase.DailyScreenTimePoint
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreenTimeCard(
    totalScreenTimeMillis: Long,
    trackedAppsCount: Int,
    unlockCount: Int,
    topApps: List<AppUsageRecord>,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val palette = listOf(
        MaterialTheme.colorScheme.primary,
        securityColors.statusGreen,
        securityColors.standbyAmber,
        MaterialTheme.colorScheme.tertiary,
    )
    val safeTotal = totalScreenTimeMillis.coerceAtLeast(1L)
    val segments = topApps.take(3).mapIndexed { idx, app ->
        Triple(app.appName, app.usageDurationMillis, palette[idx % palette.size])
    }.toMutableList()
    val coveredMillis = segments.sumOf { it.second }
    val othersMillis = (totalScreenTimeMillis - coveredMillis).coerceAtLeast(0L)
    if (othersMillis > 0L) {
        segments.add(Triple("Others", othersMillis, palette[3]))
    }

    Card(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_screen_time_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccessTime,
                        contentDescription = "Today's screen time",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = "Overall Phone Screen Time",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatUsageDuration(totalScreenTimeMillis),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Total across all apps used today",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                StatusBadge(
                    label = "$trackedAppsCount apps • $unlockCount unlocks",
                    tone = BadgeTone.INFO,
                    showDot = false,
                )
            }

            if (totalScreenTimeMillis > 0L && segments.isNotEmpty()) {
                val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp),
                ) {
                    drawRoundRect(
                        color = trackColor,
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                    )
                    var cursorX = 0f
                    val gapPx = 2.dp.toPx()
                    segments.forEachIndexed { index, (_, duration, color) ->
                        val ratio = (duration.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
                        val rawWidth = size.width * ratio
                        val drawWidth = (rawWidth - if (index < segments.lastIndex) gapPx else 0f)
                            .coerceAtLeast(0f)
                        if (drawWidth > 0f && cursorX < size.width) {
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(cursorX, 0f),
                                size = Size(
                                    width = minOf(drawWidth, size.width - cursorX),
                                    height = size.height,
                                ),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            )
                        }
                        cursorX += rawWidth
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    segments.forEach { (name, duration, color) ->
                        val pct = ((duration * 100f) / safeTotal).toInt().coerceIn(0, 100)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Canvas(modifier = Modifier.size(8.dp)) {
                                drawCircle(color = color)
                            }
                            Text(
                                text = "$name $pct%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (onClick != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Tap for App Breakdown & Session Log",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open screen time log",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeriodScreenTimeCard(
    periodLabel: String,
    totalScreenTimeMillis: Long,
    dailyPoints: List<DailyScreenTimePoint>,
    topApp: AppUsageRecord?,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val activeDays = dailyPoints.count { it.durationMillis > 0L }.coerceAtLeast(1)
    val avgDailyMillis = if (totalScreenTimeMillis > 0L) totalScreenTimeMillis / activeDays else 0L
    val maxMillis = dailyPoints.maxOfOrNull { it.durationMillis }?.coerceAtLeast(1L) ?: 1L
    val barColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh

    Card(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("reports_screen_time_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccessTime,
                        contentDescription = "Period screen time",
                        tint = barColor,
                    )
                    Column {
                        Text(
                            text = "$periodLabel Phone Screen Time",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (topApp != null) {
                                "All apps total • Top: ${topApp.appName} (${formatUsageDuration(topApp.usageDurationMillis)})"
                            } else {
                                "Overall phone screen time across all apps (via UsageStatsManager)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                StatusBadge(
                    label = formatUsageDuration(totalScreenTimeMillis),
                    tone = BadgeTone.INFO,
                    showDot = false,
                )
            }

            if (dailyPoints.size > 1) {
                Text(
                    text = "Daily Average: ${formatUsageDuration(avgDailyMillis)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (dailyPoints.isNotEmpty()) {
                HorizontalDivider(color = securityColors.cardBorder)
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val minGroupWidth = 48.dp
                    val requiredWidth = minGroupWidth * dailyPoints.size
                    val chartWidth = maxOf(maxWidth, requiredWidth)
                    val needsScroll = requiredWidth > maxWidth

                    Column(
                        modifier = if (needsScroll) {
                            Modifier.horizontalScroll(rememberScrollState())
                        } else {
                            Modifier.fillMaxWidth()
                        },
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Canvas(
                            modifier = Modifier
                                .width(chartWidth)
                                .height(104.dp)
                                .padding(top = 6.dp),
                        ) {
                            val groupWidth = size.width / dailyPoints.size.toFloat()
                            val barWidth = (groupWidth * 0.42f).coerceIn(10.dp.toPx(), 24.dp.toPx())
                            dailyPoints.forEachIndexed { index, pt ->
                                val centerX = groupWidth * index + groupWidth / 2f
                                drawRoundRect(
                                    color = trackColor,
                                    topLeft = Offset(centerX - barWidth / 2f, 0f),
                                    size = Size(barWidth, size.height),
                                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                                )
                                if (pt.durationMillis > 0L) {
                                    val ratio = (pt.durationMillis.toFloat() / maxMillis.toFloat()).coerceIn(0f, 1f)
                                    val barHeight = (ratio * size.height).coerceAtLeast(6.dp.toPx())
                                    drawRoundRect(
                                        color = barColor,
                                        topLeft = Offset(centerX - barWidth / 2f, size.height - barHeight),
                                        size = Size(barWidth, barHeight),
                                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.width(chartWidth),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            dailyPoints.forEach { pt ->
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = pt.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = formatUsageDuration(pt.durationMillis),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (onClick != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Open Full App Log",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open screen time log",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
