package com.mbta.tid.mbta_app.android.liveUpdate

import com.mbta.tid.mbta_app.model.TripDetailsPageFilter

/**
 * What [LiveUpdateOverlay] shows and does on [OverlayPage] while [LiveUpdateSession] is tracked. It
 * is pure, so the overlay's rules are unit tested without upstream's view models.
 */
internal data class OverlayDecision(
    /**
     * The trip that "Track this trip" offers, or null to hide the pill. The tracked trip is never
     * offered: its chip already shows.
     */
    val trackFilter: TripDetailsPageFilter?,
    /** Upstream's trip page of the tracked trip is open. */
    val onTrackedTripPage: Boolean,
    /**
     * A tap on the chip opens the fork's trip page, where a tap on a stop picks the destination.
     * Otherwise it returns to the trip (see LiveUpdateDeepLink.target).
     */
    val opensTripPage: Boolean,
    /** The chip's tap picks the destination ("Choose destination" for screen readers). */
    val choosesDestination: Boolean,
    /** The destination station to pin on upstream's trip map, or null for none. */
    val pinStationId: String?,
    /**
     * The tracked-trip chip shows: a trip is tracked and the chip isn't turned off in the fork's
     * settings ([LiveUpdateSettings.SHOW_CHIP]).
     */
    val showsChip: Boolean = false,
) {
    companion object {
        /** @param chipEnabled the chip's setting ([LiveUpdateSettings.SHOW_CHIP]). */
        fun from(
            page: OverlayPage,
            session: LiveUpdateSession?,
            chipEnabled: Boolean = true,
        ): OverlayDecision {
            // An untracked trip on the trip page, or selected on stop details, offers "Track".
            val trackFilter = page.trackableFilter?.takeIf { it.tripId != session?.request?.tripId }
            if (session == null) {
                return OverlayDecision(
                    trackFilter,
                    onTrackedTripPage = false,
                    opensTripPage = false,
                    choosesDestination = false,
                    pinStationId = null,
                )
            }
            val request = session.request
            val global = session.snapshot?.global
            val onTrackedTripPage = page.tripPageOpen && page.pageTripId == request.tripId
            val onStationPage =
                StationPage.isOpen(
                    page.isStopDetails,
                    page.stopDetailsStopId,
                    StationPage.trackedStationIds(request, global),
                    global,
                )
            // Aboard, the trip page is the only page that matters, so the station page offers
            // the way back to it.
            val riding = session.state?.phase is LiveUpdatePhase.Riding
            val opensTripPage = onTrackedTripPage || (onStationPage && !riding)

            // Upstream pins the trip page's target stop. A trip page opened from the notification
            // targets the destination already, so only pin it when the target is another stop.
            val destinationStationId =
                request.destinationStopId?.let { LiveUpdateDeepLink.stationId(it, global) }
            val pageTargetStationId =
                page.pageTargetStopId?.let { LiveUpdateDeepLink.stationId(it, global) }
            return OverlayDecision(
                trackFilter = trackFilter,
                onTrackedTripPage = onTrackedTripPage,
                opensTripPage = opensTripPage,
                choosesDestination = opensTripPage && !request.hasDestination,
                pinStationId =
                    destinationStationId?.takeIf {
                        onTrackedTripPage && it != pageTargetStationId
                    },
                showsChip = chipEnabled,
            )
        }
    }
}
