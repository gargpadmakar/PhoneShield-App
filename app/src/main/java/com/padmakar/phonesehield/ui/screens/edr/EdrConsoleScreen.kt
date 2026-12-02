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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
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
import androidx.compose.runtime.getValue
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EdrConsoleScreen(
    modifier: Modifier = Modifier,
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
        val useWrappedTabs = maxWidth < 380.dp
        val report = uiState.report

        LazyColumn(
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
                        items(
                            items = report.findings,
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

                        val filteredApps = when (uiState.appRiskFilter) {
                            AppRiskFilter.FLAGGED -> report.appRisks.filter {
                                !it.isTrusted && it.severity != ThreatSeverity.INFO
                            }
                            AppRiskFilter.SIDELOADED -> report.appRisks.filter { it.isSideloaded && !it.isSystemApp }
                            AppRiskFilter.TRUSTED -> report.appRisks.filter { it.isTrusted }
                            AppRiskFilter.ALL -> report.appRisks
                        }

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
                                items = filteredApps,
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
                        }
                    }
                }
            }
        }
    }
}
