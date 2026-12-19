# Review: tracked-trip bar, Track pill and trip status card

**Reviewed:** `b13f25b0..b6e4d230` on `mb-tracked-trip-bar` (7 commits, 2026-12-19). All changes are
under `fork/`; no upstream file was edited. Design doc: [tracked-trip-bar.md](tracked-trip-bar.md) (also archived).

**Baseline:** `fork/android/ci/check.sh` passes: format, 248 `liveUpdate` tests on `prodDebug`, and
lint (six `UseKtx` warnings, no errors). Nothing was run on a phone.

## For the implementing agent
- Change only `fork/`. Follow `CLAUDE.local.md` and the fork rule.
- Paths below are relative to
  `fork/android/liveUpdate/src/main/kotlin/com/mbta/tid/mbta_app/android/liveUpdate/`.
  Line numbers are as of `b6e4d230`.
- **Ask first** items marked **[decision]**. They change behavior that was chosen on purpose.
  A recommendation is given.
- **Don't change the UI's look or layout.** Mark is happy with it (2026-12-19). Do only "Fix now"
  and, with the rebase, "At the next rebase". "Deferred" is a record, not work to do.
- Write the failing test before each fix for R1, R2 and P1.
- When every item outside "Deferred" is fixed or declined, `git mv` this file and `tracked-trip-bar.md` to
  `fork/planning/archive/` (see R12 for the README link that breaks).

## Resolution (2026-12-19)
All "Fix now" items are done. `fork/android/ci/check.sh` passes: format, 272 `liveUpdate` tests,
and lint with the same six `UseKtx` warnings. Not tried on a phone.
- **P1:** `TrackingAnchor.from` takes a vehicle `StoppedAt` the request's sequence (or, without
  one, a stop in the request's station) as the boarding stop. Test first.
- **R1:** a card stop sends `ACTION_STOP_UNDOABLE`, which keeps the session in a second
  `LiveUpdateStore` slot. Undo sends `ACTION_UNDO_STOP` (`startForegroundService`), which restores
  it with `isRestore = true`, or ends tracking if the slot is empty, too old or for another trip.
  The notification's Stop keeps nothing. A new `ACTION_START` clears the slot.
- **R2 (decided by Mark: hide while riding):** `canClearDestination` hides "Clear destination" in
  the card menu and the destination's stop sheet while riding.
- **R8:** `OverlayDecision` (pure, `OverlayDecisionTest`) and `LiveUpdateOverlayControls`
  (`LiveUpdateOverlayControlsTest`). Also tests for the snackbar's Undo, for the stop that is
  sent, and for where the status slot sits. `TripSelected` has an internal constructor, so the
  Compose test starts from an `OverlayPage`, not from fake view models.
- **R7:** the track's semantics are cleared (both the drawn and the loading track).
- **R9:** `LiveTripRoute` keeps the last tracked request, and `LiveTripLayerModel.retarget` saves it.
- **S1, S2, R11, R12:** done as proposed. The README's "Visual design" now holds the rules that
  are still true; the snackbar limitation is under "Known limitations".
- Test-first: P1 was. For R1 and S1 the tests came with the fix, then failed when the fix was
  reverted.
- **U1:** still open, for the next rebase.

**Evidence labels:** *Reproduced*: a temporary Robolectric probe (since removed) showed it.
*Code*: follows from reading the code, not run. Layout numbers come from Robolectric native
graphics at 360 dp wide with linear font scaling. A phone with nonlinear font scaling will differ
somewhat.

## Verdict by criterion
| Criterion | Verdict |
|---|---|
| Correctness | Two real bugs from this range (R1, R2), one older one (P1), one minor (R9). |
| Stability | Good. No realistic crash, leak or new background work found. Two minor hardening items (S1, S2). |
| Performance | Good, by code review; not profiled. Nothing to change. |
| Rebaseability | Structure is good: no upstream edits and a clean merge. But upstream `main` breaks the fork's build today (U1), from code older than this range. |

