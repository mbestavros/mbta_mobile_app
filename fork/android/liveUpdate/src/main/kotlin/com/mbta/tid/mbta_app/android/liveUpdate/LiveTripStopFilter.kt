package com.mbta.tid.mbta_app.android.liveUpdate

import android.content.Context
import com.mapbox.bindgen.Value
import com.mapbox.maps.MapboxStyleManager
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mbta.tid.mbta_app.android.map.MapLayerManager
import com.mbta.tid.mbta_app.map.ColorPalette
import com.mbta.tid.mbta_app.map.StopFeaturesBuilder
import com.mbta.tid.mbta_app.map.StopLayerGenerator
import com.mbta.tid.mbta_app.model.response.GlobalResponse
import com.mbta.tid.mbta_app.model.response.MapFriendlyRouteResponse
import com.mbta.tid.mbta_app.utils.IMapLayerManager
import com.mbta.tid.mbta_app.viewModel.IMapViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * The trip page's map view model, as [HomeMapView][com.mbta.tid.mbta_app.android.map.HomeMapView]
 * sees it. It hands the view model a [TripStopsLayerManager] instead of upstream's layer manager,
 * so the map shows only the trip's stops. Everything else goes to [inner].
 */
internal class TripStopsMapViewModel(
    private val inner: IMapViewModel,
    private val context: Context,
) : IMapViewModel by inner {
    override fun layerManagerInitialized(layerManager: IMapLayerManager) =
        inner.layerManagerInitialized(TripStopsLayerManager(layerManager, context))
}

/**
 * Upstream's layer manager, with the stop markers limited to the trip's stops.
 *
 * Upstream draws every station on the trip page and hides only bus stops off the trip. Its
 * `MapViewModel` changes the stop layers only through [addLayers], with the trip's parent station
 * IDs in `StopLayerGenerator.State.TripDetails.tripStops`. After each call, this adds "the stop is
 * on the trip" to each stop layer's filter. It starts from upstream's generated filter, not the
 * live one, so repeated calls never nest. Until the trip's stops load, the map is upstream's.
 *
 * A filtered stop isn't drawn, so it can't be tapped either. The trip's own stations keep their
 * transfer and alert icons.
 *
 * If upstream changes how it hands over the map or names its layers, this reports
 * [UpstreamContract.TRIP_STOP_FILTER] and the map shows every stop, as upstream does.
 */
internal class TripStopsLayerManager(
    private val inner: IMapLayerManager,
    private val context: Context,
) : IMapLayerManager by inner {

    // Upstream's first overload calls the second on itself, which would skip this class.
    override suspend fun addLayers(
        mapFriendlyRouteResponse: MapFriendlyRouteResponse,
        state: StopLayerGenerator.State,
        globalResponse: GlobalResponse,
        colorPalette: ColorPalette,
    ) {
        inner.addLayers(mapFriendlyRouteResponse, state, globalResponse, colorPalette)
        applyTripFilter(state, colorPalette)
    }

    override suspend fun addLayers(
        routes: List<MapFriendlyRouteResponse.RouteWithSegmentedShapes>,
        state: StopLayerGenerator.State,
        globalResponse: GlobalResponse,
        colorPalette: ColorPalette,
    ) {
        inner.addLayers(routes, state, globalResponse, colorPalette)
        applyTripFilter(state, colorPalette)
    }

    private suspend fun applyTripFilter(state: StopLayerGenerator.State, palette: ColorPalette) {
        val filters = tripStopFilters(state, palette) ?: return
        val problem =
            when (val manager = inner) {
                is MapLayerManager ->
                    withContext(Dispatchers.Main) { setFilters(manager.map, filters) }
                else -> "the layer manager is ${manager.javaClass.name}, not MapLayerManager"
            }
        if (problem != null) {
            UpstreamContract.report(context, UpstreamContract.TRIP_STOP_FILTER, problem)
        }
    }

    companion object {
        /**
         * The filter for each of upstream's stop layers that shows only the trip's stops, as Mapbox
         * expression JSON by layer ID. Null when there is nothing to filter: not a trip, or its
         * stops haven't loaded.
         */
        internal suspend fun tripStopFilters(
            state: StopLayerGenerator.State,
            palette: ColorPalette,
        ): Map<String, String>? {
            if (state !is StopLayerGenerator.State.TripDetails) return null
            val tripStops = state.tripStops?.takeIf { it.isNotEmpty() } ?: return null
            val onTrip = onTripExpression(tripStops)
            return StopLayerGenerator.createStopLayers(palette, state).associate { layer ->
                val upstream = layer.filter?.toJsonString()
                layer.id to
                    if (upstream == null) onTrip
                    else
                        JSONArray()
                            .put("all")
                            .put(JSONArray(upstream))
                            .put(JSONArray(onTrip))
                            .toString()
            }
        }

        /**
         * `["in", ["get", "id"], ["literal", [...stops]]]`. Mapbox's list literal builder is
         * internal, so this is built as JSON.
         */
        internal fun onTripExpression(tripStops: List<String>): String =
            JSONArray()
                .put("in")
                .put(JSONArray().put("get").put(StopFeaturesBuilder.propIdKey.key))
                .put(JSONArray().put("literal").put(JSONArray(tripStops)))
                .toString()

        /** Sets [filters] on the map's layers. Returns what went wrong, or null. */
        internal fun setFilters(
            map: MapboxStyleManager,
            filters: Map<String, String>,
        ): String? {
            val problems = mutableListOf<String>()
            for ((id, filter) in filters) {
                if (!map.styleLayerExists(id)) {
                    problems += "no layer $id"
                    continue
                }
                val result =
                    map.setStyleLayerProperty(id, "filter", Expression.fromRaw(filter) as Value)
                result.error?.let { problems += "filter on $id: $it" }
            }
            return problems.takeIf { it.isNotEmpty() }?.joinToString("; ")
        }
    }
}
