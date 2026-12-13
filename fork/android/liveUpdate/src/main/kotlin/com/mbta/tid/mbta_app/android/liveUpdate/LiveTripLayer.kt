package com.mbta.tid.mbta_app.android.liveUpdate

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.mbta.tid.mbta_app.android.MainActivity
import com.mbta.tid.mbta_app.android.MyApplicationTheme
import com.mbta.tid.mbta_app.model.response.GlobalResponse
import com.mbta.tid.mbta_app.repositories.IGlobalRepository
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * The fork's trip page for the tracked trip, as a full-screen layer over MainActivity's UI. The
 * notification and the pill open it once the rider is aboard. Upstream has no deep link to its own
 * trip page, so the fork hosts upstream's trip view here instead of editing upstream (see
 * [LiveTripScreen]).
 *
 * A layer in MainActivity, not an activity of its own: MainActivity's ContentView, under the layer,
 * already opens the app's socket, runs the error banner's checks, loads the Mapbox token and starts
 * Sentry, so the page repeats none of it. Back, and the header's back and close buttons, close the
 * layer and show MainActivity as the rider left it. Opened by a notification that started
 * MainActivity, Back opens stop details at the boarding station instead, as Back from upstream's
 * trip page does. A tap on a stop in the list closes the layer and opens that stop's details.
 */
internal object LiveTripLayer {
    /** The notification's intent action. Upstream's MainActivity ignores it (not ACTION_VIEW). */
    const val ACTION_OPEN = "com.mbta.tid.mbta_app.android.liveUpdate.OPEN_TRIP"
    private const val EXTRA_VEHICLE_ID = "liveTrip.vehicleId"
    private const val EXTRA_COLD_START = "liveTrip.coldStart"

    /**
     * The trip the layer shows. [coldStart]: the intent started MainActivity, so there was nothing
     * on screen to go back to.
     */
    data class Opened(
        val request: LiveUpdateRequest,
        val vehicleId: String?,
        val coldStart: Boolean = false,
    )

    /**
     * Opens the trip page of [request] in MainActivity. Also from a notification, so in a new task
     * if needed. MainActivity is the task's root and singleTop, so a running one gets the intent.
     */
    fun intent(context: Context, request: LiveUpdateRequest, vehicleId: String?): Intent =
        write(Intent(context, MainActivity::class.java), Opened(request, vehicleId))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    internal fun read(intent: Intent?): Opened? {
        if (intent?.action != ACTION_OPEN) return null
        val request = LiveUpdateRequest.readFrom(intent) ?: return null
        return Opened(
            request,
            intent.getStringExtra(EXTRA_VEHICLE_ID),
            intent.getBooleanExtra(EXTRA_COLD_START, false),
        )
    }

    private fun write(intent: Intent, opened: Opened): Intent =
        opened.request
            .writeTo(intent.setAction(ACTION_OPEN))
            .putExtra(EXTRA_VEHICLE_ID, opened.vehicleId)
            .putExtra(EXTRA_COLD_START, opened.coldStart)

    fun model(activity: MainActivity): LiveTripLayerModel =
        ViewModelProvider(activity)[LiveTripLayerModel::class.java]

    /**
     * Opens the layer for the intents MainActivity gets. Call once MainActivity is created. A
     * recreated activity restores the layer from its saved state, so only a new one reads the
     * intent that started it.
     */
    fun attach(activity: MainActivity, savedInstanceState: Bundle?) {
        val model = model(activity)
        if (savedInstanceState == null) {
            read(activity.intent)?.let { model.open(it.copy(coldStart = true)) }
        }
        activity.addOnNewIntentListener { intent -> read(intent)?.let(model::open) }
    }

    /** How long the app is in the background before the open layer gives back its memory. */
    internal val RELEASE_AFTER = 30.seconds

    /**
     * The layer's view. It is gone while no trip is open, so touches reach upstream's UI.
     *
     * After [RELEASE_AFTER] in the background, the open layer disposes its composition, which
     * destroys its Mapbox map (about 120 MB). Its view models stay, so on return the page shows its
     * trip at once, and the map loads again. Compose pauses recomposition while the activity is
     * stopped, so removing the map through state would wait for the return; disposing doesn't.
     */
    fun view(activity: MainActivity): ComposeView {
        val model = model(activity)
        val view =
            ComposeView(activity).apply {
                setViewCompositionStrategy(
                    ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
                )
                // The ComposeView itself: LocalView inside is its child AndroidComposeView.
                val layerView = this
                setContent {
                    MyApplicationTheme { LiveTripLayerContent(activity, model, layerView) }
                }
            }
        view.isVisible = model.opened.value != null
        var release: Job? = null
        var released = false
        activity.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP ->
                        release =
                            activity.lifecycleScope.launch {
                                delay(RELEASE_AFTER)
                                if (model.opened.value != null) {
                                    view.disposeComposition()
                                    released = true
                                }
                            }
                    Lifecycle.Event.ON_START -> {
                        release?.cancel()
                        if (released && view.isAttachedToWindow) {
                            released = false
                            view.createComposition()
                        }
                    }
                    else -> {}
                }
            },
        )
        return view
    }

    /**
     * Upstream's map, under the layer. The layer covers it, so it hides it while fully shown: an
     * invisible MapView releases its surface and stops drawing. It searches only upstream's
     * ComposeView, the content view's first child, not the layer's own map.
     */
    internal fun upstreamMapView(activity: MainActivity): View? =
        activity
            .findViewById<ViewGroup>(android.R.id.content)
            ?.getChildAt(0)
            ?.let(LiveUpdateMapPin::findMapView)

    /**
     * Where Back goes: null to show MainActivity as the rider left it. After a cold start there was
     * nothing on screen, so Back opens stop details at the boarding station.
     */
    internal fun backLink(opened: Opened?, global: GlobalResponse?): LiveUpdateDeepLink.Link? =
        if (opened != null && opened.coldStart) {
            LiveUpdateDeepLink.boardingLink(opened.request, global)
        } else {
            null
        }

    internal fun save(opened: Opened): Intent = write(Intent(), opened)
}

