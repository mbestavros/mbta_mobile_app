package com.mbta.tid.mbta_app.android.forkSettings

import androidx.compose.runtime.Composable
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A group of settings that a fork feature adds to the settings screen. The settings feature doesn't
 * know the other features: each one registers its section with [ForkSettingsSections].
 */
interface ForkSettingsSection {
    /** Feature sections show in ascending order, above the built-in ones (previews, about). */
    val order: Int

    /** Pages that rows of this section open, such as a log viewer. */
    val pages: List<ForkSettingsPage>
        get() = emptyList()

    /** The section's group of rows. A row opens a page with [openPage] and the page's id. */
    @Composable fun Content(openPage: (String) -> Unit)
}

/** A page of the settings screen that a section's row opens. Back returns to the list. */
interface ForkSettingsPage {
    /** Stable, unique across features: the open page is saved by its id across rotation. */
    val id: String

    @Composable fun title(): String

    @Composable fun Content()
}

/**
 * The feature sections. Features register from their content provider's onCreate, which runs before
 * any activity starts, so the list is complete when the settings screen opens.
 */
object ForkSettingsSections {
    private val registered = CopyOnWriteArrayList<ForkSettingsSection>()

    fun register(section: ForkSettingsSection) {
        registered.addIfAbsent(section)
    }

    fun all(): List<ForkSettingsSection> = registered.sortedBy { it.order }
}
