package com.mbta.tid.mbta_app.android.liveUpdate

import android.app.Application
import android.widget.FrameLayout
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.testing.TestLifecycleOwner
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The trip page's own lifecycle ([LiveTripPageLifecycle]), and the leak it prevents. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiveTripPageLifecycleTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `it follows its parent until it is destroyed`() {
        val parent = TestLifecycleOwner(Lifecycle.State.RESUMED, Dispatchers.Unconfined)
        val page = LiveTripPageLifecycle(parent.lifecycle)
        assertEquals(Lifecycle.State.RESUMED, page.lifecycle.currentState)

        parent.currentState = Lifecycle.State.CREATED
        assertEquals(Lifecycle.State.CREATED, page.lifecycle.currentState)

        page.destroy()
        assertEquals(Lifecycle.State.DESTROYED, page.lifecycle.currentState)
        parent.currentState = Lifecycle.State.RESUMED
        assertEquals(Lifecycle.State.DESTROYED, page.lifecycle.currentState)
    }

    @Test
    fun `it can be destroyed before its parent was created`() {
        val parent = TestLifecycleOwner(Lifecycle.State.INITIALIZED, Dispatchers.Unconfined)
        val page = LiveTripPageLifecycle(parent.lifecycle)

        page.destroy()

        assertEquals(Lifecycle.State.DESTROYED, page.lifecycle.currentState)
    }

    /**
     * What upstream's map does with Mapbox's `ViewAnnotation`: a `ComposeView` with
     * `DisposeOnViewTreeLifecycleDestroyed` and the page's composition as parent, in the map view
     * that `AndroidView` hosts. Returns that annotation view after the page left.
     */
    private fun annotationAfterThePageLeft(withPageLifecycle: Boolean): ComposeView {
        var annotation: ComposeView? = null
        var shown by mutableStateOf(true)
        compose.setContent {
            if (shown) {
                val page =
                    @Composable {
                        val parentContext = rememberCompositionContext()
                        AndroidView(
                            factory = { context ->
                                FrameLayout(context).apply {
                                    val view =
                                        ComposeView(context).apply {
                                            setViewCompositionStrategy(
                                                ViewCompositionStrategy
                                                    .DisposeOnViewTreeLifecycleDestroyed,
                                            )
                                            setParentCompositionContext(parentContext)
                                            setContent { Text("vehicle") }
                                        }
                                    annotation = view
                                    addView(view)
                                }
                            },
                        )
                    }
                if (withPageLifecycle) WithPageLifecycle("trip") { page() } else page()
            }
        }
        compose.waitForIdle()
        val view = checkNotNull(annotation)
        assertTrue(view.hasComposition)

        shown = false
        compose.waitForIdle()
        return view
    }

    @Test
    fun `without the page's lifecycle, a map annotation outlives the page`() {
        // The leak: the annotation waits for the activity's ON_DESTROY.
        assertTrue(annotationAfterThePageLeft(withPageLifecycle = false).hasComposition)
    }

    @Test
    fun `with the page's lifecycle, a map annotation is disposed with the page`() {
        assertFalse(annotationAfterThePageLeft(withPageLifecycle = true).hasComposition)
    }

    @Test
    fun `Mapbox's lifecycle owner, the deprecated ui one, is the page's`() {
        var page: LifecycleOwner? = null
        var seen: LifecycleOwner? = null
        compose.setContent {
            WithPageLifecycle("trip") {
                page = androidx.lifecycle.compose.LocalLifecycleOwner.current
                @Suppress("DEPRECATION")
                seen = androidx.compose.ui.platform.LocalLifecycleOwner.current
            }
        }
        compose.waitForIdle()

        assertTrue(page is LiveTripPageLifecycle)
        assertSame(page, seen)
    }
}
