package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.mbta.tid.mbta_app.analytics.Analytics
import com.mbta.tid.mbta_app.analytics.MockAnalytics
import com.mbta.tid.mbta_app.android.MyApplicationTheme
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.forkSettings.ForkSettingsActivity
import com.mbta.tid.mbta_app.android.state.subscribeToAlerts
import com.mbta.tid.mbta_app.android.util.SettingsCache
import com.mbta.tid.mbta_app.model.Direction
import com.mbta.tid.mbta_app.model.ErrorBannerState
import com.mbta.tid.mbta_app.model.RouteStopFilter
import com.mbta.tid.mbta_app.model.TripDetailsPageFilter
import com.mbta.tid.mbta_app.model.Vehicle
import com.mbta.tid.mbta_app.model.response.AlertsStreamDataResponse
import com.mbta.tid.mbta_app.model.tripDetailsPage.TripData
import com.mbta.tid.mbta_app.network.MockPhoenixSocket
import com.mbta.tid.mbta_app.network.PhoenixSocket
import com.mbta.tid.mbta_app.repositories.IDebugRepository
import com.mbta.tid.mbta_app.repositories.IErrorBannerStateRepository
import com.mbta.tid.mbta_app.repositories.IGlobalRepository
import com.mbta.tid.mbta_app.repositories.ISentryRepository
import com.mbta.tid.mbta_app.repositories.ITripPredictionsRepository
import com.mbta.tid.mbta_app.repositories.ITripRepository
import com.mbta.tid.mbta_app.repositories.IVehicleRepository
import com.mbta.tid.mbta_app.repositories.MockAlertsRepository
import com.mbta.tid.mbta_app.repositories.MockDebugRepository
import com.mbta.tid.mbta_app.repositories.MockErrorBannerStateRepository
import com.mbta.tid.mbta_app.repositories.MockGlobalRepository
import com.mbta.tid.mbta_app.repositories.MockSentryRepository
import com.mbta.tid.mbta_app.repositories.MockSettingsRepository
import com.mbta.tid.mbta_app.repositories.MockTripPredictionsRepository
import com.mbta.tid.mbta_app.repositories.MockTripRepository
import com.mbta.tid.mbta_app.repositories.MockVehicleRepository
import com.mbta.tid.mbta_app.repositories.Settings
import com.mbta.tid.mbta_app.routes.SheetRoutes
import com.mbta.tid.mbta_app.usecases.AlertsUsecase
import com.mbta.tid.mbta_app.utils.EasternTimeInstant
import com.mbta.tid.mbta_app.viewModel.ErrorBannerViewModel
import com.mbta.tid.mbta_app.viewModel.IErrorBannerViewModel
import com.mbta.tid.mbta_app.viewModel.ITripDetailsPageViewModel
import com.mbta.tid.mbta_app.viewModel.ITripDetailsViewModel
import com.mbta.tid.mbta_app.viewModel.MockErrorBannerViewModel
import com.mbta.tid.mbta_app.viewModel.MockTripDetailsPageViewModel
import com.mbta.tid.mbta_app.viewModel.MockTripDetailsViewModel
import com.mbta.tid.mbta_app.viewModel.TripDetailsPageViewModel
import com.mbta.tid.mbta_app.viewModel.TripDetailsViewModel
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// A plain Application: MainApplication needs Firebase, which unit tests don't have.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveTripScreenTest {
    @get:Rule val compose = createComposeRule()

    private val f = LiveUpdateFixtures()
    private val filter = TripDetailsPageFilter(f.trip.id, "v1", f.route.id, 0, f.stopC.id, 30)

    // Upstream's singletons. This page must not use them.
    private val sharedTripDetailsVM = MockTripDetailsViewModel()
    private val sharedTripDetailsPageVM = MockTripDetailsPageViewModel()

    // Channels the page's own repositories left.
    private val disconnects = mutableListOf<String>()

    @Before
    fun setUpKoin() {
        startKoin {
            modules(
                module {
                    single<IGlobalRepository> { MockGlobalRepository(f.global) }
                    single<IErrorBannerStateRepository> { MockErrorBannerStateRepository() }
                    // No map: these tests don't provide the map's dependencies.
                    single {
                        SettingsCache(MockSettingsRepository(mapOf(Settings.HideMaps to true)))
                    }
                    single<IDebugRepository> { MockDebugRepository() }
                    single { AlertsUsecase(MockAlertsRepository(), get()) }
                    single<PhoenixSocket> { MockPhoenixSocket() }
                    single<IErrorBannerViewModel> { MockErrorBannerViewModel() }
                    single<Analytics> { MockAnalytics() }
                    single<Clock> { Clock.System }
                    single<ISentryRepository> { MockSentryRepository() }
                    // No trip predictions or vehicle repositories: the page's come from its
                    // own connection.
                    factory<ITripRepository> { MockTripRepository() }
                    single(named("coroutineDispatcherIO")) { Dispatchers.Unconfined }
                    single<ITripDetailsViewModel> { sharedTripDetailsVM }
                    single<ITripDetailsPageViewModel> { sharedTripDetailsPageVM }
                },
            )
        }
    }

    @After fun tearDownKoin() = stopKoin()

    private val pageSocket = RecordingPhoenixSocket()

    /** The page's own connection, with mock repositories on [pageSocket]. */
    private fun connection() =
        LiveTripConnection(
            pageSocket,
            koinApplication {
                modules(
                    module {
                        factory<ITripPredictionsRepository> {
                            MockTripPredictionsRepository(
                                onDisconnect = { disconnects += "trip" },
                            )
                        }
                        factory<IVehicleRepository> {
                            MockVehicleRepository(onDisconnect = { disconnects += "vehicle" })
                        }
                    },
                )
            }
                .koin,
        )

    private class Calls {
        val contexts = mutableListOf<TripDetailsViewModel.Context>()
        val tripFilters = mutableListOf<TripDetailsPageFilter?>()
        val pageFilters = mutableListOf<TripDetailsPageFilter?>()
        val sheetRoutes = mutableListOf<SheetRoutes?>()
        val openedStops = mutableListOf<String>()
        var backs = 0
        var foregrounds = 0
    }

    private fun render(
        direction: Direction? = Direction("North", "Alewife", 0),
        map: (@Composable (PaddingValues, AlertsStreamDataResponse?) -> Unit)? = null,
        bannerState: ErrorBannerViewModel.State = ErrorBannerViewModel.State(),
        tripState: TripDetailsViewModel.State = TripDetailsViewModel.State(),
        status: @Composable () -> Unit = {},
    ): Calls {
        val calls = Calls()
        val tripDetailsVM =
            MockTripDetailsViewModel(tripState).apply {
                onSetContext = { calls.contexts += it }
                onSetFilters = { calls.tripFilters += it }
            }
        val pageVM =
            MockTripDetailsPageViewModel(TripDetailsPageViewModel.State(direction, f.trip)).apply {
                onSetFilter = { calls.pageFilters += it }
            }
        val errorBanner =
            object : IErrorBannerViewModel by MockErrorBannerViewModel(bannerState) {
                override fun setSheetRoute(sheetRoute: SheetRoutes?) {
                    calls.sheetRoutes += sheetRoute
                }

                override fun returnFromBackground() {
                    calls.foregrounds++
                }
            }
        compose.setContent {
            MyApplicationTheme {
                LiveTripScreen(
                    filter,
                    onBack = { calls.backs++ },
                    onOpenStop = { calls.openedStops += it },
                    tripDetailsVM = tripDetailsVM,
                    tripDetailsPageVM = pageVM,
                    errorBannerViewModel = errorBanner,
                    allAlerts = null,
                    map = map,
                    status = status,
                )
            }
        }
        compose.waitForIdle()
        return calls
    }

    @Test
    fun `the status slot sits between the header and the stop list, outside the list`() {
        val vehicle = f.vehicle(Vehicle.CurrentStatus.StoppedAt, 10)
        val sinceFixture = EasternTimeInstant.now() - f.now
        val arrivals = (2..5).associate { it * 10 to sinceFixture + (it * 2).minutes }
        val tripState =
            TripDetailsViewModel.State(
                tripData = TripData(filter, f.trip, null, null, vehicle),
                stopList = f.snapshot(vehicle, arrivals).stopList,
                context = TripDetailsViewModel.Context.TripDetails,
            )
        render(
            tripState = tripState,
            status = { Box(Modifier.fillMaxWidth().height(40.dp).testTag("status")) },
        )

        val header =
            compose
                .onAllNodes(isHeading() and hasText("Alewife", substring = true))
                .onFirst()
                .getUnclippedBoundsInRoot()
        val status = compose.onNodeWithTag("status").getUnclippedBoundsInRoot()
        val firstStop = compose.onAllNodesWithText("D").onFirst().getUnclippedBoundsInRoot()
        assertTrue(status.top >= header.bottom)
        assertTrue(firstStop.top >= status.bottom)
        // Outside the scrolling list, which the stops are in.
        val inScroll = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy))
        compose.onAllNodes(hasText("D") and inScroll).onFirst().assertExists()
        compose.onNode(hasTestTag("status") and inScroll).assertDoesNotExist()
    }

    @Test
    fun `with a map, the page is a sheet over it`() {
        var mapShown = false
        val calls =
            render(map = { _, _ -> Box(Modifier.fillMaxSize().testTag("map")) { mapShown = true } })

        assertTrue(mapShown)
        compose.onNodeWithTag("map").assertExists()
        compose.onNodeWithContentDescription("Back").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(1, calls.backs)
        assertEquals(listOf(TripDetailsViewModel.Context.TripDetails), calls.contexts.distinct())
    }

    @Test
    fun `the page shows the trip with its own view models`() {
        val calls = render()

        // Upstream's TripDetailsView runs as on upstream's trip page, with this page's VM.
        assertEquals(listOf(TripDetailsViewModel.Context.TripDetails), calls.contexts.distinct())
        assertEquals(listOf<TripDetailsPageFilter?>(filter), calls.tripFilters.distinct())
        assertEquals(listOf<TripDetailsPageFilter?>(filter), calls.pageFilters.distinct())
    }

    @Test
    fun `the page shows errors for the trip page`() {
        val calls = render()

        assertEquals(listOf<SheetRoutes?>(SheetRoutes.TripDetails(filter)), calls.sheetRoutes)
        // MainActivity's ContentView, under the layer, runs the banner's background checks.
        assertEquals(0, calls.foregrounds)
    }

    @Test
    @Config(qualifiers = "night")
    fun `the error banner's text uses the theme's text color, not black on its black card`() {
        val error = ErrorBannerState.DataError(setOf("m"), setOf("d"), action = {})
        render(
            map = { _, _ -> Box(Modifier.fillMaxSize()) },
            bannerState = ErrorBannerViewModel.State(errorState = error),
        )
        val context = RuntimeEnvironment.getApplication()

        val text = compose.onNodeWithText(context.getString(R.string.error_loading_data))
        text.assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        text.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        assertEquals(
            Color(context.getColor(R.color.text)),
            layouts.single().layoutInput.style.color,
        )
        compose
            .onNodeWithContentDescription(context.getString(R.string.reload_data))
            .assertIsEnabled()
            .assertHasClickAction()
    }

    @Test
    fun `the page reads ContentView's alerts, and doesn't join the alerts channel again`() {
        var connects = 0
        val usecase =
            AlertsUsecase(
                MockAlertsRepository(onConnect = { connects++ }),
                MockGlobalRepository(f.global),
            )
        val layerStore = ViewModelStore()
        var underneath: AlertsStreamDataResponse? = null
        var layer: AlertsStreamDataResponse? = null
        compose.setContent {
            // MainActivity's ContentView, under the layer.
            underneath = subscribeToAlerts(usecase)
            // The layer has its own ViewModelStore.
            val layerOwner = remember {
                object : ViewModelStoreOwner {
                    override val viewModelStore = layerStore
                }
            }
            CompositionLocalProvider(LocalViewModelStoreOwner provides layerOwner) {
                layer = activityAlerts(usecase)
            }
        }
        compose.waitUntil(5_000) { layer != null }
        compose.waitForIdle()

        assertEquals(1, connects)
        assertSame(underneath, layer)
    }

    @Test
    fun `the page loads the trip once, for the latest vehicle, while predictions update`() {
        val controller = LiveUpdateController(RuntimeEnvironment.getApplication())
        // The intent named v1. The train's vehicle is now v2.
        val vehicle = f.vehicle(Vehicle.CurrentStatus.InTransitTo, 40, vehicleId = "v2")
        controller.publish(LiveUpdateSession(f.request, f.snapshot(vehicle)))
        val calls = Calls()
        val tripDetailsVM =
            MockTripDetailsViewModel().apply { onSetFilters = { calls.tripFilters += it } }
        val pageVM =
            MockTripDetailsPageViewModel(TripDetailsPageViewModel.State(null, f.trip)).apply {
                onSetFilter = { calls.pageFilters += it }
            }
        compose.setContent {
            MyApplicationTheme {
                LiveTripRoute(
                    f.request,
                    vehicleId = "v1",
                    onBack = {},
                    onOpenStop = {},
                    controller = controller,
                    connection = connection(),
                    viewModels = tripDetailsVM to pageVM,
                )
            }
        }
        compose.waitForIdle()
        for (minutes in 1..3) {
            controller.publish(
                LiveUpdateSession(f.request, f.snapshot(vehicle, mapOf(50 to minutes.minutes))),
            )
            compose.waitForIdle()
        }

        val expected = LiveUpdateDeepLink.tripPageFilter(f.request, "v2", f.global)
        assertEquals(listOf(expected), calls.pageFilters.filterNotNull())
        assertEquals(listOf(expected), calls.tripFilters.filterNotNull())
    }

    @Test
    fun `after tracking ends, the page stays on the last tracked destination`() {
        val controller = LiveUpdateController(RuntimeEnvironment.getApplication())
        val vehicle = f.vehicle(Vehicle.CurrentStatus.InTransitTo, 20)
        // Opened without a destination. The rider then picked E.
        controller.publish(LiveUpdateSession(f.requestWithDestination, f.snapshot(vehicle)))
        val calls = Calls()
        val retargets = mutableListOf<LiveUpdateRequest>()
        val pageVM =
            MockTripDetailsPageViewModel(TripDetailsPageViewModel.State(null, f.trip)).apply {
                onSetFilter = { calls.pageFilters += it }
            }
        compose.setContent {
            MyApplicationTheme {
                LiveTripRoute(
                    f.request,
                    vehicleId = "v1",
                    onBack = {},
                    onOpenStop = {},
                    onRetarget = { retargets += it },
                    controller = controller,
                    connection = connection(),
                    viewModels = MockTripDetailsViewModel() to pageVM,
                )
            }
        }
        compose.waitForIdle()

        // Stop tracking.
        controller.clear()
        compose.waitForIdle()

        val expected = LiveUpdateDeepLink.tripPageFilter(f.requestWithDestination, "v1", f.global)
        val opened = LiveUpdateDeepLink.tripPageFilter(f.request, "v1", f.global)
        assertTrue(expected != opened)
        assertEquals(listOf(expected), calls.pageFilters.filterNotNull().distinct())
        assertEquals(listOf(f.requestWithDestination), retargets)
    }

    @Test
    fun `a tap on a later stop of the tracked trip offers it as the destination`() {
        val controller = LiveUpdateController(RuntimeEnvironment.getApplication())
        val vehicle = f.vehicle(Vehicle.CurrentStatus.StoppedAt, 10)
        val sinceFixture = EasternTimeInstant.now() - f.now
        val snapshot =
            f.snapshot(vehicle, (2..5).associate { it * 10 to sinceFixture + (it * 2).minutes })
        controller.publish(
            LiveUpdateSession(f.request, snapshot, TrackingAnchor.from(snapshot, f.request)),
        )
        val pageFilter = LiveUpdateDeepLink.tripPageFilter(f.request, "v1", f.global)
        val tripDetailsVM =
            MockTripDetailsViewModel(
                TripDetailsViewModel.State(
                    tripData = TripData(pageFilter, f.trip, null, null, vehicle),
                    stopList = snapshot.stopList,
                    context = TripDetailsViewModel.Context.TripDetails,
                ),
            )
        val pageVM =
            MockTripDetailsPageViewModel(
                TripDetailsPageViewModel.State(Direction("North", "Alewife", 0), f.trip),
            )
        val openedStops = mutableListOf<String>()
        compose.setContent {
            MyApplicationTheme {
                LiveTripRoute(
                    f.request,
                    vehicleId = "v1",
                    onBack = {},
                    onOpenStop = { openedStops += it },
                    controller = controller,
                    connection = connection(),
                    viewModels = tripDetailsVM to pageVM,
                )
            }
        }
        compose.waitForIdle()

        // A later stop opens the menu, not its details. "View stop details" opens them. On this
        // small test screen the row may be off screen, so the row's click action is used.
        tapRow("D")
        compose.waitForIdle()
        assertEquals(emptyList<String>(), openedStops)
        compose
            .onNodeWithText(string(R.string.live_update_stop_details))
            .assertIsEnabled()
            .performClick()
        compose.waitForIdle()
        assertEquals(listOf(f.stopD.id), openedStops)
        assertEquals(null, controller.session.value?.request?.destinationStopId)

        // "Set as destination" sets it as the destination.
        tapRow("D")
        compose.waitForIdle()
        compose
            .onNodeWithText(string(R.string.live_update_stop_set_destination))
            .assertIsEnabled()
            .performClick()
        compose.waitForIdle()

        val request = controller.session.value?.request
        assertEquals(f.stopD.id, request?.destinationStopId)
        assertEquals(40, request?.destinationStopSequence)
    }

    @Test
    fun `Stop tracking keeps the session, and Undo in the snackbar restores it`() {
        val app = RuntimeEnvironment.getApplication()
        val controller = LiveUpdateController(app)
        val request = f.requestWithDestination
        controller.publish(LiveUpdateSession(request))
        compose.setContent {
            MyApplicationTheme {
                LiveTripRoute(
                    request,
                    vehicleId = "v1",
                    onBack = {},
                    onOpenStop = {},
                    controller = controller,
                    connection = connection(),
                    viewModels = MockTripDetailsViewModel() to MockTripDetailsPageViewModel(),
                )
            }
        }
        compose.waitForIdle()
        shadowOf(app).clearStartedServices()

        compose
            .onNodeWithContentDescription(string(R.string.live_update_card_options))
            .performClick()
        compose.onNodeWithText(string(R.string.live_update_card_stop)).performClick()
        compose.waitForIdle()

        // The card's stop asks the service to keep the session for Undo.
        assertEquals(
            LiveUpdateService.ACTION_STOP_UNDOABLE,
            shadowOf(app).nextStartedService?.action,
        )
        // The service ends tracking.
        controller.clear()
        compose.waitUntil(5_000) {
            compose
                .onAllNodesWithText(string(R.string.live_update_stopped))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        compose
            .onNodeWithText(string(R.string.live_update_undo))
            .assertHasClickAction()
            .assertIsEnabled()
            .performClick()
        compose.waitForIdle()

        // Undo restores the kept session instead of starting a new one.
        val undo = shadowOf(app).nextStartedService
        assertEquals(LiveUpdateService.ACTION_UNDO_STOP, undo?.action)
        assertEquals(request, undo?.let { LiveUpdateRequest.readFrom(it) })
        assertEquals(request, controller.session.value?.request)
    }

    private fun tapRow(text: String) {
        compose
            .onAllNodes(hasText(text) and hasClickAction())
            .onFirst()
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun string(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private fun renderStatus(
        session: LiveUpdateSession,
        onStopped: (LiveUpdateRequest) -> Unit = {},
    ) {
        val controller = LiveUpdateController(RuntimeEnvironment.getApplication())
        controller.publish(session)
        compose.setContent {
            MyApplicationTheme { LiveTripStatus(f.request.tripId, controller, onStopped) }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the trip page's status card menu offers to stop tracking and hands back the request`() {
        val stopped = mutableListOf<LiveUpdateRequest>()
        renderStatus(LiveUpdateSession(f.request)) { stopped += it }
        shadowOf(RuntimeEnvironment.getApplication()).clearStartedServices()

        // Stop tracking is in the card's ⋯ menu, not in plain view.
        compose.onNodeWithText(string(R.string.live_update_card_stop)).assertDoesNotExist()
        compose
            .onNodeWithContentDescription(string(R.string.live_update_card_options))
            .assertHasClickAction()
            .performClick()
        compose
            .onNodeWithText(string(R.string.live_update_card_stop))
            .assertHasClickAction()
            .assertIsEnabled()
            .performClick()
        compose.waitForIdle()

        assertEquals(listOf(f.request), stopped)
        assertEquals(
            LiveUpdateService.ACTION_STOP_UNDOABLE,
            shadowOf(RuntimeEnvironment.getApplication()).nextStartedService?.action,
        )
    }

    @Test
    fun `the status card menu opens the fork's settings`() {
        renderStatus(LiveUpdateSession(f.request))
        val app = shadowOf(RuntimeEnvironment.getApplication())
        app.clearNextStartedActivities()

        compose
            .onNodeWithContentDescription(string(R.string.live_update_card_options))
            .performClick()
        compose
            .onNodeWithText(string(R.string.live_update_card_settings))
            .assertHasClickAction()
            .assertIsEnabled()
            .performClick()
        compose.waitForIdle()

        assertEquals(
            ForkSettingsActivity::class.java.name,
            app.nextStartedActivity?.component?.className,
        )
        // The menu closes.
        compose.onNodeWithText(string(R.string.live_update_card_settings)).assertDoesNotExist()
    }

    @Test
    fun `the trip page has no status card once another trip is tracked`() {
        renderStatus(LiveUpdateSession(f.request.copy(tripId = "other")))

        compose
            .onNodeWithContentDescription(string(R.string.live_update_card_options))
            .assertDoesNotExist()
    }

    @Test
    fun `the header names the route and direction and goes back`() {
        val calls = render()

        compose
            .onAllNodes(isHeading() and hasText("Alewife", substring = true))
            .onFirst()
            .assertIsDisplayed()
        compose
            .onNodeWithContentDescription("Back")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        compose.waitForIdle()

        assertEquals(1, calls.backs)
    }

    @Test
    fun `the header still has a working back button while loading`() {
        val calls = render(direction = null)

        compose
            .onNode(
                hasContentDescription("Back") and hasClickAction(),
            )
            .assertIsEnabled()
            .performClick()
        compose.waitForIdle()

        assertEquals(1, calls.backs)
    }

    @Test
    fun `a tap on a stop row reaches the page with its station, and the target row's doesn't`() {
        // The vehicle is at A, and the page targets the boarding stop C. D and E follow it. The
        // page reads the real clock, so the predictions are in the future of the real time.
        val vehicle = f.vehicle(Vehicle.CurrentStatus.StoppedAt, 10)
        val sinceFixture = EasternTimeInstant.now() - f.now
        val arrivals = (2..5).associate { it * 10 to sinceFixture + (it * 2).minutes }
        val tripState =
            TripDetailsViewModel.State(
                tripData = TripData(filter, f.trip, null, null, vehicle),
                stopList = f.snapshot(vehicle, arrivals).stopList,
                context = TripDetailsViewModel.Context.TripDetails,
            )
        val calls = render(tripState = tripState)

        compose.onAllNodesWithText("D").onFirst().performClick()
        compose.waitForIdle()
        assertEquals(listOf(f.stopD.id), calls.openedStops)

        compose.onAllNodesWithText("C").onFirst().performClick()
        compose.waitForIdle()
        assertEquals(listOf(f.stopD.id), calls.openedStops)
    }

    @Test
    fun `a tapped stop opens its stop details`() {
        // Upstream's TripDetailsView opens the stop overview for a tapped stop.
        assertEquals(f.stopC.id, openedStopId(SheetRoutes.StopOverview(f.stopC.id)))
        assertEquals(
            f.stopC.id,
            openedStopId(SheetRoutes.RouteStop(f.stopC.id, RouteStopFilter(f.route.id, 0), null)),
        )
        assertNull(openedStopId(SheetRoutes.TripDetails(filter)))
    }

    @Test
    fun `the page's own socket is attached while the page is shown`() {
        var shown by mutableStateOf(true)
        val connection = connection()
        compose.setContent {
            if (shown) {
                MyApplicationTheme {
                    LiveTripRoute(
                        f.request,
                        vehicleId = "v1",
                        onBack = {},
                        onOpenStop = {},
                        controller = LiveUpdateController(RuntimeEnvironment.getApplication()),
                        connection = connection,
                        viewModels = MockTripDetailsViewModel() to MockTripDetailsPageViewModel(),
                    )
                }
            }
        }
        compose.waitForIdle()
        assertTrue(pageSocket.attached)

        shown = false
        compose.waitForIdle()

        assertFalse(pageSocket.attached)
    }

    @Test
    fun `the page's view models are not upstream's singletons`() {
        var created: Pair<ITripDetailsViewModel, ITripDetailsPageViewModel>? = null
        compose.setContent { created = rememberLiveTripViewModels(connection()) }
        compose.waitForIdle()

        val (tripDetailsVM, pageVM) = checkNotNull(created)
        assertTrue(tripDetailsVM is TripDetailsViewModel)
        assertTrue(pageVM is TripDetailsPageViewModel)
        assertNotSame(sharedTripDetailsVM, tripDetailsVM)
        assertNotSame(sharedTripDetailsPageVM, pageVM)
    }

    @Test
    fun `clearing the page's view models leaves their trip and vehicle channels`() {
        // Cleared before handling setActive(false), as when the activity is destroyed: no page
        // is composed here, so nothing sends it.
        val store = ViewModelStore()
        val owner =
            object : ViewModelStoreOwner {
                override val viewModelStore = store
            }
        compose.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                rememberLiveTripViewModels(connection())
            }
        }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), disconnects)

        store.clear()

        assertEquals(listOf("trip", "vehicle"), disconnects)
    }
}
