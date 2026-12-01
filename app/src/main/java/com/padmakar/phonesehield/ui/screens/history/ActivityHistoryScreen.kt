package com.padmakar.phonesehield.ui.screens.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.padmakar.phonesehield.domain.model.DateRangeFilter
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.EmptySecurityState
import com.padmakar.phonesehield.ui.components.SecurityEventRow
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.components.formatFullSecurityTimestamp
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors
import java.io.File

@Composable
fun ActivityHistoryScreen(
    modifier: Modifier = Modifier,
    viewModel: ActivityHistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val securityColors = LocalSecurityColors.current

    uiState.selectedEvent?.let { event ->
        EventDetailDialog(
            event = event,
            linkedPhoto = uiState.selectedEventPhoto,
            onAcknowledge = { viewModel.acknowledgeEvent(event.id) },
            onDismiss = viewModel::closeEventDetails,
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("activity_history_screen"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                modifier = Modifier
                    .weight(1f)
                    .testTag("history_search_input"),
                placeholder = {
                    Text(stringResource(R.string.history_search_hint))
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Search activity logs",
                    )
                },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.updateSearchQuery("") },
                            modifier = Modifier.testTag("history_search_clear"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Clear,
                                contentDescription = "Clear search",
                            )
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
            )

            OutlinedButton(
                onClick = viewModel::toggleSortOrder,
                modifier = Modifier.testTag("history_sort_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.SwapVert,
                    contentDescription = "Sort order",
                    modifier = Modifier.padding(end = 4.dp),
                )
                Text(uiState.sortOrder.label)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DateRangeFilter.entries.forEach { range ->
                FilterChip(
                    selected = uiState.selectedDateRange == range,
                    onClick = { viewModel.selectDateRange(range) },
                    label = { Text(range.label) },
                    modifier = Modifier.testTag("date_chip_${range.name.lowercase()}"),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = uiState.selectedEventType == null,
                onClick = { viewModel.selectEventType(null) },
                label = { Text("All Types") },
                modifier = Modifier.testTag("filter_chip_all"),
            )

            EventType.entries.forEach { eventType ->
                val isSuspiciousChip = eventType == EventType.FAILED_AUTH || eventType == EventType.INTRUDER_CAPTURE
                FilterChip(
                    selected = uiState.selectedEventType == eventType,
                    onClick = {
                        viewModel.selectEventType(
                            if (uiState.selectedEventType == eventType) null else eventType
                        )
                    },
                    label = { Text(eventType.displayName) },
                    colors = if (isSuspiciousChip) {
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = securityColors.alertRedContainer,
                            selectedLabelColor = securityColors.alertRed,
                        )
                    } else {
                        FilterChipDefaults.filterChipColors()
                    },
                    modifier = Modifier.testTag("filter_chip_${eventType.name.lowercase()}"),
                )
            }
        }

        if (uiState.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.events.isEmpty()) {
                    item(key = "empty_history") {
                        EmptySecurityState(
                            title = stringResource(R.string.history_empty_title),
                            body = "No matching device events are currently stored. Start monitoring on the Dashboard or adjust your filters.",
                            icon = Icons.Filled.History,
                            badgeLabel = if (uiState.searchQuery.isNotBlank() || uiState.selectedEventType != null) {
                                "No Matching Records"
                            } else {
                                "Ledger Empty"
                            },
                            testTag = "history_empty_state",
                        )
                    }
                } else {
                    items(
                        items = uiState.events,
                        key = { it.id },
                    ) { event ->
                        SecurityEventRow(
                            event = event,
                            onAcknowledge = viewModel::acknowledgeEvent,
                            onClick = { viewModel.openEventDetails(event.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EventDetailDialog(
    event: SecurityEvent,
    linkedPhoto: IntruderPhoto?,
    onAcknowledge: () -> Unit,
    onDismiss: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    val detectionTone = when (event.detectionMethod) {
        DetectionMethod.DETECTED -> BadgeTone.SUCCESS
        DetectionMethod.INFERRED -> BadgeTone.INFO
        DetectionMethod.UNAVAILABLE -> BadgeTone.STANDBY
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.headlineSmall,
                )
                StatusBadge(
                    label = "${event.eventType.displayName} • ${event.detectionMethod.displayName}",
                    tone = if (event.isSuspicious) BadgeTone.DANGER else detectionTone,
                    showDot = false,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = event.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, securityColors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Classification: ${event.detectionMethod.displayName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = event.detectionMethod.explanation,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(color = securityColors.cardBorder)
                        Text(
                            text = "Source: ${event.sourceModule}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Recorded: ${formatFullSecurityTimestamp(event.timestampMillis)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        event.metadataNote?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                linkedPhoto?.let { photo ->
                    val file = File(photo.filePath)
                    if (file.exists()) {
                        AsyncImage(
                            model = file,
                            contentDescription = photo.triggerReason,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (!event.isAcknowledged && event.isSuspicious) {
                TextButton(
                    onClick = onAcknowledge,
                    modifier = Modifier.testTag("event_detail_acknowledge"),
                ) {
                    Text("Acknowledge")
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("event_detail_close"),
            ) {
                Text("Close")
            }
        },
    )
}
