package com.mbta.tid.mbta_app.android.liveUpdate

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.mbta.tid.mbta_app.android.MainActivity
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.component.LiveIcon
import com.mbta.tid.mbta_app.android.component.RoutePill
import com.mbta.tid.mbta_app.android.component.RoutePillType
import com.mbta.tid.mbta_app.android.util.Typography
import com.mbta.tid.mbta_app.android.util.notificationPermissionState
import com.mbta.tid.mbta_app.map.ColorPalette
import com.mbta.tid.mbta_app.model.TripDetailsPageFilter
import com.mbta.tid.mbta_app.repositories.IGlobalRepository
import com.mbta.tid.mbta_app.viewModel.IMapViewModel
import com.mbta.tid.mbta_app.viewModel.IStopCentricViewModel
import com.mbta.tid.mbta_app.viewModel.ITripDetailsViewModel
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/**
 * The Live Update controls over MainActivity's pages.
 *
 * While a trip is tracked, the tracked-trip chip shows on every page with the trip's status. On the
 * trip page of the tracked trip, and on the stop details page of its boarding or destination
 * station while waiting, a tap opens the fork's trip page ([LiveTripLayer]), where a tap on a stop
 * picks the destination. On other pages, it opens the tracked trip again.
 *
 * On a trip page that is not tracked, and on stop details with a trip selected that is not tracked,
 * a "Track this trip" pill in that trip's colors shows above the chip. These are the only ways to
 * start a Live Update.
 */
@Composable
fun LiveUpdateOverlay(
    controller: LiveUpdateController = koinInject(),
    mapViewModel: IMapViewModel = koinInject(),
    tripDetailsViewModel: ITripDetailsViewModel = koinInject(),
    stopDetailsViewModel: IStopCentricViewModel = koinInject(),
    globalRepository: IGlobalRepository = koinInject(),
) {
    val session by controller.session.collectAsState()
    val repositoryGlobal by globalRepository.state.collectAsState()
    val pendingPermission by controller.pendingPermission.collectAsState()
    // The trip and stop details models change on every prediction. Read them only through
    // derivedStateOf, so the overlay recomposes only when what it shows changes.
    val mapState by mapViewModel.models.collectAsState()
    val tripState by tripDetailsViewModel.models.collectAsState()
    val stopDetailsState by stopDetailsViewModel.models.collectAsState()
    val page by remember {
        derivedStateOf(structuralEqualityPolicy()) {
            OverlayPage.from(mapState, tripState, stopDetailsState)
        }
    }
    val context = LocalContext.current

    if (pendingPermission != null) PermissionRequest(controller)

    // The tracked trip shows on every page, the pages of other trips too, so the way back to it is
    // never lost. An untracked trip on the trip page or selected on stop details also offers
    // "Track this trip", above the chip.
    val trackFilter = page.trackableFilter?.takeIf { it.tripId != session?.request?.tripId }
    val current = session
    val onTrackedTripPage =
        current != null && page.tripPageOpen && page.pageTripId == current.request.tripId
    val global = current?.snapshot?.global
    val onStationPage =
        current != null &&
            StationPage.isOpen(
                page.isStopDetails,
                page.stopDetailsStopId,
                StationPage.trackedStationIds(current.request, global),
                global,
            )
    // Aboard, the trip page is the only page that matters, so the station page offers the way back.
    val riding = current?.state?.phase is LiveUpdatePhase.Riding
    // On the trip's own page, the chip opens the fork's trip page, where a tap on a stop picks the
    // destination. Elsewhere, it opens the trip's own page (see returnToTrip).
    val opensTripPage = onTrackedTripPage || (onStationPage && !riding)
    val onEntryScreen = page.onEntryScreen
    CheckSentLinks(onEntryScreen)

    // Upstream pins the trip page's target stop. A trip page opened from the notification targets
    // the destination already, so only pin it when the target is another stop.
    val destinationStationId =
        current?.request?.destinationStopId?.let { LiveUpdateDeepLink.stationId(it, global) }
    val pageTargetStationId =
        page.pageTargetStopId?.let { LiveUpdateDeepLink.stationId(it, global) }
    DestinationMapPin(
        destinationStationId?.takeIf { onTrackedTripPage && it != pageTargetStationId },
    )

    // Tracking another trip ends the tracked one, so ask first. Drop the question if the page no
    // longer offers that trip.
    var confirmSwitch by remember { mutableStateOf<TripDetailsPageFilter?>(null) }
    LaunchedEffect(trackFilter) { if (confirmSwitch != trackFilter) confirmSwitch = null }

    val barContent = current?.let { tracked ->
        LiveUpdatePillModel.trackedRoute(tracked, repositoryGlobal)?.let {
            trackedBarContent(tracked, it, opensTripPage)
        }
    }
    val trackRoute = trackFilter?.let {
        LiveUpdatePillModel.trackRouteById(page.pageRouteId, repositoryGlobal)
    }
    val bottomPadding by
        animateDpAsState(
            if (onEntryScreen) UpstreamContract.TAB_BAR_HEIGHT + 12.dp else 16.dp,
            ExpressiveMotion.defaultSpatial(),
            label = "pillPadding",
        )
    LiveUpdateBottomControls(
        track = trackRoute,
        bar = barContent,
        bottomPadding = bottomPadding,
        onTrack = {
            val filter = trackFilter ?: return@LiveUpdateBottomControls
            if (LiveUpdateSwitch.needsConfirmation(session, filter)) {
                confirmSwitch = filter
            } else {
                controller.track(filter)
            }
        },
        onOpenTracked = {
            val tracked = current ?: return@LiveUpdateBottomControls
            val activity = context.findMainActivity() ?: return@LiveUpdateBottomControls
            if (opensTripPage) openTripPage(activity, tracked) else returnToTrip(activity, tracked)
        },
    )
    confirmSwitch?.let { filter ->
        SwitchTripDialog(
            currentTrip = LiveUpdateSwitch.currentTripName(session),
            onConfirm = {
                confirmSwitch = null
                controller.track(filter)
            },
            onDismiss = { confirmSwitch = null },
        )
    }
}

