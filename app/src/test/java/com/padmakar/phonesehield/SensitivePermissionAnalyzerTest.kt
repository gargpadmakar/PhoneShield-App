package com.padmakar.phonesehield

import android.Manifest
import android.content.pm.ApplicationInfo
import com.padmakar.phonesehield.core.edr.SensitivePermissionAnalyzer
import com.padmakar.phonesehield.domain.model.AppFunctionalCategory
import com.padmakar.phonesehield.domain.model.PermissionNeedVerdict
import com.padmakar.phonesehield.domain.model.SensitivePermissionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitivePermissionAnalyzerTest {

    @Test
    fun `flashlight or game requesting contacts camera location and mic is flagged unnecessary`() {
        val (category, findings) = SensitivePermissionAnalyzer.evaluateGrantedPermissions(
            appName = "Super Flashlight Torch",
            packageName = "com.utility.flashlight",
            grantedPermissions = setOf(
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.CAMERA,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.RECORD_AUDIO,
                "android.permission.READ_MEDIA_VIDEO",
            ),
            androidCategory = ApplicationInfo.CATEGORY_PRODUCTIVITY,
        )

        assertEquals(AppFunctionalCategory.UTILITY_TOOLS, category)
        assertEquals(5, findings.size)
        assertTrue(findings.all { it.verdict == PermissionNeedVerdict.UNNECESSARY })
    }

    @Test
    fun `messaging app camera contacts mic and media are justified while background location is optional`() {
        val (category, findings) = SensitivePermissionAnalyzer.evaluateGrantedPermissions(
            appName = "WhatsApp",
            packageName = "com.whatsapp",
            grantedPermissions = setOf(
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
                "android.permission.READ_MEDIA_IMAGES",
                Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            ),
            androidCategory = ApplicationInfo.CATEGORY_SOCIAL,
        )

        assertEquals(AppFunctionalCategory.SOCIAL_MESSAGING, category)
        val byType = findings.associateBy { it.type }
        assertEquals(PermissionNeedVerdict.NEEDED, byType[SensitivePermissionType.CONTACTS]?.verdict)
        assertEquals(PermissionNeedVerdict.NEEDED, byType[SensitivePermissionType.CAMERA]?.verdict)
        assertEquals(PermissionNeedVerdict.NEEDED, byType[SensitivePermissionType.AUDIO]?.verdict)
        assertEquals(PermissionNeedVerdict.NEEDED, byType[SensitivePermissionType.VIDEO_MEDIA]?.verdict)
        assertEquals(PermissionNeedVerdict.UNNECESSARY, byType[SensitivePermissionType.LOCATION]?.verdict)
    }

    @Test
    fun `video player needs video media but not contacts or fine location`() {
        val (category, findings) = SensitivePermissionAnalyzer.evaluateGrantedPermissions(
            appName = "VLC Player",
            packageName = "org.videolan.vlc",
            grantedPermissions = setOf(
                "android.permission.READ_MEDIA_VIDEO",
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ),
            androidCategory = ApplicationInfo.CATEGORY_VIDEO,
        )

        assertEquals(AppFunctionalCategory.VIDEO_STREAMING, category)
        val byType = findings.associateBy { it.type }
        assertEquals(PermissionNeedVerdict.NEEDED, byType[SensitivePermissionType.VIDEO_MEDIA]?.verdict)
        assertEquals(PermissionNeedVerdict.UNNECESSARY, byType[SensitivePermissionType.CONTACTS]?.verdict)
        assertEquals(PermissionNeedVerdict.UNNECESSARY, byType[SensitivePermissionType.LOCATION]?.verdict)
    }

    @Test
    fun `maps app needs location while game category flags sensitive permissions unnecessary`() {
        val (mapsCat, mapsFindings) = SensitivePermissionAnalyzer.evaluateGrantedPermissions(
            appName = "Google Maps",
            packageName = "com.google.android.apps.maps",
            grantedPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION),
            androidCategory = ApplicationInfo.CATEGORY_MAPS,
        )
        assertEquals(AppFunctionalCategory.MAPS_TRAVEL, mapsCat)
        assertEquals(PermissionNeedVerdict.NEEDED, mapsFindings.first().verdict)

        val (gameCat, gameFindings) = SensitivePermissionAnalyzer.evaluateGrantedPermissions(
            appName = "Space Runner",
            packageName = "com.arcade.spacerunner",
            grantedPermissions = setOf(
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.RECORD_AUDIO,
            ),
            androidCategory = ApplicationInfo.CATEGORY_GAME,
        )
        assertEquals(AppFunctionalCategory.GAME, gameCat)
        assertTrue(gameFindings.all { it.verdict == PermissionNeedVerdict.UNNECESSARY })
    }

    @Test
    fun `location spoofing detector flags active mock op, mock permission, and spoofer packages without false positives`() {
        val activeSpoofer = SensitivePermissionAnalyzer.evaluateLocationSpoofingSignals(
            appName = "Fake GPS Location",
            packageName = "com.lexa.fakegps",
            installerLabel = "Google Play",
            requestedPermissions = setOf(SensitivePermissionAnalyzer.PERMISSION_ACCESS_MOCK_LOCATION),
            grantedPermissions = emptySet(),
            isSystemApp = false,
            isActiveMockLocationOp = true,
        )
        assertTrue(activeSpoofer != null)
        assertTrue(activeSpoofer!!.isActiveMockLocationOp)
        assertTrue(activeSpoofer.declaresMockLocationPermission)
        assertTrue(activeSpoofer.matchesSpooferSignature)

        val normalMapsApp = SensitivePermissionAnalyzer.evaluateLocationSpoofingSignals(
            appName = "Google Maps",
            packageName = "com.google.android.apps.maps",
            installerLabel = "Google Play",
            requestedPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION),
            grantedPermissions = setOf(Manifest.permission.ACCESS_FINE_LOCATION),
            isSystemApp = false,
            isActiveMockLocationOp = false,
        )
        assertEquals(null, normalMapsApp)
    }

    @Test
    fun `permission diff engine tracks initial seed, new grants, revocations, and spoofing changes`() {
        val baseApp = com.padmakar.phonesehield.domain.model.AppPermissionAuditItem(
            packageName = "com.demo.app",
            appName = "Demo App",
            versionName = "1.0",
            category = AppFunctionalCategory.UTILITY_TOOLS,
            installerLabel = "Google Play",
            isSystemApp = false,
            isTrusted = false,
            findings = listOf(
                com.padmakar.phonesehield.domain.model.SensitivePermissionFinding(
                    type = SensitivePermissionType.LOCATION,
                    androidPermission = Manifest.permission.ACCESS_FINE_LOCATION,
                    verdict = PermissionNeedVerdict.UNNECESSARY,
                    reason = "Location not needed",
                ),
            ),
            unnecessaryCount = 1,
            optionalCount = 0,
            neededCount = 0,
            excessRiskScore = 35,
        )
        val initialReport = com.padmakar.phonesehield.domain.model.PermissionAuditReport(
            apps = listOf(baseApp),
        )
        val seedDiff = com.padmakar.phonesehield.core.edr.PermissionGrantDiffEngine.diff(
            previousSnapshotJson = "",
            previousSpoofingSignature = "",
            report = initialReport,
        )
        assertTrue(seedDiff.isInitialSeed)
        assertTrue(seedDiff.newGrants.isEmpty())
        assertTrue(seedDiff.revocations.isEmpty())

        // Second scan: CAMERA added, LOCATION revoked, spoofer appeared
        val updatedApp = baseApp.copy(
            findings = listOf(
                com.padmakar.phonesehield.domain.model.SensitivePermissionFinding(
                    type = SensitivePermissionType.CAMERA,
                    androidPermission = Manifest.permission.CAMERA,
                    verdict = PermissionNeedVerdict.UNNECESSARY,
                    reason = "Camera not needed",
                ),
            ),
        )
        val spooferReport = com.padmakar.phonesehield.domain.model.LocationSpoofingAuditReport(
            riskLevel = com.padmakar.phonesehield.domain.model.LocationSpoofingRiskLevel.ACTIVE,
            flaggedApps = listOf(
                com.padmakar.phonesehield.domain.model.LocationSpoofingAppFinding(
                    packageName = "com.lexa.fakegps",
                    appName = "Fake GPS",
                    installerLabel = "Google Play",
                    isSystemApp = false,
                    isActiveMockLocationOp = true,
                    declaresMockLocationPermission = true,
                    matchesSpooferSignature = true,
                    reason = "Active mock app",
                ),
            ),
        )
        val changeDiff = com.padmakar.phonesehield.core.edr.PermissionGrantDiffEngine.diff(
            previousSnapshotJson = seedDiff.updatedSnapshotJson,
            previousSpoofingSignature = seedDiff.spoofingSignature,
            report = com.padmakar.phonesehield.domain.model.PermissionAuditReport(
                apps = listOf(updatedApp),
                locationSpoofing = spooferReport,
            ),
        )
        assertEquals(false, changeDiff.isInitialSeed)
        assertEquals(1, changeDiff.newGrants.size)
        assertEquals(SensitivePermissionType.CAMERA, changeDiff.newGrants.first().finding.type)
        assertEquals(1, changeDiff.revocations.size)
        assertEquals(SensitivePermissionType.LOCATION, changeDiff.revocations.first().permissionType)
        assertTrue(changeDiff.shouldAlertSpoofing)
    }
}
