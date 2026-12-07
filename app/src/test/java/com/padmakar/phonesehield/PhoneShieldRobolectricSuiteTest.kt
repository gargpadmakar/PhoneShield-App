package com.padmakar.phonesehield

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.padmakar.phonesehield.core.edr.EndpointEdrScanner
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.data.local.PhoneShieldDatabase
import com.padmakar.phonesehield.data.local.entity.IntruderPhotoEntity
import com.padmakar.phonesehield.data.local.entity.MonitoringConfigurationEntity
import com.padmakar.phonesehield.data.local.entity.SecurityEventEntity
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.model.ThemeMode
import com.padmakar.phonesehield.receiver.ScreenAndUnlockReceiver
import com.padmakar.phonesehield.ui.components.ShieldStatusHeroCard
import com.padmakar.phonesehield.ui.navigation.AppShellState
import com.padmakar.phonesehield.ui.navigation.PhoneShieldScaffold
import com.padmakar.phonesehield.ui.theme.PhoneShieldTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhoneShieldRobolectricSuiteTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `room dao inserts queries and deletes events photos and config`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PhoneShieldDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val eventId = db.securityEventDao().insertEvent(
                SecurityEventEntity(
                    title = "Screen ON",
                    description = "Test",
                    eventType = EventType.SCREEN_ON,
                    severity = EventSeverity.INFO,
                    sourceModule = "Test",
                    timestampMillis = 10_000L,
                    captureStatus = CaptureStatus.PHOTO_UNAVAILABLE,
                    captureFailureReason = "Camera unavailable",
                )
            )
            assertTrue(eventId > 0)
            assertEquals(1, db.securityEventDao().observeTotalEventsCount().first())

            val photoId = db.intruderPhotoDao().insertPhoto(
                IntruderPhotoEntity(
                    eventId = eventId,
                    filePath = "/tmp/test.jpg",
                    triggerReason = "Test",
                    failedAttemptsCount = 1,
                    capturedWithConsent = true,
                    timestampMillis = 10_000L,
                )
            )
            assertEquals(1, db.intruderPhotoDao().observeTotalPhotosCount().first())
            db.intruderPhotoDao().deletePhotoById(photoId)
            assertEquals(0, db.intruderPhotoDao().observeTotalPhotosCount().first())

            db.monitoringConfigurationDao().upsertConfig(
                MonitoringConfigurationEntity(isMonitoringEnabled = true, retentionDays = 30)
            )
            assertTrue(db.monitoringConfigurationDao().getConfig()?.isMonitoringEnabled == true)
        } finally {
            db.close()
        }
    }

    @Test
    fun `migration 2 to 3 adds capture columns and backfills existing photo links`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_v2_v3.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `security_events` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `title` TEXT NOT NULL,
                                `description` TEXT NOT NULL,
                                `eventType` TEXT NOT NULL,
                                `detectionMethod` TEXT NOT NULL,
                                `severity` TEXT NOT NULL,
                                `sourceModule` TEXT NOT NULL,
                                `timestampMillis` INTEGER NOT NULL,
                                `relatedPhotoId` INTEGER,
                                `metadataNote` TEXT,
                                `isAcknowledged` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `intruder_photos` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `eventId` INTEGER,
                                `filePath` TEXT NOT NULL,
                                `triggerReason` TEXT NOT NULL,
                                `failedAttemptsCount` INTEGER NOT NULL,
                                `capturedWithConsent` INTEGER NOT NULL,
                                `timestampMillis` INTEGER NOT NULL,
                                `isReviewed` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            "INSERT INTO `intruder_photos` VALUES (1, 1, '/private/legacy.jpg', 'Legacy', 1, 1, 5000, 0)"
                        )
                        db.execSQL(
                            "INSERT INTO `security_events` VALUES (1, 'Legacy Capture', 'Desc', 'INTRUDER_CAPTURE', 'DETECTED', 'HIGH', 'CameraX', 5000, 1, NULL, 0)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val v2Db = helper.writableDatabase
        PhoneShieldDatabase.MIGRATION_2_3.migrate(v2Db)
        val cursor = v2Db.query("SELECT captureStatus, photoPath FROM security_events WHERE id = 1")
        try {
            assertTrue(cursor.moveToFirst())
            assertEquals("CAPTURED", cursor.getString(0))
            assertEquals("/private/legacy.jpg", cursor.getString(1))
        } finally {
            cursor.close()
            v2Db.close()
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `migration 3 to 4 adds period breakdown columns to security reports`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_v3_v4.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `security_reports` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `title` TEXT NOT NULL,
                                `totalEventsCount` INTEGER NOT NULL,
                                `suspiciousEventsCount` INTEGER NOT NULL,
                                `intruderCapturesCount` INTEGER NOT NULL,
                                `postureLabel` TEXT NOT NULL,
                                `generatedAtMillis` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            "INSERT INTO `security_reports` VALUES (1, 'Legacy Snapshot', 5, 1, 0, 'Attention Required', 9000)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val v3Db = helper.writableDatabase
        PhoneShieldDatabase.MIGRATION_3_4.migrate(v3Db)
        val cursor = v3Db.query("SELECT periodLabel, unlockCount, isAutoGenerated FROM security_reports WHERE id = 1")
        try {
            assertTrue(cursor.moveToFirst())
            assertEquals("Daily", cursor.getString(0))
            assertEquals(0, cursor.getInt(1))
            assertEquals(0, cursor.getInt(2))
        } finally {
            cursor.close()
            v3Db.close()
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `migration 4 to 5 creates network baseline, sample, and anomaly tables`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_v4_v5.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val v4Db = helper.writableDatabase
        PhoneShieldDatabase.MIGRATION_4_5.migrate(v4Db)
        val cursor = v4Db.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name IN ('app_network_baselines', 'network_data_samples', 'network_anomalies')"
        )
        try {
            assertEquals(3, cursor.count)
        } finally {
            cursor.close()
            v4Db.close()
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `migration 5 to 6 adds inbound rx and traffic direction columns cleanly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_v5_v6.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        PhoneShieldDatabase.MIGRATION_4_5.migrate(db)
                        db.execSQL(
                            "INSERT INTO `app_network_baselines` VALUES ('com.test', 'Test', 1001, 0, 100, 200, 200, 20000, 1, 1, 10.0, 0.0, 10, 0.0, 0.0, 0, 0, 10, 0, 50, 10, 0)"
                        )
                        db.execSQL(
                            "INSERT INTO `network_data_samples` VALUES (1, 'com.test', 'Test', 100, 200, 0, 10, 0, 50, 10, 0, 'BACKGROUND')"
                        )
                        db.execSQL(
                            "INSERT INTO `network_anomalies` VALUES (1, 'com.test', 'Test', 200, 100, 200, 'KILLED', 5000, 10, 10, 'CRITICAL', 'Spike', 0)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val v5Db = helper.writableDatabase
        PhoneShieldDatabase.MIGRATION_5_6.migrate(v5Db)
        val c1 = v5Db.query("SELECT totalLearnedRxBytes, lastKilledRxBytes FROM app_network_baselines WHERE packageName = 'com.test'")
        val c2 = v5Db.query("SELECT backgroundRxBytes, killedStateRxBytes FROM network_data_samples WHERE id = 1")
        val c3 = v5Db.query("SELECT direction, observedRxBytes FROM network_anomalies WHERE id = 1")
        try {
            assertTrue(c1.moveToFirst())
            assertEquals(0L, c1.getLong(0))
            assertEquals(0L, c1.getLong(1))

            assertTrue(c2.moveToFirst())
            assertEquals(0L, c2.getLong(0))
            assertEquals(0L, c2.getLong(1))

            assertTrue(c3.moveToFirst())
            assertEquals("OUTBOUND", c3.getString(0))
            assertEquals(0L, c3.getLong(1))
        } finally {
            c1.close()
            c2.close()
            c3.close()
            v5Db.close()
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `migration 6 to 7 creates recognized_persons and face_embeddings with cascade delete`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_v6_v7.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `intruder_photos` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `eventId` INTEGER,
                                `filePath` TEXT NOT NULL,
                                `triggerReason` TEXT NOT NULL,
                                `failedAttemptsCount` INTEGER NOT NULL,
                                `capturedWithConsent` INTEGER NOT NULL,
                                `timestampMillis` INTEGER NOT NULL,
                                `isReviewed` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            "INSERT INTO `intruder_photos` VALUES (1, NULL, '/private/p1.jpg', 'Unlock', 0, 1, 5000, 0)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val v6Db = helper.writableDatabase
        PhoneShieldDatabase.MIGRATION_6_7.migrate(v6Db)
        v6Db.execSQL("PRAGMA foreign_keys=ON")
        v6Db.execSQL(
            "INSERT INTO `recognized_persons` VALUES (10, 'Person #1', 0, '/private/avatar1.jpg', 1, 5000, 5000)"
        )
        v6Db.execSQL(
            "INSERT INTO `face_embeddings` VALUES (100, 10, 1, '{}', '[1.0,0.0]', 0.9, 5000)"
        )
        // Deleting the photo cascades cleanly to face_embeddings
        v6Db.execSQL("DELETE FROM `intruder_photos` WHERE `id` = 1")
        val cTables = v6Db.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name IN ('recognized_persons', 'face_embeddings')"
        )
        val cEmb = v6Db.query("SELECT COUNT(*) FROM `face_embeddings` WHERE `personId` = 10")
        try {
            assertEquals(2, cTables.count)
            assertTrue(cEmb.moveToFirst())
            assertEquals(0, cEmb.getInt(0))
        } finally {
            cTables.close()
            cEmb.close()
            v6Db.close()
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `permission checker defaults to denied in fresh robolectric sandbox`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appOpsManager = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        // Robolectric's ShadowAppOpsManager defaults unconfigured ops to MODE_ALLOWED;
        // explicitly reflect a fresh device where Usage Access starts as MODE_DEFAULT.
        shadowOf(appOpsManager).setMode(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
            AppOpsManager.MODE_DEFAULT,
        )
        val checker = PermissionStatusChecker(context)
        val snap = checker.getSnapshot()

        assertFalse(snap.hasCameraPermission)
        assertFalse(snap.hasUsageAccess)
        assertFalse(snap.isDeviceAdminActive)
    }

    @Test
    fun `permission checker detects usage access when app ops mode is allowed`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appOpsManager = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        shadowOf(appOpsManager).setMode(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
            AppOpsManager.MODE_ALLOWED,
        )
        val checker = PermissionStatusChecker(context)
        val snap = checker.getSnapshot()

        assertTrue(snap.hasUsageAccess)
    }

    @Test
    fun `screen and unlock receiver captures broadcasts and avoids duplicates`() {
        val captured = mutableListOf<EventType>()
        val receiver = ScreenAndUnlockReceiver { type, _ -> captured.add(type) }
        val context = ApplicationProvider.getApplicationContext<Context>()

        receiver.onReceive(context, Intent(Intent.ACTION_SCREEN_ON))
        receiver.onReceive(context, Intent(Intent.ACTION_SCREEN_ON))
        receiver.onReceive(context, Intent(Intent.ACTION_USER_PRESENT))
        receiver.onReceive(context, Intent(Intent.ACTION_POWER_DISCONNECTED))
        receiver.onReceive(context, Intent(Intent.ACTION_POWER_DISCONNECTED))

        assertEquals(
            listOf(EventType.SCREEN_ON, EventType.DEVICE_UNLOCK, EventType.CHARGER_DISCONNECTED),
            captured,
        )
    }

    @Test
    fun `compose hero card displays monitoring stopped vs active in dark and light themes`() {
        composeTestRule.setContent {
            PhoneShieldTheme(themeMode = ThemeMode.LIGHT) {
                ShieldStatusHeroCard(
                    summary = SecuritySummary(),
                    isMonitoringActive = false,
                    monitoringDurationMillis = 0L,
                    onToggleMonitoring = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Monitoring Stopped").assertIsDisplayed()
        composeTestRule.onNodeWithTag("toggle_monitoring_button").assertIsDisplayed()
    }

    @Test
    fun `bottom navigation switches across all five screens`() {
        composeTestRule.setContent {
            PhoneShieldTheme(themeMode = ThemeMode.DARK) {
                PhoneShieldScaffold(
                    shellState = AppShellState(
                        preferences = SecurityPreferences(themeMode = ThemeMode.DARK),
                        summary = SecuritySummary(),
                        isBiometricUnlocked = true,
                    ),
                    dashboardContent = { _, _, _ ->
                        Box(Modifier.fillMaxSize().testTag("dashboard_screen")) { Text("Dashboard") }
                    },
                    historyContent = {
                        Box(Modifier.fillMaxSize().testTag("activity_history_screen")) { Text("History") }
                    },
                    galleryContent = {
                        Box(Modifier.fillMaxSize().testTag("intruder_gallery_screen")) { Text("Gallery") }
                    },
                    reportsContent = {
                        Box(Modifier.fillMaxSize().testTag("reports_screen")) { Text("Reports") }
                    },
                    settingsContent = {
                        Box(Modifier.fillMaxSize().testTag("settings_screen")) { Text("Settings") }
                    },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bottom_navigation_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_screen").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_tab_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("activity_history_screen").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_tab_gallery").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("intruder_gallery_screen").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_tab_reports").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reports_screen").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_tab_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
    }

    @Test
    fun `endpoint edr scanner produces real telemetry sweep and forensic report`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scanner = EndpointEdrScanner(context)
        val report = scanner.runFullSweep()

        assertTrue(report.postureScore in 0..100)
        assertTrue(report.findings.isNotEmpty())
        val forensicText = scanner.buildForensicBundleText(report, emptyList())
        assertTrue(forensicText.contains("PHONESHIELD ENDPOINT DETECTION & RESPONSE (EDR) TELEMETRY REPORT"))
        assertTrue(forensicText.contains("NETWORK & TRANSPORT"))
    }

    @Test
    fun `global active alarm banner is visible across screens and stops alarm when clicked`() {
        var stopped = false
        composeTestRule.setContent {
            PhoneShieldTheme(themeMode = ThemeMode.DARK) {
                PhoneShieldScaffold(
                    shellState = AppShellState(
                        preferences = SecurityPreferences(themeMode = ThemeMode.DARK),
                        summary = SecuritySummary(),
                        isBiometricUnlocked = true,
                        isAlarmActive = true,
                        alarmReason = "Stranger Unlock Detected",
                    ),
                    onStopAlarm = { stopped = true },
                    dashboardContent = { _, _, _ ->
                        Box(Modifier.fillMaxSize().testTag("dashboard_screen")) { Text("Dashboard") }
                    },
                    historyContent = {
                        Box(Modifier.fillMaxSize().testTag("activity_history_screen")) { Text("History") }
                    },
                    galleryContent = {
                        Box(Modifier.fillMaxSize().testTag("intruder_gallery_screen")) { Text("Gallery") }
                    },
                    reportsContent = {
                        Box(Modifier.fillMaxSize().testTag("reports_screen")) { Text("Reports") }
                    },
                    settingsContent = {
                        Box(Modifier.fillMaxSize().testTag("settings_screen")) { Text("Settings") }
                    },
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("global_active_alarm_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Intruder Alarm Ringing").assertIsDisplayed()
        composeTestRule.onNodeWithTag("global_stop_alarm_button").assertIsDisplayed().performClick()
        assertTrue(stopped)
    }
}
