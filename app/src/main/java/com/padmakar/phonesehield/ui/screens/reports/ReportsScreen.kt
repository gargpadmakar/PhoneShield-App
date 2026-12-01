package com.padmakar.phonesehield.ui.screens.reports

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
import androidx.compose.material.icons.filled.Addchart
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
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
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.ReportPeriod
import com.padmakar.phonesehield.domain.model.SecurityReportSnapshot
import com.padmakar.phonesehield.ui.components.AppUsageRecordRow
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.BarDatum
import com.padmakar.phonesehield.ui.components.EmptySecurityState
import com.padmakar.phonesehield.ui.components.SecurityBreakdownBarChart
import com.padmakar.phonesehield.ui.components.SecurityTrendChart
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.components.formatSecurityTimestamp
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    modifier: Modifier = Modifier,
    viewModel: ReportsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val permissionHelper = remember(context) { PermissionStatusChecker(context) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val securityColors = LocalSecurityColors.current

    LifecycleResumeEffect(Unit) {
        viewModel.refreshUsageStats()
        onPauseOrDispose { }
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

    val overview = uiState.overview
    val periodEvents = overview.periodEvents
    val unlockCount = periodEvents.count { it.eventType == EventType.DEVICE_UNLOCK }
    val failedAuthCount = periodEvents.count { it.eventType == EventType.FAILED_AUTH }
    val screenOnCount = periodEvents.count { it.eventType == EventType.SCREEN_ON }
    val screenOffCount = periodEvents.count { it.eventType == EventType.SCREEN_OFF }
    val intruderCount = overview.photos.size

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("reports_screen"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "period_selector") {
            val periods = ReportPeriod.entries
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reports_period_selector"),
            ) {
                periods.forEachIndexed { index, period ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = periods.size,
                        ),
                        onClick = { viewModel.selectPeriod(period) },
                        selected = uiState.selectedPeriod == period,
                        modifier = Modifier.testTag("report_period_${period.name.lowercase()}"),
                    ) {
                        Text(period.label)
                    }
                }
            }
        }

        item(key = "activity_breakdown_card") {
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
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "${uiState.selectedPeriod.label} Security Breakdown",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${periodEvents.size} events • $intruderCount intruder photos",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusBadge(
                            label = if (failedAuthCount > 0 || intruderCount > 0) "Alerts" else "Clean",
                            tone = if (failedAuthCount > 0 || intruderCount > 0) BadgeTone.DANGER else BadgeTone.SUCCESS,
                            showDot = false,
                        )
                    }

                    if (periodEvents.isEmpty() && intruderCount == 0) {
                        Text(
                            text = "No events recorded for this period yet. Start monitoring to populate unlock, screen, and failed-auth charts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        SecurityBreakdownBarChart(
                            bars = listOf(
                                BarDatum("Successful Unlocks", unlockCount, securityColors.statusGreen),
                                BarDatum("Screen ON", screenOnCount, MaterialTheme.colorScheme.primary),
                                BarDatum("Screen OFF", screenOffCount, securityColors.standbyAmber),
                                BarDatum("Failed Auth", failedAuthCount, securityColors.alertRed),
                                BarDatum("Intruder Photos", intruderCount, securityColors.alertRed),
                            )
                        )
                    }

                    Button(
                        onClick = viewModel::saveReportSnapshot,
                        enabled = !uiState.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("generate_snapshot_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Addchart,
                            contentDescription = null,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(stringResource(R.string.reports_generate_snapshot))
                    }
                }
            }
        }

        item(key = "trend_chart_card") {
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
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Authentication & Screen Trends",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    SecurityTrendChart(points = overview.dailyTrends)
                }
            }
        }

        item(key = "usage_header") {
            Text(
                text = "Application Usage (${uiState.selectedPeriod.label})",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        if (!uiState.hasUsageAccess) {
            item(key = "usage_denied") {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, securityColors.cardBorder),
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
                                contentDescription = "Usage access required",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Usage Access Not Granted",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = "Grant Usage Access to view foreground application usage summaries from Android UsageStatsManager.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = {
                                context.startActivity(permissionHelper.createUsageAccessSettingsIntent())
                            },
                            modifier = Modifier.testTag("reports_grant_usage_access"),
                        ) {
                            Text("Open Usage Access Settings")
                        }
                    }
                }
            }
        } else if (overview.appUsage.isEmpty()) {
            item(key = "usage_empty") {
                EmptySecurityState(
                    title = "No App Usage Recorded",
                    body = "No foreground app usage intervals were returned for this period.",
                    icon = Icons.Filled.QueryStats,
                )
            }
        } else {
            items(
                items = overview.appUsage.take(10),
                key = { "report_usage_${it.packageName}" },
            ) { record ->
                AppUsageRecordRow(record = record)
            }
        }

        item(key = "snapshots_header") {
            Text(
                text = "Saved Audit Snapshots",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        if (overview.snapshots.isEmpty()) {
            item(key = "reports_empty") {
                EmptySecurityState(
                    title = stringResource(R.string.reports_empty_title),
                    body = stringResource(R.string.reports_empty_body),
                    icon = Icons.Filled.Assessment,
                    badgeLabel = "0 Snapshots Archived",
                    testTag = "reports_empty_state",
                )
            }
        } else {
            items(
                items = overview.snapshots,
                key = { "snap_${it.id}" },
            ) { snapshot ->
                SnapshotRowCard(snapshot = snapshot)
            }
        }
    }
}

@Composable
private fun SnapshotRowCard(snapshot: SecurityReportSnapshot) {
    val securityColors = LocalSecurityColors.current
    val hasRisk = snapshot.suspiciousEventsCount > 0 || snapshot.intruderCapturesCount > 0

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("snapshot_card_${snapshot.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = snapshot.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge(
                    label = snapshot.postureLabel,
                    tone = if (hasRisk) BadgeTone.DANGER else BadgeTone.SUCCESS,
                    showDot = false,
                )
            }

            Text(
                text = "${snapshot.totalEventsCount} events • ${snapshot.suspiciousEventsCount} suspicious • ${snapshot.intruderCapturesCount} photos",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = "Generated ${formatSecurityTimestamp(snapshot.generatedAtMillis)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
