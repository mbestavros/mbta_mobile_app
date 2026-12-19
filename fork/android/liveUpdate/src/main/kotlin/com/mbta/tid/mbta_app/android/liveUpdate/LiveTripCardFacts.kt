package com.mbta.tid.mbta_app.android.liveUpdate

import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.liveUpdate.JourneyStage.Riding
import com.mbta.tid.mbta_app.android.liveUpdate.JourneyStage.WaitingNoDestination
import com.mbta.tid.mbta_app.android.liveUpdate.JourneyStage.WaitingWithDestination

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

/** Where the rider is in the trip. Each [CardFactSpec] says how much it matters at each stage. */
enum class JourneyStage {
    WaitingNoDestination,
    WaitingWithDestination,
    /** Riding always has a destination: without one, the trip ends when the vehicle leaves. */
    Riding;

    companion object {
        /** The stage of a trip that is under way, or null for a finished one. */
        fun of(state: LiveUpdateState): JourneyStage? =
            when (state.phase) {
                is LiveUpdatePhase.Finished -> null
                LiveUpdatePhase.Riding -> Riding
                LiveUpdatePhase.Waiting ->
                    if (state.destinationStopName == null) WaitingNoDestination
                    else WaitingWithDestination
            }
    }
}

/** The card's lines: one big primary fact, and a row of [CardSummary.SECONDARY] smaller ones. */
enum class CardLine {
    Primary,
    Secondary,
}

/**
 * One of the card's facts: [value] ("6 min") and its [labels] ("until boarding at Harvard", "until
 * boarding"), longest first. The card shows the longest label that fits on one line, and screen
 * readers hear the first. A null [value] is a fact the trip will have but doesn't yet: the card
 * shows a dash.
 */
data class CardStat(val fact: CardFact, val value: String?, val labels: List<String>) {
    init {
        require(labels.isNotEmpty()) { "$fact has no label" }
    }

    /** The full label. */
    val label: String
        get() = labels.first()
}

/**
 * The card's facts: the [primary] fact and [SECONDARY] [secondary] ones, left to right, each null
 * when there is nothing for it. A finished trip has only a [message].
 */
data class CardSummary(
    val primary: CardStat?,
    val secondary: List<CardStat?>,
    val message: String? = null,
) {
    companion object {
        const val SECONDARY = 2

        fun message(message: String) = CardSummary(null, emptyList(), message)
    }
}

/**
 * A fact the card can show: its [line], its [importance] at each stage (1 is the most important in
 * its line, and a stage that isn't there never shows it), and how to [resolve] it from the trip.
 * [resolve] returns null when the fact doesn't apply right now, including when the primary fact
 * already says the same thing.
 */
class CardFactSpec(
    val fact: CardFact,
    val line: CardLine,
    val importance: Map<JourneyStage, Int>,
    val resolve: (LiveUpdateState, StringLookup) -> CardStat?,
)

/**
 * The trip page card's facts, picked from [catalog]: the most important primary fact, and the
 * [CardSummary.SECONDARY] most important secondary ones, for the trip's stage.
 *
 * To add a fact, add a [CardFact] and a [CardFactSpec] here. Nothing else picks facts.
 */
