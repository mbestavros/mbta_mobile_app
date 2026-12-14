# Native out-of-memory crash with the trip page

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

## Leads
- The process (started 22:46) loaded a Mapbox style about 20 times in 11 minutes. That count comes
  from the `LocationPuck2D` "No image holder data" line each style load logs. Each time the trip page
  opens, it makes its own map, and upstream's map reloads when pages switch under it.
- The leak check on 2026-12-13 (5 open/close cycles, no leak) was done when the page was still an
  activity. The layer version has not been measured (see the README's "Known limitations").
- Suspects: a `MapView` or its GL context not released when the layer's composition is disposed;
  Mapbox's `MapboxMap` kept by a view model or a `remember` that outlives the page
  (`TripStopsMapViewModel` wraps the page's map view model, and `TripStopsLayerManager` keeps
  `MapLayerManager`, so check that neither outlives the page's `ViewModelStore`); and upstream's own
  map reloads.

## Next steps
1. Measure on the phone: `dumpsys meminfo com.mbta.tid.mbta_app.devOrange` (Native Heap, Graphics,
   TOTAL PSS) after a forced GC (`am dumpheap`), with the trip page closed, then after each of
   10 open/close cycles. A total that keeps rising means a leak.
2. Repeat without the fork's map ("Hide maps" on) to split the trip page's map from the rest.
3. If it leaks, take a heap dump and look for `MapView`, `MapboxMap`, `MapLayerManager` and
   `TripStopsLayerManager` instances left over after the page closed.
