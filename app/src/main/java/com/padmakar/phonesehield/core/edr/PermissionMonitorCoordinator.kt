package com.padmakar.phonesehield.core.edr

import com.padmakar.phonesehield.core.notification.PhoneShieldNotificationManager
import com.padmakar.phonesehield.domain.model.AppPermissionAuditItem
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.LocationSpoofingAuditReport
import com.padmakar.phonesehield.domain.model.LocationSpoofingRiskLevel
import com.padmakar.phonesehield.domain.model.PermissionAuditReport
import com.padmakar.phonesehield.domain.model.PermissionNeedVerdict
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.SensitivePermissionFinding
import com.padmakar.phonesehield.domain.model.SensitivePermissionType
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class PermissionGrantChange(
    val packageName: String,
    val appName: String,
    val finding: SensitivePermissionFinding,
)

data class PermissionRevocationChange(
    val packageName: String,
    val appName: String,
    val permissionType: SensitivePermissionType,
)

data class PermissionGrantDiffResult(
    val isInitialSeed: Boolean,
    val newGrants: List<PermissionGrantChange>,
    val revocations: List<PermissionRevocationChange>,
    val spoofingSignature: String,
    val shouldAlertSpoofing: Boolean,
    val updatedSnapshotJson: String,
)

object PermissionGrantSnapshotCodec {

    fun toPermissionMap(apps: List<AppPermissionAuditItem>): Map<String, Set<String>> {
        val map = LinkedHashMap<String, Set<String>>()
        apps.forEach { app ->
            val types = app.findings.map { it.type.name }.toSortedSet()
            if (types.isNotEmpty()) {
                map[app.packageName] = types
            }
        }
        return map
    }

    private val codecJson = Json { ignoreUnknownKeys = true }

    fun encode(snapshot: Map<String, Set<String>>): String {
        val canonical = LinkedHashMap<String, List<String>>()
        snapshot.keys.sorted().forEach { pkg ->
            val perms = snapshot[pkg].orEmpty()
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
            if (perms.isNotEmpty()) {
                canonical[pkg] = perms
            }
        }
        return codecJson.encodeToString(canonical)
    }

    fun decode(raw: String): Map<String, Set<String>> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val decoded = codecJson.decodeFromString<Map<String, List<String>>>(raw)
            val result = LinkedHashMap<String, Set<String>>()
            decoded.forEach { (pkg, perms) ->
                val set = perms.filter { it.isNotBlank() }.toSortedSet()
                if (set.isNotEmpty()) {
                    result[pkg] = set
                }
            }
            result
        }.getOrDefault(emptyMap())
    }
}

object PermissionGrantDiffEngine {

    fun buildSpoofingSignature(report: LocationSpoofingAuditReport): String {
        if (!report.isSpoofingDetected) return ""
        val appsPart = report.flaggedApps
            .sortedBy { it.packageName }
            .joinToString(",") { "${it.packageName}:${it.isActiveMockLocationOp}:${it.declaresMockLocationPermission}" }
        return "${report.riskLevel.name}|${report.legacyMockSettingEnabled}|$appsPart"
    }