/**
 * The overlay's controls at the bottom of the screen: "Track this trip" in the page trip's colors
 * ([track]), stacked above the tracked-trip chip ([bar]). Either can be missing. Both are centered
 * and as wide as their content, up to a cap. Focus order is the Track pill, then the chip.
 */
@Composable
internal fun LiveUpdateBottomControls(
    track: PillRoute?,
    bar: PillContent?,
    bottomPadding: Dp,
    onTrack: () -> Unit,
    onOpenTracked: () -> Unit,
) {
    Box(
        Modifier.fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = bottomPadding),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.widthIn(max = CONTROLS_MAX_WIDTH),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedTrackTripButton(track, onTrack)
            AnimatedTrackedTripBar(bar, onOpenTracked)
        }
    }
}

/**
 * Opens the tracked trip (see [LiveUpdateDeepLink]). Aboard, that is the trip page layer
 * ([LiveTripLayer]).
 *
 * Before boarding, it is stop details, opened with the stop deep link. The map and sheet page
 * handles the link and clears it on its next frame. [CheckSentLinks] checks that it did.
 */
private fun returnToTrip(activity: MainActivity, session: LiveUpdateSession) {
    val global = session.snapshot?.global
    val phase = session.state?.phase
    val vehicleId = LiveUpdateDeepLink.vehicleId(session.request, session.snapshot)
    val opened = LiveUpdateDeepLink.target(session.request, phase, vehicleId, global)
    if (opened is LiveUpdateDeepLink.Target.TripPage) {
        LiveTripLayer.model(activity).open(LiveTripLayer.Opened(opened.request, opened.vehicleId))
        return
    }
    val link = LiveUpdateDeepLink.boardingLink(session.request, global)
    activity.deepLinkStateFlow.value = link.state
    SentLinks.sent(link)
}

/**
 * Opens the fork's trip page for the tracked trip, in any phase, to pick the destination there.
 * Before departure, it targets the boarding stop, and Back returns to the page the rider was on.
 */
