package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import android.content.Intent
import com.mbta.tid.mbta_app.android.MainActivity
import com.mbta.tid.mbta_app.model.ErrorBannerState
import com.mbta.tid.mbta_app.model.TripDetailsPageFilter
import com.mbta.tid.mbta_app.repositories.ErrorBannerStateRepository
import com.mbta.tid.mbta_app.repositories.ErrorKey
import com.mbta.tid.mbta_app.routes.DeepLinkState
import com.mbta.tid.mbta_app.routes.SheetRoutes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Runs real upstream code to check what the fork assumes about it (see [UpstreamContract]). The
 * other tests build upstream's types by hand, so they can't see upstream change its mind.
 */
// A plain Application: MainApplication needs Firebase, which unit tests don't have.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UpstreamContractTest {
    private val f = LiveUpdateFixtures()

    // Not created: onCreate needs Firebase and Sentry. handleIntent needs only the intent.
    private fun mainActivity() = Robolectric.buildActivity(MainActivity::class.java).get()

    @Test
    fun `MainActivity opens the link of a view intent as the deep link we built`() {
        val context = RuntimeEnvironment.getApplication()
        val activity = mainActivity()
        // Real-style stop IDs: the fixture IDs contain a slash, which no MBTA stop ID has.
        val request = f.request.copy(stopId = "place-pktrm")
        val cases =
            listOf(
                LiveUpdateDeepLink.path(request, f.global) to
                    LiveUpdateDeepLink.state(request, f.global),
                LiveUpdateDeepLink.stopPath("place-harsq") to
                    DeepLinkState.Stop("place-harsq", null, null, null),
            )
        for ((path, state) in cases) {
            activity.handleIntent(LiveUpdateDeepLink.intent(context, path))

            assertEquals(
                "MainActivity.handleIntent for $path",
                state,
                activity.deepLinkStateFlow.value,
            )
            activity.clearDeepLink()
            assertNull(activity.deepLinkStateFlow.value)
        }
    }

    @Test
    fun `MainActivity ignores an intent that is not a link`() {
        val activity = mainActivity()

        activity.handleIntent(Intent(Intent.ACTION_MAIN))

        assertNull(activity.deepLinkStateFlow.value)
    }

    @Test
    fun `the error banner drops other pages' errors, and a null route shows them again`() =
        runBlocking {
            // The trip page sets its route; closing it sets null (LiveTripLayer.leave).
            val repository = ErrorBannerStateRepository()
            val nearby = ErrorKey(setOf(SheetRoutes.NearbyTransit::class), "NearbyViewModel")
            val trip = TripDetailsPageFilter("t", "v", f.route.id, 0, "s", 1)
            repository.setSheetRoute(SheetRoutes.TripDetails(trip))

            repository.setDataError(nearby, "while the trip page shows") {}
            assertNull(repository.state.value)

            repository.setSheetRoute(null)
            repository.setDataError(nearby, "after the trip page closed") {}
            assertTrue(repository.state.value is ErrorBannerState.DataError)
        }

    @Test
    fun `the parse error prefix still starts upstream's parse error message`() {
        // SocketError is internal to shared. Its message is "<FAILED_TO_PARSE> - <details>".
        val upstream =
            Class.forName("com.mbta.tid.mbta_app.model.SocketError")
                .getDeclaredField("FAILED_TO_PARSE")
                .apply { isAccessible = true }
                .get(null) as String

        assertTrue(
            "upstream's FAILED_TO_PARSE is \"$upstream\"",
            upstream.startsWith(UpstreamContract.PARSE_ERROR_PREFIX),
        )
    }
}
