package com.mbta.tid.mbta_app.android.liveUpdate

import android.annotation.SuppressLint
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
import androidx.core.view.ViewCompat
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
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.model.response.GlobalResponse
import com.mbta.tid.mbta_app.repositories.IGlobalRepository
import com.mbta.tid.mbta_app.routes.DeepLinkState
import com.mbta.tid.mbta_app.viewModel.IErrorBannerViewModel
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
 * notification and the tracked-trip bar open it once the rider is aboard. Upstream has no deep link
 * to its own trip page, so the fork hosts upstream's trip view here instead of editing upstream
 * (see [LiveTripScreen]).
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
            startIntent(activity.intent)?.let(model::open)
        }
        activity.addOnNewIntentListener { intent -> read(intent)?.let(model::open) }
    }

    /**
     * What the intent that started MainActivity opens, if anything. A launch from Recents replays
     * the task's first intent, which may be a notification tap from hours ago, so it opens nothing.
     */
    internal fun startIntent(intent: Intent?): Opened? {
        if (intent == null) return null
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        return read(intent)?.copy(coldStart = true)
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
                // Compose's saveable state is keyed by the view's id. Without one, the layer
                // shares upstream's key and its state is never saved.
                id = R.id.live_trip_layer
                setViewCompositionStrategy(
                    ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
                )
                keepTouches(this)
                ViewCompat.setAccessibilityPaneTitle(
                    this,
                    activity.getString(R.string.live_trip_layer_title),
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
     * The layer's ComposeView sits over upstream's in a FrameLayout, which offers a touch that
     * nothing in the layer consumed to the view below. Keep them: with Hide maps on, the gaps
     * between the page's rows would reach upstream's hidden page. The listener runs only for
     * touches no child took, and the layer is gone while no trip is open, so then touches reach
     * upstream's UI. Unlike `isClickable`, it adds no click action for accessibility services.
     */
    @SuppressLint("ClickableViewAccessibility") // It swallows touches; there is no click.
    internal fun keepTouches(layer: View) = layer.setOnTouchListener { _, _ -> true }

    /** Upstream's UI: the content view's first child, under the layer. */
    internal fun upstreamView(activity: MainActivity): View? =
        activity.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)

    /**
     * Upstream's map, under the layer. The layer covers it, so it hides it while fully shown: an
     * invisible MapView releases its surface and stops drawing. It searches only upstream's
     * ComposeView, not the layer's own map.
     */
    internal fun upstreamMapView(activity: MainActivity): View? =
        upstreamView(activity)?.let(LiveUpdateMapPin::findMapView)

    /**
     * Hides [upstream] from accessibility services while the layer covers it, so TalkBack can't
     * reach controls a sighted rider can't see. Returns how to restore it.
     */
    internal fun hideFromAccessibility(upstream: View): () -> Unit {
        val before = upstream.importantForAccessibility
        upstream.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        return { upstream.importantForAccessibility = before }
    }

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

    /** Closes the layer, then opens [link] in MainActivity ([deepLink]), under the layer. */
    internal fun leave(
        model: LiveTripLayerModel,
        errorBanner: IErrorBannerViewModel,
        deepLink: MutableStateFlow<DeepLinkState?>,
        link: LiveUpdateDeepLink.Link?,
    ) {
        model.close()
        // The page set the error banner's route to its trip. Upstream sets it only when its own
        // navigation changes, so without a link it would keep the trip, and drop the errors of
        // the page underneath. Null is upstream's state at start: every error shows. Like any
        // route change in upstream, it also clears the current data errors. A link's page sets
        // its own route after this.
        errorBanner.setSheetRoute(null)
        errorBanner.setIsLoadingWhenPredictionsStale(false)
        if (link != null) {
            deepLink.value = link.state
            SentLinks.sent(link)
        }
    }
}

/**
 * Which trip the layer shows, for one MainActivity. It survives rotation and, through the saved
 * state, process death. Each trip's page has its own view models, in [storeOwner] for that trip.
 * They are cleared when that trip's page leaves the composition, unless it is open again: see
 * [releasePage].
 */