    fun diff(
        previousSnapshotJson: String,
        previousSpoofingSignature: String,
        report: PermissionAuditReport,
        appLabelLookup: (String) -> String = { it },
    ): PermissionGrantDiffResult {
        val currentMap = PermissionGrantSnapshotCodec.toPermissionMap(report.apps)
        val updatedJson = PermissionGrantSnapshotCodec.encode(currentMap)
        val spoofingSig = buildSpoofingSignature(report.locationSpoofing)
        val shouldAlertSpoof = spoofingSig.isNotBlank() && spoofingSig != previousSpoofingSignature

        if (previousSnapshotJson.isBlank()) {
            return PermissionGrantDiffResult(
                isInitialSeed = true,
                newGrants = emptyList(),
                revocations = emptyList(),
                spoofingSignature = spoofingSig,
                shouldAlertSpoofing = shouldAlertSpoof,
                updatedSnapshotJson = updatedJson,
            )
        }

        val prevMap = PermissionGrantSnapshotCodec.decode(previousSnapshotJson)
        val currByPkg = report.apps.associateBy { it.packageName }

        val newGrants = mutableListOf<PermissionGrantChange>()
        report.apps.forEach { app ->
            val prevTypes = prevMap[app.packageName].orEmpty()
            app.findings.forEach { finding ->
                if (finding.type.name !in prevTypes) {
                    newGrants += PermissionGrantChange(
                        packageName = app.packageName,
                        appName = app.appName,
                        finding = finding,
                    )
                }
            }
        }

        val revocations = mutableListOf<PermissionRevocationChange>()
        prevMap.forEach { (pkg, prevTypes) ->
            val currApp = currByPkg[pkg]
            val currTypes = currApp?.findings?.map { it.type.name }?.toSet().orEmpty()
            val removed = prevTypes - currTypes
            removed.forEach { typeName ->
                val parsed = runCatching { SensitivePermissionType.valueOf(typeName) }.getOrNull()
                if (parsed != null) {
                    revocations += PermissionRevocationChange(
                        packageName = pkg,
                        appName = currApp?.appName ?: appLabelLookup(pkg),
                        permissionType = parsed,
                    )
                }
            }
        }

        return PermissionGrantDiffResult(
            isInitialSeed = false,
            newGrants = newGrants,
            revocations = revocations,
            spoofingSignature = spoofingSig,
            shouldAlertSpoofing = shouldAlertSpoof,
            updatedSnapshotJson = updatedJson,
        )
    }
}