## Fix now
| ID | Severity | Finding | Evidence |
|---|---|---|---|
| R1 | High | Undo restarts tracking from scratch; aboard, it can end with "Already past X" | Reproduced (anchor), code (timing) |
| R2 | High | "Clear destination" while riding silently ends tracking **[decision]** | Reproduced |
| P1 | High, older | Tracking a vehicle stopped at your stop can end at once | Reproduced (anchor), code (timing) |
| R8 | Medium | Missing tests for the overlay logic and Undo | Code |
| R7 | Low | The progress track has no accessible name (no visual change) | Code |
| R9 | Low | The page retargets to a stale request after tracking ends | Code |
| S1 | Low | The progress track can throw if it is narrower than its tracker | Code |
| S2 | Low, older | A destination change can be undone for a moment by an in-flight update | Code |
| R11 | Low | Rolling card values are clipped sideways; dead finished states | Code |
| R12 | Low | README, comments and design doc have drifted | Code |

Order: P1 and R1 together (same root), R2, R8, then the rest.

## At the next rebase
U1, below.

## Deferred (visual; not to be implemented)
R3, R4, R5, R6, R10, at the end of this file.

---

## R1. Undo restarts tracking from scratch (High)

**Where:** `LiveTripScreen.kt:196-207`, `LiveUpdateController.kt:39-46`,
`LiveUpdateService.kt:107-121` and `:204-236`.

**What happens.** "Stop tracking" calls `finish`, which clears `LiveUpdateStore`. Undo calls
`controller.resume(request)`, which sends `ACTION_START`, so the service starts with an empty
`TrackingProgress()` and a new `startedAtMs`. The `TrackingAnchor`, `wasOnTrip` and `boardingTime`
are lost. Only the request comes back.

Once the vehicle has left the boarding stop, `TripDetailsStopList.fromPieces` drops that stop, so
`TrackingAnchor.from` returns null (reproduced with `requestWithDestination` and the vehicle in
transit to stop 40) and the service calls `finishBoardingPassed`. In the live service this depends
on timing: `TripTracker.vehicleUpdates` emits null before the vehicle joins, so a first snapshot
can still hold the boarding stop if schedules arrive first. Otherwise Undo ends with "Already past
X" and tracking is gone. Riding is when Undo matters most, and README phone step 8 tests Undo
exactly there.

Also: the 3-hour cap restarts, and the ride time falls back to whatever the new snapshot has.

**Proposed approach (recommended).**
1. On a stop that comes from the card, save the `SavedSession` (request, progress, `startedAtMs`)
   in a second `LiveUpdateStore` slot before `finish` clears the main one. Use a distinct action or
   an extra, so the notification's "Stop" doesn't fill the slot.
2. Add `ACTION_UNDO_STOP`, sent with `startForegroundService`. It calls `startInForeground`, loads
   the slot and calls `startSession(..., isRestore = true)`, as `resumeSaved` does. It clears the
   slot. If the slot is empty or too old, fall back to `finish`, as `resume_nothing_saved` does.
3. Publish the restored session with its anchor at once, so the card returns.

**Not recommended:** delaying the stop until the snackbar goes away. The notification would stay
up after "Stop tracking", and leaving the page needs a commit on dispose.

**Tests.** Stop then Undo while riding gives `Riding` with the same anchor, destination and
`startedAtMs`. Undo with an empty slot ends cleanly. The UI test presses Undo in the snackbar.

## R2. "Clear destination" while riding ends tracking (High) [decision]

**Where:** `LiveTripStatusCard.kt:361-373`, `LiveTripDestination.kt` (`StopActionContent`),
`LiveUpdateStateCalculator.kt:134-135`.

**What happens.** Without a destination, a vehicle past the boarding stop is
`Finished(DepartedBoarding)` (reproduced). So clearing the destination aboard ends tracking after
the debounce (about 20 s) with "Left X". No warning, no Undo. During the debounce the service
publishes nothing, so the card still shows the old destination's facts while its menu item is
already gone, then the card vanishes. The bar does the same.

