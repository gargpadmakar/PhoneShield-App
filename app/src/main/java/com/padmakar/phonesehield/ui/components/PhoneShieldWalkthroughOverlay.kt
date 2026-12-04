package com.padmakar.phonesehield.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

private enum class WalkthroughVisualKind {
    SHIELD_RADAR,
    ML_FACE_SCAN,
    DATA_GUARD_STREAMS,
    PERMISSION_AUDIT_RING,
    SCREEN_TIME_PRIVACY,
}

private data class WalkthroughSlide(
    val id: String,
    val badge: String,
    val title: String,
    val description: String,
    val highlights: List<String>,
    val visualKind: WalkthroughVisualKind,
)

private val walkthroughSlides = listOf(
    WalkthroughSlide(
        id = "shield_radar",
        badge = "ACTIVE DEFENSE",
        title = "24/7 Device Shield & Anti-Theft",
        description = "Tracks screen, unlock, and power events locally with instant Charger Unplug Guard, Auto-Siren, and Torch Strobe.",
        highlights = listOf("Foreground Guard", "Charger Unplug Siren", "Device Admin"),
        visualKind = WalkthroughVisualKind.SHIELD_RADAR,
    ),
    WalkthroughSlide(
        id = "ml_face_scan",
        badge = "ON-DEVICE ML KIT",
        title = "Alert on Strangers, Not Yourself",
        description = "On-device ML Kit aligns facial landmarks and matches your 50%–90% accuracy threshold so your unlocks stay quiet while intruders get caught.",
        highlights = listOf("Zero False Alerts", "50%–90% Threshold", "Instant Cleanup"),
        visualKind = WalkthroughVisualKind.ML_FACE_SCAN,
    ),
    WalkthroughSlide(
        id = "data_guard_streams",
        badge = "BEHAVIORAL EDR",
        title = "Catch Background & Killed Leaks",
        description = "Learns each app's 3-day Inbound (Rx ↓) and Outbound (Tx ↑) baseline, then flags unexpected spikes when closed or dormant.",
        highlights = listOf("Outbound Tx ↑", "Inbound Rx ↓", "Killed-State Guard"),
        visualKind = WalkthroughVisualKind.DATA_GUARD_STREAMS,
    ),
    WalkthroughSlide(
        id = "permission_audit_ring",
        badge = "NEED VS UNNECESSARY",
        title = "Audit Camera, Mic & Contacts",
        description = "Inspects apps accessing Contacts, Camera, Location, Audio, Video, or SMS—clearly marking Needed vs. Optional vs. Not Needed.",
        highlights = listOf("6 Sensitive Groups", "1-Tap App Settings", "Mark Expected"),
        visualKind = WalkthroughVisualKind.PERMISSION_AUDIT_RING,
    ),
    WalkthroughSlide(
        id = "screen_time_privacy",
        badge = "100% ON-DEVICE",
        title = "Live Screen Time & Local Vault",
        description = "Explore interactive Digital Wellbeing Screen Time charts and lock your Intruder Vault with Biometrics—with zero cloud uploads.",
        highlights = listOf("Interactive Donut", "Biometric Gate", "Zero Cloud Sync"),
        visualKind = WalkthroughVisualKind.SCREEN_TIME_PRIVACY,
    ),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhoneShieldWalkthroughOverlay(
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState(pageCount = { walkthroughSlides.size })
    val scope = rememberCoroutineScope()
    val securityColors = LocalSecurityColors.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryAccent = securityColors.statusGreen
    val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer
    val bgColor = MaterialTheme.colorScheme.background

    val infiniteTransition = rememberInfiniteTransition(label = "walkthrough_motion")
    val continuousRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "rotation",
    )
    val pulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    val sweepWave by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sweep_wave",
    )

    BackHandler {
        if (pagerState.currentPage > 0) {
            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
        } else {
            onComplete()
        }
    }

    val isLastPage = pagerState.currentPage == walkthroughSlides.lastIndex

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("phoneshield_walkthrough_overlay"),
        color = bgColor,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = 0.14f + 0.06f * pulsePhase),
                                secondaryAccent.copy(alpha = 0.06f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.34f),
                            radius = size.maxDimension * 0.55f,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.34f),
                        radius = size.maxDimension * 0.55f,
                    )
                }
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val isLandscapeWide = maxWidth >= 680.dp && maxHeight < 540.dp
            val isCompactHeight = maxHeight < 620.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Top step header + Skip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 760.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = surfaceContainer,
                        border = BorderStroke(1.dp, securityColors.cardBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(secondaryAccent, CircleShape),
                            )
                            Text(
                                text = "PHONESHIELD TOUR  •  ${pagerState.currentPage + 1}/${walkthroughSlides.size}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    letterSpacing = 1.1.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    TextButton(
                        onClick = onComplete,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("walkthrough_skip_button"),
                    ) {
                        Text(
                            text = "Skip",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                // Animated horizontal pager
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 760.dp),
                ) { pageIndex ->
                    val slide = walkthroughSlides[pageIndex]
                    val rawOffset = (pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction
                    val absOffset = abs(rawOffset).coerceIn(0f, 1f)
                    val pageScale = 1f - 0.08f * absOffset
                    val pageAlpha = 1f - 0.40f * absOffset

                    if (isLandscapeWide) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = pageScale
                                    scaleY = pageScale
                                    alpha = pageAlpha
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(0.95f)
                                    .fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                WalkthroughVisualStage(
                                    kind = slide.visualKind,
                                    rotationDeg = continuousRotation,
                                    pulsePhase = pulsePhase,
                                    sweepWave = sweepWave,
                                    modifier = Modifier.size(210.dp),
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1.1f)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SlideCopyContent(
                                    slide = slide,
                                    centered = false,
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = pageScale
                                    scaleY = pageScale
                                    alpha = pageAlpha
                                }
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = if (isCompactHeight) 6.dp else 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            val artSize = if (isCompactHeight) 184.dp else 236.dp
                            WalkthroughVisualStage(
                                kind = slide.visualKind,
                                rotationDeg = continuousRotation,
                                pulsePhase = pulsePhase,
                                sweepWave = sweepWave,
                                modifier = Modifier.size(artSize),
                            )

                            Spacer(modifier = Modifier.height(if (isCompactHeight) 16.dp else 26.dp))

                            SlideCopyContent(
                                slide = slide,
                                centered = true,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Expanding pill indicator dots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 6.dp),
                ) {
                    walkthroughSlides.forEachIndexed { index, _ ->
                        val selected = index == pagerState.currentPage
                        val width by animateDpAsState(
                            targetValue = if (selected) 28.dp else 9.dp,
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
                            label = "dot_width_$index",
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (selected) {
                                primaryColor
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                            },
                            label = "dot_color_$index",
                        )
                        Box(
                            modifier = Modifier
                                .height(9.dp)
                                .width(width)
                                .clip(RoundedCornerShape(999.dp))
                                .background(dotColor)
                                .clickable {
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                }
                                .testTag("walkthrough_dot_$index"),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Bottom Back / Next / Get Started action bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = pagerState.currentPage > 0,
                            enter = fadeIn(tween(200)),
                            exit = fadeOut(tween(150)),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val prev = (pagerState.currentPage - 1).coerceAtLeast(0)
                                    scope.launch { pagerState.animateScrollToPage(prev) }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("walkthrough_back_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Previous slide",
                                    modifier = Modifier.padding(end = 6.dp),
                                )
                                Text("Back")
                            }
                        }
                    }

                    Button(
                        onClick = {
                            if (isLastPage) {
                                onComplete()
                            } else {
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isLastPage) MaterialTheme.colorScheme.secondary else primaryColor,
                            contentColor = if (isLastPage) {
                                MaterialTheme.colorScheme.onSecondary
                            } else {
                                MaterialTheme.colorScheme.onPrimary
                            },
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(if (isLastPage) "walkthrough_get_started_button" else "walkthrough_next_button"),
                    ) {
                        AnimatedContent(
                            targetState = isLastPage,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
                            label = "next_button_label",
                        ) { last ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = if (last) "Get Started" else "Next",
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Icon(
                                    imageVector = if (last) Icons.Filled.Check else Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = if (last) "Finish walkthrough" else "Next slide",
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlideCopyContent(
    slide: WalkthroughSlide,
    centered: Boolean,
) {
    val securityColors = LocalSecurityColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 480.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        ) {
            Text(
                text = slide.badge,
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 1.4.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }

        Text(
            text = slide.title,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        )

        Text(
            text = slide.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (centered) Arrangement.Center else Arrangement.Start,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            slide.highlights.forEach { tag ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, securityColors.cardBorder),
                    modifier = Modifier.padding(horizontal = 4.dp),
                ) {
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WalkthroughVisualStage(
    kind: WalkthroughVisualKind,
    rotationDeg: Float,
    pulsePhase: Float,
    sweepWave: Float,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val primary = MaterialTheme.colorScheme.primary
    val emerald = securityColors.statusGreen
    val amber = securityColors.standbyAmber
    val red = securityColors.alertRed
    val surfaceElevated = MaterialTheme.colorScheme.surfaceContainerHigh
    val surfaceCard = MaterialTheme.colorScheme.surfaceContainer
    val border = securityColors.cardBorder
    val onSurface = MaterialTheme.colorScheme.onSurface
    val donutPalette = securityColors.screenTimePalette

    Surface(
        shape = CircleShape,
        color = surfaceCard.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, border),
        modifier = modifier,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val center = Offset(cx, cy)
            val radius = size.minDimension * 0.46f

            when (kind) {
                WalkthroughVisualKind.SHIELD_RADAR -> {
                    // Expanding radar rings
                    listOf(0.55f, 0.78f, 1.0f).forEachIndexed { idx, scale ->
                        val r = radius * (scale * 0.85f + 0.12f * ((pulsePhase + idx * 0.3f) % 1f))
                        drawCircle(
                            color = primary.copy(alpha = 0.32f - idx * 0.08f),
                            radius = r,
                            center = center,
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                    }
                    // Rotating sweep wedge
                    rotate(degrees = rotationDeg, pivot = center) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    primary.copy(alpha = 0.32f),
                                    emerald.copy(alpha = 0.45f),
                                ),
                                center = center,
                            ),
                            startAngle = -55f,
                            sweepAngle = 55f,
                            useCenter = true,
                            topLeft = Offset(cx - radius, cy - radius),
                            size = Size(radius * 2f, radius * 2f),
                        )
                    }
                    // Central shield crest
                    val sW = w * 0.46f
                    val sH = h * 0.54f
                    val left = cx - sW * 0.5f
                    val top = cy - sH * 0.5f
                    val shield = Path().apply {
                        moveTo(cx, top)
                        lineTo(left + sW, top + sH * 0.22f)
                        cubicTo(
                            left + sW, top + sH * 0.62f,
                            cx + sW * 0.28f, top + sH * 0.86f,
                            cx, top + sH,
                        )
                        cubicTo(
                            cx - sW * 0.28f, top + sH * 0.86f,
                            left, top + sH * 0.62f,
                            left, top + sH * 0.22f,
                        )
                        close()
                    }
                    drawPath(
                        path = shield,
                        brush = Brush.verticalGradient(listOf(surfaceElevated, surfaceCard)),
                    )
                    drawPath(
                        path = shield,
                        color = emerald,
                        style = Stroke(width = 2.6.dp.toPx(), join = StrokeJoin.Round),
                    )
                    // Checkmark inside shield
                    drawLine(
                        color = emerald,
                        start = Offset(cx - sW * 0.16f, cy + sH * 0.01f),
                        end = Offset(cx - sW * 0.02f, cy + sH * 0.14f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = emerald,
                        start = Offset(cx - sW * 0.02f, cy + sH * 0.14f),
                        end = Offset(cx + sW * 0.20f, cy - sH * 0.12f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    // Orbiting sensor nodes
                    val orbAngle = rotationDeg * (PI / 180.0)
                    val n1 = Offset(cx + cos(orbAngle).toFloat() * radius * 0.92f, cy + sin(orbAngle).toFloat() * radius * 0.92f)
                    val n2 = Offset(cx + cos(orbAngle + PI).toFloat() * radius * 0.92f, cy + sin(orbAngle + PI).toFloat() * radius * 0.92f)
                    drawCircle(color = primary, radius = 5.dp.toPx(), center = n1)
                    drawCircle(color = amber, radius = 4.5.dp.toPx(), center = n2)
                }

                WalkthroughVisualKind.ML_FACE_SCAN -> {
                    val boxSize = radius * 1.48f
                    val left = cx - boxSize * 0.5f
                    val top = cy - boxSize * 0.5f
                    val corner = boxSize * 0.22f
                    val bracketStroke = 3.dp.toPx()

                    // Corner viewfinder brackets
                    val right = left + boxSize
                    val bottom = top + boxSize
                    drawLine(primary, Offset(left, top), Offset(left + corner, top), bracketStroke, StrokeCap.Round)
                    drawLine(primary, Offset(left, top), Offset(left, top + corner), bracketStroke, StrokeCap.Round)
                    drawLine(primary, Offset(right, top), Offset(right - corner, top), bracketStroke, StrokeCap.Round)
                    drawLine(primary, Offset(right, top), Offset(right, top + corner), bracketStroke, StrokeCap.Round)
                    drawLine(primary, Offset(left, bottom), Offset(left + corner, bottom), bracketStroke, StrokeCap.Round)
                    drawLine(primary, Offset(left, bottom), Offset(left, bottom - corner), bracketStroke, StrokeCap.Round)
                    drawLine(primary, Offset(right, bottom), Offset(right - corner, bottom), bracketStroke, StrokeCap.Round)
                    drawLine(primary, Offset(right, bottom), Offset(right, bottom - corner), bracketStroke, StrokeCap.Round)

                    // Stylized face oval + landmark mesh
                    drawOval(
                        color = onSurface.copy(alpha = 0.22f),
                        topLeft = Offset(cx - boxSize * 0.30f, cy - boxSize * 0.38f),
                        size = Size(boxSize * 0.60f, boxSize * 0.76f),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                    val landmarks = listOf(
                        Offset(cx - boxSize * 0.13f, cy - boxSize * 0.08f),
                        Offset(cx + boxSize * 0.13f, cy - boxSize * 0.08f),
                        Offset(cx, cy + boxSize * 0.05f),
                        Offset(cx - boxSize * 0.10f, cy + boxSize * 0.20f),
                        Offset(cx + boxSize * 0.10f, cy + boxSize * 0.20f),
                    )
                    drawLine(emerald.copy(alpha = 0.5f), landmarks[0], landmarks[1], 1.5.dp.toPx())
                    drawLine(emerald.copy(alpha = 0.5f), landmarks[0], landmarks[2], 1.5.dp.toPx())
                    drawLine(emerald.copy(alpha = 0.5f), landmarks[1], landmarks[2], 1.5.dp.toPx())
                    drawLine(emerald.copy(alpha = 0.5f), landmarks[3], landmarks[4], 1.5.dp.toPx())
                    landmarks.forEach { pt ->
                        drawCircle(emerald, radius = 3.5.dp.toPx(), center = pt)
                    }

                    // Moving laser scan line
                    val scanY = top + boxSize * (0.12f + 0.76f * pulsePhase)
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, primary, emerald, Color.Transparent),
                            startX = left,
                            endX = right,
                        ),
                        start = Offset(left + 6.dp.toPx(), scanY),
                        end = Offset(right - 6.dp.toPx(), scanY),
                        strokeWidth = 2.8.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                WalkthroughVisualKind.DATA_GUARD_STREAMS -> {
                    // Two dual-stream sine waves (Inbound Rx & Outbound Tx)
                    val startX = cx - radius * 0.88f
                    val endX = cx + radius * 0.88f
                    val spanW = endX - startX
                    val rxPath = Path()
                    val txPath = Path()
                    val steps = 32
                    for (i in 0..steps) {
                        val t = i.toFloat() / steps
                        val x = startX + spanW * t
                        val phase = (t * 2f * PI + sweepWave * 2f * PI).toFloat()
                        val yRx = cy - radius * 0.25f + sin(phase) * radius * 0.16f
                        val yTx = cy + radius * 0.10f + cos(phase * 1.25f) * radius * 0.18f
                        if (i == 0) {
                            rxPath.moveTo(x, yRx)
                            txPath.moveTo(x, yTx)
                        } else {
                            rxPath.lineTo(x, yRx)
                            txPath.lineTo(x, yTx)
                        }
                    }
                    drawPath(rxPath, color = emerald, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                    drawPath(txPath, color = primary, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))

                    // Bottom Fg / Bg / Killed spike telemetry bars
                    val barBaseY = cy + radius * 0.72f
                    val barW = radius * 0.22f
                    val barValues = listOf(
                        Triple(0.32f, primary, false),
                        Triple(0.45f, emerald, false),
                        Triple(0.28f, amber, false),
                        Triple(0.40f + 0.35f * pulsePhase, red, true),
                    )
                    barValues.forEachIndexed { idx, (frac, barColor, _) ->
                        val bx = startX + idx * (spanW / 3.4f)
                        val bh = radius * 0.52f * frac
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(bx, barBaseY - bh),
                            size = Size(barW, bh),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        )
                    }
                }

                WalkthroughVisualKind.PERMISSION_AUDIT_RING -> {
                    // Concentric audit ring
                    drawCircle(
                        color = border,
                        radius = radius * 0.84f,
                        center = center,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                    // Sweeping classification arc
                    rotate(degrees = rotationDeg, pivot = center) {
                        drawArc(
                            color = primary,
                            startAngle = -35f,
                            sweepAngle = 70f,
                            useCenter = false,
                            topLeft = Offset(cx - radius * 0.84f, cy - radius * 0.84f),
                            size = Size(radius * 1.68f, radius * 1.68f),
                            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }

                    // 5 permission nodes around perimeter (Contacts, Camera, GPS, Audio, Video)
                    val nodeColors = listOf(emerald, emerald, amber, primary, red)
                    nodeColors.forEachIndexed { idx, nodeColor ->
                        val angle = (-90.0 + idx * 72.0) * (PI / 180.0)
                        val nodeR = radius * 0.84f
                        val nodeCenter = Offset(
                            cx + cos(angle).toFloat() * nodeR,
                            cy + sin(angle).toFloat() * nodeR,
                        )
                        val bump = if (idx == 4) 1f + 0.25f * pulsePhase else 1f
                        drawCircle(color = surfaceElevated, radius = 12.dp.toPx() * bump, center = nodeCenter)
                        drawCircle(color = nodeColor, radius = 7.dp.toPx() * bump, center = nodeCenter)
                    }

                    // Central keyhole emblem
                    drawCircle(
                        color = primary.copy(alpha = 0.16f),
                        radius = radius * 0.34f,
                        center = center,
                    )
                    drawCircle(
                        color = primary,
                        radius = radius * 0.34f,
                        center = center,
                        style = Stroke(width = 2.2.dp.toPx()),
                    )
                    drawCircle(color = primary, radius = 5.5.dp.toPx(), center = Offset(cx, cy - 3.dp.toPx()))
                    drawRoundRect(
                        color = primary,
                        topLeft = Offset(cx - 2.8.dp.toPx(), cy + 1.dp.toPx()),
                        size = Size(5.6.dp.toPx(), 10.dp.toPx()),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                }

                WalkthroughVisualKind.SCREEN_TIME_PRIVACY -> {
                    val donutR = radius * 0.80f
                    val ringStroke = 13.dp.toPx()
                    val palette = if (donutPalette.size >= 5) {
                        donutPalette.take(5)
                    } else {
                        listOf(primary, red, amber, emerald, primary.copy(alpha = 0.6f))
                    }
                    val sweeps = listOf(112f, 72f, 54f, 44f, 48f)
                    var startDeg = -90f + rotationDeg * 0.22f
                    sweeps.forEachIndexed { idx, sweep ->
                        drawArc(
                            color = palette[idx % palette.size],
                            startAngle = startDeg,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(cx - donutR, cy - donutR),
                            size = Size(donutR * 2f, donutR * 2f),
                            style = Stroke(width = ringStroke, cap = StrokeCap.Butt),
                        )
                        startDeg += sweep + 6f
                    }
                    // Inner privacy padlock
                    val lockBodyW = radius * 0.44f
                    val lockBodyH = radius * 0.34f
                    drawArc(
                        color = emerald,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(cx - lockBodyW * 0.30f, cy - lockBodyH * 0.95f),
                        size = Size(lockBodyW * 0.60f, lockBodyH * 0.85f),
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawRoundRect(
                        color = emerald.copy(alpha = 0.20f + 0.12f * pulsePhase),
                        topLeft = Offset(cx - lockBodyW * 0.5f, cy - lockBodyH * 0.35f),
                        size = Size(lockBodyW, lockBodyH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    )
                    drawRoundRect(
                        color = emerald,
                        topLeft = Offset(cx - lockBodyW * 0.5f, cy - lockBodyH * 0.35f),
                        size = Size(lockBodyW, lockBodyH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                        style = Stroke(width = 2.2.dp.toPx()),
                    )
                }
            }
        }
    }
}
