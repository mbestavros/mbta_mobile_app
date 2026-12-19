package com.mbta.tid.mbta_app.android.liveUpdate

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.util.formattedTime
import com.mbta.tid.mbta_app.model.Vehicle
import com.mbta.tid.mbta_app.utils.EasternTimeInstant

/** Resource lookup, so that the text logic can be tested without Android. */
interface StringLookup {
    fun string(@StringRes id: Int, vararg args: Any): String

    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String

    fun clockTime(time: EasternTimeInstant): String
}

class ContextStringLookup(private val context: Context) : StringLookup {
    override fun string(id: Int, vararg args: Any): String = context.getString(id, *args)

    override fun plural(id: Int, count: Int, vararg args: Any): String =
        context.resources.getQuantityString(id, count, *args)

    override fun clockTime(time: EasternTimeInstant): String = time.formattedTime()
}

/**
 * The notification text. On the promoted template the lines show in this order: [title], [subText],
 * [text], then the progress bar. So [title] has the most important fact for the current stage, and
 * [text] has the ETA and the ride time.
 */
data class LiveUpdateText(
    val title: String,
    val text: String,
    val chip: String?,
    /**
     * The secondary line: the route and crowding while waiting, the next stop while riding, "Get
     * off at X" on the last leg.
     */
    val subText: String? = null,
)

/** Which fact a [CardStat] is, so the card can tell a new value from a different fact. */
enum class CardFact {
    /** Until boarding, or to the destination while riding. */
    Countdown,
    /** When the vehicle leaves the boarding stop. */
    Leaves,
    /** When the vehicle reaches the destination. */
    Arrival,
    /** The time on board. */
    Ride,
    StopsAway,
    StopsLeft,
    NextStop,
    /** No destination yet: a tap on a stop picks one. */
    PickDestination,
}

/**
 * One of the trip page card's facts: [value] ("6 min") over [label] ("until boarding"). A null
 * [value] is a fact the trip will have but doesn't yet: the card shows a dash over the label.
 */
data class CardStat(val fact: CardFact, val value: String?, val label: String)

/**
 * The trip page card's facts: the [hero] (the countdown, larger, at the top start) and three
 * [cells] (top end, bottom start, bottom end), each null when there is nothing for it. A finished
 * trip has only a [message].
 */
data class CardSummary(
    val hero: CardStat?,
    val cells: List<CardStat?>,
    val message: String? = null,
) {
    companion object {
        const val CELLS = 3

        fun message(message: String) = CardSummary(null, emptyList(), message)
    }
}

object LiveUpdateTextFormatter {
    /** The status chip shows its text in full only up to 7 characters. */
    const val MAX_CHIP_LENGTH = 7

    /** While riding, the chip shows the stops left only within both of these limits. */
    const val CHIP_STOPS_MAX = 3
    const val CHIP_STOPS_MAX_MINUTES = 9

    fun format(state: LiveUpdateState, strings: StringLookup): LiveUpdateText {
        val routeTitle = strings.string(R.string.live_update_title, state.routeName, state.headsign)
        val phase = state.phase
        if (phase is LiveUpdatePhase.Finished) {
            return LiveUpdateText(routeTitle, finishedText(phase.reason, state, strings), null)
        }
        return if (phase == LiveUpdatePhase.Riding) {
            ridingText(state, strings)
        } else {
            waitingText(state, routeTitle, strings)
        }
    }

    /**
     * "4 min · 2 stops away", "Red Line to Ashmont · Not crowded", the ETA. The title holds only
     * the numbers, so a long stop name can't push the stop count out of the one-line title.
     */
    private fun waitingText(
        state: LiveUpdateState,
        routeTitle: String,
        strings: StringLookup,
    ): LiveUpdateText {
        val stopsAway =
            state.stopsAway?.takeIf {
                it > 0 &&
                    state.label != LiveUpdateLabel.Boarding &&
                    state.label != LiveUpdateLabel.Arriving
            }
        val title =
            shortTitle(
                shortTime(state.label, strings),
                stopsAway?.let { strings.plural(R.plurals.live_update_stops_away, it, it) },
                strings,
            )
        val sub =
            listOfNotNull(routeTitle, state.crowding?.let { crowdingText(it, strings) })
                .joinToString(SEPARATOR)
        val text =
            if (state.destinationStopName != null) {
                subText(state, strings) ?: state.boardingStopName
            } else {
                state.eta?.let {
                    strings.string(
                        R.string.live_update_at_stop_eta,
                        state.boardingStopName,
                        strings.clockTime(it),
                    )
                } ?: state.boardingStopName
            }
        return LiveUpdateText(title, text, chip(state, strings), sub)
    }

