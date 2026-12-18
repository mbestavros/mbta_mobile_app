package com.mbta.tid.mbta_app.android.liveUpdate

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Material 3 Expressive motion for the fork's controls.
 *
 * Upstream uses Material 3 1.4.0, which keeps `MotionScheme.expressive()` internal. These are its
 * springs, copied from `ExpressiveMotionTokens`. Once upstream moves to a Material 3 version with
 * the public Expressive API, use `MaterialTheme.motionScheme` instead.
 *
 * Spatial springs move, resize and reshape things, and may overshoot a little. Effects springs
 * change colors and alpha, and never overshoot.
 */
internal object ExpressiveMotion {
    fun <T> fastSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.6f, stiffness = 800f)

    fun <T> defaultSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 380f)

    fun <T> slowSpatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 200f)

    fun <T> defaultEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 1600f)

    fun <T> fastEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 3800f)

    /**
     * Also used for layout space that opens or closes around a moving element: it doesn't bounce,
     * so its neighbors glide without bobbing.
     */
    fun <T> slowEffects(): FiniteAnimationSpec<T> = spring(dampingRatio = 1f, stiffness = 800f)
}

private const val STADIUM_PERCENT = 50f
private const val PRESSED_CORNER_PERCENT = 28f
private const val PRESSED_SCALE = 0.96f

/**
 * A stadium that squares off a little while pressed, as Material 3 Expressive buttons do. Use it
 * for the shape of a control whose taps go through [interactionSource].
 */
@Composable
internal fun pressMorphShape(interactionSource: InteractionSource): Shape {
    val pressed by interactionSource.collectIsPressedAsState()
    val percent by
        animateFloatAsState(
            if (pressed) PRESSED_CORNER_PERCENT else STADIUM_PERCENT,
            ExpressiveMotion.fastSpatial(),
            label = "pressCorner",
        )
    // The spring overshoots, and a corner can't be more than half the height.
    return RoundedCornerShape(CornerSize(percent.coerceIn(0f, STADIUM_PERCENT)))
}

/** Shrinks the control a little while pressed, with a springy release. */
@Composable
internal fun Modifier.pressScale(interactionSource: InteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by
        animateFloatAsState(
            if (pressed) PRESSED_SCALE else 1f,
            ExpressiveMotion.fastSpatial(),
            label = "pressScale",
        )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
