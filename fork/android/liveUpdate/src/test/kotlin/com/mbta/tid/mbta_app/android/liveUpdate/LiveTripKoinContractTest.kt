package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.viewModelFactory
import com.mbta.tid.mbta_app.AppVariant
import com.mbta.tid.mbta_app.analytics.MockAnalytics
import com.mbta.tid.mbta_app.android.MainApplication
import com.mbta.tid.mbta_app.android.util.SettingsCache
import com.mbta.tid.mbta_app.dependencyInjection.makeNativeModule
import com.mbta.tid.mbta_app.initKoin
import com.mbta.tid.mbta_app.model.Route
import com.mbta.tid.mbta_app.model.TripDetailsPageFilter
import com.mbta.tid.mbta_app.network.NetworkConnectivityMonitor
import com.mbta.tid.mbta_app.network.PhoenixSocket
import com.mbta.tid.mbta_app.repositories.AccessibilityStatusRepository
import com.mbta.tid.mbta_app.repositories.CurrentAppVersionRepository
import com.mbta.tid.mbta_app.repositories.IDebugRepository
import com.mbta.tid.mbta_app.repositories.IErrorBannerStateRepository
import com.mbta.tid.mbta_app.repositories.IGlobalRepository
import com.mbta.tid.mbta_app.viewModel.IErrorBannerViewModel
import com.mbta.tid.mbta_app.viewModel.MapViewModel
import com.mbta.tid.mbta_app.viewModel.TripDetailsViewModel
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.compose.currentKoinScope
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.koin.core.scope.Scope
import org.koin.dsl.koinApplication
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * Builds the trip page's view models from upstream's real Koin modules, as `MainApplication` starts
 * them. The view models take positional `get()` calls and named dispatchers. The compiler checks
 * neither against upstream's module, so a renamed qualifier or a missing definition would only
 * crash the page at runtime. The other tests use hand-built modules, which can't see that.
 */
// A plain Application: MainApplication needs Firebase, which unit tests don't have.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveTripKoinContractTest {
    @get:Rule val compose = createComposeRule()

    private val store = ViewModelStore()

    /** The app's socket, which upstream's pages use. */
    private val appSocket = RecordingPhoenixSocket()

    /** The trip page's own socket. */
    private val pageSocket = RecordingPhoenixSocket()

    /** The page's connection, built from upstream's real modules as in the app. */
    private fun connection(): LiveTripConnection {
        val koinApp = koinApplication {
            modules(LiveTripConnection.modules(GlobalContext.get(), pageSocket))
        }
        return LiveTripConnection(pageSocket, koinApp.koin, koinApp::close)
    }

    @Before
    fun startUpstreamKoin() {
        val context = RuntimeEnvironment.getApplication()
        initKoin(
            AppVariant.Staging,
            listOf(
                makeNativeModule(
                    AccessibilityStatusRepository(context),
                    MockAnalytics(),
                    CurrentAppVersionRepository("0.0.0"),
                    NetworkConnectivityMonitor(context),
                    appSocket,
                ),
                MainApplication.koinViewModelModule(),
            ),
            context,
        )
    }

    @After
    fun tearDown() {
        store.clear()
        stopKoin()
    }

    private fun <T : ViewModel> build(type: KClass<T>, create: () -> T): T =
        ViewModelProvider(store, viewModelFactory { addInitializer(type) { create() } })[type.java]

    /** The scope the page resolves from, as it gets it. */
    private fun pageScope(): Scope {
        var scope: Scope? = null
        compose.setContent { scope = currentKoinScope() }
        compose.waitForIdle()
        return checkNotNull(scope)
    }

    @Test
    fun `upstream's modules build the page's trip details view model`() {
        val scope = pageScope()

        assertNotNull(
            build(TripDetailsViewModel::class) { scope.newLiveTripDetailsViewModel(connection()) },
        )
    }

    @Test
    fun `the page joins its trip and vehicle channels on its own socket, not the app's`() {
        val scope = pageScope()
        val vm =
            build(TripDetailsViewModel::class) { scope.newLiveTripDetailsViewModel(connection()) }

        vm.setFilters(TripDetailsPageFilter("trip1", "vehicle1", Route.Id("Red"), 0, "stop1", 1))
        vm.setActive(active = true, wasSentToBackground = false)
        // Reading the models starts the view model's logic, as the page's collection does.
        vm.models
        // Its logic runs on Choreographer frames, which come only as the paused looper's clock
        // moves. The joins themselves run on the IO dispatcher.
        fun joinedBoth() =
            pageSocket.joined("predictions:trip:").isNotEmpty() &&
                pageSocket.joined("vehicle:id:").isNotEmpty()
        repeat(500) {
            if (joinedBoth()) return@repeat
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
            Thread.sleep(5)
        }

        assertTrue("page socket joined ${pageSocket.topics}", joinedBoth())
        assertEquals(listOf<String>(), appSocket.joined("predictions:trip:"))
        assertEquals(listOf<String>(), appSocket.joined("vehicle:id:"))
    }

    @Test
    fun `upstream's modules build the page's map view model`() {
        val scope = pageScope()

        assertNotNull(build(MapViewModel::class) { scope.newLiveTripMapViewModel() })
    }

    @Test
    fun `upstream's modules have what the page injects`() {
        val koin = GlobalContext.get()

        koin.get<PhoenixSocket>()
        koin.get<IGlobalRepository>()
        koin.get<IErrorBannerViewModel>()
        koin.get<IErrorBannerStateRepository>()
        koin.get<IDebugRepository>()
        koin.get<SettingsCache>()
    }
}
