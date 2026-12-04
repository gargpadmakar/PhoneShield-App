package com.padmakar.phonesehield.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.padmakar.phonesehield.domain.model.AppUsageRecord
import com.padmakar.phonesehield.domain.usecase.DailyScreenTimePoint
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

data class ScreenTimeDonutSegment(
    val id: String,
    val label: String,
    val packageName: String?,
    val durationMillis: Long,
    val shareFraction: Float,
    val sharePercent: Int,
    val isOther: Boolean = false,
)

data class DonutArcGeometry(
    val segmentIndex: Int,
    val startFromTwelveDeg: Float,
    val sweepDeg: Float,
) {
    val midFromTwelveDeg: Float
        get() = startFromTwelveDeg + sweepDeg / 2f
}

fun buildScreenTimeDonutSegments(
    apps: List<AppUsageRecord>,
    totalScreenTimeMillis: Long,
    maxNamedSegments: Int = 6,
): List<ScreenTimeDonutSegment> {
    val positiveApps = apps
        .filter { it.usageDurationMillis > 0L }
        .sortedByDescending { it.usageDurationMillis }

    if (positiveApps.isEmpty() && totalScreenTimeMillis <= 0L) {
        return emptyList()
    }

    val sumAllApps = positiveApps.sumOf { it.usageDurationMillis }
    val effectiveTotal = maxOf(totalScreenTimeMillis, sumAllApps).coerceAtLeast(1L)

    if (positiveApps.isEmpty()) {
        return listOf(
            ScreenTimeDonutSegment(
                id = "other",
                label = "Other",
                packageName = null,
                durationMillis = effectiveTotal,
                shareFraction = 1f,
                sharePercent = 100,
                isOther = true,
            ),
        )
    }

    val hasOverflowApps = positiveApps.size > maxNamedSegments
    val namedCount = if (hasOverflowApps) maxNamedSegments else positiveApps.size
    val namedApps = positiveApps.take(namedCount)
    val coveredMillis = namedApps.sumOf { it.usageDurationMillis }
    val otherMillis = (effectiveTotal - coveredMillis).coerceAtLeast(0L)

    val result = namedApps.map { app ->
        val fraction = (app.usageDurationMillis.toFloat() / effectiveTotal.toFloat()).coerceIn(0f, 1f)
        val pct = ((app.usageDurationMillis * 100f) / effectiveTotal.toFloat())
            .roundToInt()
            .coerceIn(1, 100)
        ScreenTimeDonutSegment(
            id = app.packageName,
            label = app.appName.ifBlank { app.packageName },
            packageName = app.packageName,
            durationMillis = app.usageDurationMillis,
            shareFraction = fraction,
            sharePercent = pct,
            isOther = false,
        )
    }.toMutableList()

    if (otherMillis > 0L) {
        val fraction = (otherMillis.toFloat() / effectiveTotal.toFloat()).coerceIn(0f, 1f)
        val pct = ((otherMillis * 100f) / effectiveTotal.toFloat())
            .roundToInt()
            .coerceIn(1, 100)
        result.add(
            ScreenTimeDonutSegment(
                id = "other",
                label = "Other",
                packageName = null,
                durationMillis = otherMillis,
                shareFraction = fraction,
                sharePercent = pct,
                isOther = true,
            ),
        )
    }
    return result
}

fun computeDonutArcGeometries(
    segments: List<ScreenTimeDonutSegment>,
    gapDegrees: Float = 2.4f,
): List<DonutArcGeometry> {
    if (segments.isEmpty()) return emptyList()
    if (segments.size == 1) {
        return listOf(
            DonutArcGeometry(
                segmentIndex = 0,
                startFromTwelveDeg = 0f,
                sweepDeg = 360f,
            ),
        )
    }

    val totalFraction = segments.sumOf { it.shareFraction.toDouble() }.toFloat().coerceAtLeast(0.0001f)
    val minSliceFraction = 0.018f
    val adjustedFractions = segments.map {
        maxOf(it.shareFraction / totalFraction, minSliceFraction)
    }
    val adjustedSum = adjustedFractions.sum().coerceAtLeast(0.0001f)

    val effectiveGap = gapDegrees.coerceAtMost(360f / (segments.size * 3f))
    val usableDegrees = (360f - effectiveGap * segments.size).coerceAtLeast(180f)

    var cursor = 0f
    return adjustedFractions.mapIndexed { index, frac ->
        val sweep = (frac / adjustedSum) * usableDegrees
        val geom = DonutArcGeometry(
            segmentIndex = index,
            startFromTwelveDeg = cursor,
            sweepDeg = sweep,
        )
        cursor += sweep + effectiveGap
        geom
    }
}

