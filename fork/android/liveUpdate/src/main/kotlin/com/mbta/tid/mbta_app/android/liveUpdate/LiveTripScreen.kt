package com.mbta.tid.mbta_app.android.liveUpdate

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mbta.tid.mbta_app.android.ModalRoutes
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.alertDetails.AlertDetailsPage
import com.mbta.tid.mbta_app.android.component.ChannelDebugView
import com.mbta.tid.mbta_app.android.component.DragHandle
import com.mbta.tid.mbta_app.android.component.ErrorBanner
import com.mbta.tid.mbta_app.android.component.ScrollSeparatorColumn
import com.mbta.tid.mbta_app.android.component.sheet.BottomSheetScaffold
import com.mbta.tid.mbta_app.android.component.sheet.SheetValue
import com.mbta.tid.mbta_app.android.component.sheet.rememberBottomSheetScaffoldState
import com.mbta.tid.mbta_app.android.component.sheet.rememberStandardBottomSheetState
import com.mbta.tid.mbta_app.android.pages.ExplainerPage
import com.mbta.tid.mbta_app.android.state.AlertsViewModel
import com.mbta.tid.mbta_app.android.state.getGlobalData
import com.mbta.tid.mbta_app.android.state.subscribeToAlerts
import com.mbta.tid.mbta_app.android.tripDetails.TripDetailsPageHeader
import com.mbta.tid.mbta_app.android.tripDetails.TripDetailsView
import com.mbta.tid.mbta_app.android.util.IsLoadingSheetContents
import com.mbta.tid.mbta_app.android.util.SettingsCache
import com.mbta.tid.mbta_app.android.util.TripRouteAccents
import com.mbta.tid.mbta_app.android.util.fromHex
import com.mbta.tid.mbta_app.android.util.timer
import com.mbta.tid.mbta_app.model.Alert
import com.mbta.tid.mbta_app.model.Direction
import com.mbta.tid.mbta_app.model.ObjectCollectionBuilder
import com.mbta.tid.mbta_app.model.Route
import com.mbta.tid.mbta_app.model.TripDetailsPageFilter
import com.mbta.tid.mbta_app.model.response.AlertsStreamDataResponse
import com.mbta.tid.mbta_app.repositories.ErrorKey
import com.mbta.tid.mbta_app.repositories.IGlobalRepository
import com.mbta.tid.mbta_app.repositories.Settings
import com.mbta.tid.mbta_app.routes.SheetRoutes
import com.mbta.tid.mbta_app.usecases.AlertsUsecase
import com.mbta.tid.mbta_app.utils.NavigationCallbacks
import com.mbta.tid.mbta_app.viewModel.IErrorBannerViewModel
import com.mbta.tid.mbta_app.viewModel.ITripDetailsPageViewModel
import com.mbta.tid.mbta_app.viewModel.ITripDetailsViewModel
import com.mbta.tid.mbta_app.viewModel.TripDetailsPageViewModel
import com.mbta.tid.mbta_app.viewModel.TripDetailsViewModel
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.launch
import org.koin.compose.currentKoinScope
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
import org.koin.core.scope.Scope

/**
 * The trip page of [LiveTripLayer] for the trip it was opened for. While that trip is tracked, the
 * page follows the session: a new destination retargets it, and a new vehicle on the trip is
 * followed.
 */
