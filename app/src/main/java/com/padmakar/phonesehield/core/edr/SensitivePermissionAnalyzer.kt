package com.padmakar.phonesehield.core.edr

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.padmakar.phonesehield.domain.model.AppFunctionalCategory
import com.padmakar.phonesehield.domain.model.AppPermissionAuditItem
import com.padmakar.phonesehield.domain.model.LocationSpoofingAppFinding
import com.padmakar.phonesehield.domain.model.LocationSpoofingAuditReport
import com.padmakar.phonesehield.domain.model.LocationSpoofingRiskLevel
import com.padmakar.phonesehield.domain.model.PermissionAuditReport
import com.padmakar.phonesehield.domain.model.PermissionAuditSummary
import com.padmakar.phonesehield.domain.model.PermissionNeedVerdict
import com.padmakar.phonesehield.domain.model.SensitivePermissionFinding
import com.padmakar.phonesehield.domain.model.SensitivePermissionType
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

object SensitivePermissionAnalyzer {

    const val PERMISSION_ACCESS_MOCK_LOCATION = "android.permission.ACCESS_MOCK_LOCATION"

    private val CONTACTS_PERMS = setOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.GET_ACCOUNTS,
    )

    private val CAMERA_PERMS = setOf(
        Manifest.permission.CAMERA,
    )

    private val LOCATION_PERMS = setOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.ACCESS_BACKGROUND_LOCATION,
    )

    private val AUDIO_PERMS = setOf(
        Manifest.permission.RECORD_AUDIO,
    )

    private val VIDEO_MEDIA_PERMS = setOf(
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_AUDIO",
        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.WRITE_EXTERNAL_STORAGE,
    )

    private val SMS_CALL_PERMS = setOf(
        Manifest.permission.READ_SMS,
        Manifest.permission.RECEIVE_SMS,
        Manifest.permission.SEND_SMS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_PHONE_STATE,
    )

    private val SPOOF_PACKAGE_MARKERS = listOf(
        "fakegps",
        "fake.gps",
        "mockgps",
        "mock.gps",
        "mocklocation",
        "mock.location",
        "gpsjoystick",
        "gps.joystick",
        "locationspoof",
        "location.spoof",
        "gpsemulator",
        "gps.emulator",
        "flygps",
        "fly.gps",
        "fakelocation",
        "fake.location",
    )

    fun inferFunctionalCategory(
        appName: String,
        packageName: String,
        androidCategory: Int = ApplicationInfo.CATEGORY_UNDEFINED,
    ): AppFunctionalCategory {
        val text = "${appName.lowercase()} ${packageName.lowercase()}"

        if (containsAny(text, "whatsapp", "telegram", "signal", "messenger", "instagram", "facebook", "snapchat", "discord", "skype", "meet", "zoom", "teams", "viber", "wechat", "line", "threads")) {
            return AppFunctionalCategory.SOCIAL_MESSAGING
        }
        if (containsAny(text, "maps", "waze", "uber", "ola", "olacabs", "rapido", "lyft", "navigation", "gps", "transit", "irctc", "makemytrip", "booking", "airbnb")) {
            return AppFunctionalCategory.MAPS_TRAVEL
        }
        if (containsAny(text, "gpay", "paytm", "phonepe", "bhim", "paypal", "cred", "bank", "wallet", "upi", "amazon", "flipkart", "myntra", "meesho", "swiggy", "zomato", "blinkit", "zepto", "shop")) {
            return AppFunctionalCategory.FINANCE_SHOPPING
        }
        if (containsAny(text, "camera", "gcam", "gallery", "photos", "lightroom", "snapseed", "picsart", "canva", "lens", "scanner", "camscanner", "qr")) {
            return AppFunctionalCategory.PHOTO_CAMERA
        }
        if (containsAny(text, "youtube", "netflix", "primevideo", "hotstar", "jiocinema", "vlc", "mxtech", "mxplayer", "video", "vimeo", "twitch", "reels", "editor", "capcut", "inshot")) {
            return AppFunctionalCategory.VIDEO_STREAMING
        }
        if (containsAny(text, "spotify", "gaana", "wynk", "jiosaavn", "music", "podcast", "audio", "recorder", "voicerecorder", "sound", "fm", "radio")) {
            return AppFunctionalCategory.AUDIO_MUSIC
        }
        if (containsAny(text, "calculator", "calc", "torch", "flashlight", "wallpaper", "clock", "alarm", "timer", "compass", "weather", "notes", "memo", "calendar", "pdf", "files", "filemanager", "cleaner", "launcher", "browser", "chrome", "firefox")) {
            return AppFunctionalCategory.UTILITY_TOOLS
        }
        if (containsAny(text, "news", "kindle", "medium", "reddit", "quora", "book", "reader")) {
            return AppFunctionalCategory.NEWS_BOOKS
        }
        if (containsAny(text, "game", "chess", "ludo", "pubg", "bgmi", "freefire", "roblox", "minecraft", "sudoku", "puzzle", "candy")) {
            return AppFunctionalCategory.GAME
        }

        return when (androidCategory) {
            ApplicationInfo.CATEGORY_GAME -> AppFunctionalCategory.GAME
            ApplicationInfo.CATEGORY_AUDIO -> AppFunctionalCategory.AUDIO_MUSIC
            ApplicationInfo.CATEGORY_VIDEO -> AppFunctionalCategory.VIDEO_STREAMING
            ApplicationInfo.CATEGORY_IMAGE -> AppFunctionalCategory.PHOTO_CAMERA
            ApplicationInfo.CATEGORY_MAPS -> AppFunctionalCategory.MAPS_TRAVEL
            ApplicationInfo.CATEGORY_SOCIAL -> AppFunctionalCategory.SOCIAL_MESSAGING
            ApplicationInfo.CATEGORY_NEWS -> AppFunctionalCategory.NEWS_BOOKS
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> AppFunctionalCategory.UTILITY_TOOLS
            else -> AppFunctionalCategory.GENERAL_APP
        }
    }

    fun evaluateGrantedPermissions(
        appName: String,
        packageName: String,
        grantedPermissions: Set<String>,
        androidCategory: Int = ApplicationInfo.CATEGORY_UNDEFINED,
    ): Pair<AppFunctionalCategory, List<SensitivePermissionFinding>> {
        val category = inferFunctionalCategory(appName, packageName, androidCategory)
        val text = "${appName.lowercase()} ${packageName.lowercase()}"
        val findings = mutableListOf<SensitivePermissionFinding>()

        // 1. Contacts
        val matchedContacts = grantedPermissions.firstOrNull { it in CONTACTS_PERMS }
        if (matchedContacts != null) {
            val (verdict, reason) = when (category) {
                AppFunctionalCategory.SOCIAL_MESSAGING -> PermissionNeedVerdict.NEEDED to
                    "Expected for contact discovery in messaging & social apps."
                AppFunctionalCategory.FINANCE_SHOPPING -> PermissionNeedVerdict.OPTIONAL_REVIEW to
                    "Optional for UPI/peer lookup; app still works if you enter numbers manually."
                else -> PermissionNeedVerdict.UNNECESSARY to
                    "${category.label} apps do not need your Contacts list to run."
            }
            findings += SensitivePermissionFinding(SensitivePermissionType.CONTACTS, matchedContacts, verdict, reason)
        }

        // 2. Camera
        val matchedCamera = grantedPermissions.firstOrNull { it in CAMERA_PERMS }
        if (matchedCamera != null) {
            val isQrOrDocTool = containsAny(text, "qr", "scanner", "camscanner", "pdf", "lens", "bank", "gpay", "paytm", "phonepe", "upi")
            val (verdict, reason) = when {
                category == AppFunctionalCategory.PHOTO_CAMERA || category == AppFunctionalCategory.SOCIAL_MESSAGING ->
                    PermissionNeedVerdict.NEEDED to "Needed for photos, video calls, or camera scanning."
                isQrOrDocTool ->
                    PermissionNeedVerdict.OPTIONAL_REVIEW to "Used for QR/document scanning; safe to switch to 'Ask every time'."
                category == AppFunctionalCategory.VIDEO_STREAMING ->
                    PermissionNeedVerdict.OPTIONAL_REVIEW to "Only needed if you upload/record videos inside this player."
                else ->
                    PermissionNeedVerdict.UNNECESSARY to "${category.label} app has live Camera access without an obvious camera feature."
            }
            findings += SensitivePermissionFinding(SensitivePermissionType.CAMERA, matchedCamera, verdict, reason)
        }

        // 3. Location (prioritize Background > Fine > Coarse)
        val hasBgLocation = Manifest.permission.ACCESS_BACKGROUND_LOCATION in grantedPermissions
        val hasFineLocation = Manifest.permission.ACCESS_FINE_LOCATION in grantedPermissions
        val hasCoarseLocation = Manifest.permission.ACCESS_COARSE_LOCATION in grantedPermissions
        val matchedLocation = when {
            hasBgLocation -> Manifest.permission.ACCESS_BACKGROUND_LOCATION
            hasFineLocation -> Manifest.permission.ACCESS_FINE_LOCATION
            hasCoarseLocation -> Manifest.permission.ACCESS_COARSE_LOCATION
            else -> null
        }
        if (matchedLocation != null) {
            val isWeatherOrDelivery = containsAny(text, "weather", "swiggy", "zomato", "blinkit", "zepto", "amazon", "flipkart")
            val (verdict, reason) = when {
                hasBgLocation && category != AppFunctionalCategory.MAPS_TRAVEL ->
                    PermissionNeedVerdict.UNNECESSARY to "Always-on background location is unnecessary for ${category.label}; switch to 'While using' or Deny."
                hasBgLocation && category == AppFunctionalCategory.MAPS_TRAVEL ->
                    PermissionNeedVerdict.OPTIONAL_REVIEW to "Background GPS tracks even when closed; allow only during active navigation."
                category == AppFunctionalCategory.MAPS_TRAVEL || containsAny(text, "weather") ->
                    PermissionNeedVerdict.NEEDED to "Needed for maps, navigation, or local weather."
                isWeatherOrDelivery || category == AppFunctionalCategory.FINANCE_SHOPPING ->
                    PermissionNeedVerdict.OPTIONAL_REVIEW to "Optional for delivery/store lookup; manual address entry works too."
                category == AppFunctionalCategory.SOCIAL_MESSAGING || category == AppFunctionalCategory.PHOTO_CAMERA ->
                    PermissionNeedVerdict.OPTIONAL_REVIEW to "Optional for location tags/check-ins; deny if you don't share GPS."
                else ->
                    PermissionNeedVerdict.UNNECESSARY to "${category.label} app does not require device GPS location."
            }
            findings += SensitivePermissionFinding(SensitivePermissionType.LOCATION, matchedLocation, verdict, reason)
        }

        // 4. Audio / Microphone
        val matchedAudio = grantedPermissions.firstOrNull { it in AUDIO_PERMS }
        if (matchedAudio != null) {
            val isRecorderOrVoiceTool = containsAny(text, "recorder", "voicerecorder", "voice", "shazam", "assistant", "translator", "meet", "zoom", "teams")
            val (verdict, reason) = when {
                category == AppFunctionalCategory.SOCIAL_MESSAGING || isRecorderOrVoiceTool ->
                    PermissionNeedVerdict.NEEDED to "Needed for voice calls, audio notes, or voice recording."
                category == AppFunctionalCategory.VIDEO_STREAMING || category == AppFunctionalCategory.AUDIO_MUSIC ->
                    PermissionNeedVerdict.OPTIONAL_REVIEW to "Only needed for voice search or in-app audio recording; playback works without Mic."
                else ->
                    PermissionNeedVerdict.UNNECESSARY to "${category.label} app has Microphone recording access without needing voice input."
            }
            findings += SensitivePermissionFinding(SensitivePermissionType.AUDIO, matchedAudio, verdict, reason)
        }

        // 5. Video / Photos / Media Storage
        val matchedMedia = grantedPermissions.firstOrNull { it in VIDEO_MEDIA_PERMS }
        if (matchedMedia != null) {
            val isFileOrGalleryOrEditor = containsAny(text, "files", "filemanager", "gallery", "photos", "pdf", "editor", "capcut", "inshot", "vlc", "mxtech", "mxplayer")
            val (verdict, reason) = when {
                category == AppFunctionalCategory.PHOTO_CAMERA ||
                    category == AppFunctionalCategory.VIDEO_STREAMING ||
                    category == AppFunctionalCategory.SOCIAL_MESSAGING ||
                    isFileOrGalleryOrEditor ->
                    PermissionNeedVerdict.NEEDED to "Needed to open, save, or share photos/videos/media."
                category == AppFunctionalCategory.AUDIO_MUSIC || category == AppFunctionalCategory.FINANCE_SHOPPING ->
                    PermissionNeedVerdict.OPTIONAL_REVIEW to "Optional for local media/receipt uploads; Android Photo Picker avoids broad access."
                else ->
                    PermissionNeedVerdict.UNNECESSARY to "${category.label} app holds broad Video/Media library access without needing media files."
            }
            findings += SensitivePermissionFinding(SensitivePermissionType.VIDEO_MEDIA, matchedMedia, verdict, reason)
        }

        // 6. SMS / Call Log / Phone State
        val matchedSmsCall = grantedPermissions.firstOrNull { it in SMS_CALL_PERMS }
        if (matchedSmsCall != null) {
            val isDialerOrSmsApp = containsAny(text, "dialer", "phone", "contacts", "truecaller", "messages", "sms")
            val isReadSmsOrCallLog = matchedSmsCall in setOf(
                Manifest.permission.READ_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.SEND_SMS,
                Manifest.permission.READ_CALL_LOG,
            )
            val (verdict, reason) = when {
                isDialerOrSmsApp ->
                    PermissionNeedVerdict.NEEDED to "Core requirement for phone/caller-ID or SMS apps."
                isReadSmsOrCallLog ->
                    PermissionNeedVerdict.UNNECESSARY to "Direct SMS/Call Log access exposes OTPs & call history to ${category.label} apps."
                else ->
                    PermissionNeedVerdict.OPTIONAL_REVIEW to "Reads phone/network identifiers; verify whether core features need it."
            }
            findings += SensitivePermissionFinding(SensitivePermissionType.SMS_CALL, matchedSmsCall, verdict, reason)
        }

        return category to findings.sortedByDescending { it.verdict.weight }
    }

    fun evaluateLocationSpoofingSignals(
        appName: String,
        packageName: String,
        installerLabel: String,
        requestedPermissions: Set<String>,
        grantedPermissions: Set<String>,
        isSystemApp: Boolean,
        isActiveMockLocationOp: Boolean,
    ): LocationSpoofingAppFinding? {
        val declaresMock = PERMISSION_ACCESS_MOCK_LOCATION in requestedPermissions ||
            PERMISSION_ACCESS_MOCK_LOCATION in grantedPermissions

        val pkgLower = packageName.lowercase()
        val compactName = appName.lowercase().replace(TOKEN_SPLIT_REGEX, "")
        val matchesSignature = !isSystemApp && SPOOF_PACKAGE_MARKERS.any { marker ->
            val compactMarker = marker.replace(".", "")
            pkgLower.contains(marker) || compactName.contains(compactMarker)
        }

        if (!isActiveMockLocationOp && !declaresMock && !matchesSignature) {
            return null
        }

        val reason = buildString {
            if (isActiveMockLocationOp) {
                append("Active Mock Location App in Developer Options (OP_MOCK_LOCATION allowed). ")
            }
            if (declaresMock) {
                append("Declares ACCESS_MOCK_LOCATION permission capable of injecting fake GPS coordinates. ")
            }
            if (matchesSignature) {
                append("Package/title matches GPS spoofing tool pattern.")
            }
        }.trim()

        return LocationSpoofingAppFinding(
            packageName = packageName,
            appName = appName,
            installerLabel = installerLabel,
            isSystemApp = isSystemApp,
            isActiveMockLocationOp = isActiveMockLocationOp,
            declaresMockLocationPermission = declaresMock,
            matchesSpooferSignature = matchesSignature,
            reason = reason,
        )
    }

    private fun containsAny(haystack: String, vararg keywords: String): Boolean {
        val tokens = haystack.split(TOKEN_SPLIT_REGEX).filter { it.isNotEmpty() }
        return keywords.any { kw ->
            if (kw.length <= 4) {
                tokens.any { it == kw }
            } else {
                tokens.any { it.startsWith(kw) || it == kw }
            }
        }
    }

    private val TOKEN_SPLIT_REGEX = Regex("[^a-z0-9]+")
}

