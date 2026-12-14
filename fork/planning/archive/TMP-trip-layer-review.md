# Review: the fork's trip page layer (`LiveTripLayer`) on `mb-spike-trip-layer`

Static review, 2026-12-13, HEAD `2c5c65b5`. It merges two passes (Sonnet's first pass and Opus's
staff review). Where the two disagreed, this file has the corrected version. Nothing else needs
reading.
Audience: an Android Studio agent that can build, run tests and use a phone or emulator.

## Scope and method
- Read: `fork/README.md`, `liveUpdate/README.md`, `release/README.md` ("Update from upstream"), the
  loader, `LiveTripLayer.kt`, `LiveTripScreen.kt`, `LiveTripMap.kt`, `LiveUpdateOverlayInstaller.kt`,
  `LiveUpdateOverlay.kt` (pill, `CheckSentLinks`), `LiveUpdateDeepLink.kt`, `LiveUpdateNotification.kt`
  (`openAppIntent`), `LiveUpdateBootstrap.kt`, `LiveUpdateInitializer.kt`, `LiveUpdateConnection.kt`,
  `LiveUpdateMapPin.kt`, `UpstreamContract.kt`, `SentLinks.kt`, `MirroredUpstreamTest.kt`, the layer
  tests, `ci/check.sh`.
- Checked against upstream source: `MainActivity`, `ContentView`, `MapAndSheetPage`, `TripDetailsPage`,
  `TripDetailsView`, `subscribeToAlerts`, `getGlobalData`, `ErrorBannerViewModel`,
  `ErrorBannerStateRepository`, `ChannelOwner`, `PhoenixSocketWrapper`, `makeNativeModule`, the manifest
  (`singleTop`, no `enableOnBackInvokedCallback`), `minSdk 28` / `targetSdk 36`. Also Compose UI 1.12.1's
  `DisposableSaveableStateRegistry` and the Android 37 `ActivityThread` (`finishAttachApplication`).
- Not run: Gradle, tests, lint, device. Each finding has a confidence and a "Verify" step.
- Confirmed: `git diff 2.2.3 HEAD -- . ':!fork'` shows only the three `.github/workflows/fork-*.yaml`.
  No upstream edits, nothing in `shared/`, **no iOS impact**. None of the fixes below need `shared/`
  or upstream edits.

## Verdict
The architecture is right. A layer over `MainActivity` with private view models in a fork-owned
`ViewModelStore` is the cheapest way to host a trip page with zero upstream edits. The move from an
activity to a layer removed a copy of `MainActivity`/`ContentView` setup and a cold-start Sentry
gap. The guard system (compile errors, `MirroredUpstreamTest`, real-upstream contract tests, runtime
`contract_violation` checks, the canary) is strong. Rebase friendliness is good: a rebase replays
one commit, and upstream drift shows up as compile or test failures in `fork/`.

The weak spots all have one cause: **the layer shares state with upstream's live UI, which keeps
running (RESUMED) underneath it.** Here is each shared surface and how it stands today:

| Shared surface | Status | Finding |
|---|---|---|
| View models (trip, page, map) | Private instances. Correct. | L1 (edge case) |
| `alerts:v3` channel | Reads `ContentView`'s instance. Correct. | L3 (drift guard) |
| **Trip and vehicle channels on upstream's socket** | **Shared topics, so they close each other** | **H1** |
| Process start (lifecycle callbacks) | Probable race on Android ≤ 13 | H2 |
| Task base intent | Replayed from Recents | M1 |
| Back dispatcher | Correct on Android 16 only | M2 |
| Touch and accessibility tree | Not blocked | M3 |
| Error banner singleton | Set on open, never restored on close | M4 |
| Saved-state registry (`rememberSaveable`) | Key collides, so layer state is silently not saved | L2 |

H1 is the one to fix first. It is on the main documented flow, and the fork has already hit this
class of bug twice (`0e1bd8cf` alerts, `2c5c65b5` leave-on-clear). A third incident in the README
looks like the same bug.

## Findings

Severity is rider impact × likelihood. Confidence is how sure the review is from code alone.