The old tracking sheet warned about this under the button ("End the live update when the vehicle
leaves %1$s"). That line was removed with the sheet, and the new controls made the action easier to
reach: the ⋮ menu, and the current destination's stop sheet, both in key positions.

**Proposed approach.** While `phase == Riding`, don't offer "Clear destination" in either place.
The card already has `state.phase`; `StopAction` can carry a `canClear` flag. The sheet for the
current destination then offers only "View stop details". To change the destination, the rider
taps another stop, as now. "Stop tracking" ends it.

Alternatives: keep the action and confirm with "This ends tracking"; or give riding without a
destination a meaning (track to the end of the line), which is a much larger change.

**Tests.** Riding card menu has only "Stop tracking". Riding stop sheet on the destination has no
clear button. Waiting keeps both.

## P1. A vehicle stopped at your stop can end tracking at once (High, older than this range)

Found while tracing R1. `LiveUpdateStateCalculator.kt` did not change in this range.

**Where:** `TrackingAnchor.from`, `LiveUpdateStateCalculator.kt:51-60`.

**What happens.** `fromPieces` drops the current stop when the vehicle is `StoppedAt` it. A fresh
anchor then can't find the boarding stop (reproduced with the test fixture, which copies that
rule; the rule itself is in `shared/.../model/TripDetailsStopList.kt`), and the service says
"Already past X" while the vehicle is still at the platform. It happens when the vehicle channel
answers before predictions do, so it is intermittent. A train waiting at its origin terminal is the
likely case. Not reproduced on a phone.

**Proposed approach.** When the boarding stop is missing but the vehicle is on the trip, `StoppedAt`
the request's stop sequence (or a stop in the request stop's station), treat it as the boarding
stop: take the sequence from the vehicle and the name from `snapshot.global`. `from` already adds
that sequence to `sequences`. Handle a null `request.stopSequence`. No `shared/` change is needed.

**Tests.** `TrackingAnchor.from` on a `StoppedAt` boarding snapshot returns an anchor, and the state
is `Waiting` with the `Boarding` label. A vehicle past the stop still finishes as already passed.

## R8. Missing tests (Medium)

The design doc's "Tests" section promises these, and they are not there:
- Nothing composes `LiveUpdateOverlay`. Untested: the bar and Track pill showing together, the
  Track pill hidden on the tracked trip's page, `opensTripPage` for each page and phase, the click
  label, the map pin condition and the switch dialog. This is the most logic-heavy change in the
  range.
- Nothing presses Undo or looks at the snackbar, which is how R1 got through.
- The `LiveTripStatus` test checks only the `onStopped` callback, not that a stop was sent.
- Nothing checks where the status slot sits relative to the list.

**Proposed approach.** Move the decisions in `LiveUpdateOverlay.kt:133-179` into a pure function
(`OverlayPage`, session and global in; track filter, `opensTripPage` and pin station out) and unit
test it, next to `LiveUpdatePillModel`. Add one Compose test with fake view models for the wiring,
and a snackbar test through `LiveTripRoute`, which `LiveTripScreenTest` already renders.

## R7. The progress track has no accessible name (Medium)

**Where:** `LiveTripStatusCard.kt:484-490` and `:507`.

**What happens.** Both the `Canvas` and the loading `LinearProgressIndicator` have only range info.
TalkBack reads a bare percentage, with nothing saying what it measures. `CLAUDE.local.md` requires
labels on UI changes. The percentage is also of stops from where tracking started, which the rider
can't know.

**Proposed approach.** Add a `contentDescription` ("Trip progress") and a `stateDescription` in
words that match the card ("2 stops away", "3 stops left"), or clear the track's semantics, since
the facts above already say it. The second is simpler and is recommended if no wording adds
information.

## R9. The page retargets to a stale request after tracking ends (Low)

**Where:** `LiveTripScreen.kt:136`, `LiveTripLayer.kt:284-290`.

**What happens.** `currentRequest = tracked?.request ?: request`, where `request` is what the layer
was opened with. After a destination change and then "Stop tracking" (or a finish), the page jumps
back to the old destination or to none, and reloads. Undo makes it jump again. The layer's saved
state also keeps the old request, so a process restore can use it. The fallback is older than this
range, but Stop and Undo on the card now make it visible.

