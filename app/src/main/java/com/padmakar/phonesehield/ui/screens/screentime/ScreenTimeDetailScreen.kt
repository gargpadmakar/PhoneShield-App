package com.padmakar.phonesehield.ui.screens.screentime

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.domain.model.AppUsageSessionLog
import com.padmakar.phonesehield.domain.model.ReportPeriod
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.DigitalWellbeingDonutChart
import com.padmakar.phonesehield.ui.components.EmptySecurityState
import com.padmakar.phonesehield.ui.components.ScreenTimeDonutSegment
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.components.formatSecurityTimestamp
import com.padmakar.phonesehield.ui.components.formatUsageDuration
import com.padmakar.phonesehield.ui.components.formatWellbeingDuration
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val sessionTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss", Locale.getDefault())

private val sessionDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM dd", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScreenTimeDetailScreen(
    modifier: Modifier = Modifier,
    viewModel: ScreenTimeDetailViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val permissionHelper = remember(context) { PermissionStatusChecker(context) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val securityColors = LocalSecurityColors.current
    val fontScale = LocalDensity.current.fontScale

    var skipInitialResume by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        if (skipInitialResume) {
            skipInitialResume = false
        } else {
            viewModel.refresh(uiState.selectedPeriod)
        }
        onPauseOrDispose { }
    }

    val filteredApps = remember(uiState.appBreakdowns, uiState.searchQuery) {
        val q = uiState.searchQuery.trim()
        if (q.isEmpty()) uiState.appBreakdowns
        else uiState.appBreakdowns.filter {
            it.record.appName.contains(q, ignoreCase = true) ||
                it.record.packageName.contains(q, ignoreCase = true)
        }
    }

    val filteredSessions = remember(
        uiState.sessionLogs,
        uiState.searchQuery,
        uiState.selectedPackageFilter,
    ) {
        val q = uiState.searchQuery.trim()
        uiState.sessionLogs.filter { session ->
            val matchesPkg = uiState.selectedPackageFilter == null ||
                session.packageName == uiState.selectedPackageFilter
            val matchesQuery = q.isEmpty() ||
                session.appName.contains(q, ignoreCase = true) ||
                session.packageName.contains(q, ignoreCase = true)
            matchesPkg && matchesQuery
        }
    }

    val visibleApps = remember(filteredApps, uiState.appsLimit) {
        filteredApps.take(uiState.appsLimit)
    }
    val hasMoreApps = visibleApps.size < filteredApps.size

    val visibleSessions = remember(filteredSessions, uiState.sessionsLimit) {
        filteredSessions.take(uiState.sessionsLimit)
    }
    val hasMoreSessions = visibleSessions.size < filteredSessions.size

    val exportCsv = {
        val csv = viewModel.buildCsvLogText()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "PhoneShield Screen Time Log (${uiState.selectedPeriod.label})")
            putExtra(Intent.EXTRA_TEXT, csv)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Export Screen Time Log (CSV)"))
        }
        Unit
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPad = if (maxWidth >= 600.dp) 24.dp else 16.dp
        val useWrappedPeriodChips = maxWidth < 340.dp || fontScale >= 1.35f
        val listState = rememberLazyListState()

        LaunchedEffect(
            listState,
            uiState.selectedTab,
            hasMoreApps,
            hasMoreSessions,
            visibleApps.size,
            visibleSessions.size,
        ) {
            snapshotFlow {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                val totalItems = listState.layoutInfo.totalItemsCount
                totalItems > 0 && lastVisible >= totalItems - 3
            }
                .distinctUntilChanged()
                .collect { nearEnd ->
                    if (nearEnd) {
                        if (uiState.selectedTab == ScreenTimeLogTab.APPS_BREAKDOWN && hasMoreApps) {
                            viewModel.loadMoreApps()
                        } else if (uiState.selectedTab == ScreenTimeLogTab.SESSION_TIMELINE && hasMoreSessions) {
                            viewModel.loadMoreSessions()
                        }
                    }
                }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("screen_time_detail_screen"),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = 12.dp,
                bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "st_summary_hero") {
                var selectedDonutSegment by remember(uiState.selectedPeriod, uiState.appBreakdowns) {
                    mutableStateOf<ScreenTimeDonutSegment?>(null)
                }
                val periodTag = if (uiState.selectedPeriod == ReportPeriod.DAILY) {
                    "TODAY"
                } else {
                    uiState.selectedPeriod.label.uppercase()
                }

                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, securityColors.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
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
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AccessTime,
                                    contentDescription = "Overall phone screen time",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column {
                                    Text(
                                        text = "${uiState.selectedPeriod.label} Phone Screen Time",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = formatWellbeingDuration(uiState.totalScreenTimeMillis),
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            StatusBadge(
                                label = "${uiState.appBreakdowns.size} apps • ${uiState.totalOpensCount} opens",
                                tone = BadgeTone.INFO,
                                showDot = false,
                            )
                        }

                        if (uiState.hasUsageAccess && !uiState.isLoading && uiState.appBreakdowns.isNotEmpty()) {
                            HorizontalDivider(color = securityColors.cardBorder.copy(alpha = 0.65f))
                            DigitalWellbeingDonutChart(
                                periodTag = periodTag,
                                totalScreenTimeMillis = uiState.totalScreenTimeMillis,
                                apps = uiState.appBreakdowns.map { it.record },
                                unlockCount = uiState.unlockCount,
                                secondaryStatValue = uiState.appBreakdowns.size.toString(),
                                secondaryStatLabel = "Active Apps",
                                selectedPackageName = selectedDonutSegment?.packageName,
                                onSegmentClick = { segment ->
                                    selectedDonutSegment = segment
                                },
                            )
                            val inspectedPkg = selectedDonutSegment?.packageName
                            val inspectedLabel = selectedDonutSegment?.label
                            if (inspectedPkg != null && inspectedLabel != null) {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.inspectAppSessions(
                                            packageName = inspectedPkg,
                                            appName = inspectedLabel,
                                        )
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("st_donut_inspect_sessions_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.History,
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                    )
                                    Text("View $inspectedLabel Session Log")
                                }
                            }
                        } else {
                            Text(
                                text = "Tap any app below to view its exact open/close session timestamps in the Session Log.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.refresh(uiState.selectedPeriod) },
                                modifier = Modifier.testTag("screen_time_refresh_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.padding(end = 4.dp),
                                )
                                Text("Refresh")
                            }
                            OutlinedButton(
                                onClick = exportCsv,
                                enabled = uiState.appBreakdowns.isNotEmpty() || uiState.sessionLogs.isNotEmpty(),
                                modifier = Modifier.testTag("screen_time_export_csv_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Share,
                                    contentDescription = null,
                                    modifier = Modifier.padding(end = 4.dp),
                                )
                                Text("Export CSV")
                            }
                        }
                    }
                }
            }

            item(key = "st_period_selector") {
                val periods = ReportPeriod.entries
                if (useWrappedPeriodChips) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        periods.forEach { period ->
                            FilterChip(
                                selected = uiState.selectedPeriod == period,
                                onClick = { viewModel.selectPeriod(period) },
                                label = { Text(period.label) },
                                modifier = Modifier.testTag("st_period_${period.name.lowercase()}"),
                            )
                        }
                    }
                } else {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        periods.forEachIndexed { index, period ->
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = periods.size,
                                ),
                                onClick = { viewModel.selectPeriod(period) },
                                selected = uiState.selectedPeriod == period,
                                modifier = Modifier.testTag("st_period_${period.name.lowercase()}"),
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

            item(key = "st_search_and_tabs") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = viewModel::updateSearchQuery,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("screen_time_search_input"),
                        placeholder = { Text("Search app name or package…") },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Search, contentDescription = "Search apps")
                        },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                    Icon(imageVector = Icons.Filled.Clear, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = uiState.selectedTab == ScreenTimeLogTab.APPS_BREAKDOWN,
                            onClick = { viewModel.selectTab(ScreenTimeLogTab.APPS_BREAKDOWN) },
                            label = { Text("By App (${filteredApps.size})") },
                            modifier = Modifier.testTag("st_tab_apps"),
                        )
                        FilterChip(
                            selected = uiState.selectedTab == ScreenTimeLogTab.SESSION_TIMELINE,
                            onClick = { viewModel.selectTab(ScreenTimeLogTab.SESSION_TIMELINE) },
                            label = { Text("Session Log (${filteredSessions.size})") },
                            modifier = Modifier.testTag("st_tab_sessions"),
                        )
                        uiState.selectedAppFilterName?.let { appName ->
                            FilterChip(
                                selected = true,
                                onClick = viewModel::clearPackageFilter,
                                label = { Text("App: $appName ✕") },
                                modifier = Modifier.testTag("st_clear_app_filter"),
                            )
                        }
                    }
                }
            }

            if (uiState.isLoading) {
                item(key = "st_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (!uiState.hasUsageAccess) {
                item(key = "st_no_usage_access") {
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
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.QueryStats,
                                    contentDescription = "Usage Access required",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Usage Access Permission Required",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                            }
                            Text(
                                text = "Grant Usage Access in Android System Settings so PhoneShield can build your per-app Screen Time breakdown and timestamped session log.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = {
                                    context.startActivity(permissionHelper.createUsageAccessSettingsIntent())
                                },
                                modifier = Modifier.testTag("st_grant_usage_access_button"),
                            ) {
                                Text("Open Usage Access Settings")
                            }
                        }
                    }
                }
            } else if (uiState.selectedTab == ScreenTimeLogTab.APPS_BREAKDOWN) {
                if (filteredApps.isEmpty()) {
                    item(key = "st_apps_empty") {
                        EmptySecurityState(
                            title = "No App Usage Found",
                            body = "No apps matched this period or search query.",
                            icon = Icons.Filled.QueryStats,
                        )
                    }
                } else {
                    items(
                        items = visibleApps,
                        key = { "st_app_${it.record.packageName}" },
                    ) { item ->
                        AppScreenTimeBreakdownRow(
                            item = item,
                            onInspectSessions = {
                                viewModel.inspectAppSessions(
                                    packageName = item.record.packageName,
                                    appName = item.record.appName,
                                )
                            },
                        )
                    }
                    item(key = "st_apps_pagination_footer") {
                        ScreenTimePaginationFooter(
                            shownCount = visibleApps.size,
                            totalCount = filteredApps.size,
                            itemLabel = "apps",
                            hasMore = hasMoreApps,
                            pageStep = ScreenTimeDetailViewModel.APPS_PAGE_SIZE,
                            onLoadMore = viewModel::loadMoreApps,
                        )
                    }
                }
            } else {
                if (filteredSessions.isEmpty()) {
                    item(key = "st_sessions_empty") {
                        EmptySecurityState(
                            title = "No Foreground Sessions Logged",
                            body = "Android UsageEvents did not return foreground open/close intervals for this filter.",
                            icon = Icons.Filled.History,
                        )
                    }
                } else {
                    items(
                        items = visibleSessions,
                        key = { it.id },
                    ) { session ->
                        SessionTimelineLogRow(session = session)
                    }
                    item(key = "st_sessions_pagination_footer") {
                        ScreenTimePaginationFooter(
                            shownCount = visibleSessions.size,
                            totalCount = filteredSessions.size,
                            itemLabel = "sessions",
                            hasMore = hasMoreSessions,
                            pageStep = ScreenTimeDetailViewModel.SESSIONS_PAGE_SIZE,
                            onLoadMore = viewModel::loadMoreSessions,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenTimePaginationFooter(
    shownCount: Int,
    totalCount: Int,
    itemLabel: String,
    hasMore: Boolean,
    pageStep: Int,
    onLoadMore: () -> Unit,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .testTag("screen_time_pagination_footer"),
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
                modifier = Modifier.testTag("screen_time_load_more_button"),
            ) {
                Text("Load More (+$pageStep)")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppScreenTimeBreakdownRow(
    item: AppScreenTimeBreakdownItem,
    onInspectSessions: () -> Unit,
) {
    val context = LocalContext.current
    val securityColors = LocalSecurityColors.current
    val record = item.record
    val iconBitmap = remember(record.packageName) {
        runCatching {
            context.packageManager.getApplicationIcon(record.packageName).toBitmapSafe()
        }.getOrNull()
    }

    Card(
        onClick = onInspectSessions,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("st_app_row_${record.packageName}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIconBadge(iconBitmap = iconBitmap, appName = record.appName)

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = record.appName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${item.sharePercent}% of phone screen time • ${item.sessionCount} opens",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                StatusBadge(
                    label = formatUsageDuration(record.usageDurationMillis),
                    tone = BadgeTone.INFO,
                    showDot = false,
                )
            }

            LinearProgressIndicator(
                progress = { (item.sharePercent / 100f).coerceIn(0.02f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (record.lastTimeUsedMillis > 0L) {
                        "Last used ${formatSecurityTimestamp(record.lastTimeUsedMillis)}"
                    } else {
                        record.packageName
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                TextButton(onClick = onInspectSessions) {
                    Text("View Sessions")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionTimelineLogRow(
    session: AppUsageSessionLog,
) {
    val context = LocalContext.current
    val securityColors = LocalSecurityColors.current
    val iconBitmap = remember(session.packageName) {
        runCatching {
            context.packageManager.getApplicationIcon(session.packageName).toBitmapSafe()
        }.getOrNull()
    }
    val zone = remember { ZoneId.systemDefault() }
    val dateLabel = remember(session.startTimeMillis) {
        sessionDateFormatter.format(Instant.ofEpochMilli(session.startTimeMillis).atZone(zone))
    }
    val startStr = remember(session.startTimeMillis) {
        sessionTimeFormatter.format(Instant.ofEpochMilli(session.startTimeMillis).atZone(zone))
    }
    val endStr = remember(session.endTimeMillis) {
        sessionTimeFormatter.format(Instant.ofEpochMilli(session.endTimeMillis).atZone(zone))
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("st_session_row_${session.id}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconBadge(iconBitmap = iconBitmap, appName = session.appName)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = session.appName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "$dateLabel • $startStr – $endStr",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = session.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            StatusBadge(
                label = formatSessionDuration(session.durationMillis),
                tone = BadgeTone.SUCCESS,
                showDot = false,
            )
        }
    }
}

@Composable
private fun AppIconBadge(
    iconBitmap: Bitmap?,
    appName: String,
) {
    if (iconBitmap != null) {
        Image(
            bitmap = iconBitmap.asImageBitmap(),
            contentDescription = "$appName icon",
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Apps,
                contentDescription = appName,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun formatSessionDuration(durationMillis: Long): String {
    val totalSeconds = (durationMillis / 1_000L).coerceAtLeast(1L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0 -> "${hours}h ${minutes}m"
        minutes > 0 -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}

private fun Drawable.toBitmapSafe(sizePx: Int = 96): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bitmap
}
