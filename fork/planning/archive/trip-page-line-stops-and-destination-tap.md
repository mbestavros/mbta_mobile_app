# Trip page: line-only stop markers, and picking the destination on upstream's trip list

**Outcome (2026-12-13): implemented as planned, and passed the phone check.** Changes from the
plan:
- The menu's first button says "Set as destination", not "Get off here" (Mark's call after the
  phone test).
- The `LiveTripKoinContractTest` extension for `MapViewModel` was dropped: its trip branch needs a
  network trip shape. `MirroredUpstreamTest` fingerprints `MapViewModel`'s trip layer state,
  `updateMapDisplay` and `MapLayerManager.setLayers` instead.
- The filter is built as JSON and turned into a Mapbox `Expression` only when it is set, since
  `Expression.literal(List)` is internal to Mapbox.
- The phone run hit a native out-of-memory crash, which this work didn't cause. It's followed up in
  `fork/planning/trip-layer-native-oom.md`.

## Context
The fork's trip page (`LiveTripLayer` → `LiveTripScreen` + `LiveTripMap`, in
`fork/android/liveUpdate/src/main/kotlin/com/mbta/tid/mbta_app/android/liveUpdate/`) hosts upstream's
`TripDetailsView` and `HomeMapView` with private view models. Two gaps:

1. **Map markers.** Route lines already show only the trip's shape. Stop markers do not. Upstream's
   `StopLayerGenerator.includeSharedProps` hides off-trip *bus* stops below close zoom in
   `State.TripDetails`, but every rail station in the system still shows.
2. **Destination picking.** It happens in a custom list (`LiveUpdateDestinationSheet.kt`). The list has no
   connections, alerts or track info, and it copies what upstream's trip list already shows, so it can
   drift from upstream.

Both can be done with **zero upstream edits** and no `shared/` changes, so iOS is not affected.

Decisions (from the user): a tap on a stop opens a small action menu. All destination picking moves to the
fork's trip page, and the custom list is deleted. The map filter is always on.

## What I found (hooks)
- **Map:** `LiveTripMap` already passes its own `MapViewModel` to `HomeMapView`. `HomeMapView` gives the
  view model its layer manager through `viewModel.layerManagerInitialized(MapLayerManager(...))`
  (`androidApp/.../map/HomeMapView.kt:222-226`). `MapViewModel` changes stop layers only through
  `IMapLayerManager.addLayers(routes, state, global, palette)`. It calls that on style load and whenever
  `stopLayerGeneratorState` changes, and `state` is `StopLayerGenerator.State.TripDetails(…, tripStops)`
  (`shared/.../viewModel/MapViewModel.kt:380-430, 718-735`). `tripStops` are parent station IDs
  (`TripDetailsViewModel.kt:137`), and they match the stop features' `id` property.
  - `shared`'s `Exp` builders and the `FeatureCollection` constructor are `internal`, so the filter has to be
    built with Mapbox's own `Expression` DSL after `toMapbox()`.
  - `MapLayerManager.map` (the `MapboxMap`) is public. `StopLayerGenerator.createStopLayers` and
    `SymbolLayer.toMapbox()` are already fork dependencies (`LiveUpdateMapPin`).
- **List:** `TripDetailsView(openSheetRoute = …)` is fork-controlled. A tap on any row that is not the
  target calls `openSheetRoute(SheetRoutes.StopOverview(parentStationId))` (`TripDetailsView.kt:86-95`).
  The **target row's tap does not reach it** (`TripStopRow.kt:71-74`). That is fine: the target is the
  boarding stop or the chosen destination. Upstream has no long-press hook. The map's stop-pin tap reaches
  fork code through `HomeMapView(handleStopNavigation = …)`.
- The page already targets the destination (`LiveUpdateDeepLink.tripPageFilter`), so upstream's list
  highlights the chosen destination row. That is the "selected" indicator, for free.