    /**
     * "12 min · 3 stops to Downtown Crossing", "Next: Park Street", "ETA 9:30 AM · To Alewife". On
     * the last leg: "2 min · Next stop: Downtown Crossing" and "Get off at Downtown Crossing". The
     * numbers come before the destination, so a long stop name can only cut off itself.
     */
    private fun ridingText(state: LiveUpdateState, strings: StringLookup): LiveUpdateText {
        val destination = state.destinationStopName ?: state.targetStopName
        val time = shortTime(state.label, strings)
        val stopsLeft = state.stopsLeft
        val title =
            when {
                state.label == LiveUpdateLabel.Arriving ->
                    strings.string(R.string.live_update_text_arriving, destination)
                stopsLeft == 1 ->
                    withTime(time, strings.string(R.string.live_update_next_stop_to, destination))
                stopsLeft != null ->
                    withTime(
                        time,
                        strings.plural(
                            R.plurals.live_update_stops_to,
                            stopsLeft,
                            stopsLeft,
                            destination,
                        ),
                    )
                time != null -> strings.string(R.string.live_update_time_to, time, destination)
                else -> strings.string(R.string.live_update_text_unknown, destination)
            }
        val next = state.nextStopName
        val sub =
            when {
                state.label == LiveUpdateLabel.Arriving || next == destination ->
                    strings.string(R.string.live_update_get_off_at, destination)
                next != null -> strings.string(R.string.live_update_next, next)
                else -> null
            }
        val text = subText(state, strings) ?: state.targetStopName
        return LiveUpdateText(title, text, chip(state, strings), sub)
    }

    /** "4 min", "10:45 PM", "Boarding now", or null without a prediction. */
    private fun shortTime(label: LiveUpdateLabel, strings: StringLookup): String? =
        when (label) {
            LiveUpdateLabel.Boarding -> strings.string(R.string.live_update_wait_boarding)
            LiveUpdateLabel.Arriving -> strings.string(R.string.live_update_wait_arriving)
            LiveUpdateLabel.Approaching -> strings.string(R.string.live_update_short_minutes, 1)
            is LiveUpdateLabel.Minutes ->
                strings.string(R.string.live_update_short_minutes, label.minutes)
            is LiveUpdateLabel.ClockTime -> strings.clockTime(label.time)
            LiveUpdateLabel.Unknown -> null
        }

    private fun withTime(time: String?, rest: String): String =
        if (time == null) rest else time + SEPARATOR + rest

    private fun shortTitle(time: String?, stops: String?, strings: StringLookup): String =
        listOfNotNull(time, stops).joinToString(SEPARATOR).ifEmpty {
            strings.string(R.string.live_update_wait_unknown)
        }

    private fun crowdingText(level: Vehicle.CrowdingLevel, strings: StringLookup): String =
        strings.string(
            when (level) {
                Vehicle.CrowdingLevel.NotCrowded -> R.string.crowding_not_crowded
                Vehicle.CrowdingLevel.SomeCrowding -> R.string.crowding_some_crowding
                Vehicle.CrowdingLevel.Crowded -> R.string.crowding_crowded
            },
        )

    /** "4 min to Park Street", or the finished text. */
    fun statusText(state: LiveUpdateState, strings: StringLookup): String {
        val phase = state.phase
        if (phase is LiveUpdatePhase.Finished) return finishedText(phase.reason, state, strings)
        val stop = state.targetStopName
        return when (val label = state.label) {
            LiveUpdateLabel.Boarding -> strings.string(R.string.live_update_text_boarding, stop)
            LiveUpdateLabel.Arriving -> strings.string(R.string.live_update_text_arriving, stop)
            LiveUpdateLabel.Approaching ->
                strings.string(R.string.live_update_text_approaching, stop)
            is LiveUpdateLabel.Minutes ->
                strings.string(R.string.live_update_text_minutes, label.minutes, stop)
            is LiveUpdateLabel.ClockTime ->
                strings.string(
                    R.string.live_update_text_clock_time,
                    strings.clockTime(label.time),
                    stop,
                )
            LiveUpdateLabel.Unknown -> strings.string(R.string.live_update_text_unknown, stop)
        }
    }

