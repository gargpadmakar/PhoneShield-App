package com.padmakar.phonesehield.ui.screens.gallery

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items as lazyRowItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.NoPhotography
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.padmakar.phonesehield.core.camera.OwnerEnrollmentStep
import com.padmakar.phonesehield.core.security.BiometricLockHelper
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.data.local.entity.RecognizedPersonEntity
import com.padmakar.phonesehield.domain.model.CameraMonitoringAvailability
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.ConfirmClearDialog
import com.padmakar.phonesehield.ui.components.EdgeToEdgeFullScreenDialog
import com.padmakar.phonesehield.ui.components.EmptySecurityState
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.components.formatFullSecurityTimestamp
import com.padmakar.phonesehield.ui.components.formatSecurityTimestamp
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import java.io.File
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IntruderGalleryScreen(
    modifier: Modifier = Modifier,
    viewModel: IntruderGalleryViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val permissionHelper = remember(context) { PermissionStatusChecker(context) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val securityColors = LocalSecurityColors.current
    var showDeleteAllDialog by remember { mutableStateOf(false) }
    var renamingPerson by remember { mutableStateOf<RecognizedPersonEntity?>(null) }
    var mergingSourcePerson by remember { mutableStateOf<RecognizedPersonEntity?>(null) }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshPermissions()
        onPauseOrDispose { }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refreshPermissions()
        if (granted) {
            viewModel.openCameraCapture()
        }
    }

    if (showDeleteAllDialog) {
        ConfirmClearDialog(
            title = "Delete All Intruder Images?",
            message = "This permanently removes all ${uiState.photos.size} photos from app-private storage and marks linked events as deleted.",
            onConfirm = {
                viewModel.deleteAllPhotos()
                showDeleteAllDialog = false
            },
            onDismiss = { showDeleteAllDialog = false },
        )
    }

    renamingPerson?.let { person ->
        RenamePersonDialog(
            person = person,
            onConfirm = { newName ->
                viewModel.renamePerson(person.personId, newName)
                renamingPerson = null
            },
            onDismiss = { renamingPerson = null },
        )
    }

    mergingSourcePerson?.let { source ->
        val candidates = uiState.people.filter { it.personId != source.personId }
        MergePersonDialog(
            sourcePerson = source,
            candidates = candidates,
            onConfirmMerge = { target ->
                viewModel.mergePersons(source.personId, target.personId)
                mergingSourcePerson = null
            },
            onDismiss = { mergingSourcePerson = null },
        )
    }

    if (uiState.showCameraCapture) {
        CameraXCaptureDialog(
            hasFrontCamera = uiState.permissions.hasFrontCamera,
            createOutputFile = viewModel::createCaptureOutputFile,
            onCaptured = { path -> viewModel.onPhotoCaptured(path) },
            onError = viewModel::onCaptureFailed,
            onDismiss = viewModel::closeCameraCapture,
        )
    }

    if (uiState.showOwnerEnrollCamera) {
        CameraXCaptureDialog(
            hasFrontCamera = uiState.permissions.hasFrontCamera,
            createOutputFile = viewModel::createCaptureOutputFile,
            onCaptured = viewModel::onOwnerFaceCaptured,
            onError = viewModel::onOwnerEnrollFailed,
            onDismiss = viewModel::closeOwnerFaceEnrollment,
            badgeLabel = "Guided Owner Face Enrollment (${OwnerEnrollmentStep.entries.size} Angles)",
            instructionText = "Center your face inside the oval with both eyes open.",
            shutterLabel = "Enroll Angle",
            isProcessing = uiState.isProcessingEnrollment,
            showFaceGuideOverlay = true,
            enrollmentSteps = OwnerEnrollmentStep.entries,
            activeEnrollmentStep = uiState.activeEnrollmentStep,
            completedStepKeys = uiState.enrolledStepKeys,
            onSelectEnrollmentStep = viewModel::selectEnrollmentStep,
            feedbackBannerText = uiState.enrollmentFeedback,
            feedbackIsError = uiState.enrollmentFeedbackIsError,
            doneButtonLabel = "Done (${uiState.ownerFaceEnrolledCount}/${OwnerEnrollmentStep.entries.size})",
            onDone = viewModel::closeOwnerFaceEnrollment,
        )
    }

    uiState.viewingPhoto?.let { photo ->
        FullScreenPhotoViewer(
            photo = photo,
            onMarkReviewed = { viewModel.markReviewed(photo.id) },
            onMarkAsOwner = { viewModel.markPhotoAsOwnerAndDismiss(photo) },
            onDelete = { viewModel.deletePhoto(photo.id) },
            onDismiss = viewModel::closeFullScreenPhoto,
        )
    }

    uiState.viewingEventDetail?.let { event ->
        UnlockUnavailableDetailDialog(
            event = event,
            onDismiss = viewModel::closeUnavailableEventDetail,
        )
    }

    if (uiState.isLoading) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPad = if (maxWidth >= 600.dp) 24.dp else 16.dp
        val minCardWidth = if (maxWidth >= 600.dp) 220.dp else 156.dp
        val displayedItems = uiState.pagedItems
        val gridState = rememberLazyGridState()

        LaunchedEffect(gridState, displayedItems.size, uiState.hasMore) {
            if (!uiState.hasMore || displayedItems.isEmpty()) return@LaunchedEffect
            snapshotFlow {
                val layoutInfo = gridState.layoutInfo
                val totalItems = layoutInfo.totalItemsCount
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible to totalItems
            }
                .distinctUntilChanged()
                .collect { (lastVisible, totalItems) ->
                    if (totalItems > 0 && lastVisible >= totalItems - 3) {
                        viewModel.loadMoreItems()
                    }
                }
        }

        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = minCardWidth),
            modifier = Modifier
                .fillMaxSize()
                .testTag("intruder_gallery_screen"),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = 12.dp,
                bottom = 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(
                key = "gallery_controls_card",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, securityColors.cardBorder),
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
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(end = 8.dp),
                            ) {
                                Text(
                                    text = "${uiState.photos.size} Vault Photos • ${uiState.unlockItems.size} Unlock Logs",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${uiState.unreviewedCount} unreviewed • App-private storage",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (uiState.unreviewedCount > 0) {
                                        securityColors.alertRed
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                StatusBadge(
                                    label = "Front Cam Only",
                                    tone = BadgeTone.INFO,
                                    showDot = false,
                                    testTag = "gallery_front_camera_badge",
                                )
                                StatusBadge(
                                    label = when {
                                        !uiState.permissions.hasFrontCamera -> "No Front Cam"
                                        uiState.permissions.hasCameraPermission -> "Camera Granted"
                                        else -> "Perm Needed"
                                    },
                                    tone = when {
                                        !uiState.permissions.hasFrontCamera -> BadgeTone.DANGER
                                        uiState.permissions.hasCameraPermission -> BadgeTone.SUCCESS
                                        else -> BadgeTone.STANDBY
                                    },
                                    showDot = false,
                                )
                            }
                        }

                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, securityColors.cardBorder),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "Unlock Photo Monitoring",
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
                                        testTag = "gallery_camera_availability_badge",
                                    )
                                }
                                Text(
                                    text = "${uiState.cameraAvailability.detail} Cooldown: ${uiState.captureCooldownSeconds}s.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (uiState.cameraAvailability == CameraMonitoringAvailability.MONITORING_STOPPED ||
                                    uiState.cameraAvailability == CameraMonitoringAvailability.FGS_CAMERA_REBIND_REQUIRED
                                ) {
                                    OutlinedButton(
                                        onClick = viewModel::armUnlockGuard,
                                        modifier = Modifier.testTag("gallery_arm_unlock_guard_button"),
                                    ) {
                                        Text(
                                            if (uiState.isServiceRunning) "Re-arm Front Camera Guard"
                                            else "Start Unlock Guard"
                                        )
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, securityColors.cardBorder),
                            modifier = Modifier.testTag("gallery_owner_protection_card"),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Face,
                                            contentDescription = "Owner Protection",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "Owner vs. Stranger Filter",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    StatusBadge(
                                        label = when {
                                            !uiState.ignoreOwnerUnlocksEnabled -> "Filter Off"
                                            uiState.ownerFaceEnrolledCount > 0 ->
                                                "ML ${uiState.ownerMatchThresholdPercent}% (${uiState.ownerFaceEnrolledCount}/5)"
                                            else -> "Clean Unlock Ignored"
                                        },
                                        tone = when {
                                            !uiState.ignoreOwnerUnlocksEnabled -> BadgeTone.STANDBY
                                            uiState.ownerFaceEnrolledCount > 0 -> BadgeTone.SUCCESS
                                            else -> BadgeTone.INFO
                                        },
                                        showDot = false,
                                        testTag = "gallery_owner_filter_badge",
                                    )
                                }
                                Text(
                                    text = when {
                                        !uiState.ignoreOwnerUnlocksEnabled ->
                                            "All unlock captures are saved. Enable Ignore Owner Unlocks in Settings to alert only on strangers."
                                        uiState.ownerFaceEnrolledCount > 0 ->
                                            "ML Threshold: ${uiState.ownerMatchThresholdPercent}% • Unlocks matching your ML face profile stay silent; unrecognized faces or failed PINs alert here."
                                        else ->
                                            "Clean first-try unlocks stay silent. Enroll your Owner Face (ML Threshold: ${uiState.ownerMatchThresholdPercent}%) so PhoneShield catches strangers even if they know your PIN."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (uiState.permissions.hasFrontCamera && uiState.permissions.hasCameraPermission) {
                                    OutlinedButton(
                                        onClick = {
                                            val activity = context as? FragmentActivity
                                            if (uiState.permissions.isBiometricAvailable && activity != null) {
                                                BiometricLockHelper.authenticate(
                                                    activity = activity,
                                                    title = "Verify Device Owner",
                                                    subtitle = "Confirm your identity to enroll an Owner Face angle",
                                                    onSuccess = viewModel::openOwnerFaceEnrollment,
                                                    onError = viewModel::showStatusMessage,
                                                )
                                            } else {
                                                viewModel.openOwnerFaceEnrollment()
                                            }
                                        },
                                        modifier = Modifier.testTag("gallery_enroll_owner_button"),
                                    ) {
                                        Text(
                                            if (uiState.ownerFaceEnrolledCount > 0) "Add Owner Face Angle"
                                            else "Enroll My Face"
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                            ) {
                                Text(
                                    text = "Explicit Camera Capture Consent",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Required for manual CameraX capture and unlock photo monitoring. Rear camera fallback is disabled.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = uiState.hasExplicitConsent,
                                onCheckedChange = viewModel::setExplicitConsent,
                                modifier = Modifier.testTag("gallery_consent_switch"),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                            ) {
                                Text(
                                    text = "Unlock Photo Monitoring",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Capture front-camera photo on ACTION_USER_PRESENT unlock when Android foreground rules permit.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = uiState.unlockPhotoMonitoringEnabled,
                                onCheckedChange = { enabled ->
                                    if (enabled && !uiState.permissions.hasCameraPermission) {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                    viewModel.setUnlockPhotoMonitoringEnabled(enabled)
                                },
                                modifier = Modifier.testTag("gallery_unlock_monitoring_switch"),
                            )
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                enabled = uiState.permissions.hasFrontCamera && uiState.hasExplicitConsent,
                                onClick = {
                                    if (!uiState.permissions.hasCameraPermission) {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    } else {
                                        viewModel.openCameraCapture()
                                    }
                                },
                                modifier = Modifier.testTag("open_camerax_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CameraAlt,
                                    contentDescription = "Open CameraX",
                                    modifier = Modifier.padding(end = 6.dp),
                                )
                                Text(
                                    if (uiState.permissions.hasCameraPermission) "Capture Front Photo"
                                    else "Grant Camera"
                                )
                            }

                            if (!uiState.permissions.hasCameraPermission) {
                                OutlinedButton(
                                    onClick = {
                                        context.startActivity(permissionHelper.createAppDetailsSettingsIntent())
                                    },
                                    modifier = Modifier.testTag("gallery_app_settings_button"),
                                ) {
                                    Text("App Settings")
                                }
                            }

                            if (uiState.photos.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { showDeleteAllDialog = true },
                                    modifier = Modifier.testTag("delete_all_photos_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteSweep,
                                        contentDescription = "Delete all photos",
                                        tint = securityColors.alertRed,
                                        modifier = Modifier.padding(end = 4.dp),
                                    )
                                    Text("Delete All Photos", color = securityColors.alertRed)
                                }
                            }
                        }

                        if (uiState.people.isNotEmpty()) {
                            PeopleFilterStrip(
                                people = uiState.people,
                                selectedPerson = uiState.selectedPerson,
                                onSelectPerson = viewModel::selectPersonFilter,
                                onRenamePerson = { renamingPerson = it },
                                onMergePerson = { mergingSourcePerson = it },
                                onPromoteToOwner = { viewModel.promotePersonToOwner(it.personId) },
                            )
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            GalleryRecordFilter.entries.forEach { filter ->
                                FilterChip(
                                    selected = uiState.selectedFilter == filter,
                                    onClick = { viewModel.selectFilter(filter) },
                                    label = { Text(filter.label) },
                                    modifier = Modifier.testTag("gallery_filter_${filter.name.lowercase()}"),
                                )
                            }
                        }

                        uiState.statusMessage?.let { msg ->
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                                TextButton(onClick = viewModel::dismissStatusMessage) {
                                    Text("OK")
                                }
                            }
                        }
                    }
                }
            }

            if (displayedItems.isEmpty()) {
                item(
                    key = "empty_gallery",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    EmptySecurityState(
                        title = stringResource(R.string.gallery_empty_title),
                        body = stringResource(R.string.gallery_empty_body),
                        icon = Icons.Filled.NoPhotography,
                        showArtwork = true,
                        badgeLabel = "${uiState.photos.size} Vault Photos",
                        testTag = "gallery_empty_state",
                    )
                }
            } else {
                items(
                    items = displayedItems,
                    key = { "${it.event.id}_${it.linkedPhoto?.id ?: 0L}" },
                ) { item ->
                    val linkedPhoto = item.linkedPhoto
                    val imageFile = linkedPhoto?.let { remember(it.filePath) { File(it.filePath) } }
                    val hasUsablePhoto = linkedPhoto != null &&
                        item.event.captureStatus == CaptureStatus.CAPTURED &&
                        imageFile?.exists() == true

                    if (hasUsablePhoto && linkedPhoto != null) {
                        IntruderPhotoCard(
                            photo = linkedPhoto,
                            event = item.event,
                            onClick = { viewModel.openFullScreenPhoto(linkedPhoto.id) },
                            onDelete = { viewModel.deletePhoto(linkedPhoto.id) },
                        )
                    } else {
                        UnlockUnavailableCard(
                            event = item.event,
                            onClick = { viewModel.openUnavailableEventDetail(item.event.id) },
                        )
                    }
                }

                item(
                    key = "gallery_pagination_footer",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .testTag("gallery_pagination_footer"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Showing ${displayedItems.size} of ${uiState.totalFilteredCount} records",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                        if (uiState.hasMore) {
                            OutlinedButton(
                                onClick = viewModel::loadMoreItems,
                                modifier = Modifier.testTag("gallery_load_more_button"),
                            ) {
                                Text("Load More (+${IntruderGalleryViewModel.PAGE_SIZE})")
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
private fun IntruderPhotoCard(
    photo: IntruderPhoto,
    event: SecurityEvent,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    val accent = if (photo.isReviewed) securityColors.statusGreen else securityColors.alertRed
    val imageFile = remember(photo.filePath) { File(photo.filePath) }

    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier.testTag("intruder_photo_card_${photo.id}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (imageFile.exists()) {
                    AsyncImage(
                        model = imageFile,
                        contentDescription = photo.triggerReason,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.CameraAlt,
                        contentDescription = "Missing photo file",
                        tint = accent,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StatusBadge(
                    label = if (photo.isReviewed) "Reviewed" else "New",
                    tone = if (photo.isReviewed) BadgeTone.SUCCESS else BadgeTone.DANGER,
                )
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_photo_${photo.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete photo",
                        tint = securityColors.alertRed,
                    )
                }
            }

            Text(
                text = photo.triggerReason,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${event.detectionMethod.displayName} • ${formatSecurityTimestamp(photo.timestampMillis)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnlockUnavailableCard(
    event: SecurityEvent,
    onClick: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    val status = event.captureStatus ?: CaptureStatus.PHOTO_UNAVAILABLE
    val (tone, accent) = when (status) {
        CaptureStatus.FAILED -> BadgeTone.DANGER to securityColors.alertRed
        CaptureStatus.SKIPPED -> BadgeTone.STANDBY to securityColors.standbyAmber
        CaptureStatus.PHOTO_UNAVAILABLE -> BadgeTone.STANDBY to securityColors.standbyAmber
        CaptureStatus.CAPTURED -> BadgeTone.STANDBY to securityColors.standbyAmber
    }

    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = Modifier.testTag("unlock_unavailable_card_${event.id}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(10.dp),
                ) {
                    Icon(
                        imageVector = if (status == CaptureStatus.FAILED) {
                            Icons.Filled.ErrorOutline
                        } else {
                            Icons.Filled.NoPhotography
                        },
                        contentDescription = status.displayName,
                        tint = accent,
                        modifier = Modifier.size(30.dp),
                    )
                    Text(
                        text = status.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StatusBadge(
                    label = status.displayName,
                    tone = tone,
                    showDot = false,
                )
            }

            Text(
                text = event.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = event.captureFailureReason ?: event.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${event.detectionMethod.displayName} • ${formatSecurityTimestamp(event.timestampMillis)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UnlockUnavailableDetailDialog(
    event: SecurityEvent,
    onDismiss: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    val status = event.captureStatus ?: CaptureStatus.PHOTO_UNAVAILABLE

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.headlineSmall,
                )
                StatusBadge(
                    label = status.displayName,
                    tone = if (status == CaptureStatus.FAILED) BadgeTone.DANGER else BadgeTone.STANDBY,
                    showDot = false,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = event.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, securityColors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Reason: ${event.captureFailureReason ?: "Capture not permitted in current OS state."}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        HorizontalDivider(color = securityColors.cardBorder)
                        Text(
                            text = "Detection: ${event.detectionMethod.displayName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Recorded: ${formatFullSecurityTimestamp(event.timestampMillis)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun FullScreenPhotoViewer(
    photo: IntruderPhoto,
    onMarkReviewed: () -> Unit,
    onMarkAsOwner: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    val imageFile = remember(photo.filePath) { File(photo.filePath) }

    EdgeToEdgeFullScreenDialog(
        onDismissRequest = onDismiss,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("fullscreen_photo_viewer"),
            color = MaterialTheme.colorScheme.background,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                val isWideLandscape = maxWidth >= 680.dp && maxWidth > maxHeight
                val maxMetadataHeight = (maxHeight * 0.44f).coerceAtLeast(150.dp)

                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusBadge(
                            label = if (photo.isReviewed) "Reviewed" else "Unreviewed",
                            tone = if (photo.isReviewed) BadgeTone.SUCCESS else BadgeTone.DANGER,
                        )
                        Row {
                            IconButton(
                                onClick = onDelete,
                                modifier = Modifier.testTag("viewer_delete_photo"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Delete image",
                                    tint = securityColors.alertRed,
                                )
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("viewer_close_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Close viewer",
                                )
                            }
                        }
                    }

                    if (isWideLandscape) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                FullScreenPhotoContent(imageFile = imageFile, description = photo.triggerReason)
                            }
                            Column(
                                modifier = Modifier
                                    .width(300.dp)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PhotoViewerMetadata(
                                    photo = photo,
                                    onMarkReviewed = onMarkReviewed,
                                    onMarkAsOwner = onMarkAsOwner,
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 160.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            FullScreenPhotoContent(imageFile = imageFile, description = photo.triggerReason)
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = maxMetadataHeight)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PhotoViewerMetadata(
                                photo = photo,
                                onMarkReviewed = onMarkReviewed,
                                onMarkAsOwner = onMarkAsOwner,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FullScreenPhotoContent(
    imageFile: File,
    description: String,
) {
    if (imageFile.exists()) {
        AsyncImage(
            model = imageFile,
            contentDescription = description,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Text(
            text = "Image file no longer exists in app-private storage.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun PhotoViewerMetadata(
    photo: IntruderPhoto,
    onMarkReviewed: () -> Unit,
    onMarkAsOwner: () -> Unit,
) {
    Text(
        text = photo.triggerReason,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Text(
        text = "Captured: ${formatFullSecurityTimestamp(photo.timestampMillis)} • Consent verified: ${photo.capturedWithConsent}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!photo.isReviewed) {
        Button(
            onClick = onMarkReviewed,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("viewer_mark_reviewed"),
        ) {
            Text("Mark as Reviewed")
        }
    }
    OutlinedButton(
        onClick = onMarkAsOwner,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("viewer_mark_as_owner"),
    ) {
        Text("This Was Me (Add to Owner Profile)")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeopleFilterStrip(
    people: List<RecognizedPersonEntity>,
    selectedPerson: RecognizedPersonEntity?,
    onSelectPerson: (Long?) -> Unit,
    onRenamePerson: (RecognizedPersonEntity) -> Unit,
    onMergePerson: (RecognizedPersonEntity) -> Unit,
    onPromoteToOwner: (RecognizedPersonEntity) -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("people_filter_strip"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Groups,
                        contentDescription = "Recognized People",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "People (${people.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = if (selectedPerson != null) "Filtered: ${selectedPerson.name}" else "Tap a face to group",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                item(key = "person_all") {
                    val isSelected = selectedPerson == null
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .width(68.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectPerson(null) }
                            .padding(vertical = 4.dp)
                            .testTag("person_filter_all"),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                                .border(
                                    width = if (isSelected) 2.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else securityColors.cardBorder,
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Groups,
                                contentDescription = "All People",
                                tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Text(
                            text = "All",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                lazyRowItems(
                    items = people,
                    key = { it.personId },
                ) { person ->
                    val isSelected = selectedPerson?.personId == person.personId
                    val avatarFile = remember(person.avatarCropPath) {
                        person.avatarCropPath.takeIf { it.isNotBlank() }?.let(::File)
                    }
                    val ringColor = when {
                        isSelected -> MaterialTheme.colorScheme.primary
                        person.isOwner -> securityColors.statusGreen
                        else -> securityColors.cardBorder
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .width(74.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectPerson(person.personId) }
                            .padding(vertical = 4.dp)
                            .testTag("person_avatar_chip_${person.personId}"),
                    ) {
                        Box(modifier = Modifier.size(56.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .align(Alignment.Center)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .border(
                                        width = if (isSelected || person.isOwner) 2.5.dp else 1.dp,
                                        color = ringColor,
                                        shape = CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (avatarFile?.exists() == true) {
                                    AsyncImage(
                                        model = avatarFile,
                                        contentDescription = person.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Person,
                                        contentDescription = person.name,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                            if (person.isOwner) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .align(Alignment.TopEnd)
                                        .clip(CircleShape)
                                        .background(securityColors.statusGreen),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.VerifiedUser,
                                        contentDescription = "Owner",
                                        tint = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.size(11.dp),
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.align(Alignment.BottomEnd),
                            ) {
                                Text(
                                    text = person.photoCount.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        Text(
                            text = person.name,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            selectedPerson?.let { person ->
                HorizontalDivider(color = securityColors.cardBorder)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("selected_person_actions_bar"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = person.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${person.photoCount} photo(s)" + if (person.isOwner) " • Verified Owner Cluster" else " • Unverified Cluster",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (person.isOwner) securityColors.statusGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { onSelectPerson(null) },
                            modifier = Modifier.testTag("person_clear_filter_button"),
                        ) {
                            Text("Show All")
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onRenamePerson(person) },
                            modifier = Modifier.testTag("person_rename_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "Rename person",
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .size(16.dp),
                            )
                            Text("Rename")
                        }
                        if (people.size > 1) {
                            OutlinedButton(
                                onClick = { onMergePerson(person) },
                                modifier = Modifier.testTag("person_merge_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.MergeType,
                                    contentDescription = "Merge duplicate person",
                                    modifier = Modifier
                                        .padding(end = 4.dp)
                                        .size(16.dp),
                                )
                                Text("Merge")
                            }
                        }
                        if (!person.isOwner) {
                            OutlinedButton(
                                onClick = { onPromoteToOwner(person) },
                                modifier = Modifier.testTag("person_promote_owner_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VerifiedUser,
                                    contentDescription = "Set as Owner",
                                    modifier = Modifier
                                        .padding(end = 4.dp)
                                        .size(16.dp),
                                )
                                Text("Set as Owner")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenamePersonDialog(
    person: RecognizedPersonEntity,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var nameInput by remember(person.personId) { mutableStateOf(person.name) }
    val trimmed = nameInput.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Person Group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Assign a memorable label for this face cluster (e.g., Roommate, Brother, Courier).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(40) },
                    singleLine = true,
                    label = { Text("Person Name") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_person_input"),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = trimmed.isNotEmpty(),
                onClick = { onConfirm(trimmed) },
                modifier = Modifier.testTag("rename_person_confirm"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("rename_person_cancel"),
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun MergePersonDialog(
    sourcePerson: RecognizedPersonEntity,
    candidates: List<RecognizedPersonEntity>,
    onConfirmMerge: (RecognizedPersonEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Merge \"${sourcePerson.name}\" Into...") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Select the target person group to combine ${sourcePerson.photoCount} photo(s) with:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                candidates.forEach { target ->
                    val targetAvatar = remember(target.avatarCropPath) {
                        target.avatarCropPath.takeIf { it.isNotBlank() }?.let(::File)
                    }
                    Surface(
                        onClick = { onConfirmMerge(target) },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("merge_target_person_${target.personId}"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (targetAvatar?.exists() == true) {
                                    AsyncImage(
                                        model = targetAvatar,
                                        contentDescription = target.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Person,
                                        contentDescription = target.name,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = target.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${target.photoCount} photo(s)" + if (target.isOwner) " • Owner" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("merge_person_cancel"),
            ) {
                Text("Cancel")
            }
        },
    )
}
