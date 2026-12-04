package com.padmakar.phonesehield.ui.screens.gallery

import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NoPhotography
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.padmakar.phonesehield.core.camera.OwnerEnrollmentStep
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.EdgeToEdgeFullScreenDialog
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraXCaptureDialog(
    hasFrontCamera: Boolean,
    createOutputFile: () -> File,
    onCaptured: (String) -> Unit,
    onError: (String) -> Unit,
    onDismiss: () -> Unit,
    badgeLabel: String = "Front Camera Only",
    instructionText: String = "Front-camera photos are stored strictly in app-private storage with explicit user consent. Rear camera fallback is disabled.",
    shutterLabel: String = "Capture Front Photo",
    isProcessing: Boolean = false,
    showFaceGuideOverlay: Boolean = false,
    enrollmentSteps: List<OwnerEnrollmentStep> = emptyList(),
    activeEnrollmentStep: OwnerEnrollmentStep? = null,
    completedStepKeys: Set<String> = emptySet(),
    onSelectEnrollmentStep: ((OwnerEnrollmentStep) -> Unit)? = null,
    feedbackBannerText: String? = null,
    feedbackIsError: Boolean = false,
    doneButtonLabel: String? = null,
    onDone: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val securityColors = LocalSecurityColors.current
    var isCapturing by remember { mutableStateOf(false) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    if (hasFrontCamera) {
        DisposableEffect(hasFrontCamera, lifecycleOwner) {
            val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
            val executor = ContextCompat.getMainExecutor(context)
            var provider: ProcessCameraProvider? = null

            val listener = Runnable {
                runCatching {
                    provider = cameraProviderFuture.get()
                    if (provider?.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) != true) {
                        onError("Front-facing camera is unavailable (rear camera fallback disabled).")
                        return@Runnable
                    }
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    provider?.unbindAll()
                    provider?.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        preview,
                        capture,
                    )
                    imageCapture = capture
                }.onFailure { err ->
                    onError(err.localizedMessage ?: "Unable to initialize front CameraX preview.")
                }
            }
            cameraProviderFuture.addListener(listener, executor)

            onDispose {
                runCatching { provider?.unbindAll() }
            }
        }
    }

    EdgeToEdgeFullScreenDialog(
        onDismissRequest = onDismiss,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("camerax_capture_dialog"),
            color = MaterialTheme.colorScheme.background,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                val maxBottomControlsHeight = if (enrollmentSteps.isNotEmpty()) {
                    (maxHeight * 0.44f).coerceAtLeast(180.dp)
                } else {
                    (maxHeight * 0.36f).coerceAtLeast(120.dp)
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusBadge(
                            label = activeEnrollmentStep?.badgeLabel ?: badgeLabel,
                            tone = if (hasFrontCamera) BadgeTone.SUCCESS else BadgeTone.DANGER,
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("camerax_close_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close camera",
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        if (hasFrontCamera) {
                            AndroidView(
                                factory = { previewView },
                                modifier = Modifier.fillMaxSize(),
                            )

                            if (showFaceGuideOverlay) {
                                val guideColor = when {
                                    feedbackIsError -> securityColors.alertRed
                                    activeEnrollmentStep?.key in completedStepKeys -> securityColors.statusGreen
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val ovalW = size.width * 0.58f
                                    val ovalH = (size.height * 0.64f).coerceAtLeast(ovalW * 1.18f)
                                    val clampedH = ovalH.coerceAtMost(size.height * 0.82f)
                                    val left = (size.width - ovalW) / 2f
                                    val top = (size.height - clampedH) / 2f

                                    // Outer guide halo
                                    drawOval(
                                        color = guideColor.copy(alpha = 0.22f),
                                        topLeft = Offset(left - 6.dp.toPx(), top - 6.dp.toPx()),
                                        size = Size(ovalW + 12.dp.toPx(), clampedH + 12.dp.toPx()),
                                        style = Stroke(width = 2.dp.toPx()),
                                    )
                                    // Crisp alignment oval
                                    drawOval(
                                        color = guideColor,
                                        topLeft = Offset(left, top),
                                        size = Size(ovalW, clampedH),
                                        style = Stroke(
                                            width = 3.dp.toPx(),
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 10f), 0f),
                                        ),
                                    )
                                    // Eye-line ticks inside upper 38% of oval
                                    val eyeY = top + clampedH * 0.38f
                                    drawLine(
                                        color = guideColor.copy(alpha = 0.65f),
                                        start = Offset(left + ovalW * 0.18f, eyeY),
                                        end = Offset(left + ovalW * 0.34f, eyeY),
                                        strokeWidth = 2.dp.toPx(),
                                    )
                                    drawLine(
                                        color = guideColor.copy(alpha = 0.65f),
                                        start = Offset(left + ovalW * 0.66f, eyeY),
                                        end = Offset(left + ovalW * 0.82f, eyeY),
                                        strokeWidth = 2.dp.toPx(),
                                    )
                                }

                                if (enrollmentSteps.isNotEmpty()) {
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.62f),
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(top = 12.dp),
                                    ) {
                                        Text(
                                            text = "Enrolled ${completedStepKeys.size}/5 • Min 3 recommended • Face ≥ 25% width",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }

                            if (isProcessing) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.align(Alignment.Center),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.5.dp,
                                            color = Color.White,
                                        )
                                        Text(
                                            text = "Validating eyes, pose & landmarks…",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .widthIn(max = 420.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.NoPhotography,
                                    contentDescription = "Front camera unavailable",
                                    tint = securityColors.alertRed,
                                    modifier = Modifier.size(48.dp),
                                )
                                Text(
                                    text = "Front Camera Unavailable",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                                Text(
                                    text = "PhoneShield enforces front-camera-only capture and will not fall back to the rear camera.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxBottomControlsHeight)
                            .verticalScroll(rememberScrollState())
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (enrollmentSteps.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                enrollmentSteps.forEachIndexed { idx, step ->
                                    val isDone = step.key in completedStepKeys
                                    val isSelected = activeEnrollmentStep == step
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { onSelectEnrollmentStep?.invoke(step) },
                                        leadingIcon = if (isDone) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription = "Captured",
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        label = { Text("${idx + 1}. ${step.shortTitle}") },
                                        colors = if (isDone && !isSelected) {
                                            FilterChipDefaults.filterChipColors(
                                                containerColor = securityColors.statusGreen.copy(alpha = 0.14f),
                                                labelColor = securityColors.statusGreen,
                                                iconColor = securityColors.statusGreen,
                                            )
                                        } else {
                                            FilterChipDefaults.filterChipColors()
                                        },
                                        modifier = Modifier.testTag("enroll_step_chip_${step.key}"),
                                    )
                                }
                            }
                        }

                        feedbackBannerText?.let { msg ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = if (feedbackIsError) {
                                    securityColors.alertRedContainer.copy(alpha = 0.72f)
                                } else {
                                    securityColors.statusGreen.copy(alpha = 0.15f)
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (feedbackIsError) {
                                        securityColors.alertRed.copy(alpha = 0.5f)
                                    } else {
                                        securityColors.statusGreen.copy(alpha = 0.5f)
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 520.dp)
                                    .testTag("camerax_feedback_banner"),
                            ) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (feedbackIsError) {
                                        securityColors.alertRed
                                    } else {
                                        securityColors.statusGreen
                                    },
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }

                        Text(
                            text = activeEnrollmentStep?.instruction ?: instructionText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = 520.dp),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 460.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                enabled = hasFrontCamera && !isCapturing && !isProcessing && imageCapture != null,
                                onClick = {
                                    val capture = imageCapture ?: return@Button
                                    isCapturing = true
                                    val outputFile = createOutputFile()
                                    val options = ImageCapture.OutputFileOptions.Builder(outputFile).build()
                                    capture.takePicture(
                                        options,
                                        ContextCompat.getMainExecutor(context),
                                        object : ImageCapture.OnImageSavedCallback {
                                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                                isCapturing = false
                                                onCaptured(outputFile.absolutePath)
                                            }

                                            override fun onError(exception: ImageCaptureException) {
                                                isCapturing = false
                                                outputFile.delete()
                                                onError(exception.localizedMessage ?: "CameraX capture failed.")
                                            }
                                        },
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .testTag("camerax_shutter_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CameraAlt,
                                    contentDescription = "Capture photo",
                                    modifier = Modifier
                                        .padding(end = 8.dp)
                                        .size(20.dp),
                                )
                                Text(
                                    when {
                                        isCapturing -> "Saving…"
                                        isProcessing -> "Checking…"
                                        activeEnrollmentStep != null -> "Capture ${activeEnrollmentStep.shortTitle}"
                                        else -> shutterLabel
                                    }
                                )
                            }

                            if (doneButtonLabel != null && onDone != null) {
                                OutlinedButton(
                                    onClick = onDone,
                                    enabled = !isCapturing && !isProcessing,
                                    modifier = Modifier.testTag("camerax_done_button"),
                                ) {
                                    Text(doneButtonLabel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
