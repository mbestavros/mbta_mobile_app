# Live Update

When you track a trip, the app shows an Android Live Update. On Android 16 and later, it
shows on the lock screen and as a chip in the status bar. On earlier versions, it is an ongoing
notification with a progress bar.

- The Live Update shows the time until the vehicle arrives at your stop. The notification header
  shows the ETA. With a destination, it shows the arrival time and the ride time.
- On a trip page, a "Track this trip" pill in that trip's route colors shows at the bottom. Tap it to
  start the Live Update. This is the only way to start one. Follow and a tap on a vehicle on the
  map only open the trip page. If another trip is tracked, a dialog asks first, and the new trip
  replaces it.
- While a trip is tracked, the tracked-trip chip shows on every screen of the app, the pages of
  other trips too (there the "Track this trip" pill sits above it). It can be turned off in the
  fork's settings (see "Settings" below). It is a pill in the tracked
  route's colors, and shows the trip's status as the Live Update does ("4 min to Harvard", "ETA
  6:01 PM · 19 min ride"), with a chevron. The Live Update's progress fills the pill with a darker
  shade of the route color.
  - On upstream's page of the tracked trip, and on stop details for the boarding or destination
    station while you wait, a tap opens the fork's trip page, where you pick the stop. Without a
    destination, its second line says "Choose destination". Back returns to the page you came
    from.
  - On other screens, and on stop details once you are on the vehicle, a tap returns to the trip.
    TalkBack reads what a tap does ("Open trip tracking" or "Choose destination").
- On the fork's trip page, a status card sits under the header, outside the scrolling list, so it
  shows at every sheet height. It leaves out the route, direction and crowding the page shows,
  and shows three facts picked from a catalog (`LiveTripCardFacts.kt`): a primary fact as a
  sentence on its own line ("4 min until boarding at Harvard"), and two secondary facts side by
  side below it. Each fact in the catalog has a line, an importance at each stage of the trip,
  and a rule for when it doesn't apply; the card shows the most important ones. Without a
  destination: stops away and "tap where you get off". With one: the arrival and the ride.
  Riding: the arrival and the stops left, or the stops left and the next stop when the countdown
  is already the arrival time. A label that doesn't fit gives way to a shorter one ("until
  boarding"), and screen readers hear the full one. A dash means a value not known yet, and
  blank slots go last. Below the facts is the notification's progress bar (its segments and points, and the
  vehicle's mode icon as the tracker), with the ⋯ (more) button at its end. Every value and label is
  one line, and each value keeps its full line height when it shrinks to fit, so the card keeps
  one height while the trip is under way. Tap a later stop in upstream's list, or its pin on the map: a menu offers
  "Set as destination" (or "Clear destination" on the current destination) and "View stop
  details". The card's ⋯ button holds "Clear destination" (with a destination), "Stop
  tracking" and "Settings" (the fork's settings screen). While riding, neither offers "Clear destination": without a destination, tracking
  ends once the vehicle has left the boarding stop, so clearing it would end tracking with no
  warning. Tap another stop to change it, or stop tracking. "Stop tracking" shows a snackbar with
  Undo, which restores the stopped session (its boarding stop, destination, ride time and start
  time), so it works aboard too. The page has no bar.
- The bar and the notification open the page for where you are:
  - While you wait for the vehicle, they open stop details for the boarding station with the trip
    selected, so you can also see other departures.
  - After the vehicle leaves the boarding station, you are on it. They open the fork's trip page
    (`LiveTripLayer`, a full-screen layer over `MainActivity`'s content): upstream's map with upstream's trip sheet over it. It targets the
    destination, so upstream's list marks it and the map pins it and fits the vehicle and the
    destination. The map shows only the tracked vehicle, and not your location. With upstream's
    "Hide maps" setting, the list fills the screen. The map shows only the trip's stations and
    stops. While the trip is tracked, the page follows a new destination or vehicle. Back returns
    to where you were in the app. Opened from the notification with the app closed, Back opens
    stop details at the boarding station. A tap on a stop that can't be the destination (at or
    before boarding, already passed, or on a trip that isn't tracked) opens its details.
- If you open the tracked trip's page yourself (it targets the boarding station), the map also
  pins the destination station. The pin stays while you move the map.
- The controls follow Material 3 Expressive in upstream's colors. See "Visual design" below.
- The chip waits until the route is known, then slides in, so it never flashes a default color
  first. Right after "Track this trip", a spinner replaces the chip's badge until the first trip
  data arrives. The overlay is full width; a touch beside the pills hits no Compose node and goes
  on to upstream's UI.
- "Track this trip" shows only after the trip data loads. Some trips show "not available" on
  the trip page because the app can't load them. These trips can't be tracked. If no trip
  data comes in 2 minutes, the Live Update ends with "No data for this trip".
- Without a destination, the Live Update ends when the vehicle leaves your stop. With a destination,
  it ends when the vehicle arrives there.
- Use "Stop" in the notification, or "Stop tracking" in the ⋯ menu of the trip page's status card, to end it. If you swipe it
  away by accident, it comes back and tracking goes on.
- A finished state (left the stop, trip ended, cancelled) must hold across two updates, and 20
  seconds unless it's an arrival, before the Live Update ends. One glitchy vehicle update doesn't
  end it.
- The service judges the connection by socket frames, not trip data. A healthy socket gets a
  heartbeat reply every 30 seconds, so a quiet channel (a trip that leaves in 20 minutes) is left
  alone. A socket silent for 90 seconds (it died while the phone slept, or in a tunnel) is rebuilt.
  The check runs every minute, and also at once when the network comes back and when the screen
  turns on. While nothing gets through, rebuilds back off from 90 seconds up to 10 minutes. The
  socket's own retries back off from 1 to 30 seconds, where upstream's retry every 2 seconds.
- It ends with "Lost connection to this trip" only after 45 minutes without a frame, or when data
  is stale 30 minutes after the trip's last known time. It ends after 3 hours in any case.
- The destination map pin checks its layer every second only while MainActivity is started.
- The session is saved (`LiveUpdateStore`) and the service is sticky. If Android kills the
  process, the service resumes the trip when it restarts. If Android won't let it start in the
  foreground, a "Tap to resume tracking" notification resumes it.
- `LiveUpdateDiagnostics` logs why each session ended or reconnected, and why the process died
  (`ApplicationExitInfo`). Each `finish` entry also has the session's traffic counts
  (`LiveUpdateStats`: minutes, socket frames, prediction and vehicle messages, reconnects,
  notification posts). Use them to judge the radio cost. Read it in the fork's settings (Live
  Update diagnostics, with Share and Clear), with `adb logcat -d -s LiveUpdate:*`, or on a debug build with
  `adb shell run-as com.mbta.tid.mbta_app.staging cat shared_prefs/live_update_diagnostics.xml`.
- The service posts the notification again only when its content changes. Each post also goes to
  connected watches, unless "Show on watch" is off in the fork's settings (`setLocalOnly`). The
  setting is part of the notification's content, so a change posts again at the next update.

## Settings
`LiveUpdateSettings.kt` adds a Live Updates section to the fork's settings screen
(`fork/android/settings/`). `LiveUpdateInitializer` registers it. Values are in the settings
feature's `ForkSettingsStore`.

| Item | What it does |
|---|---|
| Show the tracked trip in the app | On by default. Off: `OverlayDecision.showsChip` is false and the chip doesn't show. "Track this trip" still shows. The notification still opens the trip, but while you wait it opens stop details, and the chip is the only way to the fork's trip page then. So with the chip off, a destination can be picked only after boarding, when the notification opens the trip page. |
| Show on watch | On by default. Off: every Live Update notification is `setLocalOnly`. |
| Notification settings | Android's page for the `live_updates` channel (lock screen, status bar, sound). The fork doesn't copy these. |
| Live Update diagnostics | A page with the `LiveUpdateDiagnostics` log, newest first, selectable, with Share (plain text) and Clear. Clear keeps the last process exit time, so old exits aren't logged again. |
| Stop tracking | Shown only while a trip is tracked. Asks first, then stops like the notification's Stop (no Undo). On a cold start from the launcher shortcut, the controller may not be in Koin yet; the row is left out then, and nothing is tracked anyway. |

## Visual design
The rules the controls follow. The history of how they got here is in
`fork/planning/archive/tracked-trip-bar.md`.

- **No key blue.** It clashes with the route-colored app. Both pills are filled with their
  route's colors, with the route's text color on top, like the route headers of upstream's pages.
  The stop sheet uses upstream's contrast button. The warning's bell uses the text color.
- **The pills.** The chip and "Track this trip" (in the viewed trip's colors, with its badge and
  the live data icon) are stacked and centered, content-hugging, capped at 600 dp, with a 6 dp
  shadow. The chip's progress is a darker fill inside it (black at 14 %), draw-only for screen
  readers. Each pill's layout space opens and closes with it on a spring that doesn't bounce, so
  the Track pill rides with the chip.
- **The status card** is white (`fill3`), like upstream's trip list cards on the route-colored
  page, with 16 dp corners. The primary fact is a sentence: its value in `largeTitleBold` and its
  label in `headline` beside it, on the value's baseline. Below are two `weight(1f)` cells, each
  a `title2Bold` value over a `footnote` label. Secondary text is the text color at 78 % (about
  9:1 in both modes; upstream's `deemphasized` is under 3:1 on black). The empty track is
  `fill1`. The ⋯ button sits at the end of the track row, its touch target overhanging the row.
- **One height.** Every value is one line and shrinks to fit (`TextAutoSize`, down to 18 sp) over
  an invisible placeholder of its full line height. Every label is one line: `FittedLabel` shows
  the longest of its labels that fits, and screen readers hear the first. A dash means "not known
  yet" and keeps its slot, so facts fill in place. The card's height depends only on the font
  scale (`cardStatsKeepOneHeight…` tests, under `GraphicsMode.NATIVE`: legacy graphics fake text
  metrics).
- **The fact catalog** (`LiveTripCardFacts.kt`) picks the card's facts by importance alone, per
  stage (1 is highest; – is never):

  | Fact | Line | No dest | Dest | Riding | Doesn't apply when |
  |---|---|---|---|---|---|
  | Countdown | primary | 1 | 1 | 1 | – |
  | Stops away | secondary | 1 | 4 | – | boarding, arriving, or 0 |
  | Pick destination | secondary | 2 | – | – | – |
  | Leaves | secondary | 3 | 3 | – | the countdown is a clock time |
  | Arrival | secondary | – | 1 | 1 | riding, and the countdown is a clock time or "Now" |
  | Ride | secondary | – | 2 | 4 | no ride time |
  | Stops left | secondary | – | – | 2 | – |
  | Next stop | secondary | – | – | 3 | no vehicle position |

  To add a fact, add a `CardFact` and a `CardFactSpec`. The catalog tests check that each fact
  has one spec, a stage, and an importance no other fact in its line shares at that stage.
- **The progress track** draws the notification's `ProgressStyle` (`LiveUpdateProgress`: the
  same segments, points and tracker rule) in the route color, with the mode icon as the tracker.
  Screen readers skip it: the facts say the same in words.
- **Motion** uses Material 3 Expressive's springs (`ExpressiveMotion`, copied because upstream's
  Material 3 1.4.0 keeps them internal). The pills spring in and morph their width. A new value
  rolls up into place (another fact crossfades), clipped only at the top and bottom. The tracker
  glides along the track. Pills and buttons square off a little while pressed.
