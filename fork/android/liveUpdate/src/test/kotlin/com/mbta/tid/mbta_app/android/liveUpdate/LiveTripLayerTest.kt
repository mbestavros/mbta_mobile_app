package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import com.mbta.tid.mbta_app.routes.DeepLinkState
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
    fun `the page's view models stay for the same trip, and go when the closed layer has faded out or changes trip`() {
        val model = LiveTripLayerModel(SavedStateHandle())
        model.open(opened)
        val first = probe(model)

        model.open(opened.copy(vehicleId = "v2"))
        assertSame(first, probe(model))

        model.open(LiveTripLayer.Opened(f.request.copy(tripId = "other"), null))
        assertTrue(first.cleared)
        val second = probe(model)
        assertNotSame(first, second)

        // The page still shows while the layer fades out.
        model.close()
        assertFalse(second.cleared)
        model.releasePage()
        assertTrue(second.cleared)
    }

    @Test
    fun `reopened while fading out, the page keeps its view models`() {
        val model = LiveTripLayerModel(SavedStateHandle())
        model.open(opened)
        val first = probe(model)

        model.close()
        model.open(opened)
        // A fade out cut short by a reopen must not clear the reopened page.
        model.releasePage()
        assertFalse(first.cleared)
        assertSame(first, probe(model))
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

    private fun probe(model: LiveTripLayerModel): Probe =
        ViewModelProvider.create(
                model.storeOwner.viewModelStore,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(
                        modelClass: kotlin.reflect.KClass<T>,
                        extras: CreationExtras,
                    ): T = Probe() as T
                },
            )[Probe::class]
}
