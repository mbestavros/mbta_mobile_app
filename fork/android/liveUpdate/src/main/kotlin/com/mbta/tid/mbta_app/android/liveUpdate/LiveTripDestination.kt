package com.mbta.tid.mbta_app.android.liveUpdate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.util.Typography
import com.mbta.tid.mbta_app.android.util.contrast
import com.mbta.tid.mbta_app.android.util.formattedTime
import com.mbta.tid.mbta_app.model.Vehicle

/** A stop after the boarding stop that the rider can pick as the destination. */
internal data class DestinationChoice(
    val stopId: String,
    val stopSequence: Int,
    val name: String,
    val time: String?,
)

/**
 * The stops of the tracked trip that can be the destination: after the boarding stop, and not yet
 * reached by the vehicle. A stop the vehicle is stopped at, or has passed, would end tracking at
 * once.
 */
internal fun destinationChoices(
    snapshot: TrackerSnapshot,
    anchor: TrackingAnchor,
): List<DestinationChoice> {
    val vehicle = snapshot.vehicleOnTrip
    val reached =
        vehicle?.currentStopSequence?.let { current ->
            if (vehicle.currentStatus == Vehicle.CurrentStatus.StoppedAt) current else current - 1
        }
    return snapshot.stopList.stops
        .filter { it.stopSequence > anchor.boardingStopSequence }
        .filter { reached == null || it.stopSequence > reached }
        .map { entry ->
            DestinationChoice(
                stopId = entry.stop.id,
                stopSequence = entry.stopSequence,
                name = entry.stop.resolveParent(snapshot.global).name,
                time =
                    (entry.prediction?.arrivalTime ?: entry.schedule?.arrivalTime)?.formattedTime(),
            )
        }
}

/**
 * The destination a tap on [stationId] on the trip page picks, or null if it can't be one: the stop
 * is at or before the boarding stop, the vehicle reached it, or the trip's data hasn't loaded.
 * Upstream's trip list and map give only the parent station, so a route that visits it twice gets
 * its first visit after boarding.
 */
internal fun destinationFor(stationId: String, session: LiveUpdateSession): DestinationChoice? {
    val snapshot = session.snapshot ?: return null
    val anchor = session.anchor ?: return null
    return destinationChoices(snapshot, anchor).firstOrNull {
        LiveUpdateDeepLink.stationId(it.stopId, snapshot.global) == stationId
    }
}

/**
 * What a tap on a stop of the tracked trip offers on the trip page: get off there, or open the
 * stop's details as upstream does. The current destination offers to clear it, if [canClear].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StopActionSheet(
    stopName: String,
    isDestination: Boolean,
    canClear: Boolean,
    onSetDestination: () -> Unit,
    onClearDestination: () -> Unit,
    onOpenDetails: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colorResource(R.color.fill2),
        contentColor = colorResource(R.color.text),
    ) {
        StopActionContent(
            stopName,
            isDestination,
            canClear,
            onSetDestination,
            onClearDestination,
            onOpenDetails,
        )
    }
}

@Composable
internal fun StopActionContent(
    stopName: String,
    isDestination: Boolean,
    canClear: Boolean,
    onSetDestination: () -> Unit,
    onClearDestination: () -> Unit,
    onOpenDetails: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stopName,
            style = Typography.headlineSemibold,
            modifier = Modifier.semantics { heading() },
        )
        // The tracked destination offers to clear it (not while riding: see
        // canClearDestination); other stops offer to become it. Upstream's contrast colors, not
        // key blue, which clashes with the route-colored page.
        if (!isDestination || canClear) {
            Button(
                onClick = if (isDestination) onClearDestination else onSetDestination,
                modifier = Modifier.fillMaxWidth().heightIn(min = 45.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.contrast(),
            ) {
                Text(
                    stringResource(
                        if (isDestination) R.string.live_update_card_clear
                        else R.string.live_update_stop_set_destination,
                    ),
                    style = Typography.bodySemibold,
                )
            }
        }
        OutlinedButton(
            onClick = onOpenDetails,
            modifier = Modifier.fillMaxWidth().heightIn(min = 45.dp),
            shape = RoundedCornerShape(8.dp),
            colors =
                ButtonDefaults.outlinedButtonColors(contentColor = colorResource(R.color.text)),
        ) {
            Text(stringResource(R.string.live_update_stop_details), style = Typography.body)
        }
        Spacer(Modifier.size(8.dp))
    }
}
