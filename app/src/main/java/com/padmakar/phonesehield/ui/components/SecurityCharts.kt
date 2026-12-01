package com.padmakar.phonesehield.ui.components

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import com.padmakar.phonesehield.domain.model.DailyTrendPoint
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

data class BarDatum(
    val label: String,
    val value: Int,
    val color: Color,
)

@Composable
fun SecurityBreakdownBarChart(
    bars: List<BarDatum>,
    modifier: Modifier = Modifier,
) {
    val maxVal = bars.maxOfOrNull { it.value }?.coerceAtLeast(1) ?: 1

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("security_breakdown_chart"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        bars.forEach { datum ->
            val ratio = (datum.value.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = datum.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    Text(
                        text = datum.value.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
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
                    if (datum.value > 0) {
                        drawRoundRect(
                            color = datum.color,
                            size = Size(
                                width = (size.width * ratio).coerceAtLeast(10.dp.toPx()),
                                height = size.height,
                            ),
                            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SecurityTrendChart(
    points: List<DailyTrendPoint>,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val maxTotal = points.maxOfOrNull {
        maxOf(it.unlockCount + it.screenEventsCount, it.failedAuthCount)
    }?.coerceAtLeast(1) ?: 1
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("security_trend_chart"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val minPerGroup = 48.dp
            val requiredWidth = minPerGroup * points.size.coerceAtLeast(1)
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
                        .height(130.dp)
                        .padding(top = 8.dp),
                ) {
                    if (points.isEmpty()) return@Canvas
                    val groupWidth = size.width / points.size.toFloat()
                    val barWidth = (groupWidth * 0.28f).coerceIn(8.dp.toPx(), 18.dp.toPx())
                    val spacing = 4.dp.toPx()

                    points.forEachIndexed { index, point ->
                        val centerX = groupWidth * index + groupWidth / 2f
                        val activityCount = point.unlockCount + point.screenEventsCount
                        val activityHeight = (activityCount.toFloat() / maxTotal.toFloat()) * size.height
                        val failedHeight = (point.failedAuthCount.toFloat() / maxTotal.toFloat()) * size.height

                        drawRoundRect(
                            color = trackColor,
                            topLeft = Offset(centerX - barWidth - spacing / 2f, 0f),
                            size = Size(barWidth, size.height),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        )
                        drawRoundRect(
                            color = trackColor,
                            topLeft = Offset(centerX + spacing / 2f, 0f),
                            size = Size(barWidth, size.height),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        )

                        if (activityCount > 0) {
                            val h = activityHeight.coerceAtLeast(6.dp.toPx())
                            drawRoundRect(
                                color = securityColors.statusGreen,
                                topLeft = Offset(centerX - barWidth - spacing / 2f, size.height - h),
                                size = Size(barWidth, h),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            )
                        }

                        if (point.failedAuthCount > 0) {
                            val h = failedHeight.coerceAtLeast(6.dp.toPx())
                            drawRoundRect(
                                color = securityColors.alertRed,
                                topLeft = Offset(centerX + spacing / 2f, size.height - h),
                                size = Size(barWidth, h),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.width(chartWidth),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    points.forEach { point ->
                        Text(
                            text = point.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LegendChip(color = securityColors.statusGreen, label = "Screen & Unlock")
            LegendChip(color = securityColors.alertRed, label = "Failed Auth")
        }
    }
}

@Composable
private fun LegendChip(color: Color, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(modifier = Modifier.height(8.dp).padding(end = 2.dp)) {
            drawCircle(color = color, radius = 4.dp.toPx())
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