private fun openTripPage(activity: MainActivity, session: LiveUpdateSession) {
    val vehicleId = LiveUpdateDeepLink.vehicleId(session.request, session.snapshot)
    LiveTripLayer.model(activity).open(LiveTripLayer.Opened(session.request, vehicleId))
}

/**
 * Checks that upstream opened the links the fork sent to this MainActivity (see [SentLinks]).
 *
 * The More page does not handle deep links. The overlay can't see upstream's navigation, so it
 * can't tell the More page from the map entry screen. If the link is still pending after a timeout,
 * restart MainActivity with the link as a new task. That drops upstream's saved navigation state,
 * so the new activity starts on the map and sheet page and opens the link there. If the guess is
 * wrong, the cost is a UI restart, never closing the app.
 *
 * Off the entry screen, the map and sheet page is the only page that can be open, so a link that is
 * still pending after the timeout means upstream no longer handles it there. That is reported (see
 * [UpstreamContract]) and nothing restarts.
 */
@Composable
private fun CheckSentLinks(onEntryScreen: Boolean) {
    val link by SentLinks.pending.collectAsState()
    val mayBeOnMorePage by rememberUpdatedState(onEntryScreen)
    val context = LocalContext.current
    LaunchedEffect(link) {
        val sent = link ?: return@LaunchedEffect
        val activity = context.findMainActivity() ?: return@LaunchedEffect
        delay(UpstreamContract.DEEP_LINK_HANDLED_TIMEOUT_MS)
        SentLinks.checked(sent)
        val stillPending = activity.deepLinkStateFlow.value == sent.state
        when (pendingLinkOutcome(stillPending, activity.isFinishing, mayBeOnMorePage)) {
            PendingLinkOutcome.None -> Unit
            PendingLinkOutcome.ReportBreak ->
                UpstreamContract.report(
                    activity,
                    UpstreamContract.DEEP_LINK_UNHANDLED,
                    "still pending after ${UpstreamContract.DEEP_LINK_HANDLED_TIMEOUT_MS} ms",
                )
            PendingLinkOutcome.Restart -> {
                LiveUpdateDiagnostics(activity).record("deep_link_restart reason=still_pending")
                activity.clearDeepLink()
                activity.startActivity(
                    LiveUpdateDeepLink.intent(activity, sent.path)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                )
            }
        }
    }
}

/** What to do once the deep link had time to be handled. */
internal enum class PendingLinkOutcome {
    /** Upstream handled the link, or the activity is going away. */
    None,
    /** Upstream no longer handles the link on a page that always did. */
    ReportBreak,
    /** The guess that the More page is open: start MainActivity again with the link. */
    Restart,
}

internal fun pendingLinkOutcome(
    stillPending: Boolean,
    activityFinishing: Boolean,
    mayBeOnMorePage: Boolean,
): PendingLinkOutcome =
    when {
        !stillPending || activityFinishing -> PendingLinkOutcome.None
        mayBeOnMorePage -> PendingLinkOutcome.Restart
        else -> PendingLinkOutcome.ReportBreak
    }

/**
 * Pins [stationId] on the map while it is not null. See [LiveUpdateMapPin].
 *
 * The composition stays alive when MainActivity is stopped, so a plain LaunchedEffect would keep
 * the pin's one-second check running for the whole ride with the phone locked. Run it only while
 * the activity is started.
 */
@Composable
private fun DestinationMapPin(stationId: String?) {
    val activity = LocalContext.current.findMainActivity() ?: return
    val lifecycleOwner = LocalLifecycleOwner.current
    val colorPalette = if (isSystemInDarkTheme()) ColorPalette.dark else ColorPalette.light
    LaunchedEffect(stationId, colorPalette, lifecycleOwner) {
        if (stationId == null) {
            LiveUpdateMapPin.hide(activity)
        } else {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                LiveUpdateMapPin.keepShown(activity, stationId, colorPalette)
            }
        }
    }
    DisposableEffect(activity) { onDispose { LiveUpdateMapPin.hide(activity) } }
}

