package com.mbta.tid.mbta_app.android.liveUpdate

import com.mbta.tid.mbta_app.network.PhoenixChannel
import com.mbta.tid.mbta_app.network.PhoenixMessage
import com.mbta.tid.mbta_app.network.PhoenixPush
import com.mbta.tid.mbta_app.network.PhoenixPushStatus
import com.mbta.tid.mbta_app.network.PhoenixSocket

/** A socket that records the topics joined on it, and whether it is attached. Nothing replies. */
internal class RecordingPhoenixSocket : PhoenixSocket {
    val topics = mutableListOf<String>()
    var attached = false
        private set

    var attaches = 0
        private set

    override fun onAttach(callback: () -> Unit): String = "attach"

    override fun onDetach(callback: () -> Unit): String = "detach"

    override fun onError(callback: (Throwable, String) -> Unit) {}

    override fun attach() {
        attached = true
        attaches++
    }

    override fun detach() {
        attached = false
    }

    override fun getChannel(topic: String, params: Map<String, Any>): PhoenixChannel {
        synchronized(topics) { topics += topic }
        return SilentChannel
    }

    fun joined(prefix: String): List<String> =
        synchronized(topics) { topics.filter { it.startsWith(prefix) } }

    private object SilentPush : PhoenixPush {
        override fun receive(
            status: PhoenixPushStatus,
            callback: (PhoenixMessage) -> Unit,
        ): PhoenixPush = this
    }

    private object SilentChannel : PhoenixChannel {
        override fun onEvent(event: String, callback: (PhoenixMessage) -> Unit) {}

        override fun onFailure(callback: (message: PhoenixMessage) -> Unit) {}

        override fun onDetach(callback: (PhoenixMessage) -> Unit) {}

        override fun attach(): PhoenixPush = SilentPush

        override fun detach(): PhoenixPush = SilentPush
    }
}
