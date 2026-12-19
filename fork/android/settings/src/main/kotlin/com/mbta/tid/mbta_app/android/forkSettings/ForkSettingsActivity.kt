package com.mbta.tid.mbta_app.android.forkSettings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mbta.tid.mbta_app.android.MyApplicationTheme

/**
 * The fork's settings screen. It hosts no upstream screen, so unlike the trip page it needs none of
 * MainActivity's setup (socket, map, error banner) and is its own activity rather than a layer.
 * Back (the header button or the system gesture) returns to where it was opened from.
 *
 * Not exported: the launcher shortcut and the trip card's menu start it as the app itself.
 */
class ForkSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                ForkSettingsScreen(ForkSettingsSections.all(), onClose = ::finish)
            }
        }
    }

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, ForkSettingsActivity::class.java).setAction(Intent.ACTION_VIEW)
    }
}
