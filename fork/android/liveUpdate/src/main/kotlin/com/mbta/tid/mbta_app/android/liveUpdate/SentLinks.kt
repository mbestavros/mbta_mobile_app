package com.mbta.tid.mbta_app.android.liveUpdate

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The last link the fork sent to MainActivity, until the overlay there has checked that upstream
 * opened it. The More page ignores links, so a link can stay pending. The overlay sees upstream's
 * page and decides what to do (see [pendingLinkOutcome]).
 *
 * The tracked-trip bar and the trip page layer ([LiveTripLayer]) send links from inside
 * MainActivity. Both go through here, so one check covers both.
 *
 * MainActivity clears its pending deep link for any intent that isn't `ACTION_VIEW`, the trip
 * page's notification tap included. A link pending then is dropped, and the check counts it as
 * handled. That is rare and harmless: the rider has just asked for the trip page instead.
 */
internal object SentLinks {
    private val _pending = MutableStateFlow<LiveUpdateDeepLink.Link?>(null)
    val pending: StateFlow<LiveUpdateDeepLink.Link?> = _pending.asStateFlow()

    fun sent(link: LiveUpdateDeepLink.Link) {
        _pending.value = link
    }

    /** The overlay checked [link]. A link sent since then stays pending. */
    fun checked(link: LiveUpdateDeepLink.Link) {
        _pending.compareAndSet(link, null)
    }
}