- The layer can open for any phase (`LiveTripLayer.model(activity).open(Opened(request, vehicleId))`). The
  overlay opens it only for `Riding` today (`LiveUpdateOverlay.kt:261-273`).

## Part 1: show only the trip's stops on the map
New file `LiveTripStopFilter.kt`:
- `TripStopsMapViewModel(inner: IMapViewModel) : IMapViewModel by inner`. It overrides only
  `layerManagerInitialized(lm)` to pass `TripStopsLayerManager(lm)`. The delegation forwards any method
  upstream adds later.
- `TripStopsLayerManager(inner: IMapLayerManager) : IMapLayerManager by inner`. It overrides **both**
  `addLayers` overloads, because upstream's first overload calls its second on itself, which would skip the
  decorator. Each override calls `inner.addLayers(...)` and then, when `state is State.TripDetails` with a
  non-empty `tripStops`, runs `applyTripFilter(state, palette)`:
  - Build `StopLayerGenerator.createStopLayers(palette, state).map { it.toMapbox() }` to get upstream's
    layer IDs and their *generated* filters. Starting from the generated filters, not the live ones, means
    repeated passes never nest.
  - On `Dispatchers.Main`, for each ID, set the live layer's filter to
    `all(generatedFilter ?: literal(true), in(get("id"), literal(tripStops)))`.
  - Before the trip's stops load (`Default` state, or null/empty `tripStops`), it changes nothing, so the
    map looks as it does today.
- A filtered stop is not rendered, so it can't be tapped either (`getStopIdAt` queries rendered features).
  Transfer and alert icons on the trip's own stations stay. They come from the same features.
- In `LiveTripMap`: `val filteredVM = remember(mapVM) { TripStopsMapViewModel(mapVM) }` and pass it to
  `HomeMapView`. Keep `mapVM` for the existing glue calls.

Contracts (add to `UpstreamContract.kt` and the README table):
- `HomeMapView` passes a `MapLayerManager`, which gives the `MapboxMap`. Runtime check `trip_stop_filter`
  if the cast fails or a generated layer ID is missing from the style. In that case the map shows all
  markers. Nothing else breaks.
- `MapViewModel` changes stop layers only through `addLayers`, and the state carries `tripStops`. Extend
  `LiveTripKoinContractTest`, which already builds the real `MapViewModel` from upstream's modules: use a
  recording `IMapLayerManager`, call `tripStopsUpdated`, and check that `addLayers` gets
  `State.TripDetails` with those stops.
- `MirroredUpstreamTest`: fingerprint `MapLayerManager.setLayers`. The filter relies on it replacing layers
  only from `addLayers`.

## Part 2: tap a stop on the trip page to pick the destination
**Mapping a tapped station to a destination.** Move `destinationChoices(snapshot, anchor)` out of
`LiveUpdateDestinationSheet.kt` into a new `LiveTripDestination.kt`. Add
`destinationFor(stationId, session): DestinationChoice?`, which returns the first choice after the boarding
stop whose station (`LiveUpdateDeepLink.stationId(choice.stopId, global)`) is `stationId`. It returns null
if the trip is not tracked, the stop is at or before boarding, or the data hasn't loaded. "First after
boarding" settles loop routes that visit a station twice.

**Action menu.** Add `StopActionSheet` (a `ModalBottomSheet`, styled like the current sheet) in
`LiveTripDestination.kt`. It has the stop name as its header, a primary **"Get off here"** button, and
**"View stop details"**. Both are normal buttons with labels, so TalkBack can reach them.

**Wiring (in `LiveTripRoute`, `LiveTripScreen.kt`).** Add `onTapStop(stationId)`:
- If `destinationFor(...)` is non-null, show `StopActionSheet`. "Get off here" calls
  `controller.setDestination(choice.stopId, choice.stopSequence)`. The page's filter already follows the
  session, so the list retargets to the new stop and the map refits.
- Otherwise call `onOpenStop(stationId)` right away, as today. That covers untracked trips and stops before
  boarding or already passed.
