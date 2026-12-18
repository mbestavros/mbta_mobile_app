package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.mbta.tid.mbta_app.android.MainActivity
import com.mbta.tid.mbta_app.android.MyApplicationTheme
import com.mbta.tid.mbta_app.android.R

/**
 * Adds the Live Update overlay and the trip page layer ([LiveTripLayer]) to MainActivity without
 * changes to upstream UI code. The layer covers upstream's UI, and the bar and the "Track this
 * trip" button are above both.
 *
 * The overlay is added after MainActivity.onCreate has called setContent. setContent reuses a
 * ComposeView that is already the first child of the content view, so the overlay must not be added
 * before it.
 */
object LiveUpdateOverlayInstaller : Application.ActivityLifecycleCallbacks {
    private val overlayTag = Any()

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (activity !is MainActivity) return
        LiveTripLayer.attach(activity, savedInstanceState)
        activity.window.decorView.post { install(activity) }
    }

    private fun install(activity: MainActivity) {
        val content = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        if (content.findViewWithTag<ComposeView>(overlayTag) != null) return
        UpstreamContract.contentProblem(content, overlayTag)?.let { problem ->
            UpstreamContract.report(activity, UpstreamContract.OVERLAY_ORDER, problem)
            // An overlay added to an empty content view would be reused by setContent, and
            // replace upstream's UI. Go without the overlay instead.
            if (content.childCount == 0) return
        }
        val layerModel = LiveTripLayer.model(activity)
        val overlay =
            ComposeView(activity).apply {
                tag = overlayTag
                // Its own saved state key: see LiveTripLayer.view.
                id = R.id.live_update_overlay
                setViewCompositionStrategy(
                    ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
                )
                setContent {
                    MyApplicationTheme {
                        // The open trip page shows the tracked trip in its status card.
                        val layerOpened by layerModel.opened.collectAsState()
                        if (layerOpened == null) LiveUpdateOverlay()
                    }
                }
            }
        content.addView(
            LiveTripLayer.view(activity),
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        // Full width, so the "Track this trip" button can sit at the bottom end. A touch that hits
        // no Compose node (beside the bar) is not consumed and goes on to upstream's UI under it.
        content.addView(
            overlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )
    }

    override fun onActivityStarted(activity: Activity) {}

    override fun onActivityResumed(activity: Activity) {}

    override fun onActivityPaused(activity: Activity) {}

    override fun onActivityStopped(activity: Activity) {}

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

    override fun onActivityDestroyed(activity: Activity) {}
}
