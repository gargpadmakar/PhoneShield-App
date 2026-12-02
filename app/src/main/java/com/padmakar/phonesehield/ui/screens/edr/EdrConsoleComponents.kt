package com.padmakar.phonesehield.ui.screens.edr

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
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.unit.dp
import com.padmakar.phonesehield.domain.model.DeviceIntegritySnapshot
import com.padmakar.phonesehield.domain.model.EdrFinding
import com.padmakar.phonesehield.domain.model.EdrRemediationTarget
import com.padmakar.phonesehield.domain.model.InstalledAppRiskItem
import com.padmakar.phonesehield.domain.model.NetworkPostureSnapshot
import com.padmakar.phonesehield.domain.model.ThreatSeverity
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EdrFindingCard(
    finding: EdrFinding,
    onRemediate: (EdrFinding) -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val (accent, tone) = when {
        !finding.isActiveThreat -> securityColors.statusGreen to BadgeTone.SUCCESS
        finding.severity == ThreatSeverity.CRITICAL || finding.severity == ThreatSeverity.HIGH ->
            securityColors.alertRed to BadgeTone.DANGER
        finding.severity == ThreatSeverity.MEDIUM ->
            securityColors.standbyAmber to BadgeTone.STANDBY
        else -> MaterialTheme.colorScheme.primary to BadgeTone.INFO
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            width = 1.dp,
            color = if (finding.isActiveThreat &&
                (finding.severity == ThreatSeverity.CRITICAL || finding.severity == ThreatSeverity.HIGH)
            ) {
                accent.copy(alpha = 0.45f)
            } else {
                securityColors.cardBorder
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("edr_finding_${finding.id}"),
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
                        imageVector = if (finding.isActiveThreat) Icons.Filled.Warning else Icons.Filled.CheckCircle,
                        contentDescription = finding.severity.label,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = finding.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                StatusBadge(
                    label = "${finding.category.label} • ${finding.severity.label}",
                    tone = tone,
                    showDot = finding.isActiveThreat,
                )
            }

            Text(
                text = finding.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = "Playbook: ${finding.recommendation}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }

            if (finding.remediationTarget != EdrRemediationTarget.NONE && finding.remediationLabel != null) {
                OutlinedButton(
                    onClick = { onRemediate(finding) },
                    modifier = Modifier.testTag("edr_remediate_${finding.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Build,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(finding.remediationLabel)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkAndIntegrityCards(
    network: NetworkPostureSnapshot,
    integrity: DeviceIntegritySnapshot,
    onOpenNetworkSettings: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, securityColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("edr_network_card"),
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
                            imageVector = if (network.isVpnActive) Icons.Filled.VpnLock else Icons.Filled.NetworkCheck,
                            contentDescription = "Network transport shield",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Network & DNS Transport Shield",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    StatusBadge(
                        label = network.transportLabel,
                        tone = when {
                            network.isCaptivePortal -> BadgeTone.DANGER
                            network.isVpnActive || network.isPrivateDnsActive -> BadgeTone.SUCCESS
                            network.isConnected -> BadgeTone.STANDBY
                            else -> BadgeTone.INFO
                        },
                        showDot = network.isConnected,
                    )
                }

                Text(
                    text = network.riskSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                HorizontalDivider(color = securityColors.cardBorder)

                TelemetryRow("VPN Tunnel", if (network.isVpnActive) "Active" else "Not Detected")
                TelemetryRow(
                    "Private DNS (DoT)",
                    if (network.isPrivateDnsActive) {
                        "Enabled (${network.privateDnsHost ?: "Automatic"})"
                    } else {
                        "Disabled"
                    },
                )
                TelemetryRow(
                    "Captive Portal Check",
                    if (network.isCaptivePortal) "Intercept Detected" else "Clean",
                )

                OutlinedButton(
                    onClick = onOpenNetworkSettings,
                    modifier = Modifier.testTag("edr_network_settings_button"),
                ) {
                    Text("Configure Private DNS / Network")
                }
            }
        }

        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, securityColors.cardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("edr_integrity_card"),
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
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "OS Integrity",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "OS & Hardware Integrity Telemetry",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                HorizontalDivider(color = securityColors.cardBorder)

                TelemetryRow(
                    "USB Debugging (ADB)",
                    if (integrity.isUsbDebuggingEnabled) "Enabled (Risk)" else "Disabled",
                )
                TelemetryRow(
                    "Developer Options",
                    if (integrity.isDeveloperOptionsEnabled) "Unlocked" else "Locked",
                )
                TelemetryRow(
                    "Root / Test-Keys",
                    if (integrity.hasRootIndicators || integrity.isTestKeysBuild) "Indicators Found" else "Clean",
                )
                TelemetryRow(
                    "Security Patch Level",
                    integrity.securityPatchAgeDays?.let { "${integrity.securityPatchLevel} (${it}d ago)" }
                        ?: integrity.securityPatchLevel,
                )
                TelemetryRow(
                    "Screen Auto-Lock",
                    "${(integrity.screenTimeoutMillis / 1_000L).coerceAtLeast(1L)}s",
                )
                TelemetryRow(
                    "Storage Encryption",
                    if (integrity.isStorageEncrypted) "Active" else "Inactive",
                )

                OutlinedButton(
                    onClick = onOpenSecuritySettings,
                    modifier = Modifier.testTag("edr_security_settings_button"),
                ) {
                    Text("Open Device Security Settings")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InstalledAppRiskCard(
    app: InstalledAppRiskItem,
    onInspectApp: () -> Unit,
    onToggleTrust: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val tone = when {
        app.isTrusted -> BadgeTone.SUCCESS
        app.severity == ThreatSeverity.HIGH || app.severity == ThreatSeverity.CRITICAL -> BadgeTone.DANGER
        app.severity == ThreatSeverity.MEDIUM -> BadgeTone.STANDBY
        else -> BadgeTone.INFO
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            width = 1.dp,
            color = if (!app.isTrusted && app.riskScore >= 60) {
                securityColors.alertRed.copy(alpha = 0.45f)
            } else {
                securityColors.cardBorder
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("edr_app_card_${app.packageName}"),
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
                            imageVector = if (app.isTrusted) Icons.Filled.VerifiedUser else Icons.Filled.Apps,
                            contentDescription = app.appName,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "${app.appName} (v${app.versionName})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${app.packageName} • ${app.installerLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                StatusBadge(
                    label = if (app.isTrusted) "Trusted" else "Risk ${app.riskScore}/100",
                    tone = tone,
                    showDot = !app.isTrusted && app.riskScore >= 60,
                )
            }

            if (app.riskReasons.isNotEmpty()) {
                Text(
                    text = app.riskReasons.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (app.riskyPermissions.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    app.riskyPermissions.forEach { perm ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, securityColors.cardBorder),
                        ) {
                            Text(
                                text = perm,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            LinearProgressIndicator(
                progress = { (app.riskScore / 100f).coerceIn(0f, 1f) },
                color = when {
                    app.isTrusted -> securityColors.statusGreen
                    app.riskScore >= 60 -> securityColors.alertRed
                    app.riskScore >= 35 -> securityColors.standbyAmber
                    else -> MaterialTheme.colorScheme.primary
                },
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedButton(
                    onClick = onInspectApp,
                    modifier = Modifier.testTag("edr_app_inspect_${app.packageName}"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("App Info / Uninstall")
                }

                TextButton(
                    onClick = onToggleTrust,
                    modifier = Modifier.testTag("edr_app_trust_${app.packageName}"),
                ) {
                    Text(if (app.isTrusted) "Remove Trust" else "Mark Trusted")
                }
            }
        }
    }
}

@Composable
private fun TelemetryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
