# Plan: an MBTA Go settings menu

Status: implemented (2026-12-19). The current truth is `fork/android/settings/README.md` and the
"Settings" section of `fork/android/liveUpdate/README.md`.

Decisions at approval (2026-12-19):
- Option C, as its own activity. Entry points: the launcher shortcut and the trip card's ⋯ menu
  only. No App info or notification-preferences entry, and no More-page spike (B) for now.
- The Part 2 list as proposed, with upstream previews in the release build.

How the build differs from the plan below:
- The settings feature doesn't know `liveUpdate`. Features register a `ForkSettingsSection`
  (with optional pages) from their content provider; `liveUpdate` owns its section and the
  diagnostics page. This replaces the "small interface" in Part 3.
- Stop tracking in settings asks first and has no Undo (the notification's Stop).
- Turning the chip off also removes the only way to the fork's trip page before boarding, so a
  destination can then be picked only after boarding. Documented in the liveUpdate README.

## Goal
A place for the fork's own settings, reachable from the app. It must not edit upstream files, so
rebases stay conflict-free (see `fork/README.md`, "No upstream edits, even small ones").

## Part 1: where the menu can live

### What upstream's More page allows
- `MorePage` (`androidApp/.../pages/MorePage.kt`) draws whatever `MoreViewModel.getSections()`
  returns. `MoreViewModel` is a final class, a Koin `single`, and `getSections()` builds a fixed
  list. There is no list, registry or Koin lookup the fork could add an item to.
- `Settings` (`shared/.../repositories/SettingsRepository.kt`) is a closed enum, and `MorePage`
  uses an exhaustive `when` on it. The fork can't add a toggle there either.
- `MorePage`'s inner `NavHost` (`more`, `licenses`, `dependency/{index}`) is built inside the
  composable. The fork can't add a route to it.
- `Routes.More` has no deep link, and the More page ignores links (`SentLinks`,
  `LiveUpdateOverlay.kt:278`).
- The fork can't tell when the More page shows. `LiveUpdateOverlay.kt:278` says so, and
  `TripPage.kt:146` treats the map and the More page as the same state. The page has no view
  model state, Koin singleton or View the fork could watch.
- Upstream changes these files often: `MorePage.kt` has 26 commits, `MoreViewModel.kt` gets a
  change each time a feature flag is added or removed (#2279, #2287 in the last release).

### Options

| | Option | Upstream edits | Risk | Verdict |
|---|---|---|---|---|
| A | A "MBTA Go settings" row (a submenu) inside More's list | Yes. Smallest form: in `MorePage.kt`, after `sections.map { ... }`, one line `getKoin().getOrNull<@Composable () -> Unit>(named("fork.morePage"))?.invoke()` plus 2 imports. Android only, no iOS change. | It sits in a file upstream touches about once a release. A conflict there is what the fork rule exists to avoid. | Works best, but costs an upstream edit. Only if you approve it. |
| B | A fork overlay that shows on the More tab | None | The fork must detect the More page. The only signal without upstream edits is upstream's Compose semantics tree (the selected bottom tab whose text is `R.string.more_link`), read through Compose's test-facing `ViewRootForTest.semanticsOwner`. Intercepting the `AnalyticsScreen.Settings` screen view is worse: it gives only page entry, and wrapping `Analytics` needs reflection on a protected method. If detection breaks, the entry disappears with no error. A contract test that renders real `MorePage` can catch that. | Possible. Needs a spike first. |
| C | A fork-owned settings screen with entry points the fork controls | None | Low. They are standard Android hooks, so upstream changes can't break them. | Recommended as the base. A or B can be added on top. |

**C's entry points** (all without upstream edits):
1. **App info → "Additional settings in the app"**: an `android.intent.action.APPLICATION_PREFERENCES`
   intent filter in the feature manifest.
2. **Notification settings**: the `android.intent.category.NOTIFICATION_PREFERENCES` category on
   the same activity. Android then adds an app settings link to the Live Update notification's
   long-press menu and the app's notification settings page.
3. **Launcher shortcut**: long-press the app icon → "Settings". This is a dynamic shortcut that
   the feature's initializer adds with `ShortcutManagerCompat`.
4. **In-app, where the fork has its own UI**: a "Settings" item in the trip page status card's
   ⋯ menu.

C's weak spot is that it's hard to find from inside the app, which is why you asked about More.
So I suggest **C now, then a time-boxed spike of B** (about half a day). If the spike shows that
detection is reliable and testable, the More page gets a settings pill at the bottom. It would use
the same pill style and slot as the tracked-trip chip, so the overlay needs no knowledge of
upstream's page layout. If the spike fails, decide between A and C alone.

### Host: an activity, not a layer
`fork/README.md` prefers a layer over `MainActivity` to a fork activity. That advice is about
hosting upstream's screens, which need `MainActivity`'s socket, Mapbox, error banner and Sentry
setup. A settings screen hosts no upstream screens, so none of that applies. An activity avoids
what a layer has to handle: z-order against `LiveTripLayer` and the overlay, hiding upstream from
TalkBack, taking Back first, and saved-state ids. It is also the natural target for entry points 1
to 3. Plan: `ForkSettingsActivity`, a `ComponentActivity` with `MyApplicationTheme`, edge-to-edge,
not exported apart from the two system intent filters.

## Part 2: what goes in the menu

Based on what the fork does today. Each item is a common-sense switch or link, not a tuning knob.
Timeouts, debounce and reconnect intervals stay as code constants.

**Live Update**

| Item | Type | Default | What it controls today |
|---|---|---|---|
| Show the tracked trip in the app | Switch | On | The tracked-trip chip on every screen (`OverlayDecision`). Off: only the notification and the trip page show the trip. The "Track this trip" pill always shows, since it's the only way to start. |
| Show on watch | Switch | On | Live Update posts go to connected watches (`LiveUpdateNotification`). Off: `setLocalOnly(true)`. |
| Notification settings | Link | – | Opens Android's channel settings for Live Updates, where the lock screen, status bar chip and sound are set. The fork doesn't copy these, because Android owns them. |
| Stop tracking | Action, shown only while tracking | – | Same as the card's ⋯ → Stop tracking. Useful when you reach the screen from App info or the shortcut. |

**Upstream preview features**

| Item | Type | Default | Notes |
|---|---|---|---|
| Route search, time-ordered departures, debug mode | Switches | Upstream's values | Upstream's `FeatureFlags` section is `hiddenOnProd`, and the fork's release is a prod build, so you can't reach these today. Written through the `SettingsCache` Koin singleton, so upstream's pages update right away. Shown under a "Previews, may be unfinished" note. Doesn't duplicate "Hide maps" or "Station accessibility", which More already has. |

**Troubleshooting**

| Item | Type | Notes |
|---|---|---|
| Live Update diagnostics | Page | Shows `LiveUpdateDiagnostics` entries (end reasons, reconnects, process exits, traffic counts), with Share and Clear. Today they can only be read with adb. |

**About**

| Item | Type | Notes |
|---|---|---|
| Version | Text | Fork version and the upstream release it is based on. The git commit comes from a `buildConfigField` in `feature.gradle`. |
| Source and releases | Links | The fork's GitHub repository and releases page |

Left out on purpose: theme and units (upstream follows the system), analytics opt-out (the fork
release already turns analytics off), and per-fact choices for the status card (too granular; the
catalog decides).

## Part 3: how it's built

- **Folder**: `fork/android/settings/` (manifest, `src/main/kotlin/.../android/forkSettings/`,
  `src/main/res/values/fork_settings_strings.xml`, `src/test/...`, README). Add it to the features
  table in `fork/README.md`.
- **Store**: `ForkSettings`, backed by its own SharedPreferences file (`fork_settings`), as
  `LiveUpdateStore` is. It exposes each value as a `StateFlow`. It does not use upstream's
  DataStore, so its keys can never collide with upstream's.
- **Dependency direction**: `liveUpdate` reads `ForkSettings` (the chip and watch switches). The
  settings feature reads `liveUpdate` only through a small interface (`isTracking`, `stopTracking`,
  diagnostics), so the settings screen doesn't reach into the service's internals. Both compile into
  `:androidApp` main, so this is a plain package dependency.
- **Strings**: only in the feature's `res/values` (English). Not in upstream's `strings.xml`, and
  no iOS `Localizable.xcstrings`.
- **Upstream APIs used**: `SettingsCache.set/get`, `Settings.SearchRouteResults`,
  `Settings.TimeOrderedDepartures`, `Settings.DevDebugMode`, `MyApplicationTheme`, `Typography`,
  upstream colors and the `fa_*` icons. List them in the README. A rename is a compile error.
- **Tests** (Robolectric, like `liveUpdate`):
  - store round-trips and defaults
  - `OverlayDecision` with the chip off
  - the screen's accessibility: labels, switch state, headings, and the Stop tracking action only
    while tracking
  - a contract test that writing a preview flag through `SettingsCache` is what upstream reads
  - the manifest test that the activity resolves `APPLICATION_PREFERENCES` and
    `NOTIFICATION_PREFERENCES`
- **iOS**: unaffected. No `shared/` or `iosApp/` changes.

## Phases
1. **Store and screen**: `ForkSettings`, `ForkSettingsActivity`, the About and upstream preview
   sections, the App info and notification entry points, and tests.
2. **Live Update switches**: chip visibility, watch, notification settings link, Stop tracking, the
   ⋯ menu entry, and tests. Update `liveUpdate/README.md`.
3. **Diagnostics page**: view, share and clear.
4. **Launcher shortcut.**
5. **Spike B** (time-boxed): detect the More page through semantics, prove it with a contract test
   against real `MorePage`, and show the settings pill there. Write up the result here and decide
   between B and A.

Each phase is one commit and is checked with `fork/android/ci/check.sh`, then on the phone
(devOrange): cold start from App info, rotation, and TalkBack.

## Decisions I need from you
1. Approve C as the base, with B as a spike? Or do you want A (the 1-line upstream hook in
   `MorePage.kt`) from the start?
2. Is the list in Part 2 right? In particular, should the upstream preview flags be exposed in
   the release build?
3. OK to host settings in its own activity instead of a layer, for the reasons above?
