package com.padmakar.phonesehield.ui.screens.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.domain.model.ThemeMode
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.ConfirmClearDialog
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

private enum class ClearActionType(val label: String) {
    HISTORY("Delete all logged security events from the local Room database?"),
    ALL_DATA("Delete ALL PhoneShield activity events, intruder photos, reports, usage records, and reset preferences?"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val permissionHelper = remember(context) { PermissionStatusChecker(context) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = uiState.preferences
    val perms = uiState.permissions
    val securityColors = LocalSecurityColors.current

    var pendingClear by remember { mutableStateOf<ClearActionType?>(null) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showDeviceAdminInfoDialog by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshPermissions()
        onPauseOrDispose { }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { viewModel.refreshPermissions() }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { viewModel.refreshPermissions() }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { viewModel.refreshPermissions() }

    pendingClear?.let { actionType ->
        ConfirmClearDialog(
            title = stringResource(R.string.settings_confirm_title),
            message = actionType.label,
            onConfirm = {
                when (actionType) {
                    ClearActionType.HISTORY -> viewModel.clearActivityHistory()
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
                Text(
                    "• Local-Only Storage: Security events, usage intervals, and intruder photos remain strictly in app-private storage on this device.\n" +
                        "• No Cloud Uploads: PhoneShield performs no hidden network uploads, analytics tracking, or cloud backups by default.\n" +
                        "• Explicit Consent: Camera capture, Usage Access, and Device Admin policies require explicit user action.\n" +
                        "• No Credential Access: PhoneShield never reads, stores, or accesses your PIN, password, or lock pattern.",
                    style = MaterialTheme.typography.bodySmall,
                )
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
                Text(
                    "PhoneShield v${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE})\n" +
                        "Package: ${BuildConfig.APPLICATION_ID}\n" +
                        "Min SDK: 26 • Target SDK: 36\n\n" +
                        "Built with Kotlin, Jetpack Compose, Material 3, Clean Architecture, Hilt, Room, DataStore, WorkManager, CameraX, UsageStatsManager, DeviceAdminReceiver, and BiometricPrompt.",
                    style = MaterialTheme.typography.bodySmall,
                )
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
                Text(
                    "PhoneShield requests only the minimal watch-login Device Admin policy to receive supported failed password callbacks.\n\n" +
                        "Important Android Limitations:\n" +
                        "• PhoneShield never accesses your actual PIN, password, or pattern.\n" +
                        "• On Android 10+ and certain OEM ROMs, failed unlock callbacks may be restricted for standard Device Admin apps unless running in supported profile/device contexts.\n" +
                        "• Uninstalling the app requires deactivating Device Admin first.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { showDeviceAdminInfoDialog = false }) { Text("Understood") }
            },
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        uiState.feedbackMessage?.let { msg ->
            item(key = "settings_feedback") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::dismissFeedback) { Text("OK") }
                    }
                }
            }
        }

        item(key = "monitoring_controls_card") {
            SettingsSectionCard(
                title = "Monitoring & Protection",
                icon = Icons.Filled.Security,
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

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_threshold_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

        item(key = "permissions_admin_card") {
            SettingsSectionCard(
                title = "Permissions & System Access",
                icon = Icons.Filled.AdminPanelSettings,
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
                        !perms.hasCameraHardware -> "Unavailable"
                        perms.hasCameraPermission -> "Granted"
                        else -> "Denied"
                    },
                    tone = when {
                        !perms.hasCameraHardware -> BadgeTone.DANGER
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

        item(key = "appearance_biometric_card") {
            SettingsSectionCard(
                title = "Appearance & App Lock",
                icon = Icons.Filled.Palette,
            ) {
                Text(
                    text = stringResource(R.string.settings_theme_mode),
                    style = MaterialTheme.typography.titleSmall,
                )

                val themeModes = ThemeMode.entries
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
                            Text(mode.label, maxLines = 1)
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

        item(key = "retention_storage_card") {
            SettingsSectionCard(
                title = "Data Retention & Cleanup",
                icon = Icons.Filled.Storage,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_retention_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Text("Delete Activity History", style = MaterialTheme.typography.bodyLarge)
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
                    Text("Delete All Application Data", style = MaterialTheme.typography.bodyLarge)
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

        item(key = "legal_about_card") {
            SettingsSectionCard(
                title = "Privacy & Application Info",
                icon = Icons.Filled.Lock,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { showPrivacyDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("privacy_policy_button"),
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
                        modifier = Modifier
                            .weight(1f)
                            .testTag("about_app_button"),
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
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit,
) {
    val securityColors = LocalSecurityColors.current

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = Modifier.fillMaxWidth(),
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            StatusBadge(label = statusLabel, tone = tone, showDot = false)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
