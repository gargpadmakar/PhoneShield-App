package com.padmakar.phonesehield.core.edr

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.padmakar.phonesehield.domain.model.DeviceIntegritySnapshot
import com.padmakar.phonesehield.domain.model.EdrFinding
import com.padmakar.phonesehield.domain.model.EdrFindingCategory
import com.padmakar.phonesehield.domain.model.EdrRemediationTarget
import com.padmakar.phonesehield.domain.model.EdrSweepReport
import com.padmakar.phonesehield.domain.model.InstalledAppRiskItem
import com.padmakar.phonesehield.domain.model.LocationSpoofingRiskLevel
import com.padmakar.phonesehield.domain.model.NetworkPostureSnapshot
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.model.ThreatSeverity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EndpointEdrScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun runFullSweep(trustedPackages: Set<String> = emptySet()): EdrSweepReport {
        val now = System.currentTimeMillis()
        val integrity = inspectDeviceIntegrity()
        val network = inspectNetworkPosture()
        val appRisks = scanInstalledLauncherApps(trustedPackages)
        val spoofReport = LocationSpoofingInspector.inspect(context)

        val findings = buildList {
            if (integrity.hasRootIndicators || integrity.isTestKeysBuild) {
                add(
                    EdrFinding(
                        id = "root_tamper",
                        title = "Root / Custom Build Integrity Signal",
                        detail = buildString {
                            if (integrity.hasRootIndicators) append("Standard su/superuser binary path detected. ")
                            if (integrity.isTestKeysBuild) append("OS signed with test-keys.")
                        }.trim(),
                        category = EdrFindingCategory.INTEGRITY,
                        severity = ThreatSeverity.CRITICAL,
                        isActiveThreat = true,
                        recommendation = "Verify bootloader & OS integrity; avoid sensitive credentials on rooted devices.",
                    )
                )
            } else {
                add(
                    EdrFinding(
                        id = "root_tamper",
                        title = "OS Binary & Signature Integrity",
                        detail = "No su binaries or test-keys signatures detected on standard system paths.",
                        category = EdrFindingCategory.INTEGRITY,
                        severity = ThreatSeverity.INFO,
                        isActiveThreat = false,
                        recommendation = "Keep verified boot enabled.",
                    )
                )
            }

            if (integrity.isUsbDebuggingEnabled) {
                add(
                    EdrFinding(
                        id = "usb_debugging",
                        title = "USB Debugging (ADB) Enabled",
                        detail = "ADB bridge is active, exposing local shell, logs, and APK sideload surface over USB/Wi-Fi.",
                        category = EdrFindingCategory.INTEGRITY,
                        severity = ThreatSeverity.HIGH,
                        isActiveThreat = true,
                        recommendation = "Turn off USB Debugging in Developer Options when not actively debugging.",
                        remediationTarget = EdrRemediationTarget.DEVELOPER_SETTINGS,
                        remediationLabel = "Disable ADB",
                    )
                )
            } else if (integrity.isDeveloperOptionsEnabled) {
                add(
                    EdrFinding(
                        id = "usb_debugging",
                        title = "Developer Options Unlocked",
                        detail = "USB Debugging is off, though Developer Options menu remains unlocked.",
                        category = EdrFindingCategory.INTEGRITY,
                        severity = ThreatSeverity.LOW,
                        isActiveThreat = true,
                        recommendation = "Disable Developer Options for tighter physical tamper hardening.",
                        remediationTarget = EdrRemediationTarget.DEVELOPER_SETTINGS,
                        remediationLabel = "Developer Settings",
                    )
                )
            } else {
                add(
                    EdrFinding(
                        id = "usb_debugging",
                        title = "ADB & Developer Surface Locked",
                        detail = "USB Debugging and Developer Options are both disabled.",
                        category = EdrFindingCategory.INTEGRITY,
                        severity = ThreatSeverity.INFO,
                        isActiveThreat = false,
                        recommendation = "Keep Developer Options turned off.",
                    )
                )
            }

            if (network.isCaptivePortal) {
                add(
                    EdrFinding(
                        id = "network_captive",
                        title = "Captive Portal Network Trap Detected",
                        detail = "Current ${network.transportLabel} network intercepts HTTP/HTTPS via a captive portal.",
                        category = EdrFindingCategory.NETWORK,
                        severity = ThreatSeverity.HIGH,
                        isActiveThreat = true,
                        recommendation = "Avoid banking or credential logins until authenticated or switch to trusted cellular/VPN.",
                        remediationTarget = EdrRemediationTarget.NETWORK_SETTINGS,
                        remediationLabel = "Network Settings",
                    )
                )
            } else if (network.isConnected && !network.isPrivateDnsActive && !network.isVpnActive) {
                add(
                    EdrFinding(
                        id = "network_dns",
                        title = "Private DNS (DoT) & VPN Inactive",
                        detail = "Traffic on ${network.transportLabel} runs without Private DNS encryption or a VPN tunnel.",
                        category = EdrFindingCategory.NETWORK,
                        severity = ThreatSeverity.MEDIUM,
                        isActiveThreat = true,
                        recommendation = "Enable Private DNS (Automatic or custom DoT hostname) in Network Settings to block DNS snooping.",
                        remediationTarget = EdrRemediationTarget.NETWORK_SETTINGS,
                        remediationLabel = "Enable Private DNS",
                    )
                )
            } else if (network.isConnected) {
                add(
                    EdrFinding(
                        id = "network_dns",
                        title = "Transport & DNS Shield Active",
                        detail = buildString {
                            append("${network.transportLabel} connected")
                            if (network.isVpnActive) append(" • VPN active")
                            if (network.isPrivateDnsActive) {
                                append(" • Private DNS (${network.privateDnsHost ?: "Auto"})")
                            }
                        },
                        category = EdrFindingCategory.NETWORK,
                        severity = ThreatSeverity.INFO,
                        isActiveThreat = false,
                        recommendation = "Maintain Private DNS or trusted VPN on public Wi-Fi.",
                    )
                )
            }

            val patchAge = integrity.securityPatchAgeDays
            if (patchAge != null && patchAge > 180L) {
                add(
                    EdrFinding(
                        id = "security_patch",
                        title = "Android Security Patch Outdated (${patchAge}d)",
                        detail = "Device patch level is ${integrity.securityPatchLevel}, leaving known kernel & framework CVEs unpatched.",
                        category = EdrFindingCategory.SYSTEM_HARDENING,
                        severity = ThreatSeverity.MEDIUM,
                        isActiveThreat = true,
                        recommendation = "Check System Updates for newer monthly security bulletins.",
                        remediationTarget = EdrRemediationTarget.SYSTEM_UPDATE_SETTINGS,
                        remediationLabel = "System Update",
                    )
                )
            } else {
                add(
                    EdrFinding(
                        id = "security_patch",
                        title = "Security Patch Level: ${integrity.securityPatchLevel}",
                        detail = patchAge?.let { "Patch is $it day(s) old." } ?: "OS patch metadata read from Build.VERSION.",
                        category = EdrFindingCategory.SYSTEM_HARDENING,
                        severity = ThreatSeverity.INFO,
                        isActiveThreat = false,
                        recommendation = "Keep monthly OS security updates current.",
                    )
                )
            }

            if (integrity.screenTimeoutMillis > 120_000L) {
                val mins = (integrity.screenTimeoutMillis / 60_000L).coerceAtLeast(1L)
                add(
                    EdrFinding(
                        id = "screen_timeout",
                        title = "Long Unattended Screen Timeout (${mins}m)",
                        detail = "Screen stays unlocked for $mins minute(s) after inactivity, widening shoulder-surfing & snatch risk.",
                        category = EdrFindingCategory.SYSTEM_HARDENING,
                        severity = ThreatSeverity.MEDIUM,
                        isActiveThreat = true,
                        recommendation = "Set Screen Timeout to 30 seconds or 1 minute in Display Settings.",
                        remediationTarget = EdrRemediationTarget.DISPLAY_SETTINGS,
                        remediationLabel = "Shorten Timeout",
                    )
                )
            }

            if (!integrity.isStorageEncrypted) {
                add(
                    EdrFinding(
                        id = "storage_encryption",
                        title = "Device Storage Encryption Inactive",
                        detail = "DevicePolicyManager did not report active file-based or full-disk encryption.",
                        category = EdrFindingCategory.SYSTEM_HARDENING,
                        severity = ThreatSeverity.HIGH,
                        isActiveThreat = true,
                        recommendation = "Enable device encryption and a strong screen lock PIN/password.",
                        remediationTarget = EdrRemediationTarget.SECURITY_SETTINGS,
                        remediationLabel = "Security Settings",
                    )
                )
            }

            val untrustedFlaggedApps = appRisks.filter { !it.isTrusted && it.riskScore >= 40 }
            if (untrustedFlaggedApps.isNotEmpty()) {
                val topApp = untrustedFlaggedApps.first()
                add(
                    EdrFinding(
                        id = "app_risk_summary",
                        title = "${untrustedFlaggedApps.size} Elevated-Risk App(s) Flagged",
                        detail = "Top flagged: ${topApp.appName} (${topApp.riskReasons.joinToString("; ")}).",
                        category = EdrFindingCategory.APP_RISK,
                        severity = untrustedFlaggedApps.maxOf { it.severity },
                        isActiveThreat = true,
                        recommendation = "Review flagged apps below, revoke unnecessary permissions, or uninstall untrusted APKs.",
                        remediationTarget = EdrRemediationTarget.APP_DETAILS,
                        remediationLabel = "Inspect ${topApp.appName}",
                        targetPackage = topApp.packageName,
                    )
                )
            }

            if (spoofReport.riskLevel == LocationSpoofingRiskLevel.ACTIVE) {
                val activeApp = spoofReport.flaggedApps.firstOrNull { it.isActiveMockLocationOp }
                    ?: spoofReport.flaggedApps.firstOrNull()
                add(
                    EdrFinding(
                        id = "location_spoofing",
                        title = "Active Location Spoofing Detected",
                        detail = if (activeApp != null) {
                            "${activeApp.appName} (${activeApp.packageName}) is actively allowed for mock GPS injection."
                        } else {
                            "Legacy Android Mock Location setting is enabled on this device."
                        },
                        category = EdrFindingCategory.APP_RISK,
                        severity = ThreatSeverity.CRITICAL,
                        isActiveThreat = true,
                        recommendation = "Open Developer Options -> Select mock location app and choose Nothing, or uninstall the spoofing app.",
                        remediationTarget = EdrRemediationTarget.DEVELOPER_SETTINGS,
                        remediationLabel = "Mock Location",
                        targetPackage = activeApp?.packageName,
                    )
                )
            } else if (spoofReport.flaggedApps.isNotEmpty()) {
                val topSpoofer = spoofReport.flaggedApps.first()
                add(
                    EdrFinding(
                        id = "location_spoofing",
                        title = "${spoofReport.flaggedApps.size} Location Spoofing App(s) Found",
                        detail = "${topSpoofer.appName} (${topSpoofer.packageName}): ${topSpoofer.reason}",
                        category = EdrFindingCategory.APP_RISK,
                        severity = ThreatSeverity.HIGH,
                        isActiveThreat = true,
                        recommendation = "Review or uninstall fake-GPS apps declaring ACCESS_MOCK_LOCATION.",
                        remediationTarget = EdrRemediationTarget.APP_DETAILS,
                        remediationLabel = "Inspect ${topSpoofer.appName}",
                        targetPackage = topSpoofer.packageName,
                    )
                )
            } else {
                add(
                    EdrFinding(
                        id = "location_spoofing",
                        title = "No Location Spoofing Apps Detected",
                        detail = "Checked launcher apps for ACCESS_MOCK_LOCATION, mock-GPS utilities, and active Android OP_MOCK_LOCATION.",
                        category = EdrFindingCategory.APP_RISK,
                        severity = ThreatSeverity.INFO,
                        isActiveThreat = false,
                        recommendation = "Keep Mock Location app set to Nothing in Developer Options.",
                    )
                )
            }
        }

        val penalty = findings
            .filter { it.isActiveThreat }
            .sumOf { finding ->
                when (finding.severity) {
                    ThreatSeverity.CRITICAL -> 30
                    ThreatSeverity.HIGH -> 20
                    ThreatSeverity.MEDIUM -> 10
                    ThreatSeverity.LOW -> 5
                    ThreatSeverity.INFO -> 0
                }
            }
        val score = (100 - penalty).coerceIn(0, 100)
        val threatLabel = when {
            findings.any { it.isActiveThreat && it.severity == ThreatSeverity.CRITICAL } || score < 45 -> "Critical"
            findings.any { it.isActiveThreat && it.severity == ThreatSeverity.HIGH } || score < 70 -> "Elevated"
            score < 90 -> "Guarded"
            else -> "Secure"
        }

        val flaggedCount = appRisks.count { !it.isTrusted && it.riskScore >= 25 }
        val sideloadedCount = appRisks.count { it.isSideloaded && !it.isSystemApp }

        return EdrSweepReport(
            scannedAtMillis = now,
            postureScore = score,
            threatLevelLabel = threatLabel,
            integrity = integrity,
            network = network,
            findings = findings.sortedByDescending { if (it.isActiveThreat) it.severity.weight else -1 },
            appRisks = appRisks,
            totalScannedApps = appRisks.size,
            flaggedAppsCount = flaggedCount,
            sideloadedAppsCount = sideloadedCount,
        )
    }

    fun inspectDeviceIntegrity(): DeviceIntegritySnapshot {
        val resolver = context.contentResolver
        val adbEnabled = runCatching {
            Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrDefault(false)
        val devSettingsEnabled = runCatching {
            Settings.Global.getInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)

        val rootPaths = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/data/local/xbin/su",
            "/system/app/Superuser.apk",
        )
        val hasRoot = runCatching { rootPaths.any { File(it).exists() } }.getOrDefault(false)
        val isTestKeys = Build.TAGS?.contains("test-keys", ignoreCase = true) == true

        val patchLevel = Build.VERSION.SECURITY_PATCH.orEmpty().ifBlank { "Unknown" }
        val patchAgeDays = runCatching {
            val parsed = LocalDate.parse(patchLevel)
            ChronoUnit.DAYS.between(parsed, LocalDate.now()).coerceAtLeast(0L)
        }.getOrNull()

        val screenTimeoutMillis = runCatching {
            Settings.System.getLong(resolver, Settings.System.SCREEN_OFF_TIMEOUT, 60_000L)
        }.getOrDefault(60_000L)

        val encrypted = runCatching {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            val status = dpm?.storageEncryptionStatus ?: DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED
            status == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE ||
                status == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER ||
                @Suppress("DEPRECATION")
                (status == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_DEFAULT_KEY)
        }.getOrDefault(true)

        return DeviceIntegritySnapshot(
            isUsbDebuggingEnabled = adbEnabled,
            isDeveloperOptionsEnabled = devSettingsEnabled,
            hasRootIndicators = hasRoot,
            isTestKeysBuild = isTestKeys,
            securityPatchLevel = patchLevel,
            securityPatchAgeDays = patchAgeDays,
            screenTimeoutMillis = screenTimeoutMillis,
            isStorageEncrypted = encrypted,
        )
    }

    fun inspectNetworkPosture(): NetworkPostureSnapshot = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching NetworkPostureSnapshot()
        val activeNetwork = cm.activeNetwork
            ?: return@runCatching NetworkPostureSnapshot(isConnected = false, transportLabel = "Offline")
        val caps = cm.getNetworkCapabilities(activeNetwork)
            ?: return@runCatching NetworkPostureSnapshot(isConnected = false, transportLabel = "Offline")
        val linkProps = cm.getLinkProperties(activeNetwork)

        val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            isVpn -> "VPN"
            else -> "Other Network"
        }
        val isPrivateDns = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            linkProps?.isPrivateDnsActive == true
        } else {
            false
        }
        val dnsHost = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            linkProps?.privateDnsServerName
        } else {
            null
        }
        val isCaptivePortal = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

        val summary = when {
            isCaptivePortal -> "Captive portal login intercept active"
            !isValidated -> "Network unvalidated / limited internet"
            isVpn && isPrivateDns -> "Protected via VPN + Private DNS"
            isVpn -> "Protected via active VPN tunnel"
            isPrivateDns -> "Protected via Private DNS (DoT)"
            else -> "Direct $transport without Private DNS or VPN"
        }

        NetworkPostureSnapshot(
            isConnected = true,
            transportLabel = transport,
            isVpnActive = isVpn,
            isPrivateDnsActive = isPrivateDns,
            privateDnsHost = dnsHost,
            isCaptivePortal = isCaptivePortal,
            isValidated = isValidated,
            riskSummary = summary,
        )
    }.getOrDefault(NetworkPostureSnapshot())

    fun scanInstalledLauncherApps(trustedPackages: Set<String> = emptySet()): List<InstalledAppRiskItem> = runCatching {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val uniquePackages = activities
            .mapNotNull { it.activityInfo?.packageName }
            .distinct()
            .filterNot { it == context.packageName }

        uniquePackages.mapNotNull { pkg ->
            val pkgInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        pkg,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
                }
            }.getOrNull() ?: return@mapNotNull null

            val appInfo = pkgInfo.applicationInfo ?: return@mapNotNull null
            val appName = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkg)
            val versionName = pkgInfo.versionName ?: "1.0"
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val isDebuggable = (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

            val installerPkg = resolveInstallerPackage(pm, pkg)
            val isTrustedStore = installerPkg in TRUSTED_INSTALLERS
            val isSideloaded = !isSystem && !isTrustedStore
            val installerLabel = when {
                isSystem -> "System Preinstalled"
                installerPkg == "com.android.vending" -> "Google Play"
                installerPkg in TRUSTED_INSTALLERS -> "OEM / Store ($installerPkg)"
                installerPkg == null -> "Sideloaded / Unknown"
                else -> "Sideloaded ($installerPkg)"
            }

            val grantedPerms = extractGrantedPermissions(pkgInfo)
            val riskyPerms = mutableListOf<String>()
            val reasons = mutableListOf<String>()
            var score = 0

            if (isSideloaded) {
                score += 35
                reasons += "Installed outside Play Store / OEM store"
            }
            if (isDebuggable && !isSystem) {
                score += 30
                reasons += "Debuggable manifest flag enabled"
            }
            if (Manifest.permission.READ_SMS in grantedPerms || Manifest.permission.RECEIVE_SMS in grantedPerms) {
                score += 25
                riskyPerms += "SMS Read"
                reasons += "Granted SMS access (OTP exposure)"
            }
            if (Manifest.permission.REQUEST_INSTALL_PACKAGES in grantedPerms && !isSystem) {
                score += 25
                riskyPerms += "Install APKs"
                reasons += "Can prompt APK installations"
            }
            if (Manifest.permission.SYSTEM_ALERT_WINDOW in grantedPerms && !isSystem) {
                score += 15
                riskyPerms += "Display Overlay"
                reasons += "Granted screen overlay capability"
            }
            val hasCamera = Manifest.permission.CAMERA in grantedPerms
            val hasMic = Manifest.permission.RECORD_AUDIO in grantedPerms
            val hasFineLoc = Manifest.permission.ACCESS_FINE_LOCATION in grantedPerms
            if (hasCamera && hasMic && hasFineLoc && !isSystem) {
                score += 25
                riskyPerms += "Cam + Mic + GPS"
                reasons += "Granted Camera, Microphone, and Precise Location"
            } else {
                if (hasCamera && !isSystem) riskyPerms += "Camera"
                if (hasMic && !isSystem) riskyPerms += "Microphone"
                if (hasFineLoc && !isSystem) riskyPerms += "Fine Location"
            }
            if (Manifest.permission.ACCESS_BACKGROUND_LOCATION in grantedPerms && !isSystem) {
                score += 15
                riskyPerms += "Background GPS"
                reasons += "Granted background location access"
            }

            val isTrusted = pkg in trustedPackages
            val clampedScore = score.coerceIn(0, 100)
            val severity = when {
                isTrusted -> ThreatSeverity.INFO
                clampedScore >= 60 -> ThreatSeverity.HIGH
                clampedScore >= 35 -> ThreatSeverity.MEDIUM
                clampedScore >= 15 -> ThreatSeverity.LOW
                else -> ThreatSeverity.INFO
            }

            InstalledAppRiskItem(
                packageName = pkg,
                appName = appName,
                versionName = versionName,
                installerLabel = installerLabel,
                isSideloaded = isSideloaded,
                isDebuggable = isDebuggable,
                isSystemApp = isSystem,
                isTrusted = isTrusted,
                riskScore = clampedScore,
                severity = severity,
                riskyPermissions = riskyPerms.distinct(),
                riskReasons = reasons.distinct(),
            )
        }.sortedWith(
            compareBy<InstalledAppRiskItem> { it.isTrusted }
                .thenByDescending { it.riskScore }
                .thenBy { it.appName.lowercase() }
        )
    }.getOrDefault(emptyList())

    private fun resolveInstallerPackage(pm: PackageManager, packageName: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(packageName)
        }
    }.getOrNull()

    private fun extractGrantedPermissions(pkgInfo: PackageInfo): Set<String> {
        val perms = pkgInfo.requestedPermissions ?: return emptySet()
        val flags = pkgInfo.requestedPermissionsFlags ?: return emptySet()
        val granted = HashSet<String>()
        for (i in perms.indices) {
            if (i < flags.size && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) {
                granted += perms[i]
            }
        }
        return granted
    }

    fun createRemediationIntent(target: EdrRemediationTarget, packageName: String? = null): Intent {
        val preferred = when (target) {
            EdrRemediationTarget.DEVELOPER_SETTINGS -> Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            EdrRemediationTarget.SECURITY_SETTINGS -> Intent(Settings.ACTION_SECURITY_SETTINGS)
            EdrRemediationTarget.NETWORK_SETTINGS -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
            EdrRemediationTarget.DISPLAY_SETTINGS -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            EdrRemediationTarget.SYSTEM_UPDATE_SETTINGS -> {
                val updateIntent = Intent("android.settings.SYSTEM_UPDATE_SETTINGS")
                if (updateIntent.resolveActivity(context.packageManager) != null) {
                    updateIntent
                } else {
                    Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
                }
            }
            EdrRemediationTarget.APP_DETAILS -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                if (!packageName.isNullOrBlank()) {
                    data = Uri.fromParts("package", packageName, null)
                }
            }
            EdrRemediationTarget.NONE -> Intent(Settings.ACTION_SETTINGS)
        }
        return if (preferred.resolveActivity(context.packageManager) != null) {
            preferred
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }
    }

    fun buildForensicBundleText(report: EdrSweepReport, recentEvents: List<SecurityEvent>): String = buildString {
        appendLine("PHONESHIELD ENDPOINT DETECTION & RESPONSE (EDR) TELEMETRY REPORT")
        appendLine("Generated UTC: ${Instant.ofEpochMilli(report.scannedAtMillis)}")
        appendLine("Device Model: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / SDK ${Build.VERSION.SDK_INT})")
        appendLine("Security Patch: ${report.integrity.securityPatchLevel}")
        appendLine("Threat Level: ${report.threatLevelLabel} (Score ${report.postureScore}/100)")
        appendLine()
        appendLine("--- NETWORK & TRANSPORT ---")
        appendLine("Connected: ${report.network.isConnected} (${report.network.transportLabel})")
        appendLine("VPN Active: ${report.network.isVpnActive} | Private DNS: ${report.network.isPrivateDnsActive} (${report.network.privateDnsHost ?: "None"})")
        appendLine("Captive Portal: ${report.network.isCaptivePortal} | Validated: ${report.network.isValidated}")
        appendLine()
        appendLine("--- ENDPOINT FINDINGS ---")
        report.findings.forEach { f ->
            appendLine("[${f.severity.label}] ${f.title}: ${f.detail}")
        }
        appendLine()
        appendLine("--- FLAGGED LAUNCHER APPS (${report.flaggedAppsCount}/${report.totalScannedApps}) ---")
        report.appRisks.filter { it.riskScore >= 25 }.take(15).forEach { app ->
            val trustTag = if (app.isTrusted) " [TRUSTED]" else ""
            appendLine("- ${app.appName} (${app.packageName})$trustTag | Score ${app.riskScore} | ${app.installerLabel} | ${app.riskReasons.joinToString("; ")}")
        }
        appendLine()
        appendLine("--- RECENT SECURITY LEDGER (${recentEvents.size}) ---")
        recentEvents.take(15).forEach { ev ->
            appendLine("- ${Instant.ofEpochMilli(ev.timestampMillis)} [${ev.eventType.name}/${ev.severity.name}] ${ev.title}")
        }
    }

    companion object {
        private val TRUSTED_INSTALLERS = setOf(
            "com.android.vending",
            "com.amazon.venezia",
            "com.sec.android.app.samsungapps",
            "com.huawei.appmarket",
            "com.xiaomi.market",
            "com.oppo.market",
            "com.vivo.appstore",
        )
    }
}
