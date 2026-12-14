package com.mbta.tid.mbta_app.android.liveUpdate

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * The lifecycle of one trip page. It follows [parent] (MainActivity's) while the page is shown, and
 * is destroyed when the page leaves ([destroy]).
 *
 * The page needs its own: the layer outlives its pages, as MainActivity does, and anything that
 * waits for its lifecycle owner's ON_DESTROY would keep a closed page until the activity ends.
 * Mapbox's Compose `ViewAnnotation`, which upstream's `HomeMapView` uses for vehicles, does: each
 * annotation is a `ComposeView` with `DisposeOnViewTreeLifecycleDestroyed`, and Compose's
 * `AndroidView` sets the map's view tree owner to [LocalLifecycleOwner]. Its composition keeps the
 * page's whole map, about 200 MB of native memory each time the page closed (measured 2026-12-13).
 */
internal class LiveTripPageLifecycle(private val parent: Lifecycle) : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle
        get() = registry

    private val follow = LifecycleEventObserver { _, event ->
        if (registry.currentState != Lifecycle.State.DESTROYED) {
            registry.handleLifecycleEvent(event)
        }
    }

    init {
        // Dispatches the events up to the parent's current state at once.
        parent.addObserver(follow)
    }

    fun destroy() {
        parent.removeObserver(follow)
        if (registry.currentState == Lifecycle.State.DESTROYED) return
        // A registry can't go from INITIALIZED to DESTROYED.
        if (registry.currentState == Lifecycle.State.INITIALIZED) {
            registry.currentState = Lifecycle.State.CREATED
        }
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

/** Gives [content] its own [LiveTripPageLifecycle], destroyed when [content] leaves. */
@Composable
internal fun WithPageLifecycle(key: Any, content: @Composable () -> Unit) {
    val parent = LocalLifecycleOwner.current.lifecycle
    val page = remember(key, parent) { LiveTripPageLifecycle(parent) }
    // Declared before the content, so it is disposed after the content's own effects (Mapbox's
    // MapView.onDestroy among them).
    DisposableEffect(page) { onDispose { page.destroy() } }
    CompositionLocalProvider(LocalLifecycleOwner provides page, content = content)
}
