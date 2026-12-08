package com.padmakar.phonesehield.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.padmakar.phonesehield.core.camera.OwnerVerificationOutcome
import com.padmakar.phonesehield.ui.components.FullScreenOverlayState
import com.padmakar.phonesehield.ui.components.LocalFullScreenOverlay
import com.padmakar.phonesehield.ui.components.PhoneShieldSplashOverlay
import com.padmakar.phonesehield.ui.components.PhoneShieldWalkthroughOverlay
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.padmakar.phonesehield.core.security.BiometricLockHelper
import com.padmakar.phonesehield.ui.components.PhoneShieldTopBar
import com.padmakar.phonesehield.ui.screens.dashboard.DashboardScreen
import com.padmakar.phonesehield.ui.screens.edr.EdrConsoleScreen
import com.padmakar.phonesehield.ui.screens.gallery.IntruderGalleryScreen
import com.padmakar.phonesehield.ui.screens.history.ActivityHistoryScreen
import com.padmakar.phonesehield.ui.screens.manual.UserManualScreen
import com.padmakar.phonesehield.ui.screens.permissions.PermissionAuditScreen
import com.padmakar.phonesehield.ui.screens.reports.ReportsScreen
import com.padmakar.phonesehield.ui.screens.screentime.ScreenTimeDetailScreen
import com.padmakar.phonesehield.ui.screens.settings.SettingsScreen
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import com.padmakar.phonesehield.ui.theme.NavyAbyss
import com.padmakar.phonesehield.ui.theme.PhoneShieldTheme

@Composable
fun PhoneShieldAppRoot(
    mainViewModel: MainViewModel = hiltViewModel(),
) {
    val shellState by mainViewModel.shellState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var showSplash by rememberSaveable { mutableStateOf(true) }
    var showWalkthroughReplay by rememberSaveable { mutableStateOf(false) }
    var firstLaunchCompletedLocally by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                mainViewModel.onAppBackgroundedIfLocked()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    PhoneShieldTheme(
        themeMode = shellState.preferences.themeMode,
        highContrastAlerts = shellState.preferences.highContrastAlerts,
    ) {
        val ownerFaceLocked = !shellState.isOwnerFaceUnlocked && shellState.preferences.ownerFaceTemplates.isNotEmpty()
        val biometricLocked = !ownerFaceLocked && !shellState.isBiometricUnlocked && shellState.preferences.biometricLockEnabled
        val hasCompletedFirstLaunch = shellState.preferences.hasCompletedWalkthrough || firstLaunchCompletedLocally
        val showFirstLaunchWalkthrough = shellState.isPreferencesLoaded &&
            !ownerFaceLocked &&
            !biometricLocked &&
            !hasCompletedFirstLaunch

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                !shellState.isPreferencesLoaded -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(NavyAbyss),
                    )
                }

                ownerFaceLocked -> {
                    if (!showSplash) {
                        OwnerFaceAppLockScreen(
                            createCaptureFile = mainViewModel::createAppLockCaptureFile,
                            onVerifyCapturedFile = mainViewModel::verifyOwnerFaceForAppUnlock,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(NavyAbyss),
                        )
                    }
                }

                biometricLocked -> {
                    if (!showSplash) {
                        BiometricLockGateScreen(
                            onUnlocked = mainViewModel::onBiometricAuthenticated,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(NavyAbyss),
                        )
                    }
                }

                else -> {
                    // Only compose Dashboard once first-launch walkthrough is completed,
                    // preventing any Dashboard flash between Splash and Intro screen.
                    if (hasCompletedFirstLaunch) {
                        PhoneShieldScaffold(
                            shellState = shellState,
                            onReplayWalkthrough = { showWalkthroughReplay = true },
                            onStopAlarm = mainViewModel::stopActiveAlarm,
                        )
                    }

                    if (showFirstLaunchWalkthrough) {
                        PhoneShieldWalkthroughOverlay(
                            onComplete = {
                                firstLaunchCompletedLocally = true
                                showWalkthroughReplay = false
                                mainViewModel.setWalkthroughCompleted(true)
                            },
                        )
                    } else {
                        AnimatedVisibility(
                            visible = showWalkthroughReplay && !showSplash,
                            enter = fadeIn(animationSpec = tween(durationMillis = 280)),
                            exit = fadeOut(animationSpec = tween(durationMillis = 220)),
                        ) {
                            PhoneShieldWalkthroughOverlay(
                                onComplete = {
                                    showWalkthroughReplay = false
                                    mainViewModel.setWalkthroughCompleted(true)
                                },
                            )
                        }
                    }
                }
            }

            if (showSplash) {
                PhoneShieldSplashOverlay(
                    onFinished = { showSplash = false },
                    isReadyToDismiss = shellState.isPreferencesLoaded,
                )
            }
        }
    }
}

