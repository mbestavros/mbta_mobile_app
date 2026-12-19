package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import android.content.Intent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import com.mbta.tid.mbta_app.routes.DeepLinkState
import com.mbta.tid.mbta_app.routes.SheetRoutes
import com.mbta.tid.mbta_app.viewModel.IErrorBannerViewModel
import com.mbta.tid.mbta_app.viewModel.MockErrorBannerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The trip page layer: what it shows, what it keeps, and where the rider goes on leaving it. */
// A plain Application: MainApplication needs Firebase, which unit tests don't have.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveTripLayerTest {
    private val f = LiveUpdateFixtures()
    private val opened = LiveTripLayer.Opened(f.request, "v1")

    @After fun clearSentLinks() = SentLinks.pending.value?.let(SentLinks::checked) ?: Unit

    @Test
    fun `Back over MainActivity's page returns to it as the rider left it`() {
        // The pill opens the layer from any MainActivity page, the More page too. Back must not
        // send a link there: the More page ignores links.
        assertNull(LiveTripLayer.backLink(opened, f.global))
    }

    @Test
    fun `Back after a cold start opens stop details at the boarding station`() {
        assertEquals(
            LiveUpdateDeepLink.Link(
                LiveUpdateDeepLink.path(f.request, f.global),
                LiveUpdateDeepLink.state(f.request, f.global),
            ),
            LiveTripLayer.backLink(opened.copy(coldStart = true), f.global),
        )
    }

    @Test
    fun `Back without a trip just closes`() {
        assertNull(LiveTripLayer.backLink(null, f.global))
    }

    @Test
    fun `a stop link is the stop as upstream parses it`() {
        assertEquals(
            LiveUpdateDeepLink.Link(
                LiveUpdateDeepLink.stopPath("place-harsq"),
                DeepLinkState.Stop("place-harsq", null, null, null),
            ),
            LiveUpdateDeepLink.stopLink("place-harsq"),
        )
    }

    @Test
    fun `a sent link stays pending until it is checked, and a newer one survives the check`() {
        val first = LiveUpdateDeepLink.stopLink("place-harsq")
        val second = LiveUpdateDeepLink.stopLink("place-pktrm")

        SentLinks.sent(first)
        assertEquals(first, SentLinks.pending.value)
        SentLinks.sent(second)
        SentLinks.checked(first)
        assertEquals(second, SentLinks.pending.value)
        SentLinks.checked(second)
        assertNull(SentLinks.pending.value)
    }

    @Test
    fun `the layer opens and closes, and its saved state brings it back after process death`() {
        val saved = SavedStateHandle()
        val model = LiveTripLayerModel(saved)
        assertNull(model.opened.value)

        model.open(opened.copy(coldStart = true))
        assertEquals(opened.copy(coldStart = true), model.opened.value)
        // A new process gets the saved state back, and with it the open trip.
        assertEquals(opened.copy(coldStart = true), LiveTripLayerModel(saved).opened.value)

        model.close()
        assertNull(model.opened.value)
        assertNull(LiveTripLayerModel(saved).opened.value)
    }

    @Test
    fun `a notification tap on the open layer keeps how it was opened`() {
        val model = LiveTripLayerModel(SavedStateHandle())
        model.open(opened.copy(coldStart = true))

        model.open(opened.copy(vehicleId = "v2"))

        assertEquals(opened.copy(vehicleId = "v2", coldStart = true), model.opened.value)
    }

    @Test
    fun `a new destination of the open trip is saved, and another trip's is ignored`() {
        val saved = SavedStateHandle()
        val model = LiveTripLayerModel(saved)
        model.open(opened.copy(coldStart = true))

        model.retarget(f.requestWithDestination)
        model.retarget(f.requestWithDestination.copy(tripId = "other"))

        val expected = opened.copy(request = f.requestWithDestination, coldStart = true)
        assertEquals(expected, model.opened.value)
        assertEquals(expected, LiveTripLayerModel(saved).opened.value)
    }

    private val tripId = f.request.tripId
    private val other = LiveTripLayer.Opened(f.request.copy(tripId = "other"), null)

    @Test
    fun `the page's view models stay for the same trip, and go when its page leaves`() {
        val model = LiveTripLayerModel(SavedStateHandle())
        model.open(opened)
        val first = probe(model, tripId)

        model.open(opened.copy(vehicleId = "v2"))
        assertSame(first, probe(model, tripId))

        // Another trip: the old page is still composed until its key leaves.
        model.open(other)
        assertFalse(first.cleared)
        val second = probe(model, "other")
        assertNotSame(first, second)
        model.releasePage(tripId)
        assertTrue(first.cleared)

        // The page still shows while the layer fades out.
        model.close()
        assertFalse(second.cleared)
        model.releasePage("other")
        assertTrue(second.cleared)
    }

    @Test
    fun `reopened while fading out, the page keeps its view models`() {
        val model = LiveTripLayerModel(SavedStateHandle())
        model.open(opened)
        val first = probe(model, tripId)

        model.close()
        model.open(opened)
        // A fade out cut short by a reopen must not clear the reopened page.
        model.releasePage(tripId)
        assertFalse(first.cleared)
        assertSame(first, probe(model, tripId))
    }

    @Test
    fun `a different trip opened while fading out gets new view models`() {
        val model = LiveTripLayerModel(SavedStateHandle())
        model.open(opened)
        val first = probe(model, tripId)

        model.close()
        model.open(other)
        val second = probe(model, "other")

        assertNotSame(first, second)
        model.releasePage(tripId)
        assertTrue(first.cleared)
        assertFalse(second.cleared)
    }

    @Test
    fun `the open page keeps its view models when its composition is released`() {
        val model = LiveTripLayerModel(SavedStateHandle())
        model.open(opened)
        val first = probe(model, tripId)

        // The 30 s background release disposes the page while the layer stays open.
        model.releasePage(tripId)

        assertFalse(first.cleared)
        assertSame(first, probe(model, tripId))
    }

    @Test
    fun `a shown page clears the view models of a page that left while released`() {
        val model = LiveTripLayerModel(SavedStateHandle())
        model.open(opened)
        val first = probe(model, tripId)
        model.releasePage(tripId) // Released in the background, with the trip still open.
        model.open(other) // A notification tap for another trip, still in the background.

        model.pageShown("other")

        assertTrue(first.cleared)
    }

    @Test
    fun `the intent that started MainActivity opens the layer, unless replayed from Recents`() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val intent = LiveTripLayer.intent(context, f.request, "v1")

        assertEquals(opened.copy(coldStart = true), LiveTripLayer.startIntent(intent))
        // Recents relaunches with the task's first intent: a notification tap from hours ago.
        val replayed = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertNull(LiveTripLayer.startIntent(replayed))
        assertNull(LiveTripLayer.startIntent(Intent(Intent.ACTION_MAIN)))
        assertNull(LiveTripLayer.startIntent(null))
    }

    private class Banner : IErrorBannerViewModel by MockErrorBannerViewModel() {
        val sheetRoutes = mutableListOf<SheetRoutes?>()
        val loadingWhenStale = mutableListOf<Boolean>()

        override fun setSheetRoute(sheetRoute: SheetRoutes?) {
            sheetRoutes += sheetRoute
        }

        override fun setIsLoadingWhenPredictionsStale(isLoading: Boolean) {
            loadingWhenStale += isLoading
        }
    }

    @Test
    fun `leaving gives the error banner back to the page underneath`() {
        for (link in listOf(null, LiveUpdateDeepLink.stopLink("place-harsq"))) {
            val model = LiveTripLayerModel(SavedStateHandle())
            model.open(opened)
            val banner = Banner()
            val deepLink = MutableStateFlow<DeepLinkState?>(null)

            LiveTripLayer.leave(model, banner, deepLink, link)

            assertNull(model.opened.value)
            assertEquals(listOf<SheetRoutes?>(null), banner.sheetRoutes)
            assertEquals(listOf(false), banner.loadingWhenStale)
            assertEquals(link?.state, deepLink.value)
            SentLinks.pending.value?.let(SentLinks::checked)
        }
    }

    @Test
    fun `the layer keeps touches it doesn't use from the UI under it`() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        var below = 0
        val content = FrameLayout(context)
        content.addView(
            View(context).apply {
                setOnTouchListener { _, _ ->
                    below++
                    true
                }
            },
        )
        // A layer whose content consumes nothing, like a gap between the page's rows.
        val layer = FrameLayout(context).apply { LiveTripLayer.keepTouches(this) }
        content.addView(layer)
        content.layout(0, 0, 100, 100)
        content.getChildAt(0).layout(0, 0, 100, 100)
        layer.layout(0, 0, 100, 100)

        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        assertTrue(content.dispatchTouchEvent(down))

        assertEquals(0, below)
        // A layer that is gone lets touches through.
        layer.visibility = View.GONE
        content.dispatchTouchEvent(down)
        assertEquals(1, below)
    }

    @Test
    fun `the layer hides the UI under it from accessibility services, then restores it`() {
        val upstream = View(org.robolectric.RuntimeEnvironment.getApplication())
        upstream.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES

        val restore = LiveTripLayer.hideFromAccessibility(upstream)
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
            upstream.importantForAccessibility,
        )

        restore()
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, upstream.importantForAccessibility)
    }

    @Test
    fun `the intent opens the layer, and other intents to MainActivity don't`() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val intent = LiveTripLayer.intent(context, f.requestWithDestination, "v1")

        assertEquals(LiveTripLayer.ACTION_OPEN, intent.action)
        assertEquals(
            LiveTripLayer.Opened(f.requestWithDestination, "v1"),
            LiveTripLayer.read(intent),
        )
        assertNull(LiveTripLayer.read(Intent(Intent.ACTION_MAIN).putExtras(intent)))
        assertNull(LiveTripLayer.read(Intent(LiveTripLayer.ACTION_OPEN)))
        assertFalse(LiveTripLayer.read(intent)!!.coldStart)
    }

    class Probe : ViewModel() {
        var cleared = false

        override fun onCleared() {
            cleared = true
        }
    }

    private fun probe(model: LiveTripLayerModel, tripId: String): Probe =
        ViewModelProvider.create(
                model.storeOwner(tripId).viewModelStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(
                        modelClass: kotlin.reflect.KClass<T>,
                        extras: CreationExtras,
                    ): T = Probe() as T
                },
            )[Probe::class]
}
