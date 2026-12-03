package com.padmakar.phonesehield.ui.screens.manual

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CameraFront
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    modifier: Modifier = Modifier,
) {
    val securityColors = LocalSecurityColors.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedTopic by remember { mutableStateOf(ManualTopic.ALL) }
    var expandedIds by remember {
        mutableStateOf(setOf("quick_start", "screen_time", "edr_console"))
    }

    val sections = remember { buildManualSections() }
    val filteredSections = remember(sections, searchQuery, selectedTopic) {
        val query = searchQuery.trim()
        sections.filter { item ->
            val topicMatches = selectedTopic == ManualTopic.ALL || item.topic == selectedTopic
            val queryMatches = query.isEmpty() ||
                item.title.contains(query, ignoreCase = true) ||
                item.summary.contains(query, ignoreCase = true) ||
                item.steps.any { it.contains(query, ignoreCase = true) } ||
                (item.note?.contains(query, ignoreCase = true) == true)
            topicMatches && queryMatches
        }
    }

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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "manual_hero") {
                ManualHeroCard(
                    onOpenSettings = onOpenSettings,
                    onOpenEdr = onOpenEdr,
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
                        placeholder = { Text("Search setup steps, EDR checks, permissions, or FAQ…") },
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
                            FilterChip(
                                selected = selectedTopic == topic,
                                onClick = { selectedTopic = topic },
                                label = { Text(topic.label) },
                                modifier = Modifier.testTag("manual_topic_${topic.name}"),
                            )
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
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "No matching guide sections",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Try clearing the search box or choosing All Topics to view every PhoneShield & EDR walkthrough.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
) {
    val securityColors = LocalSecurityColors.current
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, securityColors.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.MenuBook,
                        contentDescription = "PhoneShield User Manual",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "PhoneShield & EDR User Guide",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Step-by-step setup, daily workflows, Screen Time, EDR threat response, and Android OS notes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("manual_jump_settings_button"),
                ) {
                    Text("Open Settings & Permissions")
                }
                OutlinedButton(
                    onClick = onOpenEdr,
                    modifier = Modifier.testTag("manual_jump_edr_button"),
                ) {
                    Text("Open EDR Console")
                }
            }
        }
    }
}

@Composable
private fun ManualAccordionCard(
    item: ManualSectionItem,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAction: (ManualActionType) -> Unit,
) {
    val securityColors = LocalSecurityColors.current
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, securityColors.cardBorder),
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.title,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        StatusBadge(
                            label = item.badge,
                            tone = item.badgeTone,
                            showDot = false,
                        )
                    }
                    Text(
                        text = item.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse section" else "Expand section",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = expanded) {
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
                                Text(
                                    text = "${index + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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
                            color = securityColors.standbyAmberContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, securityColors.standbyAmber.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = "Note",
                                    tint = securityColors.standbyAmber,
                                    modifier = Modifier.size(18.dp),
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
                        OutlinedButton(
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

private fun buildManualSections(): List<ManualSectionItem> = listOf(
    ManualSectionItem(
        id = "quick_start",
        topic = ManualTopic.QUICK_START,
        title = "1. First-Time Setup Checklist",
        badge = "5 Steps",
        badgeTone = BadgeTone.INFO,
        summary = "Activate core telemetry, Screen Time, failed-unlock monitoring, and biometric lock in under two minutes.",
        icon = Icons.Filled.CheckCircle,
        steps = listOf(
            "On Home, tap Start Monitoring to launch the persistent PhoneShield Foreground Service.",
            "Open Settings → Grant Camera Permission and enable Unlock Photo Monitoring + Explicit Consent if you want front-camera unlock captures.",
            "Open Settings → Usage Access → toggle PhoneShield ON so Today's Screen Time and 7-day app usage charts populate.",
            "Open Settings → Device Admin → Activate PhoneShield Admin so Android can report failed lockscreen attempts where supported.",
            "Optional: Enable Biometric / Device Lock in Settings so nobody can open your Activity Ledger or Intruder Vault without your fingerprint or PIN.",
        ),
        actionLabel = "Go to Settings",
        actionType = ManualActionType.OPEN_SETTINGS,
    ),
    ManualSectionItem(
        id = "screen_time",
        topic = ManualTopic.SCREEN_TIME,
        title = "2. Overall Phone Screen Time & App Breakdown",
        badge = "Live Stats",
        badgeTone = BadgeTone.SUCCESS,
        summary = "Track overall phone screen time across all apps, tap into the per-app breakdown window, and inspect 7-day or 30-day trends.",
        icon = Icons.Filled.AccessTime,
        steps = listOf(
            "Home shows Overall Phone Screen Time across all apps used today, active app count, unlock count, and a color-coded proportional share bar.",
            "Tap Today's Screen Time on Home to open the dedicated Screen Time App Breakdown window showing exact per-app durations and percentage shares.",
            "Reports → Screen Time & App Usage shows total screen time for Daily (1d), Weekly (7d), or Monthly (30d), daily average, top app, a 7-day bar chart, and a paginated leaderboard.",
            "Tap Refresh Usage inside Reports or pull-refresh on Home anytime to sync fresh OS foreground sessions from Android UsageStatsManager.",
        ),
        note = "Android only exposes app usage metrics after you grant Usage Access in System Settings. PhoneShield computes per-day buckets locally across all apps on the device and never uploads activity.",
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
        id = "unlock_capture",
        topic = ManualTopic.ANTI_THEFT,
        title = "4. ML Owner Verification, Accuracy & Vault",
        badge = "ML Kit Smart Filter",
        badgeTone = BadgeTone.INFO,
        summary = "Use on-device ML Kit facial landmarks + HOG accuracy matching so your unlocks stay silent and only strangers trigger alerts.",
        icon = Icons.Filled.CameraFront,
        steps = listOf(
            "Enable Ignore Owner Unlocks in Settings (ON by default) so clean unlocks with 0 failed attempts stay silent.",
            "Enroll 1–3 Owner Face angles in Settings or Intruders. On-device ML Kit extracts facial landmarks, HOG texture, and illumination-normalized features, then deletes the photo immediately.",
            "Adjust ML Accuracy Threshold (50%–90%, default 65%) using the slider or presets, and tap Test Match in Settings to verify your live match percentage.",
            "If an unlock scores below your chosen ML accuracy % (or follows a failed PIN), PhoneShield saves the photo to Intruder Vault and fires a HIGH Stranger alert. Tap 'This Was Me' on any false alarm to add that angle to your profile.",
        ),
        note = "Android 14+ blocks background camera access unless a Camera Foreground Service was armed while the app was open or unlocked. When the OS denies the camera or another app holds it, PhoneShield transparently logs PHOTO_UNAVAILABLE with the exact reason instead of faking data.",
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
        title = "6. Activity Ledger, CSV Export & Audit Snapshots",
        badge = "Audit Ready",
        badgeTone = BadgeTone.SUCCESS,
        summary = "Search activity logs, export forensic CSV files, and archive manual or daily automatic audit snapshots.",
        icon = Icons.Filled.Assessment,
        steps = listOf(
            "In Activity, filter by All, Screen ON/OFF, Unlock, Failed Auth, or Intruder Capture, and tap Export CSV to share via email, Drive, or Files.",
            "In Reports, switch between Daily (1d), Weekly (7d), and Monthly (30d) windows to inspect Screen Time and Unlock/Failed Auth trends.",
            "Tap Save Audit Snapshot to archive a point-in-time summary in Room; PhoneShield also automatically creates one Daily Auto Audit snapshot per active day.",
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
