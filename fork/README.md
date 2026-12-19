# Fork features

This fork of `mbta/mobile_app` adds features without editing upstream files, so rebases on upstream
do not conflict. If upstream changes something a feature depends on, the fork build fails with an
error that starts with `fork:`.

## Features
| Feature | Folder | Docs |
|---|---|---|
| Signed release build | `fork/android/release/` | [release/README.md](android/release/README.md) |
| Live Update for followed trips | `fork/android/liveUpdate/` | [liveUpdate/README.md](android/liveUpdate/README.md) |
| Fork settings screen | `fork/android/settings/` | [settings/README.md](android/settings/README.md) |

The release docs also cover local setup, one-time GitHub setup, and how to update from upstream.

## How features are built
Install the loader in `~/.gradle/init.d/` (see "Local setup" in
[release/README.md](android/release/README.md)) so that Android Studio and every Gradle command
build the fork features. Without it, pass the loader to each Gradle command:
```
./gradlew --init-script fork/android/fork.init.gradle <tasks>
```
Without either, Gradle builds plain upstream and no fork code. `fork.init.gradle` applies only once,
so both together are fine. CI uses `--init-script`.

`fork/android/fork.init.gradle` treats each folder `fork/android/<feature>/` as one feature,
laid out like an Android module:

| Path in the feature folder | What the loader does |
|---|---|
| `src/<sourceSet>/kotlin`, `java`, `res` | Adds the folder to `android.sourceSets.<sourceSet>` of `:androidApp` |
| `src/<sourceSet>/AndroidManifest.xml` | Merges it into matching variants (`addStaticManifestFile`) |
| `feature.gradle` | Applies it to `:androidApp`, for feature-only build settings |

`<sourceSet>` is `main`, `test`, `androidTest`, a build type (`debug`, `release`), a flavor
(`prod`, `staging`, `devOrange`, `local`) or a variant name such as `prodRelease`. Code in `main`
goes into every variant. An unknown source set name fails the build.

## Add a feature
1. Make `fork/android/<feature>/src/main/kotlin/...` (and `res/`, `AndroidManifest.xml`, `src/test/...`
   as needed).
2. Hook into the app at runtime, not by editing upstream: observe public Koin singletons and
   StateFlows, start up from a `ContentProvider` in the feature manifest, and use window overlays.
   Approved exceptions mark each upstream line with `// fork(<feature>)` and are listed in the
   feature's README. Today there are none. To open a screen upstream has no deep link for, host
   upstream's composables in a layer over `MainActivity`'s content, as `liveUpdate`'s
   `LiveTripLayer` does.
3. If the feature needs build settings, add `feature.gradle`. Register each hook with
   `forkExpect('<feature>: <hook>')` and mark it with `forkDone('<feature>: <hook>')` when it runs.
   The loader fails the build if a hook never ran. See `release/feature.gradle`.
4. Depend on `shared/` types and view models where you can, not on `androidApp` internals. Fork
   code compiles inside `:androidApp`, so even its `internal` symbols are reachable, but upstream
   changes its UI files most often. List each upstream API the feature uses in its README.
5. Keep what the feature assumes about upstream behavior, beyond what the compiler checks, in one
   file, such as `liveUpdate/.../UpstreamContract.kt`. Guard each assumption with a test that runs
   real upstream code or with a runtime check, so a change in upstream fails a test or shows in
   diagnostics instead of breaking quietly.
6. Add the feature to the table above.

### Hosting upstream screens
Lessons from `liveUpdate`'s trip page (`LiveTripLayer`), which hosts upstream's trip page and map:
- Upstream's view models are Koin singletons that upstream's own pages keep reading. A fork screen
  must never call setters on them, or the rider sees the fork's state back on upstream's page.
  Build private instances in a `ViewModelStore` the fork owns, provided through
  `LocalViewModelStoreOwner`, and clear it when the screen closes.
- Resolve their dependencies with `currentKoinScope()`, not `getKoin()`. `getKoin()` can return an
  old, stopped Koin (seen in tests).
- Positional `get()` calls and named qualifiers fail only at runtime, and hand-built test modules
  can't catch that. Build the view models from upstream's real modules in a test, as
  `LiveTripKoinContractTest` does.
