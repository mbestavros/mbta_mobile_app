package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import com.mbta.tid.mbta_app.android.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// A plain Application: MainApplication needs Firebase, which unit tests don't have.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveUpdateDeepLinkIntentTest {
    private val f = LiveUpdateFixtures()

    @Test
    fun `intent is a view intent for this app's MainActivity`() {
        val context = RuntimeEnvironment.getApplication()
        val path = LiveUpdateDeepLink.path(f.request, f.global)

        val intent = LiveUpdateDeepLink.intent(context, path)

        // MainActivity.handleIntent reads the data of an ACTION_VIEW intent as a deep link.
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(path, intent.dataString)
        assertEquals(context.packageName, intent.component?.packageName)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
    }

    @Test
    fun `the trip page target opens this app's trip page for the tracked trip`() {
        val context = RuntimeEnvironment.getApplication()
        val request = f.requestWithDestination

        val intent = LiveUpdateDeepLink.Target.TripPage(request, "v1").intent(context)

        assertEquals(context.packageName, intent.component?.packageName)
        assertEquals(LiveTripActivity::class.java.name, intent.component?.className)
        assertEquals(LiveTripActivity.Opened(request, "v1"), LiveTripActivity.read(intent))
        assertEquals(
            LiveTripActivity.Opened(request, null),
            LiveTripActivity.read(
                LiveUpdateDeepLink.Target.TripPage(request, null).intent(context),
            ),
        )
        assertNull(LiveTripActivity.read(Intent(context, LiveTripActivity::class.java)))
    }

    @Test
    fun `the trip page is reordered to the front, not reused as singleTop`() {
        val context = RuntimeEnvironment.getApplication()

        // Reusing a singleTop trip page at the top of a background task drops the open
        // animation, and the notification shade then waits 1 s to close. See LiveTripActivity.
        val flags = LiveUpdateDeepLink.Target.TripPage(f.request, "v1").intent(context).flags

        assertTrue(flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(flags and Intent.FLAG_ACTIVITY_REORDER_TO_FRONT != 0)
        assertEquals(0, flags and Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val info =
            context.packageManager.getActivityInfo(
                ComponentName(context, LiveTripActivity::class.java),
                0,
            )
        assertEquals(ActivityInfo.LAUNCH_MULTIPLE, info.launchMode)
    }
}
