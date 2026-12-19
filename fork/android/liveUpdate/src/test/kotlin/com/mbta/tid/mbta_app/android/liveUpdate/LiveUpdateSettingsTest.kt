package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import android.app.Notification
import android.content.Context
import android.provider.Settings
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mbta.tid.mbta_app.android.MyApplicationTheme
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.forkSettings.ForkSettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// A plain Application: MainApplication needs Firebase, which unit tests don't have.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveUpdateSettingsTest {
    @get:Rule val compose = createComposeRule()

    private val app: Application
        get() = RuntimeEnvironment.getApplication()

    private val f = LiveUpdateFixtures()

    private fun string(id: Int, vararg args: Any) = app.getString(id, *args)

    private fun isSwitch() = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    @Before
    fun clearSettings() {
        app.getSharedPreferences(ForkSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        ForkSettingsStore.reset()
    }

    @After fun resetStore() = ForkSettingsStore.reset()

    private fun render(
        controller: LiveUpdateController? = null,
        openPage: (String) -> Unit = {},
    ) {
        compose.setContent { MyApplicationTheme { LiveUpdateSettingsGroup(controller, openPage) } }
        compose.waitForIdle()
    }

    @Test
    fun `the section is headed and both switches start on`() {
        render()

        compose.onNodeWithText(string(R.string.live_update_settings_title)).assert(isHeading())
        compose
            .onNodeWithText(string(R.string.live_update_settings_chip), substring = true)
            .assert(isSwitch())
            .assertIsOn()
        compose
            .onNodeWithText(string(R.string.live_update_settings_watch), substring = true)
            .assert(isSwitch())
            .assertIsOn()
    }

    @Test
    fun `the switches store their settings`() {
        render()
        val store = ForkSettingsStore.get(app)

        compose
            .onNodeWithText(string(R.string.live_update_settings_chip), substring = true)
            .performClick()
            .assertIsOff()
        compose
            .onNodeWithText(string(R.string.live_update_settings_watch), substring = true)
            .performClick()
            .assertIsOff()

        assertFalse(store.get(LiveUpdateSettings.SHOW_CHIP))
        assertFalse(store.get(LiveUpdateSettings.SHOW_ON_WATCH))
        // A new store reads them back from its file.
        ForkSettingsStore.reset()
        assertFalse(ForkSettingsStore.get(app).get(LiveUpdateSettings.SHOW_CHIP))
    }

    @Test
    fun `a switch's note is part of what screen readers hear`() {
        render()

        compose
            .onNodeWithText(string(R.string.live_update_settings_chip_note), substring = true)
            .assert(isSwitch())
    }

    @Test
    fun `notifications stay off the watch when the setting is off`() {
        val text = LiveUpdateText("Red Line to Ashmont", "Arrives at 10:45 AM", null)
        fun localOnly(notification: Notification) =
            notification.flags and Notification.FLAG_LOCAL_ONLY != 0

        assertFalse(localOnly(LiveUpdateNotification.placeholder(app)))
        assertFalse(localOnly(LiveUpdateNotification.final(app, text)))

        ForkSettingsStore.get(app).set(LiveUpdateSettings.SHOW_ON_WATCH, false)

        assertTrue(localOnly(LiveUpdateNotification.placeholder(app)))
        assertTrue(localOnly(LiveUpdateNotification.final(app, text)))
        assertTrue(localOnly(LiveUpdateNotification.resume(app)))
    }

    @Test
    fun `notification settings opens the Live Update channel's page`() {
        val intent = LiveUpdateSettings.channelSettingsIntent(app)

        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(app.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        assertEquals(
            LiveUpdateNotification.CHANNEL_ID,
            intent.getStringExtra(Settings.EXTRA_CHANNEL_ID),
        )

        render()
        shadowOf(app).clearNextStartedActivities()
        compose
            .onNodeWithText(string(R.string.live_update_settings_notifications), substring = true)
            .assertHasClickAction()
            .performClick()
        compose.waitForIdle()
        assertEquals(
            Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS,
            shadowOf(app).nextStartedActivity?.action,
        )
    }

    @Test
    fun `the diagnostics row opens the diagnostics page`() {
        val opened = mutableListOf<String>()
        render(openPage = { opened += it })

        compose
            .onNodeWithText(string(R.string.live_update_diagnostics_title), substring = true)
            .assertHasClickAction()
            .performClick()

        assertEquals(listOf(LiveUpdateDiagnosticsPage.ID), opened)
        assertTrue(LiveUpdateDiagnosticsPage in LiveUpdateSettingsSection.pages)
    }

    @Test
    fun `stop tracking shows only while a trip is tracked`() {
        val controller = LiveUpdateController(app)
        render(controller)

        compose.onNodeWithText(string(R.string.live_update_card_stop)).assertDoesNotExist()

        controller.publish(LiveUpdateSession(f.request))
        compose.waitForIdle()
        compose
            .onNodeWithText(string(R.string.live_update_card_stop), substring = true)
            .assertHasClickAction()
    }

    @Test
    fun `stop tracking asks first, and Keep tracking keeps it`() {
        val controller = LiveUpdateController(app)
        controller.publish(LiveUpdateSession(f.request))
        render(controller)
        shadowOf(app).clearStartedServices()

        compose
            .onNodeWithText(string(R.string.live_update_card_stop), substring = true)
            .performClick()
        compose.onNodeWithText(string(R.string.live_update_switch_title)).assertExists()
        compose
            .onNode(
                hasText(string(R.string.live_update_settings_keep)) and hasAnyAncestor(isDialog()),
            )
            .performClick()
        compose.waitForIdle()

        compose.onNodeWithText(string(R.string.live_update_switch_title)).assertDoesNotExist()
        assertNull(shadowOf(app).nextStartedService)
    }

    @Test
    fun `confirming stop tracking stops the service`() {
        val controller = LiveUpdateController(app)
        controller.publish(LiveUpdateSession(f.request))
        render(controller)
        shadowOf(app).clearStartedServices()

        compose
            .onNodeWithText(string(R.string.live_update_card_stop), substring = true)
            .performClick()
        compose
            .onNode(hasText(string(R.string.live_update_card_stop)) and hasAnyAncestor(isDialog()))
            .performClick()
        compose.waitForIdle()

        assertEquals(LiveUpdateService.ACTION_STOP, shadowOf(app).nextStartedService?.action)
    }

    @Test
    fun `the diagnostics page lists entries with share and clear`() {
        var cleared = 0
        var shared = 0
        compose.setContent {
            MyApplicationTheme {
                DiagnosticsContent(
                    listOf("2026-12-19 10:00:00 finish reason=arrived"),
                    onShare = { shared++ },
                    onClear = { cleared++ },
                )
            }
        }

        compose.onNodeWithText("finish reason=arrived", substring = true).assertExists()
        compose.onNodeWithText(string(R.string.live_update_diagnostics_share)).performClick()
        compose.onNodeWithText(string(R.string.live_update_diagnostics_clear)).performClick()

        assertEquals(1, shared)
        assertEquals(1, cleared)
    }

    @Test
    fun `an empty diagnostics page says so and offers no actions`() {
        compose.setContent {
            MyApplicationTheme { DiagnosticsContent(emptyList(), onShare = {}, onClear = {}) }
        }

        compose.onNodeWithText(string(R.string.live_update_diagnostics_empty)).assertExists()
        compose.onNodeWithText(string(R.string.live_update_diagnostics_clear)).assertDoesNotExist()
    }

    @Test
    fun `clearing diagnostics empties the log`() {
        val diagnostics = LiveUpdateDiagnostics(app)
        diagnostics.record("finish reason=arrived")
        assertEquals(1, diagnostics.entries().size)

        diagnostics.clear()

        assertTrue(diagnostics.entries().isEmpty())
    }
}
