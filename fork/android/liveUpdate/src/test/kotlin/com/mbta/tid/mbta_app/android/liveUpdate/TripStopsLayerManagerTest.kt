package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import com.mbta.tid.mbta_app.map.ColorPalette
import com.mbta.tid.mbta_app.map.RouteSourceData
import com.mbta.tid.mbta_app.map.StopLayerGenerator
import com.mbta.tid.mbta_app.map.style.FeatureCollection
import com.mbta.tid.mbta_app.model.ObjectCollectionBuilder
import com.mbta.tid.mbta_app.model.response.GlobalResponse
import com.mbta.tid.mbta_app.model.response.MapFriendlyRouteResponse
import com.mbta.tid.mbta_app.utils.IMapLayerManager
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The trip page's map shows only the trip's stops ([TripStopsLayerManager]). */
// A plain Application: MainApplication needs Firebase, which unit tests don't have.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TripStopsLayerManagerTest {
    private val app
        get() = RuntimeEnvironment.getApplication()

    private val tripStops = listOf("place-alfcl", "place-davis", "place-portr")
    private val tripState = StopLayerGenerator.State.TripDetails("place-davis", null, tripStops)
    private val global = GlobalResponse(ObjectCollectionBuilder("TripStopsLayerManagerTest"))

    @Before
    fun reset() {
        UpstreamContract.resetReported()
    }

    @Test
    fun `nothing is filtered until the trip's stops are known`() = runBlocking {
        val palette = ColorPalette.light
        assertNull(TripStopsLayerManager.tripStopFilters(StopLayerGenerator.State.Default, palette))
        assertNull(
            TripStopsLayerManager.tripStopFilters(
                StopLayerGenerator.State.StopOverview("place-davis"),
                palette,
            ),
        )
        assertNull(
            TripStopsLayerManager.tripStopFilters(
                StopLayerGenerator.State.TripDetails("place-davis", null, null),
                palette,
            ),
        )
        assertNull(
            TripStopsLayerManager.tripStopFilters(
                StopLayerGenerator.State.TripDetails("place-davis", null, emptyList()),
                palette,
            ),
        )
    }

    @Test
    fun `every upstream stop layer keeps its own filter and gains the trip's stops`() =
        runBlocking {
            val upstream = StopLayerGenerator.createStopLayers(ColorPalette.light, tripState)
            val filters = TripStopsLayerManager.tripStopFilters(tripState, ColorPalette.light)

            assertNotNull(filters)
            assertEquals(upstream.map { it.id }.toSet(), filters!!.keys)
            val onTrip = JSONArray(TripStopsLayerManager.onTripExpression(tripStops))
            for (layer in upstream) {
                val filter = JSONArray(filters.getValue(layer.id))
                val own = layer.filter?.toJsonString()
                if (own == null) {
                    assertEquals(onTrip.toString(), filter.toString())
                } else {
                    assertEquals("all", filter.getString(0))
                    assertEquals(JSONArray(own).toString(), filter.getJSONArray(1).toString())
                    assertEquals(onTrip.toString(), filter.getJSONArray(2).toString())
                }
            }
        }

    @Test
    fun `the trip expression matches the stop feature ID against the trip's stops`() {
        val expression = JSONArray(TripStopsLayerManager.onTripExpression(tripStops))

        assertEquals("in", expression.getString(0))
        assertEquals("""["get","id"]""", expression.getJSONArray(1).toString())
        assertEquals(
            """["literal",["place-alfcl","place-davis","place-portr"]]""",
            expression.getJSONArray(2).toString(),
        )
    }

    @Test
    fun `filters built twice are the same, so they never nest`() = runBlocking {
        assertEquals(
            TripStopsLayerManager.tripStopFilters(tripState, ColorPalette.light),
            TripStopsLayerManager.tripStopFilters(tripState, ColorPalette.light),
        )
    }

    @Test
    fun `both addLayers overloads reach upstream's layer manager`() = runBlocking {
        val inner = RecordingLayerManager()
        val manager = TripStopsLayerManager(inner, app)

        manager.addLayers(
            MapFriendlyRouteResponse(emptyList()),
            StopLayerGenerator.State.Default,
            global,
            ColorPalette.light,
        )
        manager.addLayers(emptyList(), StopLayerGenerator.State.Default, global, ColorPalette.light)

        assertEquals(listOf("response", "routes"), inner.calls)
    }

    @Test
    fun `a layer manager without a Mapbox map is reported, and the map shows every stop`() =
        runBlocking {
            val inner = RecordingLayerManager()
            val manager = TripStopsLayerManager(inner, app)

            manager.addLayers(emptyList(), tripState, global, ColorPalette.light)

            assertEquals(listOf("routes"), inner.calls)
            val violations =
                LiveUpdateDiagnostics(app).entries().filter { "contract_violation" in it }
            assertEquals(1, violations.size)
            assertTrue(violations[0].contains("check=${UpstreamContract.TRIP_STOP_FILTER}"))
        }

    private class RecordingLayerManager : IMapLayerManager {
        val calls = mutableListOf<String>()

        override suspend fun addLayers(
            mapFriendlyRouteResponse: MapFriendlyRouteResponse,
            state: StopLayerGenerator.State,
            globalResponse: GlobalResponse,
            colorPalette: ColorPalette,
        ) {
            calls += "response"
        }

        override suspend fun addLayers(
            routes: List<MapFriendlyRouteResponse.RouteWithSegmentedShapes>,
            state: StopLayerGenerator.State,
            globalResponse: GlobalResponse,
            colorPalette: ColorPalette,
        ) {
            calls += "routes"
        }

        override fun resetPuckPosition() {}

        override suspend fun updateRouteSourceData(routeData: List<RouteSourceData>) {}

        override suspend fun updateStopSourceData(stopData: FeatureCollection) {}
    }
}
