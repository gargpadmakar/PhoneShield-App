package com.padmakar.phonesehield.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.padmakar.phonesehield.ui.theme.CyanElectric
import com.padmakar.phonesehield.ui.theme.EmeraldShieldDark
import com.padmakar.phonesehield.ui.theme.NavyAbyss
import com.padmakar.phonesehield.ui.theme.NavyBorderDark
import com.padmakar.phonesehield.ui.theme.NavyCard
import com.padmakar.phonesehield.ui.theme.NavyCardElevated
import com.padmakar.phonesehield.ui.theme.NavyDeep
import com.padmakar.phonesehield.ui.theme.TextIcePrimary
import com.padmakar.phonesehield.ui.theme.TextSlateSecondary
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * CRED-inspired obsidian spotlight ("torch") launch splash:
 * Starts in deep darkness, sweeps an overhead volumetric flashlight cone across
 * the embossed PhoneShield crest and tracked wordmark, ignites a crisp metallic
 * edge reflection, and cleanly dissolves into the app UI.
 */
@Composable
fun PhoneShieldSplashOverlay(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    isReadyToDismiss: Boolean = true,
) {
    val currentIsReady by rememberUpdatedState(isReadyToDismiss)
    // 0f -> 1f sweep progress of the overhead torch spotlight across the canvas
    val torchBeamSweep = remember { Animatable(-0.15f) }
    val torchPower = remember { Animatable(0f) }
    val crestEmbossAlpha = remember { Animatable(0.14f) }
    val specularSweep = remember { Animatable(-0.5f) }
    val wordmarkAlpha = remember { Animatable(0f) }
    val wordmarkRiseDp = remember { Animatable(12f) }
    val sealAlpha = remember { Animatable(0f) }
    val overlayAlpha = remember { Animatable(1f) }
    val overlayShiftDp = remember { Animatable(0f) }

    var exitRequested by remember { mutableStateOf(false) }
    var finishedDispatched by remember { mutableStateOf(false) }
    val dispatchFinished: () -> Unit = {
        if (!finishedDispatched) {
            finishedDispatched = true
            onFinished()
        }
    }

    LaunchedEffect(Unit) {
        // Phase 1: Torch flickers/powers up in darkness and sweeps across the crest
        coroutineScope {
            launch {
                torchPower.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                )
            }
            launch {
                torchBeamSweep.animateTo(
                    targetValue = 0.50f,
                    animationSpec = tween(
                        durationMillis = 780,
                        easing = CubicBezierEasing(0.22f, 0.8f, 0.25f, 1.0f),
                    ),
                )
            }
            launch {
                delay(120L)
                crestEmbossAlpha.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
                )
            }
            launch {
                delay(320L)
                specularSweep.animateTo(
                    targetValue = 1.55f,
                    animationSpec = tween(
                        durationMillis = 660,
                        easing = CubicBezierEasing(0.30f, 0.0f, 0.20f, 1.0f),
                    ),
                )
            }
            launch {
                delay(340L)
                launch {
                    wordmarkAlpha.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
                }
                launch {
                    wordmarkRiseDp.animateTo(0f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
                }
            }
            launch {
                delay(520L)
                sealAlpha.animateTo(1f, tween(durationMillis = 360, easing = FastOutSlowInEasing))
            }
        }

        // Phase 2: Hold spotlight lock briefly (and wait for preferences readiness) before sleek CRED upward dissolve
        if (!exitRequested) {
            delay(360L)
        }
        while (!exitRequested && !currentIsReady) {
            delay(16L)
        }

        if (!exitRequested) {
            coroutineScope {
                launch {
                    torchPower.animateTo(0.45f, tween(durationMillis = 220, easing = LinearEasing))
                }
                launch {
                    overlayShiftDp.animateTo(-10f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
                }
                launch {
                    overlayAlpha.animateTo(0f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
                }
            }
            dispatchFinished()
        }
    }

    LaunchedEffect(exitRequested) {
        if (!exitRequested) return@LaunchedEffect
        while (!currentIsReady) {
            delay(16L)
        }
        overlayAlpha.animateTo(0f, tween(durationMillis = 160, easing = FastOutSlowInEasing))
        dispatchFinished()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = overlayAlpha.value
                translationY = overlayShiftDp.value.dp.toPx()
            }
            .background(NavyAbyss)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                exitRequested = true
            }
            .testTag("phoneshield_splash_overlay"),
    ) {
        val isCompactHeight = maxHeight < 540.dp
        val emblemSize = if (isCompactHeight) 118.dp else 148.dp

        // Overhead volumetric CRED torch / spotlight cone + ambient floor pool
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val power = torchPower.value
            val sweep = torchBeamSweep.value

            // Subtle machined vertical micro-stripes in deep obsidian (CRED textured dark metal)
            val stripeStep = 28.dp.toPx()
            var x = stripeStep
            while (x < w) {
                drawLine(
                    color = NavyCard.copy(alpha = 0.14f * power),
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = 1.dp.toPx(),
                )
                x += stripeStep
            }

            if (power > 0.01f) {
                // Torch emitter origin at top edge sweeping slightly toward center
                val sourceX = w * (0.28f + sweep * 0.44f)
                val sourceY = -h * 0.06f
                val targetX = w * (0.12f + sweep * 0.76f)
                val targetY = h * if (isCompactHeight) 0.50f else 0.49f
                val beamHalfWidthTop = w * 0.045f
                val beamHalfWidthBottom = w * 0.46f

                val conePath = Path().apply {
                    moveTo(sourceX - beamHalfWidthTop, sourceY)
                    lineTo(sourceX + beamHalfWidthTop, sourceY)
                    lineTo(targetX + beamHalfWidthBottom, targetY + h * 0.16f)
                    lineTo(targetX - beamHalfWidthBottom, targetY + h * 0.16f)
                    close()
                }

                // Primary soft volumetric flashlight cone
                drawPath(
                    path = conePath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.24f * power),
                            CyanElectric.copy(alpha = 0.13f * power),
                            EmeraldShieldDark.copy(alpha = 0.05f * power),
                            Color.Transparent,
                        ),
                        startY = 0f,
                        endY = targetY + h * 0.18f,
                    ),
                )

                // Focused inner beam core for dramatic CRED spotlight contrast
                val innerConePath = Path().apply {
                    moveTo(sourceX - beamHalfWidthTop * 0.45f, sourceY)
                    lineTo(sourceX + beamHalfWidthTop * 0.45f, sourceY)
                    lineTo(targetX + beamHalfWidthBottom * 0.42f, targetY + h * 0.06f)
                    lineTo(targetX - beamHalfWidthBottom * 0.42f, targetY + h * 0.06f)
                    close()
                }
                drawPath(
                    path = innerConePath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.28f * power),
                            CyanElectric.copy(alpha = 0.16f * power),
                            Color.Transparent,
                        ),
                        startY = 0f,
                        endY = targetY + h * 0.08f,
                    ),
                )

                // Circular spotlight pool illuminating the crest & wordmark
                val spotlightFocus = (1f - abs(sweep - 0.50f) * 1.4f).coerceIn(0.35f, 1f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.14f * power * spotlightFocus),
                            CyanElectric.copy(alpha = 0.16f * power * spotlightFocus),
                            NavyCardElevated.copy(alpha = 0.12f * power),
                            Color.Transparent,
                        ),
                        center = Offset(targetX, targetY - h * 0.04f),
                        radius = size.minDimension * 0.44f,
                    ),
                    center = Offset(targetX, targetY - h * 0.04f),
                    radius = size.minDimension * 0.44f,
                )

                // Crisp architectural hairline bracket framing the illuminated stage
                val frameAlpha = 0.26f * power * spotlightFocus
                val frameInset = 24.dp.toPx()
                val cornerLen = 22.dp.toPx()
                val frameTop = frameInset + 16.dp.toPx()
                val frameBottom = h - frameInset - 16.dp.toPx()
                val frameColor = CyanElectric.copy(alpha = frameAlpha)
                val strokeW = 1.2.dp.toPx()

                // Top-left L
                drawLine(frameColor, Offset(frameInset, frameTop), Offset(frameInset + cornerLen, frameTop), strokeW)
                drawLine(frameColor, Offset(frameInset, frameTop), Offset(frameInset, frameTop + cornerLen), strokeW)
                // Top-right L
                drawLine(frameColor, Offset(w - frameInset, frameTop), Offset(w - frameInset - cornerLen, frameTop), strokeW)
                drawLine(frameColor, Offset(w - frameInset, frameTop), Offset(w - frameInset, frameTop + cornerLen), strokeW)
                // Bottom-left L
                drawLine(frameColor, Offset(frameInset, frameBottom), Offset(frameInset + cornerLen, frameBottom), strokeW)
                drawLine(frameColor, Offset(frameInset, frameBottom), Offset(frameInset, frameBottom - cornerLen), strokeW)
                // Bottom-right L
                drawLine(frameColor, Offset(w - frameInset, frameBottom), Offset(w - frameInset - cornerLen, frameBottom), strokeW)
                drawLine(frameColor, Offset(w - frameInset, frameBottom), Offset(w - frameInset, frameBottom - cornerLen), strokeW)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.weight(if (isCompactHeight) 0.72f else 0.95f))

            // CRED-style embossed machined-metal PhoneShield Crest lit by overhead torch
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(emblemSize)
                    .graphicsLayer { alpha = crestEmbossAlpha.value }
                    .testTag("splash_shield_emblem"),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val shieldPath = buildCredShieldPath(w = w, h = h, insetFraction = 0.0f)
                    val innerBevelPath = buildCredShieldPath(w = w, h = h, insetFraction = 0.11f)
                    val illumination = ((crestEmbossAlpha.value - 0.14f) / 0.86f).coerceIn(0f, 1f)

                    // Dark sculpted base
                    drawPath(
                        path = shieldPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(NavyCardElevated, NavyDeep, NavyAbyss),
                        ),
                    )
                    drawPath(
                        path = innerBevelPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(NavyCard, NavyAbyss),
                        ),
                    )

                    // Diagonal torch reflection sweeping cleanly across the metal surface
                    val sweepPos = specularSweep.value
                    if (sweepPos in -0.45f..1.55f) {
                        clipPath(shieldPath) {
                            drawRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.White.copy(alpha = 0.08f),
                                        Color.White.copy(alpha = 0.34f),
                                        CyanElectric.copy(alpha = 0.24f),
                                        Color.Transparent,
                                    ),
                                    start = Offset(w * (sweepPos - 0.42f), h * (sweepPos - 0.55f)),
                                    end = Offset(w * (sweepPos + 0.35f), h * (sweepPos + 0.42f)),
                                ),
                            )
                        }
                    }

                    // Top-lit overhead metallic rim highlight
                    drawPath(
                        path = shieldPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.85f * illumination + 0.12f),
                                CyanElectric.copy(alpha = 0.85f * illumination + 0.15f),
                                EmeraldShieldDark.copy(alpha = 0.70f * illumination),
                                NavyBorderDark,
                            ),
                        ),
                        style = Stroke(
                            width = 2.4.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )

                    drawPath(
                        path = innerBevelPath,
                        color = CyanElectric.copy(alpha = 0.28f * illumination),
                        style = Stroke(width = 1.dp.toPx(), join = StrokeJoin.Round),
                    )

                    // Inner geometric core illuminated by spotlight
                    val coreCenter = Offset(w * 0.50f, h * 0.45f)
                    val radarRadius = w * 0.17f
                    drawCircle(
                        color = CyanElectric.copy(alpha = 0.38f * illumination),
                        radius = radarRadius,
                        center = coreCenter,
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                    drawArc(
                        color = EmeraldShieldDark.copy(alpha = illumination),
                        startAngle = -140f,
                        sweepAngle = 100f,
                        useCenter = false,
                        topLeft = Offset(coreCenter.x - radarRadius, coreCenter.y - radarRadius),
                        size = Size(radarRadius * 2f, radarRadius * 2f),
                        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawCircle(
                        color = EmeraldShieldDark.copy(alpha = illumination),
                        radius = w * 0.052f,
                        center = coreCenter,
                    )
                    drawCircle(
                        color = TextIcePrimary.copy(alpha = illumination),
                        radius = w * 0.022f,
                        center = coreCenter,
                    )
                    drawLine(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                EmeraldShieldDark.copy(alpha = illumination),
                                CyanElectric.copy(alpha = illumination),
                            ),
                        ),
                        start = Offset(coreCenter.x, coreCenter.y + w * 0.05f),
                        end = Offset(coreCenter.x, coreCenter.y + w * 0.145f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }

            Spacer(modifier = Modifier.height(if (isCompactHeight) 18.dp else 28.dp))

            // CRED-style wide-tracked wordmark illuminated beneath the beam
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.graphicsLayer {
                    alpha = wordmarkAlpha.value
                    translationY = wordmarkRiseDp.value.dp.toPx()
                },
            ) {
                Text(
                    text = "PHONESHIELD",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 6.sp,
                    ),
                    color = TextIcePrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "ENDPOINT DEFENSE  •  BEHAVIORAL EDR",
                    style = MaterialTheme.typography.labelMedium.copy(
                        letterSpacing = 2.4.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = CyanElectric,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Embossed obsidian pill seal at bottom
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = NavyCard.copy(alpha = 0.78f),
                border = BorderStroke(1.dp, NavyBorderDark),
                modifier = Modifier
                    .graphicsLayer { alpha = sealAlpha.value }
                    .padding(bottom = 10.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(EmeraldShieldDark, CircleShape),
                    )
                    Text(
                        text = "PRIVACY-FIRST LOCAL SECURITY ENGINE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 1.6.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = TextSlateSecondary,
                    )
                }
            }
        }
    }
}

