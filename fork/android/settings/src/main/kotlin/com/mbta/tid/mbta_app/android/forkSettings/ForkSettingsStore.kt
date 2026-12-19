package com.mbta.tid.mbta_app.android.forkSettings

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A fork setting that is on or off. Each feature declares its own, with a [key] that starts with
 * the feature's name, so features never share a key.
 */
data class BooleanSetting(val key: String, val default: Boolean)

/**
 * The fork's settings, in their own SharedPreferences file. Upstream's settings are in its
 * DataStore, which the fork doesn't write, so the two can't collide.
 *
 * Each setting is a [StateFlow], so a screen that shows it updates when it changes. Code that runs
 * once (a notification post) reads [get].
 */
class ForkSettingsStore private constructor(private val prefs: SharedPreferences) {
    private val flows = ConcurrentHashMap<String, MutableStateFlow<Boolean>>()

    fun state(setting: BooleanSetting): StateFlow<Boolean> = flow(setting).asStateFlow()

    fun get(setting: BooleanSetting): Boolean = flow(setting).value

    fun set(setting: BooleanSetting, value: Boolean) {
        prefs.edit { putBoolean(setting.key, value) }
        flow(setting).value = value
    }

    private fun flow(setting: BooleanSetting): MutableStateFlow<Boolean> =
        flows.getOrPut(setting.key) {
            MutableStateFlow(prefs.getBoolean(setting.key, setting.default))
        }

    companion object {
        const val PREFS_NAME = "fork_settings"

        @Volatile private var instance: ForkSettingsStore? = null

        fun get(context: Context): ForkSettingsStore =
            instance
                ?: synchronized(this) {
                    instance
                        ?: ForkSettingsStore(
                                context.applicationContext.getSharedPreferences(
                                    PREFS_NAME,
                                    Context.MODE_PRIVATE,
                                ),
                            )
                            .also { instance = it }
                }

        /** Forgets the instance, so a test starts from its own preferences. */
        @VisibleForTesting
        fun reset() {
            instance = null
        }
    }
}
