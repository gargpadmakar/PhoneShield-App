package com.padmakar.phonesehield.ui.screens.manual

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CameraFront
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.padmakar.phonesehield.ui.components.BadgeTone
import com.padmakar.phonesehield.ui.components.StatusBadge
import com.padmakar.phonesehield.ui.theme.LocalSecurityColors

private enum class ManualTopic(val label: String) {
    ALL("All Topics"),
    QUICK_START("Quick Start"),
    SCREEN_TIME("Screen Time"),
    EDR("EDR Console"),
    ANTI_THEFT("Unlock & Alarm"),
    REPORTS_PRIVACY("Reports & Privacy"),
}

private enum class ManualActionType {
    OPEN_SETTINGS,
    OPEN_EDR,
}

private data class ManualSectionItem(
    val id: String,
    val topic: ManualTopic,
    val title: String,
    val badge: String,
    val badgeTone: BadgeTone,
    val summary: String,
    val icon: ImageVector,
    val steps: List<String>,
    val note: String? = null,
    val actionLabel: String? = null,
    val actionType: ManualActionType? = null,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserManualScreen(
    onOpenSettings: () -> Unit = {},
    onOpenEdr: () -> Unit = {},
    onReplayWalkthrough: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedTopic by remember { mutableStateOf(ManualTopic.ALL) }
    var expandedIds by remember {
        mutableStateOf(setOf("quick_start", "unlock_capture"))
    }

    val sections = remember { buildManualSections() }
    val topicCounts = remember(sections) {
        buildMap {
            put(ManualTopic.ALL, sections.size)
            ManualTopic.entries.filter { it != ManualTopic.ALL }.forEach { topic ->
                put(topic, sections.count { it.topic == topic })
            }
        }
    }
    val filteredSections = remember(sections, searchQuery, selectedTopic) {
        val query = searchQuery.trim()
        sections.filter { item ->
            val topicMatches = selectedTopic == ManualTopic.ALL || item.topic == selectedTopic
            val queryMatches = query.isEmpty() ||
                item.title.contains(query, ignoreCase = true) ||
                item.summary.contains(query, ignoreCase = true) ||
                item.topic.label.contains(query, ignoreCase = true) ||
                item.steps.any { it.contains(query, ignoreCase = true) } ||
                (item.note?.contains(query, ignoreCase = true) == true)
            topicMatches && queryMatches
        }
    }

    val filteredIds = remember(filteredSections) { filteredSections.map { it.id }.toSet() }
    val allExpanded = filteredIds.isNotEmpty() && filteredIds.all { expandedIds.contains(it) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPad = if (maxWidth >= 600.dp) 24.dp else 16.dp

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("user_manual_screen"),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = 12.dp,
                bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "manual_hero") {
                ManualHeroCard(
                    onOpenSettings = onOpenSettings,
                    onOpenEdr = onOpenEdr,
                    onReplayWalkthrough = onReplayWalkthrough,
                )
            }

            item(key = "manual_search_and_topics") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_search_input"),
                        placeholder = { Text("Search face lock, burst mode, Screen Time, EDR, or FAQ…") },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Search, contentDescription = "Search manual")
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Clear manual search",
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                    )

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(ManualTopic.entries) { topic ->
                            val count = topicCounts[topic] ?: 0
                            FilterChip(
                                selected = selectedTopic == topic,
                                onClick = { selectedTopic = topic },
                                label = { Text("${topic.label} ($count)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                modifier = Modifier.testTag("manual_topic_${topic.name}"),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${filteredSections.size} of ${sections.size} guide sections",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (filteredSections.isNotEmpty() && searchQuery.isBlank()) {
                            TextButton(
                                onClick = {
                                    expandedIds = if (allExpanded) {
                                        expandedIds - filteredIds
                                    } else {
                                        expandedIds + filteredIds
                                    }
                                },
                                modifier = Modifier.testTag("manual_expand_collapse_all"),
                            ) {
                                Icon(
                                    imageVector = if (allExpanded) Icons.Filled.UnfoldLess else Icons.Filled.UnfoldMore,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .padding(end = 4.dp),
                                )
                                Text(if (allExpanded) "Collapse All" else "Expand All")
                            }
                        }
                    }
                }
            }

            if (filteredSections.isEmpty()) {
                item(key = "manual_empty_search") {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(1.dp, securityColors.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "No matching guide sections",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Try clearing the search box or choosing All Topics to view every PhoneShield & EDR walkthrough.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = {
                                    searchQuery = ""
                                    selectedTopic = ManualTopic.ALL
                                },
                            ) {
                                Text("Reset Filters")
                            }
                        }
                    }
                }
            } else {
                items(filteredSections, key = { it.id }) { section ->
                    val expanded = expandedIds.contains(section.id) || searchQuery.isNotBlank()
                    ManualAccordionCard(
                        item = section,
                        expanded = expanded,
                        onToggle = {
                            expandedIds = if (expandedIds.contains(section.id)) {
                                expandedIds - section.id
                            } else {
                                expandedIds + section.id
                            }
                        },
                        onAction = { actionType ->
                            when (actionType) {
                                ManualActionType.OPEN_SETTINGS -> onOpenSettings()
                                ManualActionType.OPEN_EDR -> onOpenEdr()
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualHeroCard(
    onOpenSettings: () -> Unit,
    onOpenEdr: () -> Unit,
    onReplayWalkthrough: () -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = 0.14f),
                                tertiaryColor.copy(alpha = 0.08f),
                                primaryColor.copy(alpha = 0f),
                            ),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height),
                        ),
                    )
                }
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.25f)),
                ) {
                    Box(
                        modifier = Modifier.size(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MenuBook,
                            contentDescription = "PhoneShield User Manual",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "PhoneShield Security Handbook",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Complete setup guide for Owner Face Lock, Endpoint EDR, Data Guard, Permission Audit, and Screen Time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusBadge(label = "100% On-Device", tone = BadgeTone.SUCCESS, showDot = false)
                StatusBadge(label = "5-Angle Face ML", tone = BadgeTone.INFO, showDot = false)
                StatusBadge(label = "3-Frame Burst", tone = BadgeTone.INFO, showDot = false)
                StatusBadge(label = "Play-Compliant", tone = BadgeTone.STANDBY, showDot = false)
            }

            HorizontalDivider(color = securityColors.cardBorder.copy(alpha = 0.6f))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("manual_jump_settings_button"),
                ) {
                    Text("Settings & Face Lock")
                }
                OutlinedButton(
                    onClick = onOpenEdr,
                    modifier = Modifier.testTag("manual_jump_edr_button"),
                ) {
                    Text("EDR Console")
                }
                FilledTonalButton(
                    onClick = onReplayWalkthrough,
                    modifier = Modifier.testTag("manual_replay_walkthrough_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier
                            .size(18.dp)
                            .padding(end = 4.dp),
                    )
                    Text("Replay Walkthrough")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualAccordionCard(
    item: ManualSectionItem,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAction: (ManualActionType) -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    val borderColor = if (expanded) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    } else {
        securityColors.cardBorder
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (expanded) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("manual_card_${item.id}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .minimumInteractiveComponentSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                ) {
                    Box(
                        modifier = Modifier.size(42.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.title,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StatusBadge(
                            label = item.badge,
                            tone = item.badgeTone,
                            showDot = false,
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                text = item.topic.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Text(
                        text = item.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "Collapse section" else "Expand section",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(4.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HorizontalDivider(color = securityColors.cardBorder)

                    item.steps.forEachIndexed { index, step ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                val stepNum = (index + 1).toString().padStart(2, '0')
                                Text(
                                    text = stepNum,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                            Text(
                                text = step,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(top = 2.dp),
                            )
                        }
                    }

                    item.note?.let { noteText ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = securityColors.standbyAmberContainer.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, securityColors.standbyAmber.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = "Note",
                                    tint = securityColors.standbyAmber,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .padding(top = 1.dp),
                                )
                                Text(
                                    text = noteText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    if (item.actionLabel != null && item.actionType != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            FilledTonalButton(
                                onClick = { onAction(item.actionType) },
                                modifier = Modifier.testTag("manual_action_${item.id}"),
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

private fun buildManualSections(): List<ManualSectionItem> = listOf(
    ManualSectionItem(
        id = "quick_start",
        topic = ManualTopic.QUICK_START,
        title = "1. First-Time Setup Checklist",
        badge = "6 Steps",
        badgeTone = BadgeTone.INFO,
        summary = "Activate core telemetry, Screen Time, failed-unlock monitoring, and biometric lock in under two minutes.",
        icon = Icons.Filled.CheckCircle,
        steps = listOf(
            "After the CRED-style torch splash, swipe through the animated 5-slide PhoneShield Walkthrough (you can replay it anytime from User Manual or Settings).",
            "On Home, tap Start Monitoring to launch the persistent PhoneShield Foreground Service.",
            "Open Settings → Grant Camera Permission and enable Unlock Photo Monitoring + Explicit Consent if you want front-camera unlock verification.",
            "Open Settings → Usage Access → toggle PhoneShield ON so Today's Screen Time donut and 7-day app usage charts populate.",
            "Open Settings → Device Admin → Activate PhoneShield Admin so Android can report failed lockscreen attempts where supported.",
            "Optional: Enable Biometric / Device Lock in Settings so nobody can open your Activity Ledger or Intruder Vault without your fingerprint or PIN.",
        ),
        actionLabel = "Go to Settings",
        actionType = ManualActionType.OPEN_SETTINGS,
    ),
    ManualSectionItem(
        id = "screen_time",
        topic = ManualTopic.SCREEN_TIME,
        title = "2. Interactive Screen Time Donut & App Breakdown",
        badge = "Live Stats",
        badgeTone = BadgeTone.SUCCESS,
        summary = "Digital Wellbeing-style animated donut chart with perimeter labels, tap-to-inspect slices, Unlocks & Active Apps, and clean own-app filtering.",
        icon = Icons.Filled.AccessTime,
        steps = listOf(
            "Home renders an animated Digital Wellbeing-style Screen Time Donut displaying Today's total duration in the center, non-clipping perimeter app labels (with Other grouping), Unlocks today, and Active Apps.",
            "Tap any colored arc slice on the donut to highlight and inspect that app's exact duration and share percentage in the center readout.",
            "Tap Screen Time Details (or open Screen Time from Reports) to enter the full Screen Time Log window with complete per-app durations and percentage shares.",
            "PhoneShield automatically excludes itself from Screen Time totals and Active App counts so background security checks do not inflate your personal screen usage.",
        ),
        note = "Android only exposes app usage metrics after you grant Usage Access in System Settings. PhoneShield computes per-day buckets locally across installed apps and never uploads activity.",
    ),
    ManualSectionItem(
        id = "edr_console",
        topic = ManualTopic.EDR,
        title = "3. EDR Threat & Response Console",
        badge = "Endpoint EDR",
        badgeTone = BadgeTone.INFO,
        summary = "Audit device integrity, USB Debugging/ADB, Private DNS, VPN shield, sideloaded apps, and sensitive permissions.",
        icon = Icons.Filled.Security,
        steps = listOf(
            "Open Endpoint EDR from the Home quick card to run an on-demand inspection or review the live 0–100 EDR Risk Score.",
            "Device Integrity Posture checks Bootloader/Root/Test-Keys, USB Debugging (ADB), Developer Options, Encryption, Screen Lock, and Android Security Patch age.",
            "Live Network & Sensor Monitor tracks Wi-Fi/Cellular/VPN status, Private DNS encryption state, and real-time ADB or Charger events when monitoring is active.",
            "Installed App Risk Audit flags sideloaded apps (missing Play Store/trusted installer) and sensitive permissions like Accessibility Services, Overlay, Install Packages, or Background Location.",
            "Tap Trust on verified third-party apps (such as F-Droid or enterprise tools) to whitelist them from sideloaded warnings, or tap Export Forensic Bundle to share a full JSON/text audit.",
        ),
        note = "Play-compliant visibility: PhoneShield only inspects launcher-visible apps via standard Android queries, without requesting QUERY_ALL_PACKAGES.",
        actionLabel = "Open EDR Console",
        actionType = ManualActionType.OPEN_EDR,
    ),
    ManualSectionItem(
        id = "data_guard_monitor",
        topic = ManualTopic.EDR,
        title = "3B. App Data Guard (Inbound Rx & Outbound Tx)",
        badge = "Behavioral Baseline",
        badgeTone = BadgeTone.INFO,
        summary = "Learn each app's multi-day Inbound (download) & Outbound (upload) baseline in Background and Killed states, then flag unusual spikes.",
        icon = Icons.Filled.Shield,
        steps = listOf(
            "Open Endpoint EDR → Data Guard tab and grant Usage Access so Android NetworkStatsManager can inspect per-app Rx (Inbound download) and Tx (Outbound upload) buckets.",
            "For the first 3 days (and 6+ samples), PhoneShield silently learns normal Foreground (Fg), Background (Bg), and Killed/Dormant traffic in both directions.",
            "Killed Tx / Rx tracks data transferred while the app was closed/dormant; Bg Tx / Rx tracks data sent or received while minimized in the background.",
            "Once Active Guard begins, any abnormal upload (Tx) or download (Rx) spike while Killed or in Background triggers a Data Guard Anomaly alert at the top of Data Guard. Tap any app card to view per-window Wi-Fi/Mobile Tx & Rx logs.",
        ),
        actionLabel = "Open Data Guard",
        actionType = ManualActionType.OPEN_EDR,
    ),
    ManualSectionItem(
        id = "permission_audit",
        topic = ManualTopic.EDR,
        title = "3C. Sensitive Permission Audit, Spoof Guard & Alert Log",
        badge = "Privacy + GPS Guard",
        badgeTone = BadgeTone.STANDBY,
        summary = "Checks Contacts, Camera, Location, Audio, Video/Media & SMS permissions, detects mock-GPS location spoofing apps, and logs when apps take new permissions.",
        icon = Icons.Filled.PrivacyTip,
        steps = listOf(
            "Open Sensitive Permission & Spoof Audit from Home (Quick Tools card) or Endpoint EDR Console.",
            "Location Spoofing Guard checks Developer Options, OP_MOCK_LOCATION, ACCESS_MOCK_LOCATION, and known GPS spoofer apps—with quick shortcuts to App Settings and Developer Options.",
            "Each granted sensitive permission is classified as Needed, Optional, or Not Needed against the app's functional category, with 1-tap Revoke / Manage or Mark Expected actions.",
            "Switch to Alert Log to inspect a timestamped timeline showing which app gained or revoked a sensitive permission (or triggered a GPS spoofing alert) and when, backed by real-time alerts.",
        ),
        note = "Inspects launcher-visible apps cleanly without QUERY_ALL_PACKAGES, keeping the audit 100% Google Play compliant.",
        actionLabel = "Open EDR & Audit",
        actionType = ManualActionType.OPEN_EDR,
    ),
    ManualSectionItem(
        id = "unlock_capture",
        topic = ManualTopic.ANTI_THEFT,
        title = "4. Guided 5-Angle Face ML, Burst Check & Vault",
        badge = "CLAHE + Burst ML",
        badgeTone = BadgeTone.INFO,
        summary = "Eye-aligned CLAHE + HOG face verification with 5-angle guided enrollment and 3-frame unlock bursts so real owners stay silent across lighting and angles.",
        icon = Icons.Filled.CameraFront,
        steps = listOf(
            "Enable Ignore Owner Unlocks in Settings (ON by default) so verified owner unlocks stay silent with zero false alarms.",
            "Tap Enroll Owner Face (Settings or Intruders) to complete up to 5 guided angles: Straight Front, Slight Left, Slight Right, Different Lighting, and Expression. Quality gates enforce 1 clear face (>=25% width), ±18° head tilt/yaw, and both eyes open.",
            "Each unlock runs a 3-frame front-camera burst (spaced ~250ms apart), aligns eye centers, applies CLAHE illumination normalization, and tests both normal & mirrored templates—taking the highest score across all frames and angles.",
            "Only if a clear face scores strictly below your Match Threshold % (65% default) across the entire burst does PhoneShield save the clearest intruder photo and raise a HIGH Stranger alert. Tap 'This Was Me' on any false alarm to learn that angle.",
        ),
        note = "If the front camera is covered, pitch dark, or blocked by another app/OS, no face is detected across the burst and PhoneShield safely logs PHOTO_UNAVAILABLE or SKIPPED instead of creating false stranger alerts.",
    ),
    ManualSectionItem(
        id = "anti_theft_alarm",
        topic = ManualTopic.ANTI_THEFT,
        title = "5. Anti-Theft Siren, Strobe & Charger Guard",
        badge = "Active Defense",
        badgeTone = BadgeTone.STANDBY,
        summary = "Sound a loud alarm and camera torch strobe if your phone is unplugged or someone exceeds the failed PIN limit.",
        icon = Icons.Filled.BatteryChargingFull,
        steps = listOf(
            "Enable Charger Unplug Guard in Settings before charging in public places (cafes, libraries, trains) while Monitoring is active.",
            "Enable Auto-Siren on Failed Unlock and set Failed Unlock Threshold (3, 5, or 10) if Device Admin is active.",
            "When triggered, PhoneShield fires a high-priority notification, logs a HIGH severity event, and starts the alarm siren + torch strobe.",
            "Tap Stop Siren on Home, inside the high-priority alert notification, or lock/disable the trigger to silence it immediately.",
        ),
    ),
    ManualSectionItem(
        id = "reports_csv",
        topic = ManualTopic.REPORTS_PRIVACY,
        title = "6. Activity Ledger, Own-App Badges & CSV Export",
        badge = "Audit Ready",
        badgeTone = BadgeTone.SUCCESS,
        summary = "Search activity logs, recognize PhoneShield's own service lifecycle entries via Own App badges, export CSVs, and archive audit snapshots.",
        icon = Icons.Filled.Assessment,
        steps = listOf(
            "In Activity, internal PhoneShield monitoring start/stop/permission events carry a clear Own App badge so they are never confused with external device activity.",
            "Filter by All, Screen ON/OFF, Unlock, Failed Auth, or Intruder Capture, and tap Export CSV to share filtered records via email, Drive, or Files.",
            "In Reports, switch between Daily (1d), Weekly (7d), and Monthly (30d) windows or tap Save Audit Snapshot to archive a point-in-time Room summary.",
        ),
    ),
    ManualSectionItem(
        id = "battery_and_uninstall",
        topic = ManualTopic.REPORTS_PRIVACY,
        title = "7. Privacy, Battery Tips & Safe Uninstall",
        badge = "100% Local",
        badgeTone = BadgeTone.SUCCESS,
        summary = "Zero cloud telemetry, OEM battery tips for Xiaomi/Realme/Samsung, and how to deactivate Device Admin cleanly.",
        icon = Icons.Filled.Lock,
        steps = listOf(
            "Zero Cloud Sync: All Room SQLite records, intruder JPEGs, and DataStore settings remain strictly inside app-private storage (backups excluded).",
            "OEM Battery Optimization: On MIUI, HyperOS, ColorOS, or OneUI, set PhoneShield battery mode to Unrestricted / No Restrictions so Android does not kill background monitoring.",
            "Safe Uninstall: Before uninstalling PhoneShield, open Settings → Deactivate Device Admin (or Android Settings → Security → Device Admin Apps) and turn PhoneShield OFF.",
        ),
        actionLabel = "Manage Storage & Admin",
        actionType = ManualActionType.OPEN_SETTINGS,
    ),
)
