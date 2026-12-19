package com.mbta.tid.mbta_app.android.liveUpdate

import android.Manifest
import android.app.Application
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mbta.tid.mbta_app.android.MyApplicationTheme
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.model.TripDetailsPageFilter
import com.mbta.tid.mbta_app.model.Vehicle.CurrentStatus.InTransitTo
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The overlay's wiring: [OverlayDecision] to the pills, the chip's tap and the switch dialog.
 * Upstream's trip page state (MapViewModel.LayerState.TripSelected) can't be built outside
 * `shared`, so these start from an [OverlayPage]. [OverlayDecisionTest] covers the rules for each
 * page and phase.
 */
// A plain Application: MainApplication needs Firebase, which unit tests don't have.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveUpdateOverlayControlsTest {
    @get:Rule val compose = createComposeRule()

    private val f = LiveUpdateFixtures()
    private val app = RuntimeEnvironment.getApplication()
    private val controller = LiveUpdateController(app)
    private val trackedFilter =
        TripDetailsPageFilter(f.trip.id, "v1", f.route.id, 0, f.stopC.id, 30)
    private val otherFilter = TripDetailsPageFilter("trip2", "v2", f.route.id, 0, f.stopC.id, 30)

    private fun string(id: Int) = app.getString(id)

    private fun hasClickLabel(label: String) =
        SemanticsMatcher("has click label $label") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == label
        }

    private fun tripPage(filter: TripDetailsPageFilter) =
        OverlayPage(
            tripPageOpen = true,
            trackableFilter = filter,
            pageTripId = filter.tripId,
            pageTargetStopId = filter.stopId,
            pageRouteId = f.route.id,
            isStopDetails = false,
            stopDetailsStopId = null,
            onEntryScreen = false,
        )

    private fun trackedSession(): LiveUpdateSession {
        val snapshot = f.snapshot(f.vehicle(InTransitTo, 20), mapOf(30 to 4.minutes))
        val anchor = checkNotNull(TrackingAnchor.from(snapshot, f.request))
        val state = LiveUpdateStateCalculator.compute(snapshot, f.request, anchor, true, f.now)
        return LiveUpdateSession(f.request, snapshot, anchor, state)
    }

    private fun render(page: OverlayPage, onOpenTracked: (LiveUpdateSession) -> Unit = {}) {
        compose.setContent {
            MyApplicationTheme {
                val session by controller.session.collectAsState()
                LiveUpdateOverlayControls(
                    page,
                    OverlayDecision.from(page, session),
                    session,
                    f.global,
                    controller,
                    onOpenTracked,
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `on the tracked trip's page, only the chip shows and it chooses the destination`() {
        val session = trackedSession()
        controller.publish(session)
        val opened = mutableListOf<LiveUpdateSession>()
        render(tripPage(trackedFilter)) { opened += it }

        compose.onNodeWithText(string(R.string.live_update_overlay_track)).assertDoesNotExist()
        compose
            .onNode(
                hasClickAction() and
                    hasClickLabel(string(R.string.live_update_overlay_choose_destination)),
            )
            .performClick()
        compose.waitForIdle()

        assertEquals(listOf(session), opened)
    }

    @Test
    fun `on another trip's page, Track asks before it replaces the tracked trip`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        controller.publish(trackedSession())
        render(tripPage(otherFilter))

        // Both show: Track for the page's trip, and the chip, which returns to the tracked trip.
        compose
            .onNode(hasClickAction() and hasClickLabel(string(R.string.live_update_bar_open)))
            .assertExists()
        compose
            .onNode(hasText(string(R.string.live_update_overlay_track)) and hasClickAction())
            .performClick()
        compose.waitForIdle()
        assertEquals(f.trip.id, controller.session.value?.request?.tripId)

        compose
            .onNode(
                hasText(string(R.string.live_update_switch_confirm)) and hasAnyAncestor(isDialog()),
            )
            .performClick()
        compose.waitForIdle()

        assertEquals("trip2", controller.session.value?.request?.tripId)
    }

    @Test
    fun `without a tracked trip, Track starts at once`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        render(tripPage(otherFilter))

        compose
            .onNode(hasText(string(R.string.live_update_overlay_track)) and hasClickAction())
            .performClick()
        compose.waitForIdle()

        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals("trip2", controller.session.value?.request?.tripId)
    }
}