- The compiler catches a renamed call, not a new effect upstream adds to code the fork copied.
  Fingerprint every copied upstream block in `MirroredUpstreamTest`. When it fails, review the
  fork's copy, then update the fingerprint.
- Prefer a layer over `MainActivity` to a fork activity. The trip page was first its own
  activity, which had to copy what `MainActivity.onCreate` and `ContentView` set up (socket
  handlers, error banner backgrounding, the Mapbox config) and still missed Sentry on a cold start.
  Being a second activity also made the notification shade wait out a 1-second timeout when the
  page was already on top. A layer gets upstream's setup for free. Put the cold start and a
  rotation in the phone checklist.
- Upstream's UI keeps running, resumed, under a layer. Every surface the two share can collide:
  - Channels. A hosted page must not join, on upstream's socket, a topic that upstream's own page
    may join. Two joins of one topic on one socket close each other, and the loser goes stale
    without an error. Give the page its own socket (`LiveTripConnection`). This bit the trip
    page three times: `alerts:v3`, channels left joined after the page closed, and the trip and
    vehicle topics.
  - Singletons with a "current screen", such as the error banner's sheet route. Put them back
    when the layer closes.
  - Touches and accessibility. A `FrameLayout` offers touches the layer didn't consume to the
    view below, and TalkBack reaches upstream's controls under the layer.
  - Saved state. Compose keys a `ComposeView`'s saved state by its view id. Give every fork
    `ComposeView` its own id.
- Upstream's More page ignores deep links. Record every link the fork sends to `MainActivity` in
  `SentLinks`, so a link that stays pending gets the restart fallback.
- Tests that build upstream's states by hand only check the fork's reading of them. Prefer a
  contract test that runs real upstream code.
- Upstream's `MyApplicationTheme` sets no content color: upstream's pages get it from `Scaffold`.
  A fork screen or layer without a `Scaffold` must provide it (a `Surface` with `contentColor =
  colorResource(R.color.text)`), or its text is black and unreadable in dark mode. Check new fork
  UI in dark mode.

## Planning docs
Designs, plans and reviews in progress go in `fork/planning/`. When one is done, move it to
`fork/planning/archive/`. The archive keeps the history but may be out of date: the code and the
feature READMEs are the current truth. Agents skip the archive unless asked.

## CI
All three fork workflows run the same code check, `fork/android/ci/check.sh`: the fork format check,
the `liveUpdate` and `settings` tests and `lintProdDebug`. Run it locally the same way. Fork sources are in the
`main` source set, so one lint variant covers them.

| Workflow | When | What |
|---|---|---|
| `fork-android-check.yaml` | Push to `main`, pull requests | The code check |
| `fork-android-release.yaml` | A `fork-android-v*` tag, or by hand | The code check, the prod release build, the APK check, then signing and a GitHub Release (tags only) |
| `fork-upstream-canary.yaml` | Mondays and Thursdays, or by hand | Rebases onto upstream main, then the code check and the release build |

CI does not run upstream's own tests. Run `androidApp:check` locally before a release (see
[release/README.md](android/release/README.md), "Update from upstream").

## Upstream canary
`.github/workflows/fork-upstream-canary.yaml` runs on Mondays and Thursdays, and by hand from the
Actions tab. In a scratch checkout, it rebases the fork onto `mbta/mobile_app` main, then runs the
fork code check (format, tests and lint) and the prod release build with the APK check. It pushes
nothing. On a failure it opens an issue labelled `upstream-canary`, or comments on the open one,
unless the latest note already reports the same stage on the same upstream commit. The next run
that passes closes it. The issue says which stage failed: the rebase, the fork
checks or the release build. So a break in upstream shows up a few days after upstream merges it,
not at the next rebase.

GitHub runs scheduled workflows on a fork only once Actions is enabled for it, and turns them off
after 60 days without activity in the repository. The fork also needs issues turned on. Re-enable
the workflow in the Actions tab if it stops.

## Layering decisions
Why the fork is layered the way it is. Read this before you change how a feature reaches upstream
screens.

