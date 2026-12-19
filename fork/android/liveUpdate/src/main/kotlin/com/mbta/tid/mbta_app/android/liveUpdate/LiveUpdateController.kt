package com.mbta.tid.mbta_app.android.liveUpdate

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.mbta.tid.mbta_app.model.TripDetailsPageFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The current Live Update, as the service last computed it. */
data class LiveUpdateSession(
    val request: LiveUpdateRequest,
    val snapshot: TrackerSnapshot? = null,
    val anchor: TrackingAnchor? = null,
    val state: LiveUpdateState? = null,
)

/** Starts and stops the Live Update service, and shares its state with the overlay. */
class LiveUpdateController(private val context: Context) {
    private val _session = MutableStateFlow<LiveUpdateSession?>(null)
    val session: StateFlow<LiveUpdateSession?> = _session.asStateFlow()

    /** A track request that waits for the notification permission. */
    private val _pendingPermission = MutableStateFlow<LiveUpdateRequest?>(null)
    val pendingPermission: StateFlow<LiveUpdateRequest?> = _pendingPermission.asStateFlow()

    /** The user tapped "Track this trip". This replaces the current session, if there is one. */
    fun track(filter: TripDetailsPageFilter) {
        if (_session.value?.request?.tripId == filter.tripId) return
        resume(LiveUpdateRequest.from(filter))
    }

    /** Tracks [request], with its destination, unless it is already tracked. */
    fun resume(request: LiveUpdateRequest) {
        if (_session.value?.request == request) return
        if (!LiveUpdateNotification.canPost(context)) {
            _pendingPermission.value = request
            return
        }
        start(request)
    }

    fun onPermissionResult(granted: Boolean) {
        val request = _pendingPermission.value ?: return
        _pendingPermission.value = null
        if (granted) start(request)
    }

    fun setDestination(stopId: String?, stopSequence: Int?) {
        val current = _session.value ?: return
        val request = current.request.withDestination(stopId, stopSequence)
        _session.value = current.copy(request = request)
        send(LiveUpdateService.ACTION_UPDATE, request)
    }

    /**
     * "Stop tracking" on the trip page. The service keeps the session, so [undoStop] can bring it
     * back with its progress. The notification's Stop action doesn't keep it.
     */
    fun stop() {
        send(LiveUpdateService.ACTION_STOP_UNDOABLE, null)
    }

    /**
     * "Stop tracking" in the fork's settings, after a confirmation. Like the notification's Stop.
     */
    fun stopNow() {
        send(LiveUpdateService.ACTION_STOP, null)
    }

    /**
     * "Undo" after [stop]. Restores the stopped session for [request]: the same anchor, boarding
     * time and start time, so a rider who is already aboard keeps tracking. If the service kept
     * nothing, tracking ends.
     */
    fun undoStop(request: LiveUpdateRequest) {
        if (_session.value?.request?.tripId == request.tripId) return
        start(request, LiveUpdateService.ACTION_UNDO_STOP)
    }

    internal fun publish(session: LiveUpdateSession) {
        _session.value = session
    }

    internal fun clear() {
        _session.value = null
    }

    private fun start(request: LiveUpdateRequest, action: String = LiveUpdateService.ACTION_START) {
        _session.value = LiveUpdateSession(request)
        val intent =
            request.writeTo(Intent(context, LiveUpdateService::class.java).setAction(action))
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (e: IllegalStateException) {
            // Starting a foreground service from the background is not allowed. The track tap is
            // a foreground action, so this is not expected.
            Log.w(LIVE_UPDATE_TAG, "Could not start the Live Update service", e)
            _session.value = null
        }
    }

    private fun send(action: String, request: LiveUpdateRequest?) {
        val intent = Intent(context, LiveUpdateService::class.java).setAction(action)
        request?.writeTo(intent)
        try {
            context.startService(intent)
        } catch (e: IllegalStateException) {
            Log.w(LIVE_UPDATE_TAG, "Could not send $action to the Live Update service", e)
        }
    }
}