private fun Context.findMainActivity(): MainActivity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is MainActivity) return context
        context = context.baseContext
    }
    return null
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
private fun PermissionRequest(controller: LiveUpdateController) {
    val permission = notificationPermissionState { granted ->
        controller.onPermissionResult(granted)
    }
    LaunchedEffect(Unit) {
        if (permission.status.isGranted) {
            controller.onPermissionResult(true)
        } else {
            permission.launchPermissionRequest()
        }
    }
}

/** What the tracked-trip chip shows. A new [title] rolls in; [subtitle] updates in place. */
internal data class PillContent(
    val route: PillRoute,
    /** True until the tracker computes its first state. The badge shows a spinner meanwhile. */
    val starting: Boolean,
    val title: String,
    val subtitle: String?,
    /** What a tap does, read by screen readers ("double-tap to choose destination"). */
    val clickLabel: String? = null,
    /** The Live Update's progress, 0 to 1, for the fill inside the chip. Null: none. */
    val progress: Float? = null,
)

/**
 * The tracked-trip chip: the trip's status at a glance, as the Live Update shows it. A tap opens
 * the trip ([opensTripPage] decides where), which [PillContent.clickLabel] tells screen readers.
 */
@Composable
private fun trackedBarContent(
    session: LiveUpdateSession,
    route: PillRoute,
    opensTripPage: Boolean,
): PillContent {
    val context = LocalContext.current
    val strings = remember(context) { ContextStringLookup(context) }
    val state = session.state
    val (title, subtitle) = LiveUpdateTextFormatter.barText(state, strings, opensTripPage)
    val choosing = opensTripPage && !session.request.hasDestination
    return PillContent(
        route,
        starting = LiveUpdatePillModel.isStarting(session),
        title = title,
        subtitle = subtitle,
        clickLabel =
            stringResource(
                if (choosing) R.string.live_update_overlay_choose_destination
                else R.string.live_update_bar_open,
            ),
        progress = state?.let { LiveUpdateProgress.fraction(it) },
    )
}

/*
 * Both pills are filled with their route's colors, with the route's text color on top, as the
 * route headers of upstream's pages are. That keeps their text as legible as the route's own
 * badge, and keeps blue (upstream's key color) out of a route-colored app. Motion follows Material
 * 3 Expressive (see ExpressiveMotion): the pills spring in, morph their width between states, roll
 * a new title in, and square off a little while pressed.
 */
private val PILL_ELEVATION = 6.dp
private val CONTROLS_MAX_WIDTH = 600.dp

/** How much the progress fill darkens the route color. Darker only adds contrast to white text. */
private const val PROGRESS_FILL_ALPHA = 0.14f

/**
 * Slides the chip in once [content] is ready, and out when it turns null. The chip keeps its last
 * content while it slides out, and does not take taps then.
 *
 * Its layout space opens and closes with it, on a spring that doesn't bounce, so the Track pill
 * above rides up and down with the chip instead of jumping when the animation ends. The chip itself
 * gets the springy slide and scale.
 */
@Composable
private fun AnimatedTrackedTripBar(content: PillContent?, onClick: () -> Unit) {
    var lastContent by remember { mutableStateOf(content) }
    if (content != null) SideEffect { lastContent = content }
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = content != null
    val currentOnClick by rememberUpdatedState(onClick)
    AnimatedVisibility(
        visibleState = visible,
        enter =
            expandVertically(ExpressiveMotion.slowEffects(), Alignment.Top, clip = false) +
                slideInVertically(ExpressiveMotion.defaultSpatial()) { it / 2 } +
                scaleIn(
                    ExpressiveMotion.defaultSpatial(),
                    initialScale = 0.85f,
                    transformOrigin = BOTTOM_CENTER,
                ) +
                fadeIn(ExpressiveMotion.defaultEffects()),
        exit =
            shrinkVertically(ExpressiveMotion.slowEffects(), Alignment.Top, clip = false) +
                scaleOut(
                    ExpressiveMotion.defaultEffects(),
                    targetScale = 0.85f,
                    transformOrigin = BOTTOM_CENTER,
                ) +
                fadeOut(ExpressiveMotion.fastEffects()),
    ) {
        val shown = content ?: lastContent ?: return@AnimatedVisibility
        TrackedTripBar(shown, enabled = content != null) { currentOnClick() }
    }
}