| # | Sev | Conf | Finding |
|---|---|---|---|
| H1 | High | High (mechanism), Med (exact symptom) | The layer and upstream's RouteStop/trip page join the same `predictions:trip:*` / `vehicle:id:*` topics on one socket |
| H2 | High if real | Medium | On Android 9–13, the first `MainActivity` of a cold start can miss `onActivityCreated`: no layer, no pill |
| M1 | Medium | High | Relaunching from Recents replays the notification's `ACTION_OPEN` and reopens a stale trip page |
| M2 | Medium | High | Back on the cold-start layer closes the app on Android 9–15. A low-risk fix covers 13–15. |
| M3 | Medium | High | The layer passes touches and TalkBack focus through to upstream's hidden UI |
| M4 | Med-Low | High | The error banner keeps the layer's route after the layer closes |
| L1 | Low | High | Opening a different trip during the 200 ms fade reuses the old trip's view models |
| L2 | Low | High | The fork's `ComposeView`s have no id, so the layer's `rememberSaveable` state is never saved |
| L3 | Low | High | Missing drift guards, and `MirroredUpstreamTest.block()` is fragile |
| L4 | Low | — | `LiveTripLayer.view`/`attach` and the installer have no tests |
| L5 | Nit | — | Small items |

---

### H1. Duplicate topic joins between the layer and upstream's trip view (High)

**Where:** `LiveTripScreen.kt:182-199` (`newLiveTripDetailsViewModel` takes `ITripPredictionsRepository`
and `IVehicleRepository` from the app's Koin, which binds them to the app's one `PhoenixSocket`:
`makeNativeModule.kt:34-46`). Upstream: `ChannelOwner.kt:122` calls `socket.getChannel(topic)`, and
`PhoenixSocketWrapper.kt:35-36` creates a **new** JavaPhoenixClient channel on every call. Topics:
`PredictionsForTripChannel` = `predictions:trip:<tripId>`, `VehicleChannel` = `vehicle:id:<vehicleId>`.

**Mechanism:** two client channels with the same topic on one transport. The Phoenix server
closes the earlier join when the second arrives. The fork's own alerts fix (`0e1bd8cf`) and the KDoc
on `newLiveTripDetailsViewModel` ("a reopened page's join of the same topic times out") are both this
behavior. The closed client channel is removed from the socket, and `ChannelOwner` registers no
`onClose` handler. So the loser goes **silently stale**: no error, no banner, and times stop
updating.

**Why it is the main path, not an edge case:** upstream's `TripDetailsView` (`TripDetailsView.kt:73-80`)
calls `setActive(true)` in a `LaunchedEffect` and in a `LifecycleResumeEffect` on **every resume**.
Both the layer's `TripDetailsView` and upstream's resume with the same activity. The README's own
flow is:
1. Before boarding, the notification or pill opens RouteStop at the boarding station **with the
   tracked trip selected**. That is upstream's singleton `TripDetailsViewModel` on `predictions:trip:X`
   and `vehicle:id:V`.
2. After departure, "Return to trip tracking" (shown on that same stop details page once riding) or
   a notification tap opens the layer over that page.
3. Both join X and V. The order depends on dispatcher scheduling, and the race repeats on every
   unlock and resume during the ride.
- If upstream joins last, **the layer's page freezes**: the fork's flagship screen.
- If the layer joins last, upstream's page freezes. After Back, the rider sees stale times on the
  boarding stop page until the next pause and resume.

The same happens when the rider started tracking from upstream's trip page and that page is still
open under the layer.

**Related:** the README's JavaPhoenixClient "known limitation" (a join reply "dropped as outdated",
2026-12-13) fits this exactly. JavaPhoenixClient's `isMember` makes each of two same-topic
channels log the other's `phx_reply` as outdated. Re-examine that incident under H1 before
blaming the library's channel-list race.

**Rejected alternative:** calling `setActive(false)` on upstream's singleton while the layer is open.
Upstream's own `LifecycleResumeEffect` undoes it on the next resume, so it would race every time. It
is also a singleton setter, which the fork's top rule forbids.

**Fix: give the page its own socket.** The fork already does this for the service
(`LiveUpdateConnection.kt`), using public `makeNativeModule`. No new upstream surface.
1. Add `LiveTripConnection` (fork), modelled on `LiveUpdateConnection`:
   - `Socket(appVariant.socketUrl, params = locale, decode = ::decodeMessage).wrapped()`. Keep
     upstream's reconnect delays (this is a foreground page).
   - A `koinApplication` with `makeNativeModule(globalKoin.get() ×4, socket)`, plus a module that
     binds `IDebugRepository` and `IErrorBannerStateRepository` **to the app's instances**
     (`globalKoin.get()`). That keeps `ChannelDebugView` and the page's banner working, unlike
     the service, which uses private ones. Also bind `coroutineDispatcherIO`.
