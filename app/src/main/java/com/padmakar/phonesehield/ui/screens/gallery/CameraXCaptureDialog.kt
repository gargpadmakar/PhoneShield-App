package com.padmakar.phonesehield.ui.screens.gallery

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.SystemClock
import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.padmakar.phonesehield.core.camera.FaceEnrollmentQualityGate
import com.padmakar.phonesehield.core.camera.FaceEnrollmentQualityResult
import com.padmakar.phonesehield.core.camera.OwnerEnrollmentStep
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.EdgeToEdgeFullScreenDialog
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import java.io.File
import java.util.concurrent.Executors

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
    val isGuidedEnrollment = enrollmentSteps.isNotEmpty()

    var isCapturing by remember { mutableStateOf(false) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var isFaceAligned by remember { mutableStateOf(false) }
    var liveGuideStatus by remember { mutableStateOf<String?>(null) }
    var stableAlignedFrames by remember { mutableIntStateOf(0) }
    var lastAutoCaptureAtMs by remember { mutableLongStateOf(0L) }
    var capturedThumbnails by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var pendingThumbnail by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }

    val latestActiveStep by rememberUpdatedState(activeEnrollmentStep)
    val latestCompletedKeys by rememberUpdatedState(completedStepKeys)
    val latestIsProcessing by rememberUpdatedState(isProcessing)
    val latestIsCapturing by rememberUpdatedState(isCapturing)
    val latestOnCaptured by rememberUpdatedState(onCaptured)
    val latestOnError by rememberUpdatedState(onError)
    val latestCreateOutputFile by rememberUpdatedState(createOutputFile)

    LaunchedEffect(completedStepKeys, isProcessing, feedbackIsError) {
        val pending = pendingThumbnail ?: return@LaunchedEffect
        if (!isProcessing) {
            if (!feedbackIsError && (pending.first in completedStepKeys || !isGuidedEnrollment)) {
                capturedThumbnails = capturedThumbnails + pending
            }
            pendingThumbnail = null
        }
    }

    LaunchedEffect(activeEnrollmentStep) {
        stableAlignedFrames = 0
        isFaceAligned = false
        liveGuideStatus = null
    }

    val triggerCapture = remember(context) {
        {
            val capture = imageCapture
            if (capture != null && !latestIsCapturing && !latestIsProcessing) {
                isCapturing = true
                val stepKeyForCapture = latestActiveStep?.key.orEmpty()
                val outputFile = latestCreateOutputFile()
                val options = ImageCapture.OutputFileOptions.Builder(outputFile).build()
                capture.takePicture(
                    options,
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            decodeCapturedThumbnail(outputFile.absolutePath)?.let { thumb ->
                                if (stepKeyForCapture.isNotBlank()) {
                                    pendingThumbnail = stepKeyForCapture to thumb
                                }
                            }
                            isCapturing = false
                            latestOnCaptured(outputFile.absolutePath)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            isCapturing = false
                            outputFile.delete()
                            latestOnError(exception.localizedMessage ?: "CameraX capture failed.")
                        }
                    },
                )
            }
        }
    }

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
        DisposableEffect(hasFrontCamera, lifecycleOwner, isGuidedEnrollment) {
            val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
            val executor = ContextCompat.getMainExecutor(context)
            val analysisExecutor = if (isGuidedEnrollment) Executors.newSingleThreadExecutor() else null
            val faceDetector = if (isGuidedEnrollment) {
                val opts = FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                    .setMinFaceSize(0.20f)
                    .build()
                FaceDetection.getClient(opts)
            } else {
                null
            }
            var provider: ProcessCameraProvider? = null
            var imageAnalysis: ImageAnalysis? = null
            var lastAnalyzedMs = 0L

            val listener = Runnable {
                runCatching {
                    provider = cameraProviderFuture.get()
                    if (provider?.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) != true) {
                        latestOnError("Front-facing camera is unavailable (rear camera fallback disabled).")
                        return@Runnable
                    }
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()

                    provider?.unbindAll()
                    if (isGuidedEnrollment && analysisExecutor != null && faceDetector != null) {
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastAnalyzedMs < 180L) {
                                imageProxy.close()
                                return@setAnalyzer
                            }
                            val inputImage = toMlKitInputImage(imageProxy)
                            if (inputImage == null) {
                                imageProxy.close()
                                return@setAnalyzer
                            }
                            lastAnalyzedMs = now
                            val rotation = imageProxy.imageInfo.rotationDegrees
                            val uprightWidth = if (rotation == 90 || rotation == 270) {
                                imageProxy.height
                            } else {
                                imageProxy.width
                            }
                            faceDetector.process(inputImage)
                                .addOnSuccessListener(executor) { faces ->
                                    val activeStep = latestActiveStep
                                    val stepPending = activeStep != null && activeStep.key !in latestCompletedKeys
                                    if (!stepPending || latestIsCapturing || latestIsProcessing) {
                                        isFaceAligned = false
                                        stableAlignedFrames = 0
                                        liveGuideStatus = if (!stepPending && activeStep != null) {
                                            "Captured • Tap shutter to re-take"
                                        } else {
                                            null
                                        }
                                        return@addOnSuccessListener
                                    }

                                    val gate = if (faces.size == 1) {
                                        val face = faces.first()
                                        FaceEnrollmentQualityGate.evaluate(
                                            facesDetected = faces.size,
                                            faceBoxWidthPx = face.boundingBox.width(),
                                            frameWidthPx = uprightWidth,
                                            yawDegrees = face.headEulerAngleY,
                                            rollDegrees = face.headEulerAngleZ,
                                            leftEyeOpenProb = face.leftEyeOpenProbability,
                                            rightEyeOpenProb = face.rightEyeOpenProbability,
                                            allowRelaxedQuality = false,
                                        )
                                    } else {
                                        FaceEnrollmentQualityGate.evaluate(
                                            facesDetected = faces.size,
                                            faceBoxWidthPx = 0,
                                            frameWidthPx = uprightWidth,
                                            yawDegrees = 0f,
                                            rollDegrees = 0f,
                                            leftEyeOpenProb = null,
                                            rightEyeOpenProb = null,
                                            allowRelaxedQuality = false,
                                        )
                                    }

                                    when (gate) {
                                        is FaceEnrollmentQualityResult.Accepted -> {
                                            val face = faces.first()
                                            val poseHint = FaceEnrollmentQualityGate.evaluateStepPose(
                                                stepKey = activeStep.key,
                                                yawDegrees = face.headEulerAngleY,
                                                pitchDegrees = face.headEulerAngleX,
                                            )
                                            if (poseHint != null) {
                                                isFaceAligned = false
                                                stableAlignedFrames = 0
                                                liveGuideStatus = poseHint
                                            } else {
                                                isFaceAligned = true
                                                val count = stableAlignedFrames + 1
                                                stableAlignedFrames = count
                                                liveGuideStatus = "Aligned! Capturing…"
                                                if (count >= 2 &&
                                                    SystemClock.elapsedRealtime() - lastAutoCaptureAtMs > 1600L
                                                ) {
                                                    lastAutoCaptureAtMs = SystemClock.elapsedRealtime()
                                                    stableAlignedFrames = 0
                                                    triggerCapture()
                                                }
                                            }
                                        }
                                        is FaceEnrollmentQualityResult.Rejected -> {
                                            isFaceAligned = false
                                            stableAlignedFrames = 0
                                            liveGuideStatus = summarizeGateHint(gate.reason, faces.size)
                                        }
                                    }
                                }
                                .addOnCompleteListener {
                                    imageProxy.close()
                                }
                        }
                        imageAnalysis = analysis
                        provider?.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_FRONT_CAMERA,
                            preview,
                            capture,
                            analysis,
                        )
                    } else {
                        provider?.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_FRONT_CAMERA,
                            preview,
                            capture,
                        )
                    }
                    imageCapture = capture
                }.onFailure { err ->
                    latestOnError(err.localizedMessage ?: "Unable to initialize front CameraX preview.")
                }
            }
            cameraProviderFuture.addListener(listener, executor)

            onDispose {
                runCatching { imageAnalysis?.clearAnalyzer() }
                runCatching { provider?.unbindAll() }
                runCatching { faceDetector?.close() }
                runCatching { analysisExecutor?.shutdown() }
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
                                val greenColor = securityColors.statusGreen
                                val primaryColor = MaterialTheme.colorScheme.primary
                                val guideColor = when {
                                    isFaceAligned -> greenColor
                                    feedbackIsError -> securityColors.alertRed
                                    activeEnrollmentStep?.key in completedStepKeys -> greenColor
                                    else -> primaryColor
                                }
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    if (enrollmentSteps.isNotEmpty()) {
                                        val ringDiameter = minOf(size.width * 0.72f, size.height * 0.76f)
                                        val ringLeft = (size.width - ringDiameter) / 2f
                                        val ringTop = (size.height - ringDiameter) / 2f
                                        val ringSize = Size(ringDiameter, ringDiameter)
                                        val segmentCount = enrollmentSteps.size
                                        val gapSweep = 10f
                                        val arcSweep = (360f / segmentCount) - gapSweep

                                        enrollmentSteps.forEachIndexed { idx, step ->
                                            val startAngle = -90f + idx * (360f / segmentCount) + gapSweep / 2f
                                            val isDone = step.key in completedStepKeys
                                            val isCurrent = step == activeEnrollmentStep
                                            val segColor = when {
                                                isDone -> greenColor
                                                isCurrent && isFaceAligned -> greenColor
                                                isCurrent -> primaryColor
                                                else -> Color.White.copy(alpha = 0.28f)
                                            }
                                            val segStroke = if (isDone || isCurrent) 5.5.dp.toPx() else 3.dp.toPx()
                                            drawArc(
                                                color = segColor,
                                                startAngle = startAngle,
                                                sweepAngle = arcSweep,
                                                useCenter = false,
                                                topLeft = Offset(ringLeft, ringTop),
                                                size = ringSize,
                                                style = Stroke(width = segStroke, cap = StrokeCap.Round),
                                            )
                                        }
                                    }

                                    val ovalW = size.width * 0.56f
                                    val ovalH = (size.height * 0.62f).coerceAtLeast(ovalW * 1.15f)
                                    val clampedH = ovalH.coerceAtMost(size.height * 0.78f)
                                    val left = (size.width - ovalW) / 2f
                                    val top = (size.height - clampedH) / 2f

                                    // Crisp inner alignment oval
                                    drawOval(
                                        color = guideColor.copy(alpha = 0.85f),
                                        topLeft = Offset(left, top),
                                        size = Size(ovalW, clampedH),
                                        style = Stroke(
                                            width = 2.5.dp.toPx(),
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f), 0f),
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
                                    val pillBg = if (isFaceAligned) {
                                        securityColors.statusGreen.copy(alpha = 0.86f)
                                    } else {
                                        Color.Black.copy(alpha = 0.66f)
                                    }
                                    val totalSteps = enrollmentSteps.size
                                    val pillText = liveGuideStatus?.let { status ->
                                        "Enrolled ${completedStepKeys.size}/$totalSteps • $status"
                                    } ?: "Enrolled ${completedStepKeys.size}/$totalSteps • Auto-capture ready"
                                    Surface(
                                        color = pillBg,
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(top = 12.dp, start = 12.dp, end = 12.dp),
                                    ) {
                                        Text(
                                            text = pillText,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isFaceAligned) FontWeight.SemiBold else FontWeight.Normal,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        )
                                    }

                                    val visibleThumbSteps = enrollmentSteps.filter {
                                        it.key in completedStepKeys && capturedThumbnails.containsKey(it.key)
                                    }
                                    if (visibleThumbSteps.isNotEmpty()) {
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.68f),
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .padding(bottom = 10.dp, start = 12.dp, end = 12.dp)
                                                .testTag("captured_enrollment_photos_strip"),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .horizontalScroll(rememberScrollState())
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                visibleThumbSteps.forEach { step ->
                                                    val bmp = capturedThumbnails[step.key]
                                                    if (bmp != null) {
                                                        Column(
                                                            horizontalAlignment = Alignment.CenterHorizontally,
                                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(48.dp)
                                                                    .clip(RoundedCornerShape(10.dp))
                                                                    .border(
                                                                        width = 1.5.dp,
                                                                        color = securityColors.statusGreen,
                                                                        shape = RoundedCornerShape(10.dp),
                                                                    ),
                                                            ) {
                                                                Image(
                                                                    bitmap = bmp,
                                                                    contentDescription = "${step.shortTitle} photo",
                                                                    contentScale = ContentScale.Crop,
                                                                    modifier = Modifier.fillMaxSize(),
                                                                )
                                                            }
                                                            Text(
                                                                text = step.shortTitle,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = Color.White,
                                                                maxLines = 1,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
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
                                onClick = { triggerCapture() },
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

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun toMlKitInputImage(imageProxy: ImageProxy): InputImage? {
    val mediaImage = imageProxy.image ?: return null
    return InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
}

private fun summarizeGateHint(reason: String, facesCount: Int): String = when {
    facesCount <= 0 -> "Position face inside oval"
    facesCount > 1 -> "Only 1 face in frame"
    reason.contains("closer", ignoreCase = true) -> "Move closer to camera"
    reason.contains("yaw", ignoreCase = true) || reason.contains("tilt", ignoreCase = true) ->
        "Keep face straighter"
    reason.contains("eyes", ignoreCase = true) -> "Keep both eyes open"
    else -> "Center face in oval"
}

private fun decodeCapturedThumbnail(filePath: String): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(filePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
    var sampleSize = 1
    while (maxSide / sampleSize > 240) {
        sampleSize *= 2
    }
    val raw = BitmapFactory.decodeFile(
        filePath,
        BitmapFactory.Options().apply { inSampleSize = sampleSize },
    ) ?: return null

    val orientation = runCatching {
        ExifInterface(filePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.setRotate(180f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
    }

    val oriented = if (!matrix.isIdentity) {
        Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also {
            if (it !== raw) raw.recycle()
        }
    } else {
        raw
    }
    oriented.asImageBitmap()
}.getOrNull()