    /**
     * "ETA 5:42 PM" without a destination. "ETA 6:01 PM · 19 min ride" with a destination while
     * waiting, "ETA 6:01 PM · To Alewife" while riding. Unknown parts are left out.
     */
    fun subText(state: LiveUpdateState, strings: StringLookup): String? {
        if (state.phase is LiveUpdatePhase.Finished) return null
        val eta = state.eta?.let { strings.clockTime(it) }
        if (state.destinationStopName == null) {
            return eta?.let { strings.string(R.string.live_update_sub_eta, it) }
        }
        val parts =
            listOfNotNull(
                eta?.let { strings.string(R.string.live_update_sub_eta, it) },
                if (state.phase == LiveUpdatePhase.Riding) {
                    strings.string(R.string.live_update_direction, state.headsign)
                } else {
                    rideDurationText(state, strings)
                },
            )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(SEPARATOR)
    }

    /**
     * The tracked-trip bar's two lines: the status ("4 min to Harvard") and the ETA. When a tap on
     * the bar opens the trip page to pick a destination ([choosingDestination]) and none is set,
     * the second line says so instead. Null [state] is a trip that is still loading.
     */
    fun barText(
        state: LiveUpdateState?,
        strings: StringLookup,
        choosingDestination: Boolean,
    ): Pair<String, String?> {
        if (state == null) return strings.string(R.string.live_update_placeholder_text) to null
        val second =
            if (
                choosingDestination &&
                    state.destinationStopName == null &&
                    state.phase !is LiveUpdatePhase.Finished
            ) {
                strings.string(R.string.live_update_overlay_choose_destination)
            } else {
                subText(state, strings)
            }
        return statusText(state, strings) to second
    }

    private fun rideDurationText(state: LiveUpdateState, strings: StringLookup): String? =
        state.rideDuration?.let { duration ->
            val totalMinutes = duration.inWholeMinutes.toInt().coerceAtLeast(1)
            if (totalMinutes < 60) {
                strings.string(R.string.live_update_ride_minutes, totalMinutes)
            } else {
                strings.string(
                    R.string.live_update_ride_hours,
                    totalMinutes / 60,
                    totalMinutes % 60,
                )
            }
        }

    private const val SEPARATOR = " · "

    /**
     * While waiting, the countdown to the vehicle. While riding, the countdown to the destination,
     * until 3 or fewer stops and less than 10 minutes are left. Then the stops left.
     */
    fun chip(state: LiveUpdateState, strings: StringLookup): String? {
        val stopsLeft = state.stopsLeft
        val label = state.label
        val nearEnd =
            when (label) {
                LiveUpdateLabel.Approaching,
                LiveUpdateLabel.Unknown -> true
                is LiveUpdateLabel.Minutes -> label.minutes <= CHIP_STOPS_MAX_MINUTES
                else -> false
            }
        if (stopsLeft != null && stopsLeft <= CHIP_STOPS_MAX && nearEnd) {
            return strings.plural(R.plurals.live_update_chip_stops, stopsLeft, stopsLeft).takeIf {
                it.length <= MAX_CHIP_LENGTH
            } ?: chip(label, strings)
        }
        return chip(label, strings)
    }

    fun chip(label: LiveUpdateLabel, strings: StringLookup): String? =
        when (label) {
            LiveUpdateLabel.Boarding -> strings.string(R.string.live_update_chip_boarding)
            LiveUpdateLabel.Arriving -> strings.string(R.string.live_update_chip_arriving)
            LiveUpdateLabel.Approaching -> strings.string(R.string.live_update_chip_minutes, 1)
            is LiveUpdateLabel.Minutes ->
                strings.string(R.string.live_update_chip_minutes, label.minutes)
            // A clock time like "10:45 PM" is too long for the chip. The notification "when" time
            // shows a countdown instead.
            is LiveUpdateLabel.ClockTime -> null
            LiveUpdateLabel.Unknown -> null
        }?.takeIf { it.length <= MAX_CHIP_LENGTH }