2. Own it in the page's store: a small `ViewModel` (`viewModel(key = "liveTrip.connection")`) whose
   `onCleared` disconnects the repositories, detaches the socket and closes the `koinApplication`.
3. In `LiveTripRoute`, mirror `ContentView.kt:139-162`: `LifecycleResumeEffect { socket.attach();
   onPauseOrDispose { socket.detach() } }`, and on `onError` set a data error with
   `ErrorKey(setOf(SheetRoutes.TripDetails::class), "liveTripSocket")` that retries `attach()`.
   Clear it on `onAttach`.
4. `newLiveTripDetailsViewModel` takes the trip predictions and vehicle repositories from the
   connection. Keep the `addCloseable` leave: it is still correct.
5. Cost: one extra websocket, only while the layer is resumed. Upstream's socket detaches on pause
   too.

**Tests:**
- Extend `LiveTripKoinContractTest`: build the page's view model through `LiveTripConnection` from
  upstream's real modules.
- New: with a recording `PhoenixSocket` bound as the app's socket, render `LiveTripRoute` and assert
  the app socket gets **no** `predictions:trip:` / `vehicle:id:` `getChannel` call.

**Verify on a device:** track a trip. While waiting, open the notification (RouteStop with the trip
selected). After departure, tap "Return to trip tracking". Watch `ChannelDebugView` (debug build) on
both pages, and `adb logcat -d -t 300 --pid=$(adb shell pidof -s com.mbta.tid.mbta_app.devOrange) *:W | grep -i -E "outdated|phx_close|channel"`.
Before the fix, expect "outdated" logs and one side going stale within a few lock/unlock cycles.
After the fix, both stay live, and Back shows live times on the RouteStop page.

**Docs:** add a "Hosting upstream screens" lesson to `fork/README.md`: *a hosted page must not join
on upstream's socket a topic that upstream's own page may join. Give it its own socket.* Update the
`liveUpdate/README.md` table row for `LiveTripLayer` and the JavaPhoenixClient limitation.

---

### H2. Cold start on Android 9–13 can miss the first `onActivityCreated` (High if real)

**Where:** `LiveUpdateInitializer.kt:18-21` posts `LiveUpdateBootstrap.start` to the main looper from
the provider's `onCreate`. `LiveUpdateBootstrap.kt:44` registers `LiveUpdateOverlayInstaller` only
when that posted task runs.

**Mechanism:** on Android ≤ 13, `system_server`'s `attachApplication` sends `bindApplication` **and**
schedules the launch transaction for the waiting activity during the app's synchronous
`attachApplication` call, before the main looper starts. Both messages are already queued. The
provider runs inside `BIND_APPLICATION` and posts behind the queued launch, so `MainActivity` is
created, started and resumed before the callbacks are registered. Android 14 added
`finishAttachApplication`, called at the end of `handleBindApplication` (it is in the Android 37
`ActivityThread.java:8360`), and the system starts the activity only after it. That is why testing
on an Android 16 Pixel never shows this.

**Impact if real:** on API 28–33, a notification tap with the process dead opens `MainActivity` with
`ACTION_OPEN`. Upstream ignores it, nothing attaches the layer, and there is no pill either. The
rider gets the plain entry screen. The same happens on any cold launch until the activity is
recreated.

**Fix (cheap, do it even before verifying):**
1. In `LiveUpdateInitializer.onCreate`, call `application.registerActivityLifecycleCallbacks(LiveUpdateOverlayInstaller)`
   synchronously. Registering needs no Koin.
2. At the top of `LiveUpdateOverlayInstaller.onActivityCreated`, call `LiveUpdateBootstrap.start(activity.application)`.
   `Application.onCreate` has returned by then, so Koin is up and the controller module loads before
   any composition.
3. Remove the registration from `tryStart`, or guard it. Registering the same callbacks object twice
   delivers every callback twice.

**Test:** Robolectric with a paused main looper. Create the provider, then build `MainActivity`
**without idling the looper**, and assert `LiveTripLayer.model(activity).opened` is set for an
`ACTION_OPEN` intent.

