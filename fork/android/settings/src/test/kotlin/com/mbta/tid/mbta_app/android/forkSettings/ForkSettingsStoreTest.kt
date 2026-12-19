package com.mbta.tid.mbta_app.android.forkSettings

import android.app.Application
import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ForkSettingsStoreTest {
    private val app: Application
        get() = RuntimeEnvironment.getApplication()

    private val onByDefault = BooleanSetting("test.on", default = true)
    private val offByDefault = BooleanSetting("test.off", default = false)

    @Before
    fun clear() {
        app.getSharedPreferences(ForkSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        ForkSettingsStore.reset()
    }

    @After fun reset() = ForkSettingsStore.reset()

    @Test
    fun `an unset setting has its default`() {
        val store = ForkSettingsStore.get(app)

        assertTrue(store.get(onByDefault))
        assertFalse(store.get(offByDefault))
        assertTrue(store.state(onByDefault).value)
    }

    @Test
    fun `a set value updates the state and survives a new process`() {
        val store = ForkSettingsStore.get(app)
        val state = store.state(onByDefault)

        store.set(onByDefault, false)

        assertFalse(state.value)
        assertFalse(store.get(onByDefault))
        ForkSettingsStore.reset()
        assertFalse(ForkSettingsStore.get(app).get(onByDefault))
        // Other settings are untouched.
        assertFalse(ForkSettingsStore.get(app).get(offByDefault))
    }

    @Test
    fun `the store is one instance for the app`() {
        assertTrue(ForkSettingsStore.get(app) === ForkSettingsStore.get(app.applicationContext))
    }

    @Test
    fun `settings live in the fork's own preferences file, not upstream's DataStore`() {
        ForkSettingsStore.get(app).set(offByDefault, true)

        val prefs = app.getSharedPreferences(ForkSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        assertEquals(true, prefs.getBoolean(offByDefault.key, false))
    }
}
