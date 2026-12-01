package com.padmakar.phonesehield.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.StopCircle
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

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
                .padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(accentColor),
            )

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = event.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    StatusBadge(
                        label = event.detectionMethod.displayName,
                        tone = badgeTone,
                        showDot = false,
                    )
                }

                Text(
                    text = event.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${event.eventType.displayName} • ${formatSecurityTimestamp(event.timestampMillis)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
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
