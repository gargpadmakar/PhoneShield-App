package com.padmakar.phonesehield.ui.screens.permissions

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.padmakar.phonesehield.domain.model.AppPermissionAuditItem
import com.padmakar.phonesehield.domain.model.LocationSpoofingAuditReport
import com.padmakar.phonesehield.domain.model.LocationSpoofingRiskLevel
import com.padmakar.phonesehield.domain.model.PermissionNeedVerdict
import com.padmakar.phonesehield.domain.model.SensitivePermissionType
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.EmptySecurityState
import com.padmakar.phonesehield.ui.components.SecurityEventRow
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PermissionAuditScreen(
    modifier: Modifier = Modifier,
    viewModel: PermissionAuditViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val securityColors = LocalSecurityColors.current
    val listState = rememberLazyListState()

    var skipInitialResume by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        if (skipInitialResume) {
            skipInitialResume = false
        } else {
            viewModel.refresh()
        }
        onPauseOrDispose { }
    }

    LaunchedEffect(
        listState,
        uiState.hasMoreApps,
        uiState.pagedApps.size,
    ) {
        if (!uiState.hasMoreApps || uiState.pagedApps.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible to totalItems
        }
            .distinctUntilChanged()
            .collect { (lastVisible, totalItems) ->
                if (totalItems > 0 && lastVisible >= totalItems - 3) {
                    viewModel.loadMoreApps()
                }
            }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPad = if (maxWidth >= 600.dp) 24.dp else 16.dp
        val summary = uiState.report.summary

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("permission_audit_screen"),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = 12.dp,
                bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            uiState.statusBanner?.let { banner ->
                item(key = "perm_audit_banner") {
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
                            TextButton(onClick = viewModel::dismissBanner) {
                                Text("OK")
                            }
                        }
                    }
                }
            }

            item(key = "perm_audit_hero") {
                val hasExcess = summary.overPrivilegedAppsCount > 0
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(
                        1.dp,
                        if (hasExcess) securityColors.alertRed.copy(alpha = 0.45f) else securityColors.cardBorder,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("permission_audit_hero_card"),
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
                                    imageVector = Icons.Filled.AdminPanelSettings,
                                    contentDescription = "Sensitive permission audit",
                                    tint = if (hasExcess) securityColors.alertRed else MaterialTheme.colorScheme.primary,
                                )
                                Column {
                                    Text(
                                        text = "Sensitive Permission Audit",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "${summary.overPrivilegedAppsCount} unnecessary-permission app(s) • ${summary.appsWithSensitivePermissions}/${summary.totalAppsAudited} sensitive",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            StatusBadge(
                                label = if (hasExcess) {
                                    "${summary.overPrivilegedAppsCount} Review Needed"
                                } else {
                                    "Balanced"
                                },
                                tone = if (hasExcess) BadgeTone.DANGER else BadgeTone.SUCCESS,
                                showDot = hasExcess,
                            )
                        }

                        Text(
                            text = "Checks which apps hold Contacts, Camera, Location, Audio/Mic, Video/Media, or SMS access — and flags permissions that do not match the app's actual purpose.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        // Quick permission category breakdown chips (tap to filter)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val typeCounts = listOf(
                                SensitivePermissionType.CONTACTS to summary.contactsCount,
                                SensitivePermissionType.CAMERA to summary.cameraCount,
                                SensitivePermissionType.LOCATION to summary.locationCount,
                                SensitivePermissionType.AUDIO to summary.audioCount,
                                SensitivePermissionType.VIDEO_MEDIA to summary.videoMediaCount,
                                SensitivePermissionType.SMS_CALL to summary.smsCallCount,
                            )
                            typeCounts.forEach { (type, count) ->
                                FilterChip(
                                    selected = uiState.selectedPermissionType == type,
                                    onClick = { viewModel.selectPermissionType(type) },
                                    label = { Text("${type.shortLabel} ($count)") },
                                    modifier = Modifier.testTag("perm_type_chip_${type.name.lowercase()}"),
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = viewModel::refresh,
                            modifier = Modifier.testTag("perm_audit_refresh_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                            Text("Re-Scan Installed Apps")
                        }
                    }
                }
            }

            item(key = "perm_location_spoofing_guard") {
                LocationSpoofingGuardCard(
                    report = uiState.report.locationSpoofing,
                    onOpenAppSettings = { pkg ->
                        runCatching { context.startActivity(viewModel.createAppSettingsIntent(pkg)) }
                    },
                    onOpenDeveloperOptions = {
                        runCatching { context.startActivity(viewModel.createDeveloperOptionsIntent()) }
                    },
                )
            }

            item(key = "perm_section_tabs") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PermissionAuditSectionTab.entries.forEach { tab ->
                        val countLabel = when (tab) {
                            PermissionAuditSectionTab.APP_AUDIT -> "${tab.label} (${summary.appsWithSensitivePermissions})"
                            PermissionAuditSectionTab.ALERT_LOG -> "${tab.label} (${uiState.permissionLogs.size})"
                        }
                        FilterChip(
                            selected = uiState.selectedSectionTab == tab,
                            onClick = { viewModel.selectSectionTab(tab) },
                            label = { Text(countLabel) },
                            modifier = Modifier.testTag("perm_section_tab_${tab.name.lowercase()}"),
                        )
                    }
                }
            }

            if (uiState.selectedSectionTab == PermissionAuditSectionTab.ALERT_LOG) {
                if (uiState.permissionLogs.isEmpty()) {
                    item(key = "perm_logs_empty") {
                        EmptySecurityState(
                            title = "No Permission Change Events Logged Yet",
                            body = "PhoneShield records every new sensitive permission grant, revocation, or GPS spoofing detection with timestamps and alerts.",
                            icon = Icons.Filled.History,
                            badgeLabel = "Monitor Armed",
                        )
                    }
                } else {
                    items(
                        items = uiState.permissionLogs,
                        key = { "perm_log_${it.id}" },
                    ) { event ->
                        SecurityEventRow(
                            event = event,
                            onAcknowledge = viewModel::acknowledgeLogEvent,
                            onClick = { },
                        )
                    }
                }
            } else {
                item(key = "perm_audit_controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = viewModel::updateSearchQuery,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("perm_audit_search_input"),
                            placeholder = { Text("Search app, package, or category…") },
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

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PermissionVerdictFilter.entries.forEach { filter ->
                                val countSuffix = when (filter) {
                                    PermissionVerdictFilter.UNNECESSARY -> " (${summary.overPrivilegedAppsCount})"
                                    PermissionVerdictFilter.ALL -> " (${summary.appsWithSensitivePermissions})"
                                    PermissionVerdictFilter.OPTIONAL -> " (${summary.optionalReviewAppsCount})"
                                    else -> ""
                                }
                                FilterChip(
                                    selected = uiState.selectedVerdictFilter == filter,
                                    onClick = { viewModel.selectVerdictFilter(filter) },
                                    label = { Text("${filter.label}$countSuffix") },
                                    modifier = Modifier.testTag("perm_verdict_filter_${filter.name.lowercase()}"),
                                )
                            }
                        }
                    }
                }

                if (uiState.isLoading) {
                    item(key = "perm_audit_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else {
                    val filteredApps = uiState.filteredApps
                    val pagedApps = uiState.pagedApps
                    if (filteredApps.isEmpty()) {
                        item(key = "perm_audit_empty") {
                            EmptySecurityState(
                                title = "No Apps Match This Permission Filter",
                                body = "Try switching filter tabs or clearing your permission type/search filter.",
                                icon = Icons.Filled.VerifiedUser,
                                badgeLabel = "${summary.totalAppsAudited} Audited",
                            )
                        }
                    } else {
                        items(
                            items = pagedApps,
                            key = { "perm_app_${it.packageName}" },
                        ) { app ->
                            AppPermissionAuditCard(
                                app = app,
                                onOpenAppSettings = {
                                    runCatching {
                                        context.startActivity(viewModel.createAppSettingsIntent(app.packageName))
                                    }
                                },
                                onToggleExpected = { viewModel.toggleAppExpected(app) },
                            )
                        }

                        item(key = "perm_audit_pagination_footer") {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .testTag("perm_audit_pagination_footer"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Showing ${pagedApps.size} of ${filteredApps.size} apps",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                                if (uiState.hasMoreApps) {
                                    OutlinedButton(
                                        onClick = viewModel::loadMoreApps,
                                        modifier = Modifier.testTag("perm_audit_load_more_button"),
                                    ) {
                                        Text("Load More (+${PermissionAuditViewModel.PAGE_SIZE})")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocationSpoofingGuardCard(
    report: LocationSpoofingAuditReport,
    onOpenAppSettings: (String) -> Unit,
    onOpenDeveloperOptions: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    val hasAlert = report.isSpoofingDetected
    val tone = when (report.riskLevel) {
        LocationSpoofingRiskLevel.ACTIVE -> BadgeTone.DANGER
        LocationSpoofingRiskLevel.CAPABLE -> BadgeTone.STANDBY
        LocationSpoofingRiskLevel.CLEAN -> BadgeTone.SUCCESS
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (hasAlert) {
                securityColors.alertRedContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        border = BorderStroke(
            1.dp,
            if (hasAlert) securityColors.alertRed.copy(alpha = 0.5f) else securityColors.cardBorder,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("perm_spoofing_guard_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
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
                        imageVector = if (hasAlert) Icons.Filled.LocationOff else Icons.Filled.GpsFixed,
                        contentDescription = "Location Spoofing Guard",
                        tint = if (hasAlert) securityColors.alertRed else securityColors.statusGreen,
                    )
                    Column {
                        Text(
                            text = "Location Spoofing Guard",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (report.isDeveloperOptionsEnabled) {
                                "Developer Options: ON • Checking OP_MOCK_LOCATION & spoofer APKs"
                            } else {
                                "Developer Options: OFF • Checking mock-GPS permissions & packages"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                StatusBadge(
                    label = report.riskLevel.label,
                    tone = tone,
                    showDot = hasAlert,
                )
            }

            if (!hasAlert) {
                Text(
                    text = "No mock GPS provider or location spoofing app detected among installed launcher apps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (report.legacyMockSettingEnabled && report.flaggedApps.isEmpty()) {
                    Text(
                        text = "Android legacy mock-location setting is turned ON. Disable Mock Location inside Developer Options.",
                        style = MaterialTheme.typography.bodySmall,
                        color = securityColors.alertRed,
                    )
                }
                report.flaggedApps.forEach { spoofApp ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, securityColors.alertRed.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "${spoofApp.appName} (${spoofApp.installerLabel})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                StatusBadge(
                                    label = if (spoofApp.isActiveMockLocationOp) "Active Mock App" else "Spoof Capable",
                                    tone = if (spoofApp.isActiveMockLocationOp) BadgeTone.DANGER else BadgeTone.STANDBY,
                                    showDot = spoofApp.isActiveMockLocationOp,
                                )
                            }
                            Text(
                                text = spoofApp.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { onOpenAppSettings(spoofApp.packageName) },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Text("App Settings")
                                }
                                OutlinedButton(
                                    onClick = onOpenDeveloperOptions,
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Text("Developer Options")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppPermissionAuditCard(
    app: AppPermissionAuditItem,
    onOpenAppSettings: () -> Unit,
    onToggleExpected: () -> Unit,
) {
    val context = LocalContext.current
    val securityColors = LocalSecurityColors.current
    val iconBitmap = remember(app.packageName) {
        runCatching {
            context.packageManager.getApplicationIcon(app.packageName).toBitmapSafe()
        }.getOrNull()
    }

    val statusTone = when {
        app.isTrusted -> BadgeTone.SUCCESS
        app.unnecessaryCount > 0 -> BadgeTone.DANGER
        app.optionalCount > 0 -> BadgeTone.STANDBY
        else -> BadgeTone.SUCCESS
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            1.dp,
            if (!app.isTrusted && app.unnecessaryCount > 0) {
                securityColors.alertRed.copy(alpha = 0.45f)
            } else {
                securityColors.cardBorder
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("perm_app_card_${app.packageName}"),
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
                if (iconBitmap != null) {
                    Image(
                        bitmap = iconBitmap.asImageBitmap(),
                        contentDescription = "${app.appName} icon",
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Apps,
                            contentDescription = app.appName,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${app.category.label} • ${app.installerLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                StatusBadge(
                    label = app.overallStatusLabel,
                    tone = statusTone,
                    showDot = !app.isTrusted && app.unnecessaryCount > 0,
                )
            }

            HorizontalDivider(color = securityColors.cardBorder.copy(alpha = 0.65f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                app.findings.forEach { finding ->
                    val (pillBg, pillFg) = when (finding.verdict) {
                        PermissionNeedVerdict.UNNECESSARY ->
                            securityColors.alertRedContainer to securityColors.alertRed
                        PermissionNeedVerdict.OPTIONAL_REVIEW ->
                            securityColors.standbyAmberContainer to securityColors.standbyAmber
                        PermissionNeedVerdict.NEEDED ->
                            securityColors.statusGreenContainer to securityColors.statusGreen
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, securityColors.cardBorder.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = finding.type.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = pillBg,
                                ) {
                                    Text(
                                        text = finding.verdict.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = pillFg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                text = finding.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Button(
                    onClick = onOpenAppSettings,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("perm_manage_app_${app.packageName}"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .padding(end = 2.dp),
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Revoke / Manage")
                }

                OutlinedButton(
                    onClick = onToggleExpected,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("perm_trust_app_${app.packageName}"),
                ) {
                    Text(if (app.isTrusted) "Re-Check App" else "Mark Expected")
                }
            }
        }
    }
}

private fun Drawable.toBitmapSafe(sizePx: Int = 96): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bitmap
}