/**
 * Which trip the layer shows, for one MainActivity. It survives rotation and, through the saved
 * state, process death. The trip page's own view models live in [storeOwner], which is cleared when
 * the layer closes or opens another trip.
 */
internal class LiveTripLayerModel(private val saved: SavedStateHandle) : ViewModel() {
    private val _opened = MutableStateFlow(saved.get<Intent>(KEY)?.let(LiveTripLayer::read))
    val opened: StateFlow<LiveTripLayer.Opened?> = _opened.asStateFlow()

    private var store = ViewModelStore()
    val storeOwner =
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore
                get() = store
        }

    fun open(opened: LiveTripLayer.Opened) {
        val current = _opened.value
        if (current != null && current.request.tripId != opened.request.tripId) resetStore()
        // A tap on the notification while the layer is open keeps how it was opened.
        val next = if (current != null) opened.copy(coldStart = current.coldStart) else opened
        _opened.value = next
        saved[KEY] = LiveTripLayer.save(next)
    }

    /** Closes the layer. The page's view models stay until it has faded out: see [releasePage]. */
    fun close() {
        _opened.value = null
        saved.remove<Intent>(KEY)
    }

    /** Clears the page's view models once a closed layer has faded out. */
    fun releasePage() {
        if (_opened.value == null) resetStore()
    }

    private fun resetStore() {
        store.clear()
        store = ViewModelStore()
    }

    override fun onCleared() {
        store.clear()
    }

    private companion object {
        const val KEY = "liveTrip.opened"
    }
}

@Composable
private fun LiveTripLayerContent(
    activity: MainActivity,
    model: LiveTripLayerModel,
    layerView: View,
    globalRepository: IGlobalRepository = koinInject(),
) {
    val opened by model.opened.collectAsState()
    // The trip last shown, kept while the closed layer fades out.
    var shown by remember { mutableStateOf(opened) }
    if (opened != null && opened != shown) shown = opened

    // Shown at once when the activity starts with the layer open (no upstream screen flashes).
    val visibility = remember { MutableTransitionState(opened != null) }
    visibility.targetState = opened != null
    val inUse = visibility.currentState || visibility.targetState
    SideEffect { layerView.isVisible = inUse }

    /** Closes the layer, then opens [link] in MainActivity, under the layer. */
    fun leave(link: LiveUpdateDeepLink.Link?) {
        model.close()
        if (link != null) {
            activity.deepLinkStateFlow.value = link.state
            SentLinks.sent(link)
        }
    }
    fun back() {
        val current = model.opened.value ?: return
        leave(LiveTripLayer.backLink(current, globalRepository.state.value))
    }

    if (opened != null) {
        // Back must reach the layer before upstream's handlers, whatever order they were added
        // in: MapAndSheetPage's entrypoint handler finishes the activity, and after a cold start
        // it composes after the layer. Overlay priority runs before the activity's whole
        // dispatcher. Without predictive back (before Android 16 at targetSdk 36), only
        // BackHandler runs, and it wins only if it was added last.
        BackHandler { back() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            DisposableEffect(activity) {
                val callback = OnBackInvokedCallback { back() }
                activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                    callback,
                )
                onDispose {
                    activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
                }
            }
        }
    }

    // Fully shown, the layer covers upstream's map: stop it drawing. It shows again as soon as the
    // layer starts to fade out.
    if (visibility.isIdle && visibility.currentState) {
        DisposableEffect(activity) {
            val map = LiveTripLayer.upstreamMapView(activity)
            val before = map?.visibility
            map?.visibility = View.INVISIBLE
            onDispose { if (map != null && before != null) map.visibility = before }
        }
    }

    AnimatedVisibility(
        visibleState = visibility,
        enter = fadeIn(tween(FADE_MILLIS)),
        exit = fadeOut(tween(FADE_MILLIS)),
    ) {
        val current = shown ?: return@AnimatedVisibility
        // Leaves the composition once the fade out ends; only then are the view models cleared.
        DisposableEffect(Unit) { onDispose { model.releasePage() } }
        CompositionLocalProvider(LocalViewModelStoreOwner provides model.storeOwner) {
            // Another trip gets a new page, with new view models.
            key(current.request.tripId) {
                LiveTripRoute(
                    current.request,
                    current.vehicleId,
                    onBack = ::back,
                    onOpenStop = { leave(LiveUpdateDeepLink.stopLink(it)) },
                )
            }
        }
    }
}

private const val FADE_MILLIS = 200