    /**
     * The trip page card's numbers: the [CardSummary.hero] (the countdown) and three
     * [CardSummary.cells], picked by a recipe for the trip's stage. Each cell takes the first of
     * its candidates that applies and isn't already shown, so the card shows the most useful facts
     * it has and never repeats the hero:
     * - Waiting: when it leaves the boarding stop, the stops away, then the arrival and the ride
     *   (with a destination) or the nudge to pick one (without).
     * - Riding: the arrival, the stops left, the next stop, then the ride.
     *
     * A cell's value is null (a dash) only when the fact applies but isn't known yet, such as
     * before the first prediction. A cell that nothing fills is null (blank). A finished trip has
     * only [CardSummary.message].
     */
    fun cardSummary(state: LiveUpdateState, strings: StringLookup): CardSummary {
        val phase = state.phase
        if (phase is LiveUpdatePhase.Finished) {
            return CardSummary.message(finishedText(phase.reason, state, strings))
        }
        return if (phase == LiveUpdatePhase.Riding) ridingSummary(state, strings)
        else waitingSummary(state, strings)
    }

    private fun waitingSummary(state: LiveUpdateState, strings: StringLookup): CardSummary {
        val label = state.label
        val unknown = label == LiveUpdateLabel.Unknown
        val hero =
            countdown(state, strings) {
                when (label) {
                    LiveUpdateLabel.Boarding ->
                        strings.string(
                            R.string.live_update_stat_boarding_at,
                            state.boardingStopName,
                        )
                    LiveUpdateLabel.Arriving ->
                        strings.string(
                            R.string.live_update_stat_arriving_at,
                            state.boardingStopName,
                        )
                    is LiveUpdateLabel.ClockTime ->
                        strings.string(R.string.live_update_stat_boarding)
                    else -> strings.string(R.string.live_update_stat_until_boarding)
                }
            }
        // A clock-time hero already says when the vehicle leaves.
        val leaves =
            fact(
                CardFact.Leaves,
                state.boardingTime?.let { strings.clockTime(it) },
                strings.string(R.string.live_update_stat_leaves, state.boardingStopName),
                applies = label !is LiveUpdateLabel.ClockTime,
                unknown = unknown,
            )
        // While boarding or arriving, the vehicle is here: no stops away. Without a vehicle
        // position, the count isn't known yet.
        val atStop = label == LiveUpdateLabel.Boarding || label == LiveUpdateLabel.Arriving
        val stopsAway = state.stopsAway?.takeIf { it > 0 }
        val away =
            fact(
                CardFact.StopsAway,
                stopsAway?.let { strings.string(R.string.live_update_stat_count, it) },
                strings.plural(R.plurals.live_update_stat_stops_away, stopsAway ?: PLURAL_MANY),
                applies = !atStop && state.stopsAway != 0,
                unknown = state.stopsAway == null,
            )
        val destination = state.destinationStopName
        if (destination == null) {
            val pick =
                CardStat(
                    CardFact.PickDestination,
                    null,
                    strings.string(R.string.live_update_stat_tap_to_set),
                )
            return CardSummary(hero, fill(listOf(leaves, away), listOf(away, pick), listOf(pick)))
        }
        val arrival =
            fact(
                CardFact.Arrival,
                state.destinationArrival?.let { strings.clockTime(it) },
                strings.string(R.string.live_update_stat_arrive_at, destination),
                unknown = unknown,
            )
        val ride =
            fact(
                CardFact.Ride,
                state.rideDuration?.let { durationValue(it, strings) },
                strings.string(R.string.live_update_stat_ride),
                unknown = unknown,
            )
        return CardSummary(
            hero,
            fill(listOf(leaves, away), listOf(arrival), listOf(ride, away)),
        )
    }