### No upstream edits, even small ones
The `liveUpdate` feature first opened its trip page through about 30 upstream lines: extra
fields in `shared/.../routes/DeepLinkState.kt` and one `navigate` call in `MapAndSheetPage.kt`.
They were later removed, but the commits that added and reverted them still conflicted in the
2.2.3 rebase, because upstream rewrote the same block (#2234, #2239). Upstream edits cost the most
where upstream changes most, and stop and trip navigation is where MBTA is refactoring.
`DeepLinkState` is also in `shared/` and is read by iOS (`ContentView.swift`, `IOSApp.swift`), so
an edit there changes the iOS app, which the fork doesn't build or test.

The fork's `main` is one commit on an upstream release tag (see "Update from upstream" in
[release/README.md](android/release/README.md)), so a past mistake doesn't come back in later rebases.

### The fork hosts upstream's trip page
Upstream has no deep link to a trip page: `t`/`trip` in a link only selects a trip on the RouteStop
page. So `LiveTripLayer` hosts upstream's `TripDetailsView` and map with private view models
(about 750 lines, plus about 900 test lines). See "Hosting upstream screens" above.

What it gets right: when upstream changes something it uses, the fork gets compile errors and test
failures (`MirroredUpstreamTest`, `LiveTripKoinContractTest`, `UpstreamContract.kt`), never merge
conflicts. The 2.2.3 port of the trip page was about 15 lines and 3 fingerprint reviews.

What it costs: a second Mapbox map and a second websocket while it's open, upstream's page still
running under it, Back that doesn't return to the fork page from `MainActivity`, and the More-page
restart fallback (`SentLinks`). Until 2026-12 it was a
separate activity that also copied setup from `MainActivity` and `ContentView`; the layer removed
that copy and three `MirroredUpstreamTest` fingerprints. New upstream trip features arrive only if they're inside
`TripDetailsView`; page-level ones need copying by hand. Those costs grow with features, not with
rebases.

### Ways to shrink it
| Option | Upstream edits | Status |
|---|---|---|
| Upstream PR adding a trip deep link (`SheetRoutes.TripDetails` from a URL) | None in the fork; the PR needs iOS too | Not started. MBTA's call. |
| Link to upstream's RouteStop page with the trip selected (`/s/<stop>/r/<route>/d/<dir>/t/<trip>`) | None | Rejected for riders on board (2026-12-13), see below |
| Host upstream's whole `TripDetailsPage` instead of rebuilding it around `TripDetailsView` | None | Works, not adopted (2026-12-13), see below |

**RouteStop link (tested on a phone, 2026-12-13, Red Line, upstream 2.2.3).** The page is anchored
on a stop, not on the trip, so it can't follow a rider:
- Before the train reaches the linked stop, it works: the trip is selected, with Follow and "Track
  this trip". The fork already uses this link while the rider waits (`LiveUpdateDeepLink.boardingLink`).
- Once the train has left the linked stop, the page silently selects the *next* departure, a
  different train, and still offers Follow and "Track this trip" for it. Wrong, not just empty.
- A terminal destination never finishes loading (the arriving direction has no departures there).
- Linking to the train's next stop instead would need a new link at every stop. Untested: that
  night, upstream showed "Predictions unavailable" at every stop south of a service change.

**Hosting the whole `TripDetailsPage` (spike, local branch `mb-spike-trip-page`).** `TripDetailsPage`
takes the trip view model but doesn't pass it to `TripDetailsView`, which then injects the Koin
singleton. A child Koin scope that declares the fork's own `ITripDetailsViewModel` fixes that with
no upstream edit: `koin.createScope(...)` on the Koin of `currentKoinScope()` (not Koin's
`KoinScope { }`, which uses `getKoin()` and can see a stopped Koin in tests), then
`UnboundKoinScope`, closed in a `DisposableEffect`. All `liveUpdate` tests and lint pass.
Not adopted yet, because:
- The saving is small: about 45 lines of rebuilt page out, about 25 lines of scope plumbing in, plus
  one `MirroredUpstreamTest` block removed.
- It relies on Koin APIs marked experimental and delicate.
- Upstream's page has no bottom padding, so the track pill would cover the last stop.

What it would buy: page-level upstream changes (header, banners, effects) arrive without copying.
The cleaner path is a one-line upstream fix, passing `tripDetailsVM = tripDetailsVM` from
`TripDetailsPage` to `TripDetailsView` (Android only). With that, the fork can call
`TripDetailsPage` directly with no scope. Revisit if upstream merges it or adds a padding parameter.
