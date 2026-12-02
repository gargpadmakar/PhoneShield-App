package com.padmakar.phonesehield.ui.screens.reports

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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.padmakar.phonesehield.domain.model.SecurityReportSnapshot
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.ConfirmClearDialog
import com.padmakar.phonesehield.ui.components.EdgeToEdgeFullScreenDialog
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.components.formatFullSecurityTimestamp
import com.padmakar.phonesehield.ui.components.formatMonitoringDuration
import com.padmakar.phonesehield.ui.components.formatSecurityTimestamp
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SnapshotRowCard(
    snapshot: SecurityReportSnapshot,
    onOpenDetails: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val hasRisk = snapshot.suspiciousEventsCount > 0 || snapshot.intruderCapturesCount > 0

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetails)
            .testTag("snapshot_card_${snapshot.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = snapshot.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusBadge(
                            label = snapshot.postureLabel,
                            tone = if (hasRisk) BadgeTone.DANGER else BadgeTone.SUCCESS,
                            showDot = false,
                        )
                        StatusBadge(
                            label = snapshot.periodLabel,
                            tone = BadgeTone.INFO,
                            showDot = false,
                        )
                        if (snapshot.isAutoGenerated) {
                            StatusBadge(
                                label = "Auto",
                                tone = BadgeTone.STANDBY,
                                showDot = false,
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onShare,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("snapshot_share_${snapshot.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = "Share ${snapshot.title}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("snapshot_delete_${snapshot.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "Delete ${snapshot.title}",
                            tint = securityColors.alertRed,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Text(
                text = buildString {
                    append("${snapshot.totalEventsCount} events")
                    append(" • ${snapshot.unlockCount} unlocks")
                    append(" • ${snapshot.failedAuthCount} failed auth")
                    append(" • ${snapshot.intruderCapturesCount} photos")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Generated ${formatSecurityTimestamp(snapshot.generatedAtMillis)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Tap to inspect",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SnapshotDetailDialog(
    snapshot: SecurityReportSnapshot,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onDeleteConfirmed: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    val hasRisk = snapshot.suspiciousEventsCount > 0 || snapshot.intruderCapturesCount > 0
    var showDeleteConfirm by remember(snapshot.id) { mutableStateOf(false) }

    EdgeToEdgeFullScreenDialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("snapshot_detail_dialog"),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("close_snapshot_detail"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to reports",
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Audit Snapshot Report",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = formatFullSecurityTimestamp(snapshot.generatedAtMillis),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                HorizontalDivider(color = securityColors.cardBorder)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 620.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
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
                                    text = snapshot.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    StatusBadge(
                                        label = snapshot.postureLabel,
                                        tone = if (hasRisk) BadgeTone.DANGER else BadgeTone.SUCCESS,
                                    )
                                    StatusBadge(
                                        label = "${snapshot.periodLabel} Window",
                                        tone = BadgeTone.INFO,
                                        showDot = false,
                                    )
                                    if (snapshot.isAutoGenerated) {
                                        StatusBadge(
                                            label = "Daily Auto Archive",
                                            tone = BadgeTone.STANDBY,
                                            showDot = false,
                                        )
                                    }
                                }
                                if (snapshot.periodStartMillis > 0L) {
                                    Text(
                                        text = "Coverage: ${formatSecurityTimestamp(snapshot.periodStartMillis)} -> ${formatSecurityTimestamp(snapshot.generatedAtMillis)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        SnapshotMetricsGrid(snapshot = snapshot)

                        if (snapshot.summaryNotes.isNotBlank()) {
                            Card(
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                border = BorderStroke(1.dp, securityColors.cardBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "Audit Summary",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = snapshot.summaryNotes,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = securityColors.cardBorder)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = { showDeleteConfirm = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = securityColors.alertRed),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("detail_delete_snapshot"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Delete")
                    }
                    Button(
                        onClick = onShare,
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("detail_share_snapshot"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Export / Share")
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        ConfirmClearDialog(
            title = "Delete Audit Snapshot",
            message = "Remove \"${snapshot.title}\" from your saved audit archive? Raw activity events and intruder photos will remain untouched.",
            onConfirm = {
                showDeleteConfirm = false
                onDeleteConfirmed()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
}

@Composable
private fun SnapshotMetricsGrid(snapshot: SecurityReportSnapshot) {
    val rows = listOf(
        ("Total Events" to snapshot.totalEventsCount.toString()) to
            ("Successful Unlocks" to snapshot.unlockCount.toString()),
        ("Failed Auth" to snapshot.failedAuthCount.toString()) to
            ("Suspicious Total" to snapshot.suspiciousEventsCount.toString()),
        ("Screen ON / OFF" to "${snapshot.screenOnCount} / ${snapshot.screenOffCount}") to
            ("Intruder Photos" to snapshot.intruderCapturesCount.toString()),
        ("Tracked Apps" to snapshot.appUsageCount.toString()) to
            ("Monitoring Time" to formatMonitoringDuration(snapshot.monitoringDurationMillis)),
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { (left, right) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SnapshotStatTile(label = left.first, value = left.second, modifier = Modifier.weight(1f))
                SnapshotStatTile(label = right.first, value = right.second, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SnapshotStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
