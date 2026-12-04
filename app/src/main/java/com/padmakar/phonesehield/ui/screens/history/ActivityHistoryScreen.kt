package com.padmakar.phonesehield.ui.screens.history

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.padmakar.phonesehield.domain.model.CaptureStatus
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityHistoryScreen(
    modifier: Modifier = Modifier,
    viewModel: ActivityHistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val securityColors = LocalSecurityColors.current
    val context = LocalContext.current

    uiState.selectedEvent?.let { event ->
        EventDetailDialog(
            event = event,
            linkedPhoto = uiState.selectedEventPhoto,
            onAcknowledge = { viewModel.acknowledgeEvent(event.id) },
            onDismiss = viewModel::closeEventDetails,
        )
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPad = if (maxWidth >= 600.dp) 24.dp else 16.dp
        val stackSearchAndSort = maxWidth < 560.dp
        val scrollFiltersWithList = maxHeight < 520.dp

        val filterChipRows: @Composable (Modifier) -> Unit = { rowMod ->
            Column(modifier = rowMod) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 2.dp),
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
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = uiState.selectedEventType == null,
                        onClick = { viewModel.selectEventType(null) },
                        label = { Text("All Types") },
                        modifier = Modifier.testTag("filter_chip_all"),
                    )

                    EventType.entries.forEach { eventType ->
                        val isSuspiciousChip = eventType == EventType.FAILED_AUTH ||
                            eventType == EventType.INTRUDER_CAPTURE ||
                            eventType == EventType.CHARGER_DISCONNECTED ||
                            eventType == EventType.EDR_DETECTION ||
                            eventType == EventType.PERMISSION_ALERT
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
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("activity_history_screen"),
        ) {
            val launchCsvExport = {
                val csvText = viewModel.buildCsvExportText()
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_SUBJECT, "PhoneShield Security Activity Export")
                    putExtra(Intent.EXTRA_TEXT, csvText)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(shareIntent, "Export Activity Log (CSV)"))
                }
                Unit
            }

            if (stackSearchAndSort) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPad, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HistorySearchField(
                        query = uiState.searchQuery,
                        onQueryChange = viewModel::updateSearchQuery,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = launchCsvExport,
                            enabled = uiState.events.isNotEmpty(),
                            modifier = Modifier.testTag("history_export_csv_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Share,
                                contentDescription = "Export CSV",
                                modifier = Modifier.padding(end = 4.dp),
                            )
                            Text("Export CSV")
                        }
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
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPad, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HistorySearchField(
                        query = uiState.searchQuery,
                        onQueryChange = viewModel::updateSearchQuery,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = launchCsvExport,
                        enabled = uiState.events.isNotEmpty(),
                        modifier = Modifier.testTag("history_export_csv_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = "Export CSV",
                            modifier = Modifier.padding(end = 4.dp),
                        )
                        Text("Export CSV")
                    }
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
            }

            if (!scrollFiltersWithList) {
                filterChipRows(Modifier.padding(horizontal = horizontalPad))
            }

            if (uiState.isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            } else {
                val listState = rememberLazyListState()
                LaunchedEffect(listState, uiState.hasMore, uiState.events.size) {
                    snapshotFlow {
                        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        val totalItems = listState.layoutInfo.totalItemsCount
                        totalItems > 0 && lastVisible >= totalItems - 3
                    }
                        .distinctUntilChanged()
                        .collect { nearEnd ->
                            if (nearEnd && uiState.hasMore) {
                                viewModel.loadMoreEvents()
                            }
                        }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = horizontalPad,
                        end = horizontalPad,
                        top = 12.dp,
                        bottom = 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (scrollFiltersWithList) {
                        item(key = "history_filters_inline") {
                            filterChipRows(Modifier.fillMaxWidth())
                        }
                    }

                    if (uiState.unacknowledgedAlertsCount > 0) {
                        item(key = "unacknowledged_alerts_banner") {
                            Card(
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(
                                    containerColor = securityColors.alertRedContainer.copy(alpha = 0.72f),
                                ),
                                border = BorderStroke(1.dp, securityColors.alertRed.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("unacknowledged_alerts_banner"),
                            ) {
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(end = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.NotificationsActive,
                                            contentDescription = "Unacknowledged alerts",
                                            tint = securityColors.alertRed,
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "${uiState.unacknowledgedAlertsCount} unacknowledged alerts",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = "Shown on the Activity tab badge until you acknowledge them.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = viewModel::acknowledgeAllSuspicious,
                                        modifier = Modifier.testTag("acknowledge_all_alerts_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DoneAll,
                                            contentDescription = null,
                                            modifier = Modifier.padding(end = 6.dp),
                                        )
                                        Text("Acknowledge All")
                                    }
                                }
                            }
                        }
                    }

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

                        item(key = "history_pagination_footer") {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .testTag("history_pagination_footer"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Showing ${uiState.events.size} of ${uiState.totalMatchingCount} events",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                                if (uiState.hasMore) {
                                    OutlinedButton(
                                        onClick = viewModel::loadMoreEvents,
                                        modifier = Modifier.testTag("history_load_more_button"),
                                    ) {
                                        Text("Load More (+${ActivityHistoryViewModel.PAGE_SIZE})")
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

@Composable
private fun HistorySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.testTag("history_search_input"),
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
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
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
}

@OptIn(ExperimentalLayoutApi::class)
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.headlineSmall,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (event.isOwnAppServiceLog) {
                        StatusBadge(
                            label = "Own App Service",
                            tone = BadgeTone.INFO,
                            showDot = false,
                        )
                    }
                    StatusBadge(
                        label = "${event.eventType.displayName} • ${event.detectionMethod.displayName}",
                        tone = if (event.isSuspicious) BadgeTone.DANGER else detectionTone,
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
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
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
                        event.captureStatus?.let { status ->
                            Text(
                                text = "Capture Status: ${status.displayName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        event.captureFailureReason?.let { reason ->
                            Text(
                                text = "Reason: $reason",
                                style = MaterialTheme.typography.labelSmall,
                                color = securityColors.standbyAmber,
                            )
                        }
                        event.metadataNote?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                val path = linkedPhoto?.filePath ?: event.photoPath
                path?.let { photoFilePath ->
                    val file = File(photoFilePath)
                    if (file.exists()) {
                        AsyncImage(
                            model = file,
                            contentDescription = linkedPhoto?.triggerReason ?: event.title,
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
            }
        },
    )
}
