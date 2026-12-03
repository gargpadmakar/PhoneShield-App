package com.padmakar.phonesehield.ui.screens.edr

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.padmakar.phonesehield.domain.model.AppExecutionState
import com.padmakar.phonesehield.domain.model.AppNetworkBaseline
import com.padmakar.phonesehield.domain.model.BaselinePhase
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.NetworkAnomaly
import com.padmakar.phonesehield.domain.model.NetworkDataSample
import com.padmakar.phonesehield.domain.model.NetworkGuardSummary
import com.padmakar.phonesehield.domain.model.formatNetworkBytes
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.components.formatSecurityTimestamp
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DataGuardOverviewCard(
    summary: NetworkGuardSummary,
    hasUsageAccess: Boolean,
    isSampling: Boolean,
    onRunSampleSweep: () -> Unit,
    onGrantUsageAccess: () -> Unit,
    onAcknowledgeAllAnomalies: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val progress = if (summary.requiredLearningDays > 0) {
        (summary.learningProgressDays.toFloat() / summary.requiredLearningDays.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            width = 1.dp,
            color = if (summary.unacknowledgedAnomaliesCount > 0) {
                securityColors.alertRed.copy(alpha = 0.45f)
            } else {
                securityColors.cardBorder
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("data_guard_overview_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        imageVector = Icons.Filled.CellTower,
                        contentDescription = "Behavioral Data Guard",
                        tint = if (summary.unacknowledgedAnomaliesCount > 0) {
                            securityColors.alertRed
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                    Text(
                        text = "App Data Guard (Inbound & Outbound)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                val badgeTone = when {
                    !hasUsageAccess -> BadgeTone.STANDBY
                    summary.unacknowledgedAnomaliesCount > 0 -> BadgeTone.DANGER
                    summary.isGuardActive -> BadgeTone.SUCCESS
                    else -> BadgeTone.INFO
                }
                val badgeLabel = when {
                    !hasUsageAccess -> "Permission Needed"
                    summary.unacknowledgedAnomaliesCount > 0 -> "${summary.unacknowledgedAnomaliesCount} Anomalies"
                    summary.isGuardActive -> "Active Guard"
                    else -> "Day ${summary.learningProgressDays}/${summary.requiredLearningDays} Learning"
                }
                StatusBadge(
                    label = badgeLabel,
                    tone = badgeTone,
                    showDot = summary.unacknowledgedAnomaliesCount > 0 || summary.isGuardActive,
                )
            }

            if (!hasUsageAccess) {
                Text(
                    text = "Grant Usage Access so PhoneShield can inspect per-app Outbound (Tx / upload) and Inbound (Rx / download) buckets via Android NetworkStatsManager across foreground, background, and killed/dormant states.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onGrantUsageAccess,
                    modifier = Modifier.testTag("data_guard_grant_usage_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.QueryStats,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Grant Usage Access")
                }
            } else {
                Text(
                    text = if (summary.isGuardActive) {
                        "${summary.baselinedAppsCount} app(s) completed the ${summary.requiredLearningDays}-day behavioral baseline (${summary.monitoredAppsCount} tracked, ${summary.totalSamplesCollected} samples). Both Outbound (Tx) and Inbound (Rx) spikes in background/killed states are flagged automatically."
                    } else {
                        "Learning multi-day Inbound (Rx) & Outbound (Tx) baselines (Day ${summary.learningProgressDays} of ${summary.requiredLearningDays}). After ${summary.requiredLearningDays} days and 6+ samples per app, unusual background or killed-state traffic is flagged."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                LinearProgressIndicator(
                    progress = { progress },
                    color = if (summary.isGuardActive) securityColors.statusGreen else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )

                val lastSweepLabel = summary.lastSweepMillis?.let {
                    "Last telemetry sample: ${formatSecurityTimestamp(it)}"
                } ?: "Tap Sample Telemetry Now to record initial per-app baseline."
                Text(
                    text = lastSweepLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onRunSampleSweep,
                        enabled = !isSampling,
                        modifier = Modifier.testTag("data_guard_sample_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DataUsage,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(if (isSampling) "Sampling…" else "Sample Telemetry Now")
                    }

                    if (summary.unacknowledgedAnomaliesCount > 0) {
                        OutlinedButton(
                            onClick = onAcknowledgeAllAnomalies,
                            modifier = Modifier.testTag("data_guard_ack_all_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DoneAll,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Acknowledge All")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkAnomalyCard(
    anomaly: NetworkAnomaly,
    onAcknowledge: () -> Unit,
    onInspectApp: () -> Unit,
    onAllowlistApp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val isCritical = anomaly.severity == EventSeverity.CRITICAL

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = if (anomaly.isAcknowledged) {
                MaterialTheme.colorScheme.surfaceContainer
            } else {
                securityColors.alertRedContainer.copy(alpha = 0.55f)
            },
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (anomaly.isAcknowledged) {
                securityColors.cardBorder
            } else {
                securityColors.alertRed.copy(alpha = 0.5f)
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("network_anomaly_card_${anomaly.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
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
                        imageVector = if (anomaly.isAcknowledged) Icons.Filled.Shield else Icons.Filled.Warning,
                        contentDescription = anomaly.severity.displayName,
                        tint = if (anomaly.isAcknowledged) securityColors.statusGreen else securityColors.alertRed,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = anomaly.appName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${anomaly.packageName} • ${formatSecurityTimestamp(anomaly.detectedAtMillis)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                StatusBadge(
                    label = "${anomaly.stateAtTransmission.label} • ${anomaly.direction.label} • ${if (isCritical) "Critical" else anomaly.severity.displayName}",
                    tone = if (anomaly.isAcknowledged) BadgeTone.SUCCESS else BadgeTone.DANGER,
                    showDot = !anomaly.isAcknowledged,
                )
            }

            Text(
                text = anomaly.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Outbound (Tx ↑): ${formatNetworkBytes(anomaly.observedTxBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (anomaly.observedTxBytes > 0L) securityColors.alertRed else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Avg: ${formatNetworkBytes(anomaly.baselineMeanTxBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Inbound (Rx ↓): ${formatNetworkBytes(anomaly.observedRxBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (anomaly.observedRxBytes > 0L) securityColors.alertRed else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Avg: ${formatNetworkBytes(anomaly.baselineMeanRxBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!anomaly.isAcknowledged) {
                    OutlinedButton(
                        onClick = onAcknowledge,
                        modifier = Modifier.testTag("network_anomaly_ack_${anomaly.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Acknowledge")
                    }
                }
                OutlinedButton(
                    onClick = onInspectApp,
                    modifier = Modifier.testTag("network_anomaly_inspect_${anomaly.id}"),
                ) {
                    Text("App Details")
                }
                TextButton(
                    onClick = onAllowlistApp,
                    modifier = Modifier.testTag("network_anomaly_allowlist_${anomaly.id}"),
                ) {
                    Text("Allowlist App")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppNetworkBaselineCard(
    baseline: AppNetworkBaseline,
    onClick: () -> Unit,
    onToggleAllowlist: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val tone = when {
        baseline.isAllowlisted -> BadgeTone.SUCCESS
        baseline.phase == BaselinePhase.ACTIVE_GUARD -> BadgeTone.SUCCESS
        else -> BadgeTone.INFO
    }
    val statusLabel = when {
        baseline.isAllowlisted -> "Allowlisted"
        baseline.phase == BaselinePhase.ACTIVE_GUARD -> "Active Guard"
        else -> "Learning ${baseline.distinctDaysCount}/${AppNetworkBaseline.REQUIRED_LEARNING_DAYS}d"
    }

    val hasKilledTraffic = !baseline.isAllowlisted &&
        (baseline.lastKilledTxBytes > 0L || baseline.lastKilledRxBytes > 0L)

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            width = 1.dp,
            color = if (hasKilledTraffic) {
                securityColors.standbyAmber.copy(alpha = 0.55f)
            } else {
                securityColors.cardBorder
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("network_baseline_card_${baseline.packageName}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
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
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (baseline.isAllowlisted) Icons.Filled.VerifiedUser else Icons.Filled.Apps,
                            contentDescription = baseline.appName,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column {
                        Text(
                            text = baseline.appName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${baseline.packageName} • ${baseline.sampleCount} samples",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                StatusBadge(
                    label = statusLabel,
                    tone = tone,
                    showDot = baseline.phase == BaselinePhase.ACTIVE_GUARD && !baseline.isAllowlisted,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Outbound (Tx ↑)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MetricChip(
                        label = "Killed: ${formatNetworkBytes(baseline.lastKilledTxBytes)}",
                        highlight = baseline.lastKilledTxBytes > 0L && !baseline.isAllowlisted,
                    )
                    MetricChip(
                        label = "Bg: ${formatNetworkBytes(baseline.lastBackgroundTxBytes)}",
                        highlight = false,
                    )
                    MetricChip(
                        label = "Fg: ${formatNetworkBytes(baseline.lastForegroundTxBytes)}",
                        highlight = false,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Inbound (Rx ↓)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MetricChip(
                        label = "Killed: ${formatNetworkBytes(baseline.lastKilledRxBytes)}",
                        highlight = baseline.lastKilledRxBytes > 0L && !baseline.isAllowlisted,
                    )
                    MetricChip(
                        label = "Bg: ${formatNetworkBytes(baseline.lastBackgroundRxBytes)}",
                        highlight = false,
                    )
                    MetricChip(
                        label = "Fg: ${formatNetworkBytes(baseline.lastForegroundRxBytes)}",
                        highlight = false,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "Learned avg — Out: Bg ${formatNetworkBytes(baseline.meanBackgroundTxBytes.toLong())} / Killed ${formatNetworkBytes(baseline.meanKilledTxBytes.toLong())} • In: Bg ${formatNetworkBytes(baseline.meanBackgroundRxBytes.toLong())} / Killed ${formatNetworkBytes(baseline.meanKilledRxBytes.toLong())}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .align(Alignment.CenterVertically),
                )
                TextButton(
                    onClick = onToggleAllowlist,
                    modifier = Modifier.testTag("network_baseline_allowlist_${baseline.packageName}"),
                ) {
                    Text(if (baseline.isAllowlisted) "Unblock Guard" else "Allowlist")
                }
            }
        }
    }
}

@Composable
private fun MetricChip(
    label: String,
    highlight: Boolean,
) {
    val securityColors = LocalSecurityColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (highlight) securityColors.standbyAmber.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (highlight) securityColors.standbyAmber.copy(alpha = 0.45f) else securityColors.cardBorder,
        ),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlight) securityColors.standbyAmber else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppNetworkSamplesDialog(
    baseline: AppNetworkBaseline,
    samples: List<NetworkDataSample>,
    onDismiss: () -> Unit,
    onToggleAllowlist: () -> Unit,
    onOpenSystemAppInfo: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = baseline.appName,
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = baseline.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Phase: ${baseline.phase.label} (${baseline.distinctDaysCount}/${AppNetworkBaseline.REQUIRED_LEARNING_DAYS} days, ${baseline.sampleCount} samples)\nTotal Learned — Outbound (Tx): ${formatNetworkBytes(baseline.totalLearnedTxBytes)} • Inbound (Rx): ${formatNetworkBytes(baseline.totalLearnedRxBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(color = securityColors.cardBorder)

                if (samples.isEmpty()) {
                    Text(
                        text = "No non-zero inbound or outbound windows recorded for this app yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            items = samples,
                            key = { "sample_${it.id}_${it.windowEndMillis}" },
                        ) { sample ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, securityColors.cardBorder),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = formatSecurityTimestamp(sample.windowEndMillis),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        StatusBadge(
                                            label = sample.dominantState.label,
                                            tone = when (sample.dominantState) {
                                                AppExecutionState.KILLED -> BadgeTone.DANGER
                                                AppExecutionState.BACKGROUND -> BadgeTone.STANDBY
                                                AppExecutionState.FOREGROUND -> BadgeTone.INFO
                                            },
                                        )
                                    }
                                    Text(
                                        text = "Outbound (Tx ↑): Killed ${formatNetworkBytes(sample.killedStateTxBytes)} • Bg ${formatNetworkBytes(sample.backgroundTxBytes)} • Fg ${formatNetworkBytes(sample.foregroundTxBytes)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "Inbound (Rx ↓): Killed ${formatNetworkBytes(sample.killedStateRxBytes)} • Bg ${formatNetworkBytes(sample.backgroundRxBytes)} • Fg ${formatNetworkBytes(sample.foregroundRxBytes)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "Wi-Fi (Out/In): ${formatNetworkBytes(sample.wifiTxBytes)} / ${formatNetworkBytes(sample.wifiRxBytes)} • Mobile (Out/In): ${formatNetworkBytes(sample.mobileTxBytes)} / ${formatNetworkBytes(sample.mobileRxBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onToggleAllowlist) {
                    Text(if (baseline.isAllowlisted) "Re-enable Guard" else "Allowlist")
                }
                TextButton(onClick = onOpenSystemAppInfo) {
                    Text("App Info")
                }
            }
        },
    )
}