- **Icons** are the app's own (`fa_*`, `live_data`, `mode_*`, `more`), not Material icons. The
  Undo snackbar is styled like upstream's toasts (`BarAndToastScaffold`).

## How it connects to the app
The feature does not change upstream. Everything is in this folder:

| Part | How it connects to the app |
|---|---|
| `src/main/AndroidManifest.xml` | The loader adds it to each variant with the variant API |
| `feature.gradle` | Adds `androidx.core` for `ProgressStyle`, and Robolectric and Compose UI test for the unit tests |
| `LiveUpdateInitializer` | A content provider that starts the feature after `Application.onCreate`, and registers the settings section at once |
| `TripPage` | Reads the map and trip details view models to find the open trip page. It uses the trip details `context`, not `following`, which turns off when you move the map. |
| `LiveUpdateOverlayInstaller` | Adds the tracked-trip bar and the "Track this trip" button above `MainActivity`'s content |
| `LiveUpdateDeepLink` | Opens the trip: stop details with the app's stop deep link, as an `ACTION_VIEW` intent to `MainActivity`, or the trip page with a `LiveTripLayer.ACTION_OPEN` intent to `MainActivity` |
| `LiveTripLayer`, `LiveTripScreen` | The fork's trip page, a `ComposeView` added over `MainActivity`'s content by `LiveUpdateOverlayInstaller` and shown while `LiveTripLayerModel.opened` is set. It reads `ACTION_OPEN` intents in `onCreate` (not when replayed from Recents) and through `addOnNewIntentListener`, and keeps the open trip in saved state. It hosts upstream's `TripDetailsView` with its own `TripDetailsViewModel` and `TripDetailsPageViewModel` in a `ViewModelStore` per trip, not the Koin singletons, so upstream's trip page keeps its own trip. A trip's store is cleared when its page leaves the composition (after the 200 ms fade out, or when another trip replaces it), unless that trip is open again. Clearing it also leaves the page's trip and vehicle channels, since upstream leaves them only when its page pauses. The page's trip and vehicle channels are on its own socket (`LiveTripConnection`), attached while the page is resumed: upstream's stop details and trip page, still resumed under the layer, join the same topics on the app's socket, and two joins of one topic on one socket close each other. `MainActivity` and `ContentView` run under it, so the app's socket, error banner backgrounding, Sentry and the Mapbox config are upstream's own. The page reads `ContentView`'s alerts view model rather than joining `alerts:v3` again, which would close `ContentView`'s join and show "Error loading data". While fully shown, the layer hides upstream's UI from accessibility services, and it keeps touches that fall between its controls. Closing it resets the error banner's route to null, so the page underneath gets its errors back. |
| `LiveTripMap` | Upstream's `HomeMapView` with the page's own `MapViewModel`, so MainActivity's map keeps its state. It copies upstream's glue from `ContentView` and `MapAndSheetPage`: the viewport, and the trip details view model's map updates. |
| `LiveTripStopFilter` | `TripStopsMapViewModel` wraps the page's `MapViewModel` so `HomeMapView` gets a `TripStopsLayerManager`. After each `addLayers` with `StopLayerGenerator.State.TripDetails`, it sets each stop layer's filter to upstream's generated filter and the trip's station IDs. Before the trip's stops load, it changes nothing. |
| `LiveTripPageLifecycle` | Each trip page's own `LifecycleOwner`, provided as `LocalLifecycleOwner` around the page. It follows `MainActivity`'s and is destroyed when the page leaves, so whatever waits for ON_DESTROY (Mapbox's view annotations) lets go of the closed page. |
| `LiveTripDestination` | `destinationFor` maps a tapped station to the trip's first visit after boarding that the vehicle hasn't reached, and `StopActionSheet` is the "Set as destination" / "View stop details" menu. `LiveTripRoute` opens it for a tap on a list row or a map pin. |
| `LiveTripStatusCard` | The status card on the fork's trip page: facts (`cardSummary`, from the `LiveTripCardFacts` catalog: a primary sentence and two secondary cells) and the progress track, the promoted-notification warning, and a ⋯ menu with "Clear destination", "Stop tracking" and "Settings". |
| `OverlayDecision` | The overlay's rules as a pure function of the page, the session and the chip setting: which pills show, where a chip tap goes, and the map pin. `LiveUpdateOverlayControls` draws them. |
| `LiveUpdateProgress` | The progress bar's segments, points and tracker rule, shared by the notification's `ProgressStyle` and the status card |
| `ExpressiveMotion` | Material 3 Expressive springs and the press shape morph for the fork's controls |
| `LiveUpdateMapPin` | Adds a Mapbox layer to the map's style for the destination pin |
| `LiveUpdateService` | A foreground service with its own websocket. The app closes its socket in the background. |

The feature uses these upstream APIs. If upstream changes one, the fork does not compile:

- `ITripDetailsViewModel.models` (`context`, `tripData.tripFilter`, `tripData.trip`),
  `IMapViewModel.models` (`LayerState.StopSelected`, `LayerState.TripSelected`,
  `LayerState.Overview`) and `IStopCentricViewModel.models` (`routeData.filteredWith.stopId`, and
  `RouteStopPageFilters.tripFilter` for a trip selected on the route stop page).
- `SheetRoutes.StopOverview` and `SheetRoutes.RouteStop`, upstream's two stop pages since 2.2.3.
  The feature treats both as "stop details". A stop tapped on the trip page opens `StopOverview`.
  Only `RouteStop` can select a trip, so only it offers tracking (`StationPage.trackableFilter`
  requires `TripDetailsViewModel.Context.RouteStop`). If upstream changes which page selects a
  trip, start the port in `TripPage.kt`.
- `makeNativeModule`, `ErrorBannerStateRepository`, `DebugRepository`, and the repository
  interfaces for trips, trip predictions, vehicles and global data.
- `TripDetailsStopList.fromPieces`, `TripDetailsStopList.splitForTarget` and `Stop.resolveParent`.
- `DeepLinkState.Stop`, `DeepLinkState.from` and `GlobalResponse.getLineOrRoute`.
- For the trip page: the `TripDetailsViewModel` and `TripDetailsPageViewModel` constructors, the
  `coroutineDispatcherIO` Koin name, `TripDetailsPageFilter`, `IErrorBannerViewModel.setSheetRoute`,
  `PhoenixSocket.attach`/`detach`, and in `androidApp`: `TripDetailsView`, `TripDetailsPageHeader`,
  `TripRouteAccents`, `ErrorBanner`, `ChannelDebugView`, `ScrollSeparatorColumn`,
  `AlertDetailsPage`, `ExplainerPage`, `ModalRoutes`, `getGlobalData`, `subscribeToAlerts`,
  `timer`, `IsLoadingSheetContents` and `R.string.loading`.
- For its map: the `MapViewModel` constructor, the `coroutineDispatcherDefault` Koin name,
  `IMapViewModel` (`setViewportManager`, `alertsChanged`, `selectedVehicleUpdated`,
  `tripStopsUpdated`), `TripDetailsViewModel.MapUpdate`, and in `androidApp`: `HomeMapView`,
  `ViewportProvider`, `MapDefaults` (`center`, `zoom`) with `Point.toMapbox()`,
  `LocationDataManager`, the `component.sheet`
  `BottomSheetScaffold` and `SheetValue`, `DragHandle`, and `SettingsCache` with `Settings.HideMaps`.
- `StopLayerGenerator.createStopLayers`, `StopLayerGenerator.State.StopOverview` and
  `State.TripDetails`, `StopFeaturesBuilder.stopSourceId` and `propIdKey`, `IMapLayerManager`,
  `MapboxStyleObject.toJsonString`, the `SymbolLayer` style model, `ColorPalette`, and in
  `androidApp`, `SymbolLayer.toMapbox()`, `MapLayerManager.map` and
  `MapLayerManager.puckAnchorLayerId`.
- `TripDetailsStopList.Entry` (`stop`, `stopSequence`) for picking the destination.
- In `androidApp`: `appVariant`, `decodeMessage`, `Socket.wrapped()`, `MainActivity`
  (`deepLinkStateFlow`, `clearDeepLink`), `MyApplicationTheme`, `Typography`,
  `Modifier.haloContainer`, `notificationPermissionState`, `formattedTime()`, `RoutePill`,
  `RoutePillType`, `LiveIcon`, `NavTextButton`, `ButtonDefaults.contrast`, the `R.drawable`
  values `app_icon_monochrome`, `fa_chevron_right`, `fa_bell_filled`, `more` and `mode_*`
  (`mode_bus`, `mode_cr`, `mode_ferry`, `mode_subway`), the `R.color` values `fill1`, `fill2`,
  `fill3`, `text`, `key`, `contrast` and `halo_inverse`, and `R.string.current_locale`.

Prefer `shared/` types and view models over `androidApp` internals. Fork code compiles inside
`:androidApp`, so even its `internal` symbols are reachable, but `androidApp` UI files change most
often upstream. Add an `androidApp` dependency only when `shared/` has no equivalent, and list it
above.

## Upstream contracts
These upstream behaviors are not checked by the compiler. If upstream changes one, the build stays
green and the feature breaks at runtime. `UpstreamContract.kt` is the one place that holds them:
the values copied from upstream, the runtime checks, and an index of where each one is used and
what guards it. Start there when a contract breaks, and add a new contract there too.

| Contract | Guard |
|---|---|
| `MainActivity.handleIntent` opens the `data` URL of an `ACTION_VIEW` intent as a deep link. The notification and the tracked-trip bar rely on it. | `UpstreamContractTest` runs the real `handleIntent` and compares the result with the state the fork built. |
| `TripPage` tells the trip page from stop details by the trip details view model's `context`, which upstream's `TripDetailsView` sets. | `TripDetailsViewContractTest` renders the real `TripDetailsView` both ways. |
| `TripTracker` skips reconnects on parse errors by the start of upstream's message, `SocketError.FAILED_TO_PARSE` ("channel failed to parse"), internal to `shared`. If it changes, parse errors also reconnect, at most once every 10 seconds. | `UpstreamContractTest` reads the constant by reflection. |
| `LiveUpdateMapPin` copies upstream's selected-pin layer, found by the `-selected-pin` ending of its ID. | `LiveUpdateMapPinTest` runs the real `StopLayerGenerator`. At runtime, check `map_pin_layer`. |
| `LiveUpdateMapPin` finds the Mapbox `MapView` in the view tree (Compose's `MapboxMap` hosts it through `AndroidView`), and adds its layer on upstream's stop source, below the puck anchor slot. It checks every second while shown and adds the layer back if the style dropped it. If this breaks, the pin is missing. The rest of the feature still works. | Runtime check `map_pin_not_shown`: 15 checks in a row (about 15 seconds) find no `MapView`, no stop source, no puck anchor layer, or fail to add the layer. |
| `LiveUpdateOverlayInstaller` adds the overlay in a task posted from `onActivityCreated`, and relies on `MainActivity.onCreate` calling `setContent` first. `setContent` reuses a `ComposeView` that is already the first child of the content view, so in the other order the overlay would replace upstream's UI. | Runtime check `overlay_install_order`: the first child of the content view is not upstream's `ComposeView`. If the content view is empty, the installer skips the overlay. |
| Only the map and sheet page handles deep links, on its next frame. The More page ignores them. The tracked-trip bar sets the link, and the fork's trip page sends links for Back from a cold start and for a tapped stop. Both record the link in `SentLinks`. | 1.5 seconds after `MainActivity` shows, the overlay checks a link still pending with `pendingLinkOutcome`. From a screen where the map shows its overview, the More page may be open, so the overlay restarts `MainActivity` with the link as a new task. This drops the saved navigation state and opens the map and sheet page. From any other screen, it is runtime check `deep_link_unhandled`. |
| `LiveTripScreen` rebuilds upstream's `TripDetailsPage` (its `LaunchedEffect`s and layout) around `TripDetailsView`. `TripDetailsView` must use the view model it is given. The app's socket must open only while an activity attaches it, and the error banner shows only errors for the sheet route set with `setSheetRoute`. | `LiveTripScreenTest` renders it with the real `TripDetailsView` and checks the context, the filters, the socket attach and the sheet route. `MirroredUpstreamTest` fingerprints upstream's `TripDetailsPage` and fails when it changes. |
| `LiveTripMap` connects `HomeMapView` to its view model as `ContentView` and `MapAndSheetPage` do: `setViewportManager` before the first `navChanged`, and the trip details `mapUpdates` forwarded to `selectedVehicleUpdated` and `tripStopsUpdated`. If upstream adds a call to that glue, the fork's map lacks it and still compiles. | `LiveTripMapTest` runs the real `HomeMapView` (without Mapbox) and checks the calls and their order. `MirroredUpstreamTest` fingerprints the glue in `ContentView` and `MapAndSheetPage` and fails when it changes. |
| The trip page is a layer over `MainActivity`, so it relies on `MainActivity` being the task's `singleTop` root (a notification tap reaches the running one through `onNewIntent`), on `handleIntent` ignoring intents that are not `ACTION_VIEW` (it only clears the pending deep link), and on `ContentView` attaching the socket and loading the Mapbox config under the layer. | `LiveUpdateDeepLinkIntentTest` checks the manifest's launch mode and the intent. `LiveTripLayerTest` checks reading the intent and the saved state. Run phone step 8's cold start and a rotation. |
| The page builds its view models with positional `get()` calls and the `coroutineDispatcherDefault` and `coroutineDispatcherIO` qualifiers. The compiler checks neither against upstream's Koin module. | `LiveTripKoinContractTest` builds them from upstream's real modules, started as `MainApplication` starts them. |
| Upstream's `TripDetailsView` joins the trip's `predictions:trip:` and `vehicle:id:` channels on every resume, on the app's socket, and its pages stay resumed under the layer. Upstream's socket makes a new client channel for every join, so the page must not join those topics on it. | `LiveTripKoinContractTest` builds the page's view model through `LiveTripConnection` from upstream's real modules and checks that it joins on the page's socket and not the app's. `MirroredUpstreamTest` fingerprints `TripDetailsView`'s `setActive` effects. |
| Upstream sets the error banner's route only when its navigation changes (`MapAndSheetPage`, `LaunchedEffect(currentNavEntry)`), and the banner drops errors for other routes. A null route accepts every error. Closing the layer sets null. | `UpstreamContractTest` runs the real `ErrorBannerStateRepository`. `LiveTripLayerTest` checks that leaving sets null. `MirroredUpstreamTest` fingerprints the upstream effect. |
| The page's `activityAlerts()` gets `ContentView`'s `AlertsViewModel`: `subscribeToAlerts` uses the default key, its factory and the activity as owner. If that changes, the page quietly shows no alerts. | `LiveTripScreenTest` checks one join and the same response. `MirroredUpstreamTest` fingerprints `subscribeToAlerts`. |
| What `MapViewModel.LayerState` (`StopSelected`, `TripSelected`, `Overview`) means on each page, read by `TripPage`, `StationPage` and the overlay. Since 2.2.3, `StopOverview` maps to `StopSelected`, and `RouteStop` to `StopSelected` or, with a trip selected, `TripSelected`. | Not checked against a real `MapViewModel`. The tests build the states by hand. Run phone steps 4, 5 and 8 after a rebase. |
| `LiveTripStopFilter` relies on `HomeMapView` passing a `MapLayerManager`, on `MapViewModel` changing the stop layers only through `IMapLayerManager.addLayers` (with `State.TripDetails` and the trip's stops on the trip page), and on `MapLayerManager.setLayers` replacing layers only from there. If one breaks, the map shows every stop again. Nothing else breaks. | `TripStopsLayerManagerTest` runs the real `StopLayerGenerator`. `MirroredUpstreamTest` fingerprints `MapViewModel`'s trip layer state, `updateMapDisplay` and `setLayers`. At runtime, check `trip_stop_filter`. |
| A tap on a row of upstream's trip list calls `openSheetRoute(SheetRoutes.StopOverview(parentStationId))`, except on the target row, whose tap upstream keeps. The fork picks the destination from it. | `LiveTripScreenTest` taps rows of the real `TripDetailsView`. `MirroredUpstreamTest` fingerprints `TripStopRow`'s and `TripDetailsView`'s tap handlers. |
| Mapbox's Compose `ViewAnnotation` (upstream's vehicle markers) is a `ComposeView` with `DisposeOnViewTreeLifecycleDestroyed`, and Compose's `AndroidView` sets the map view's tree lifecycle owner from `LocalLifecycleOwner`. With MainActivity's owner, each closed page's map stayed until the activity ended (about 200 MB of native memory per close; the app crashed out of memory on 2026-12-13). The page provides its own owner (`LiveTripPageLifecycle`). If either library changes, the leak can come back. | `LiveTripPageLifecycleTest` mimics the annotation in a real `AndroidView` and checks that it outlives the page with MainActivity's owner and is disposed with the page's. Phone: open and close the page 10 times and check `dumpsys meminfo` (see "Known limitations"). |
| `TAB_BAR_HEIGHT` (72 dp) guesses the height of upstream's bottom tab row. The bar sits above it on the map overview. | Not checked. Look at the bar above the tabs after a rebase. |

A runtime check that fails logs an error, adds a `contract_violation check=<name> detail=<why>`
entry to `LiveUpdateDiagnostics`, and on a debuggable build shows a toast. Each check reports once
per process. Find them with `adb logcat -d -s LiveUpdate:E`.

The tests run on every release build and twice a week against upstream main (see "Upstream canary"
in [fork/README.md](../../README.md)).

## Tests
Run the feature tests (the loader must be active, see [fork/README.md](../../README.md)):
```
./gradlew -I fork/android/fork.init.gradle :androidApp:testStagingDebugUnitTest --tests '*liveUpdate*'
```
The Compose UI tests (`LiveUpdateOverlayAccessibilityTest`) run on Robolectric. The first run
downloads Robolectric's Android runtime jar. The Robolectric tests run at the app's `targetSdk`
(no `sdk` in `@Config`). Robolectric's SDK 36 runtime needs Java 21 or later; `.tool-versions` has
Java 25 since upstream 2.2.3. If upstream raises `targetSdk` past what Robolectric supports, pin
`sdk` in `@Config` until Robolectric catches up.

`UpstreamContractTest`, `TripDetailsViewContractTest` and `LiveTripKoinContractTest` run real
upstream code (see "Upstream contracts"). If one fails after a rebase, upstream changed a behavior
the feature relies on: fix the feature, not the test. `UpstreamSelfCheckTest` tests the runtime
checks.

`MirroredUpstreamTest` fingerprints the upstream code that the fork's trip page copies or relies on.
If it fails after a rebase, review the fork code it names, update it if needed, then put the new
fingerprint from the failure message in the test. A comment-only change needs only the new
fingerprint.

`fork/android/ci/check.sh` runs the same tests on the prod flavor (`testProdDebugUnitTest`), as the
release build is prod. Staging is quicker to iterate on and runs the same fork code: the fork has
no flavor-specific sources.

Test on a phone:
1. Follow a trip. Check that no Live Update starts and that "Track this trip" shows. Tap it.
   Check that a status bar chip and a lock screen card show.
2. Check that the Live Update is promoted:
   ```
   adb shell dumpsys notification --noredact | grep -A20 live_updates | grep -i promot
   ```
3. On upstream's trip page, tap "Choose destination". Check that the fork's trip page opens and
   its map shows only this line's stations (transfer icons stay; zoom in: no other bus stops).
   Tap a later stop and pick "Set as destination". Check that the list's highlight moves to it, the map
   refits, the notification changes and its header shows the arrival time and the ride time. Tap
   a stop before the boarding stop: stop details opens at once. Tap a stop pin on the map: the
   same menu opens. Check that the status card's numbers and progress match the notification at
   every sheet height, and with "Hide maps". With TalkBack on, check that the menu's two buttons,
   each of the card's numbers with its label, the ⋯ button ("Tracking options"), and its "Clear
   destination" (with the stop name) and "Stop tracking" items read their labels. At the largest
   font size, check that each of the card's numbers stays on one line (it shrinks to fit), and
   that while boarding or arriving the first number reads "Now". Pick a destination, then clear
   it: the facts change without the card changing height. With a long bus stop name, check
   that the headline shows "until boarding" on one line and TalkBack reads the stop name. While
   riding toward a clock time, check the next stop, and that a long stop name shrinks or ends in
   "…" on one line.
4. Go to Favorites, Nearby and More. Check that the bar shows the trip's status above the tabs.
   Before the vehicle departs, tap it. Check that stop details opens at the boarding station with
   the trip selected. From More, the app restarts its screen first. It must not close. Check that
   the bar now says "Choose destination" and that a tap opens the fork's trip page. Pick a stop,
   press Back, and check that stop details shows again with the bar showing the ETA and ride time.
5. Tap a different vehicle on the map. Check that "Track this trip" shows in that trip's colors, above
   the bar, which still shows the tracked trip. Tap the bar: the tracked trip opens. Go back, tap
   "Track this trip" and confirm. Check that the button goes away, the bar changes to the new trip
   and the Live Update changes too. Tap beside the bar and check that the map under it reacts.
   In light and dark mode, check that the button's end edge lines up with the bar's, that both
   lift off the map equally, and that the bar's progress line matches the notification's.
6. Lock the phone for 5 to 10 minutes. Check that the times and the progress bar still change.
7. Tap the notification before the vehicle departs. Check that stop details opens with the trip
   selected, in the fork and not in the official app if both are installed.
8. With a destination, after the vehicle leaves the boarding station, tap the notification and
   the tracked-trip bar. Check that both open the fork's trip page with live times and the
   destination marked, and the map showing the vehicle and the destination. Check that Back
   returns to where you were, also when you opened the page from the More page. Use a terminal
   destination, such as Alewife, at least once. On the fork's trip page:
   - Tap another later stop, pick "Set as destination", and check that the page retargets.
     Check that the card's ⋯ menu has only "Stop tracking", and that the destination stop's
     sheet has only "View stop details" (no "Clear destination" while riding). Then "Stop
     tracking": check that the card goes away, the page stays on the new destination, and a
     snackbar offers Undo. Tap Undo and check that the Live Update and the card come back with the
     same destination and progress, not "Already past".
   - Lock the phone for 5 minutes, unlock, and check that the times update.
   - Tap a stop in the list, and a stop pin on the map, then "View stop details". Check that
     stop details for that stop opens.
   - Drag the sheet to full height and back. Rotate the phone. Check that the map still shows
     the trip.
   - Back in the app, open upstream's trip page for a different trip. Check that it shows that
     trip, not the tracked one.
   - Both pages on one trip: while waiting, tap the notification (stop details with the trip
     selected). After departure, tap the tracked-trip bar. Lock and unlock the phone three
     times. Check that the page's times keep updating, and after Back, that stop details shows
     live times too. On a debug build, watch `ChannelDebugView` on both, and check
     `adb logcat -d -t 300 --pid=$(adb shell pidof -s com.mbta.tid.mbta_app.devOrange) *:W | grep -i -E "outdated|phx_close"`
     shows nothing new.
   - With "Hide maps" on, tap the gaps between rows and the header's margins. Check that nothing
     under the page reacts. With TalkBack on, check that opening the page announces "Tracked
     trip", and that swiping through it never reaches a control of the app underneath.
   - From the More page, open the page with the bar, tap a stop and "View stop details". Check
     that stop details opens (the app restarts its screen first).
   - Cold start: swipe the app away in Recents, then tap the notification. Check that the page
     shows the map, the list and live times, with the status bar readable on the route color in
     light and dark mode. Turn on airplane mode and check that the error banner shows, then turn it
     off and check that its retry works. Check that Back opens stop details at the boarding
     station, and that the bar shows there. Repeat with "Hide maps"
     on: the list fills the screen and no map flashes first.
   - Recents: after that cold start, Back twice to close the app. Open it again from Recents.
     Check that the app's own start screen shows, not the trip page.
9. Open the tracked trip from the boarding station with a destination. Check that the map pins
   both stations. Pan and zoom the map. Switch dark mode. Check that the destination pin stays.
10. Tap "Stop". Check that the notification goes away.

## Known limitations
- The Live Update does not show service alerts. The trip page still shows them.
- The Live Update strings are in English only.
- A tap on the list's target row (the boarding stop, or the chosen destination) does nothing:
  upstream keeps that tap. Its map pin still opens the menu.
- The destination can be picked only on the fork's trip page. Upstream's trip page and stop
  details send you there.
- Back or a tapped stop closes the fork's trip page. Back from `MainActivity` does not return to it.
- The fork targets current Android versions (16 and later). Two known issues on older ones are
  left as they are:
  - The trip page takes Back at the system's overlay priority, ahead of upstream's home-sheet
    handler, which closes the app. That needs predictive back, on by default from Android 16 at
    targetSdk 36. On Android 13–15 and older, it relies on being the last handler added, and after
    the app was closed, Back on the trip page opened from the notification may close the app.
  - On Android 13 and older, a cold start may create `MainActivity` before the initializer's
    posted task registers `LiveUpdateOverlayInstaller`. Then neither the trip page nor the bar
    shows until the activity is recreated. Android 14 starts the activity only after
    `Application.onCreate` has finished.
- The fork's trip page has its own map, so a second Mapbox map is in memory while it is open over
  `MainActivity`'s map. It loads the rail shapes again (the repository caches them).
  Measured 2026-12-13, when the page was still its own activity (devOrange debug build, Pixel with
  16 GB, `dumpsys meminfo` total PSS):
  | State | MainActivity only | With the trip page | Trip page cost |
  |---|---|---|---|
  | Foreground | 680–760 MB | 950–980 MB | about 200 MB (native +130, GL +70) |
  | Background (Home, tracking on) | 530 MB | 680 MB | about 150 MB (native +120) |

  Closing the page gave it all back: after 5 open/close cycles the process settled at 745 MB, so
  nothing leaked. The Live Update's foreground service keeps the process from being killed early, so
  this matters most on phones with little RAM.

  Since the page became a layer, two things cut this cost: while the page fully covers it,
  upstream's `MapView` is hidden so it stops drawing, and 30 s after the app goes to the
  background with the page open, the layer disposes its composition, freeing its map. It
  rebuilds on return, and the trip shows at once while the map reloads.

  As a layer, the page first leaked its whole map on every close (Mapbox's view annotations
  waited for MainActivity's ON_DESTROY): +210 MB native heap per open and close, 2.3 GB after
  25 minutes, and a native out-of-memory crash on 2026-12-13. `LiveTripPageLifecycle` fixed it.
  Measured after the fix, the same day (devOrange debug, a tracked Green Line trip, the page opened
  with its intent and closed with Back, `dumpsys meminfo` after two forced GCs):
  | After | Native heap | Graphics | Total PSS | Views |
  |---|---|---|---|---|
  | Start, page closed | 85 MB | 34 MB | 317 MB | 18 |
  | Closes 1–5 | 179, 232, 235, 235, 235 MB | 50–62 MB | 428–497 MB | 22 |
  | Closes 6–10 | 308, 357, 356, 362, 359 MB | 225–275 MB | 730–830 MB | 22 |
  | Page open | 402 MB | 339 MB | 953 MB | 26 |

  Memory levels off rather than climbing per close, and the heap holds at most the last closed
  page's map (the layer's accessibility cache keeps it until the next semantics update). The
  step at close 6 came once and didn't repeat; it is likely Mapbox's caches as the train moved.
  To repeat it: `fork/android/liveUpdate/tools/memcycle.sh 10 > memcycle.tsv` while tracking a
  trip. For a leak, `am dumpheap -g`, `hprof-conv`, then `tools/hprof_paths.py` counts `MapView`
  instances and prints what holds them. History: `fork/planning/archive/trip-layer-native-oom.md`.
  After a swipe-away, the destroyed `MainActivity`'s Mapbox memory stays until the next GC, so
  `dumpsys meminfo` can read about 600 MB high just after it. Force a GC (`am dumpheap`) before
  measuring.
- A join reply "dropped as outdated" was seen once on 2026-12-13 after a swipe-away. It was first
  put down to JavaPhoenixClient 1.3.1 updating the socket's channel list without a lock. It also
  fits the trip page and upstream's stop details joining the same trip topics on one socket, which
  makes each channel log the other's reply as outdated. The page has had its own socket since; if
  it shows again, check that first.
- The error banner view model is upstream's singleton. The trip page sets its route on resume, and
  closing the page sets it to null, which also clears the current data errors, as any route change
  in upstream does. They come back on the next failure.
- While the trip page is open, upstream's page under it stays resumed: its polling, location and
  channels keep running, and there is a second websocket, the page's own. The bar overlay leaves
  the composition, so its permission request and its pending-link check pause; the check runs
  again when the page closes.
- Tracking that ends while the trip page is open leaves the page up, on the last tracked request
  (its destination), without the status card.
- The Undo snackbar's state isn't saved: a rotation or Back while it shows drops Undo. Tracking
  stays stopped, and "Track this trip" starts it again from scratch.
- A tapped stop on the fork's trip page, opened from the More page, restarts `MainActivity`'s
  screen to open stop details (see "Upstream contracts").