**Verify:** API 33 emulator. Start tracking, swipe the app away, wait until "Riding" (or fake the
phase in a debug build), tap the notification. Expected: the layer opens. Also cold-launch from the
launcher and check the pill shows.

---

### M1. Recents replays the notification's `ACTION_OPEN` (Medium)

**Where:** `LiveTripLayer.attach` (`LiveTripLayer.kt:113-119`) reads `activity.intent` whenever
`savedInstanceState == null`.

**Scenario:** the app is swiped away, and the rider taps the notification. The **task's base
intent** is now `ACTION_OPEN` (`NEW_TASK`). The rider goes Back to stop details, then Back again
(upstream's entrypoint handler calls `finish()`). Hours or days later, they open the app from Recents.
Android relaunches with the base intent plus `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`, and with no
saved state. The layer opens an old trip with `coldStart = true`. `LiveTripRoute` falls back to the
intent's request, because the session is gone.

**Fix:** in `attach`, skip `read(activity.intent)` when
`activity.intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0`. Optionally, also skip
when `LiveUpdateController.session` is not tracking that trip.
**Test:** extend `LiveTripLayerTest` ("the intent opens the layer…") with the history flag.
**Verify:** do the scenario above on a device. Expected: the entry screen, not the trip page.

---

### M2. Back on the cold-start layer, Android 9–15 (Medium)

**Where:** `LiveTripLayer.kt:280-299`. The `PRIORITY_OVERLAY` callback works only with predictive
back: on by default on Android 16 at `targetSdk 36`. On 13–15 the framework ignores it unless the
manifest opts in, which neither upstream nor the fork does, and below 13 the code registers nothing
(`SDK_INT >= TIRAMISU`). Without predictive back, only `BackHandler` order counts, and after a cold
start `MapAndSheetPage.kt:553-562` (entrypoint, `activity.finish()`) composes after the layer and
wins. **Back on the layer then closes the app.** AndroidX also re-adds lifecycle-bound
`OnBackPressedCallback`s on every `ON_START` in observer order, so the order can change after a
background and foreground round trip.

**Fix:**
- **Android 13–15:** add `android:enableOnBackInvokedCallback="true"` on `<application>` in
  `fork/android/liveUpdate/src/main/AndroidManifest.xml`. This is a fork file, not an upstream edit.
  Risk is low: upstream ships `targetSdk 36`, so on every Android 16 device upstream's Back flows
  **already** run through `OnBackInvokedDispatcher`, and the flag makes 13–15 behave the same. Then
  the existing `PRIORITY_OVERLAY` callback wins. If upstream ever declares the attribute, the
  manifest merger fails the build, which is the visible failure the fork wants. Note in the README
  that it is a fork-file setting that changes app-wide behavior on 13–15.
- **Android 9–12 (API 28–32):** either accept and document, or intercept `KEYCODE_BACK` with a
  delegating `Window.Callback` installed in `onActivityCreated` (`SDK_INT < 33` only), consuming
  Back while the layer is open. Install it in `onActivityCreated`, before Sentry's
  `UserInteractionIntegration` wraps the callback in `onActivityResumed`. Sentry then wraps the
  fork's wrapper and unwraps cleanly on pause. Installed later, Sentry re-wraps on every resume.
  **Ask the owner** before building the interceptor. Don't "re-assert" the `BackHandler` after the
  first frame: that is fragile.
- **Verify** on 13, 14 and 15 emulators with the flag: upstream's search close, sheet pop, entrypoint
  exit, More page, alert-details modal, and the layer's cold-start Back (expected: stop details at
  the boarding station). Update the README's Back limitation.

---

### M3. Touch and accessibility pass-through (Medium)

**Where:** `LiveTripLayer.view()` (`LiveTripLayer.kt:132-172`), `LiveTripLayerContent` (`:249-332`),
installer (`LiveUpdateOverlayInstaller.kt:57-63`).

**Touch:** the layer is a `ComposeView` added as a sibling above upstream's `ComposeView` in a
`FrameLayout`. Compose's root reports "not handled" for a touch that no pointer-input node consumes,
and a `background` doesn't consume. `FrameLayout` then offers the touch to the next sibling down,
which is upstream's live UI. With a map, the map covers the screen, so this mostly doesn't show.
It does show in two cases:
- With **"Hide maps" on**, the page is a plain `Column`. The header gutters, the 10 dp side margins,
  the 12 dp top padding and the row gaps pass taps to upstream's page below. A stray tap can open a
  stop or toggle a favorite on a screen the rider can't see.
