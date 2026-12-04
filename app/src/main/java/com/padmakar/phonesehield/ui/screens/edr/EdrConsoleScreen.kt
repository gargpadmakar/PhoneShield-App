package com.padmakar.phonesehield.ui.screens.edr

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.padmakar.phonesehield.domain.model.EdrRemediationTarget
import com.padmakar.phonesehield.domain.model.ThreatSeverity
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.EmptySecurityState
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.components.formatSecurityTimestamp
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EdrConsoleScreen(
    modifier: Modifier = Modifier,
    onOpenPermissionAudit: () -> Unit = {},
    viewModel: EdrViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val securityColors = LocalSecurityColors.current
    val context = LocalContext.current

    LifecycleResumeEffect(Unit) {
        viewModel.runSweep(logFindingsToLedger = false)
        onPauseOrDispose { }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPad = if (maxWidth >= 600.dp) 24.dp else 16.dp
        val useWrappedTabs = maxWidth < 460.dp
        val report = uiState.report
        val listState = rememberLazyListState()

        LaunchedEffect(
            listState,
            uiState.selectedTab,
            uiState.pagedFindings.size,
            uiState.hasMoreFindings,
            uiState.pagedApps.size,
            uiState.hasMoreApps,
            uiState.pagedBaselines.size,
            uiState.hasMoreBaselines,
        ) {
            val shouldPaginate = when (uiState.selectedTab) {
                EdrConsoleTab.FINDINGS -> uiState.hasMoreFindings && uiState.pagedFindings.isNotEmpty()
                EdrConsoleTab.DATA_GUARD -> uiState.hasMoreBaselines && uiState.pagedBaselines.isNotEmpty()
                EdrConsoleTab.APP_RISK -> uiState.hasMoreApps && uiState.pagedApps.isNotEmpty()
                EdrConsoleTab.NETWORK_OS -> false
            }
            if (!shouldPaginate) return@LaunchedEffect

            snapshotFlow {
                val layoutInfo = listState.layoutInfo
                val totalItems = layoutInfo.totalItemsCount
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible to totalItems
            }
                .distinctUntilChanged()
                .collect { (lastVisible, totalItems) ->
                    if (totalItems > 0 && lastVisible >= totalItems - 3) {
                        when (uiState.selectedTab) {
                            EdrConsoleTab.FINDINGS -> viewModel.loadMoreFindings()
                            EdrConsoleTab.DATA_GUARD -> viewModel.loadMoreBaselines()
                            EdrConsoleTab.APP_RISK -> viewModel.loadMoreApps()
                            EdrConsoleTab.NETWORK_OS -> Unit
                        }
                    }
                }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("edr_console_screen"),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = 12.dp,
                bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            uiState.actionBanner?.let { banner ->
                item(key = "edr_banner") {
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
                                text = banner,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            TextButton(onClick = viewModel::dismissBanner) { Text("OK") }
                        }
                    }
                }
            }

            item(key = "edr_command_hero") {
                val score = report?.postureScore ?: 100
                val threatLabel = report?.threatLevelLabel ?: "Scanning"
                val heroTone = when {
                    threatLabel == "Critical" || threatLabel == "Elevated" -> BadgeTone.DANGER
                    threatLabel == "Guarded" -> BadgeTone.STANDBY
                    else -> BadgeTone.SUCCESS
                }

                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, securityColors.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edr_command_hero_card"),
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
                            Column {
                                Text(
                                    text = "Endpoint Risk Posture",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (report != null) "$score / 100 • $threatLabel" else "Running EDR Telemetry…",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            StatusBadge(
                                label = threatLabel,
                                tone = heroTone,
                                showDot = threatLabel == "Critical" || threatLabel == "Elevated",
                            )
                        }

                        if (report != null) {
                            Text(
                                text = "Last sweep: ${formatSecurityTimestamp(report.scannedAtMillis)} • ${report.totalScannedApps} launcher apps audited • ${report.sideloadedAppsCount} sideloaded",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { viewModel.runSweep(logFindingsToLedger = true) },
                                enabled = !uiState.isScanning,
                                modifier = Modifier.testTag("edr_run_sweep_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Radar,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(if (uiState.isScanning) "Scanning…" else "Run Full Sweep")
                            }

                            OutlinedButton(
                                onClick = {
                                    val bundle = viewModel.buildForensicReportText() ?: return@OutlinedButton
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "PhoneShield EDR Forensic Telemetry")
                                        putExtra(Intent.EXTRA_TEXT, bundle)
                                    }
                                    runCatching {
                                        context.startActivity(
                                            Intent.createChooser(shareIntent, "Export Forensic Telemetry"),
                                        )
                                    }
                                },
                                enabled = report != null,
                                modifier = Modifier.testTag("edr_export_report_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Forensic Export")
                            }

                            OutlinedButton(
                                onClick = viewModel::toggleEmergencyDeterrent,
                                colors = if (uiState.isAlarmActive) {
                                    ButtonDefaults.outlinedButtonColors(
                                        containerColor = securityColors.alertRedContainer,
                                        contentColor = securityColors.alertRed,
                                    )
                                } else {
                                    ButtonDefaults.outlinedButtonColors()
                                },
                                modifier = Modifier.testTag("edr_lockdown_siren_button"),
                            ) {
                                Icon(
                                    imageVector = if (uiState.isAlarmActive) {
                                        Icons.Filled.NotificationsOff
                                    } else {
                                        Icons.Filled.Campaign
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(if (uiState.isAlarmActive) "Stop Lockdown Siren" else "Lockdown Siren")
                            }
                        }
                    }
                }
            }

            item(key = "edr_tab_selector") {
                if (useWrappedTabs) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        EdrConsoleTab.entries.forEach { tab ->
                            FilterChip(
                                selected = uiState.selectedTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("edr_tab_${tab.name.lowercase()}"),
                            )
                        }
                    }
                } else {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        EdrConsoleTab.entries.forEachIndexed { index, tab ->
                            SegmentedButton(
                                selected = uiState.selectedTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = EdrConsoleTab.entries.size,
                                ),
                                modifier = Modifier.testTag("edr_tab_${tab.name.lowercase()}"),
                            ) {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (report == null && uiState.isScanning) {
                item(key = "edr_loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (report != null) {
                when (uiState.selectedTab) {
                    EdrConsoleTab.FINDINGS -> {
                        val pagedFindings = uiState.pagedFindings
                        items(
                            items = pagedFindings,
                            key = { "finding_${it.id}" },
                        ) { finding ->
                            EdrFindingCard(
                                finding = finding,
                                onRemediate = { item ->
                                    viewModel.logRemediationTriggered(item.title)
                                    val intent = viewModel.createRemediationIntent(
                                        target = item.remediationTarget,
                                        packageName = item.targetPackage,
                                    )
                                    runCatching { context.startActivity(intent) }
                                },
                            )
                        }
                        if (uiState.allFindings.isNotEmpty()) {
                            item(key = "edr_findings_pagination_footer") {
                                EdrPaginationFooter(
                                    shownCount = pagedFindings.size,
                                    totalCount = uiState.allFindings.size,
                                    itemLabel = "findings",
                                    hasMore = uiState.hasMoreFindings,
                                    pageIncrement = EdrViewModel.FINDINGS_PAGE_SIZE,
                                    onLoadMore = viewModel::loadMoreFindings,
                                    buttonTag = "edr_findings_load_more_button",
                                )
                            }
                        }
                    }

                    EdrConsoleTab.DATA_GUARD -> {
                        item(key = "data_guard_overview") {
                            DataGuardOverviewCard(
                                summary = uiState.networkGuardSummary,
                                hasUsageAccess = uiState.hasUsageAccess,
                                isSampling = uiState.isSamplingNetwork,
                                onRunSampleSweep = viewModel::runDataGuardSampleSweep,
                                onGrantUsageAccess = {
                                    runCatching { context.startActivity(viewModel.createUsageAccessIntent()) }
                                },
                                onAcknowledgeAllAnomalies = viewModel::acknowledgeAllNetworkAnomalies,
                            )
                        }

                        if (uiState.networkAnomalies.isNotEmpty()) {
                            item(key = "data_guard_anomalies_header") {
                                Text(
                                    text = "Detected Network Anomalies (${uiState.networkAnomalies.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                            }
                            items(
                                items = uiState.networkAnomalies.take(15),
                                key = { "net_anomaly_${it.id}" },
                            ) { anomaly ->
                                NetworkAnomalyCard(
                                    anomaly = anomaly,
                                    onAcknowledge = { viewModel.acknowledgeNetworkAnomaly(anomaly.id) },
                                    onInspectApp = {
                                        runCatching {
                                            context.startActivity(
                                                viewModel.createRemediationIntent(
                                                    target = EdrRemediationTarget.APP_DETAILS,
                                                    packageName = anomaly.packageName,
                                                ),
                                            )
                                        }
                                    },
                                    onAllowlistApp = {
                                        viewModel.toggleNetworkPackageAllowlisted(
                                            packageName = anomaly.packageName,
                                            appName = anomaly.appName,
                                            currentlyAllowlisted = false,
                                        )
                                    },
                                )
                            }
                        }

                        item(key = "data_guard_filters") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DataGuardFilter.entries.forEach { filter ->
                                    FilterChip(
                                        selected = uiState.dataGuardFilter == filter,
                                        onClick = { viewModel.selectDataGuardFilter(filter) },
                                        label = { Text(filter.label) },
                                        modifier = Modifier.testTag("data_guard_filter_${filter.name.lowercase()}"),
                                    )
                                }
                            }
                        }

                        val filteredBaselines = uiState.filteredBaselines
                        val pagedBaselines = uiState.pagedBaselines

                        if (filteredBaselines.isEmpty()) {
                            item(key = "data_guard_empty") {
                                EmptySecurityState(
                                    title = if (uiState.hasUsageAccess) {
                                        "No Baseline Samples Match Filter"
                                    } else {
                                        "Usage Access Needed for Data Guard"
                                    },
                                    body = if (uiState.hasUsageAccess) {
                                        "Tap Sample Telemetry Now above to snapshot per-app inbound (Rx) and outbound (Tx) baselines across foreground, background, and killed states."
                                    } else {
                                        "Grant Usage Access above so PhoneShield can inspect per-app NetworkStatsManager telemetry."
                                    },
                                    icon = Icons.Filled.CellTower,
                                    badgeLabel = "${uiState.networkGuardSummary.monitoredAppsCount} Tracked",
                                )
                            }
                        } else {
                            items(
                                items = pagedBaselines,
                                key = { "net_base_${it.packageName}" },
                            ) { baseline ->
                                AppNetworkBaselineCard(
                                    baseline = baseline,
                                    onClick = { viewModel.openNetworkAppDetails(baseline.packageName) },
                                    onToggleAllowlist = {
                                        viewModel.toggleNetworkPackageAllowlisted(
                                            packageName = baseline.packageName,
                                            appName = baseline.appName,
                                            currentlyAllowlisted = baseline.isAllowlisted,
                                        )
                                    },
                                )
                            }
                            item(key = "data_guard_pagination_footer") {
                                EdrPaginationFooter(
                                    shownCount = pagedBaselines.size,
                                    totalCount = filteredBaselines.size,
                                    itemLabel = "app profiles",
                                    hasMore = uiState.hasMoreBaselines,
                                    pageIncrement = EdrViewModel.APPS_PAGE_SIZE,
                                    onLoadMore = viewModel::loadMoreBaselines,
                                    buttonTag = "data_guard_load_more_button",
                                )
                            }
                        }
                    }

                    EdrConsoleTab.NETWORK_OS -> {
                        item(key = "edr_network_os_cards") {
                            NetworkAndIntegrityCards(
                                network = report.network,
                                integrity = report.integrity,
                                onOpenNetworkSettings = {
                                    viewModel.logRemediationTriggered("Network & Private DNS Settings")
                                    runCatching {
                                        context.startActivity(
                                            viewModel.createRemediationIntent(EdrRemediationTarget.NETWORK_SETTINGS),
                                        )
                                    }
                                },
                                onOpenSecuritySettings = {
                                    viewModel.logRemediationTriggered("Device Security Settings")
                                    runCatching {
                                        context.startActivity(
                                            viewModel.createRemediationIntent(EdrRemediationTarget.SECURITY_SETTINGS),
                                        )
                                    }
                                },
                            )
                        }
                    }

                    EdrConsoleTab.APP_RISK -> {
                        item(key = "edr_app_permission_audit_shortcut") {
                            OutlinedButton(
                                onClick = onOpenPermissionAudit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("edr_open_permission_audit_button"),
                            ) {
                                Text("Audit Sensitive Permissions (Contacts, Camera, Location, Audio, Video)")
                            }
                        }

                        item(key = "edr_app_filters") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AppRiskFilter.entries.forEach { filter ->
                                    FilterChip(
                                        selected = uiState.appRiskFilter == filter,
                                        onClick = { viewModel.selectAppRiskFilter(filter) },
                                        label = { Text(filter.label) },
                                        modifier = Modifier.testTag("edr_app_filter_${filter.name.lowercase()}"),
                                    )
                                }
                            }
                        }

                        val filteredApps = uiState.filteredApps
                        val pagedApps = uiState.pagedApps

                        if (filteredApps.isEmpty()) {
                            item(key = "edr_apps_empty") {
                                EmptySecurityState(
                                    title = "No Apps Match This Filter",
                                    body = when (uiState.appRiskFilter) {
                                        AppRiskFilter.FLAGGED -> "No untrusted elevated-risk launcher apps were flagged in this sweep."
                                        AppRiskFilter.SIDELOADED -> "All scanned non-system launcher apps came from trusted app stores."
                                        AppRiskFilter.TRUSTED -> "You haven't marked any apps as trusted yet."
                                        AppRiskFilter.ALL -> "No launcher applications found."
                                    },
                                    icon = Icons.Filled.VerifiedUser,
                                    badgeLabel = "${report.totalScannedApps} Audited",
                                )
                            }
                        } else {
                            items(
                                items = pagedApps,
                                key = { "app_${it.packageName}" },
                            ) { app ->
                                InstalledAppRiskCard(
                                    app = app,
                                    onInspectApp = {
                                        viewModel.logRemediationTriggered("Inspect ${app.appName}")
                                        runCatching {
                                            context.startActivity(
                                                viewModel.createRemediationIntent(
                                                    target = EdrRemediationTarget.APP_DETAILS,
                                                    packageName = app.packageName,
                                                ),
                                            )
                                        }
                                    },
                                    onToggleTrust = { viewModel.togglePackageTrusted(app) },
                                )
                            }
                            item(key = "edr_apps_pagination_footer") {
                                EdrPaginationFooter(
                                    shownCount = pagedApps.size,
                                    totalCount = filteredApps.size,
                                    itemLabel = "apps",
                                    hasMore = uiState.hasMoreApps,
                                    pageIncrement = EdrViewModel.APPS_PAGE_SIZE,
                                    onLoadMore = viewModel::loadMoreApps,
                                    buttonTag = "edr_apps_load_more_button",
                                )
                            }
                        }
                    }
                }
            }
        }

        uiState.selectedBaselineApp?.let { selectedBaseline ->
            AppNetworkSamplesDialog(
                baseline = selectedBaseline,
                samples = uiState.selectedAppSamples,
                onDismiss = viewModel::closeNetworkAppDetails,
                onToggleAllowlist = {
                    viewModel.toggleNetworkPackageAllowlisted(
                        packageName = selectedBaseline.packageName,
                        appName = selectedBaseline.appName,
                        currentlyAllowlisted = selectedBaseline.isAllowlisted,
                    )
                },
                onOpenSystemAppInfo = {
                    runCatching {
                        context.startActivity(
                            viewModel.createRemediationIntent(
                                target = EdrRemediationTarget.APP_DETAILS,
                                packageName = selectedBaseline.packageName,
                            ),
                        )
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EdrPaginationFooter(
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