object LocationSpoofingInspector {

    fun inspect(context: Context): LocationSpoofingAuditReport = runCatching {
        val pm = context.packageManager
        val appOpsManager = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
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

        val flaggedApps = uniquePackages.mapNotNull { pkg ->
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
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val installerPkg = resolveInstallerPackage(pm, pkg)
            val installerLabel = when {
                isSystem -> "System App"
                installerPkg == "com.android.vending" -> "Google Play"
                installerPkg != null -> installerPkg
                else -> "Sideloaded / Unknown"
            }

            val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()
            val granted = extractGrantedPermissions(pkgInfo)
            val activeMockOp = isActiveMockLocationOp(appOpsManager, appInfo.uid, pkg)

            SensitivePermissionAnalyzer.evaluateLocationSpoofingSignals(
                appName = appName,
                packageName = pkg,
                installerLabel = installerLabel,
                requestedPermissions = requested,
                grantedPermissions = granted,
                isSystemApp = isSystem,
                isActiveMockLocationOp = activeMockOp,
            )
        }.sortedWith(
            compareByDescending<LocationSpoofingAppFinding> { it.isActiveMockLocationOp }
                .thenByDescending { it.declaresMockLocationPermission }
                .thenBy { it.appName.lowercase() }
        )

        val resolver = context.contentResolver
        val isDevOptions = runCatching {
            Settings.Global.getInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)
        @Suppress("DEPRECATION")
        val legacyMock = runCatching {
            Settings.Secure.getInt(resolver, Settings.Secure.ALLOW_MOCK_LOCATION, 0) == 1
        }.getOrDefault(false)

        val riskLevel = when {
            flaggedApps.any { it.isActiveMockLocationOp } || legacyMock -> LocationSpoofingRiskLevel.ACTIVE
            flaggedApps.isNotEmpty() -> LocationSpoofingRiskLevel.CAPABLE
            else -> LocationSpoofingRiskLevel.CLEAN
        }

        LocationSpoofingAuditReport(
            auditedAtMillis = System.currentTimeMillis(),
            isDeveloperOptionsEnabled = isDevOptions,
            legacyMockSettingEnabled = legacyMock,
            riskLevel = riskLevel,
            flaggedApps = flaggedApps,
        )
    }.getOrDefault(LocationSpoofingAuditReport(auditedAtMillis = System.currentTimeMillis()))