@Composable
private fun BiometricLockGateScreen(
    onUnlocked: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(activity) {
        if (activity != null) {
            BiometricLockHelper.authenticate(
                activity = activity,
                onSuccess = onUnlocked,
                onError = { errorText = it },
            )
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("biometric_lock_screen"),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Fingerprint,
                    contentDescription = "Biometric unlock",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp),
                )
                Text(
                    text = "PhoneShield Locked",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "Authenticate with biometrics or your device credential to access security logs and the intruder vault.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                errorText?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }
                Button(
                    onClick = {
                        if (activity != null) {
                            errorText = null
                            BiometricLockHelper.authenticate(
                                activity = activity,
                                onSuccess = onUnlocked,
                                onError = { errorText = it },
                            )
                        } else {
                            errorText = "BiometricPrompt requires a FragmentActivity host."
                        }
                    },
                    modifier = Modifier.testTag("biometric_unlock_button"),
                ) {
                    Text("Unlock PhoneShield")
                }
            }
        }
    }
}

@Composable
private fun OwnerFaceAppLockScreen(
    createCaptureFile: () -> java.io.File,
    onVerifyCapturedFile: (String, (OwnerVerificationOutcome) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val securityColors = LocalSecurityColors.current
    val hasCameraPermission = remember {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    var isVerifying by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Look at the front camera to unlock PhoneShield") }
    var statusIsError by remember { mutableStateOf(false) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var lastAttemptMs by remember { mutableLongStateOf(0L) }
    var strangerAttempts by remember { mutableIntStateOf(0) }
    var showStrangerPopup by remember { mutableStateOf(false) }

    val latestIsVerifying by rememberUpdatedState(isVerifying)
    val latestShowStrangerPopup by rememberUpdatedState(showStrangerPopup)
    val latestOnVerify by rememberUpdatedState(onVerifyCapturedFile)
    val latestCreateFile by rememberUpdatedState(createCaptureFile)

    val triggerVerification = remember(context) {
        {
            val capture = imageCapture
            if (capture != null && !latestIsVerifying && !latestShowStrangerPopup) {
                isVerifying = true
                statusIsError = false
                statusText = "Verifying Owner Face…"
                val outFile = latestCreateFile()
                val options = ImageCapture.OutputFileOptions.Builder(outFile).build()
                capture.takePicture(
                    options,
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            latestOnVerify(outFile.absolutePath) { outcome ->
                                isVerifying = false
                                when (outcome) {
                                    is OwnerVerificationOutcome.OwnerMatched -> {
                                        strangerAttempts = 0
                                        showStrangerPopup = false
                                        statusIsError = false
                                        statusText = "Owner Verified!"
                                    }
                                    is OwnerVerificationOutcome.StrangerDetected -> {
                                        val nextCount = strangerAttempts + 1
                                        strangerAttempts = nextCount
                                        statusIsError = true
                                        statusText = "Access Denied: Stranger Detected ($nextCount/3)"
                                        if (nextCount >= 3) {
                                            showStrangerPopup = true
                                        }
                                    }
                                    is OwnerVerificationOutcome.CameraObstructed -> {
                                        statusIsError = true
                                        statusText = "Camera covered or blocked. Uncover lens to unlock."
                                    }
                                    OwnerVerificationOutcome.NoClearFaceDetected -> {
                                        statusIsError = false
                                        statusText = "Center your face in clear light and tap Verify"
                                    }
                                    OwnerVerificationOutcome.NoProfileEnrolled -> Unit
                                }
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            isVerifying = false
                            outFile.delete()
                            statusIsError = true
                            statusText = exception.localizedMessage ?: "Front camera capture failed."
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

    if (hasCameraPermission) {
        DisposableEffect(lifecycleOwner) {
            val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
            val executor = ContextCompat.getMainExecutor(context)
            val analysisExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
            val detector = FaceDetection.getClient(
                FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setMinFaceSize(0.18f)
                    .build()
            )
            var provider: ProcessCameraProvider? = null
            var analysisUseCase: ImageAnalysis? = null
            var lastAnalyzedMs = 0L

            val listener = Runnable {
                runCatching {
                    provider = cameraProviderFuture.get()
                    if (provider?.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) != true) {
                        statusIsError = true
                        statusText = "Front camera unavailable."
                        return@Runnable
                    }
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastAnalyzedMs < 280L ||
                            latestIsVerifying ||
                            latestShowStrangerPopup ||
                            now - lastAttemptMs < 2400L
                        ) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val inputImage = toAppLockInputImage(imageProxy)
                        if (inputImage == null) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        lastAnalyzedMs = now
                        detector.process(inputImage)
                            .addOnSuccessListener(executor) { faces ->
                                if (faces.isNotEmpty() && !latestIsVerifying &&
                                    SystemClock.elapsedRealtime() - lastAttemptMs >= 2400L
                                ) {
                                    lastAttemptMs = SystemClock.elapsedRealtime()
                                    triggerVerification()
                                }
                            }
                            .addOnCompleteListener {
                                imageProxy.close()
                            }
                    }
                    analysisUseCase = analysis
                    provider?.unbindAll()
                    provider?.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        preview,
                        capture,
                        analysis,
                    )
                    imageCapture = capture
                }.onFailure { err ->
                    statusIsError = true
                    statusText = err.localizedMessage ?: "Unable to start Owner Face camera."
                }
            }
            cameraProviderFuture.addListener(listener, executor)

            onDispose {
                runCatching { analysisUseCase?.clearAnalyzer() }
                runCatching { provider?.unbindAll() }
                runCatching { detector.close() }
                runCatching { analysisExecutor.shutdown() }
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("owner_face_app_lock_screen"),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Face,
                    contentDescription = "Owner Face Lock",
                    tint = if (statusIsError) securityColors.alertRed else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(40.dp),
                )
                Text(
                    text = "Owner Face Required",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                if (hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .size(220.dp)
                            .clip(CircleShape)
                            .background(NavyAbyss),
                    ) {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Text(
                    text = if (hasCameraPermission) {
                        statusText
                    } else {
                        "Camera permission is required to verify the enrolled Owner Face."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (statusIsError) securityColors.alertRed else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (hasCameraPermission) {
                    Button(
                        enabled = !isVerifying && imageCapture != null,
                        onClick = {
                            lastAttemptMs = SystemClock.elapsedRealtime()
                            triggerVerification()
                        },
                        modifier = Modifier.testTag("owner_face_app_unlock_button"),
                    ) {
                        Text(if (isVerifying) "Verifying…" else "Verify Owner Face")
                    }
                }
            }
        }
    }

    if (showStrangerPopup) {
        AlertDialog(
            onDismissRequest = { showStrangerPopup = false },
            title = { Text("Stranger Detected") },
            text = {
                Text("3 unauthorized attempts detected on the Owner Face Gate. Access is restricted to the registered Owner.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        strangerAttempts = 0
                        showStrangerPopup = false
                        lastAttemptMs = SystemClock.elapsedRealtime()
                    },
                ) {
                    Text("OK")
                }
            },
        )
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun toAppLockInputImage(imageProxy: ImageProxy): InputImage? {
    val mediaImage = imageProxy.image ?: return null
    return InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
}

@Composable
fun PhoneShieldScaffold(
    shellState: AppShellState,
    navController: NavHostController = rememberNavController(),
    onReplayWalkthrough: () -> Unit = {},
    onStopAlarm: () -> Unit = {},
    dashboardContent: @Composable (
        onNavigateToHistory: () -> Unit,
        onNavigateToGallery: () -> Unit,
        onNavigateToReports: () -> Unit,
    ) -> Unit = { onHistory, onGallery, onReports ->
        DashboardScreen(
            onNavigateToHistory = onHistory,
            onNavigateToGallery = onGallery,
            onNavigateToReports = onReports,
            onNavigateToEdr = {
                navController.navigate(PhoneShieldRoute.EdrCenter) {
                    launchSingleTop = true
                }
            },
            onNavigateToScreenTime = {
                navController.navigate(PhoneShieldRoute.ScreenTimeDetail) {
                    launchSingleTop = true
                }
            },
            onNavigateToPermissionAudit = {
                navController.navigate(PhoneShieldRoute.PermissionAudit) {
                    launchSingleTop = true
                }
            },
        )
    },
    historyContent: @Composable () -> Unit = { ActivityHistoryScreen() },
    galleryContent: @Composable () -> Unit = { IntruderGalleryScreen() },
    reportsContent: @Composable () -> Unit = {
        ReportsScreen(
            onNavigateToScreenTime = {
                navController.navigate(PhoneShieldRoute.ScreenTimeDetail) {
                    launchSingleTop = true
                }
            },
        )
    },
    settingsContent: @Composable () -> Unit = {
        SettingsScreen(
            onOpenUserManual = {
                navController.navigate(PhoneShieldRoute.UserManual) {
                    launchSingleTop = true
                }
            },
            onReplayWalkthrough = onReplayWalkthrough,
        )
    },
    edrContent: @Composable () -> Unit = {
        EdrConsoleScreen(
            onOpenPermissionAudit = {
                navController.navigate(PhoneShieldRoute.PermissionAudit) {
                    launchSingleTop = true
                }
            },
        )
    },
    manualContent: @Composable () -> Unit = {
        UserManualScreen(
            onOpenSettings = {
                navController.navigate(PhoneShieldRoute.Settings) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            onOpenEdr = {
                navController.navigate(PhoneShieldRoute.EdrCenter) {
                    launchSingleTop = true
                }
            },
            onReplayWalkthrough = onReplayWalkthrough,
        )
    },
    screenTimeContent: @Composable () -> Unit = { ScreenTimeDetailScreen() },
    permissionAuditContent: @Composable () -> Unit = { PermissionAuditScreen() },
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isEdrDestination = currentDestination?.hasRoute(PhoneShieldRoute.EdrCenter::class) == true
    val isManualDestination = currentDestination?.hasRoute(PhoneShieldRoute.UserManual::class) == true
    val isScreenTimeDestination = currentDestination?.hasRoute(PhoneShieldRoute.ScreenTimeDetail::class) == true
    val isPermissionAuditDestination = currentDestination?.hasRoute(PhoneShieldRoute.PermissionAudit::class) == true
    val isSubscreen = isEdrDestination || isManualDestination || isScreenTimeDestination || isPermissionAuditDestination
    val activeTopLevel = TopLevelDestination.entries.firstOrNull { dest ->
        currentDestination?.hasRoute(dest.route::class) == true
    } ?: TopLevelDestination.HOME

    val securityColors = LocalSecurityColors.current
    val hasAlert = shellState.summary.hasSuspiciousActivity

    val navigateToTab: (PhoneShieldRoute) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val overlayState = remember { FullScreenOverlayState() }

    CompositionLocalProvider(LocalFullScreenOverlay provides overlayState) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    PhoneShieldTopBar(
                        title = when {
                            isEdrDestination -> "EDR Console"
                            isManualDestination -> "User Manual"
                            isScreenTimeDestination -> "Screen Time Log"
                            isPermissionAuditDestination -> "Permission Audit"
                            activeTopLevel == TopLevelDestination.HOME -> stringResource(R.string.app_name)
                            else -> stringResource(activeTopLevel.labelRes)
                        },
                        subtitle = when {
                            isEdrDestination -> stringResource(R.string.subtitle_edr)
                            isManualDestination -> stringResource(R.string.subtitle_user_manual)
                            isScreenTimeDestination -> stringResource(R.string.subtitle_screen_time)
                            isPermissionAuditDestination -> stringResource(R.string.subtitle_permission_audit)
                            else -> stringResource(activeTopLevel.subtitleRes)
                        },
                        hasAlert = hasAlert,
                        onNavigateBack = if (isSubscreen) {
                            { navController.popBackStack() }
                        } else {
                            null
                        },
                        onOpenManual = if (!isSubscreen) {
                            {
                                navController.navigate(PhoneShieldRoute.UserManual) {
                                    launchSingleTop = true
                                }
                            }
                        } else {
                            null
                        },
                    )
                    AnimatedVisibility(
                        visible = shellState.isAlarmActive,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        GlobalActiveAlarmBanner(
                            reason = shellState.alarmReason,
                            onStopAlarm = onStopAlarm,
                        )
                    }
                }
            },
            bottomBar = {
                if (!useNavigationRail) {
                    ColumnWrapperForBottomBar(
                        borderColor = securityColors.cardBorder,
                    ) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            windowInsets = NavigationBarDefaults.windowInsets.union(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                            ),
                            modifier = Modifier.testTag("bottom_navigation_bar"),
                        ) {
                            TopLevelDestination.entries.forEach { destination ->
                                val selected = activeTopLevel == destination
                                val badgeCount = when (destination) {
                                    TopLevelDestination.HISTORY -> shellState.summary.unacknowledgedSuspiciousCount
                                    TopLevelDestination.GALLERY -> shellState.summary.unreviewedPhotoCount
                                    else -> 0
                                }
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(destination.route) },
                                    icon = {
                                        DestinationIconWithBadge(
                                            destination = destination,
                                            selected = selected,
                                            badgeCount = badgeCount,
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(destination.labelRes),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    modifier = Modifier.testTag(destination.testTag),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom)
                            )
                            .testTag("navigation_rail"),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TopLevelDestination.entries.forEach { destination ->
                                val selected = activeTopLevel == destination
                                val badgeCount = when (destination) {
                                    TopLevelDestination.HISTORY -> shellState.summary.unacknowledgedSuspiciousCount
                                    TopLevelDestination.GALLERY -> shellState.summary.unreviewedPhotoCount
                                    else -> 0
                                }
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(destination.route) },
                                    icon = {
                                        DestinationIconWithBadge(
                                            destination = destination,
                                            selected = selected,
                                            badgeCount = badgeCount,
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(destination.labelRes),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    ),
                                    modifier = Modifier.testTag(destination.testTag),
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .let { mod ->
                            if (useNavigationRail) {
                                mod.windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Bottom)
                                )
                            } else {
                                mod.windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                                )
                            }
                        }
                        .imePadding(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = PhoneShieldRoute.HomeDashboard,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 1120.dp),
                    ) {
                        composable<PhoneShieldRoute.HomeDashboard> {
                            dashboardContent(
                                { navigateToTab(PhoneShieldRoute.ActivityHistory) },
                                { navigateToTab(PhoneShieldRoute.IntruderGallery) },
                                { navigateToTab(PhoneShieldRoute.Reports) },
                            )
                        }
                        composable<PhoneShieldRoute.ActivityHistory> {
                            historyContent()
                        }
                        composable<PhoneShieldRoute.IntruderGallery> {
                            galleryContent()
                        }
                        composable<PhoneShieldRoute.Reports> {
                            reportsContent()
                        }
                        composable<PhoneShieldRoute.Settings> {
                            settingsContent()
                        }
                        composable<PhoneShieldRoute.EdrCenter> {
                            edrContent()
                        }
                        composable<PhoneShieldRoute.UserManual> {
                            manualContent()
                        }
                        composable<PhoneShieldRoute.ScreenTimeDetail> {
                            screenTimeContent()
                        }
                        composable<PhoneShieldRoute.PermissionAudit> {
                            permissionAuditContent()
                        }
                    }
                }
            }
        }

            overlayState.content?.let { overlayContent ->
                Box(modifier = Modifier.fillMaxSize()) {
                    overlayContent()
                }
            }
        }
    }
}

@Composable
private fun ColumnWrapperForBottomBar(
    borderColor: androidx.compose.ui.graphics.Color,
    content: @Composable () -> Unit,
) {
    Column {
        HorizontalDivider(color = borderColor, thickness = 1.dp)
        content()
    }
}

@Composable
private fun GlobalActiveAlarmBanner(
    reason: String?,
    onStopAlarm: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    Surface(
        color = securityColors.alertRedContainer,
        border = BorderStroke(1.dp, securityColors.alertRed.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("global_active_alarm_banner"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.NotificationsActive,
                contentDescription = "Intruder alarm ringing",
                tint = securityColors.alertRed,
                modifier = Modifier.size(24.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Intruder Alarm Ringing",
                    style = MaterialTheme.typography.labelLarge,
                    color = securityColors.alertRed,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = reason?.takeIf { it.isNotBlank() } ?: "Stranger unlock siren active",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onStopAlarm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = securityColors.alertRed,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("global_stop_alarm_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.StopCircle,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(18.dp),
                )
                Text(
                    text = "Stop Alarm",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun DestinationIconWithBadge(
    destination: TopLevelDestination,
    selected: Boolean,
    badgeCount: Int,
) {
    val securityColors = LocalSecurityColors.current
    val iconVector = if (selected) destination.selectedIcon else destination.unselectedIcon
    val label = stringResource(destination.labelRes)

    if (badgeCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = securityColors.alertRed,
                    contentColor = MaterialTheme.colorScheme.onError,
                ) {
                    Text(badgeCount.coerceAtMost(99).toString())
                }
            }
        ) {
            Icon(imageVector = iconVector, contentDescription = label)
        }
    } else {
        Icon(imageVector = iconVector, contentDescription = label)
    }
}
