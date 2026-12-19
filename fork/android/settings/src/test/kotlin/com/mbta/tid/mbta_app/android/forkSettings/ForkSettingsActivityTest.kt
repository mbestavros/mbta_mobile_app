package com.mbta.tid.mbta_app.android.forkSettings

import android.app.Application
import android.content.ComponentName
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ActivityScenario
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.util.SettingsCache
import com.mbta.tid.mbta_app.repositories.MockSettingsRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ForkSettingsActivityTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app: Application
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun startKoinWithSettings() {
        startKoin { modules(module { single { SettingsCache(MockSettingsRepository()) } }) }
    }

    @After fun tearDownKoin() = stopKoin()

    @Test
    fun `the activity is in the merged manifest and not exported`() {
        val info =
            app.packageManager.getActivityInfo(
                ComponentName(app, ForkSettingsActivity::class.java),
                0,
            )

        assertFalse(info.exported)
    }

    @Test
    fun `the activity shows the settings screen`() {
        ActivityScenario.launch<ForkSettingsActivity>(ForkSettingsActivity.intent(app)).use {
            compose.onNodeWithText(app.getString(R.string.fork_settings_title)).assert(isHeading())
        }
    }

    @Test
    fun `the shortcut opens the settings activity`() {
        val info = ForkSettingsShortcut.info(app)

        assertEquals(ForkSettingsShortcut.ID, info.id)
        assertEquals(app.getString(R.string.fork_settings_shortcut_short), info.shortLabel)
        assertEquals(app.getString(R.string.fork_settings_shortcut_long), info.longLabel)
        assertEquals(ForkSettingsActivity::class.java.name, info.intent.component?.className)
    }

    @Test
    fun `the shortcut is published once`() {
        ForkSettingsShortcut.publish(app)
        ForkSettingsShortcut.publish(app)

        val ids = ShortcutManagerCompat.getDynamicShortcuts(app).map { it.id }
        assertEquals(listOf(ForkSettingsShortcut.ID), ids)
    }
}