fun findTappedDonutSegmentIndex(
    tapOffset: Offset,
    center: Offset,
    innerTapRadius: Float,
    outerTapRadius: Float,
    geometries: List<DonutArcGeometry>,
): Int {
    if (geometries.isEmpty()) return -1
    val dx = tapOffset.x - center.x
    val dy = tapOffset.y - center.y
    val distance = hypot(dx.toDouble(), dy.toDouble()).toFloat()
    if (distance < innerTapRadius || distance > outerTapRadius) {
        return -1
    }
    // Convert screen coords (0 rad = +X) so 0 deg = 12 o'clock (-Y), increasing clockwise
    var angleFromTwelve = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
    if (angleFromTwelve < 0f) angleFromTwelve += 360f
    if (angleFromTwelve >= 360f) angleFromTwelve -= 360f

    val hit = geometries.firstOrNull { geom ->
        angleFromTwelve >= geom.startFromTwelveDeg &&
            angleFromTwelve <= geom.startFromTwelveDeg + geom.sweepDeg + 2.5f
    }
    return hit?.segmentIndex ?: -1
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DigitalWellbeingDonutChart(
    periodTag: String,
    totalScreenTimeMillis: Long,
    apps: List<AppUsageRecord>,
    unlockCount: Int,
    secondaryStatValue: String,
    secondaryStatLabel: String,
    modifier: Modifier = Modifier,
    selectedPackageName: String? = null,
    onSegmentClick: ((ScreenTimeDonutSegment?) -> Unit)? = null,
) {
    val securityColors = LocalSecurityColors.current
    val palette = securityColors.screenTimePalette
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val textMeasurer = rememberTextMeasurer()

    val segments = remember(apps, totalScreenTimeMillis) {
        buildScreenTimeDonutSegments(
            apps = apps,
            totalScreenTimeMillis = totalScreenTimeMillis,
            maxNamedSegments = 6,
        )
    }
    val geometries = remember(segments) {
        computeDonutArcGeometries(segments, gapDegrees = 2.2f)
    }

    var internalSelectedIndex by remember(periodTag) {
        mutableIntStateOf(-1)
    }
    val activeSelectedIndex = remember(segments, selectedPackageName, internalSelectedIndex) {
        if (selectedPackageName != null) {
            segments.indexOfFirst { it.packageName == selectedPackageName }
        } else {
            internalSelectedIndex.takeIf { it in segments.indices } ?: -1
        }
    }
    val selectedSegment = segments.getOrNull(activeSelectedIndex)

    val hasData = segments.isNotEmpty() && totalScreenTimeMillis > 0L
    val sweepProgress = remember(periodTag, hasData) {
        Animatable(if (hasData) 0f else 1f)
    }
    LaunchedEffect(periodTag, hasData) {
        if (hasData && sweepProgress.value < 1f) {
            sweepProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
            )
        }
    }

    val labelColorDefault = MaterialTheme.colorScheme.onSurfaceVariant
    val labelColorSelected = MaterialTheme.colorScheme.onSurface
    val trackBgColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val labelBaseStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.5.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Normal,
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val showPerimeterLabels = maxWidth >= 260.dp && fontScale < 1.35f
            val chartBoxWidth = maxWidth.coerceAtMost(400.dp)
            val ringDiameter = if (showPerimeterLabels) {
                (chartBoxWidth * 0.46f).coerceIn(132.dp, 176.dp)
            } else {
                (chartBoxWidth * 0.62f).coerceIn(140.dp, 176.dp)
            }
            val chartHeight = if (showPerimeterLabels) {
                ringDiameter + 78.dp
            } else {
                ringDiameter + 24.dp
            }
            val ringStrokeDp = 11.dp
            val selectedStrokeDp = 14.dp

            Box(
                modifier = Modifier
                    .width(chartBoxWidth)
                    .height(chartHeight)
                    .testTag("screen_time_donut_canvas"),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier = Modifier
                        .matchParentSize()
                        .pointerInput(geometries, ringDiameter, activeSelectedIndex) {
                            detectTapGestures { offset ->
                                val center = Offset(size.width / 2f, size.height / 2f)
                                val radiusPx = ringDiameter.toPx() / 2f
                                val strokePx = ringStrokeDp.toPx()
                                val hitIndex = findTappedDonutSegmentIndex(
                                    tapOffset = offset,
                                    center = center,
                                    innerTapRadius = (radiusPx - strokePx * 2.0f).coerceAtLeast(16f),
                                    outerTapRadius = radiusPx + strokePx * 2.0f,
                                    geometries = geometries,
                                )
                                val nextIndex = if (hitIndex == -1 || hitIndex == activeSelectedIndex) {
                                    -1
                                } else {
                                    hitIndex
                                }
                                internalSelectedIndex = nextIndex
                                onSegmentClick?.invoke(segments.getOrNull(nextIndex))
                            }
                        },
                ) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val outerRingDiamPx = ringDiameter.toPx()
                    val ringRadiusPx = outerRingDiamPx / 2f
                    val baseStrokePx = ringStrokeDp.toPx()
                    val selectedStrokePx = selectedStrokeDp.toPx()
                    val arcTopLeft = Offset(
                        x = center.x - ringRadiusPx,
                        y = center.y - ringRadiusPx,
                    )
                    val arcSize = Size(outerRingDiamPx, outerRingDiamPx)

                    if (segments.isEmpty() || totalScreenTimeMillis <= 0L) {
                        drawArc(
                            color = trackBgColor,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = baseStrokePx, cap = StrokeCap.Butt),
                        )
                    } else {
                        val animFactor = sweepProgress.value
                        val drawnLabelRects = mutableListOf<Rect>()
                        val marginPx = 4.dp.toPx()
                        val ringOuterBoundary = ringRadiusPx + baseStrokePx / 2f
                        val labelGapPx = 9.dp.toPx()

                        geometries.forEach { geom ->
                            val seg = segments[geom.segmentIndex]
                            val baseColor = if (seg.isOther) {
                                palette.last()
                            } else {
                                palette[geom.segmentIndex % (palette.size - 1).coerceAtLeast(1)]
                            }
                            val isSelected = activeSelectedIndex == geom.segmentIndex
                            val isDimmed = activeSelectedIndex != -1 && !isSelected
                            val arcColor = if (isDimmed) baseColor.copy(alpha = 0.30f) else baseColor
                            val strokeW = if (isSelected) selectedStrokePx else baseStrokePx

                            val startCanvasDeg = -90f + geom.startFromTwelveDeg * animFactor
                            val sweepCanvasDeg = (geom.sweepDeg * animFactor).coerceAtLeast(0.8f)

                            drawArc(
                                color = arcColor,
                                startAngle = startCanvasDeg,
                                sweepAngle = sweepCanvasDeg,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Butt),
                            )

                            if (showPerimeterLabels && animFactor > 0.85f) {
                                val midAngleRad = ((geom.midFromTwelveDeg - 90f) * PI / 180.0)
                                val cosA = cos(midAngleRad).toFloat()
                                val sinA = sin(midAngleRad).toFloat()
                                val anchorRadius = ringOuterBoundary + labelGapPx
                                val anchorX = center.x + anchorRadius * cosA
                                val anchorY = center.y + anchorRadius * sinA

                                val rawSideAvail = when {
                                    cosA >= 0.25f -> (size.width - anchorX - marginPx)
                                    cosA <= -0.25f -> (anchorX - marginPx)
                                    else -> (size.width - 2f * marginPx) * 0.65f
                                }
                                val maxAllowedW = rawSideAvail.coerceAtLeast(72.dp.toPx()).roundToInt()

                                val measured = textMeasurer.measure(
                                    text = seg.label,
                                    style = labelBaseStyle.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    constraints = Constraints(maxWidth = maxAllowedW),
                                )

                                val textW = measured.size.width.toFloat()
                                val textH = measured.size.height.toFloat()

                                val desiredX = when {
                                    cosA >= 0.25f -> {
                                        // Place right of ring; if long text overflows edge when diagonal, pull slightly left while staying clear of ring
                                        val ringRightAtAnchorY = center.x + kotlin.math.sqrt(
                                            (ringOuterBoundary * ringOuterBoundary - (anchorY - center.y) * (anchorY - center.y))
                                                .coerceAtLeast(0f),
                                        ) + 6.dp.toPx()
                                        val maxRightStart = (size.width - marginPx - textW).coerceAtLeast(ringRightAtAnchorY)
                                        minOf(anchorX, maxRightStart)
                                    }
                                    cosA <= -0.25f -> {
                                        // Place left of ring; shift rightward only where circle curves inward
                                        val ringLeftAtAnchorY = center.x - kotlin.math.sqrt(
                                            (ringOuterBoundary * ringOuterBoundary - (anchorY - center.y) * (anchorY - center.y))
                                                .coerceAtLeast(0f),
                                        ) - 6.dp.toPx()
                                        val minLeftEnd = (marginPx + textW).coerceAtMost(ringLeftAtAnchorY)
                                        maxOf(anchorX, minLeftEnd) - textW
                                    }
                                    else -> anchorX - textW / 2f
                                }.coerceIn(marginPx, (size.width - textW - marginPx).coerceAtLeast(marginPx))

                                val baseY = when {
                                    sinA < -0.65f -> anchorY - textH * 0.9f
                                    sinA > 0.65f -> anchorY - textH * 0.1f
                                    else -> anchorY - textH / 2f
                                }

                                val yOffsets = listOf(
                                    0f,
                                    if (sinA >= 0f) textH + 2.dp.toPx() else -(textH + 2.dp.toPx()),
                                    if (sinA >= 0f) -(textH + 2.dp.toPx()) else textH + 2.dp.toPx(),
                                    if (sinA >= 0f) (textH + 2.dp.toPx()) * 2f else -(textH + 2.dp.toPx()) * 2f,
                                )
                                for (dy in yOffsets) {
                                    val candidateY = (baseY + dy)
                                        .coerceIn(marginPx, (size.height - textH - marginPx).coerceAtLeast(marginPx))
                                    val rect = Rect(
                                        left = desiredX - 2.dp.toPx(),
                                        top = candidateY - 1.dp.toPx(),
                                        right = desiredX + textW + 2.dp.toPx(),
                                        bottom = candidateY + textH + 1.dp.toPx(),
                                    )
                                    val collidesWithRing = run {
                                        val closestX = center.x.coerceIn(rect.left, rect.right)
                                        val closestY = center.y.coerceIn(rect.top, rect.bottom)
                                        val dist = hypot((closestX - center.x).toDouble(), (closestY - center.y).toDouble()).toFloat()
                                        dist < ringOuterBoundary + 3.dp.toPx()
                                    }
                                    val collidesWithLabel = drawnLabelRects.any { it.overlaps(rect) }
                                    if (!collidesWithRing && !collidesWithLabel) {
                                        drawnLabelRects.add(rect)
                                        val labelColor = when {
                                            isSelected -> labelColorSelected
                                            isDimmed -> labelColorDefault.copy(alpha = 0.42f)
                                            else -> labelColorDefault
                                        }
                                        drawText(
                                            textLayoutResult = measured,
                                            color = labelColor,
                                            topLeft = Offset(desiredX, candidateY),
                                        )
                                        break
                                    }
                                }
                            }
                        }
                    }
                }

                // Clean center readout matching Digital Wellbeing reference
                val centerWidthDp = (ringDiameter - ringStrokeDp * 2f - 16.dp).coerceAtLeast(88.dp)
                Column(
                    modifier = Modifier
                        .widthIn(max = centerWidthDp)
                        .clip(CircleShape)
                        .clickable(enabled = selectedSegment != null) {
                            internalSelectedIndex = -1
                            onSegmentClick?.invoke(null)
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val topTagColor = if (selectedSegment != null) {
                        if (selectedSegment.isOther) {
                            palette.last()
                        } else {
                            palette[activeSelectedIndex % (palette.size - 1).coerceAtLeast(1)]
                        }
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Text(
                        text = (selectedSegment?.label ?: periodTag).uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            letterSpacing = 0.6.sp,
                            fontWeight = if (selectedSegment != null) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = topTagColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = formatWellbeingDuration(
                            selectedSegment?.durationMillis ?: totalScreenTimeMillis,
                        ),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    if (selectedSegment != null) {
                        Text(
                            text = "${selectedSegment.sharePercent}% share",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                    } else if (segments.isEmpty()) {
                        Text(
                            text = "No usage yet",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        // Only show pill chips if perimeter labels couldn't fit (e.g. narrow screens or large fontScale)
        if (segments.isNotEmpty() && fontScale >= 1.35f) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                segments.forEachIndexed { idx, segment ->
                    val segColor = if (segment.isOther) {
                        palette.last()
                    } else {
                        palette[idx % (palette.size - 1).coerceAtLeast(1)]
                    }
                    val isSelected = activeSelectedIndex == idx
                    Surface(
                        onClick = {
                            val nextIndex = if (isSelected) -1 else idx
                            internalSelectedIndex = nextIndex
                            onSegmentClick?.invoke(segments.getOrNull(nextIndex))
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            segColor.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.2.dp else 1.dp,
                            color = if (isSelected) segColor else securityColors.cardBorder.copy(alpha = 0.75f),
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("donut_segment_chip_${segment.id}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(segColor),
                            )
                            Text(
                                text = "${segment.label} ${segment.sharePercent}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // Bottom 2-column KPI row matching Digital Wellbeing reference
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .testTag("screen_time_stat_unlocks"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = unlockCount.toString(),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Unlocks",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .testTag("screen_time_stat_secondary"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = secondaryStatValue,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = secondaryStatLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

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

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
                            text = "Digital Wellbeing Overview",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Real-time UsageStatsManager activity",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                StatusBadge(
                    label = formatWellbeingDuration(totalScreenTimeMillis),
                    tone = BadgeTone.INFO,
                    showDot = false,
                )
            }

            DigitalWellbeingDonutChart(
                periodTag = "TODAY",
                totalScreenTimeMillis = totalScreenTimeMillis,
                apps = topApps,
                unlockCount = unlockCount,
                secondaryStatValue = trackedAppsCount.toString(),
                secondaryStatLabel = "Active Apps",
            )

            if (onClick != null) {
                HorizontalDivider(color = securityColors.cardBorder.copy(alpha = 0.65f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onClick)
                        .padding(horizontal = 6.dp, vertical = 10.dp)
                        .testTag("dashboard_screen_time_open_detail"),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "App Breakdown & Session Log",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.size(4.dp))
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
    apps: List<AppUsageRecord> = listOfNotNull(topApp),
    unlockCount: Int = 0,
    trackedAppsCount: Int = apps.size,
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
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
                            text = "$periodLabel Screen Time",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (topApp != null) {
                                "Top app: ${topApp.appName} (${formatWellbeingDuration(topApp.usageDurationMillis)})"
                            } else {
                                "Overall phone screen time across all apps"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                StatusBadge(
                    label = formatWellbeingDuration(totalScreenTimeMillis),
                    tone = BadgeTone.INFO,
                    showDot = false,
                )
            }

            DigitalWellbeingDonutChart(
                periodTag = periodLabel.uppercase(),
                totalScreenTimeMillis = totalScreenTimeMillis,
                apps = apps,
                unlockCount = unlockCount,
                secondaryStatValue = trackedAppsCount.toString(),
                secondaryStatLabel = "Active Apps",
            )

            if (dailyPoints.size > 1) {
                Text(
                    text = "Daily Average: ${formatWellbeingDuration(avgDailyMillis)}",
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
                HorizontalDivider(color = securityColors.cardBorder.copy(alpha = 0.65f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onClick)
                        .padding(horizontal = 6.dp, vertical = 10.dp)
                        .testTag("reports_screen_time_open_detail"),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Open Full App Log",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.size(4.dp))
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
