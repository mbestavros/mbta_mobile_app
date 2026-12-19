package com.mbta.tid.mbta_app.android.forkSettings

import android.content.Context
import android.util.Log
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.mbta.tid.mbta_app.android.R

/**
 * The "Settings" shortcut on the app icon's long-press menu. A dynamic shortcut, so it needs no
 * shortcuts XML on upstream's MainActivity.
 */
object ForkSettingsShortcut {
    const val ID = "fork_settings"
    private const val TAG = "ForkSettings"

    fun info(context: Context): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(context, ID)
            .setShortLabel(context.getString(R.string.fork_settings_shortcut_short))
            .setLongLabel(context.getString(R.string.fork_settings_shortcut_long))
            .setIcon(IconCompat.createWithResource(context, R.drawable.gear))
            .setIntent(ForkSettingsActivity.intent(context))
            .build()

    /**
     * Adds the shortcut if the launcher doesn't have it. Launchers limit how often a background app
     * may change its shortcuts, so don't push it again on every start. Call off the main thread:
     * these are binder calls.
     */
    fun publish(context: Context) {
        try {
            val published = ShortcutManagerCompat.getDynamicShortcuts(context).any { it.id == ID }
            if (!published) ShortcutManagerCompat.pushDynamicShortcut(context, info(context))
        } catch (e: RuntimeException) {
            // IllegalStateException when rate limited, or a launcher that rejects it. The
            // shortcut is a convenience, so go on without it.
            Log.w(TAG, "Could not publish the settings shortcut", e)
        }
    }
}
