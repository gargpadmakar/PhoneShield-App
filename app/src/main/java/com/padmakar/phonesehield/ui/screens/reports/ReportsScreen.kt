package com.padmakar.phonesehield.ui.screens.reports

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Addchart
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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
import com.padmakar.phonesehield.ui.components.ConfirmClearDialog
import com.padmakar.phonesehield.ui.components.EmptySecurityState
import com.padmakar.phonesehield.ui.components.PeriodScreenTimeCard
import com.padmakar.phonesehield.ui.components.SecurityBreakdownBarChart
import com.padmakar.phonesehield.ui.components.SecurityTrendChart
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReportsScreen(
    modifier: Modifier = Modifier,
    onNavigateToScreenTime: () -> Unit = {},
    viewModel: ReportsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val permissionHelper = remember(context) { PermissionStatusChecker(context) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val securityColors = LocalSecurityColors.current
    val fontScale = LocalDensity.current.fontScale
    var pendingDeleteSnapshot by remember { mutableStateOf<SecurityReportSnapshot?>(null) }

    val shareSnapshot: (SecurityReportSnapshot) -> Unit = { snapshot ->
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "PhoneShield Audit: ${snapshot.title}")
            putExtra(Intent.EXTRA_TEXT, viewModel.formatShareableAuditText(snapshot))
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share Audit Snapshot"))
    }

    LaunchedEffect(uiState.statusMessage) {
        if (uiState.statusMessage != null) {
            delay(4_000L)
            viewModel.dismissStatusMessage()
        }
    }

    var skipInitialResume by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        if (skipInitialResume) {
            skipInitialResume = false
        } else {
            viewModel.refreshUsageStats()
        }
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

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPad = if (maxWidth >= 600.dp) 24.dp else 16.dp
        val isExpanded = maxWidth >= 840.dp
        val isTwoColCards = maxWidth >= 760.dp
        val useWrappedPeriodChips = maxWidth < 340.dp || fontScale >= 1.35f
        val listState = rememberLazyListState()

        LaunchedEffect(listState, uiState.pagedSnapshots.size, uiState.hasMoreSnapshots) {
            if (!uiState.hasMoreSnapshots || uiState.pagedSnapshots.isEmpty()) return@LaunchedEffect
            snapshotFlow {
                val layoutInfo = listState.layoutInfo
                val totalItems = layoutInfo.totalItemsCount
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible to totalItems
            }
                .distinctUntilChanged()
                .collect { (lastVisible, totalItems) ->
                    if (totalItems > 0 && lastVisible >= totalItems - 3) {
                        viewModel.loadMoreSnapshots()
                    }
                }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("reports_screen"),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = 12.dp,
                bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "period_selector") {
                val periods = ReportPeriod.entries
                if (useWrappedPeriodChips) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reports_period_selector"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        periods.forEach { period ->
                            FilterChip(
                                selected = uiState.selectedPeriod == period,
                                onClick = { viewModel.selectPeriod(period) },
                                label = { Text(period.label) },
                                modifier = Modifier.testTag("report_period_${period.name.lowercase()}"),
                            )
                        }
                    }
                } else {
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
                                Text(
                                    text = period.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (isExpanded) {
                item(key = "charts_pair") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        BreakdownReportCard(
                            periodLabel = uiState.selectedPeriod.label,
                            periodEventsCount = periodEvents.size,
                            intruderCount = intruderCount,
                            unlockCount = unlockCount,
                            screenOnCount = screenOnCount,
                            screenOffCount = screenOffCount,
                            failedAuthCount = failedAuthCount,
                            isSaving = uiState.isSaving,
                            onSaveSnapshot = viewModel::saveReportSnapshot,
                            modifier = Modifier.weight(1f),
                        )
                        TrendReportCard(
                            dailyTrends = overview.dailyTrends,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                item(key = "activity_breakdown_card") {
                    BreakdownReportCard(
                        periodLabel = uiState.selectedPeriod.label,
                        periodEventsCount = periodEvents.size,
                        intruderCount = intruderCount,
                        unlockCount = unlockCount,
                        screenOnCount = screenOnCount,
                        screenOffCount = screenOffCount,
                        failedAuthCount = failedAuthCount,
                        isSaving = uiState.isSaving,
                        onSaveSnapshot = viewModel::saveReportSnapshot,
                    )
                }

                item(key = "trend_chart_card") {
                    TrendReportCard(dailyTrends = overview.dailyTrends)
                }
            }

            item(key = "usage_header") {
                Text(
                    text = "Screen Time & App Usage (${uiState.selectedPeriod.label})",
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
                item(key = "reports_screen_time_summary") {
                    PeriodScreenTimeCard(
                        periodLabel = uiState.selectedPeriod.label,
                        totalScreenTimeMillis = overview.totalPeriodScreenTimeMillis,
                        dailyPoints = overview.dailyScreenTime,
                        topApp = overview.appUsage.firstOrNull(),
                        apps = overview.appUsage,
                        unlockCount = maxOf(unlockCount, uiState.osUnlockCount),
                        trackedAppsCount = overview.appUsage.size,
                        onClick = onNavigateToScreenTime,
                    )
                }
                val pagedUsage = uiState.pagedAppUsage
                if (isTwoColCards) {
                    val usagePairs = pagedUsage.chunked(2)
                    items(
                        items = usagePairs,
                        key = { pair -> "report_usage_pair_${pair.joinToString("_") { it.packageName }}" },
                    ) { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            pair.forEach { record ->
                                AppUsageRecordRow(
                                    record = record,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    items(
                        items = pagedUsage,
                        key = { "report_usage_${it.packageName}" },
                    ) { record ->
                        AppUsageRecordRow(record = record)
                    }
                }
                item(key = "reports_usage_pagination_footer") {
                    ReportsPaginationFooter(
                        shownCount = pagedUsage.size,
                        totalCount = overview.appUsage.size,
                        itemLabel = "apps",
                        hasMore = uiState.hasMoreAppUsage,
                        pageIncrement = ReportsViewModel.USAGE_PAGE_SIZE,
                        onLoadMore = viewModel::loadMoreAppUsage,
                        buttonTag = "reports_usage_load_more_button",
                    )
                }
            }

            item(key = "snapshots_header") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Saved Audit Snapshots (${overview.snapshots.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .padding(end = 8.dp),
                    )
                    FilledTonalButton(
                        onClick = { viewModel.saveReportSnapshot() },
                        enabled = !uiState.isSaving,
                        modifier = Modifier.testTag("snapshots_quick_save_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Addchart,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Save ${uiState.selectedPeriod.label}")
                    }
                }
            }

            if (uiState.statusMessage != null) {
                item(key = "reports_status_banner") {
                    AnimatedVisibility(visible = uiState.statusMessage != null) {
                        Card(
                            shape = MaterialTheme.shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = securityColors.statusGreenContainer),
                            border = BorderStroke(1.dp, securityColors.statusGreen.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reports_status_banner"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = securityColors.statusGreen,
                                )
                                Text(
                                    text = uiState.statusMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = viewModel::dismissStatusMessage,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Dismiss notification",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (overview.snapshots.isEmpty()) {
                item(key = "reports_empty") {
                    EmptySecurityState(
                        title = stringResource(R.string.reports_empty_title),
                        body = stringResource(R.string.reports_empty_body),
                        icon = Icons.Filled.Assessment,
                        badgeLabel = "0 Snapshots Archived",
                        testTag = "reports_empty_state",
                        actionLabel = stringResource(R.string.reports_generate_snapshot),
                        onAction = { viewModel.saveReportSnapshot() },
                        actionEnabled = !uiState.isSaving,
                        actionTestTag = "reports_empty_save_snapshot_button",
                    )
                }
            } else {
                val pagedSnapshots = uiState.pagedSnapshots
                if (isTwoColCards) {
                    val snapshotPairs = pagedSnapshots.chunked(2)
                    items(
                        items = snapshotPairs,
                        key = { pair -> "snap_pair_${pair.joinToString("_") { it.id.toString() }}" },
                    ) { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            pair.forEach { snapshot ->
                                SnapshotRowCard(
                                    snapshot = snapshot,
                                    onOpenDetails = { viewModel.openSnapshotDetails(snapshot) },
                                    onShare = { shareSnapshot(snapshot) },
                                    onDelete = { pendingDeleteSnapshot = snapshot },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    items(
                        items = pagedSnapshots,
                        key = { "snap_${it.id}" },
                    ) { snapshot ->
                        SnapshotRowCard(
                            snapshot = snapshot,
                            onOpenDetails = { viewModel.openSnapshotDetails(snapshot) },
                            onShare = { shareSnapshot(snapshot) },
                            onDelete = { pendingDeleteSnapshot = snapshot },
                        )
                    }
                }
                item(key = "reports_snapshots_pagination_footer") {
                    ReportsPaginationFooter(
                        shownCount = pagedSnapshots.size,
                        totalCount = overview.snapshots.size,
                        itemLabel = "snapshots",
                        hasMore = uiState.hasMoreSnapshots,
                        pageIncrement = ReportsViewModel.SNAPSHOTS_PAGE_SIZE,
                        onLoadMore = viewModel::loadMoreSnapshots,
                        buttonTag = "reports_snapshots_load_more_button",
                    )
                }
            }
        }
    }

    val detailSnapshot = uiState.selectedSnapshot
    if (detailSnapshot != null) {
        SnapshotDetailDialog(
            snapshot = detailSnapshot,
            onDismiss = viewModel::closeSnapshotDetails,
            onShare = { shareSnapshot(detailSnapshot) },
            onDeleteConfirmed = { viewModel.deleteSnapshot(detailSnapshot.id) },
        )
    }

    val deleteTarget = pendingDeleteSnapshot
    if (deleteTarget != null) {
        ConfirmClearDialog(
            title = "Delete Audit Snapshot",
            message = "Remove \"${deleteTarget.title}\" from your saved audit archive? Raw activity events and intruder photos will remain untouched.",
            onConfirm = {
                pendingDeleteSnapshot = null
                viewModel.deleteSnapshot(deleteTarget.id)
            },
            onDismiss = { pendingDeleteSnapshot = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BreakdownReportCard(
    periodLabel: String,
    periodEventsCount: Int,
    intruderCount: Int,
    unlockCount: Int,
    screenOnCount: Int,
    screenOffCount: Int,
    failedAuthCount: Int,
    isSaving: Boolean,
    onSaveSnapshot: () -> Unit,
    modifier: Modifier = Modifier,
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
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.padding(end = 8.dp)) {
                    Text(
                        text = "$periodLabel Security Breakdown",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "$periodEventsCount events • $intruderCount intruder photos",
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

            if (periodEventsCount == 0 && intruderCount == 0) {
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
                onClick = onSaveSnapshot,
                enabled = !isSaving,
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

@Composable
private fun TrendReportCard(
    dailyTrends: List<com.padmakar.phonesehield.domain.model.DailyTrendPoint>,
    modifier: Modifier = Modifier,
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Authentication & Screen Trends",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            SecurityTrendChart(points = dailyTrends)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportsPaginationFooter(
    shownCount: Int,
    totalCount: Int,
    itemLabel: String,
    hasMore: Boolean,
    pageIncrement: Int,
    onLoadMore: () -> Unit,
    buttonTag: String,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Showing $shownCount of $totalCount $itemLabel",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
        if (hasMore) {
            OutlinedButton(
                onClick = onLoadMore,
                modifier = Modifier.testTag(buttonTag),
            ) {
                Text("Load More (+$pageIncrement)")
            }
        }
    }
}