**Proposed approach.** Remember the last tracked request in `LiveTripRoute` and fall back to that,
or call `model.open` with the updated request when it changes (which also fixes the saved state).

## S1. The progress track can throw on a very narrow width (Low)

**Where:** `LiveTripStatusCard.kt:508-548`.

`length = size.width - 2 * radius` goes negative when the canvas is narrower than the 26 dp
tracker, and `coerceIn(start, start + length)` then throws `IllegalArgumentException`. No current
layout gets that narrow, so this is hardening: `coerceAtLeast(0f)` on `length`.

## S2. An in-flight update can briefly restore the old destination (Low, older)

**Where:** `LiveUpdateService.kt:305-352`, `LiveUpdateController.kt:54-59`.

`collectSnapshots` captures `currentRequest`, computes off the main thread, then publishes it. A
`setDestination` in between is overwritten until the next pass, so the trip page can reload twice.
The window is milliseconds. Fix: after computing, skip the publish if `request.value` changed.

## R11. Small code issues (Low)
- `RollingText` (`LiveTripStatusCard.kt:427-429`) uses `clipToBounds()`, so a wider new value is
  cut while the width animates. The pill's title has a `clipVertically()` for exactly this
  (`LiveUpdateOverlay.kt:524-527`). Share it.
- `RollingText`'s `modifier` goes to the inner text, not the root composable, against Compose's
  parameter convention. Rename it (`textModifier`) or apply it to `AnimatedContent`.
- Finished states never reach the card or the bar: `collectSnapshots` returns before `publish` when
  the phase is `Finished` (`LiveUpdateService.kt:340-349`). So `CardSummary.message`, the card's
  message branch and `barText`'s finished branch are dead in production, though tested. Delete
  them. Showing a final state would change the UI, which isn't wanted.
- The snackbar state isn't saved, so a rotation or Back drops Undo. That is acceptable; note it
  under "Known limitations".

## R12. Documentation drift (Low)
- The README, the design doc and the string comments say "⋮", but `R.drawable.more` is a
  horizontal "⋯". Fix the wording, not the icon.
- README "upstream APIs": the `R.color` list still has `delete`, `delete_background` and `error`,
  which the fork no longer uses. It lacks `contrast` and `halo_inverse`, and `R.drawable.more`,
  `fa_bell_filled` and `mode_*`, `RoutePill`, `RoutePillType`, `LiveIcon`, `NavTextButton`,
  `ButtonDefaults.contrast` and `Modifier.haloContainer`.
- `LiveUpdateOverlayInstaller.kt:68-69` says the overlay is full width so the Track button can sit
  at the bottom end. It is centered.
- `tracked-trip-bar.md` stacks six revisions over an outdated plan. When it moves to the archive,
  move the still-true visual rules into the README, because the README points at "Visual design
  revision 2" and agents don't read the archive.

---

## U1. Upstream `main` breaks the fork's build (next rebase)

Tried on 2026-12-19: a trial merge of `b6e4d230` with `upstream/main` (`079ec072`, 40 commits
ahead, with Material3 1.5.0 and Mapbox 11.36.1) in a throwaway worktree, since removed. The merge
is textually clean. **None of these breaks comes from the reviewed commits.** Don't apply the fixes
before the rebase: they don't compile against the current base.

| Break | Fix |
|---|---|
| `TripTracker.kt:99`: `fromPieces` needs `isLastTrip` | Pass `false`. It only affects time formatting, which the tracker doesn't use. |
| `LiveUpdateText.kt:167`: `CrowdingLevel.NotAcceptingPassengers` is new | Map it to upstream's `R.string.crowding_not_accepting_passengers`. It used to count as `Crowded`. |
| `StationPageTest`, `TripPageTest`: `StopOverview` needs `timeOrdered` | Build it in one shared helper in `LiveUpdateFixtures`, so the next change is one edit. |
| `MirroredUpstreamTest`: `TripDetailsPage` fingerprint | Upstream adds `Parking` to the alert specs without route IDs. The fork's page only opens `Downstream` alerts, as upstream's `TripDetailsView` callback does, so no code change: set `932e29709696d730`. |

