# Native out-of-memory crash with the trip page

Status: done. Root cause found and fixed on 2026-12-13 (`LiveTripPageLifecycle`).

## What happened
On the 2026-12-13 phone test (devOrange debug, the build with line-only stop markers), the app
crashed in the foreground at 22:58:05 while a trip was tracked. Mark did nothing unusual. Tracking
came back two seconds later (`restored_after_restart`).

From the capture (`adb logcat -v threadtime '*:W' ActivityTaskManager:I LiveUpdate:V`):
```
22:58:05.104 W libc : malloc(4096) failed: returning null pointer
22:58:05.104 F skia : [skia] "sk_out_of_memory (asked for 128 bytes)"
22:58:05.105 F libc : Fatal signal 6 (SIGABRT) ... in tid 29634 (MB Worker U 2)
22:58:05.279 F libc : mprotect failed on atexit array: Out of memory
LiveUpdate: process_exit at=22:58:06 reason=signaled importance=100
```
So it was native memory: allocations of 128 bytes failed in the app's own process, and a Mapbox
worker thread aborted. There was no Java exception and no low memory killer entry.

## Measurement (before the fix)
`fork/android/liveUpdate/tools/memcycle.sh` opens the trip page with its intent, closes it with
Back, forces two GCs (`run-as kill -10`) and reads `dumpsys meminfo`. On a process about
25 minutes old:

| After | Native heap | Total PSS | Views |
|---|---|---|---|
| Start, page closed | 1.87 GB | 2.32 GB | 312 |
| Close 1 | 2.07 GB | 2.54 GB | 328 |
| Close 2 | 2.29 GB | 2.75 GB | 345 |

About +210 MB native and +16 views per close, never freed. The run was stopped to avoid another
crash. A heap dump (`am dumpheap -g`, `hprof-conv`, `tools/hprof_paths.py`) held 15 `MapView`s
(14 detached), 15 `MapboxMap`s, 14 `MapViewModel`s, 14 `TripStopsMapViewModel`s and 14 page
`ViewModelStore` owners: every page closed since launch.

## Root cause
The shortest GC root path to each detached `MapView`:
`MainActivity.lifecycleRegistry.observerMap` → a `ViewCompositionStrategy` observer → a
`ComposeView` → its parent `CompositionContext` → `HomeMapView`'s lambdas →
`TripStopsMapViewModel` → `MapViewModel` → the map.

- Mapbox Compose's `ViewAnnotation` (maps-compose 11.23.0), which upstream's `HomeMapView` uses for
  vehicle markers, makes a `ComposeView` with `DisposeOnViewTreeLifecycleDestroyed` and the page's
  composition as its parent.
- Compose's `AndroidView` sets the map view's tree lifecycle owner from `LocalLifecycleOwner`. On
  the layer that is MainActivity, which lives as long as the app is open.
- So the annotation's composition, and through it the whole page (map, view models, GL resources),
  stayed until MainActivity was destroyed. Mapbox's `MapViewLifecycle` calls `mapView.onDestroy()`
  on dispose, but the Java objects stayed reachable, so their native memory did too.
- The page was an activity when the 2026-12-13 leak check passed, so each page had its own owner.
  Moving it into a layer brought the leak in. Neither `TripStopsMapViewModel` nor the layer
  manager caused it; they were only on the path.

## Fix
`LiveTripPageLifecycle.kt`: each page (`key(tripId)` in `LiveTripLayer`) gets a `LifecycleOwner`
that follows MainActivity's lifecycle and moves to DESTROYED when the page leaves the composition.
`WithPageLifecycle` provides it as `LocalLifecycleOwner` (the deprecated `ui.platform` local that
Mapbox reads resolves to the same value). `LiveTripPageLifecycleTest` mimics the annotation inside
a real `AndroidView`: it outlives the page under MainActivity's owner (control) and is disposed
under the page's.

## Measurement (after the fix)
New process, same script, 10 closes:

| After | Native heap | Graphics | Total PSS | Views |
|---|---|---|---|---|
| Start, page closed | 85 MB | 34 MB | 317 MB | 18 |
| Closes 1–5 | 179, 232, 235, 235, 235 MB | 50–62 MB | 428–497 MB | 22 |
| Closes 6–10 | 308, 357, 356, 362, 359 MB | 225–275 MB | 730–830 MB | 22 |
| Page open | 402 MB | 339 MB | 953 MB | 26 |

Memory levels off. The one step at close 6 did not repeat (likely Mapbox tile and glyph caches as
the train moved). The heap held 2 `MapView`s: upstream's, and the last closed page's, kept only by
the layer's accessibility semantics cache (`currentSemanticsNodes`) until its next update. That is
bounded to one page.

## Not done
- "Hide maps" comparison (step 2 of the old plan): not needed once the heap path was found.
- A long soak (an hour of tracking with page switches) on the fixed build. Worth doing on the next
  phone test.
