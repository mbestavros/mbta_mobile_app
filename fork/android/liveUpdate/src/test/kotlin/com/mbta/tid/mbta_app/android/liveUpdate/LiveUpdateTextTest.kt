package com.mbta.tid.mbta_app.android.liveUpdate

import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.model.Vehicle.CurrentStatus.InTransitTo
import com.mbta.tid.mbta_app.model.Vehicle.CurrentStatus.StoppedAt
import com.mbta.tid.mbta_app.model.Vehicle.OccupancyStatus
import com.mbta.tid.mbta_app.utils.EasternTimeInstant
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveUpdateTextTest {
    /** English templates, copied from live_update_strings.xml and the app's strings.xml. */
    private class FakeStrings : StringLookup {
        private val strings =
            mapOf(
                R.string.live_update_title to "%1\$s to %2\$s",
                R.string.live_update_text_boarding to "Boarding at %1\$s",
                R.string.live_update_text_arriving to "Arriving at %1\$s",
                R.string.live_update_text_approaching to "1 min to %1\$s",
                R.string.live_update_text_minutes to "%1\$d min to %2\$s",
                R.string.live_update_text_clock_time to "Arrives at %2\$s at %1\$s",
                R.string.live_update_text_unknown to "Waiting for predictions for %1\$s",
                R.string.live_update_wait_boarding to "Boarding now",
                R.string.live_update_wait_arriving to "Arriving now",
                R.string.live_update_short_minutes to "%1\$d min",
                R.string.live_update_wait_unknown to "Waiting for predictions",
                R.string.live_update_next_stop_to to "Next stop: %1\$s",
                R.string.live_update_time_to to "%1\$s to %2\$s",
                R.string.live_update_next to "Next: %1\$s",
                R.string.live_update_get_off_at to "Get off at %1\$s",
                R.string.live_update_direction to "To %1\$s",
                R.string.live_update_at_stop_eta to "%1\$s · ETA %2\$s",
                R.string.live_update_chip_boarding to "Board",
                R.string.live_update_chip_arriving to "Now",
                R.string.live_update_chip_minutes to "%1\$d min",
                R.string.live_update_finished_arrived to "Arrived at %1\$s",
                R.string.live_update_finished_departed to "Left %1\$s",
                R.string.live_update_finished_trip_ended to "Trip complete",
                R.string.live_update_finished_cancelled to "Trip cancelled at %1\$s",
                R.string.live_update_finished_already_passed to "Already past %1\$s",
                R.string.live_update_sub_eta to "ETA %1\$s",
                R.string.live_update_ride_minutes to "%1\$d min ride",
                R.string.live_update_ride_hours to "%1\$d hr %2\$d min ride",
                R.string.crowding_not_crowded to "Not crowded",
                R.string.crowding_some_crowding to "Some crowding",
                R.string.crowding_crowded to "Crowded",
                R.string.live_update_placeholder_text to "Finding your trip…",
                R.string.live_update_overlay_choose_destination to "Choose destination",
                R.string.live_update_stat_until_boarding to "until boarding",
                R.string.live_update_stat_until_boarding_at to "until boarding at %1\$s",
                R.string.live_update_stat_arriving to "arriving",
                R.string.live_update_stat_pick_short to "pick your stop",
                R.string.live_update_stat_leaves_short to "leaves",
                R.string.live_update_stat_arrive_at to "arrive at %1\$s",
                R.string.live_update_stat_ride to "ride",
                R.string.live_update_stat_to to "to %1\$s",
                R.string.live_update_stat_at to "at %1\$s",
                R.string.live_update_stat_now to "Now",
                R.string.live_update_stat_boarding_at to "boarding at %1\$s",
                R.string.live_update_stat_arriving_at to "arriving at %1\$s",
                R.string.live_update_stat_arrival to "arrival",
                R.string.live_update_stat_boarding to "boarding",
                R.string.live_update_stat_hours to "%1\$d hr %2\$d min",
                R.string.live_update_stat_count to "%1\$d",
                R.string.live_update_stat_tap_to_set to "tap where you get off",
                R.string.live_update_stat_leaves to "leaves %1\$s",
                R.string.live_update_stat_next to "next stop",
            )

        private val plurals =
            mapOf(
                R.plurals.live_update_stops_away to ("%1\$d stop away" to "%1\$d stops away"),
                R.plurals.live_update_stops_to to ("%1\$d stop to %2\$s" to "%1\$d stops to %2\$s"),
                R.plurals.live_update_chip_stops to ("%1\$d stop" to "%1\$d stops"),
                R.plurals.live_update_stat_stops_away to ("stop away" to "stops away"),
                R.plurals.live_update_stat_stops_left to ("stop left" to "stops left"),
            )

        override fun string(id: Int, vararg args: Any): String = strings.getValue(id).format(*args)

        override fun plural(id: Int, count: Int, vararg args: Any): String {
            val (one, other) = plurals.getValue(id)
            return (if (count == 1) one else other).format(*args)
        }

        override fun clockTime(time: EasternTimeInstant): String = "9:30 AM"
    }

    private val f = LiveUpdateFixtures()
    private val strings = FakeStrings()
    private val anchor =
        checkNotNull(TrackingAnchor.from(f.snapshot(f.vehicle(InTransitTo, 20)), f.request))

    private fun state(snapshot: TrackerSnapshot, request: LiveUpdateRequest = f.request) =
        LiveUpdateStateCalculator.compute(snapshot, request, anchor, true, f.now)

    private fun text(snapshot: TrackerSnapshot, request: LiveUpdateRequest = f.request) =
        LiveUpdateTextFormatter.format(state(snapshot, request), strings)

    private fun riding(
        stopSequence: Int,
        toDestination: kotlin.time.Duration,
        status: com.mbta.tid.mbta_app.model.Vehicle.CurrentStatus = InTransitTo,
    ) =
        state(
            f.snapshot(f.vehicle(status, stopSequence), mapOf(50 to toDestination)),
            f.requestWithDestination,
        )

    // Waiting

    @Test
    fun `waiting puts the countdown and the stops away first`() {
        val text = text(f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes)))

        assertEquals("4 min · 1 stop away", text.title)
        assertEquals("Red Line to Alewife", text.subText)
        assertEquals("C · ETA 9:30 AM", text.text)
        assertEquals("4 min", text.chip)
    }

    @Test
    fun `waiting with a destination ends with the ETA and the ride time`() {
        val text =
            text(
                f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes, 50 to 12.minutes)),
                f.requestWithDestination,
            )

        assertEquals("4 min · 1 stop away", text.title)
        assertEquals("ETA 9:30 AM · 8 min ride", text.text)
    }

    @Test
    fun `waiting shows whole-vehicle crowding`() {
        val text =
            text(
                f.snapshot(
                    f.vehicle(InTransitTo, 20, occupancy = OccupancyStatus.ManySeatsAvailable),
                    mapOf(30 to 4.minutes),
                ),
            )

        assertEquals("Red Line to Alewife · Not crowded", text.subText)
    }

    @Test
    fun `waiting leaves out crowding with per-car data`() {
        val vehicle =
            f.vehicle(
                InTransitTo,
                20,
                occupancy = OccupancyStatus.ManySeatsAvailable,
                carOccupancy = listOf(OccupancyStatus.Full, OccupancyStatus.ManySeatsAvailable),
            )

        assertEquals("Red Line to Alewife", text(f.snapshot(vehicle)).subText)
    }

    @Test
    fun `boarding has no stop count`() {
        val text = text(f.snapshot(f.vehicle(StoppedAt, 30)))

        assertEquals("Boarding now", text.title)
        assertEquals("Board", text.chip)
    }

    @Test
    fun `clock time`() {
        val text = text(f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 90.minutes)))

        assertEquals("9:30 AM · 1 stop away", text.title)
        assertNull(text.chip)
    }

    @Test
    fun `waiting without predictions`() {
        val text = text(f.snapshot(f.vehicle(InTransitTo, 20)))

        assertEquals("1 stop away", text.title)
        assertEquals("C", text.text)
    }

    @Test
    fun `waiting without predictions or a vehicle`() {
        assertEquals("Waiting for predictions", text(f.snapshot(null)).title)
    }

    // The trip page card's facts

    private fun summary(state: LiveUpdateState) =
        LiveUpdateTextFormatter.cardSummary(state, strings)

    /** The primary fact as (value, labels). */
    private fun primary(state: LiveUpdateState) =
        summary(state).primary?.let { it.value to it.labels }

    /** The secondary facts as (value, full label), left to right. Null for a blank slot. */
    private fun secondary(state: LiveUpdateState) =
        summary(state).secondary.map { it?.let { it.value to it.label } }

    private fun facts(state: LiveUpdateState) =
        summary(state).let { listOf(it.primary) + it.secondary }.map { it?.fact }

    private val waitingNoDestination by lazy {
        state(f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes)))
    }

    private val waitingWithDestination by lazy {
        state(
            f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes, 50 to 12.minutes)),
            f.requestWithDestination,
        )
    }

    private val boarding by lazy {
        state(f.snapshot(f.vehicle(StoppedAt, 30), mapOf(30 to 1.minutes)))
    }

    private val boardingAtClockTime by lazy {
        state(f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 90.minutes)))
    }

    private val ridingToClockTime by lazy {
        // While riding, the service remembers the boarding time, so the ride time is known.
        riding(40, 3.minutes)
            .copy(label = LiveUpdateLabel.ClockTime(f.now + 90.minutes), rideDuration = 20.minutes)
    }

    private val ridingArriving by lazy {
        riding(50, 2.minutes).copy(label = LiveUpdateLabel.Arriving)
    }

    private val noPredictions by lazy { state(f.snapshot(null)) }

    private val noPredictionsWithDestination by lazy {
        state(f.snapshot(null), f.requestWithDestination)
    }

    /** One state for each stage and each case the catalog handles. */
    private val cardStates by lazy {
        listOf(
            waitingNoDestination,
            waitingWithDestination,
            boarding,
            boardingAtClockTime,
            riding(40, 3.minutes),
            riding(40, 3.minutes).copy(rideDuration = 20.minutes),
            ridingToClockTime,
            ridingArriving,
            noPredictions,
            noPredictionsWithDestination,
            waitingWithDestination.copy(rideDuration = 75.minutes),
        )
    }

    @Test
    fun `card while waiting without a destination shows stops away and asks for a destination`() {
        assertEquals(
            "4 min" to listOf("until boarding at C", "until boarding"),
            primary(waitingNoDestination),
        )
        assertEquals(
            listOf("1" to "stop away", null to "tap where you get off"),
            secondary(waitingNoDestination),
        )
        assertEquals(
            listOf("tap where you get off", "pick your stop"),
            summary(waitingNoDestination).secondary[1]?.labels,
        )
        assertNull(summary(waitingNoDestination).message)
    }

    @Test
    fun `card while waiting with a destination shows the arrival and the ride`() {
        assertEquals(
            "4 min" to listOf("until boarding at C", "until boarding"),
            primary(waitingWithDestination),
        )
        assertEquals(
            listOf("9:30 AM" to "arrive at E", "8 min" to "ride"),
            secondary(waitingWithDestination),
        )
        assertEquals(
            listOf("arrive at E", "arrival"),
            summary(waitingWithDestination).secondary[0]?.labels,
        )
    }

    @Test
    fun `card leaves out the route, direction and crowding the page shows`() {
        val state =
            state(
                f.snapshot(
                    f.vehicle(InTransitTo, 20, occupancy = OccupancyStatus.ManySeatsAvailable),
                    mapOf(30 to 4.minutes),
                ),
            )
        val shown =
            summary(state)
                .let { listOf(it.primary) + it.secondary }
                .flatMap { listOfNotNull(it?.value) + it?.labels.orEmpty() }
                .joinToString()

        for (repeated in listOf("Red Line", "Alewife", "Not crowded")) {
            assertTrue("$repeated in $shown", repeated !in shown)
        }
    }

    @Test
    fun `card while boarding says now, skips the stops away, and puts blank slots last`() {
        assertEquals("Now" to listOf("boarding at C", "boarding"), primary(boarding))
        // No "0 stops away" and no dash: the slot moves on, and the blank goes last.
        assertEquals(listOf(null to "tap where you get off", null), secondary(boarding))
    }

    @Test
    fun `card with a clock-time countdown doesn't repeat it as the leaving time`() {
        assertEquals("9:30 AM" to listOf("boarding at C", "boarding"), primary(boardingAtClockTime))
        assertTrue("${facts(boardingAtClockTime)}", CardFact.Leaves !in facts(boardingAtClockTime))
    }

    @Test
    fun `card while waiting without a destination falls back to when it leaves`() {
        // Without a stops-away count or a stop to pick, "leaves" is the next most important.
        val state = waitingNoDestination.copy(stopsAway = 0)

        assertEquals(listOf(CardFact.PickDestination, CardFact.Leaves), facts(state).drop(1))
        assertEquals(listOf("leaves C", "leaves"), summary(state).secondary[1]?.labels)
    }

    @Test
    fun `card while riding counts down to the destination, then the arrival and stops left`() {
        assertEquals("3 min" to listOf("to E"), primary(riding(40, 3.minutes)))
        assertEquals(
            listOf("9:30 AM" to "arrival", "2" to "stops left"),
            secondary(riding(40, 3.minutes)),
        )
    }

    @Test
    fun `card while riding toward a clock time shows the stops left and the next stop`() {
        assertEquals("9:30 AM" to listOf("at E"), primary(ridingToClockTime))
        assertEquals(listOf("2" to "stops left", "D" to "next stop"), secondary(ridingToClockTime))
    }

    @Test
    fun `card while riding into the destination says now and doesn't repeat the arrival`() {
        assertEquals("Now" to listOf("arriving at E", "arriving"), primary(ridingArriving))
        assertEquals(listOf(CardFact.StopsLeft, CardFact.NextStop), facts(ridingArriving).drop(1))
    }

    @Test
    fun `card shows an hour-long ride in hours and minutes`() {
        val state = waitingWithDestination.copy(rideDuration = 75.minutes)

        assertEquals("1 hr 15 min" to "ride", secondary(state).last())
    }

    @Test
    fun `card without predictions keeps its slots, with dashes, not blanks`() {
        assertEquals(null to listOf("Waiting for predictions"), primary(noPredictions))
        assertEquals(
            listOf(null to "stops away", null to "tap where you get off"),
            secondary(noPredictions),
        )
        assertEquals(
            listOf(null to "arrive at E", null to "ride"),
            secondary(noPredictionsWithDestination),
        )
    }

    @Test
    fun `card's facts keep their slots when predictions arrive`() {
        assertEquals(facts(noPredictionsWithDestination), facts(waitingWithDestination))
        assertEquals(facts(noPredictions), facts(waitingNoDestination))
    }

    @Test
    fun `card when finished shows why, without facts`() {
        val state =
            waitingNoDestination.copy(phase = LiveUpdatePhase.Finished(FinishReason.TripEnded))

        assertEquals(CardSummary.message("Trip complete"), summary(state))
    }

    // The catalog's rules, so a fact added later can't break the card.

    @Test
    fun `catalog has one spec per fact, each shown at some stage`() {
        val catalog = CardFacts.catalog

        assertEquals(CardFact.entries.toSet(), catalog.map { it.fact }.toSet())
        assertEquals(catalog.size, catalog.map { it.fact }.distinct().size)
        for (spec in catalog) assertTrue("${spec.fact}", spec.importance.isNotEmpty())
    }

    @Test
    fun `catalog ranks each fact uniquely within its line and stage`() {
        for (stage in JourneyStage.entries) {
            for (line in CardLine.entries) {
                val ranks =
                    CardFacts.catalog.filter { it.line == line }.mapNotNull { it.importance[stage] }
                assertEquals("$stage $line $ranks", ranks.distinct(), ranks)
                assertTrue("$stage $line $ranks", ranks.all { it >= 1 })
            }
        }
    }

    @Test
    fun `catalog has a primary fact at every stage`() {
        for (stage in JourneyStage.entries) {
            assertTrue(
                "$stage",
                CardFacts.catalog.any { it.line == CardLine.Primary && stage in it.importance },
            )
        }
    }

    @Test
    fun `card always has one primary fact and two secondary slots, with no fact twice`() {
        for (state in cardStates) {
            val summary = summary(state)
            val shown = facts(state).filterNotNull()

            assertTrue("$summary", summary.primary != null)
            assertEquals(CardSummary.SECONDARY, summary.secondary.size)
            assertEquals("$shown", shown.distinct(), shown)
            // Blanks go last.
            assertEquals(
                "$summary",
                summary.secondary.filterNotNull() +
                    List(summary.secondary.count { it == null }) { null },
                summary.secondary,
            )
        }
    }

    @Test
    fun `card shows each fact only at its stages, in its line, by importance`() {
        for (state in cardStates) {
            val stage = JourneyStage.of(state)!!
            val summary = summary(state)
            val spec = CardFacts.catalog.associateBy { it.fact }

            assertEquals(CardLine.Primary, spec.getValue(summary.primary!!.fact).line)
            val ranks =
                summary.secondary.filterNotNull().map {
                    assertEquals(CardLine.Secondary, spec.getValue(it.fact).line)
                    spec.getValue(it.fact).importance[stage] ?: error("${it.fact} shown at $stage")
                }
            assertEquals("$ranks", ranks.sorted(), ranks)
        }
    }

    @Test
    fun `card's labels go from longest to shortest`() {
        for (state in cardStates) {
            val stats = summary(state).let { listOf(it.primary) + it.secondary }.filterNotNull()
            for (stat in stats) {
                val lengths = stat.labels.map { it.length }
                assertEquals("${stat.labels}", lengths.sortedDescending(), lengths)
            }
        }
    }

    @Test
    fun `card's big numbers stay short`() {
        for (state in cardStates) {
            val numbers =
                summary(state)
                    .let { listOf(it.primary) + it.secondary }
                    .filter {
                        it != null && it.fact != CardFact.NextStop
                    }
            for (stat in numbers) {
                val value = stat?.value ?: continue
                assertTrue(value, value.length <= 11)
            }
        }
    }

    // Riding

    @Test
    fun `riding title has the numbers then the destination`() {
        val text = LiveUpdateTextFormatter.format(riding(40, 3.minutes), strings)

        assertEquals("3 min · 2 stops to E", text.title)
        assertEquals("Next: D", text.subText)
        assertEquals("ETA 9:30 AM · To Alewife", text.text)
    }

    @Test
    fun `riding shows the direction instead of the ride time`() {
        val state = riding(40, 3.minutes).copy(rideDuration = 15.minutes)

        assertEquals(
            "ETA 9:30 AM · To Alewife",
            LiveUpdateTextFormatter.format(state, strings).text,
        )
        assertEquals("To Alewife", LiveUpdateTextFormatter.subText(state.copy(eta = null), strings))
    }

    @Test
    fun `riding to the last stop says to get off there`() {
        val inTransit = LiveUpdateTextFormatter.format(riding(50, 2.minutes), strings)
        val stopped =
            LiveUpdateTextFormatter.format(riding(40, 2.minutes, status = StoppedAt), strings)

        for (text in listOf(inTransit, stopped)) {
            assertEquals("2 min · Next stop: E", text.title)
            assertEquals("Get off at E", text.subText)
            assertEquals("1 stop", text.chip)
        }
    }

    @Test
    fun `riding never shows crowding or the route`() {
        val state =
            state(
                f.snapshot(
                    f.vehicle(InTransitTo, 40, occupancy = OccupancyStatus.Full),
                    mapOf(50 to 3.minutes),
                ),
                f.requestWithDestination,
            )

        assertNull(state.crowding)
        assertEquals("Next: D", LiveUpdateTextFormatter.format(state, strings).subText)
    }

    @Test
    fun `riding arriving`() {
        val text = LiveUpdateTextFormatter.format(riding(50, 10.seconds), strings)

        assertEquals("Arriving at E", text.title)
        assertEquals("Get off at E", text.subText)
        assertEquals("Now", text.chip)
    }

    @Test
    fun `riding without a known next stop has no second line`() {
        val text =
            LiveUpdateTextFormatter.format(riding(40, 3.minutes).copy(nextStopName = null), strings)

        assertNull(text.subText)
    }

    @Test
    fun `riding with unknown parts`() {
        fun title(state: LiveUpdateState) = LiveUpdateTextFormatter.format(state, strings).title
        val base = riding(40, 3.minutes)

        assertEquals("3 min to E", title(base.copy(stopsAway = null)))
        assertEquals("2 stops to E", title(base.copy(label = LiveUpdateLabel.Unknown)))
        assertEquals(
            "Waiting for predictions for E",
            title(base.copy(label = LiveUpdateLabel.Unknown, stopsAway = null)),
        )
    }

    @Test
    fun `numbers come first in the title so they are never cut off`() {
        val labels =
            listOf(
                LiveUpdateLabel.Boarding,
                LiveUpdateLabel.Arriving,
                LiveUpdateLabel.Approaching,
                LiveUpdateLabel.Minutes(59),
                LiveUpdateLabel.ClockTime(f.now),
                LiveUpdateLabel.Unknown,
            )
        val destination = "Massachusetts Avenue"
        val base = riding(40, 3.minutes).copy(destinationStopName = destination)
        for (label in labels) {
            for (stopsAway in listOf(null, 0, 1, 9, 30)) {
                for (phase in listOf(LiveUpdatePhase.Waiting, LiveUpdatePhase.Riding)) {
                    // The calculator gives the Boarding label only while waiting.
                    if (phase == LiveUpdatePhase.Riding && label == LiveUpdateLabel.Boarding) {
                        continue
                    }
                    val state = base.copy(label = label, stopsAway = stopsAway, phase = phase)
                    val title = LiveUpdateTextFormatter.format(state, strings).title
                    val message = "$label $stopsAway $phase: $title"
                    if (phase == LiveUpdatePhase.Waiting) {
                        assertTrue(message, title.length <= MAX_TITLE)
                    } else {
                        // Only the destination, which comes last, may be cut off.
                        assertTrue(message, title.endsWith(destination))
                        val hasNumbers = label != LiveUpdateLabel.Unknown || stopsAway != null
                        if (hasNumbers) {
                            val prefix = title.removeSuffix(destination)
                            assertTrue(message, prefix.length <= MAX_TITLE)
                        }
                    }
                }
            }
        }
    }

    private companion object {
        /** "12:45 PM · 30 stops away" is the longest real waiting title. */
        const val MAX_TITLE = 24
    }

    @Test
    fun `riding chip shows stops only near the end`() {
        fun chip(state: LiveUpdateState) = LiveUpdateTextFormatter.chip(state, strings)

        assertEquals("2 stops", chip(riding(40, 9.minutes)))
        assertEquals("10 min", chip(riding(40, 10.minutes)))
        assertEquals("3 min", chip(riding(40, 3.minutes).copy(stopsAway = 3)))
        assertEquals("3 stops", chip(riding(40, 3.minutes).copy(stopsAway = 2)))
        assertEquals("2 stops", chip(riding(40, 3.minutes).copy(label = LiveUpdateLabel.Unknown)))
        assertEquals(
            "2 stops",
            chip(riding(40, 3.minutes).copy(label = LiveUpdateLabel.Approaching)),
        )
        assertNull(chip(riding(40, 90.minutes)))
    }

    // Shared helpers and finished

    @Test
    fun `sub text leaves out unknown parts`() {
        val noPredictions = state(f.snapshot(f.vehicle(InTransitTo, 20)), f.requestWithDestination)
        val longRide =
            state(
                    f.snapshot(
                        f.vehicle(InTransitTo, 20),
                        mapOf(30 to 4.minutes, 50 to 12.minutes),
                    ),
                    f.requestWithDestination,
                )
                .copy(rideDuration = 75.minutes)

        assertNull(LiveUpdateTextFormatter.subText(noPredictions, strings))
        assertEquals(
            "ETA 9:30 AM · 1 hr 15 min ride",
            LiveUpdateTextFormatter.subText(longRide, strings),
        )
    }

    @Test
    fun `status text has no stop count`() {
        val state = state(f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes)))

        assertEquals("4 min to C", LiveUpdateTextFormatter.statusText(state, strings))
    }

    @Test
    fun `bar shows the status and the ETA`() {
        val waiting = state(f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes)))

        assertEquals(
            "4 min to C" to "ETA 9:30 AM",
            LiveUpdateTextFormatter.barText(waiting, strings, choosingDestination = false),
        )
    }

    @Test
    fun `bar asks for a destination only where a tap picks one`() {
        val waiting = state(f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes)))
        val withDestination =
            state(
                f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes, 50 to 12.minutes)),
                f.requestWithDestination,
            )

        assertEquals(
            "4 min to C" to "Choose destination",
            LiveUpdateTextFormatter.barText(waiting, strings, choosingDestination = true),
        )
        assertEquals(
            "4 min to C" to "ETA 9:30 AM · 8 min ride",
            LiveUpdateTextFormatter.barText(withDestination, strings, choosingDestination = true),
        )
    }

    @Test
    fun `bar while the trip loads and once it is finished`() {
        val finished = state(f.snapshot(f.vehicle(InTransitTo, 40)))

        assertEquals(
            "Finding your trip…" to null,
            LiveUpdateTextFormatter.barText(null, strings, choosingDestination = true),
        )
        assertEquals(
            "Left C" to null,
            LiveUpdateTextFormatter.barText(finished, strings, choosingDestination = true),
        )
    }

    @Test
    fun `finished texts`() {
        assertEquals("Left C", text(f.snapshot(f.vehicle(InTransitTo, 40))).text)
        assertEquals(
            "Arrived at E",
            text(f.snapshot(f.vehicle(StoppedAt, 50)), f.requestWithDestination).text,
        )
        assertNull(text(f.snapshot(f.vehicle(InTransitTo, 40))).chip)
    }

    @Test
    fun `chip text fits the status chip or is left out`() {
        val labels =
            listOf(
                LiveUpdateLabel.Boarding,
                LiveUpdateLabel.Arriving,
                LiveUpdateLabel.Approaching,
                LiveUpdateLabel.Minutes(1),
                LiveUpdateLabel.Minutes(59),
                LiveUpdateLabel.ClockTime(f.now),
                LiveUpdateLabel.Unknown,
            )
        val base = riding(40, 3.minutes)
        for (label in labels) {
            for (stopsAway in listOf(null, 0, 1, 8, 9, 30)) {
                for (phase in listOf(LiveUpdatePhase.Waiting, LiveUpdatePhase.Riding)) {
                    val state = base.copy(label = label, stopsAway = stopsAway, phase = phase)
                    val chip = LiveUpdateTextFormatter.chip(state, strings)
                    assertTrue("$state: $chip", chip == null || chip.length <= 7)
                }
            }
        }
        assertNull(LiveUpdateTextFormatter.chip(LiveUpdateLabel.ClockTime(f.now), strings))
        assertEquals("1 min", LiveUpdateTextFormatter.chip(LiveUpdateLabel.Approaching, strings))
    }
}
