package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.util.Typography
import com.mbta.tid.mbta_app.android.util.modifiers.haloContainer

/**
 * The sheet for the tracked trip: clear the destination, or stop tracking. The pill on the trip
 * page opens it. The destination itself is picked with a tap on a stop of the trip page
 * ([StopActionSheet]), in upstream's trip list or on its map.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrackingSheet(
    session: LiveUpdateSession,
    onDismiss: () -> Unit,
    onClearDestination: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    // A binder call, so don't repeat it on every recomposition. Check again on resume: the banner
    // links to the settings screen where the user turns promotion on.
    var promoted by remember { mutableStateOf(canPostPromoted(context)) }
    LifecycleResumeEffect(context) {
        promoted = canPostPromoted(context)
        onPauseOrDispose {}
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colorResource(R.color.fill2),
        contentColor = colorResource(R.color.text),
    ) {
        TrackingSheetContent(
            state = session.state,
            canPostPromoted = promoted,
            boardingStopName = session.anchor?.boardingStopName,
            destinationName =
                session.state?.destinationStopName?.takeIf { session.request.hasDestination },
            onClearDestination = onClearDestination,
            onStop = onStop,
            onOpenSettings = { openPromotedSettings(context) },
        )
    }
}

/** The tracking sheet's content. [destinationName] is null when there is no destination. */
@Composable
internal fun TrackingSheetContent(
    state: LiveUpdateState?,
    canPostPromoted: Boolean,
    boardingStopName: String?,
    destinationName: String?,
    onClearDestination: () -> Unit,
    onStop: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SheetHeader(state)

        if (!canPostPromoted) {
            LinkRow(
                stringResource(R.string.live_update_sheet_enable),
                detail = null,
                color = colorResource(R.color.error),
                onClick = onOpenSettings,
            )
        }

        if (destinationName != null) {
            LinkRow(
                stringResource(R.string.live_update_sheet_clear_destination, destinationName),
                detail =
                    boardingStopName?.let {
                        stringResource(R.string.live_update_sheet_no_destination_detail, it)
                    },
                color = colorResource(R.color.text),
                onClick = onClearDestination,
            )
        } else {
            Text(
                stringResource(R.string.live_update_sheet_choose_hint),
                style = Typography.body,
                color = colorResource(R.color.deemphasized),
            )
        }

        Button(
            onClick = onStop,
            modifier = Modifier.fillMaxWidth().heightIn(min = 45.dp),
            shape = RoundedCornerShape(8.dp),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.delete),
                    contentColor = colorResource(R.color.delete_background),
                ),
        ) {
            Icon(
                painterResource(R.drawable.fa_xmark),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(R.string.live_update_sheet_stop),
                style = Typography.bodySemibold,
            )
        }
        Spacer(Modifier.size(8.dp))
    }
}

@Composable
private fun SheetHeader(state: LiveUpdateState?) {
    val context = LocalContext.current
    val strings = remember(context) { ContextStringLookup(context) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.live_update_sheet_title), style = Typography.headlineSemibold)
        if (state != null) {
            Text(
                stringResource(
                    R.string.live_update_sheet_subtitle,
                    state.routeName,
                    state.headsign,
                    state.boardingStopName,
                ),
                style = Typography.footnote,
                color = colorResource(R.color.deemphasized),
            )
            LiveUpdateTextFormatter.subText(state, strings)?.let {
                Text(it, style = Typography.footnoteSemibold)
            }
        }
    }
}

/** A row that is a button, with a chevron. */
@Composable
private fun LinkRow(
    text: String,
    detail: String?,
    color: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .haloContainer(1.dp, backgroundColor = colorResource(R.color.fill3))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text, style = Typography.body, color = color)
            if (detail != null) {
                Text(
                    detail,
                    style = Typography.footnote,
                    color = colorResource(R.color.deemphasized),
                )
            }
        }
        Icon(
            painterResource(R.drawable.fa_chevron_right),
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            tint = colorResource(R.color.deemphasized),
        )
    }
}

private fun canPostPromoted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return true
    return context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications()
}

private fun openPromotedSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return
    val intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    // The settings screen does not exist on every device.
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Log.w(LIVE_UPDATE_TAG, "No promoted notification settings screen", e)
    }
}
