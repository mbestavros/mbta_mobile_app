package com.mbta.tid.mbta_app.android.liveUpdate

import com.mbta.tid.mbta_app.utils.EasternTimeInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveUpdateProgressTest {
    private val now = EasternTimeInstant.now()

    private fun state(
        progress: Int = 2,
        progressMax: Int = 8,
        boardingPosition: Int = 8,
        destinationPosition: Int? = null,
    ) =
        LiveUpdateState(
            phase = LiveUpdatePhase.Waiting,
            routeName = "Red Line",
            headsign = "Ashmont",
            routeColor = "DA291C",
            routeTextColor = "FFFFFF",
            boardingStopName = "Park Street",
            destinationStopName = null,
            targetStopName = "Park Street",
            label = LiveUpdateLabel.ClockTime(now),
            targetTime = now,
            boardingTime = now,
            destinationArrival = null,
            eta = now,
            rideDuration = null,
            stopsAway = 3,
            progress = progress,
            progressMax = progressMax,
            boardingPosition = boardingPosition,
            destinationPosition = destinationPosition,
        )

    @Test
    fun `without a destination, one segment runs to the boarding stop`() {
        val state = state()
        assertEquals(listOf(8), LiveUpdateProgress.segments(state))
        assertEquals(listOf(8), LiveUpdateProgress.points(state))
    }

    @Test
    fun `with a destination, a second segment runs from boarding to it`() {
        val state = state(progressMax = 14, boardingPosition = 6, destinationPosition = 14)
        assertEquals(listOf(6, 8), LiveUpdateProgress.segments(state))
        assertEquals(listOf(6, 14), LiveUpdateProgress.points(state))
    }

    @Test
    fun `boarding at the start of the bar has no first segment and no point`() {
        val state = state(progressMax = 10, boardingPosition = 0, destinationPosition = 10)
        assertEquals(listOf(10), LiveUpdateProgress.segments(state))
        assertEquals(listOf(10), LiveUpdateProgress.points(state))
    }

    @Test
    fun `without positions, one segment spans the bar`() {
        val state = state(progressMax = 4, boardingPosition = 0)
        assertEquals(listOf(4), LiveUpdateProgress.segments(state))
        assertEquals(emptyList<Int>(), LiveUpdateProgress.points(state))
    }

    @Test
    fun `fraction is clamped and null without length`() {
        assertEquals(0.25f, LiveUpdateProgress.fraction(state(progress = 2))!!, 0.0001f)
        assertEquals(1f, LiveUpdateProgress.fraction(state(progress = 20))!!, 0.0001f)
        assertNull(LiveUpdateProgress.fraction(state(progressMax = 0)))
    }
}