private fun buildCredShieldPath(
    w: Float,
    h: Float,
    insetFraction: Float,
): Path {
    val cx = w * 0.50f
    val topY = h * (0.07f + insetFraction * 0.35f)
    val shoulderY = h * (0.19f + insetFraction * 0.25f)
    val sideXLeft = w * (0.13f + insetFraction * 0.36f)
    val sideXRight = w * (0.87f - insetFraction * 0.36f)
    val midY = h * (0.55f - insetFraction * 0.05f)
    val bottomY = h * (0.93f - insetFraction * 0.38f)

    return Path().apply {
        moveTo(cx, topY)
        cubicTo(
            w * 0.64f, topY + (shoulderY - topY) * 0.25f,
            w * 0.78f, shoulderY * 0.92f,
            sideXRight, shoulderY,
        )
        cubicTo(
            sideXRight, midY,
            w * 0.74f, bottomY * 0.86f,
            cx, bottomY,
        )
        cubicTo(
            w * 0.26f, bottomY * 0.86f,
            sideXLeft, midY,
            sideXLeft, shoulderY,
        )
        cubicTo(
            w * 0.22f, shoulderY * 0.92f,
            w * 0.36f, topY + (shoulderY - topY) * 0.25f,
            cx, topY,
        )
        close()
    }
}
