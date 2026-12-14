package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.mbta.tid.mbta_app.android.MyApplicationTheme
import com.mbta.tid.mbta_app.android.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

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

    private fun setSheet(
        destinationName: String?,
        canPostPromoted: Boolean = true,
        onClearDestination: () -> Unit = {},
        onStop: () -> Unit = {},
        onOpenSettings: () -> Unit = {},
    ) {
        compose.setContent {
            MyApplicationTheme {
                TrackingSheetContent(
                    state = null,
                    canPostPromoted = canPostPromoted,
                    boardingStopName = "Park Street",
                    destinationName = destinationName,
                    onClearDestination = onClearDestination,
                    onStop = onStop,
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }

    @Test
    fun pillIsAButtonWithItsLabel() {
        var clicks = 0
        val label = string(R.string.live_update_overlay_track)
        compose.setContent {
            MyApplicationTheme {
                Pill(Color.Black, Color.White, 16.dp, onClick = { clicks++ }) { Text(label) }
            }
        }

        compose
            .onNodeWithText(label)
            .assert(hasRole(Role.Button))
            .assertHasClickAction()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, clicks)
    }

    private val red = LiveUpdateFixtures().route

    private fun setPill(starting: Boolean, onClick: () -> Unit = {}) {
        compose.setContent {
            MyApplicationTheme {
                LiveUpdatePill(
                    PillContent(
                        PillKind.Return,
                        PillRoute(red, null),
                        starting = starting,
                        title = string(R.string.live_update_overlay_return),
                        subtitle = "5 min",
                    ),
                    bottomPadding = 16.dp,
                    onClick = onClick,
                )
            }
        }
    }

    @Test
    fun routePillNamesTheRouteWithItsBadge() {
        var clicks = 0
        setPill(starting = false) { clicks++ }

        compose
            .onNodeWithText(string(R.string.live_update_overlay_return))
            .assert(hasRole(Role.Button))
            .assert(hasContentDescription("Red Line", substring = true))
            .assert(hasText("5 min"))
            .assertHasClickAction()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun startingPillSaysSoInsteadOfTheBadge() {
        compose.mainClock.autoAdvance = false
        setPill(starting = true)
        compose.mainClock.advanceTimeBy(1_000)

        compose
            .onNodeWithText(string(R.string.live_update_overlay_return))
            .assert(hasRole(Role.Button))
            .assert(hasContentDescription(string(R.string.live_update_overlay_starting)))
            .assertHasClickAction()
    }

    @Test
    fun clearDestinationIsAButtonThatReadsItsDetail() {
        var clears = 0
        setSheet("Davis", onClearDestination = { clears++ })

        compose
            .onNodeWithText(string(R.string.live_update_sheet_clear_destination, "Davis"))
            .assert(hasRole(Role.Button))
            .assert(
                hasText(
                    string(R.string.live_update_sheet_no_destination_detail, "Park Street"),
                ),
            )
            .assertIsEnabled()
            .performClick()
        assertEquals(1, clears)
    }

    @Test
    fun withoutDestinationTheSheetExplainsHowToPickOne() {
        setSheet(destinationName = null)

        compose
            .onNodeWithText(string(R.string.live_update_sheet_choose_hint))
            .assert(hasNoRole)
            .assertHasNoClickAction()
        compose
            .onNodeWithText(string(R.string.live_update_sheet_clear_destination, "Davis"))
            .assertDoesNotExist()
    }

    @Test
    fun stopButtonIsAnEnabledButton() {
        var stops = 0
        setSheet("Davis", onStop = { stops++ })

        compose
            .onNodeWithText(string(R.string.live_update_sheet_stop))
            .assert(hasRole(Role.Button))
            .assertIsEnabled()
            .performClick()
        assertEquals(1, stops)
    }

    @Test
    fun promotionSettingsRowIsAButton() {
        var opens = 0
        setSheet(null, canPostPromoted = false, onOpenSettings = { opens++ })

        compose
            .onNodeWithText(string(R.string.live_update_sheet_enable))
            .assert(hasRole(Role.Button))
            .performClick()
        assertEquals(1, opens)
    }

    @Test
    fun stopMenuNamesTheStopAndOffersTwoEnabledButtons() {
        var getOffs = 0
        var details = 0
        compose.setContent {
            MyApplicationTheme { StopActionContent("Davis", { getOffs++ }, { details++ }) }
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