- Use it for both `TripDetailsView.openSheetRoute` (through `openedStopId`) and the map's
  `handleStopNavigation`.

**Send all destination picking to the trip page.**
- `LiveUpdateOverlay`: when `showsPicker` is true (station page while waiting, or upstream's trip page of
  the tracked trip), the pill opens the fork's trip page for the tracked trip with
  `LiveTripLayer.model(activity).open(Opened(session.request, vehicleId))` instead of the sheet. Before
  departure, the page targets the boarding stop, and Back returns to stop details.
- The pill on the fork's trip page shows "Tap a stop to choose your destination" when there is no
  destination, and "To <stop>" when there is one, as today. A tap opens a trimmed **tracking sheet**.
- Trim `DestinationSheet` to `TrackingSheet`: the header, the promoted-notification banner, a "Clear
  destination (<stop>)" row only when a destination is set, and "Stop tracking". Delete the stop list,
  `StopRow`, `LoadingRow` and the strings they alone use.
- Strings go in the feature's `src/main/res/values/strings.xml` (en only). iOS needs no string.

## Files
- New: `LiveTripStopFilter.kt`, `LiveTripDestination.kt`.
- Edit: `LiveTripMap.kt`, `LiveTripScreen.kt`, `LiveUpdateOverlay.kt`, `LiveUpdateDestinationSheet.kt`
  (trim, or rename to `LiveUpdateTrackingSheet.kt`), `UpstreamContract.kt`, the feature's `strings.xml`,
  `fork/android/liveUpdate/README.md` (behavior bullets, contract table, phone checklist steps 3/4/8).
- Copy this plan to `fork/planning/trip-page-line-stops-and-destination-tap.md`. When the work is done,
  `git mv` it to the archive.
- No upstream, `shared/` or iOS edits.

## Tests
- `LiveTripDestinationTest`: `destinationFor` covers the first station after boarding, a station at or
  before boarding (null), a loop route that visits a station twice (first after boarding), and an untracked
  trip (null).
- `TripStopsLayerManagerTest`: both `addLayers` overloads delegate. The filter is applied only for
  `TripDetails` with stops. Two passes give the same filter (no nesting). This runs on Robolectric, as
  `LiveUpdateMapPinTest` does.
- `LiveTripScreenTest` (real `TripDetailsView`): a tap on a non-target row calls `onTapStop` with the parent
  station ID, and the target row does not. This guards the list contract.
- Accessibility (Compose UI on Robolectric, as `LiveUpdateOverlayAccessibilityTest`): the action sheet's
  buttons have labels and are enabled. The tracking sheet's "Clear destination" and "Stop tracking" are
  buttons. Update the existing destination-sheet tests for the trimmed sheet.
- Extend `LiveTripKoinContractTest` (the map contract above) and `MirroredUpstreamTest` (fingerprint).

## Verification
1. `./gradlew -I fork/android/fork.init.gradle --quiet --console=plain :androidApp:testStagingDebugUnitTest --tests '*liveUpdate*'`
2. `./gradlew -I fork/android/fork.init.gradle --quiet --console=plain spotlessApply`
3. `fork/android/ci/check.sh` (prod flavor) once before the PR.
4. Phone (`installDevOrangeDebug`):
   - Track a Red Line trip, then open the fork trip page. Only Red Line stations show, other lines'
     stations are gone, and the transfer icons at Park Street and Downtown Crossing stay. Zoom in: off-trip
     bus stops don't show.
   - Tap a later stop and pick "Get off here". The list's highlight moves to that stop, the map refits, and
     the notification shows the arrival time.
   - Tap a stop before the boarding stop: stop details open right away.
   - Tap a stop pin on the map: the same menu opens.
   - From stop details while waiting, tap the pill: the trip page opens. Pick a stop and press Back: you
     return to stop details.
   - Open the tracking sheet from the pill: clear the destination, then stop tracking.
   - TalkBack: the menu and sheet buttons are read with their labels.