With the first three stubbed: 247 of 248 tests pass (the fingerprint), lint shows nothing new in
`fork/`, and the prod release build passes `check-apk.sh`.

One silent difference to check during the rebase: `TripDetailsPageFilter` gains `isLastTrip`
(default false). `LiveUpdateRequest` doesn't carry it, so the fork's trip page may hide a last
trip's scheduled time where upstream's shows it.

**Other rebase notes on the reviewed commits:** the new upstream UI dependencies (`LiveIcon`,
`NavTextButton`, `ButtonDefaults.contrast`) fail at compile time if they change, as intended. The
snackbar is a copy of upstream's toast styling with no fingerprint; upstream has since adjusted its
padding. That is cosmetic, and not worth a fingerprint. `ExpressiveMotion` still compiles on
Material3 1.5.0; whether 1.5.0 makes it unnecessary was not checked.

The fork rebases onto upstream release tags, so this arrives with the next release that has these
commits. The canary workflow should be reporting it; its runs were not checked.

## Checked, no finding
- **Upstream:** no upstream or `shared/` edits, so no iOS impact. New strings are fork-only
  English.
- **Performance:** the range adds no service work, sockets, polling or wakeups. The overlay and
  card recompose on each published update, and what they compute is small. Fast animation values
  (track position, tracker, pill fill, press scale) are read in draw or layer phases. Text fitting
  is remembered. The one continuous animation, the loading track, stops with the first state. No
  profiling or recomposition counts were taken.
- **Stability:** no new listeners, caches or scopes that outlive their screen. Starting the service
  from Undo is a foreground action.
- `LiveUpdateProgress` gives the notification and the card the same segments, points and tracker
  rule; the refactor keeps the notification's behavior.
- The full-width overlay: touches beside the pills hit no pointer-input node (code; README phone
  step 5 covers it).

---

# Deferred

## R3. The card crowds out the stop list (High)

**Declined (Mark, 2026-12-19):** the stop list scrolls, so crowding is acceptable. Note that
scrolling needs the list to have some height; landscape and large font were not tried on a phone.

**Where:** `LiveTripScreen.kt:466-484` (`status()` is above the scrolling column),
`LiveTripStatusCard.kt:144-211`.

**What happens.** The card never scrolls and never shrinks. Measured heights of the card alone:

| Font scale | Card | Card with the settings warning |
|---|---|---|
| 1.0 | 164 dp | not measured |
| 1.3 | 172 dp | not measured |
| 2.0 | 202 dp | 341 dp |

Upstream's small sheet is 200 dp (`component/sheet/BottomSheetScaffold.kt:81`) and also holds the
drag handle, the header and padding. So at the small detent the card is always cut off, which
contradicts the design's "shows at every sheet detent". The medium sheet is 56 % of the height: in
landscape (about 400 dp) that is about 224 dp, so no stop row shows. At font scale 2 with the
warning, the card takes most of a portrait sheet. The stop list is where the destination is picked,
and nothing tells the rider why it is gone.

**Proposed approach.**
1. Pass the card a compact flag when space is short: small detent, or less than about 480 dp of
   height, or font scale at or above 1.5. Compact shows the primary line and the track with ⋮.
   Decide it from size and font scale only, so the height still doesn't change during a trip.
2. Move the settings warning out of the pinned area: make it the first item of the scrolling
   column.

Alternative: put the whole card inside the scrolling column when space is short. Simpler, but the
card scrolls away.

**Tests.** `LiveTripScreenTest` with `qualifiers = "w800dp-h360dp"` and at font scale 2: a stop row
is displayed. Compact and full card heights stay constant over `cardStates`. Check all three
detents on a phone.

## R4. Values and labels are cut off at large font sizes (Medium)

**Deferred:** visual change, not wanted now.

**Where:** `LiveTripStatusCard.kt:229-236`, `:244-271`, `:414-469`.