- During the 200 ms fade in and fade out, translucent areas pass touches too.

**Accessibility:** upstream's whole UI stays in the accessibility tree under the layer, so TalkBack
swipes reach controls a sighted rider can't see. Opening the layer also announces nothing.

**Fix:**
- In `view()` / `LiveTripLayerContent`: `isClickable = true` and `isFocusable = true` on the layer's
  `ComposeView` whenever `inUse` is true, not only when fully shown. A clickable `ViewGroup`
  consumes touches its child leaves unhandled.
- Next to the map-hiding `DisposableEffect` (`LiveTripLayer.kt:303-310`), set
  `importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS` on `content.getChildAt(0)`
  (upstream's `ComposeView`) while the layer is fully shown, and restore the old value on dispose.
- `ViewCompat.setAccessibilityPaneTitle(layerView, <page title>)`, so TalkBack announces the page
  when it opens.

**Tests** (`CLAUDE.local.md` requires accessibility tests): a Robolectric test that mounts the
installer's views in a `FrameLayout`, opens the layer with Hide maps on, dispatches a touch into a
gap, and asserts the lower view got no event. Also assert that upstream's view reports
`NO_HIDE_DESCENDANTS` while the layer is open and its old value after it closes.

**Verify:** with Hide maps on, open the layer, tap the header gutters and margins, and check that
nothing underneath reacts. With TalkBack on, swipe through the layer and check that no upstream
control is reached.

---

### M4. Error banner keeps the layer's route after close (Med-Low)

**Where:** `LiveTripScreen.kt:233-236` (`LifecycleResumeEffect(filter) { setSheetRoute(TripDetails(filter)) }`)
and `:244-248` (`setIsLoadingWhenPredictionsStale`).

**Mechanism:** `IErrorBannerViewModel` is a Koin singleton. Upstream sets its route in one place,
`MapAndSheetPage.kt:543` (`LaunchedEffect(currentNavEntry)`), which re-runs only when the nav entry
changes. When the layer closes without a link (Back after a warm open), upstream's nav doesn't change,
so the singleton keeps `TripDetails(<layer filter>)` until the rider navigates.

**Scope** (from `ErrorBannerStateRepository.setDataError`, `:175-181`): an error is discarded only if
its key has a **non-empty** sheet set that doesn't include the current route.
- These **still show**, because they are route-independent: socket errors (`ContentView.kt:139`,
  `ErrorKey(setOf(), "socket")`), `ContentView`/`HomeMapView` global-data errors and `NetworkError`
  (airplane mode).
- These are **suppressed** after close: page-scoped data errors (`NearbyViewModel`,
  `FavoritesViewModel`, `RouteStop*`, `StopOverviewView`) and the stale-predictions banner
  (`checkPredictionsStale` compares routes by equality).
- The leftover `setIsLoadingWhenPredictionsStale` value can also linger.

So an airplane-mode test on Nearby can't tell broken from fixed. **Don't use it to verify.**

**Fix:** in `LiveTripLayerContent.leave()` (`LiveTripLayer.kt:268-274`), before any link is sent, call
`errorBannerViewModel.setSheetRoute(null)` and `setIsLoadingWhenPredictionsStale(false)`. Inject
`IErrorBannerViewModel` there.
- **Why null:** with a null route, `setDataError` **accepts every** error (`sheetRouteClass != null && …`
  is false), and only the stale-predictions check is skipped. Null is also upstream's own state at
  app start.
- **Why not infer the exact route:** inferring upstream's exact `SheetRoutes` from the map, trip and
  stop view models (`OverlayPage`) is fragile. The stale check needs the exact filter object, and
  `OverlayPage` can't tell Nearby from Favorites.
- **Don't** do this in a dispose effect: the 30 s background release disposes the page while the
  layer stays open.
- When a link follows, upstream's `LaunchedEffect(currentNavEntry)` sets the new route after the
  null, because the events are queued in order.

**Tests:**
1. A recording `IErrorBannerViewModel` (`LiveTripScreenTest.kt:175` already records `setSheetRoute`):
   closing via Back and via a stop tap calls `setSheetRoute(null)` and
   `setIsLoadingWhenPredictionsStale(false)`.
2. A contract test on the real `ErrorBannerStateRepository`: after `setSheetRoute(TripDetails(...))`
   then `setSheetRoute(null)`, a `NearbyTransit`-keyed `setDataError` appears in `state`. That pins
   the upstream behavior the fix relies on. Index it in `UpstreamContract.kt`.

---

### L1. Opening a different trip during the fade reuses the old view models (Low)

**Where:** `LiveTripLayerModel.open()` (`LiveTripLayer.kt:215-222`) and `viewModel(key = "liveTrip.tripDetails")`
(`LiveTripScreen.kt:166-168`, and `"liveTrip.map"` in `LiveTripMap.kt`). `open()` resets the store only when
`current != null` and the trip differs. After `close()`, `current` is null while the page still fades
out (200 ms), with the old view models in the store.
- If a tap for a **different** trip lands then, nothing resets the store. `key(tripId)` recomposes,
  but `viewModel(key)` returns the old trip's instances, and `releasePage()` then keeps them. The
  page shows the old trip until `setFilter` replaces it.
- Separately, `open()` for a different trip while the layer is open clears the store while the old
  page is still composed for one frame.

**Fix:** keep **one `ViewModelStore` per trip id** in `LiveTripLayerModel` (`Map<String, ViewModelStore>`).
`LiveTripLayerContent` provides the current trip's store inside `key(tripId)`, and a
`DisposableEffect(tripId)` there clears and removes that store on dispose, unless that trip is open
again. This replaces `resetStore` in `open()` and `releasePage()`.
**Test:** keep the fade tests, and add "a different trip reopened while fading out gets new view
models".

### L2. `rememberSaveable` in the layer is never saved (Low)

Compose keys each view's saveable registry by its `ComposeView`'s id (`DisposableSaveableStateRegistry`,
ui-android 1.12.1). Upstream's, the layer's and the overlay's `ComposeView`s all have `NO_ID`, so they
share `SaveableStateRegistry:-1`. Upstream's attaches first and owns the key. The fork's views
silently skip saving: after a dark-mode switch or process death, the layer loses its sheet position,
map viewport (`rememberMapViewportState` is saveable) and the open modal. Only the posted install
order keeps a fork view from consuming upstream's restored NavHost state.

**Fix:** add `fork/android/liveUpdate/src/main/res/values/live_update_ids.xml` with two `<item type="id">`,
and set `id` on the layer and overlay views in `LiveTripLayer.view` / `LiveUpdateOverlayInstaller.install`.
**Test:** a Robolectric `recreate()` with a saveable value inside the layer.

### L3. Drift guards (Low)

The layer's riskiest assumptions are behavioral ones that are not copied code, and some have no
guard:
- **`activityAlerts()`** (`LiveTripScreen.kt:394-403`) relies on `subscribeToAlerts`
  (`state/subscribeToAlerts.kt:51-60`) using the same `AlertsViewModel.Factory`, the default key and the
  activity as owner, as called at `ContentView.kt:97` (outside `NavHost`, so the owner is the
  activity: correct today). If upstream changes any of these, the layer quietly creates a second,
  never-connected `AlertsViewModel`, and the trip page shows no alerts, with no crash and no banner.
- **"`ContentView` under the layer attaches the socket"** (`ContentView.kt:159-162`) is guarded only
  by a manual phone step.

**Fix:** add these `MirroredUpstreamTest` entries ("assumed, not copied"; the action names the fork code to review):
- `subscribeToAlerts` → review `activityAlerts`
- `ContentView`'s socket `LifecycleResumeEffect` → review the layer's cold start
- `MapAndSheetPage.kt:543` `setSheetRoute(currentNavEntry)` → review M4's fix
- `TripDetailsView`'s `setActive` effects (`TripDetailsView.kt:73-80`) → review H1's page socket

**Fix `block()`:** it takes the first `{` after the match **start**. A future default lambda
parameter (`= {}`) would fingerprint only that lambda and never fail. Use the `{` the regex ends on
(`match.range.last`), require every `start` to end in `\{`, and assert each block is longer than a
sane minimum (for example 200 characters).

**Optional:** reword the failure message to say "a comment-only change: update the fingerprint and
move on", to reduce rebase fatigue.

### L4. Layer view and installer tests (Low)

`LiveTripLayerTest` covers `read`/`backLink`/the model and saved state. Nothing exercises
`LiveTripLayer.view`, `attach`, `LiveTripLayerContent` or the installer. Untested today:
- Back reaching the layer first and closing it (`coldStart` sending the boarding link).
- The 30 s release: `disposeComposition()` on `ON_STOP` + delay, `createComposition()` on `ON_START`,
  and the `released` bookkeeping.
- Hiding and restoring upstream's `MapView` as the fade state changes.
- `attach()` on a recreated activity not reopening from the stale `activity.intent`.
- `releasePage` on the real exit-transition end.

**Fix:** extract the 30 s release into a small class with an injectable scope (virtual time with
`kotlinx-coroutines-test`, already a test dependency). Add one Robolectric test that builds a
`MainActivity`-like content view, runs the installer, and checks view order, visibility and the Back
path. M3's tests can share that setup. (On return, `createComposition()` composes synchronously in
`ON_START`, before the first draw, so a "flash of upstream through the empty layer" is not expected.
Don't build around it.)

### L5. Small items
1. `LiveTripMap.kt:30-34` KDoc says the map view model "lives in this activity's ViewModelStore". It is
   the layer's store now (`LiveTripLayerModel.storeOwner`).
2. `MainActivity.handleIntent` sets `deepLinkStateFlow = null` for `ACTION_OPEN` (not `ACTION_VIEW`), so a
   notification tap to the layer drops a pending `SentLinks` link, and `CheckSentLinks` then counts
   it as handled. This is rare and harmless. Add a line to the `SentLinks` KDoc.
3. While the layer is open, upstream's page underneath stays resumed: Nearby or Favorites polling,
   location, and its channels. Add this to the README's costs, next to the second map. After H1
   there is also a second socket while the page is open.
4. Session end while the layer is open: `LiveTripRoute` falls back to the intent's request, so the
   page stays up with no pill. Probably fine. Decide whether it should show a "tracking ended" state.
5. While the layer is open, the overlay is removed from composition (`LiveUpdateOverlayInstaller.kt:52-53`),
   which also drops `PermissionRequest` and `CheckSentLinks`. Re-adding the overlay re-checks the
   pending link, which is safe. Add a line to the README.
6. R8: release is minified. The layer's one reflective path is `ViewModelProvider(activity)[LiveTripLayerModel::class.java]`
   (a `SavedStateHandle` constructor). AndroidX keep rules should cover it, but the fork's tests run
   unminified. Smoke-test the **minified prod release** with the cold-start notification flow before
   the next release.
7. `LiveUpdateMapPin.findMapView(decorView)` returns the first `MapView` depth-first, which is
   upstream's. That is fine while the overlay and pin are removed under the layer. If the pin ever
   has to work over the layer, it will pick the wrong map.
8. `LiveTripLayer.intent` uses `NEW_TASK | SINGLE_TOP`. The only other activity is Play services'
   `GoogleApiActivity`, so a second `MainActivity` instance is practically impossible. No change.

---

## Checked and fine
- Private view models: repositories are `factory` in the native module, so the layer's
  `TripDetailsViewModel` doesn't share a repository `channel` field with upstream's singleton. The
  `addCloseable` leave-on-clear is correct for what it covers. (The shared *socket* is H1.)
- `LiveTripLayerModel` is activity-scoped, survives recreation, and restores from `SavedStateHandle`
  after process death. `attach()` skips re-reading `activity.intent` when saved state exists.
- `onActivityCreated` runs inside `super.onCreate`, before `MainActivity`'s `setContent`. `attach`
  touches only the view model and intent, and the view install is posted until the content view
  exists, with `contentProblem` as a runtime guard.
- `activityAlerts()` resolves to the same `AlertsViewModel` that `ContentView` connects, and
  `LocalActivity` resolves inside the fork's `ComposeView`, from `LocalContext`.
- `getGlobalData` and the other upstream composables hosted in the layer use `viewModel()` without
  `SavedStateHandle`, so the bare `storeOwner` (no default factory, no saved-state registry) is
  enough.
- `TripDetailsPage` (upstream) and `LiveTripScreen` are behaviorally equivalent today. The elevator
  alert-spec branch upstream is dead for the trip page.
- Sending links from the layer via `SentLinks` and the 1.5 s check works with the overlay being
  removed and re-added. `deepLinkStateFlow` equality gates the restart.

## Rebase friendliness

**Good, and verified:**
- **Zero upstream edits.** Against tag `2.2.3`, only `fork/**` and three `fork-*` workflows differ.
  The fork is one commit on the tag plus 11 small commits to squash.
- **Loud failures.** The loader fails with `fork:` messages, `forkExpect`/`forkDone`, an apply-once
  guard, and rejects unknown source sets.
- **Layered drift detection.** Compile errors for APIs, `MirroredUpstreamTest` for copied blocks,
  real-upstream contract tests, runtime `contract_violation` checks, and a twice-weekly canary that
  opens an issue.
- **A safe rebase doc.** It removes upstream edits instead of resolving conflicts.
- **A smaller surface.** The move to a layer shrank the copied surface (three fingerprints gone).
- **No new upstream API.** All fixes here stay in `fork/`. H1 reuses `makeNativeModule`, which the
  service already depends on. The one exception is M2's manifest attribute, which fails the merge
  visibly if upstream ever sets it.

**Recommendations, in priority order:**
1. **Squash guards.** `release/README.md` step 3.1 (`git reset --soft $OLD`) is correct only if `main`
   is a linear descendant of `$OLD` with no merge commits. Before it, add
   `git merge-base --is-ancestor $OLD main` and `test -z "$(git rev-list --merges $OLD..main)"`.
   Merge this branch into `main` with a fast-forward or a rebase, **not a merge commit**.
2. **A `LayerState` contract test.** Replace the manual phone steps for `MapViewModel.LayerState`
   semantics with a contract test that drives a real `MapViewModel`. It is the biggest unguarded
   behavioral assumption left, and `TripPage`/`StationPage` and the overlay depend on it.
3. **L3's fingerprints,** so the assumptions behind H1 and M4 break loudly on a rebase.
4. **The canary vs tags.** The canary rebases onto `upstream/main`, and the doc onto tags. Add to doc
   step 2: a canary failure on a commit that isn't in the next tag can be ignored for that release.
5. **One test variant.** `ci/check.sh` runs `testProdDebugUnitTest`. The README and `CLAUDE.local.md`
   say `testStagingDebugUnitTest`. Pick one for the fork tests, or note why they differ.
6. **Namespace (not urgent).** Fork classes live in upstream's package
   (`com.mbta.tid.mbta_app.android.liveUpdate`), and resources use `live_update_*`. If MBTA ships its
   own Live Updates (plausible), same-name classes or resources would collide. The failure is a
   compile or resource-merge error, which fits the fork's philosophy. Moving to
   `…android.fork.liveupdate` and a `fork_` resource prefix is cheap before more features land. Keep
   the persisted strings (notification channel id, prefs file names, the `OPEN_TRIP` action) unchanged.

## Suggested order of work
1. **H1** (page socket) with its tests. Then do the device verify on the RouteStop → "Return to trip
   tracking" flow.
2. **H2** (synchronous registration) with its Robolectric test. Verify on an API 33 emulator.
3. **M1** (history flag) and **M4** (null route on close). Both are small, with tests.
4. **M3** (touch, a11y, pane title) with accessibility tests.
5. **M2**: the manifest flag, verified on 13–15. Ask the owner about the 9–12 interceptor.
6. **L1–L5.**
7. **READMEs:**
   - the H1 lesson in "Hosting upstream screens" and the JavaPhoenixClient limitation
   - the Back limitation after M2
   - the costs (L5.3) and the overlay note (L5.5)
   - contract table rows for M4 and L3
   - the squash guards and canary note in `release/README.md`
   - phone checklist additions: H1's verify, the M1 Recents scenario, and M3's Hide-maps gutter tap
     and TalkBack sweep

## Constraints for the implementing agent
- No edits outside `fork/` (and `.github/workflows/fork-*`).
- Every Gradle command needs `-I fork/android/fork.init.gradle --quiet --console=plain`.
- Iterate with `:androidApp:testStagingDebugUnitTest --tests '*liveUpdate*'`, then run
  `fork/android/ci/check.sh --quiet --console=plain` once before a PR.
- Commit subjects: `fix(fork): …`. If any fix touches `shared/`, say so (iOS impact). None should.
