package com.padmakar.phonesehield.ui.screens.dashboard

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.ui.components.AppUsageRecordRow
import com.padmakar.phonesehield.ui.components.EmptySecurityState
import com.padmakar.phonesehield.ui.components.ProtectionModuleCard
import com.padmakar.phonesehield.ui.components.SecurityEventRow
import com.padmakar.phonesehield.ui.components.SecurityMetricTile
import com.padmakar.phonesehield.ui.components.ShieldStatusHeroCard
import com.padmakar.phonesehield.ui.components.formatSecurityTimestamp
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

@Composable
fun DashboardScreen(
    onNavigateToHistory: () -> Unit,
    onNavigateToGallery: () -> Unit,
    onNavigateToReports: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val permissionHelper = remember(context) { PermissionStatusChecker(context) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val securityColors = LocalSecurityColors.current

    LifecycleResumeEffect(Unit) {
        viewModel.refreshPermissionsAndUsage()
        onPauseOrDispose { }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        viewModel.refreshPermissionsAndUsage()
        viewModel.toggleMonitoring()
    }

    when (val state = uiState) {
        DashboardUiState.Loading -> {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.testTag("dashboard_loading"))
            }
        }

        is DashboardUiState.Ready -> {
            val overview = state.overview
            val summary = overview.summary

            LazyColumn(
                modifier = modifier
                    .fillMaxSize()
                    .testTag("dashboard_screen"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "hero_card") {
                    ShieldStatusHeroCard(
                        summary = summary,
                        isMonitoringActive = state.isServiceRunning,
                        monitoringDurationMillis = state.liveMonitoringDurationMillis,
                        onToggleMonitoring = {
                            if (!state.isServiceRunning &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !overview.permissions.hasNotificationPermission
                            ) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.toggleMonitoring()
                            }
                        },
                    )
                }

                state.monitoringErrorMessage?.let { errorMsg ->
                    item(key = "monitoring_error") {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = securityColors.alertRedContainer),
                            border = BorderStroke(1.dp, securityColors.alertRed),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = errorMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = securityColors.alertRed,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::dismissError) {
                                    Text("Dismiss")
                                }
                            }
                        }
                    }
                }

                item(key = "metrics_grid") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SecurityMetricTile(
                                title = "Device Events",
                                value = summary.totalEventsCount.toString(),
                                icon = Icons.Filled.History,
                                accentColor = securityColors.statusGreen,
                                subtitle = "${summary.screenOnCount} ON • ${summary.screenOffCount} OFF",
                                onClick = onNavigateToHistory,
                                testTag = "metric_total_events",
                                modifier = Modifier.weight(1f),
                            )
                            SecurityMetricTile(
                                title = "Failed Auth",
                                value = summary.failedAuthCount.toString(),
                                icon = Icons.Filled.GppMaybe,
                                accentColor = if (summary.failedAuthCount > 0) {
                                    securityColors.alertRed
                                } else {
                                    securityColors.statusGreen
                                },
                                subtitle = if (overview.permissions.isDeviceAdminActive) {
                                    "Admin active"
                                } else {
                                    "Admin off"
                                },
                                onClick = onNavigateToHistory,
                                testTag = "metric_suspicious_events",
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SecurityMetricTile(
                                title = "Unlocks",
                                value = summary.unlockCount.toString(),
                                icon = Icons.Filled.LockOpen,
                                accentColor = MaterialTheme.colorScheme.primary,
                                subtitle = "Verified unlocks",
                                onClick = onNavigateToHistory,
                                testTag = "metric_unlocks",
                                modifier = Modifier.weight(1f),
                            )
                            SecurityMetricTile(
                                title = "Intruder Photos",
                                value = summary.intruderPhotoCount.toString(),
                                icon = Icons.Filled.CameraAlt,
                                accentColor = if (summary.unreviewedPhotoCount > 0) {
                                    securityColors.alertRed
                                } else {
                                    securityColors.standbyAmber
                                },
                                subtitle = if (summary.unreviewedPhotoCount > 0) {
                                    "${summary.unreviewedPhotoCount} unreviewed"
                                } else {
                                    "App-private vault"
                                },
                                onClick = onNavigateToGallery,
                                testTag = "metric_captures",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                item(key = "last_suspicious_card") {
                    val lastSuspicious = summary.lastSuspiciousEvent
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("last_suspicious_card"),
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(
                            containerColor = if (lastSuspicious != null) {
                                securityColors.alertRedContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (lastSuspicious != null) securityColors.alertRed.copy(alpha = 0.5f)
                            else securityColors.cardBorder,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (lastSuspicious != null) Icons.Filled.Warning else Icons.Filled.Shield,
                                contentDescription = "Last suspicious activity",
                                tint = if (lastSuspicious != null) securityColors.alertRed else securityColors.statusGreen,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Last Suspicious Activity",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (lastSuspicious != null) {
                                        "${lastSuspicious.title} • ${formatSecurityTimestamp(lastSuspicious.timestampMillis)}"
                                    } else {
                                        "No suspicious events or intruder photos recorded."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                item(key = "app_usage_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Today's App Usage",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        TextButton(
                            onClick = onNavigateToReports,
                            modifier = Modifier.testTag("dashboard_view_usage_reports"),
                        ) {
                            Text("Full Usage")
                        }
                    }
                }

                if (!overview.permissions.hasUsageAccess) {
                    item(key = "usage_permission_card") {
                        Card(
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            border = BorderStroke(1.dp, securityColors.cardBorder),
                            modifier = Modifier.testTag("dashboard_usage_permission_card"),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.QueryStats,
                                        contentDescription = "Usage Access",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "Usage Access Permission Required",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = "Android requires explicit Usage Access permission to summarize app usage intervals via UsageStatsManager. Real-time keylogging or unrestricted background app spying is not used.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(
                                    onClick = {
                                        context.startActivity(permissionHelper.createUsageAccessSettingsIntent())
                                    },
                                    modifier = Modifier.testTag("dashboard_grant_usage_access"),
                                ) {
                                    Text("Open Usage Access Settings")
                                }
                            }
                        }
                    }
                } else if (overview.topAppUsage.isEmpty()) {
                    item(key = "usage_empty") {
                        Card(
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            border = BorderStroke(1.dp, securityColors.cardBorder),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "No foreground app usage intervals reported today.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedButton(onClick = viewModel::refreshPermissionsAndUsage) {
                                    Text("Refresh")
                                }
                            }
                        }
                    }
                } else {
                    items(
                        items = overview.topAppUsage,
                        key = { "usage_${it.packageName}" },
                    ) { record ->
                        AppUsageRecordRow(record = record)
                    }
                }

                item(key = "modules_header") {
                    Text(
                        text = stringResource(R.string.dashboard_modules_header),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                items(
                    items = overview.modules,
                    key = { it.id },
                ) { module ->
                    ProtectionModuleCard(module = module)
                }

                item(key = "recent_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.dashboard_recent_header),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        TextButton(
                            onClick = onNavigateToHistory,
                            modifier = Modifier.testTag("dashboard_view_all_history"),
                        ) {
                            Text(stringResource(R.string.dashboard_view_all))
                        }
                    }
                }

                if (overview.recentEvents.isEmpty()) {
                    item(key = "recent_empty") {
                        EmptySecurityState(
                            title = "No Activity Logged Yet",
                            body = "Start device monitoring above to capture real Screen ON, Screen OFF, and Unlock events in Room.",
                            icon = Icons.Filled.Shield,
                            badgeLabel = "0 Events",
                            testTag = "dashboard_recent_empty",
                        )
                    }
                } else {
                    items(
                        items = overview.recentEvents,
                        key = { "recent_${it.id}" },
                    ) { event ->
                        SecurityEventRow(
                            event = event,
                            onAcknowledge = viewModel::acknowledgeEvent,
                            onClick = onNavigateToHistory,
                        )
                    }
                }
            }
        }
    }
}
