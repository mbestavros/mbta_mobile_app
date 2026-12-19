# Plan: a tracked-trip bar everywhere, and a status card instead of the tracking sheet

## Context
The fork has one pill, and it does one job at a time (`PillKind.Track | Picker | Return` in
`LiveUpdatePillModel.kt`, chosen in `LiveUpdateOverlay`). That causes two problems:

1. **The tracked trip disappears.** When a page shows a trip you aren't tracking, `trackFilter`
   wins and the pill turns into "Track this trip" (`LiveUpdateOverlay.kt:116-117`). To get back to
   the trip you're tracking, you have to leave the page.
2. **The tracking sheet repeats things.** Now that you pick the destination by tapping a stop,
   `TrackingSheet` (`LiveUpdateTrackingSheet.kt`) holds only a status header, the "turn on Live
   Updates" warning, "Clear destination" and "Stop tracking". The trip info that matters most
   (countdown, ETA, ride time, next stop) is hidden one tap behind the pill, and it is shown
   nowhere on the trip page itself.

The design uses an established Android pattern: the **media mini-player → Now Playing** model,
plus the **Android 16 Live Update status-bar chip**. Something ongoing gets a small surface that
is always there and returns you to it, and a full view that holds the details and the controls.
A *contextual* action ("track this other trip") is a separate control with its own Material
role: the extended FAB.

Your decisions: the bar's tap target stays **phase-dependent** (waiting → stop details at the
boarding station, riding → the trip page). Showing both trips uses a **bar + extended FAB**.

> **Revised 2026-12-15:** the look of the bar, the FAB, the card's ⋮ menu and the snackbar is
> replaced by the "Visual design revision" section at the end. The behavior below is unchanged.
> **Revised again 2026-12-17:** "Visual design revision 2" at the end replaces revision 1's look.

## UX design

### A. Tracked-trip bar (replaces the Return/Picker pill)
- It shows on every MainActivity screen while a trip is tracked, **including pages of other
  trips**. It is hidden only on the fork's trip page, which the status card covers (just as the
  mini-player hides on Now Playing).
- It looks like the current pill: route colors, route badge or a spinner while starting, a shadow,
  and the same slide in and out and color animation. It stays full width at the bottom, above the
  tabs on entry screens (`TAB_BAR_HEIGHT` logic unchanged).
- Its content is **live status**, not a call to action, so it is useful at a glance:
  - Line 1: `LiveUpdateTextFormatter.statusText` ("4 min to Harvard", "Arriving at Park Street").
  - Line 2: `subText` ("ETA 6:01 PM · 19 min ride"). If there is no destination and the tap opens
    the trip page, line 2 shows "Choose destination" instead, so you still learn the feature.
  - A trailing chevron shows that it opens something (mini-player convention). It is decorative
    and has no semantics of its own.
- Tap target (phase-dependent, as decided). This is the same rule as today, with Picker and
  Return merged into one kind:
  - If you're already on the trip's "home" (the tracked trip's upstream page, or the boarding or
    destination station while waiting), a tap opens the fork's trip page (`openTripPage`).
  - Otherwise, a tap goes home (`returnToTrip`): stop details while waiting, the trip page while
    riding.
- The overlay `ComposeView` becomes full width (`MATCH_PARENT`, `Gravity.BOTTOM`) so the FAB can sit
  at the screen's bottom end. Touches that hit no Compose node pass through to upstream's UI.
- Accessibility: one merged button. `onClickLabel` names the action ("Open trip tracking" /
  "Choose destination"), so TalkBack reads "…double-tap to choose destination". The content
  description starts with the route ("Red Line to Ashmont, 4 min to Harvard"). There is **no**
  `liveRegion`, so it doesn't announce every minute. The bar is at least 48 dp tall.

### B. "Track this trip" extended FAB (contextual)
- It shows whenever `page.trackableFilter` is a trip other than the tracked one. That is today's
  condition, but now it is **in addition to** the bar, not instead of it.
