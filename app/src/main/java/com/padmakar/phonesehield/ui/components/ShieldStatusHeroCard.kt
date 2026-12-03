package com.padmakar.phonesehield.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import com.padmakar.phonesehield.ui.theme.TextIcePrimary
import com.padmakar.phonesehield.ui.theme.TextSlateSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShieldStatusHeroCard(
    summary: SecuritySummary,
    isMonitoringActive: Boolean,
    monitoringDurationMillis: Long,
    onToggleMonitoring: () -> Unit,
    modifier: Modifier = Modifier,
    isCameraFgsActive: Boolean = false,
) {
    val securityColors = LocalSecurityColors.current
    val hasAlert = summary.hasSuspiciousActivity
    val accentColor = when {
        hasAlert -> securityColors.alertRed
        isMonitoringActive -> securityColors.statusGreen
        else -> securityColors.standbyAmber
    }

    val statusTitle = when {
        hasAlert -> "Suspicious Activity Detected"
        isMonitoringActive -> "Monitoring Active"
        else -> "Monitoring Stopped"
    }
    val statusSubtitle = when {
        hasAlert -> "${summary.unacknowledgedSuspiciousCount} unacknowledged alerts • ${summary.unreviewedPhotoCount} unreviewed photos"
        isMonitoringActive && isCameraFgsActive ->
            "Foreground service + front-camera unlock FGS active (subject to Android OS constraints)."
        isMonitoringActive -> "Foreground service listening for Screen ON/OFF and Unlock broadcasts."
        else -> "Start monitoring to record real-time screen & unlock broadcasts."
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("shield_status_hero_card"),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.34f)),
        colors = CardDefaults.cardColors(containerColor = securityColors.heroNavyStart),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_shield_hero),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.32f),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                securityColors.heroNavyStart.copy(alpha = 0.94f),
                                securityColors.heroNavyEnd.copy(alpha = 0.80f),
                            )
                        )
                    )
            )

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
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusBadge(
                            label = when {
                                hasAlert -> "Alert Review"
                                isMonitoringActive -> "Live Guard"
                                else -> "Standby"
                            },
                            tone = when {
                                hasAlert -> BadgeTone.DANGER
                                isMonitoringActive -> BadgeTone.SUCCESS
                                else -> BadgeTone.STANDBY
                            },
                            testTag = "hero_status_badge",
                        )
                        if (isMonitoringActive && isCameraFgsActive) {
                            StatusBadge(
                                label = "Front Cam FGS",
                                tone = BadgeTone.INFO,
                                showDot = false,
                                testTag = "hero_camera_fgs_badge",
                            )
                        }
                    }

                    Text(
                        text = "DURATION ${formatMonitoringDuration(monitoringDurationMillis)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextIcePrimary,
                        modifier = Modifier.testTag("hero_monitoring_duration"),
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.24f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = when {
                                    hasAlert -> Icons.Filled.GppBad
                                    isMonitoringActive -> Icons.Filled.VerifiedUser
                                    else -> Icons.Filled.PauseCircle
                                },
                                contentDescription = statusTitle,
                                tint = accentColor,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = statusTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextIcePrimary,
                        )
                        Text(
                            text = statusSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSlateSecondary,
                        )
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                    Text(
                        text = if (summary.lastEventTimestampMillis != null) {
                            "Last log: ${formatSecurityTimestamp(summary.lastEventTimestampMillis)}"
                        } else {
                            "No events logged yet"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSlateSecondary,
                        modifier = Modifier.padding(end = 8.dp),
                    )

                    Button(
                        onClick = onToggleMonitoring,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isMonitoringActive) {
                                securityColors.alertRedContainer
                            } else {
                                securityColors.statusGreen
                            },
                            contentColor = if (isMonitoringActive) {
                                securityColors.alertRed
                            } else {
                                securityColors.heroNavyStart
                            },
                        ),
                        border = if (isMonitoringActive) {
                            BorderStroke(1.dp, securityColors.alertRed.copy(alpha = 0.42f))
                        } else {
                            null
                        },
                        modifier = Modifier.testTag("toggle_monitoring_button"),
                    ) {
                        Icon(
                            imageVector = if (isMonitoringActive) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                            contentDescription = if (isMonitoringActive) "Stop monitoring" else "Start monitoring",
                            modifier = Modifier.padding(end = 6.dp),
                        )
                        Text(if (isMonitoringActive) "Stop Monitoring" else "Start Monitoring")
                    }
                }
            }
        }
    }
}