@Composable
internal fun LiveTripRoute(
    request: LiveUpdateRequest,
    vehicleId: String?,
    onBack: () -> Unit,
    onOpenStop: (String) -> Unit,
    controller: LiveUpdateController = koinInject(),
    globalRepository: IGlobalRepository = koinInject(),
    connection: LiveTripConnection = rememberLiveTripConnection(),
    viewModels: Pair<ITripDetailsViewModel, ITripDetailsPageViewModel> =
        rememberLiveTripViewModels(connection),
) {
    // The page's own socket, attached while the page is resumed, as ContentView does for the app's.
    LifecycleResumeEffect(connection) {
        connection.socket.attach()
        onPauseOrDispose { connection.socket.detach() }
    }

    // The service publishes a session on every prediction. Read only what the page uses, so the
    // page recomposes when the trip's request or vehicle changes, not on every prediction.
    val session = controller.session.collectAsState()
    val tracked by
        remember(request.tripId) {
            derivedStateOf(structuralEqualityPolicy()) {
                session.value
                    ?.takeIf { it.request.tripId == request.tripId }
                    ?.let {
                        Tracked(it.request, LiveUpdateDeepLink.vehicleId(it.request, it.snapshot))
                    }
            }
        }
    val global by globalRepository.state.collectAsState()
    val currentRequest = tracked?.request ?: request

    // Keep the last vehicle known: a vehicle missing from one update must not reload the page.
    // Start from the latest one, so the page doesn't load the intent's vehicle first.
    val latestVehicleId = tracked?.vehicleId
    var currentVehicleId by
        remember(request.tripId) { mutableStateOf(latestVehicleId ?: vehicleId) }
    LaunchedEffect(latestVehicleId) { latestVehicleId?.let { currentVehicleId = it } }

    // The target is a station, which needs the global data. Wait for it, so the page loads once.
    val filter =
        remember(currentRequest, currentVehicleId, global) {
            global?.let { LiveUpdateDeepLink.tripPageFilter(currentRequest, currentVehicleId, it) }
        }

    val (tripDetailsVM, tripDetailsPageVM) = viewModels
    // Upstream's "Hide maps" setting shows the list alone, as on upstream's pages. In a new
    // process the settings load after the first frame. Wait for them, so a hidden map never
    // starts.
    val settingsLoaded = SettingsCache.getNullable() != null
    val hideMaps = SettingsCache.get(Settings.HideMaps)
    if (!settingsLoaded) return
    val mapVM = if (hideMaps) null else rememberLiveTripMapViewModel()

    // A tap on a stop of the tracked trip, in the list or on the map, offers to get off there.
    // Other stops open their details, as upstream's trip page does.
    var stopAction by remember(request.tripId) { mutableStateOf<StopAction?>(null) }
    val onTapStop: (String) -> Unit = { stationId ->
        val choice =
            controller.session.value
                ?.takeIf { it.request.tripId == request.tripId }
                ?.let { destinationFor(stationId, it) }
        if (choice != null) stopAction = StopAction(stationId, choice) else onOpenStop(stationId)
    }

    LiveTripScreen(
        filter,
        onBack = onBack,
        onOpenStop = onTapStop,
        tripDetailsVM = tripDetailsVM,
        tripDetailsPageVM = tripDetailsPageVM,
        map =
            mapVM?.let { vm ->
                { sheetPadding, alerts ->
                    LiveTripMap(filter, sheetPadding, alerts, tripDetailsVM, vm, onTapStop)
                }
            },
        pill = { LiveTripPill(request.tripId, controller) },
    )

    stopAction?.let { action ->
        StopActionSheet(
            action.choice.name,
            onSetDestination = {
                stopAction = null
                controller.setDestination(action.choice.stopId, action.choice.stopSequence)
            },
            onOpenDetails = {
                stopAction = null
                onOpenStop(action.stationId)
            },
            onDismiss = { stopAction = null },
        )
    }
}

/** A tapped stop of the tracked trip, and the destination it would be. */
private data class StopAction(val stationId: String, val choice: DestinationChoice)

/**
 * This page's own trip view models. Upstream's are Koin singletons, which MainActivity's trip page
 * and stop details also use. If this page set their filter, upstream's trip page would show this
 * trip when the rider goes back to it. These live in the layer's ViewModelStore, so they stop when
 * the layer closes.
 */
@Composable
internal fun rememberLiveTripViewModels(
    connection: LiveTripConnection,
): Pair<ITripDetailsViewModel, ITripDetailsPageViewModel> {
    // The scope koinInject uses.
    val koin = currentKoinScope()
    val tripDetailsVM =
        viewModel(key = "liveTrip.tripDetails") { koin.newLiveTripDetailsViewModel(connection) }
    val tripDetailsPageVM =
        viewModel(key = "liveTrip.tripDetailsPage") { TripDetailsPageViewModel(tripDetailsVM) }
    return tripDetailsVM to tripDetailsPageVM
}

/**
 * A trip details view model with the dependencies upstream's Koin module gives its singleton,
 * except the trip predictions and vehicle repositories: those are on the page's own socket
 * ([connection]), so the page never joins a topic that upstream's page joins on the app's socket.
 * The qualifier is checked against upstream's real module by `LiveTripKoinContractTest`.
 *
 * Clearing it leaves its channels. Upstream's view model leaves them only when it handles
 * `setActive(false)`, and its singleton is never cleared. This one is cleared when the layer closes
 * or the activity is destroyed (the app swiped away while the Live Update's service keeps the
 * process), often before it has handled that event.
 */