internal class LiveTripLayerModel(private val saved: SavedStateHandle) : ViewModel() {
    private val _opened = MutableStateFlow(saved.get<Intent>(KEY)?.let(LiveTripLayer::read))
    val opened: StateFlow<LiveTripLayer.Opened?> = _opened.asStateFlow()

    private val stores = mutableMapOf<String, ViewModelStore>()

    /** The page view models of [tripId]. */
    fun storeOwner(tripId: String): ViewModelStoreOwner {
        val store = stores.getOrPut(tripId) { ViewModelStore() }
        return object : ViewModelStoreOwner {
            override val viewModelStore = store
        }
    }

    fun open(opened: LiveTripLayer.Opened) {
        val current = _opened.value
        // A tap on the notification while the layer is open keeps how it was opened.
        val next = if (current != null) opened.copy(coldStart = current.coldStart) else opened
        _opened.value = next
        saved[KEY] = LiveTripLayer.save(next)
    }

    /**
     * The open trip's tracked request changed, for example to a new destination. Keeps it, so the
     * page after tracking ends, and a restore after process death, use the latest one.
     */
    fun retarget(request: LiveUpdateRequest) {
        val current = _opened.value ?: return
        if (current.request.tripId != request.tripId || current.request == request) return
        open(current.copy(request = request))
    }

    /** Closes the layer. The page's view models stay until it has faded out: see [releasePage]. */
    fun close() {
        _opened.value = null
        saved.remove<Intent>(KEY)
    }

    /**
     * The page of [tripId] left the composition: it faded out, another trip replaced it, or the
     * composition was released or recreated. Clears its view models, unless that trip is open.
     */
    fun releasePage(tripId: String) {
        if (_opened.value?.request?.tripId != tripId) stores.remove(tripId)?.clear()
    }

    /**
     * The page of [tripId] is shown. Clears the view models of every other trip: a page that left
     * while the composition was released (in the background) never got its [releasePage].
     */
    fun pageShown(tripId: String) {
        stores.keys.filter { it != tripId }.forEach { stores.remove(it)?.clear() }
    }

    override fun onCleared() {
        stores.values.forEach { it.clear() }
        stores.clear()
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
    errorBannerViewModel: IErrorBannerViewModel = koinInject(),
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

    fun leave(link: LiveUpdateDeepLink.Link?) =
        LiveTripLayer.leave(model, errorBannerViewModel, activity.deepLinkStateFlow, link)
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

    // Fully shown, the layer covers upstream's UI: stop its map drawing, and hide it from
    // accessibility services. Both come back as soon as the layer starts to fade out.
    if (visibility.isIdle && visibility.currentState) {
        DisposableEffect(activity) {
            val map = LiveTripLayer.upstreamMapView(activity)
            val before = map?.visibility
            map?.visibility = View.INVISIBLE
            val restoreAccessibility =
                LiveTripLayer.upstreamView(activity)?.let(LiveTripLayer::hideFromAccessibility)
            onDispose {
                if (map != null && before != null) map.visibility = before
                restoreAccessibility?.invoke()
            }
        }
    }

    AnimatedVisibility(
        visibleState = visibility,
        enter = fadeIn(tween(FADE_MILLIS)),
        exit = fadeOut(tween(FADE_MILLIS)),
    ) {
        val current = shown ?: return@AnimatedVisibility
        val tripId = current.request.tripId
        // Another trip gets a new page, with its own view models. A page leaves the composition
        // once the fade out ends or another trip replaces it; only then are its view models
        // cleared, so the page never shows without them.
        key(tripId) {
            DisposableEffect(tripId) {
                model.pageShown(tripId)
                onDispose { model.releasePage(tripId) }
            }
            val owner = remember(tripId) { model.storeOwner(tripId) }
            // The page's own lifecycle, destroyed when it leaves: see LiveTripPageLifecycle.
            WithPageLifecycle(tripId) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    LiveTripRoute(
                        current.request,
                        current.vehicleId,
                        onBack = ::back,
                        onOpenStop = { leave(LiveUpdateDeepLink.stopLink(it)) },
                        onRetarget = model::retarget,
                    )
                }
            }
        }
    }
}

private const val FADE_MILLIS = 200
