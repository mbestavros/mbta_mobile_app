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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.forkSettings.ForkSettingsActivity
import com.mbta.tid.mbta_app.android.util.Typography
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
        destinationName = clearableDestinationName(session),
        onClearDestination = onClearDestination,
        onStop = onStop,
        onOpenSettings = { openPromotedSettings(context) },
        modifier = modifier,
    )
}

/**
 * The destination that Clear destination would clear, or null if it can't be cleared. While riding,
 * a trip without a destination ends once the vehicle has left the boarding stop, so clearing it
 * would end tracking with no warning: change it by tapping another stop, or stop tracking.
 */
internal fun clearableDestinationName(session: LiveUpdateSession): String? =
    session.state
        ?.takeIf { session.request.hasDestination && canClearDestination(it.phase) }
        ?.destinationStopName

/** False while riding. See [clearableDestinationName]. */
internal fun canClearDestination(phase: LiveUpdatePhase?): Boolean = phase != LiveUpdatePhase.Riding

/**
 * The status card's content. [state] is null while the trip loads. [destinationName] is null when
 * there is no destination that can be cleared ([clearableDestinationName]).
 *
 * The page around it already shows the route, the direction, the next stop, crowding and each
 * stop's time, so the card shows only what's new: big numbers from
 * [LiveUpdateTextFormatter.cardSummary] ([CardFactsBlock]) and the journey's progress. Clear
 * destination and Stop tracking are used rarely, so they sit in a ⋯ (more) menu ([OptionsMenu]).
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
    val summary = state?.let { LiveUpdateTextFormatter.cardSummary(it, strings) }
    Column(
        modifier
            .fillMaxWidth()
            .haloContainer(
                1.dp,
                backgroundColor = colorResource(R.color.fill3),
                borderRadius = CARD_CORNER_RADIUS,
            )
            // Rows that come and go (the warning, the numbers once the trip ends) spring the card
            // to its height.
            .animateContentSize(ExpressiveMotion.defaultSpatial())
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // While loading, the facts already have their shape, so the first state doesn't move them.
        CardFactsBlock(
            summary
                ?: CardSummary(
                    CardStat(
                        CardFact.Countdown,
                        null,
                        listOf(stringResource(R.string.live_update_placeholder_text)),
                    ),
                    List(CardSummary.SECONDARY) { null },
                ),
            Modifier.padding(end = 12.dp),
        )
        // Under the numbers: the progress track, with the options button at its end, and the
        // settings nudge. The card has less end padding for the button, so the rest add their own.
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TripProgressTrack(state, Modifier.weight(1f))
                // The button's 48 dp touch target overhangs the track's row rather than making it
                // taller.
                Box(
                    Modifier.height(TRACKER_SIZE).wrapContentHeight(unbounded = true),
                    contentAlignment = Alignment.Center,
                ) {
                    OptionsMenu(destinationName, onClearDestination, onStop)
                }
            }
            if (!canPostPromoted) {
                Box(Modifier.padding(end = 12.dp)) {
                    WarningRow(stringResource(R.string.live_update_card_enable), onOpenSettings)
                }
            }
        }
    }
}

/**
 * The card's facts ([CardFacts]): the primary fact on its own line, its big value and its label
 * side by side, and the card's heading. Below it, [CardSummary.SECONDARY] smaller facts side by
 * side, each a value over a label. Every value and label is one line, and each value keeps its
 * style's full line height even when it shrinks to fit, so the block's height depends on the font
 * size only, never on the text.
 */
@Composable
private fun CardFactsBlock(summary: CardSummary, modifier: Modifier = Modifier) {
    Column(
        modifier.testTag(CARD_STATS_TAG),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PrimaryLine(summary.primary)
        // Bottom alignment keeps both labels on one line when one value shrinks to fit.
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            repeat(CardSummary.SECONDARY) { index ->
                SecondaryCell(summary.secondary.getOrNull(index), Modifier.weight(1f))
            }
        }
    }
}