internal fun Scope.newLiveTripDetailsViewModel(
    connection: LiveTripConnection,
): TripDetailsViewModel {
    val tripPredictions = connection.newTripPredictionsRepository()
    val vehicle = connection.newVehicleRepository()
    return TripDetailsViewModel(
            get(),
            get(),
            tripPredictions,
            get(),
            vehicle,
            get(named("coroutineDispatcherIO")),
        )
        .apply {
            addCloseable {
                tripPredictions.disconnect()
                vehicle.disconnect()
            }
        }
}

/** What the trip page reads from the tracked session. */
private data class Tracked(val request: LiveUpdateRequest, val vehicleId: String?)

/**
 * Upstream's trip page (`TripDetailsPage`), rebuilt around upstream's `TripDetailsView` with this
 * page's own view models. `TripDetailsPage` takes a trip details view model, but its
 * `TripDetailsView` uses the Koin singleton, so it can't be reused as a whole.
 *
 * With a [map], the page is a sheet over it, in upstream's sheet. Without one, it fills the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveTripScreen(
    filter: TripDetailsPageFilter?,
    onBack: () -> Unit,
    onOpenStop: (String) -> Unit,
    tripDetailsVM: ITripDetailsViewModel,
    tripDetailsPageVM: ITripDetailsPageViewModel,
    errorBannerViewModel: IErrorBannerViewModel = koinInject(),
    allAlerts: AlertsStreamDataResponse? = activityAlerts(),
    map: (@Composable (sheetPadding: PaddingValues, AlertsStreamDataResponse?) -> Unit)? = null,
    pill: @Composable () -> Unit = {},
) {
    val now by timer(updateInterval = 5.seconds)
    val global = getGlobalData(ErrorKey(setOf(SheetRoutes.TripDetails::class), "LiveTripScreen"))
    // As upstream's TripDetailsPage.
    tripDetailsPageVM.koinScope = currentKoinScope()
    val pageState by tripDetailsPageVM.models.collectAsState()
    val tripState by tripDetailsVM.models.collectAsState()

    // MainActivity's ContentView, under this layer, opens the app's socket and runs the error
    // banner's checks. The error banner shows only errors for the current page.
    LifecycleResumeEffect(filter) {
        errorBannerViewModel.setSheetRoute(filter?.let { SheetRoutes.TripDetails(it) })
        onPauseOrDispose {}
    }
    LaunchedEffect(allAlerts) { tripDetailsPageVM.setAlerts(allAlerts) }
    LaunchedEffect(filter) { tripDetailsPageVM.setFilter(filter) }
    LaunchedEffect(filter, tripState) {
        tripDetailsPageVM.setContextualTrip(
            filter?.let { tripState.stopList?.contextualTrip(it, global) },
        )
    }
    LaunchedEffect(tripState.awaitingPredictionsAfterBackground) {
        errorBannerViewModel.setIsLoadingWhenPredictionsStale(
            tripState.awaitingPredictionsAfterBackground,
        )
    }

    val route = global?.getRoute(pageState.trip?.routeId ?: filter?.routeId as? Route.Id)
    val accents = route?.let { TripRouteAccents(it) } ?: TripRouteAccents.default
    val direction = pageState.direction
    val navCallbacks =
        NavigationCallbacks(
            onBack = onBack,
            onClose = onBack,
            backButtonPresentation = NavigationCallbacks.BackButtonPresentation.Header,
        )
    var modal by remember { mutableStateOf<ModalRoutes?>(null) }

    fun openAlertDetails(alert: Alert) {
        modal =
            ModalRoutes.AlertDetails(
                alertId = alert.id,
                lineId = null,
                routeIds = listOfNotNull(route?.id),
                stopId = filter?.stopId,
            )
    }

    val pageColor = route?.color?.let { Color.fromHex(it) } ?: colorResource(R.color.fill2)

    // Upstream's sheet gives its content the theme's text color. The route color isn't a theme
    // color, so without this, text that doesn't set its own color (the error banner's) is black,
    // which is invisible on the banner's black card in dark mode.
    val textColor = colorResource(R.color.text)

    @Composable
    fun Page(topInset: Modifier) =
        CompositionLocalProvider(LocalContentColor provides textColor) {
            Column(
                Modifier.fillMaxSize().background(pageColor).then(topInset).padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (route != null && direction != null) {
                    TripDetailsPageHeader(route, direction, navCallbacks)
                } else {
                    CompositionLocalProvider(IsLoadingSheetContents provides true) {
                        TripDetailsPageHeader(
                            route ?: ObjectCollectionBuilder.Single.route(),
                            Direction(
                                stringResource(R.string.loading),
                                stringResource(R.string.loading),
                                0,
                            ),
                            navCallbacks,
                        )
                    }
                }
                ErrorBanner(errorBannerViewModel, Modifier.padding(bottom = 8.dp))
                ChannelDebugView()
                ScrollSeparatorColumn {
                    TripDetailsView(
                        filter,
                        allAlerts = allAlerts,
                        onOpenAlertDetails = ::openAlertDetails,
                        openSheetRoute = { route -> openedStopId(route)?.let(onOpenStop) },
                        openModal = { modal = it },
                        now = now,
                        routeAccents = accents,
                        isTripDetailsPage = true,
                        // Room below the last stop for the pill.
                        modifier =
                            Modifier.padding(horizontal = 10.dp)
                                .navigationBarsPadding()
                                .padding(bottom = PILL_CLEARANCE),
                        tripDetailsVM = tripDetailsVM,
                    )
                }
            }
        }

    Box(Modifier.fillMaxSize()) {
        if (map == null) {
            Page(Modifier.statusBarsPadding())
        } else {
            val scaffoldState =
                rememberBottomSheetScaffoldState(
                    rememberStandardBottomSheetState(SheetValue.Medium),
                )
            val sheetValue = scaffoldState.bottomSheetState.currentValue
            BottomSheetScaffold(
                sheetContent = {
                    // As upstream's sheet: only the full sheet reaches the status bar.
                    Page(
                        if (sheetValue == SheetValue.Large) Modifier.statusBarsPadding()
                        else Modifier,
                    )
                },
                sheetDragHandle = { DragHandle() },
                sheetContainerColor = pageColor,
                scaffoldState = scaffoldState,
            ) { sheetPadding ->
                map(sheetPadding, allAlerts)
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) { pill() }
    }

    modal?.let { current ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        fun close() {
            scope.launch { sheetState.hide() }.invokeOnCompletion { modal = null }
        }
        ModalBottomSheet(
            onDismissRequest = { modal = null },
            modifier = Modifier.fillMaxSize(),
            sheetState = sheetState,
            dragHandle = null,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Box(Modifier.fillMaxSize()) {
                when (current) {
                    is ModalRoutes.AlertDetails ->
                        AlertDetailsPage(
                            current.alertId,
                            current.lineId,
                            current.routeIds,
                            current.stopId,
                            allAlerts,
                            goBack = ::close,
                        )
                    is ModalRoutes.Explainer ->
                        ExplainerPage(current.type, current.routeAccents, goBack = ::close)
                    // The trip page doesn't save favorites.
                    is ModalRoutes.SaveFavorite -> LaunchedEffect(Unit) { modal = null }
                }
            }
        }
    }
}

private val PILL_CLEARANCE = 72.dp

/**
 * The alerts MainActivity's ContentView, under the layer, subscribes to. The layer must not
 * subscribe again: a second `alerts:v3` join on upstream's socket closes the first, so the two
 * channels close each other in turn, and each failure shows upstream's "Error loading data" banner
 * (its error key is for every page). This reads the activity's AlertsViewModel, the instance
 * ContentView's `subscribeToAlerts` connects, keyed as `viewModel` keys it. Outside an activity
 * (tests), it subscribes itself.
 */
@Composable
internal fun activityAlerts(
    alertsUsecase: AlertsUsecase = koinInject(),
): AlertsStreamDataResponse? {
    val activity = LocalActivity.current as? ViewModelStoreOwner
    if (activity == null) return subscribeToAlerts(alertsUsecase)
    val alertsVM: AlertsViewModel =
        viewModel(viewModelStoreOwner = activity, factory = AlertsViewModel.Factory(alertsUsecase))
    return alertsVM.alertFlow.collectAsState().value
}

/**
 * The stop that a tap in the trip list opens, or null. Upstream opens the stop's overview
 * (SheetRoutes.StopOverview) for a tapped stop. This page sends the stop to MainActivity, which
 * owns the stop pages.
 */
internal fun openedStopId(route: SheetRoutes): String? =
    when (route) {
        is SheetRoutes.StopOverview -> route.stopId
        is SheetRoutes.RouteStop -> route.stopId
        else -> null
    }
