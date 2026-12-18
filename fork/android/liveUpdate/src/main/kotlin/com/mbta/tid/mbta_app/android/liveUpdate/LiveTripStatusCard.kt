package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.util.Typography
import com.mbta.tid.mbta_app.android.util.contrast
import com.mbta.tid.mbta_app.android.util.modifiers.haloContainer

/**
 * The tracked trip at a glance, at the top of the fork's trip page, above the stop list. It says
 * what the Live Update says (one formatter, [LiveUpdateTextFormatter.format]), with the same
 * progress bar. Its buttons clear the destination or stop tracking. The destination itself is
 * picked with a tap on a stop of the page ([StopActionSheet]).
 */
@Composable
internal fun LiveTripStatusCard(
    session: LiveUpdateSession,
    onClearDestination: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // A binder call, so don't repeat it on every recomposition. Check again on resume: the warning
    // links to the settings screen where the user turns promotion on.
    var promoted by remember { mutableStateOf(canPostPromoted(context)) }
    LifecycleResumeEffect(context) {
        promoted = canPostPromoted(context)
        onPauseOrDispose {}
    }
    LiveTripStatusCardContent(
        state = session.state,
        canPostPromoted = promoted,
        destinationName =
            session.state?.destinationStopName?.takeIf { session.request.hasDestination },
        onClearDestination = onClearDestination,
        onStop = onStop,
        onOpenSettings = { openPromotedSettings(context) },
        modifier = modifier,
    )
}

/**
 * The status card's content. [state] is null while the trip loads. [destinationName] is null when
 * there is no destination.
 *
 * The page behind it is the route color, so the card is white like upstream's trip list cards, with
 * larger corners and type that mark it as the page's hero. Route color is the accent: the progress
 * track and its tracker. No key blue: it clashes with the route color around it.
 */
@Composable
internal fun LiveTripStatusCardContent(
    state: LiveUpdateState?,
    canPostPromoted: Boolean,
    destinationName: String?,
    onClearDestination: () -> Unit,
    onStop: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val strings = remember(context) { ContextStringLookup(context) }
    val text = state?.let { LiveUpdateTextFormatter.format(it, strings) }
    Column(
        modifier
            .fillMaxWidth()
            .haloContainer(
                1.dp,
                backgroundColor = colorResource(R.color.fill3),
                borderRadius = CARD_CORNER_RADIUS,
            )
            // Rows that come and go (the hint, the warning, Clear) spring the card to its height.
            .animateContentSize(ExpressiveMotion.defaultSpatial())
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Headline(text?.title ?: stringResource(R.string.live_update_placeholder_text))
            text?.subText?.let {
                Text(
                    it,
                    style = Typography.subheadlineSemibold,
                    color = colorResource(R.color.text),
                )
            }
            text?.text?.let {
                Text(it, style = Typography.subheadline, color = secondaryTextColor())
            }
        }
        TripProgressTrack(state)
        if (destinationName == null && state != null) {
            Text(
                stringResource(R.string.live_update_card_choose_hint),
                style = Typography.footnote,
                color = secondaryTextColor(),
            )
        }
        if (!canPostPromoted) {
            WarningRow(stringResource(R.string.live_update_card_enable), onOpenSettings)
        }
        Actions(destinationName, onClearDestination, onStop)
    }
}

/**
 * Text below the headline, a step quieter than [R.color.text] but still legible. Upstream's
 * `deemphasized` is 60 % of a gray, which on the card's black in dark mode is under 3:1. This is
 * about 9:1 in both modes.
 */
@Composable
private fun secondaryTextColor() = colorResource(R.color.text).copy(alpha = SECONDARY_TEXT_ALPHA)

private const val SECONDARY_TEXT_ALPHA = 0.78f
private val CARD_CORNER_RADIUS = 16.dp
private val TRACK_HEIGHT = 8.dp
private val TRACK_GAP = 4.dp
private val POINT_RADIUS = 5.dp
private val TRACKER_SIZE = 26.dp
private val TRACKER_ICON_SIZE = 14.dp
private val ACTION_HEIGHT = 40.dp

/** The headline. A new one rolls up into place, so the countdown visibly ticks. */
@Composable
private fun Headline(title: String) {
    AnimatedContent(
        title,
        modifier = Modifier.clipToBounds(),
        transitionSpec = {
            (slideInVertically(ExpressiveMotion.fastSpatial()) { it } +
                    fadeIn(ExpressiveMotion.defaultEffects()) togetherWith
                    slideOutVertically(ExpressiveMotion.fastSpatial()) { -it } +
                        fadeOut(ExpressiveMotion.fastEffects()))
                .using(SizeTransform(clip = false) { _, _ -> ExpressiveMotion.defaultSpatial() })
        },
        label = "cardTitle",
    ) { shown ->
        Text(
            shown,
            style = Typography.title3Semibold,
            color = colorResource(R.color.text),
            modifier = Modifier.semantics { heading() },
        )
    }
}

/**
 * The Live Update's progress bar, drawn as the notification's `ProgressStyle` draws it: the same
 * segments and points ([LiveUpdateProgress]), filled in the route color, with the vehicle's mode
 * icon as the tracker. The tracker glides to each new position. Screen readers get the range.
 */