object CardFacts {
    val catalog: List<CardFactSpec> =
        listOf(
            CardFactSpec(
                CardFact.Countdown,
                CardLine.Primary,
                mapOf(WaitingNoDestination to 1, WaitingWithDestination to 1, Riding to 1),
                ::countdown,
            ),
            CardFactSpec(
                CardFact.StopsAway,
                CardLine.Secondary,
                mapOf(WaitingNoDestination to 1, WaitingWithDestination to 4),
                ::stopsAway,
            ),
            CardFactSpec(
                CardFact.PickDestination,
                CardLine.Secondary,
                mapOf(WaitingNoDestination to 2),
            ) { _, strings ->
                CardStat(
                    CardFact.PickDestination,
                    null,
                    listOf(
                        strings.string(R.string.live_update_stat_tap_to_set),
                        strings.string(R.string.live_update_stat_pick_short),
                    ),
                )
            },
            CardFactSpec(
                CardFact.Leaves,
                CardLine.Secondary,
                mapOf(WaitingNoDestination to 3, WaitingWithDestination to 3),
                ::leaves,
            ),
            CardFactSpec(
                CardFact.Arrival,
                CardLine.Secondary,
                mapOf(WaitingWithDestination to 1, Riding to 1),
                ::arrival,
            ),
            CardFactSpec(
                CardFact.Ride,
                CardLine.Secondary,
                mapOf(WaitingWithDestination to 2, Riding to 4),
                ::ride,
            ),
            CardFactSpec(
                CardFact.StopsLeft,
                CardLine.Secondary,
                mapOf(Riding to 2),
                ::stopsLeft,
            ),
            CardFactSpec(CardFact.NextStop, CardLine.Secondary, mapOf(Riding to 3)) { state, strings
                ->
                // Without a vehicle position there is no next stop, so the slot moves on.
                state.nextStopName?.let {
                    CardStat(
                        CardFact.NextStop,
                        it,
                        listOf(strings.string(R.string.live_update_stat_next)),
                    )
                }
            },
        )

    /**
     * Picks the facts by importance alone, so a fact keeps its slot while it applies, and a dash
     * (not known yet) fills in place when its value arrives. Secondary facts go left to right by
     * importance, and empty slots go last.
     */
    fun summary(state: LiveUpdateState, strings: StringLookup): CardSummary {
        val phase = state.phase
        if (phase is LiveUpdatePhase.Finished) {
            return CardSummary.message(
                LiveUpdateTextFormatter.finishedText(phase.reason, state, strings),
            )
        }
        val stage = JourneyStage.of(state) ?: return CardSummary(null, emptySecondary())
        fun pick(line: CardLine, count: Int): List<CardStat> =
            catalog
                .filter { it.line == line }
                .mapNotNull { spec -> spec.importance[stage]?.let { it to spec } }
                .sortedBy { (importance, _) -> importance }
                .asSequence()
                .mapNotNull { (_, spec) -> spec.resolve(state, strings) }
                .take(count)
                .toList()
        val secondary = pick(CardLine.Secondary, CardSummary.SECONDARY)
        return CardSummary(
            pick(CardLine.Primary, 1).firstOrNull(),
            secondary + List(CardSummary.SECONDARY - secondary.size) { null },
        )
    }

    private fun emptySecondary(): List<CardStat?> = List(CardSummary.SECONDARY) { null }

    /** A count that picks the plural label ("stops left") for a slot without a count. */
    private const val PLURAL_MANY = 2

    /**
     * The fact with its [value], a dash when the value is [unknown] (not known yet), or null when
     * the trip doesn't have it.
     */
    private fun stat(
        fact: CardFact,
        value: String?,
        labels: List<String>,
        unknown: Boolean,
    ): CardStat? =
        when {
            value != null -> CardStat(fact, value, labels)
            unknown -> CardStat(fact, null, labels)
            else -> null
        }

    /** The countdown, or a dash beside "Waiting for predictions". */
    private fun countdown(state: LiveUpdateState, strings: StringLookup): CardStat {
        val value =
            LiveUpdateTextFormatter.statTime(state.label, strings)
                ?: return CardStat(
                    CardFact.Countdown,
                    null,
                    listOf(strings.string(R.string.live_update_wait_unknown)),
                )
        return CardStat(CardFact.Countdown, value, countdownLabels(state, strings))
    }

