package com.padmakar.phonesehield.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.PowerOff
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SecurityEventRow(
    event: SecurityEvent,
    onAcknowledge: ((Long) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    val isSuspicious = event.isSuspicious

    val accentColor = when {
        isSuspicious -> securityColors.alertRed
        event.eventType == EventType.MONITORING_STOPPED || event.severity == EventSeverity.LOW ->
            securityColors.standbyAmber
        else -> securityColors.statusGreen
    }

    val badgeTone = when {
        isSuspicious -> BadgeTone.DANGER
        event.detectionMethod == DetectionMethod.INFERRED -> BadgeTone.INFO
        event.detectionMethod == DetectionMethod.UNAVAILABLE -> BadgeTone.STANDBY
        else -> BadgeTone.SUCCESS
    }

    val icon = when (event.eventType) {
        EventType.SCREEN_ON -> Icons.Filled.Smartphone
        EventType.SCREEN_OFF -> Icons.Filled.ScreenLockPortrait
        EventType.DEVICE_UNLOCK -> Icons.Filled.LockOpen
        EventType.FAILED_AUTH -> Icons.Filled.GppMaybe
        EventType.INTRUDER_CAPTURE -> Icons.Filled.CameraAlt
        EventType.APP_USAGE -> Icons.Filled.Apps
        EventType.MONITORING_STARTED -> Icons.Filled.PlayCircle
        EventType.MONITORING_STOPPED -> Icons.Filled.StopCircle
        EventType.CHARGER_DISCONNECTED -> Icons.Filled.PowerOff
        EventType.EDR_DETECTION -> Icons.Filled.Policy
        EventType.PERMISSION_ALERT -> Icons.Filled.AdminPanelSettings
        EventType.RESPONSE_ACTION -> Icons.Filled.VerifiedUser
        EventType.OWNER_VERIFIED_WITH_OTHERS -> Icons.Filled.VerifiedUser
    }

    Card(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        modifier = modifier
            .fillMaxWidth()
            .testTag("security_event_row_${event.id}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (isSuspicious) accentColor.copy(alpha = 0.45f) else securityColors.cardBorder,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val barWidth = 4.dp.toPx()
                    val insetY = 12.dp.toPx()
                    val barHeight = (size.height - insetY * 2f).coerceAtLeast(24.dp.toPx())
                    drawRoundRect(
                        color = accentColor,
                        topLeft = Offset(12.dp.toPx(), insetY),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                }
                .padding(start = 24.dp, top = 14.dp, end = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = event.eventType.displayName,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (event.isOwnAppServiceLog) {
                        StatusBadge(
                            label = "Own App",
                            tone = BadgeTone.INFO,
                            showDot = false,
                            testTag = "own_app_badge_${event.id}",
                        )
                    }
                    StatusBadge(
                        label = event.detectionMethod.displayName,
                        tone = badgeTone,
                        showDot = false,
                    )
                    event.captureStatus?.let { status ->
                        StatusBadge(
                            label = status.displayName,
                            tone = when (status) {
                                CaptureStatus.CAPTURED -> BadgeTone.SUCCESS
                                CaptureStatus.PHOTO_UNAVAILABLE,
                                CaptureStatus.SKIPPED -> BadgeTone.STANDBY
                                CaptureStatus.FAILED -> BadgeTone.DANGER
                            },
                            showDot = false,
                        )
                    }
                }

                Text(
                    text = event.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "${event.eventType.displayName} • ${formatSecurityTimestamp(event.timestampMillis)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 8.dp),
                    )

                    if (!event.isAcknowledged && isSuspicious && onAcknowledge != null) {
                        TextButton(
                            onClick = { onAcknowledge(event.id) },
                            modifier = Modifier.testTag("acknowledge_event_${event.id}"),
                        ) {
                            Text("Acknowledge")
                        }
                    }
                }
            }
        }
    }
}