@Composable
private fun TripProgressTrack(state: LiveUpdateState?) {
    val routeColor =
        state?.routeColor?.let { parseRouteColor(it) }?.let { Color(it) }
            ?: colorResource(R.color.key)
    val trackColor = colorResource(R.color.fill1)
    val fraction = state?.let { LiveUpdateProgress.fraction(it) }
    if (state == null || fraction == null) {
        LinearProgressIndicator(
            Modifier.fillMaxWidth().height(TRACK_HEIGHT),
            color = routeColor,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round,
        )
        return
    }
    val segments = LiveUpdateProgress.segments(state)
    val points = LiveUpdateProgress.points(state)
    val tracker =
        state.routeType
            ?.takeIf { LiveUpdateProgress.showsTracker(state) }
            ?.let { painterResource(LiveUpdateRouteBadge.modeIcon(it)) }
    val shown by
        animateFloatAsState(fraction, ExpressiveMotion.defaultSpatial(), label = "trackProgress")
    val dotColor = colorResource(R.color.fill3)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    Canvas(
        Modifier.fillMaxWidth()
            .height(TRACKER_SIZE)
            .progressSemantics(state.progress.toFloat(), 0f..state.progressMax.toFloat()),
    ) {
        val radius = TRACKER_SIZE.toPx() / 2
        val start = radius
        val length = size.width - 2 * radius
        val total = segments.sum().coerceAtLeast(1).toFloat()
        val trackHeight = TRACK_HEIGHT.toPx()
        val top = (size.height - trackHeight) / 2
        val corner = CornerRadius(trackHeight / 2)
        val halfGap = TRACK_GAP.toPx() / 2
        val center = size.height / 2
        fun x(fraction: Float) = start + length * fraction
        val filledX = x(shown.coerceIn(0f, 1f))

        // Draw left to right, and mirror in RTL so the vehicle moves toward the end edge.
        scale(if (rtl) -1f else 1f, 1f) {
            var before = 0
            segments.forEachIndexed { index, segment ->
                val left = x(before / total) + if (index > 0) halfGap else 0f
                before += segment
                val right = x(before / total) - if (index < segments.lastIndex) halfGap else 0f
                if (right <= left) return@forEachIndexed
                drawRoundRect(
                    trackColor,
                    Offset(left, top),
                    Size(right - left, trackHeight),
                    corner,
                )
                // The part the vehicle has passed, in the route color.
                val filledRight = minOf(right, filledX)
                if (filledRight > left) {
                    drawRoundRect(
                        routeColor,
                        Offset(left, top),
                        Size(filledRight - left, trackHeight),
                        corner,
                    )
                }
            }
            val pointRadius = POINT_RADIUS.toPx()
            points.forEach { position ->
                val point = Offset(x(position / total).coerceIn(start, start + length), center)
                drawCircle(dotColor, pointRadius, point)
                drawCircle(routeColor, pointRadius, point, style = Stroke(2.dp.toPx()))
            }
        }

        if (tracker != null) {
            val trackerX = if (rtl) size.width - filledX else filledX
            drawCircle(dotColor, radius, Offset(trackerX, center))
            drawCircle(
                routeColor,
                radius - 1.25.dp.toPx(),
                Offset(trackerX, center),
                style = Stroke(2.5.dp.toPx()),
            )
            val iconSize = TRACKER_ICON_SIZE.toPx()
            translate(trackerX - iconSize / 2, center - iconSize / 2) {
                with(tracker) {
                    draw(Size(iconSize, iconSize), colorFilter = ColorFilter.tint(routeColor))
                }
            }
        }
    }
}

/**
 * The card's actions, in plain view. "Stop tracking" offers Undo, so it needs no confirmation and
 * no overflow menu. It is upstream's dark contrast pill. "Clear destination" is the quieter tonal
 * pill. Both square off a little while pressed. The row wraps at large font sizes.
 */
@Composable
private fun Actions(destinationName: String?, onClearDestination: () -> Unit, onStop: () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (destinationName != null) {
            // The visible label stays short. Screen readers also hear which stop it clears.
            val description =
                stringResource(R.string.live_update_card_clear_destination, destinationName)
            ActionPill(
                stringResource(R.string.live_update_card_clear),
                ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.fill1),
                    contentColor = colorResource(R.color.text),
                ),
                onClearDestination,
                Modifier.semantics { contentDescription = description },
            )
        }
        ActionPill(
            stringResource(R.string.live_update_card_stop),
            ButtonDefaults.contrast(),
            onStop,
        )
    }
}

/** A stadium button that squares off a little while pressed. */
@Composable
private fun ActionPill(
    label: String,
    colors: ButtonColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = ACTION_HEIGHT).pressScale(interactionSource),
        shape = pressMorphShape(interactionSource),
        colors = colors,
        contentPadding = PaddingValues(horizontal = 18.dp),
        interactionSource = interactionSource,
    ) {
        Text(label, style = Typography.calloutSemibold, maxLines = 1)
    }
}

/** A row that is a button: an opt-in nudge, in the text color, not the error or key color. */
@Composable
private fun WarningRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .haloContainer(1.dp, backgroundColor = colorResource(R.color.fill2))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.fa_bell_filled),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = colorResource(R.color.text),
        )
        Text(
            text,
            style = Typography.body,
            color = colorResource(R.color.text),
            modifier = Modifier.weight(1f),
        )
        Icon(
            painterResource(R.drawable.fa_chevron_right),
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            tint = secondaryTextColor(),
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