/**
 * The primary fact as a sentence, "4 min until boarding at Harvard": the value large, and its label
 * on the same baseline in the rest of the line. Screen readers hear it as one heading.
 */
@Composable
private fun PrimaryLine(stat: CardStat?, modifier: Modifier = Modifier) {
    val valueStyle = Typography.largeTitleBold
    val labelStyle = Typography.headline
    // Not alignByBaseline: a value rolling in reports its moving baseline, and the label would
    // jump. Both sit on the bottom instead, and the label is raised by the difference of the two
    // styles' descents, which puts it on the value's baseline.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val raise =
        remember(measurer, density, valueStyle, labelStyle) {
            fun descent(style: TextStyle) =
                measurer.measure(" ", style, maxLines = 1).let { it.size.height - it.firstBaseline }
            with(density) { (descent(valueStyle) - descent(labelStyle)).coerceAtLeast(0f).toDp() }
        }
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        StatValue(stat, valueStyle)
        FittedLabel(
            stat?.labels.orEmpty(),
            labelStyle,
            Modifier.weight(1f).padding(bottom = raise),
        )
    }
}

/**
 * A secondary fact's value over its label, read as one item by screen readers. A null [stat] is a
 * blank cell of the same height.
 */
@Composable
private fun SecondaryCell(stat: CardStat?, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        StatValue(stat, Typography.title2Bold)
        FittedLabel(stat?.labels.orEmpty(), Typography.footnote)
    }
}

/**
 * A fact's value on one line. A new value of the same fact rolls into place, and a different fact
 * crossfades in. A value not known yet is a dash that screen readers skip, so they hear only the
 * label.
 */
@Composable
private fun StatValue(stat: CardStat?, style: TextStyle, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.BottomStart) {
        // Holds the style's full line height, so a value that shrinks to fit (a long stop name)
        // can't make its line shorter.
        BasicText(" ", Modifier.clearAndSetSemantics {}, style = style, maxLines = 1)
        if (stat != null) RollingText(stat.value, style, key = stat.fact)
    }
}

/**
 * The longest of [labels] (longest first) that fits on one line, so a long stop name gives way to a
 * short label ("until boarding") instead of an ellipsis. Only the last one is cut off. Screen
 * readers always hear the first, in full. An empty [labels] still takes a line.
 */
@Composable
private fun FittedLabel(labels: List<String>, style: TextStyle, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val maxWidth = constraints.maxWidth
        val shown =
            remember(labels, style, maxWidth, measurer) {
                labels.firstOrNull {
                    measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <=
                        maxWidth
                } ?: labels.lastOrNull().orEmpty()
            }
        val full = labels.firstOrNull().orEmpty()
        Text(
            shown,
            Modifier.clearAndSetSemantics {
                if (full.isNotEmpty()) text = AnnotatedString(full)
                this[ShownLabel] = shown
            },
            style = style,
            color = secondaryTextColor(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The label a [FittedLabel] shows on screen, for tests. Screen readers hear the full one. */
internal val ShownLabel = SemanticsPropertyKey<String>("ShownLabel")

/**
 * The card's rarely used actions, behind a ⋯ (more) button: Clear destination (with a destination
 * that can be cleared, see [clearableDestinationName]), Stop tracking, which offers Undo, and the
 * fork's settings.
 */
@Composable
private fun OptionsMenu(
    destinationName: String?,
    onClearDestination: () -> Unit,
    onStop: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val textColor = colorResource(R.color.text)
    val context = LocalContext.current
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                painterResource(R.drawable.more),
                contentDescription = stringResource(R.string.live_update_card_options),
                tint = textColor,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(CARD_CORNER_RADIUS),
            containerColor = colorResource(R.color.fill3),
        ) {
            if (destinationName != null) {
                // The visible label stays short. Screen readers also hear which stop it clears.
                val description =
                    stringResource(R.string.live_update_card_clear_destination, destinationName)
                MenuItem(
                    stringResource(R.string.live_update_card_clear),
                    textColor,
                    Modifier.semantics { contentDescription = description },
                ) {
                    expanded = false
                    onClearDestination()
                }
            }
            MenuItem(stringResource(R.string.live_update_card_stop), textColor) {
                expanded = false
                onStop()
            }
            // The fork's settings screen, which has the Live Update settings.
            MenuItem(stringResource(R.string.live_update_card_settings), textColor) {
                expanded = false
                context.startActivity(ForkSettingsActivity.intent(context))
            }
        }
    }
}

@Composable
private fun MenuItem(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label, style = Typography.body, color = color) },
        onClick = onClick,
        modifier = modifier,
    )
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
internal const val CARD_STATS_TAG = "liveTripCardStats"
private val STAT_MIN_FONT_SIZE = 18.sp