**What happens** at font scale 2 on 360 dp:
- The ride value "1 hr 15 min" is ellipsized in its half-width cell, even at the 18 sp minimum
  (reproduced). The rider loses the number, not a label.
- The primary value is measured first and takes the width it wants. With "12:45 PM" the label gets
  97 dp, and even the short label "boarding" needs 121 dp (reproduced).
- The riding clock-time label has no short form (`at %1$s`, `LiveTripCardFacts.kt:240-241`), so a
  long destination is cut.
- Code: a long next-stop name is ellipsized at 18 sp in its cell, and at this scale that is most
  names.

The existing large-font tests check the card's height and one value ("4 min"), so they pass.

**Proposed approach.** Choose the layout from font scale and width only, so height stays stable:
- At font scale 1.5 and above, stack the two secondary cells, and put the primary label under its
  value.
- Give the riding clock-time label a short second form ("arrival").
- Consider "1h 15m" for the card's duration.
- Let the next-stop value use two lines (hold two lines of height for it).

Do this with R3: stacking adds height.

**Tests.** For every `cardStates` entry at scales 1, 1.3 and 2 on 360 dp, with a 12:45 PM time and a
75-minute ride: no numeric value has `isLineEllipsized`. The primary `ShownLabel` fits its width.

## R5. The bar's first line can cut off the time (Medium)

**Deferred:** visual change, not wanted now.

**Where:** `LiveUpdateText.kt:175-194` and `:223-240`, `LiveUpdateOverlay.kt:603-608`.

**What happens.** The bar is one line with an ellipsis. `statusText` puts the stop before the time
for clock times ("Arrives at {stop} at {time}"), so a long stop name removes the time. With a
destination, line 2 shows the destination ETA, so the boarding time then shows nowhere on the bar.
The notification title was built numbers-first to avoid exactly this (`LiveUpdateText.kt:66-69`).

**Proposed approach.** Give `barText` numbers-first strings ("10:45 PM · {stop}", "No prediction ·
{stop}" or similar) without changing `statusText`'s other users. Keep the full sentence as the
bar's semantics if the short one reads poorly in TalkBack. The design's phone step asks the bar to
wrap at large font sizes; either allow two lines at large scale or drop that step.

**Test.** `LiveUpdateTextTest`: each label's bar title starts with its time when it has one.

## R6. Low contrast of the route-colored track (Medium)

**Deferred:** visual change, not wanted now.

**Where:** `LiveTripStatusCard.kt:476-571`.

**What happens.** The filled track, the stop points, the tracker ring and the tracker icon are all
the raw route color on the card (`fill3`: white, or black in dark mode). Against WCAG's 3:1 for
graphics:

| Route color | On white | On black |
|---|---|---|
| Bus `#FFC72C` | **1.6** | 13.5 |
| Orange `#ED8B00` | **2.5** | 8.3 |
| Blue `#003DA5` | 9.5 | **2.2** |
| Commuter rail `#80276C` | 8.7 | **2.4** |

For buses in light mode the progress is close to invisible: yellow on white, next to an empty track
of `#E5E5E3`.

**Proposed approach.** Draw the tracker as a route-colored disc with the icon in
`state.routeTextColor`, as the badges are, with a thin `R.color.text` outline. When the route color
is under 3:1 against `fill3`, outline the filled part too. Put the contrast rule in a small pure
function and test it with the four colors above.

Also fix the comment at `LiveUpdateOverlay.kt:440`: the darker fill lowers contrast slightly for
black-text routes (bus). It stays well above the limit, so no code change is needed there.

## R10. Two pills hide the bottom of upstream's lists (Low)

**Deferred:** visual change, not wanted now.

**Where:** `LiveUpdateOverlay.kt:229-243`.

On an untracked trip page while tracking, the Track pill and the chip stack to about 115 dp plus
margin over upstream's list, which has no matching inset, so its last rows can't be scrolled clear.
The fork can't pad upstream's lists without an upstream edit. Check how bad it is on a phone first.
If it matters, options are: a smaller Track pill, or one row with the chip when both show.
Otherwise list it under "Known limitations" in the README.
