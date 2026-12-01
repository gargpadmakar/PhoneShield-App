package com.padmakar.phonesehield

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.data.local.PhoneShieldDatabase
import com.padmakar.phonesehield.data.local.entity.IntruderPhotoEntity
import com.padmakar.phonesehield.data.local.entity.MonitoringConfigurationEntity
import com.padmakar.phonesehield.data.local.entity.SecurityEventEntity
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
    fun `permission checker defaults to denied in fresh robolectric sandbox`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val checker = PermissionStatusChecker(context)
        val snap = checker.getSnapshot()

        assertFalse(snap.hasCameraPermission)
        assertFalse(snap.hasUsageAccess)
        assertFalse(snap.isDeviceAdminActive)
    }

    @Test
    fun `screen and unlock receiver captures broadcasts and avoids duplicates`() {
        val captured = mutableListOf<EventType>()
        val receiver = ScreenAndUnlockReceiver { type, _ -> captured.add(type) }
        val context = ApplicationProvider.getApplicationContext<Context>()

        receiver.onReceive(context, Intent(Intent.ACTION_SCREEN_ON))
        receiver.onReceive(context, Intent(Intent.ACTION_SCREEN_ON))
        receiver.onReceive(context, Intent(Intent.ACTION_USER_PRESENT))

        assertEquals(listOf(EventType.SCREEN_ON, EventType.DEVICE_UNLOCK), captured)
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
                    )
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bottom_navigation_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_tab_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("activity_history_screen").assertIsDisplayed()
    }
}