/**
 * Grows "Track this trip" out of the chip's top edge. The space above the chip is part of the pill,
 * so it animates with it. Its layout space opens and closes with it, so when tracking starts the
 * Track pill folds away into the chip as the chip opens beneath it. The pill keeps its route while
 * it leaves, and ignores taps then.
 */
@Composable
private fun AnimatedTrackTripButton(route: PillRoute?, onClick: () -> Unit) {
    var lastRoute by remember { mutableStateOf(route) }
    if (route != null) SideEffect { lastRoute = route }
    val state = remember { MutableTransitionState(false) }
    state.targetState = route != null
    val currentOnClick by rememberUpdatedState(onClick)
    AnimatedVisibility(
        visibleState = state,
        enter =
            expandVertically(ExpressiveMotion.slowEffects(), Alignment.Top, clip = false) +
                scaleIn(
                    ExpressiveMotion.defaultSpatial(),
                    initialScale = 0.8f,
                    transformOrigin = BOTTOM_CENTER,
                ) +
                fadeIn(ExpressiveMotion.defaultEffects()),
        exit =
            shrinkVertically(ExpressiveMotion.slowEffects(), Alignment.Top, clip = false) +
                scaleOut(
                    ExpressiveMotion.defaultEffects(),
                    targetScale = 0.8f,
                    transformOrigin = BOTTOM_CENTER,
                ) +
                fadeOut(ExpressiveMotion.fastEffects()),
    ) {
        val shown = route ?: lastRoute ?: return@AnimatedVisibility
        TrackTripButton(shown, Modifier.padding(bottom = 8.dp), enabled = route != null) {
            currentOnClick()
        }
    }
}

private val BOTTOM_CENTER = TransformOrigin(0.5f, 1f)

/** Clips what is drawn above or below the bounds, and nothing at the sides. */
private fun Modifier.clipVertically() = drawWithContent {
    clipRect(left = -size.width, right = size.width * 2) { this@drawWithContent.drawContent() }
}

/**
 * Starts tracking the page's trip: a pill in that trip's route colors, with its badge and the live
 * data icon of upstream's realtime predictions.
 */
