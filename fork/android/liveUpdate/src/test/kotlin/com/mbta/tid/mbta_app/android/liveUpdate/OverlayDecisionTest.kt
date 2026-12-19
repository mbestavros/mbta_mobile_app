package com.mbta.tid.mbta_app.android.liveUpdate

import com.mbta.tid.mbta_app.model.TripDetailsPageFilter
import com.mbta.tid.mbta_app.model.Vehicle.CurrentStatus.InTransitTo
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayDecisionTest {
    private val f = LiveUpdateFixtures()

    private val trackedFilter =
        TripDetailsPageFilter(f.trip.id, "v1", f.route.id, 0, f.stopC.id, 30)
    private val otherFilter = TripDetailsPageFilter("trip2", "v2", f.route.id, 0, f.stopC.id, 30)

    private fun tripPage(filter: TripDetailsPageFilter, targetStopId: String = filter.stopId) =
        OverlayPage(
            tripPageOpen = true,
            trackableFilter = filter,
            pageTripId = filter.tripId,
            pageTargetStopId = targetStopId,
            pageRouteId = f.route.id,
            isStopDetails = false,
            stopDetailsStopId = null,
            onEntryScreen = false,
        )

    private fun stopDetails(stopId: String, selected: TripDetailsPageFilter? = null) =
        OverlayPage(
            tripPageOpen = false,
            trackableFilter = selected,
            pageTripId = null,
            pageTargetStopId = null,
            pageRouteId = selected?.let { f.route.id },
            isStopDetails = true,
            stopDetailsStopId = stopId,
            onEntryScreen = false,
        )

    private val entryScreen =
        OverlayPage(false, null, null, null, null, false, null, onEntryScreen = true)

    private fun session(
        request: LiveUpdateRequest = f.request,
        riding: Boolean = false,
    ): LiveUpdateSession {
        val firstSnapshot = f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes))
        val anchor = checkNotNull(TrackingAnchor.from(firstSnapshot, request))
        val snapshot =
            if (riding) f.snapshot(f.vehicle(InTransitTo, 40), mapOf(50 to 3.minutes))
            else firstSnapshot
        val state = LiveUpdateStateCalculator.compute(snapshot, request, anchor, true, f.now)
        assertEquals(riding, state.phase == LiveUpdatePhase.Riding)
        return LiveUpdateSession(request, snapshot, anchor, state)
    }

    @Test
    fun `without a session, an untracked trip page offers Track and nothing else`() {
        val decision = OverlayDecision.from(tripPage(trackedFilter), null)

        assertEquals(trackedFilter, decision.trackFilter)
        assertFalse(decision.onTrackedTripPage)
        assertFalse(decision.opensTripPage)
        assertNull(decision.pinStationId)
    }

    @Test
    fun `the tracked trip's page hides Track and its chip opens the fork's trip page`() {
        val decision = OverlayDecision.from(tripPage(trackedFilter), session())

        assertNull(decision.trackFilter)
        assertTrue(decision.onTrackedTripPage)
        assertTrue(decision.opensTripPage)
        assertTrue(decision.choosesDestination)
    }

    @Test
    fun `another trip's page offers Track beside the chip, which returns to the trip`() {
        val decision = OverlayDecision.from(tripPage(otherFilter), session())

        assertEquals(otherFilter, decision.trackFilter)
        assertFalse(decision.onTrackedTripPage)
        assertFalse(decision.opensTripPage)
        assertFalse(decision.choosesDestination)
        assertNull(decision.pinStationId)
    }

    @Test
    fun `with a destination, the chip opens the trip page without choosing one`() {
        val decision =
            OverlayDecision.from(tripPage(trackedFilter), session(f.requestWithDestination))

        assertTrue(decision.opensTripPage)
        assertFalse(decision.choosesDestination)
    }

    @Test
    fun `the boarding and destination station pages open the trip page only while waiting`() {
        val waiting = session(f.requestWithDestination)
        val riding = session(f.requestWithDestination, riding = true)

        assertTrue(OverlayDecision.from(stopDetails(f.stopC.id), waiting).opensTripPage)
        assertTrue(OverlayDecision.from(stopDetails(f.stopE.id), waiting).opensTripPage)
        assertFalse(OverlayDecision.from(stopDetails(f.stopC.id), riding).opensTripPage)
        assertFalse(OverlayDecision.from(stopDetails(f.stopE.id), riding).opensTripPage)
        // Aboard, the tracked trip's page still opens the fork's trip page.
        assertTrue(OverlayDecision.from(tripPage(trackedFilter), riding).opensTripPage)
    }

    @Test
    fun `other pages return to the trip`() {
        val tracked = session(f.requestWithDestination)

        assertFalse(OverlayDecision.from(stopDetails(f.stopA.id), tracked).opensTripPage)
        assertFalse(OverlayDecision.from(entryScreen, tracked).opensTripPage)
        assertNull(OverlayDecision.from(entryScreen, tracked).trackFilter)
    }

    @Test
    fun `stop details with another trip selected offers Track`() {
        val decision = OverlayDecision.from(stopDetails(f.stopA.id, otherFilter), session())

        assertEquals(otherFilter, decision.trackFilter)
    }

    @Test
    fun `the destination is pinned on the tracked trip's page unless upstream pins it already`() {
        val tracked = session(f.requestWithDestination)

        assertEquals(
            f.stopE.id,
            OverlayDecision.from(tripPage(trackedFilter), tracked).pinStationId,
        )
        assertNull(
            OverlayDecision.from(tripPage(trackedFilter, f.stopE.id), tracked).pinStationId,
        )
        assertNull(OverlayDecision.from(tripPage(otherFilter), tracked).pinStationId)
        assertNull(OverlayDecision.from(tripPage(trackedFilter), session()).pinStationId)
    }

    @Test
    fun `the chip shows while a trip is tracked, unless it is turned off in settings`() {
        assertTrue(OverlayDecision.from(entryScreen, session()).showsChip)
        assertFalse(OverlayDecision.from(entryScreen, session(), chipEnabled = false).showsChip)
        assertFalse(OverlayDecision.from(entryScreen, null).showsChip)
    }

    @Test
    fun `turning the chip off still offers Track this trip and keeps the chip's other rules`() {
        val tracked = session(f.requestWithDestination)
        val on = OverlayDecision.from(tripPage(otherFilter), tracked)
        val off = OverlayDecision.from(tripPage(otherFilter), tracked, chipEnabled = false)

        assertEquals(otherFilter, off.trackFilter)
        assertEquals(on.copy(showsChip = false), off)
    }
}