    internal fun isActiveMockLocationOp(
        appOpsManager: AppOpsManager?,
        uid: Int,
        packageName: String,
    ): Boolean = runCatching {
        if (appOpsManager == null) return@runCatching false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOpsManager.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION, uid, packageName)
        } else {
            @Suppress("DEPRECATION")
            appOpsManager.checkOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION, uid, packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    internal fun extractGrantedPermissions(pkgInfo: PackageInfo): Set<String> {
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

    internal fun resolveInstallerPackage(pm: PackageManager, packageName: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(packageName)
        }
    }.getOrNull()
}

@Singleton
class PermissionAuditScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun scanInstalledApps(trustedPackages: Set<String> = emptySet()): PermissionAuditReport = runCatching {
        val pm = context.packageManager
        val appOpsManager = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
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

        val items = mutableListOf<AppPermissionAuditItem>()
        val spoofFindings = mutableListOf<LocationSpoofingAppFinding>()

        uniquePackages.forEach { pkg ->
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
            }.getOrNull() ?: return@forEach

            val appInfo = pkgInfo.applicationInfo ?: return@forEach
            val appName = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkg)
            val versionName = pkgInfo.versionName ?: "1.0"
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0

            val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()
            val granted = LocationSpoofingInspector.extractGrantedPermissions(pkgInfo)

            val installerPkg = LocationSpoofingInspector.resolveInstallerPackage(pm, pkg)
            val installerLabel = when {
                isSystem -> "System App"
                installerPkg == "com.android.vending" -> "Google Play"
                installerPkg != null -> installerPkg
                else -> "Sideloaded / Unknown"
            }

            val activeMockOp = LocationSpoofingInspector.isActiveMockLocationOp(
                appOpsManager = appOpsManager,
                uid = appInfo.uid,
                packageName = pkg,
            )
            SensitivePermissionAnalyzer.evaluateLocationSpoofingSignals(
                appName = appName,
                packageName = pkg,
                installerLabel = installerLabel,
                requestedPermissions = requested,
                grantedPermissions = granted,
                isSystemApp = isSystem,
                isActiveMockLocationOp = activeMockOp,
            )?.let { spoofFindings += it }

            val (category, findings) = SensitivePermissionAnalyzer.evaluateGrantedPermissions(
                appName = appName,
                packageName = pkg,
                grantedPermissions = granted,
                androidCategory = appInfo.category,
            )

            if (findings.isEmpty()) return@forEach

            val isTrusted = pkg in trustedPackages
            val unnecessaryCount = findings.count { it.verdict == PermissionNeedVerdict.UNNECESSARY }
            val optionalCount = findings.count { it.verdict == PermissionNeedVerdict.OPTIONAL_REVIEW }
            val neededCount = findings.count { it.verdict == PermissionNeedVerdict.NEEDED }
            val rawScore = (unnecessaryCount * 35 + optionalCount * 15).coerceIn(0, 100)

            items += AppPermissionAuditItem(
                packageName = pkg,
                appName = appName,
                versionName = versionName,
                category = category,
                installerLabel = installerLabel,
                isSystemApp = isSystem,
                isTrusted = isTrusted,
                findings = findings,
                unnecessaryCount = unnecessaryCount,
                optionalCount = optionalCount,
                neededCount = neededCount,
                excessRiskScore = if (isTrusted) 0 else rawScore,
            )
        }

        val sortedItems = items.sortedWith(
            compareBy<AppPermissionAuditItem> { it.isTrusted }
                .thenByDescending { it.unnecessaryCount }
                .thenByDescending { it.excessRiskScore }
                .thenBy { it.appName.lowercase() }
        )

        val sortedSpoofFindings = spoofFindings.sortedWith(
            compareByDescending<LocationSpoofingAppFinding> { it.isActiveMockLocationOp }
                .thenByDescending { it.declaresMockLocationPermission }
                .thenBy { it.appName.lowercase() }
        )

        val resolver = context.contentResolver
        val isDevOptions = runCatching {
            Settings.Global.getInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)
        @Suppress("DEPRECATION")
        val legacyMock = runCatching {
            Settings.Secure.getInt(resolver, Settings.Secure.ALLOW_MOCK_LOCATION, 0) == 1
        }.getOrDefault(false)

        val spoofRiskLevel = when {
            sortedSpoofFindings.any { it.isActiveMockLocationOp } || legacyMock -> LocationSpoofingRiskLevel.ACTIVE
            sortedSpoofFindings.isNotEmpty() -> LocationSpoofingRiskLevel.CAPABLE
            else -> LocationSpoofingRiskLevel.CLEAN
        }

        val now = System.currentTimeMillis()
        val spoofReport = LocationSpoofingAuditReport(
            auditedAtMillis = now,
            isDeveloperOptionsEnabled = isDevOptions,
            legacyMockSettingEnabled = legacyMock,
            riskLevel = spoofRiskLevel,
            flaggedApps = sortedSpoofFindings,
        )

        val summary = PermissionAuditSummary(
            scannedAtMillis = now,
            totalAppsAudited = uniquePackages.size,
            appsWithSensitivePermissions = sortedItems.size,
            overPrivilegedAppsCount = sortedItems.count { !it.isTrusted && it.unnecessaryCount > 0 },
            optionalReviewAppsCount = sortedItems.count { !it.isTrusted && it.unnecessaryCount == 0 && it.optionalCount > 0 },
            contactsCount = sortedItems.count { item -> item.findings.any { it.type == SensitivePermissionType.CONTACTS } },
            cameraCount = sortedItems.count { item -> item.findings.any { it.type == SensitivePermissionType.CAMERA } },
            locationCount = sortedItems.count { item -> item.findings.any { it.type == SensitivePermissionType.LOCATION } },
            audioCount = sortedItems.count { item -> item.findings.any { it.type == SensitivePermissionType.AUDIO } },
            videoMediaCount = sortedItems.count { item -> item.findings.any { it.type == SensitivePermissionType.VIDEO_MEDIA } },
            smsCallCount = sortedItems.count { item -> item.findings.any { it.type == SensitivePermissionType.SMS_CALL } },
            locationSpoofingCount = sortedSpoofFindings.size,
            hasActiveLocationSpoofer = spoofRiskLevel == LocationSpoofingRiskLevel.ACTIVE,
        )

        PermissionAuditReport(
            summary = summary,
            apps = sortedItems,
            locationSpoofing = spoofReport,
        )
    }.getOrDefault(PermissionAuditReport())

    fun createAppPermissionSettingsIntent(packageName: String): Intent {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        return if (intent.resolveActivity(context.packageManager) != null) {
            intent
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }
    }

    fun createDeveloperOptionsIntent(): Intent {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        return if (intent.resolveActivity(context.packageManager) != null) {
            intent
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }
    }
}