@Composable
internal fun TrackTripButton(
    route: PillRoute,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Pill(
        route,
        onClick,
        modifier = modifier,
        enabled = enabled,
        badge = { foreground -> PillBadge(route, starting = false, foreground) },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiveIcon(size = 16.dp)
            Text(
                stringResource(R.string.live_update_overlay_track),
                style = Typography.calloutSemibold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The tracked-trip chip: the route badge, two lines of status and a chevron, with the Live Update's
 * progress as a darker fill. One button for screen readers.
 */
@Composable
internal fun TrackedTripBar(content: PillContent, enabled: Boolean = true, onClick: () -> Unit) {
    var lastSubtitle by remember { mutableStateOf(content.subtitle) }
    content.subtitle?.let { SideEffect { lastSubtitle = it } }

    Pill(
        content.route,
        onClick,
        enabled = enabled,
        onClickLabel = content.clickLabel,
        progress = content.progress.takeUnless { content.starting },
        badge = { foreground -> PillBadge(content.route, content.starting, foreground) },
        trailing = { foreground ->
            Icon(
                painterResource(R.drawable.fa_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = foreground,
            )
        },
    ) {
        // A new title rolls up into place, so the countdown visibly ticks. The pill springs to its
        // new width on its own, so the title doesn't animate a size of its own. Clip only top and
        // bottom: the pill's own clip trims the sides as it resizes, so the old title isn't cut off
        // at the new title's width while it rolls out.
        AnimatedContent(
            content.title,
            modifier = Modifier.clipVertically(),
            transitionSpec = {
                (slideInVertically(ExpressiveMotion.fastSpatial()) { it } +
                        fadeIn(ExpressiveMotion.defaultEffects()) togetherWith
                        slideOutVertically(ExpressiveMotion.fastSpatial()) { -it } +
                            fadeOut(ExpressiveMotion.fastEffects()))
                    .using(null)
            },
            label = "pillTitle",
        ) { title ->
            Text(
                title,
                style = Typography.calloutSemibold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // Fade only. The pill's animateContentSize springs its height, and a second size
        // animation here would chase it and wobble.
        AnimatedVisibility(
            visible = content.subtitle != null,
            enter = fadeIn(ExpressiveMotion.defaultEffects()),
            exit = fadeOut(ExpressiveMotion.fastEffects()),
        ) {
            Text(
                content.subtitle ?: lastSubtitle.orEmpty(),
                style = Typography.footnote,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A pill in [route]'s colors, as wide as its content. The colors, the width and the progress fill
 * spring to new values, and the pill squares off a little while pressed.
 */
@Composable
private fun Pill(
    route: PillRoute,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    progress: Float? = null,
    badge: @Composable (foreground: Color) -> Unit,
    trailing: (@Composable (foreground: Color) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val background by
        animateColorAsState(
            composeColor(route.route.color) ?: colorResource(R.color.key),
            ExpressiveMotion.defaultEffects(),
            label = "pillBackground",
        )
    val foreground by
        animateColorAsState(
            composeColor(route.route.textColor) ?: colorResource(R.color.fill3),
            ExpressiveMotion.defaultEffects(),
            label = "pillForeground",
        )
    val fill by
        animateFloatAsState(progress ?: 0f, ExpressiveMotion.defaultSpatial(), label = "pillFill")
    val fillAlpha by
        animateFloatAsState(
            if (progress != null) PROGRESS_FILL_ALPHA else 0f,
            ExpressiveMotion.defaultEffects(),
            label = "pillFillAlpha",
        )
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        modifier = modifier.pressScale(interactionSource),
        shape = pressMorphShape(interactionSource),
        color = background,
        contentColor = foreground,
        shadowElevation = PILL_ELEVATION,
    ) {
        Row(
            Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    enabled = enabled,
                    onClickLabel = onClickLabel,
                    role = Role.Button,
                    onClick = onClick,
                )
                // Draw-only: the status text says the same, so screen readers get nothing extra.
                .drawBehind {
                    if (fillAlpha <= 0f) return@drawBehind
                    val width = size.width * fill.coerceIn(0f, 1f)
                    drawRect(
                        Color.Black.copy(alpha = fillAlpha),
                        topLeft = Offset(if (rtl) size.width - width else 0f, 0f),
                        size = Size(width, size.height),
                    )
                }
                .animateContentSize(ExpressiveMotion.defaultSpatial())
                .heightIn(min = 48.dp)
                .padding(start = 12.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            badge(foreground)
            Column(Modifier.weight(1f, fill = false), content = content)
            trailing?.invoke(foreground)
        }
    }
}

/**
 * The route badge, or a spinner while tracking starts. The badge has the pill's color, so an
 * outline in the text color sets it apart. Its content description names the route, which the pill
 * text doesn't.
 */
@Composable
private fun PillBadge(route: PillRoute, starting: Boolean, foreground: Color) {
    val startingLabel = stringResource(R.string.live_update_overlay_starting)
    AnimatedContent(
        route.takeUnless { starting },
        transitionSpec = {
            (scaleIn(ExpressiveMotion.fastSpatial(), initialScale = 0.6f) +
                    fadeIn(ExpressiveMotion.defaultEffects()) togetherWith
                    fadeOut(ExpressiveMotion.fastEffects()))
                .using(null)
        },
        contentAlignment = Alignment.Center,
        label = "pillBadge",
    ) { shown ->
        Box(Modifier.heightIn(min = 24.dp), contentAlignment = Alignment.Center) {
            if (shown == null) {
                // The indicator is its own semantics node. Clear it so the label merges into the
                // pill and TalkBack reads one button.
                CircularProgressIndicator(
                    Modifier.size(20.dp).clearAndSetSemantics {
                        contentDescription = startingLabel
                    },
                    color = foreground,
                    strokeWidth = 2.dp,
                )
            } else {
                RoutePill(
                    shown.route,
                    shown.line,
                    type = RoutePillType.FlexCompact,
                    border = BorderStroke(1.5.dp, foreground),
                )
            }
        }
    }
}

private fun composeColor(hex: String): Color? = parseRouteColor(hex)?.let { Color(it) }
