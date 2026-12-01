package com.padmakar.phonesehield.ui.screens.gallery

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.NoPhotography
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.ConfirmClearDialog
import com.padmakar.phonesehield.ui.components.EmptySecurityState
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.components.formatFullSecurityTimestamp
import com.padmakar.phonesehield.ui.components.formatSecurityTimestamp
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import java.io.File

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
            message = "This permanently removes all ${uiState.photos.size} photos from app-private storage and Room.",
            onConfirm = {
                viewModel.deleteAllPhotos()
                showDeleteAllDialog = false
            },
            onDismiss = { showDeleteAllDialog = false },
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

    uiState.viewingPhoto?.let { photo ->
        FullScreenPhotoViewer(
            photo = photo,
            onMarkReviewed = { viewModel.markReviewed(photo.id) },
            onDelete = { viewModel.deletePhoto(photo.id) },
            onDismiss = viewModel::closeFullScreenPhoto,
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

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("intruder_gallery_screen"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${uiState.photos.size} Vault Photos",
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

                        StatusBadge(
                            label = when {
                                !uiState.permissions.hasCameraHardware -> "No Camera"
                                uiState.permissions.hasCameraPermission -> "Camera Granted"
                                else -> "Perm Needed"
                            },
                            tone = when {
                                !uiState.permissions.hasCameraHardware -> BadgeTone.DANGER
                                uiState.permissions.hasCameraPermission -> BadgeTone.SUCCESS
                                else -> BadgeTone.STANDBY
                            },
                            showDot = false,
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
                                text = "Explicit Camera Capture Consent",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "CameraX only runs in the visible foreground. Android restricts silent background camera capture.",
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
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            enabled = uiState.permissions.hasCameraHardware && uiState.hasExplicitConsent,
                            onClick = {
                                if (!uiState.permissions.hasCameraPermission) {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                } else {
                                    viewModel.openCameraCapture()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_camerax_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = "Open CameraX",
                                modifier = Modifier.padding(end = 6.dp),
                            )
                            Text(
                                if (uiState.permissions.hasCameraPermission) "Capture Photo"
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
                                Text("Settings")
                            }
                        } else if (uiState.photos.isNotEmpty()) {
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
                                Text("Delete All", color = securityColors.alertRed)
                            }
                        }
                    }

                    uiState.statusMessage?.let { msg ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = viewModel::dismissStatusMessage) {
                                Text("OK")
                            }
                        }
                    }
                }
            }
        }

        if (uiState.photos.isEmpty()) {
            item(
                key = "empty_gallery",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                EmptySecurityState(
                    title = stringResource(R.string.gallery_empty_title),
                    body = "No intruder photos are stored. Enable explicit consent above to test foreground CameraX capture into app-private storage.",
                    icon = Icons.Filled.NoPhotography,
                    showArtwork = true,
                    badgeLabel = "0 Vault Photos",
                    testTag = "gallery_empty_state",
                )
            }
        } else {
            items(
                items = uiState.photos,
                key = { it.id },
            ) { photo ->
                IntruderPhotoCard(
                    photo = photo,
                    onClick = { viewModel.openFullScreenPhoto(photo.id) },
                    onDelete = { viewModel.deletePhoto(photo.id) },
                )
            }
        }
    }
}

@Composable
private fun IntruderPhotoCard(
    photo: IntruderPhoto,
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
                    .height(124.dp)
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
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
            )
            Text(
                text = formatSecurityTimestamp(photo.timestampMillis),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FullScreenPhotoViewer(
    photo: IntruderPhoto,
    onMarkReviewed: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    val imageFile = remember(photo.filePath) { File(photo.filePath) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("fullscreen_photo_viewer"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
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

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (imageFile.exists()) {
                        AsyncImage(
                            model = imageFile,
                            contentDescription = photo.triggerReason,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = "Image file no longer exists in app-private storage.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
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
                }
            }
        }
    }
}
