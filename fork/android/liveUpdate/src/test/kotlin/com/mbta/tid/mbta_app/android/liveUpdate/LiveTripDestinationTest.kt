package com.mbta.tid.mbta_app.android.liveUpdate

import com.mbta.tid.mbta_app.model.TripDetailsStopList
import com.mbta.tid.mbta_app.model.Vehicle
import com.mbta.tid.mbta_app.model.response.GlobalResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which destination a tap on a stop of the trip page picks ([destinationFor]). */
class LiveTripDestinationTest {
    private val fixtures = LiveUpdateFixtures()

    /**
     * Boarding at C (30). The vehicle is at A by default. The anchor is set before boarding and
     * kept, as the session does once the boarding stop drops off the list.
     */
    private fun session(
        vehicle: Vehicle? = fixtures.vehicle(Vehicle.CurrentStatus.StoppedAt, 10),
        snapshot: TrackerSnapshot = fixtures.snapshot(vehicle),
    ): LiveUpdateSession =
        LiveUpdateSession(
            fixtures.request,
            snapshot,
            TrackingAnchor.from(fixtures.snapshot(null), fixtures.request),
        )

    @Test
    fun `a stop after boarding is a destination, with its sequence`() {
        val choice = destinationFor(fixtures.stopD.id, session())

        assertEquals(fixtures.stopD.id, choice?.stopId)
        assertEquals(40, choice?.stopSequence)
        assertEquals("D", choice?.name)
    }

    @Test
    fun `the boarding stop and stops before it are not destinations`() {
        assertNull(destinationFor(fixtures.stopC.id, session()))
        assertNull(destinationFor(fixtures.stopB.id, session()))
    }

    @Test
    fun `a stop the vehicle is stopped at, or has passed, is not a destination`() {
        val atD = session(fixtures.vehicle(Vehicle.CurrentStatus.StoppedAt, 40))

        assertNull(destinationFor(fixtures.stopD.id, atD))
        assertEquals(50, destinationFor(fixtures.stopE.id, atD)?.stopSequence)
    }

    @Test
    fun `the stop the vehicle is heading to is a destination`() {
        val toD = session(fixtures.vehicle(Vehicle.CurrentStatus.InTransitTo, 40))

        assertEquals(40, destinationFor(fixtures.stopD.id, toD)?.stopSequence)
    }

    @Test
    fun `a station the trip visits twice picks its first visit after boarding`() {
        val loop =
            fixtures.snapshot(null).let { base ->
                val stops = base.stopList.stops
                // A loop route: D again after E, at 60.
                val again = stops.first { it.stop == fixtures.stopD }.copy(stopSequence = 60)
                base.copy(stopList = TripDetailsStopList(fixtures.trip, stops + again))
            }

        assertEquals(40, destinationFor(fixtures.stopD.id, session(null, loop))?.stopSequence)
    }

    @Test
    fun `a tap on the parent station picks a child stop on the trip`() {
        val station = fixtures.objects.stop { name = "Station" }
        val platform =
            fixtures.objects.stop {
                name = "Platform"
                parentStationId = station.id
            }
        val global = GlobalResponse(fixtures.objects)
        val snapshot =
            fixtures.snapshot(null).let { base ->
                val stops = base.stopList.stops
                val entry = stops.last().copy(stop = platform, stopSequence = 60)
                base.copy(
                    stopList = TripDetailsStopList(fixtures.trip, stops + entry),
                    global = global,
                )
            }

        val choice = destinationFor(station.id, session(null, snapshot))

        assertEquals(platform.id, choice?.stopId)
        assertEquals(60, choice?.stopSequence)
        assertEquals("Station", choice?.name)
    }

    @Test
    fun `nothing is a destination before the trip's data loads`() {
        val empty = LiveUpdateSession(fixtures.request)

        assertNull(destinationFor(fixtures.stopD.id, empty))
    }
}
