package com.padmakar.phonesehield.ui.screens.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CameraFront
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import java.io.File
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.MultiFacePolicy
import com.padmakar.phonesehield.core.camera.OwnerEnrollmentStep
import com.padmakar.phonesehield.core.security.BiometricLockHelper
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.domain.model.CameraMonitoringAvailability
import com.padmakar.phonesehield.domain.model.ThemeMode
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.ConfirmClearDialog
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.screens.gallery.CameraXCaptureDialog
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import kotlin.math.roundToInt

private enum class ClearActionType(val label: String) {
    HISTORY("Delete all logged security events from the local Room database?"),
    PHOTOS("Delete all stored intruder photos from app-private storage? Linked unlock events will be marked as deleted."),
    ALL_DATA("Delete ALL PhoneShield activity events, intruder photos, reports, usage records, and reset preferences?"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onOpenUserManual: () -> Unit = {},
    onReplayWalkthrough: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val permissionHelper = remember(context) { PermissionStatusChecker(context) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = uiState.preferences
    val perms = uiState.permissions
    val securityColors = LocalSecurityColors.current
    val fontScale = LocalDensity.current.fontScale

    var pendingClear by remember { mutableStateOf<ClearActionType?>(null) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showDeviceAdminInfoDialog by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshPermissions()
        onPauseOrDispose { }
    }

    var pendingOwnerEnrollAfterCamPerm by remember { mutableStateOf(false) }
    var pendingOwnerTestAfterCamPerm by remember { mutableStateOf(false) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refreshPermissions()
        when {
            granted && pendingOwnerEnrollAfterCamPerm -> {
                pendingOwnerEnrollAfterCamPerm = false
                viewModel.openOwnerFaceEnrollment()
            }
            granted && pendingOwnerTestAfterCamPerm -> {
                pendingOwnerTestAfterCamPerm = false
                viewModel.openOwnerFaceTest()
            }
            else -> {
                pendingOwnerEnrollAfterCamPerm = false
                pendingOwnerTestAfterCamPerm = false
            }
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { viewModel.refreshPermissions() }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { viewModel.refreshPermissions() }

    var viewingOwnerTemplate by remember { mutableStateOf<OwnerFaceTemplate?>(null) }

    viewingOwnerTemplate?.let { selectedTemplate ->
        val photoFile = selectedTemplate.previewPhotoPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
        AlertDialog(
            onDismissRequest = { viewingOwnerTemplate = null },
            title = { Text(selectedTemplate.label) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (photoFile != null) {
                        AsyncImage(
                            model = photoFile,
                            contentDescription = "${selectedTemplate.label} photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 180.dp, max = 320.dp)
                                .clip(MaterialTheme.shapes.medium),
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 140.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Face,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(56.dp),
                            )
                        }
                    }
                    val meta = selectedTemplate.qualityMetadata
                    if (meta != null && meta.faceWidthRatio > 0f) {
                        Text(
                            text = "Face width: ${(meta.faceWidthRatio * 100f).roundToInt()}% • Yaw: ${meta.yawDegrees.roundToInt()}° • Roll: ${meta.rollDegrees.roundToInt()}°",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewingOwnerTemplate = null }) {
                    Text("Close")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        viewModel.removeOwnerFaceTemplate(selectedTemplate.id)
                        viewingOwnerTemplate = null
                    },
                ) {
                    Text("Remove", color = securityColors.alertRed)
                }
            },
        )
    }

    if (uiState.showOwnerEnrollCamera) {
        val completedStepKeys = remember(prefs.ownerFaceTemplates) {
            prefs.ownerFaceTemplates
                .mapNotNull { it.qualityMetadata?.angleStepKey }
                .filter { it.isNotBlank() }
                .toSet()
        }
        CameraXCaptureDialog(
            hasFrontCamera = perms.hasFrontCamera,
            createOutputFile = viewModel::createTempOwnerEnrollFile,
            onCaptured = viewModel::onOwnerFaceCaptured,
            onError = viewModel::onOwnerEnrollError,
            onDismiss = viewModel::closeOwnerFaceEnrollment,
            badgeLabel = "Guided Owner Face Enrollment (${OwnerEnrollmentStep.entries.size} Angles)",
            instructionText = "Center your face inside the oval with both eyes open.",
            shutterLabel = "Enroll Angle",
            isProcessing = uiState.isProcessingEnrollment,
            showFaceGuideOverlay = true,
            enrollmentSteps = OwnerEnrollmentStep.entries,
            activeEnrollmentStep = uiState.activeEnrollmentStep,
            completedStepKeys = completedStepKeys,
            onSelectEnrollmentStep = viewModel::selectEnrollmentStep,
            feedbackBannerText = uiState.enrollmentFeedback,
            feedbackIsError = uiState.enrollmentFeedbackIsError,
            doneButtonLabel = "Done (${prefs.ownerFaceTemplates.size}/${OwnerEnrollmentStep.entries.size})",
            onDone = viewModel::closeOwnerFaceEnrollment,
        )
    }

    if (uiState.showOwnerTestCamera) {
        CameraXCaptureDialog(
            hasFrontCamera = perms.hasFrontCamera,
            createOutputFile = viewModel::createTempOwnerEnrollFile,
            onCaptured = viewModel::onOwnerFaceTestCaptured,
            onError = viewModel::onOwnerTestError,
            onDismiss = viewModel::closeOwnerFaceTest,
            badgeLabel = "ML Face Accuracy Test",
            instructionText = "Look at the front camera to check live ML similarity % against your ${prefs.ownerMatchThresholdPercent}% Owner Match threshold. The test frame is deleted immediately.",
            shutterLabel = "Run ML Match Test",
        )
    }

    pendingClear?.let { actionType ->
        ConfirmClearDialog(
            title = stringResource(R.string.settings_confirm_title),
            message = actionType.label,
            onConfirm = {
                when (actionType) {
                    ClearActionType.HISTORY -> viewModel.clearActivityHistory()
                    ClearActionType.PHOTOS -> viewModel.deleteAllStoredPhotos()
                    ClearActionType.ALL_DATA -> viewModel.deleteAllApplicationData()
                }
                pendingClear = null
            },
            onDismiss = { pendingClear = null },
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("PhoneShield Privacy Policy") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "• Local-Only Storage: Security events, usage intervals, and intruder photos remain strictly in app-private storage on this device.\n" +
                            "• Front-Camera Only Policy: Unlock capture uses only the front-facing camera when explicitly enabled and never silently falls back to the rear camera.\n" +
                            "• Android OS Transparency: No Accessibility services, hidden activities, or screen overlays are used to bypass OS background camera rules.\n" +
                            "• No Cloud Uploads: PhoneShield performs no hidden network uploads, analytics tracking, or cloud backups.\n" +
                            "• No Credential Access: PhoneShield never reads, stores, or accesses your PIN, password, or lock pattern.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Close") }
            },
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About PhoneShield") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "PhoneShield v${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE})\n" +
                            "Package: ${BuildConfig.APPLICATION_ID}\n" +
                            "Min SDK: 26 • Target SDK: 36\n\n" +
                            "Built with Kotlin, Jetpack Compose, Material 3, Clean Architecture, Hilt, Room, DataStore, WorkManager, CameraX, UsageStatsManager, DeviceAdminReceiver, and BiometricPrompt.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) { Text("OK") }
            },
        )
    }

    if (showDeviceAdminInfoDialog) {
        AlertDialog(
            onDismissRequest = { showDeviceAdminInfoDialog = false },
            title = { Text("Device Admin API Limitations") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "PhoneShield requests only the minimal watch-login Device Admin policy to receive supported failed password callbacks.\n\n" +
                            "Important Android Limitations:\n" +
                            "• PhoneShield never accesses your actual PIN, password, or pattern.\n" +
                            "• On Android 10+ and certain OEM ROMs, failed unlock callbacks may be restricted for standard Device Admin apps unless running in supported profile/device contexts.\n" +
                            "• Uninstalling the app requires deactivating Device Admin first.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showDeviceAdminInfoDialog = false }) { Text("Understood") }
            },
        )
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPad = if (maxWidth >= 600.dp) 24.dp else 16.dp
        val isTwoColSettings = maxWidth >= 840.dp
        val useWrappedThemeChips = maxWidth < 360.dp || fontScale >= 1.3f

        val monitoringCard: @Composable (Modifier) -> Unit = { cardMod ->
            SettingsSectionCard(
                title = "Monitoring & Protection",
                icon = Icons.Filled.Security,
                modifier = cardMod,
            ) {
                SettingsSwitchRow(
                    title = "Enable Device Event Monitoring",
                    subtitle = if (uiState.isServiceRunning) "Foreground service active" else "Service stopped",
                    checked = uiState.isServiceRunning,
                    onCheckedChange = viewModel::setMonitoringEnabled,
                    testTag = "switch_monitoring_enabled",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Intruder Photo Capture Consent",
                    subtitle = "Allows foreground CameraX capture into app-private storage",
                    checked = prefs.intruderCaptureConsent,
                    onCheckedChange = viewModel::setIntruderCaptureConsent,
                    testTag = "switch_intruder_consent",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Unlock Photo Monitoring",
                    subtitle = "Attempts front-camera capture on ACTION_USER_PRESENT via foreground service when Android permits. Unavailable captures are logged honestly.",
                    checked = prefs.unlockPhotoMonitoringEnabled,
                    onCheckedChange = viewModel::setUnlockPhotoMonitoringEnabled,
                    testTag = "switch_unlock_photo_monitoring",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Ignore Owner Unlocks (Alert Only on Stranger)",
                    subtitle = "Suppresses alerts and vault photos when your face matches or on clean 0-failed-attempt unlocks.",
                    checked = prefs.ignoreOwnerUnlocksEnabled,
                    onCheckedChange = viewModel::setIgnoreOwnerUnlocksEnabled,
                    testTag = "switch_ignore_owner_unlocks",
                )

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, securityColors.cardBorder),
                    modifier = Modifier.testTag("owner_face_profile_card"),
                ) {
                    val enrolledCount = prefs.ownerFaceTemplates.size
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                    imageVector = Icons.Filled.Face,
                                    contentDescription = "Owner Face Profile",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Owner Face Profile",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            StatusBadge(
                                label = if (enrolledCount > 0) "$enrolledCount/5 Enrolled" else "Not Enrolled",
                                tone = if (enrolledCount > 0) BadgeTone.SUCCESS else BadgeTone.STANDBY,
                                showDot = false,
                                testTag = "owner_face_status_badge",
                            )
                        }
                        Text(
                            text = if (enrolledCount > 0) {
                                "On-device ML Kit aligns eye centers, applies CLAHE lighting normalization + 24×24 HOG & geometry features locally. Unlocks below ${prefs.ownerMatchThresholdPercent}% similarity across a 3-frame burst alert as Stranger."
                            } else {
                                "Enroll 3–5 guided angles (front, left/right, different lighting) with eyes open and face ≥25% frame width so unlocks match you reliably across lighting and angles."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (prefs.ownerFaceTemplates.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.testTag("owner_face_templates_list"),
                            ) {
                                prefs.ownerFaceTemplates.forEach { template ->
                                    val meta = template.qualityMetadata
                                    val detailSuffix = if (meta != null && meta.faceWidthRatio > 0f) {
                                        " • ${(meta.faceWidthRatio * 100f).roundToInt()}%W • ${meta.yawDegrees.roundToInt()}°"
                                    } else {
                                        ""
                                    }
                                    val photoFile = template.previewPhotoPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, securityColors.cardBorder),
                                        modifier = Modifier
                                            .clip(MaterialTheme.shapes.small)
                                            .clickable { viewingOwnerTemplate = template }
                                            .testTag("owner_template_chip_${template.id}"),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.padding(start = 6.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                                        ) {
                                            if (photoFile != null) {
                                                AsyncImage(
                                                    model = photoFile,
                                                    contentDescription = "${template.label} thumbnail",
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .clip(MaterialTheme.shapes.extraSmall),
                                                )
                                            } else {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .clip(MaterialTheme.shapes.extraSmall)
                                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Face,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(22.dp),
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${template.label}$detailSuffix",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            androidx.compose.material3.IconButton(
                                                onClick = { viewModel.removeOwnerFaceTemplate(template.id) },
                                                modifier = Modifier
                                                    .padding(0.dp)
                                                    .testTag("remove_owner_template_${template.id}"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.DeleteOutline,
                                                    contentDescription = "Remove ${template.label}",
                                                    tint = securityColors.alertRed,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = securityColors.cardBorder)

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = "ML Accuracy Threshold: ${prefs.ownerMatchThresholdPercent}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("owner_accuracy_threshold_label"),
                                )
                                Text(
                                    text = when {
                                        prefs.ownerMatchThresholdPercent <= 58 -> "Relaxed"
                                        prefs.ownerMatchThresholdPercent <= 70 -> "Balanced"
                                        prefs.ownerMatchThresholdPercent <= 80 -> "Strict"
                                        else -> "High Security"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }

                            Slider(
                                value = prefs.ownerMatchThresholdPercent.toFloat(),
                                onValueChange = { value ->
                                    viewModel.setOwnerMatchThresholdPercent(value.roundToInt())
                                },
                                valueRange = FaceSignatureMatcher.MIN_MATCH_THRESHOLD_PERCENT.toFloat()..
                                    FaceSignatureMatcher.MAX_MATCH_THRESHOLD_PERCENT.toFloat(),
                                steps = 7,
                                modifier = Modifier.testTag("owner_accuracy_threshold_slider"),
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(
                                    55 to "55% Relaxed",
                                    65 to "65% Balanced",
                                    75 to "75% Strict",
                                    85 to "85% High",
                                ).forEach { (preset, label) ->
                                    FilterChip(
                                        selected = prefs.ownerMatchThresholdPercent == preset,
                                        onClick = { viewModel.setOwnerMatchThresholdPercent(preset) },
                                        label = { Text(label) },
                                        modifier = Modifier.testTag("owner_accuracy_preset_$preset"),
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = securityColors.cardBorder)

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Multi-Face Unlock Policy",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("multi_face_policy_title"),
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                MultiFacePolicy.entries.forEach { policy ->
                                    FilterChip(
                                        selected = prefs.multiFacePolicy == policy,
                                        onClick = { viewModel.setMultiFacePolicy(policy) },
                                        label = { Text(policy.label) },
                                        modifier = Modifier.testTag("multi_face_policy_${policy.name}"),
                                    )
                                }
                            }
                            Text(
                                text = prefs.multiFacePolicy.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("multi_face_policy_description"),
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                enabled = perms.hasFrontCamera,
                                onClick = {
                                    val launchEnrollment = {
                                        if (!perms.hasCameraPermission) {
                                            pendingOwnerEnrollAfterCamPerm = true
                                            cameraLauncher.launch(Manifest.permission.CAMERA)
                                        } else {
                                            viewModel.openOwnerFaceEnrollment()
                                        }
                                    }
                                    val activity = context as? FragmentActivity
                                    if (perms.isBiometricAvailable && activity != null) {
                                        BiometricLockHelper.authenticate(
                                            activity = activity,
                                            title = "Verify Device Owner",
                                            subtitle = "Confirm your fingerprint or device PIN before enrolling an Owner Face angle",
                                            onSuccess = launchEnrollment,
                                            onError = { err -> viewModel.showFeedback(err) },
                                        )
                                    } else {
                                        launchEnrollment()
                                    }
                                },
                                modifier = Modifier.testTag("enroll_owner_face_button"),
                            ) {
                                Text(if (enrolledCount > 0) "Add Face Angle" else "Enroll Owner Face")
                            }

                            if (enrolledCount > 0 && perms.hasFrontCamera) {
                                OutlinedButton(
                                    onClick = {
                                        if (!perms.hasCameraPermission) {
                                            pendingOwnerTestAfterCamPerm = true
                                            cameraLauncher.launch(Manifest.permission.CAMERA)
                                        } else {
                                            viewModel.openOwnerFaceTest()
                                        }
                                    },
                                    modifier = Modifier.testTag("test_owner_face_button"),
                                ) {
                                    Text("Test Match")
                                }
                            }

                            if (enrolledCount > 0) {
                                OutlinedButton(
                                    onClick = {
                                        val activity = context as? FragmentActivity
                                        if (perms.isBiometricAvailable && activity != null) {
                                            BiometricLockHelper.authenticate(
                                                activity = activity,
                                                title = "Verify Device Owner",
                                                subtitle = "Confirm your identity before clearing the Owner Face profile",
                                                onSuccess = { viewModel.clearOwnerFaceProfile() },
                                                onError = { err -> viewModel.showFeedback(err) },
                                            )
                                        } else {
                                            viewModel.clearOwnerFaceProfile()
                                        }
                                    },
                                    modifier = Modifier.testTag("clear_owner_face_button"),
                                ) {
                                    Text("Clear Profile")
                                }
                            }
                        }
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, securityColors.cardBorder),
                    modifier = Modifier.testTag("unlock_camera_policy_card"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                    imageVector = Icons.Filled.CameraFront,
                                    contentDescription = "Front camera policy",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Camera Lens Policy",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            StatusBadge(
                                label = "Front Camera Only",
                                tone = BadgeTone.INFO,
                                showDot = false,
                                testTag = "front_camera_only_indicator",
                            )
                        }
                        Text(
                            text = "Rear camera fallback is permanently disabled. If the front camera is unavailable or blocked by Android OS, PhoneShield logs PHOTO_UNAVAILABLE.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(color = securityColors.cardBorder)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Monitoring Availability",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            StatusBadge(
                                label = uiState.cameraAvailability.label,
                                tone = when (uiState.cameraAvailability) {
                                    CameraMonitoringAvailability.READY_FOREGROUND_SERVICE -> BadgeTone.SUCCESS
                                    CameraMonitoringAvailability.FRONT_CAMERA_UNAVAILABLE,
                                    CameraMonitoringAvailability.PERMISSION_REQUIRED -> BadgeTone.DANGER
                                    else -> BadgeTone.STANDBY
                                },
                                showDot = false,
                                testTag = "settings_camera_availability_badge",
                            )
                        }
                        Text(
                            text = uiState.cameraAvailability.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (uiState.cameraAvailability == CameraMonitoringAvailability.MONITORING_STOPPED ||
                            uiState.cameraAvailability == CameraMonitoringAvailability.FGS_CAMERA_REBIND_REQUIRED
                        ) {
                            OutlinedButton(
                                onClick = viewModel::armStrangerGuard,
                                modifier = Modifier.testTag("settings_arm_unlock_guard_button"),
                            ) {
                                Text(
                                    if (uiState.isServiceRunning) "Re-arm Stranger Camera Guard"
                                    else "Start & Arm Stranger Guard"
                                )
                            }
                        }
                        if (!perms.hasNotificationPermission || !prefs.notificationsEnabled || !prefs.suspiciousAlertsEnabled) {
                            Text(
                                text = when {
                                    !perms.hasNotificationPermission ->
                                        "Heads-up alerts paused: allow Notification permission below so Stranger alerts appear immediately."
                                    !prefs.notificationsEnabled || !prefs.suspiciousAlertsEnabled ->
                                        "Heads-up alerts paused: enable Security Alert Notifications and Suspicious Activity Alerts below."
                                    else -> ""
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = securityColors.alertRed,
                                modifier = Modifier.testTag("stranger_alert_readiness_warning"),
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_cooldown_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(15, 30, 60, 180, 300).forEach { seconds ->
                            FilterChip(
                                selected = prefs.captureCooldownSeconds == seconds,
                                onClick = { viewModel.setCaptureCooldownSeconds(seconds) },
                                label = { Text(if (seconds >= 60) "${seconds / 60}m" else "${seconds}s") },
                                modifier = Modifier.testTag("cooldown_chip_$seconds"),
                            )
                        }
                    }
                }

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Security Alert Notifications",
                    subtitle = "Notify on failed auth threshold & reboot interruptions",
                    checked = prefs.notificationsEnabled,
                    onCheckedChange = viewModel::setNotificationsEnabled,
                    testTag = "switch_notifications_enabled",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_alerts_title),
                    subtitle = stringResource(R.string.settings_alerts_desc),
                    checked = prefs.suspiciousAlertsEnabled,
                    onCheckedChange = viewModel::setSuspiciousAlertsEnabled,
                    testTag = "switch_suspicious_alerts",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Charger Unplug Guard",
                    subtitle = "Smart owner/intruder detection: silent when you unplug unlocked or verified via Owner Face; sounds siren & saves photo if an intruder unplugs",
                    checked = prefs.chargerUnplugAlertEnabled,
                    onCheckedChange = viewModel::setChargerUnplugAlertEnabled,
                    testTag = "switch_charger_unplug_guard",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Ignore Stationary Adapter Power-Off",
                    subtitle = "Suppress charger alarm when wall switch is turned off or power cuts while phone sits untouched (no pickup/movement and no stranger in camera)",
                    checked = prefs.ignoreStationaryPowerOffEnabled,
                    onCheckedChange = viewModel::setIgnoreStationaryPowerOffEnabled,
                    testTag = "switch_ignore_stationary_power_off",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Anti-Tamper Alarm (Camera Cover / Flip)",
                    subtitle = "Trigger siren & alert if someone unlocks the phone and covers the front camera or turns the phone upside-down/face-down",
                    checked = prefs.antiTamperOnCoverOrFlipEnabled,
                    onCheckedChange = viewModel::setAntiTamperOnCoverOrFlipEnabled,
                    testTag = "switch_anti_tamper_cover_flip",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Strict Owner-Face Required (No-Face Alarm)",
                    subtitle = "Treat unlocks where no matching Owner Face appears (even in dark or off-angle attempts) as an intruder event and trigger siren",
                    checked = prefs.strictOwnerFaceRequiredEnabled,
                    onCheckedChange = viewModel::setStrictOwnerFaceRequiredEnabled,
                    testTag = "switch_strict_owner_face_required",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Stranger Alert Alarm (Siren)",
                    subtitle = if (prefs.hasOwnerFaceProfile) {
                        "Sound loud alarm, vibration & flash strobe immediately when an unrecognized person unlocks your phone"
                    } else {
                        "Sound loud alarm when a stranger unlocks (enroll your Owner Face above to identify strangers)"
                    },
                    checked = prefs.autoSirenOnStrangerDetected,
                    onCheckedChange = viewModel::setAutoSirenOnStrangerDetected,
                    testTag = "switch_auto_siren_stranger",
                )

                if (uiState.isAlarmActive) {
                    OutlinedButton(
                        onClick = viewModel::stopActiveAlarm,
                        modifier = Modifier.testTag("settings_stop_active_alarm_button"),
                    ) {
                        Text("Stop Ringing Alarm")
                    }
                }

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Auto-Siren on Failed Unlock Threshold",
                    subtitle = "Sound anti-theft siren & flash strobe when Device Admin reaches the failed attempt threshold",
                    checked = prefs.autoSirenOnFailedAuth,
                    onCheckedChange = viewModel::setAutoSirenOnFailedAuth,
                    testTag = "switch_auto_siren_failed_auth",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_threshold_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(3, 5, 10).forEach { count ->
                            FilterChip(
                                selected = prefs.failedUnlockThreshold == count,
                                onClick = { viewModel.setFailedUnlockThreshold(count) },
                                label = { Text("$count attempts") },
                                modifier = Modifier.testTag("threshold_chip_$count"),
                            )
                        }
                    }
                }
            }
        }

        val permissionsCard: @Composable (Modifier) -> Unit = { cardMod ->
            SettingsSectionCard(
                title = "Permissions & System Access",
                icon = Icons.Filled.AdminPanelSettings,
                modifier = cardMod,
            ) {
                PermissionActionRow(
                    title = "Device Administrator",
                    statusLabel = if (perms.isDeviceAdminActive) "Active" else "Inactive",
                    tone = if (perms.isDeviceAdminActive) BadgeTone.SUCCESS else BadgeTone.STANDBY,
                    actionLabel = if (perms.isDeviceAdminActive) "Deactivate" else "Activate",
                    onAction = {
                        if (perms.isDeviceAdminActive) {
                            viewModel.deactivateDeviceAdmin()
                        } else {
                            deviceAdminLauncher.launch(permissionHelper.createDeviceAdminActivationIntent())
                        }
                    },
                    secondaryActionLabel = "API Limits",
                    onSecondaryAction = { showDeviceAdminInfoDialog = true },
                    testTag = "device_admin_action_button",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                PermissionActionRow(
                    title = "Camera Permission",
                    statusLabel = when {
                        !perms.hasFrontCamera -> "No Front Cam"
                        perms.hasCameraPermission -> "Granted"
                        else -> "Denied"
                    },
                    tone = when {
                        !perms.hasFrontCamera -> BadgeTone.DANGER
                        perms.hasCameraPermission -> BadgeTone.SUCCESS
                        else -> BadgeTone.STANDBY
                    },
                    actionLabel = if (perms.hasCameraPermission) "App Settings" else "Grant",
                    onAction = {
                        if (perms.hasCameraPermission) {
                            context.startActivity(permissionHelper.createAppDetailsSettingsIntent())
                        } else {
                            cameraLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    testTag = "camera_permission_button",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                PermissionActionRow(
                    title = "Usage Access (UsageStatsManager)",
                    statusLabel = if (perms.hasUsageAccess) "Granted" else "Not Granted",
                    tone = if (perms.hasUsageAccess) BadgeTone.SUCCESS else BadgeTone.STANDBY,
                    actionLabel = "Usage Settings",
                    onAction = {
                        context.startActivity(permissionHelper.createUsageAccessSettingsIntent())
                    },
                    testTag = "usage_access_settings_button",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                PermissionActionRow(
                    title = "Notifications",
                    statusLabel = if (perms.hasNotificationPermission) "Allowed" else "Blocked",
                    tone = if (perms.hasNotificationPermission) BadgeTone.SUCCESS else BadgeTone.DANGER,
                    actionLabel = if (perms.hasNotificationPermission) "Settings" else "Allow",
                    onAction = {
                        if (!perms.hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            context.startActivity(permissionHelper.createNotificationSettingsIntent())
                        }
                    },
                    testTag = "notification_permission_button",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                PermissionActionRow(
                    title = "Battery Optimization",
                    statusLabel = if (perms.isBatteryOptimizationIgnored) "Unrestricted" else "Optimized",
                    tone = if (perms.isBatteryOptimizationIgnored) BadgeTone.SUCCESS else BadgeTone.INFO,
                    actionLabel = "Guidance",
                    onAction = {
                        context.startActivity(permissionHelper.createBatteryOptimizationSettingsIntent())
                    },
                    testTag = "battery_optimization_button",
                )
            }
        }

        val appearanceCard: @Composable (Modifier) -> Unit = { cardMod ->
            SettingsSectionCard(
                title = "Appearance & App Lock",
                icon = Icons.Filled.Palette,
                modifier = cardMod,
            ) {
                Text(
                    text = stringResource(R.string.settings_theme_mode),
                    style = MaterialTheme.typography.titleSmall,
                )

                val themeModes = ThemeMode.entries
                if (useWrappedThemeChips) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("theme_mode_selector"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        themeModes.forEach { mode ->
                            FilterChip(
                                selected = prefs.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(mode.label) },
                                modifier = Modifier.testTag("theme_option_${mode.name.lowercase()}"),
                            )
                        }
                    }
                } else {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("theme_mode_selector"),
                    ) {
                        themeModes.forEachIndexed { index, mode ->
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = themeModes.size,
                                ),
                                onClick = { viewModel.setThemeMode(mode) },
                                selected = prefs.themeMode == mode,
                                modifier = Modifier.testTag("theme_option_${mode.name.lowercase()}"),
                            ) {
                                Text(
                                    text = mode.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = "Biometric App Lock",
                    subtitle = if (perms.isBiometricAvailable) {
                        "Require fingerprint, face, or device PIN on launch"
                    } else {
                        "Enroll a screen lock or biometric credential in Android Settings"
                    },
                    checked = prefs.biometricLockEnabled,
                    onCheckedChange = viewModel::setBiometricLockEnabled,
                    testTag = "switch_biometric_lock",
                )

                HorizontalDivider(color = securityColors.cardBorder)

                SettingsSwitchRow(
                    title = stringResource(R.string.settings_high_contrast_title),
                    subtitle = stringResource(R.string.settings_high_contrast_desc),
                    checked = prefs.highContrastAlerts,
                    onCheckedChange = viewModel::setHighContrastAlerts,
                    testTag = "switch_high_contrast",
                )
            }
        }

        val retentionCard: @Composable (Modifier) -> Unit = { cardMod ->
            SettingsSectionCard(
                title = "Data Retention & Cleanup",
                icon = Icons.Filled.Storage,
                modifier = cardMod,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_retention_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(7, 30, 90).forEach { days ->
                            FilterChip(
                                selected = prefs.reportRetentionDays == days,
                                onClick = { viewModel.setReportRetentionDays(days) },
                                label = { Text("${days}d") },
                                modifier = Modifier.testTag("retention_chip_$days"),
                            )
                        }
                    }
                }

                HorizontalDivider(color = securityColors.cardBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Delete All Stored Photos",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    TextButton(
                        onClick = { pendingClear = ClearActionType.PHOTOS },
                        modifier = Modifier.testTag("delete_all_stored_photos_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = "Delete all stored photos",
                            tint = securityColors.alertRed,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                        Text("Delete Photos", color = securityColors.alertRed)
                    }
                }

                HorizontalDivider(color = securityColors.cardBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Delete Activity History",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    TextButton(
                        onClick = { pendingClear = ClearActionType.HISTORY },
                        modifier = Modifier.testTag("clear_events_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete activity history",
                            tint = securityColors.alertRed,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                        Text("Delete", color = securityColors.alertRed)
                    }
                }

                HorizontalDivider(color = securityColors.cardBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Delete All Application Data",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    TextButton(
                        onClick = { pendingClear = ClearActionType.ALL_DATA },
                        modifier = Modifier.testTag("delete_all_app_data_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteForever,
                            contentDescription = "Delete all application data",
                            tint = securityColors.alertRed,
                            modifier = Modifier.padding(end = 4.dp),
                        )
                        Text("Wipe All", color = securityColors.alertRed)
                    }
                }
            }
        }

        val legalCard: @Composable (Modifier) -> Unit = { cardMod ->
            SettingsSectionCard(
                title = "Privacy & Application Info",
                icon = Icons.Filled.Lock,
                modifier = cardMod,
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onOpenUserManual,
                        modifier = Modifier.testTag("settings_open_user_manual_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                        Text("User Manual & Guide")
                    }
                    OutlinedButton(
                        onClick = onReplayWalkthrough,
                        modifier = Modifier.testTag("settings_replay_walkthrough_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                        Text("Replay Walkthrough")
                    }
                    OutlinedButton(
                        onClick = { showPrivacyDialog = true },
                        modifier = Modifier.testTag("privacy_policy_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PrivacyTip,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                        Text("Privacy Policy")
                    }
                    OutlinedButton(
                        onClick = { showAboutDialog = true },
                        modifier = Modifier.testTag("about_app_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                        Text("About")
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("settings_screen"),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = 12.dp,
                bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            uiState.feedbackMessage?.let { msg ->
                item(key = "settings_feedback") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            TextButton(onClick = viewModel::dismissFeedback) { Text("OK") }
                        }
                    }
                }
            }

            if (isTwoColSettings) {
                item(key = "settings_row_1") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        monitoringCard(Modifier.weight(1f))
                        permissionsCard(Modifier.weight(1f))
                    }
                }
                item(key = "settings_row_2") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        appearanceCard(Modifier.weight(1f))
                        retentionCard(Modifier.weight(1f))
                    }
                }
                item(key = "legal_about_card") {
                    legalCard(Modifier.fillMaxWidth())
                }
            } else {
                item(key = "monitoring_controls_card") { monitoringCard(Modifier) }
                item(key = "permissions_admin_card") { permissionsCard(Modifier) }
                item(key = "appearance_biometric_card") { appearanceCard(Modifier) }
                item(key = "retention_storage_card") { retentionCard(Modifier) }
                item(key = "legal_about_card") { legalCard(Modifier) }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val securityColors = LocalSecurityColors.current

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PermissionActionRow(
    title: String,
    statusLabel: String,
    tone: BadgeTone,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(end = 8.dp),
            )
            StatusBadge(label = statusLabel, tone = tone, showDot = false)
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(
                onClick = onAction,
                modifier = Modifier.testTag(testTag),
            ) {
                Text(actionLabel)
            }
            if (secondaryActionLabel != null && onSecondaryAction != null) {
                TextButton(onClick = onSecondaryAction) {
                    Text(secondaryActionLabel)
                }
            }
        }
    }
}