    private fun ridingSummary(state: LiveUpdateState, strings: StringLookup): CardSummary {
        val destination = state.destinationStopName ?: state.targetStopName
        val label = state.label
        val unknown = label == LiveUpdateLabel.Unknown
        val hero =
            countdown(state, strings) {
                when (label) {
                    LiveUpdateLabel.Arriving ->
                        strings.string(R.string.live_update_stat_arriving_at, destination)
                    is LiveUpdateLabel.ClockTime ->
                        strings.string(R.string.live_update_stat_at, destination)
                    else -> strings.string(R.string.live_update_stat_to, destination)
                }
            }
        // A clock-time hero is the arrival time, and "Now" while arriving says it too.
        val arrival =
            fact(
                CardFact.Arrival,
                state.destinationArrival?.let { strings.clockTime(it) },
                strings.string(R.string.live_update_stat_arrival),
                applies = label !is LiveUpdateLabel.ClockTime && label != LiveUpdateLabel.Arriving,
                unknown = unknown,
            )
        val stopsLeft = state.stopsLeft?.coerceAtLeast(0)
        val left =
            fact(
                CardFact.StopsLeft,
                stopsLeft?.let { strings.string(R.string.live_update_stat_count, it) },
                strings.plural(R.plurals.live_update_stat_stops_left, stopsLeft ?: PLURAL_MANY),
                unknown = stopsLeft == null,
            )
        // Without a vehicle position there is no next stop to show, so the cell moves on.
        val next =
            fact(
                CardFact.NextStop,
                state.nextStopName,
                strings.string(R.string.live_update_stat_next),
            )
        val ride =
            fact(
                CardFact.Ride,
                state.rideDuration?.let { durationValue(it, strings) },
                strings.string(R.string.live_update_stat_ride),
            )
        return CardSummary(
            hero,
            fill(listOf(arrival, left), listOf(left, next), listOf(next, ride)),
        )
    }

    /** The hero: the countdown over [label], or a dash over "Waiting for predictions". */
    private inline fun countdown(
        state: LiveUpdateState,
        strings: StringLookup,
        label: () -> String,
    ): CardStat =
        statTime(state.label, strings)?.let { CardStat(CardFact.Countdown, it, label()) }
            ?: CardStat(CardFact.Countdown, null, strings.string(R.string.live_update_wait_unknown))

    /**
     * A candidate for a cell: the fact with its [value], a dash when the value is [unknown] (not
     * known yet), or null when it doesn't apply or the trip doesn't have it.
     */
    private fun fact(
        fact: CardFact,
        value: String?,
        label: String,
        applies: Boolean = true,
        unknown: Boolean = false,
    ): CardStat? =
        when {
            !applies -> null
            value != null -> CardStat(fact, value, label)
            unknown -> CardStat(fact, null, label)
            else -> null
        }

    /**
     * The cells, in order: each takes the first of its candidates that exists and that an earlier
     * cell didn't take. A cell with none is null, and the blanks go last, so a missing fact never
     * leaves a gap before the ones shown.
     */
    private fun fill(vararg cells: List<CardStat?>): List<CardStat?> {
        val used = mutableSetOf<CardFact>()
        val filled = cells.map { candidates ->
            candidates.firstOrNull { it != null && it.fact !in used }?.also { used += it.fact }
        }
        return filled.filterNotNull() + List(filled.count { it == null }) { null }
    }

    /** A count that picks the plural label ("stops left") for a cell without a count. */
    private const val PLURAL_MANY = 2

    /**
     * The countdown as a big number: "6 min", "10:45 PM", or "Now" while boarding or arriving, so
     * the number stays short. The label says what is happening now.
     */
    private fun statTime(label: LiveUpdateLabel, strings: StringLookup): String? =
        when (label) {
            LiveUpdateLabel.Boarding,
            LiveUpdateLabel.Arriving -> strings.string(R.string.live_update_stat_now)
            else -> shortTime(label, strings)
        }

    private fun durationValue(duration: kotlin.time.Duration, strings: StringLookup): String {
        val totalMinutes = duration.inWholeMinutes.toInt().coerceAtLeast(1)
        return if (totalMinutes < 60) {
            strings.string(R.string.live_update_short_minutes, totalMinutes)
        } else {
            strings.string(R.string.live_update_stat_hours, totalMinutes / 60, totalMinutes % 60)
        }
    }

    private fun finishedText(
        reason: FinishReason,
        state: LiveUpdateState,
        strings: StringLookup,
    ): String =
        when (reason) {
            FinishReason.ArrivedDestination ->
                strings.string(
                    R.string.live_update_finished_arrived,
                    state.destinationStopName ?: state.targetStopName,
                )
            FinishReason.DepartedBoarding ->
                strings.string(R.string.live_update_finished_departed, state.boardingStopName)
            FinishReason.TripEnded -> strings.string(R.string.live_update_finished_trip_ended)
            FinishReason.Cancelled ->
                strings.string(R.string.live_update_finished_cancelled, state.targetStopName)
            FinishReason.BoardingAlreadyPassed ->
                strings.string(R.string.live_update_finished_already_passed, state.boardingStopName)
        }
}