- It is an M3 `ExtendedFloatingActionButton` (the content overload: the `icon`/`text` overload
  clears the label's semantics) at **bottom-end**, 12 dp above the bar, or in the
  bar's place when nothing is tracked. It has the page trip's route colors and badge, and the
  text "Track this trip".
- It keeps `SwitchTripDialog` when a trip is already tracked, with no change in wording. When you
  confirm, the FAB exits (scale+fade) and the bar crossfades to the new route (the color
  animation already exists).
- The FAB and the bar are separate focus targets. Traversal order is the FAB, then the bar.

### C. Trip status card on the fork's trip page (replaces the tracking sheet)
- It is pinned **between `TripDetailsPageHeader` and `ErrorBanner`** in `LiveTripScreen.Page`,
  outside the scrolling list. So it shows at every sheet detent, including the collapsed one, and
  with "Hide maps".
- It mirrors the Live Update, so the notification, the bar and the card always say the same
  thing. It uses one formatter (`LiveUpdateTextFormatter.format`):
  - The headline is `title` ("4 min · 2 stops away" / "3 stops to Downtown Crossing").
  - Below it: `subText` (route and crowding / "Next: Park Street" / "Get off at …") and `text`
    (ETA, ride time).
  - A `LinearProgressIndicator` from `progress/progressMax` matches the `ProgressStyle` bar on
    the lock screen.
  - If there is no destination, a hint line reads "Tap a stop to choose where you get off".
- When `!canPostPromoted`, an inline warning row ("Turn on Live Updates in settings", linking to
  the promotion settings) is moved here from the sheet as is.
- A trailing **overflow `IconButton` (⋮, 48 dp, "Trip tracking options")** opens a `DropdownMenu`
  with "Clear destination (X)" (only when a destination is set) and "Stop tracking". Android
  convention puts secondary and destructive actions in overflow, not one stray tap away.
- "Stop tracking" shows a **Snackbar with Undo** instead of a confirmation dialog. Material
  prefers undo for actions you can recover from. Undo calls `controller.track` again with the
  saved request, including the destination. If that turns out to be hard, fall back to stopping
  at once with no undo, as today.
- When tracking ends or moves to another trip while the page is open, the card goes away (the
  service stops publishing a finished session, so there is no finished state to show). The page
  stays up, as before.
- Accessibility: the card is a semantic group, its headline is `heading()`, and the menu items
  have labels. There is no live region.

### Result
`TrackingSheet`, `LiveTripPill`, `TrackedSheet`, `PillKind.Picker` and `PILL_CLEARANCE` go away
(the card is at the top, so the list's last row no longer needs room for the pill). There is no
bottom sheet anymore, but every action still has a place: the destination is picked by tapping a
stop, and clearing it and stopping tracking are in the card's menu and in the notification's
"Stop".

## Implementation (all under `fork/android/liveUpdate/`, no upstream edits)
1. **`LiveUpdatePillModel.kt`**: change `PillKind` to `Track` (FAB) and `Tracked` (bar). Keep
   `trackRouteById` and `trackedRoute`.
2. **`LiveUpdateOverlay.kt`**:
   - Compute the bar and the FAB separately. `current = session` (no longer hidden by
     `trackFilter`). Keep `showsPicker` only to choose the tap target and the click label.
   - Add `TrackedTripBar(content, onClick, onClickLabel)`, built from the existing
     `AnimatedLiveUpdatePill` and `LiveUpdatePill`/`Pill`. Add the chevron and the
     `onClickLabel` parameter on `clickable`.
   - Add `TrackTripFab`: `AnimatedVisibility` + `ExtendedFloatingActionButton` with `PillBadge`.
   - Lay them out in a bottom `Column(horizontalAlignment = End)` with the existing bottom padding
     rules.
   - Remove `LiveTripPill` and `TrackedSheet`.
   - Keep `DestinationMapPin` and `CheckSentLinks`. Today `onTrackedTripPage` needs `current`,
     which `trackFilter` used to null out. Recheck that logic so the map pin still shows only on
     the tracked trip's page.
3. **New `LiveTripStatusCard.kt`** (replaces `LiveUpdateTrackingSheet.kt`; `git rm` the old
   file): `LiveTripStatusCard(session, …)` and a stateless `LiveTripStatusCardContent(state,
   canPostPromoted, destinationName, onClearDestination, onStop, onOpenSettings)` for tests.
   Move `canPostPromoted` and `openPromotedSettings` into it.
4. **`LiveTripScreen.kt`**: replace the `pill` slot with `status: @Composable () -> Unit`, placed
   after the header. Wire it to `LiveTripStatusCard(request.tripId, controller)` in the route
   composable. Host the Snackbar in the screen's `Box` (`SnackbarHost` at bottom-center). Drop
   `PILL_CLEARANCE`.
5. **`LiveUpdateText.kt`**: add `barText(state, strings, choosingDestination): Pair<String,
   String?>` so the bar's two lines are tested with the rest of the formatter.
6. **`live_update_strings.xml`**: remove the unused `live_update_sheet_*` strings and
   `live_update_overlay_return` / `_tap_stop`. Add `live_update_bar_open` ("Open trip tracking"),
   `live_update_options` ("Trip tracking options"), `live_update_card_choose_hint`,
   `live_update_stopped` ("Stopped tracking"), `live_update_undo`. Keep `live_update_sheet_enable`,
   renamed to `live_update_card_enable`. Fork strings stay English only. Nothing is needed in iOS's
   `Localizable.xcstrings`.
7. **`README.md`**: update the pill bullets, the `LiveUpdateTrackingSheet` table row, the phone
   test steps 3, 4, 5 and 8, and "Known limitations".
8. Save this plan as `fork/planning/tracked-trip-bar.md`. `git mv` it to `archive/` when it's done.

## Tests
- `LiveUpdateOverlayAccessibilityTest`, following its existing pattern:
  - On an untracked trip page while tracking, both the FAB ("Track this trip") and the bar show,
    and each is a separate button.
  - The bar's `onClickLabel` is "Choose destination" on the boarding station page while waiting,
    and "Open trip tracking" elsewhere.
  - The FAB hides on the tracked trip's page.
  - Confirming the switch dialog keeps one bar.
- New `LiveTripStatusCardTest` (Robolectric Compose):
  - The headline is a heading and the menu button has a label.
  - The menu shows "Clear destination" only with a destination.
  - "Stop tracking" calls `stop` and shows the Snackbar. Undo calls `track` with the same request.
  - The promotion warning shows only when `canPostPromoted` is false.
- `LiveTripScreenTest`: the status slot renders above the list, and the list keeps only its
  navigation bar padding.
- `LiveUpdateTextTest` (or wherever the formatter is tested): `barText` while waiting, riding, and
  finished, with and without a destination.

## Verification
- `./gradlew -I fork/android/fork.init.gradle :androidApp:testStagingDebugUnitTest --tests '*liveUpdate*' --quiet --console=plain`
- `./gradlew -I fork/android/fork.init.gradle spotlessApply --quiet --console=plain`
- `./gradlew -I fork/android/fork.init.gradle :androidApp:installDevOrangeDebug`, then on the phone:
  1. Track trip A. Open trip B's page: the bar (A, live status) and the FAB (B) both show. Tap the
     bar: you return to A. Go back to B, tap the FAB, and confirm: the bar animates to B.
  2. While waiting, on the boarding station: the bar says "Choose destination" and opens the trip
     page. From Favorites, it opens stop details.
  3. On the trip page: the card matches the notification text and the progress bar at the
     Small, Medium and Large detents, and with "Hide maps". In the ⋮ menu, Clear destination works.
     Stop tracking shows the Snackbar, and Undo brings tracking back.
  4. Use TalkBack on the bar, the FAB, the card and the menu. Use the largest font size: the bar
     and the card wrap rather than clip.
  5. Use dark mode, and a route with light colors (Silver Line, a bus) to check contrast for the
     FAB and the bar.

## Visual design revision (2026-12-15)
The first version's controls were stock Material and didn't match the app: a bar filled with the
tracked route's color under an extended FAB filled with the page trip's color (two clashing
colors on a map that already draws both lines), three different shapes and elevations, a badge
that needed an outline to show up on its own color, a Material-icons ⋮ menu (upstream uses
FontAwesome icons and never uses dropdown menus), an M3 default snackbar, and red error text for
an opt-in nudge. The controls now use upstream's vocabulary:

- **White means status, blue means action.** The bar is a card like upstream's route cards
  (`haloContainer`: `fill3`, the halo outline, 8 dp corners). "Track this trip" is upstream's key
  `Button` with `LiveIcon`, and no route badge, since the page header names the route.
- **Route color is identity only:** the `RoutePill` badge, in its own colors with no outline, and a
  3 dp progress line along the bar's bottom edge. It mirrors the notification's `ProgressStyle`
  and the card's bar, and it is cleared from the semantics.
- **One elevation (3 dp)** for the bar and the button. Their end edges line up, and the column is
  capped at 600 dp.
- **The status card** has visible buttons instead of the ⋮ menu: `NavTextButton` with
  `contrast()` for "Stop tracking", which Undo makes safe to show, and a key `TextButton` for
  "Clear destination" (its content description names the stop). They are in a `FlowRow`, so they
  wrap at large font sizes. The warning row uses `fa_bell_filled` and key, not the error color.
- **The Undo snackbar** is styled like upstream's toasts (`BarAndToastScaffold`).
- `PillKind`, `OverlayPage.pageRouteId` and `LiveUpdatePillModel.trackRoute*` are gone: the
  button no longer needs the page trip's route.

## Visual design revision 2 (2026-12-17)
This replaces revision 1's *look*. The behavior is unchanged. Revision 1's full-width white card
had a 13 sp `deemphasized` subtitle that was harder to read than the old pill, lost the old pill's
width-morphing animation, and its blue key button clashed with the route-colored app. The
controls now follow Material 3 Expressive in upstream's colors:

- **The chip is the old pill again:** filled with the route color, with the route text color for
  both lines, the outlined `RoutePill` badge, content-hugging and centered (capped at 600 dp), and
  a 6 dp shadow. The Live Update's progress is a darker fill inside the pill (black at 14 %), which
  only adds contrast to white text and is draw-only for screen readers.
- **"Track this trip" is the same pill in the viewed trip's route colors**, with its badge and the
  live data icon, stacked centered above the chip. `OverlayPage.pageRouteId` and
  `LiveUpdatePillModel.trackRouteById` are back.
- **Expressive motion by hand.** Material 3 1.4.0 keeps `MotionScheme.expressive()` internal and
  has no `LoadingIndicator`, wavy progress, `MaterialShapes` or `ButtonGroup`, and raising it is an
  upstream Gradle edit. `ExpressiveMotion` copies the Expressive spring tokens. The pills spring in
  and morph their width, titles roll up into place, colors use effects springs, and pills and
  buttons square off and shrink a little while pressed (`pressMorphShape`, `pressScale`).
- **The status card** stays white on the route-colored page, with 16 dp corners, a 20 sp headline
  that rolls on change, and 15 sp detail lines. `TripProgressTrack` draws the notification's
  `ProgressStyle` (same segments and points from `LiveUpdateProgress`, with the mode icon as a
  tracker that glides on a spring) and reports its range to screen readers. The buttons are a
  tonal "Clear destination" pill and upstream's contrast "Stop tracking" pill. There is no key blue
  anywhere in the fork's controls; the warning's bell uses the text color.

### Revision 2 follow-up (2026-12-18): legibility and motion
- **Legibility in dark mode.** Upstream's `deemphasized` is `#8A9199` at 60 %, under 3:1 on the
  card's black, and `fill2` (`#192026`) barely shows on it. The card's secondary lines, hint and
  warning chevron now use the text color at 78 % (about 9:1 in both modes). The empty track and
  the tonal "Clear destination" pill use `fill1`, which shows on white and on black.
- **The pills move together.** Each pill's layout space now opens and closes with it (on a spring
  that doesn't bounce, `slowEffects`), so the Track pill rides with the chip instead of jumping
  when an animation ends, and a tapped Track pill folds into the chip in place. The subtitle only
  fades; the pill's `animateContentSize` alone springs its size, so two size animations no longer
  chase each other. The title roll clips only top and bottom, so the old title isn't cut at the
  new title's width while it rolls out.

## Revision 3 (2026-12-18): a focused card
- **Only new facts.** The card repeated the page: the header has the route and direction,
  upstream's vehicle row the next stop and crowding, the stop list the boarding stop and every
  stop's time. It now shows big numbers from `LiveUpdateTextFormatter.cardSummary`, with labels
  that change by stage, above the progress track:
  - Waiting, no destination: the countdown ("until boarding") and the stops away.
  - Waiting, with destination: the countdown, the arrival clock ("arrive at X") and the ride.
  - Riding: the countdown ("to X"), the arrival clock and the stops left.
  - Finished or without predictions: one line in their place.
  The first number is larger, the card's heading, and rolls on change. Each number reads with its
  label as one item to screen readers. The notification keeps `format`.
- **Actions behind ⋮.** "Clear destination" and "Stop tracking" are rarely used, so they moved to
  a ⋮ menu in the card's corner ("Tracking options"). Tapping the current destination stop also
  offers "Clear destination" in its sheet, whose buttons use upstream's contrast colors instead of
  key blue.
- **Numbers stay on one line.** "Boarding now" and "Arriving now" as the first number wrapped at
  normal font sizes and made the card twice as tall. While boarding or arriving, the number is now
  "Now" and the label carries the rest ("boarding at X", "arriving at X"), so every value is at most
  a clock time long. Each value is also one line with `TextAutoSize.StepBased` (down to 18 sp), so
  a narrow phone or a large font size shrinks it instead of wrapping it. Labels still wrap to two
  lines.

## Revision 4 (2026-12-19): fixed places for the card's numbers
- **Problem.** The numbers sat in a `FlowRow` with 2-line labels, so the card had one row or two
  depending on how wide the text was. `cardSummary` returned a list and dropped facts by state,
  so the others moved up a place, and a roll animation could turn one kind of fact into another.
  The "Tap a stop…" hint row also came and went with the destination.
- **Layout.** A headline row (the countdown, full width beside ⋮), then two equal cells
  (`weight(1f)`): the arrival on the start side, the measure (stops away, the ride, or stops
  left) on the end side. Every value is one line (auto-size), every label one line (ellipsis;
  screen readers hear it in full). The grid's height depends only on the font scale.
- **Slots, not a list.** `CardSummary(headline, arrival, measure, message)`, and
  `CardStat.value` is nullable. A slot shows its fact whenever the trip has it, even if the
  headline repeats it ("Now / arriving at E" keeps the arrival time and the stops left), and a
  dash only when it doesn't. Screen readers skip the dash.
  - Waiting, no destination: countdown | – "tap where you get off" | stops away (– while boarding).
  - Waiting, destination: countdown | arrival "arrive at E" | ride.
  - Riding: countdown "to E" | arrival | stops left.
  - No predictions: all dashes, with "Waiting for predictions" under the headline, so the card
    doesn't jump when the first one arrives. Loading looks the same. Finished: just the message.
- **The hint row is gone.** Its job moved into the arrival cell, which a destination fills in
  place.
- **Tests.** `cardStatsKeepOneHeight…` renders 7 states (long stop names too) at font scale 1
  and 2 and checks one height. These and the one-line test run under Robolectric's
  `GraphicsMode.NATIVE`: the default legacy mode fakes text metrics, so text never wraps there
  and a layout test passes whatever the layout does (a mutation check proved it).

## Revision 5 (2026-12-19): a 2×2 grid of the most useful facts
- **Problem.** Revision 4's headline had a row to itself, but its value is at most 8 characters,
  so the row was mostly empty.
- **Inventory.** The facts the card can show, with their longest text: the countdown ("10:45 PM",
  label "arriving at {stop}"), leaves the boarding stop (clock), arrival at the destination
  (clock), ride ("1 hr 15 min"), stops away and stops left (2 digits), next stop (a stop name, up
  to about 40 characters for buses), crowding, and the destination nudge. Stop names are the only
  unbounded text. A half cell fits about 10 characters of a 24 sp value and about 20 of a 13 sp
  label on a 360 dp phone.
- **Options considered.** A: a 2×2 grid with a larger hero. B: a hero with a list of 3 small
  facts beside it. C: four equal quadrants. D: a one-line headline sentence over two cells. **A**
  was chosen. The card now repeats the stop times and the next stop the page also shows, because
  they are the most useful at a glance. Crowding stays out.
- **Recipes.** `CardSummary(hero, cells)` with 3 cells. Each cell takes the first of its
  candidates that applies and isn't shown yet (`CardFact` tells them apart):
  - Waiting: [leaves, stops away] · [stops away, pick a destination] · [pick] without a
    destination, or [leaves, stops away] · [arrival] · [ride, stops away] with one.
  - Riding: [arrival, stops left] · [stops left, next stop] · [next stop, ride].
  - No repeats: a clock-time countdown drops "leaves" (waiting) or the arrival (riding), and so
    does "Now arriving". While boarding, the stops away don't apply.
  - A dash means only "not known yet" (no predictions, no vehicle position). Blank cells go last.
- **Layout.** Two rows of two `weight(1f)` cells, bottom-aligned so labels share a line. The
  hero is `title1Bold` and the others `title2Bold`. The ⋮ moved to the end of the track row, and
  its touch target overhangs the row (`wrapContentHeight(unbounded = true)`) instead of making
  it taller. Each value sits over an invisible one-line placeholder of its style, so a value that
  shrinks to fit (a long next stop) can't shorten its row.
- **Motion.** `RollingText` animates on `(fact, value)`. The same fact rolls, and a different
  fact crossfades.
- **Tests.** The height test covers 10 states at font scale 1 and 2 under native graphics. A
  mutation that removes the line-height placeholder fails it at both scales.

## Revision 6 (2026-12-19): a fact catalog and a sentence headline
- **Problem.** Revision 5's grid showed four facts, but the hero no longer stood out, and the
  hand-written recipes (a candidate list per cell) were hard to extend.
- **Layout (option D).** Three facts. The primary fact is a sentence on its own line: the value in
  `largeTitleBold` (36 sp) and its label in `headline` (17 sp) beside it, "4 min until boarding
  at Harvard". Below, two `weight(1f)` cells, each a `title2Bold` value over a `footnote` label.
  The ⋮ stays at the end of the track row. The label sits on the value's baseline by bottom
  alignment plus the difference of the two styles' descents: `alignByBaseline` broke because a
  value rolling in reports its moving baseline.
- **Labels that fit.** Each fact gives its labels longest first ("until boarding at {stop}",
  "until boarding"). `FittedLabel` measures them and shows the longest that fits on one line;
  only the last can end in "…". Screen readers always hear the first.
- **Catalog.** `LiveTripCardFacts.kt`: each `CardFactSpec` has a `CardLine` (primary or
  secondary), an importance per `JourneyStage` (waiting without a destination, waiting with one,
  riding; 1 is highest, missing means never), and a `resolve` that returns null when the fact
  doesn't apply, including when the primary already says it. `CardFacts.summary` shows the top
  primary fact and the top 2 secondary facts, by importance alone, left to right. A dash (not
  known yet) keeps its slot, so facts fill in place when predictions arrive.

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

- **Adding a fact.** Add a `CardFact` and a `CardFactSpec` with its line, importances and
  `resolve`. The catalog tests check that each fact has one spec, a stage, and an importance no
  other fact in its line shares at that stage.
- **Change from the plan.** The plan ranked known values before unknown ones. That would let a
  dash and a known fact swap places when predictions arrive, and it ranked the nudge (always a
  dash) below "leaves". Importance alone keeps each fact in its slot.
- **Tests.** Per-stage results, catalog and selection invariants, labels longest first, the
  height test over 14 states at font scale 1 and 2, and a short label on screen with the full
  one read by TalkBack. Mutations that disable label fitting or remove the line-height
  placeholder each fail a test.
