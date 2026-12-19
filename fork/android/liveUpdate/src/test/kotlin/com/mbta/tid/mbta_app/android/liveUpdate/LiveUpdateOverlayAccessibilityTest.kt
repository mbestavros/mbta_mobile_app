package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.mbta.tid.mbta_app.android.MyApplicationTheme
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.model.Vehicle.CurrentStatus.InTransitTo
import com.mbta.tid.mbta_app.model.Vehicle.CurrentStatus.StoppedAt
import kotlin.math.abs
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A plain Application: MainApplication needs Firebase, which unit tests don't have.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveUpdateOverlayAccessibilityTest {
    @get:Rule val compose = createComposeRule()

    private fun string(id: Int, vararg args: Any) =
        RuntimeEnvironment.getApplication().getString(id, *args)

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private val hasNoRole = SemanticsMatcher.keyNotDefined(SemanticsProperties.Role)
    private val isHeading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private val f = LiveUpdateFixtures()

    private val waitingState by lazy {
        val snapshot = f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes))
        val anchor = checkNotNull(TrackingAnchor.from(snapshot, f.request))
        LiveUpdateStateCalculator.compute(snapshot, f.request, anchor, true, f.now)
    }

    private fun setCard(
        destinationName: String?,
        state: LiveUpdateState? = waitingState,
        canPostPromoted: Boolean = true,
        onClearDestination: () -> Unit = {},
        onStop: () -> Unit = {},
        onOpenSettings: () -> Unit = {},
    ) {
        compose.setContent {
            MyApplicationTheme {
                LiveTripStatusCardContent(
                    state = state,
                    canPostPromoted = canPostPromoted,
                    destinationName = destinationName,
                    onClearDestination = onClearDestination,
                    onStop = onStop,
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }

    private fun hasClickLabel(label: String) =
        SemanticsMatcher("has click label $label") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == label
        }

    private val hasNoRangeInfo =
        SemanticsMatcher.keyNotDefined(SemanticsProperties.ProgressBarRangeInfo)

    private val red = f.route

    @Test
    fun trackButtonIsOneButtonThatNamesTheRoute() {
        var clicks = 0
        val label = string(R.string.live_update_overlay_track)
        compose.setContent {
            MyApplicationTheme { TrackTripButton(PillRoute(red, null), onClick = { clicks++ }) }
        }

        // The text and the badge are in the merged button, so TalkBack reads both (unlike M3's
        // icon and text extended FAB, which clears the text).
        compose
            .onNode(hasText(label) and hasClickAction())
            .assert(hasRole(Role.Button))
            .assert(hasContentDescription("Red Line", substring = true))
            .assertIsEnabled()
            .performClick()
        assertEquals(1, clicks)
    }

    private fun barContent(starting: Boolean) =
        PillContent(
            PillRoute(red, null),
            starting = starting,
            title = "4 min to Park Street",
            subtitle = "ETA 9:30 AM",
            clickLabel = string(R.string.live_update_bar_open),
            progress = 0.4f,
        )

    private fun setPill(starting: Boolean, onClick: () -> Unit = {}) {
        compose.setContent {
            MyApplicationTheme { TrackedTripBar(barContent(starting), onClick = onClick) }
        }
    }

    @Test
    fun barNamesTheRouteTheStatusAndWhatATapDoes() {
        var clicks = 0
        setPill(starting = false) { clicks++ }

        compose
            .onNodeWithText("4 min to Park Street")
            .assert(hasRole(Role.Button))
            .assert(hasContentDescription("Red Line", substring = true))
            .assert(hasText("ETA 9:30 AM"))
            .assert(hasClickLabel(string(R.string.live_update_bar_open)))
            .assertHasClickAction()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun barProgressFillAddsNothingForScreenReaders() {
        setPill(starting = false)
        compose.waitForIdle()

        compose.onNodeWithText("4 min to Park Street").assert(hasNoRangeInfo)
        compose
            .onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
                useUnmergedTree = true,
            )
            .assertCountEquals(0)
    }

    @Test
    fun startingBarSaysSoInsteadOfTheBadge() {
        compose.mainClock.autoAdvance = false
        setPill(starting = true)
        compose.mainClock.advanceTimeBy(1_000)

        compose
            .onNodeWithText("4 min to Park Street")
            .assert(hasRole(Role.Button))
            .assert(hasContentDescription(string(R.string.live_update_overlay_starting)))
            .assertHasClickAction()
    }

    @Test
    fun trackButtonAndTrackedBarAreSeparateButtons() {
        var tracks = 0
        var opens = 0
        compose.setContent {
            MyApplicationTheme {
                LiveUpdateBottomControls(
                    track = PillRoute(red, null),
                    bar = barContent(starting = false),
                    bottomPadding = 16.dp,
                    onTrack = { tracks++ },
                    onOpenTracked = { opens++ },
                )
            }
        }
        compose.waitForIdle()

        compose
            .onNodeWithText(string(R.string.live_update_overlay_track), useUnmergedTree = true)
            .assertExists()
        compose
            .onNode(hasText(string(R.string.live_update_overlay_track)) and hasClickAction())
            .assert(hasRole(Role.Button))
            .performClick()
        assertEquals(1 to 0, tracks to opens)
        compose
            .onNode(hasText("4 min to Park Street") and hasClickAction())
            .assert(hasRole(Role.Button))
            .performClick()
        assertEquals(1 to 1, tracks to opens)
    }

    @Test
    fun withoutATrackedTripOnlyTheTrackButtonShows() {
        compose.setContent {
            MyApplicationTheme {
                LiveUpdateBottomControls(
                    track = PillRoute(red, null),
                    bar = null,
                    bottomPadding = 16.dp,
                    onTrack = {},
                    onOpenTracked = {},
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(string(R.string.live_update_overlay_track)).assertExists()
        compose.onNodeWithText("4 min to Park Street").assertDoesNotExist()
    }

    @Test
    fun statusCardProgressTrackAddsNothingForScreenReaders() {
        // The facts above say the same in words. A bare percentage of stops since tracking
        // started means nothing to the rider.
        setCard("Davis")
        compose.waitForIdle()
        compose
            .onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
                useUnmergedTree = true,
            )
            .assertCountEquals(0)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // The track draws, so its geometry runs.
    fun statusCardTrackNarrowerThanItsTrackerDrawsWithoutCrashing() {
        compose.setContent {
            MyApplicationTheme {
                Box(Modifier.width(80.dp)) {
                    LiveTripStatusCardContent(
                        state = waitingState,
                        canPostPromoted = true,
                        destinationName = null,
                        onClearDestination = {},
                        onStop = {},
                        onOpenSettings = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureToImage()
    }

    @Test
    fun statusCardLoadingTrackAddsNothingForScreenReaders() {
        // The heading already says the trip is loading.
        setCard(destinationName = null, state = null)
        compose.waitForIdle()
        compose
            .onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
                useUnmergedTree = true,
            )
            .assertCountEquals(0)
    }

    @Test
    fun statusCardWhileLoadingStillHasAHeading() {
        setCard(destinationName = null, state = null)

        compose.onNodeWithText(string(R.string.live_update_placeholder_text)).assert(isHeading)
        // The empty slots' dashes aren't read.
        compose
            .onNodeWithText(string(R.string.live_update_stat_empty), useUnmergedTree = true)
            .assertDoesNotExist()
    }

    private fun openOptions() {
        compose
            .onNodeWithContentDescription(string(R.string.live_update_card_options))
            .assert(hasRole(Role.Button))
            .assertHasClickAction()
            .assertIsEnabled()
            .performClick()
    }

    @Test
    fun cardActionsWaitBehindTheOptionsButton() {
        setCard("Davis")

        compose.onNodeWithText(string(R.string.live_update_card_stop)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.live_update_card_clear)).assertDoesNotExist()
        openOptions()
        compose.onNodeWithText(string(R.string.live_update_card_stop)).assertExists()
        compose.onNodeWithText(string(R.string.live_update_card_clear)).assertExists()
    }

    @Test
    fun cardStatsReadAsOneItemEachAndTheFirstIsTheHeading() {
        setCard(destinationName = null)

        // "4 min until boarding at C", then "1" over "stop away", and the nudge.
        compose
            .onNode(
                hasText("4 min") and
                    hasText(
                        string(
                            R.string.live_update_stat_until_boarding_at,
                            waitingState.boardingStopName,
                        ),
                    ),
            )
            .assert(isHeading)
        compose
            .onNode(hasText("1") and hasText("stop away"))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Heading))
        compose
            .onNodeWithText(string(R.string.live_update_stat_tap_to_set))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Heading))
    }

    /** The card in each stage of a trip, with the destination name the page would pass it. */
    private val cardStates by lazy {
        val vehicleAt20 = f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes))
        val anchor = checkNotNull(TrackingAnchor.from(vehicleAt20, f.request))
        fun state(snapshot: TrackerSnapshot, request: LiveUpdateRequest = f.request) =
            LiveUpdateStateCalculator.compute(snapshot, request, anchor, true, f.now)
        val withDestination =
            state(
                f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes, 50 to 12.minutes)),
                f.requestWithDestination,
            )
        val riding =
            state(
                f.snapshot(f.vehicle(InTransitTo, 40), mapOf(50 to 3.minutes)),
                f.requestWithDestination,
            )
        val long = "Massachusetts Avenue and Harvard Street Busway"
        val later = LiveUpdateLabel.ClockTime(f.now + 90.minutes)
        listOf(
            "no destination" to waitingState,
            "destination" to withDestination,
            // Leaves a blank cell.
            "boarding" to state(f.snapshot(f.vehicle(StoppedAt, 30))),
            "boarding is a clock time" to waitingState.copy(label = later),
            "riding" to riding,
            "riding toward a clock time" to riding.copy(label = later),
            "arriving" to riding.copy(label = LiveUpdateLabel.Arriving),
            "no predictions" to state(f.snapshot(null)),
            "long names" to
                withDestination
                    .copy(boardingStopName = long, destinationStopName = long)
                    .copy(label = LiveUpdateLabel.Boarding, rideDuration = 75.minutes),
            // A long value shrinks to fit, but its row keeps its height.
            "long next stop" to riding.copy(label = later, nextStopName = long),
            // A long label gives way to a short one, still on one line.
            "long boarding stop" to waitingState.copy(boardingStopName = long),
            "long destination" to riding.copy(destinationStopName = long),
            "long destination, arriving" to
                riding.copy(destinationStopName = long, label = LiveUpdateLabel.Arriving),
            "no predictions, destination" to state(f.snapshot(null), f.requestWithDestination),
        )
    }

    // Native graphics: the label is picked by measuring it.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun cardShowsAShortLabelWhenTheStopNameDoesNotFitButReadsTheFullOne() {
        val long = "Massachusetts Avenue and Harvard Street Busway"
        val full = string(R.string.live_update_stat_until_boarding_at, long)
        compose.setContent {
            MyApplicationTheme {
                Box(Modifier.width(360.dp)) {
                    LiveTripStatusCardContent(
                        state = waitingState.copy(boardingStopName = long),
                        canPostPromoted = true,
                        destinationName = null,
                        onClearDestination = {},
                        onStop = {},
                        onOpenSettings = {},
                    )
                }
            }
        }

        // On screen: "until boarding". Screen readers: the full label, in the heading.
        compose
            .onNode(
                SemanticsMatcher.expectValue(
                    ShownLabel,
                    string(R.string.live_update_stat_until_boarding),
                ),
                useUnmergedTree = true,
            )
            .assertExists()
        compose.onNode(hasText("4 min") and hasText(full)).assert(isHeading)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun cardShowsTheFullLabelWhenItFits() {
        setCard(destinationName = null)

        compose
            .onNode(
                SemanticsMatcher.expectValue(
                    ShownLabel,
                    string(
                        R.string.live_update_stat_until_boarding_at,
                        waitingState.boardingStopName,
                    ),
                ),
                useUnmergedTree = true,
            )
            .assertExists()
    }

    /** The height of the card's numbers in each of [cardStates], at [fontScale]. */
    private fun cardStatsHeights(fontScale: Float): Map<String, Float> {
        var current by mutableStateOf(cardStates.first().second)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MyApplicationTheme {
                    Box(Modifier.width(360.dp)) {
                        LiveTripStatusCardContent(
                            state = current,
                            canPostPromoted = true,
                            destinationName = current.destinationStopName,
                            onClearDestination = {},
                            onStop = {},
                            onOpenSettings = {},
                        )
                    }
                }
            }
        }
        return cardStates.associate { (name, state) ->
            current = state
            compose.waitForIdle()
            name to compose.onNodeWithTag(CARD_STATS_TAG).fetchSemanticsNode().boundsInRoot.height
        }
    }

    private fun assertOneHeight(heights: Map<String, Float>) {
        val first = heights.values.first()
        assertTrue("$heights", heights.values.all { abs(it - first) < 0.5f })
    }

    // Native graphics: the default (legacy) mode fakes text metrics, so text never wraps and the
    // font scale changes nothing, and these tests would pass whatever the layout did.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun cardStatsKeepOneHeightThroughTheTrip() {
        assertOneHeight(cardStatsHeights(fontScale = 1f))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun cardStatsKeepOneHeightAtTheLargestFontSize() {
        assertOneHeight(cardStatsHeights(fontScale = 2f))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Real text metrics, see cardStatsKeepOneHeight.
    fun cardNumbersStayOnOneLineAtTheLargestFontSize() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                // A narrow phone: at this size "4 min" would wrap to two lines.
                MyApplicationTheme {
                    Box(Modifier.width(200.dp)) {
                        LiveTripStatusCardContent(
                            state = waitingState,
                            canPostPromoted = true,
                            destinationName = null,
                            onClearDestination = {},
                            onStop = {},
                            onOpenSettings = {},
                        )
                    }
                }
            }
        }

        // It shrinks to fit rather than wrapping, so a long value can't make the card tall.
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("4 min", useUnmergedTree = true).performSemanticsAction(
            SemanticsActions.GetTextLayoutResult,
        ) {
            it(results)
        }
        val layout = results.single()
        assertEquals(1, layout.lineCount)
        assertTrue(layout.layoutInput.style.fontSize.value < 64f)
    }

    @Test
    fun cardLeavesOutWhatThePageAlreadyShows() {
        setCard(destinationName = null)

        // The route and direction are in the page header, the boarding stop in the stop list.
        compose.onNodeWithText("Red Line", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Alewife", substring = true).assertDoesNotExist()
    }

    @Test
    fun clearDestinationIsAMenuItemThatNamesItsStop() {
        var clears = 0
        setCard("Davis", onClearDestination = { clears++ })
        openOptions()

        compose
            .onNodeWithContentDescription(
                string(R.string.live_update_card_clear_destination, "Davis"),
            )
            .assert(hasText(string(R.string.live_update_card_clear)))
            .assertHasClickAction()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, clears)
    }

    @Test
    fun withoutDestinationTheCardExplainsHowToPickOne() {
        setCard(destinationName = null)

        compose
            .onNodeWithText(string(R.string.live_update_stat_tap_to_set))
            .assert(hasNoRole)
            .assertHasNoClickAction()
        openOptions()
        compose.onNodeWithText(string(R.string.live_update_card_clear)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.live_update_card_stop)).assertExists()
    }

    @Test
    fun stopTrackingIsAMenuItem() {
        var stops = 0
        setCard("Davis", onStop = { stops++ })
        openOptions()

        compose
            .onNodeWithText(string(R.string.live_update_card_stop))
            .assertHasClickAction()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, stops)
    }

    @Test
    fun promotionSettingsRowIsAButton() {
        var opens = 0
        setCard(null, canPostPromoted = false, onOpenSettings = { opens++ })

        compose
            .onNodeWithText(string(R.string.live_update_card_enable))
            .assert(hasRole(Role.Button))
            .performClick()
        assertEquals(1, opens)
    }

    @Test
    fun promotionSettingsRowHidesWhenPromoted() {
        setCard(null, canPostPromoted = true)

        compose.onNodeWithText(string(R.string.live_update_card_enable)).assertDoesNotExist()
    }

    @Test
    fun stopMenuNamesTheStopAndOffersTwoEnabledButtons() {
        var getOffs = 0
        var details = 0
        compose.setContent {
            MyApplicationTheme {
                StopActionContent("Davis", false, true, { getOffs++ }, {}, { details++ })
            }
        }

        compose.onNodeWithText("Davis").assert(isHeading)
        compose
            .onNodeWithText(string(R.string.live_update_stop_set_destination))
            .assert(hasRole(Role.Button))
            .assertIsEnabled()
            .performClick()
        assertEquals(1, getOffs)
        compose
            .onNodeWithText(string(R.string.live_update_stop_details))
            .assert(hasRole(Role.Button))
            .assertIsEnabled()
            .performClick()
        assertEquals(1, details)
    }

    @Test
    fun destinationStopsMenuOffersToClearIt() {
        var clears = 0
        compose.setContent {
            MyApplicationTheme { StopActionContent("Davis", true, true, {}, { clears++ }, {}) }
        }

        compose
            .onNodeWithText(string(R.string.live_update_stop_set_destination))
            .assertDoesNotExist()
        compose
            .onNodeWithText(string(R.string.live_update_card_clear))
            .assert(hasRole(Role.Button))
            .assertIsEnabled()
            .performClick()
        assertEquals(1, clears)
    }

    @Test
    fun whileRidingTheDestinationStopsMenuOnlyOpensDetails() {
        var details = 0
        compose.setContent {
            MyApplicationTheme {
                StopActionContent("Davis", true, false, {}, {}, { details++ })
            }
        }

        compose.onNodeWithText(string(R.string.live_update_card_clear)).assertDoesNotExist()
        compose
            .onNodeWithText(string(R.string.live_update_stop_set_destination))
            .assertDoesNotExist()
        compose
            .onNodeWithText(string(R.string.live_update_stop_details))
            .assert(hasRole(Role.Button))
            .assertIsEnabled()
            .performClick()
        assertEquals(1, details)
    }

    private fun setStatusCard(session: LiveUpdateSession) {
        compose.setContent {
            MyApplicationTheme { LiveTripStatusCard(session, onClearDestination = {}, onStop = {}) }
        }
    }

    @Test
    fun whileRidingTheCardMenuOnlyStopsTracking() {
        val request = f.requestWithDestination
        val snapshot = f.snapshot(f.vehicle(InTransitTo, 40), mapOf(50 to 3.minutes))
        val anchor =
            checkNotNull(TrackingAnchor.from(f.snapshot(f.vehicle(InTransitTo, 20)), request))
        val riding = LiveUpdateStateCalculator.compute(snapshot, request, anchor, true, f.now)
        assertEquals(LiveUpdatePhase.Riding, riding.phase)
        setStatusCard(LiveUpdateSession(request, snapshot, anchor, riding))
        openOptions()

        compose.onNodeWithText(string(R.string.live_update_card_clear)).assertDoesNotExist()
        compose
            .onNodeWithText(string(R.string.live_update_card_stop))
            .assertHasClickAction()
            .assertIsEnabled()
    }

    @Test
    fun whileWaitingTheCardMenuStillClearsTheDestination() {
        val request = f.requestWithDestination
        val snapshot = f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes))
        val anchor = checkNotNull(TrackingAnchor.from(snapshot, request))
        val waiting = LiveUpdateStateCalculator.compute(snapshot, request, anchor, true, f.now)
        assertEquals(LiveUpdatePhase.Waiting, waiting.phase)
        setStatusCard(LiveUpdateSession(request, snapshot, anchor, waiting))
        openOptions()

        compose
            .onNodeWithContentDescription(string(R.string.live_update_card_clear_destination, "E"))
            .assertHasClickAction()
            .assertIsEnabled()
        compose.onNodeWithText(string(R.string.live_update_card_stop)).assertExists()
    }

    private fun setSwitchDialog(
        currentTrip: Pair<String, String>?,
        onConfirm: () -> Unit = {},
        onDismiss: () -> Unit = {},
    ) {
        compose.setContent {
            MyApplicationTheme { SwitchTripDialog(currentTrip, onConfirm, onDismiss) }
        }
    }

    @Test
    fun switchDialogNamesTheTrackedTrip() {
        setSwitchDialog("47" to "Central Square")

        compose.onNodeWithText(string(R.string.live_update_switch_title)).assertExists()
        compose
            .onNodeWithText(
                string(
                    R.string.live_update_switch_text,
                    string(R.string.live_update_title, "47", "Central Square"),
                ),
            )
            .assertExists()
    }

    @Test
    fun switchDialogWithoutTripDataStillExplains() {
        setSwitchDialog(currentTrip = null)

        compose.onNodeWithText(string(R.string.live_update_switch_text_unknown)).assertExists()
    }

    @Test
    fun switchDialogButtonsAreEnabledButtons() {
        var confirms = 0
        var dismissals = 0
        setSwitchDialog("47" to "Central Square", { confirms++ }, { dismissals++ })

        compose
            .onNodeWithText(string(R.string.live_update_switch_confirm))
            .assert(hasRole(Role.Button))
            .assertIsEnabled()
            .performClick()
        assertEquals(1, confirms)
        compose
            .onNodeWithText(string(R.string.live_update_switch_keep))
            .assert(hasRole(Role.Button))
            .assertIsEnabled()
            .performClick()
        assertEquals(1, dismissals)
    }
}
