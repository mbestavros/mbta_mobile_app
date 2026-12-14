package com.mbta.tid.mbta_app.android.liveUpdate

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.appVariant
import com.mbta.tid.mbta_app.android.phoenix.wrapped
import com.mbta.tid.mbta_app.android.util.decodeMessage
import com.mbta.tid.mbta_app.dependencyInjection.makeNativeModule
import com.mbta.tid.mbta_app.network.PhoenixSocket
import com.mbta.tid.mbta_app.repositories.ErrorKey
import com.mbta.tid.mbta_app.repositories.IDebugRepository
import com.mbta.tid.mbta_app.repositories.IErrorBannerStateRepository
import com.mbta.tid.mbta_app.repositories.ITripPredictionsRepository
import com.mbta.tid.mbta_app.repositories.IVehicleRepository
import com.mbta.tid.mbta_app.routes.SheetRoutes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.launch
import org.koin.compose.getKoin
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.phoenixframework.Socket

/**
 * The trip page's own websocket, and the trip predictions and vehicle repositories on it.
 *
 * Upstream's stop details and trip page join the trip's `predictions:trip:<id>` and
 * `vehicle:id:<id>` topics on the app's socket, and they stay joined under the layer: upstream's UI
 * stays resumed. Two channels with the same topic on one socket close each other. The server ends
 * the earlier join, and upstream's channel code has no close handler, so the loser goes silently
 * stale. On a socket of its own, the page's joins never meet upstream's.
 *
 * Unlike the service's [LiveUpdateConnection], the repositories report to the app's debug and error
 * banner repositories, so the channel debug view and the page's banner work as on upstream's page.
 * The socket keeps upstream's reconnect delays: it is attached only while the page is resumed.
 */
internal class LiveTripConnection(
    val socket: PhoenixSocket,
    private val koin: Koin,
    private val onClose: () -> Unit = {},
) {
    fun newTripPredictionsRepository(): ITripPredictionsRepository = koin.get()

    fun newVehicleRepository(): IVehicleRepository = koin.get()

    fun close() {
        socket.detach()
        onClose()
    }

    companion object {
        fun create(context: Context, globalKoin: Koin): LiveTripConnection {
            val socket =
                Socket(
                        appVariant.socketUrl,
                        params = mapOf("locale" to context.getString(R.string.current_locale)),
                        decode = ::decodeMessage,
                    )
                    .wrapped()
            val koinApp = koinApplication { modules(modules(globalKoin, socket)) }
            return LiveTripConnection(socket, koinApp.koin, koinApp::close)
        }

        /**
         * Upstream's native module on [socket], with the app's own debug and banner repositories.
         */
        internal fun modules(globalKoin: Koin, socket: PhoenixSocket): List<Module> =
            listOf(
                makeNativeModule(
                    globalKoin.get(),
                    globalKoin.get(),
                    globalKoin.get(),
                    globalKoin.get(),
                    socket,
                ),
                module {
                    single<IDebugRepository> { globalKoin.get() }
                    single<IErrorBannerStateRepository> { globalKoin.get() }
                    single<CoroutineDispatcher>(named("coroutineDispatcherIO")) {
                        globalKoin.get(named("coroutineDispatcherIO"))
                    }
                },
            )
    }
}

/**
 * Owns the page's connection in the layer's ViewModelStore, so the socket lives as long as the
 * page's view models. As `ContentView` does for the app's socket, a socket error shows the error
 * banner, whose retry attaches again. The key is the trip page's, so the banner shows it only
 * there.
 */
internal class LiveTripConnectionOwner(
    val connection: LiveTripConnection,
    errorBanner: IErrorBannerStateRepository,
) : ViewModel() {
    init {
        val socket = connection.socket
        socket.onError { error, response ->
            viewModelScope.launch {
                errorBanner.setDataError(SOCKET_ERROR, "$error $response") { socket.attach() }
            }
        }
        socket.onAttach { viewModelScope.launch { errorBanner.clearDataError(SOCKET_ERROR) } }
    }

    override fun onCleared() = connection.close()

    companion object {
        val SOCKET_ERROR = ErrorKey(setOf(SheetRoutes.TripDetails::class), "liveTripSocket")
    }
}

/** The page's connection, in the current ViewModelStore (the layer's). */
@Composable
internal fun rememberLiveTripConnection(): LiveTripConnection {
    val koin = getKoin()
    val context = LocalContext.current.applicationContext
    return viewModel(key = "liveTrip.connection") {
            LiveTripConnectionOwner(LiveTripConnection.create(context, koin), koin.get())
        }
        .connection
}
