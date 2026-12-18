package com.mbta.tid.mbta_app.android.liveUpdate

/**
 * The shape of the Live Update's progress bar, in the units of [LiveUpdateState.progress]. The
 * notification's `ProgressStyle` and the trip page's status card draw the same bar from it.
 */
internal object LiveUpdateProgress {
    /**
     * The bar's segments, in order: up to the boarding stop, then from there to the destination.
     * Without either, one segment spans the bar.
     */
    fun segments(state: LiveUpdateState): List<Int> {
        val boarding = state.boardingPosition
        val destination = state.destinationPosition
        return buildList {
            if (boarding > 0) add(boarding)
            if (destination != null && destination > boarding) add(destination - boarding)
            if (isEmpty()) add(state.progressMax)
        }
    }

    /** The marked points on the bar: the boarding stop and the destination. */
    fun points(state: LiveUpdateState): List<Int> =
        listOfNotNull(
            state.boardingPosition.takeIf { it > 0 },
            state.destinationPosition?.takeIf { it > 0 },
        )

    /** The bar shows the vehicle's mode icon at its position once the vehicle is located. */
    fun showsTracker(state: LiveUpdateState): Boolean =
        state.routeType != null && state.stopsAway != null

    /** The vehicle's position along the bar, 0 to 1. Null when the bar has no length. */
    fun fraction(state: LiveUpdateState): Float? =
        state
            .takeIf { it.progressMax > 0 }
            ?.let { (it.progress.toFloat() / it.progressMax).coerceIn(0f, 1f) }
}