    private fun countdownLabels(state: LiveUpdateState, strings: StringLookup): List<String> {
        val label = state.label
        if (state.phase == LiveUpdatePhase.Riding) {
            val destination = state.destinationStopName ?: state.targetStopName
            return when (label) {
                LiveUpdateLabel.Arriving ->
                    listOf(
                        strings.string(R.string.live_update_stat_arriving_at, destination),
                        strings.string(R.string.live_update_stat_arriving),
                    )
                is LiveUpdateLabel.ClockTime ->
                    listOf(strings.string(R.string.live_update_stat_at, destination))
                else -> listOf(strings.string(R.string.live_update_stat_to, destination))
            }
        }
        val stop = state.boardingStopName
        return when (label) {
            LiveUpdateLabel.Boarding,
            is LiveUpdateLabel.ClockTime ->
                listOf(
                    strings.string(R.string.live_update_stat_boarding_at, stop),
                    strings.string(R.string.live_update_stat_boarding),
                )
            LiveUpdateLabel.Arriving ->
                listOf(
                    strings.string(R.string.live_update_stat_arriving_at, stop),
                    strings.string(R.string.live_update_stat_arriving),
                )
            else ->
                listOf(
                    strings.string(R.string.live_update_stat_until_boarding_at, stop),
                    strings.string(R.string.live_update_stat_until_boarding),
                )
        }
    }

    /**
     * While the vehicle boards or arrives, it is here: no stops away. Without a vehicle position,
     * the count isn't known yet.
     */
    private fun stopsAway(state: LiveUpdateState, strings: StringLookup): CardStat? {
        val label = state.label
        if (label == LiveUpdateLabel.Boarding || label == LiveUpdateLabel.Arriving) return null
        if (state.stopsAway == 0) return null
        val count = state.stopsAway?.takeIf { it > 0 }
        return stat(
            CardFact.StopsAway,
            count?.let { strings.string(R.string.live_update_stat_count, it) },
            listOf(strings.plural(R.plurals.live_update_stat_stops_away, count ?: PLURAL_MANY)),
            unknown = state.stopsAway == null,
        )
    }

    /** A clock-time countdown already says when the vehicle leaves. */
    private fun leaves(state: LiveUpdateState, strings: StringLookup): CardStat? {
        if (state.label is LiveUpdateLabel.ClockTime) return null
        return stat(
            CardFact.Leaves,
            state.boardingTime?.let { strings.clockTime(it) },
            listOf(
                strings.string(R.string.live_update_stat_leaves, state.boardingStopName),
                strings.string(R.string.live_update_stat_leaves_short),
            ),
            unknown = state.label == LiveUpdateLabel.Unknown,
        )
    }

    /**
     * While riding, the primary line names the destination, so the label is short. A clock-time
     * countdown is the arrival time, and "Now" while arriving says it too.
     */
    private fun arrival(state: LiveUpdateState, strings: StringLookup): CardStat? {
        val label = state.label
        val riding = state.phase == LiveUpdatePhase.Riding
        if (riding && (label is LiveUpdateLabel.ClockTime || label == LiveUpdateLabel.Arriving)) {
            return null
        }
        val short = strings.string(R.string.live_update_stat_arrival)
        val labels =
            if (riding) listOf(short)
            else
                listOf(
                    strings.string(
                        R.string.live_update_stat_arrive_at,
                        state.destinationStopName ?: state.targetStopName,
                    ),
                    short,
                )
        return stat(
            CardFact.Arrival,
            state.destinationArrival?.let { strings.clockTime(it) },
            labels,
            unknown = label == LiveUpdateLabel.Unknown,
        )
    }

    private fun ride(state: LiveUpdateState, strings: StringLookup): CardStat? =
        stat(
            CardFact.Ride,
            state.rideDuration?.let { LiveUpdateTextFormatter.durationValue(it, strings) },
            listOf(strings.string(R.string.live_update_stat_ride)),
            unknown =
                state.phase == LiveUpdatePhase.Waiting && state.label == LiveUpdateLabel.Unknown,
        )

    private fun stopsLeft(state: LiveUpdateState, strings: StringLookup): CardStat? {
        val count = state.stopsLeft?.coerceAtLeast(0)
        return stat(
            CardFact.StopsLeft,
            count?.let { strings.string(R.string.live_update_stat_count, it) },
            listOf(strings.plural(R.plurals.live_update_stat_stops_left, count ?: PLURAL_MANY)),
            unknown = count == null,
        )
    }
}