/**
 * Text that rolls a new value up into place, so the countdown visibly ticks. The text never wraps:
 * it shrinks (down to [STAT_MIN_FONT_SIZE]) to fit, so a long value at a large font size can't make
 * the card tall. A null [text] is a dash, hidden from screen readers.
 */
@Composable
private fun RollingText(text: String?, style: TextStyle, key: Any? = null) {
    AnimatedContent(
        key to text,
        // Clip the roll at the top and bottom only, so a wider new value isn't cut at the old
        // width while the width animates.
        modifier = Modifier.clipVertically(),
        transitionSpec = {
            // A new value of the same fact rolls. Another fact crossfades, so it doesn't look
            // like a value of the one before.
            val sameFact = initialState.first == targetState.first
            if (sameFact) {
                    slideInVertically(ExpressiveMotion.fastSpatial()) { it } +
                        fadeIn(ExpressiveMotion.defaultEffects()) togetherWith
                        slideOutVertically(ExpressiveMotion.fastSpatial()) { -it } +
                            fadeOut(ExpressiveMotion.fastEffects())
                } else {
                    fadeIn(ExpressiveMotion.defaultEffects()) togetherWith
                        fadeOut(ExpressiveMotion.fastEffects())
                }
                .using(SizeTransform(clip = false) { _, _ -> ExpressiveMotion.defaultSpatial() })
        },
        label = "cardRollingText",
    ) { (_, value) ->
        val color = colorResource(R.color.text)
        val shown = value ?: stringResource(R.string.live_update_stat_empty)
        val hidden = if (value == null) Modifier.clearAndSetSemantics {} else Modifier
        BasicText(
            shown,
            modifier = hidden,
            style = style.copy(color = color),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            autoSize =
                TextAutoSize.StepBased(
                    minFontSize = STAT_MIN_FONT_SIZE,
                    maxFontSize = style.fontSize,
                    stepSize = 1.sp,
                ),
        )
    }
}

/**
 * The Live Update's progress bar, drawn as the notification's `ProgressStyle` draws it: the same
 * segments and points ([LiveUpdateProgress]), filled in the route color, with the vehicle's mode
 * icon as the tracker. The tracker glides to each new position.
 *
 * Screen readers skip it: the facts above say the same in words, and its percentage counts stops
 * from where tracking started, which the rider can't know.
 */
@Composable
private fun TripProgressTrack(state: LiveUpdateState?, modifier: Modifier = Modifier) {
    val routeColor =
        state?.routeColor?.let { parseRouteColor(it) }?.let { Color(it) }
            ?: colorResource(R.color.key)
    val trackColor = colorResource(R.color.fill1)
    val fraction = state?.let { LiveUpdateProgress.fraction(it) }
    if (state == null || fraction == null) {
        LinearProgressIndicator(
            modifier.fillMaxWidth().height(TRACK_HEIGHT).clearAndSetSemantics {},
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
        modifier.fillMaxWidth().height(TRACKER_SIZE),
    ) {
        val radius = TRACKER_SIZE.toPx() / 2
        val start = radius
        // Zero, not negative, on a canvas narrower than the tracker, so coerceIn below can't throw.
        val length = (size.width - 2 * radius).coerceAtLeast(0f)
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