@Singleton
class PermissionMonitorCoordinator @Inject constructor(
    private val scanner: PermissionAuditScanner,
    private val preferencesRepository: PreferencesRepository,
    private val securityRepository: SecurityRepository,
    private val notificationManager: PhoneShieldNotificationManager,
) {
    private val mutex = Mutex()
    private var lastScanMillis = 0L

    suspend fun evaluateAndLogChanges(
        triggerSource: String,
        forceImmediate: Boolean = false,
    ): PermissionAuditReport = mutex.withLock {
        val now = System.currentTimeMillis()
        val bypassCooldown = forceImmediate ||
            triggerSource == "PackageBroadcast" ||
            triggerSource == "PermissionAuditScreen"
        val prefs = preferencesRepository.observePreferences().first()

        val report = withContext(Dispatchers.IO) {
            scanner.scanInstalledApps(trustedPackages = prefs.trustedPackages)
        }

        if (!bypassCooldown && prefs.permissionGrantSnapshotJson.isNotBlank() && now - lastScanMillis < 90_000L) {
            return@withLock report
        }
        lastScanMillis = now

        val diff = PermissionGrantDiffEngine.diff(
            previousSnapshotJson = prefs.permissionGrantSnapshotJson,
            previousSpoofingSignature = prefs.lastSpoofingAlertSignature,
            report = report,
        )

        if (diff.isInitialSeed) {
            securityRepository.recordSecurityEvent(
                SecurityEvent(
                    title = "Sensitive Permission Monitor Armed",
                    description = "Indexed ${report.summary.appsWithSensitivePermissions} app(s) holding Contacts, Camera, Location, Audio, Video/Media, or SMS access (${report.summary.overPrivilegedAppsCount} unnecessary).",
                    eventType = EventType.PERMISSION_ALERT,
                    detectionMethod = DetectionMethod.DETECTED,
                    severity = EventSeverity.INFO,
                    sourceModule = "PermissionMonitor",
                    timestampMillis = now,
                    metadataNote = "Trigger: $triggerSource",
                )
            )
        } else {
            diff.newGrants.forEachIndexed { idx, grant ->
                val severity = when (grant.finding.verdict) {
                    PermissionNeedVerdict.UNNECESSARY -> EventSeverity.HIGH
                    PermissionNeedVerdict.OPTIONAL_REVIEW -> EventSeverity.LOW
                    PermissionNeedVerdict.NEEDED -> EventSeverity.INFO
                }
                securityRepository.recordSecurityEvent(
                    SecurityEvent(
                        title = "${grant.appName} granted ${grant.finding.type.shortLabel} permission",
                        description = "${grant.finding.verdict.label}: ${grant.finding.reason} (${grant.packageName} • ${grant.finding.androidPermission.substringAfterLast('.')})",
                        eventType = EventType.PERMISSION_ALERT,
                        detectionMethod = DetectionMethod.DETECTED,
                        severity = severity,
                        sourceModule = "PermissionMonitor",
                        timestampMillis = now + idx,
                        metadataNote = "Trigger: $triggerSource",
                    )
                )
            }

            diff.revocations.forEachIndexed { idx, rev ->
                securityRepository.recordSecurityEvent(
                    SecurityEvent(
                        title = "${rev.appName} revoked ${rev.permissionType.shortLabel} access",
                        description = "${rev.packageName} no longer holds granted ${rev.permissionType.label} permission.",
                        eventType = EventType.PERMISSION_ALERT,
                        detectionMethod = DetectionMethod.DETECTED,
                        severity = EventSeverity.INFO,
                        sourceModule = "PermissionMonitor",
                        timestampMillis = now + diff.newGrants.size + idx,
                        metadataNote = "Trigger: $triggerSource",
                    )
                )
            }

            if (diff.newGrants.isNotEmpty() && prefs.notificationsEnabled) {
                val topGrant = diff.newGrants.maxByOrNull { it.finding.verdict.weight } ?: diff.newGrants.first()
                val title = if (diff.newGrants.size == 1) {
                    "${topGrant.appName}: ${topGrant.finding.type.shortLabel} Granted"
                } else {
                    "${diff.newGrants.size} New Sensitive Permissions Granted"
                }
                val body = if (diff.newGrants.size == 1) {
                    "${topGrant.finding.verdict.label} — ${topGrant.finding.reason}"
                } else {
                    "Latest: ${topGrant.appName} (${topGrant.finding.type.shortLabel} • ${topGrant.finding.verdict.label}). Open Permission Audit Log."
                }
                notificationManager.postSecurityAlert(
                    title = title,
                    body = body,
                    notificationId = PhoneShieldNotificationManager.PERMISSION_ALERT_NOTIFICATION_ID,
                )
            }
        }

        if (diff.shouldAlertSpoofing) {
            val spoof = report.locationSpoofing
            val isActive = spoof.riskLevel == LocationSpoofingRiskLevel.ACTIVE
            val topApp = spoof.flaggedApps.firstOrNull()
            val spoofTitle = when {
                isActive && topApp != null -> "Active Location Spoofer: ${topApp.appName}"
                isActive -> "Active Mock Location Setting Detected"
                topApp != null -> "Location Spoofing App Detected: ${topApp.appName}"
                else -> "Location Spoofing Signal Detected"
            }
            val spoofDesc = if (topApp != null) {
                "${topApp.packageName} — ${topApp.reason}"
            } else {
                "Android mock location setting is active."
            }
            securityRepository.recordSecurityEvent(
                SecurityEvent(
                    title = spoofTitle,
                    description = spoofDesc,
                    eventType = EventType.PERMISSION_ALERT,
                    detectionMethod = DetectionMethod.DETECTED,
                    severity = if (isActive) EventSeverity.CRITICAL else EventSeverity.HIGH,
                    sourceModule = "LocationSpoofGuard",
                    timestampMillis = now + 10,
                    metadataNote = "Trigger: $triggerSource",
                )
            )
            if (prefs.notificationsEnabled) {
                notificationManager.postSecurityAlert(
                    title = spoofTitle,
                    body = spoofDesc,
                    notificationId = PhoneShieldNotificationManager.SPOOFING_ALERT_NOTIFICATION_ID,
                )
            }
        }

        if (diff.updatedSnapshotJson != prefs.permissionGrantSnapshotJson ||
            diff.spoofingSignature != prefs.lastSpoofingAlertSignature
        ) {
            preferencesRepository.setPermissionMonitorState(
                snapshotJson = diff.updatedSnapshotJson,
                spoofingAlertSignature = diff.spoofingSignature,
            )
        }

        report
    }
}
