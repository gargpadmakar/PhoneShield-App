package com.padmakar.phonesehield.ui.screens.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.padmakar.phonesehield.domain.model.DeviceIntegritySnapshot
import com.padmakar.phonesehield.domain.model.NetworkGuardSummary
import com.padmakar.phonesehield.domain.model.NetworkPostureSnapshot
import com.padmakar.phonesehield.domain.model.PermissionAuditSummary
import com.padmakar.phonesehield.domain.model.SecurityCheckStatus
import com.padmakar.phonesehield.domain.model.SecurityPostureAudit
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AntiTheftQuickToolsCard(
    isAlarmActive: Boolean,
    alarmReason: String?,
    isMonitoringActive: Boolean,
    chargerUnplugAlertEnabled: Boolean,
    onToggleAlarm: () -> Unit,
    onToggleChargerUnplug: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (isAlarmActive) {
                securityColors.alertRedContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        border = BorderStroke(
            1.dp,
            if (isAlarmActive) securityColors.alertRed.copy(alpha = 0.55f) else securityColors.cardBorder,
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("antitheft_quick_tools_card"),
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
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Campaign,
                        contentDescription = "Anti-theft quick deterrent",
                        tint = if (isAlarmActive) securityColors.alertRed else MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Anti-Theft Siren & Charger Guard",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                StatusBadge(
                    label = when {
                        isAlarmActive -> "Siren Active"
                        chargerUnplugAlertEnabled && isMonitoringActive -> "Charger Armed"
                        chargerUnplugAlertEnabled -> "Arm Monitor"
                        else -> "Standby"
                    },
                    tone = when {
                        isAlarmActive -> BadgeTone.DANGER
                        chargerUnplugAlertEnabled && isMonitoringActive -> BadgeTone.SUCCESS
                        chargerUnplugAlertEnabled -> BadgeTone.STANDBY
                        else -> BadgeTone.INFO
                    },
                    showDot = isAlarmActive,
                )
            }

            Text(
                text = if (isAlarmActive) {
                    alarmReason ?: "Loud alarm siren, vibration, and camera flash strobe are active."
                } else {
                    "Test the intruder deterrent siren & flash strobe, or keep Charger Guard enabled to alert if someone unplugs your phone while monitoring runs."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.BatteryChargingFull,
                        contentDescription = "Charger unplug alert",
                        tint = if (chargerUnplugAlertEnabled) securityColors.statusGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column {
                        Text(
                            text = "Charger Unplug Guard",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (isMonitoringActive) {
                                "Triggers alert & siren if unplugged"
                            } else {
                                "Requires active Monitoring above"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = chargerUnplugAlertEnabled,
                    onCheckedChange = onToggleChargerUnplug,
                    modifier = Modifier.testTag("dashboard_charger_guard_switch"),
                )
            }

            if (isAlarmActive) {
                Button(
                    onClick = onToggleAlarm,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = securityColors.alertRed,
                        contentColor = securityColors.heroNavyStart,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_siren_toggle_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.NotificationsOff,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Stop Intruder Siren & Strobe")
                }
            } else {
                OutlinedButton(
                    onClick = onToggleAlarm,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_siren_toggle_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Campaign,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Trigger / Test Deterrent Siren")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SecurityPostureCard(
    audit: SecurityPostureAudit,
    onActionClick: (checkId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    var expanded by remember { mutableStateOf(false) }

    val scoreColor = when {
        audit.score >= 85 -> securityColors.statusGreen
        audit.score >= 60 -> securityColors.standbyAmber
        else -> securityColors.alertRed
    }
    val gradeTone = when {
        audit.score >= 85 -> BadgeTone.SUCCESS
        audit.score >= 60 -> BadgeTone.STANDBY
        else -> BadgeTone.DANGER
    }
    val passedCount = audit.checks.count { it.status == SecurityCheckStatus.PASS }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("security_posture_card"),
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
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(scoreColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = "Security posture score",
                            tint = scoreColor,
                        )
                    }
                    Column {
                        Text(
                            text = "Security Posture Score",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "$passedCount/${audit.checks.size} hardening checks passed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${audit.score}%",
                        style = MaterialTheme.typography.headlineSmall,
                        color = scoreColor,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    IconButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("posture_expand_button"),
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (expanded) "Collapse security checklist" else "Expand security checklist",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { (audit.score / 100f).coerceIn(0f, 1f) },
                color = scoreColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusBadge(
                    label = audit.gradeLabel,
                    tone = gradeTone,
                    showDot = false,
                )
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("posture_toggle_checklist_text"),
                ) {
                    Text(if (expanded) "Hide Checklist" else "Inspect ${audit.checks.size} Checks")
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = securityColors.cardBorder)
                    audit.checks.forEach { item ->
                        val itemColor = when (item.status) {
                            SecurityCheckStatus.PASS -> securityColors.statusGreen
                            SecurityCheckStatus.RECOMMENDED -> securityColors.standbyAmber
                            SecurityCheckStatus.ACTION_REQUIRED -> securityColors.alertRed
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (item.status == SecurityCheckStatus.PASS) {
                                    Icons.Filled.CheckCircle
                                } else {
                                    Icons.Filled.Warning
                                },
                                contentDescription = item.status.name,
                                tint = itemColor,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${item.title} (${item.pointsAwarded}/${item.maxPoints})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = item.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (item.actionLabel != null) {
                                OutlinedButton(
                                    onClick = { onActionClick(item.id) },
                                    modifier = Modifier.testTag("posture_action_${item.id}"),
                                ) {
                                    Text(item.actionLabel)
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
fun EdrDefenseQuickCard(
    integrity: DeviceIntegritySnapshot,
    network: NetworkPostureSnapshot,
    networkGuardSummary: NetworkGuardSummary = NetworkGuardSummary(),
    onOpenEdrConsole: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val hasActiveWarning = integrity.hasRootIndicators ||
        integrity.isUsbDebuggingEnabled ||
        network.isCaptivePortal ||
        networkGuardSummary.unacknowledgedAnomaliesCount > 0

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            1.dp,
            if (hasActiveWarning) securityColors.alertRed.copy(alpha = 0.45f) else securityColors.cardBorder,
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("edr_dashboard_quick_card"),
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
                        imageVector = Icons.Filled.Radar,
                        contentDescription = "EDR Defense Console",
                        tint = if (hasActiveWarning) securityColors.alertRed else MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Endpoint Detection & Response",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                StatusBadge(
                    label = when {
                        networkGuardSummary.unacknowledgedAnomaliesCount > 0 ->
                            "${networkGuardSummary.unacknowledgedAnomaliesCount} Data Alert(s)"
                        integrity.hasRootIndicators -> "Root Signal"
                        integrity.isUsbDebuggingEnabled -> "ADB Active"
                        network.isCaptivePortal -> "Captive Wi-Fi"
                        networkGuardSummary.isGuardActive -> "Data Guard Active"
                        network.isVpnActive || network.isPrivateDnsActive -> "Shielded"
                        networkGuardSummary.monitoredAppsCount > 0 ->
                            "Learning ${networkGuardSummary.learningProgressDays}/${networkGuardSummary.requiredLearningDays}d"
                        else -> "Ready"
                    },
                    tone = if (hasActiveWarning) BadgeTone.DANGER else BadgeTone.SUCCESS,
                    showDot = hasActiveWarning || networkGuardSummary.isGuardActive,
                )
            }

            val dataGuardSnippet = when {
                networkGuardSummary.unacknowledgedAnomaliesCount > 0 ->
                    "Data Guard flagged ${networkGuardSummary.unacknowledgedAnomaliesCount} unusual background/killed transmit spike(s)"
                networkGuardSummary.isGuardActive ->
                    "Data Guard active across ${networkGuardSummary.baselinedAppsCount} baselined apps"
                networkGuardSummary.monitoredAppsCount > 0 ->
                    "Data Guard learning baseline (Day ${networkGuardSummary.learningProgressDays}/${networkGuardSummary.requiredLearningDays} across ${networkGuardSummary.monitoredAppsCount} apps)"
                else -> "Data Guard monitors per-app background & killed-state transmit baselines"
            }

            Text(
                text = "Patch ${integrity.securityPatchLevel} • $dataGuardSnippet. ${network.riskSummary}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onOpenEdrConsole,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dashboard_open_edr_console"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Radar,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text("Open EDR Threat & Response Console")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PermissionAuditQuickCard(
    summary: PermissionAuditSummary,
    onOpenPermissionAudit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val hasSpoofer = summary.locationSpoofingCount > 0 || summary.hasActiveLocationSpoofer
    val hasExcess = summary.overPrivilegedAppsCount > 0 || hasSpoofer

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            1.dp,
            if (hasExcess) securityColors.alertRed.copy(alpha = 0.45f) else securityColors.cardBorder,
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("permission_audit_dashboard_card"),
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
                        imageVector = Icons.Filled.AdminPanelSettings,
                        contentDescription = "Sensitive Permission Audit",
                        tint = if (hasExcess) securityColors.alertRed else MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Sensitive Permission & Spoof Audit",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                StatusBadge(
                    label = when {
                        summary.hasActiveLocationSpoofer -> "Active Spoofer"
                        summary.locationSpoofingCount > 0 -> "${summary.locationSpoofingCount} Spoofer App"
                        summary.overPrivilegedAppsCount > 0 -> "${summary.overPrivilegedAppsCount} Unnecessary"
                        summary.appsWithSensitivePermissions > 0 -> "${summary.appsWithSensitivePermissions} Audited"
                        else -> "Scanning"
                    },
                    tone = if (hasExcess) BadgeTone.DANGER else BadgeTone.SUCCESS,
                    showDot = hasExcess,
                )
            }

            Text(
                text = when {
                    hasSpoofer ->
                        "${summary.locationSpoofingCount} app(s) with location spoofing / mock GPS capability detected, plus ${summary.overPrivilegedAppsCount} over-privileged app(s)."
                    summary.overPrivilegedAppsCount > 0 ->
                        "${summary.overPrivilegedAppsCount} app(s) hold sensitive permissions (Contacts, Camera, Location, Audio, Video/Media) that do not appear necessary for their function."
                    else ->
                        "Inspect Contacts, Camera, Location, Audio & Video permissions, GPS spoofing apps, and timestamped permission change alerts."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (summary.appsWithSensitivePermissions > 0 || hasSpoofer) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "Contacts" to summary.contactsCount,
                        "Camera" to summary.cameraCount,
                        "Location" to summary.locationCount,
                        "Audio" to summary.audioCount,
                        "Video/Media" to summary.videoMediaCount,
                        "GPS Spoof" to summary.locationSpoofingCount,
                    ).forEach { (label, count) ->
                        val highlightSpoof = label == "GPS Spoof" && count > 0
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (highlightSpoof) {
                                securityColors.alertRedContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                1.dp,
                                if (highlightSpoof) {
                                    securityColors.alertRed.copy(alpha = 0.5f)
                                } else {
                                    securityColors.cardBorder.copy(alpha = 0.7f)
                                },
                            ),
                        ) {
                            Text(
                                text = "$label: $count",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (highlightSpoof) securityColors.alertRed else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onOpenPermissionAudit,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("dashboard_open_permission_audit"),
            ) {
                Icon(
                    imageVector = Icons.Filled.AdminPanelSettings,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text("Open App Permission Audit")
            }
        }
    }
}

