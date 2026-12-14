package com.mbta.tid.mbta_app.android.liveUpdate

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A tripwire for upstream code that the fork copies or relies on. [LiveTripScreen] and
 * [LiveTripMap] repeat what upstream's pages do, and the layer assumes how some upstream code
 * behaves. The compiler catches a renamed call, but not a new effect upstream adds. This test
 * fingerprints each of those upstream blocks, and fails when one changes, naming the fork code to
 * review.
 *
 * After a rebase that changes a block: compare it with the fork's code, update that if needed, then
 * put the new fingerprint from the failure message here. Often the change is only a comment.
 */
class MirroredUpstreamTest {
    private class Mirrored(
        val name: String,
        val upstreamFile: String,
        /** Matches the start of the block, through its opening `{`. */
        val start: Regex,
        val forkCopy: String,
        val fingerprint: String,
    )

    private val app = "androidApp/src/main/java/com/mbta/tid/mbta_app/android"
    private val shared = "shared/src/commonMain/kotlin/com/mbta/tid/mbta_app"

    private val mirrored =
        listOf(
            Mirrored(
                "ContentView map viewport",
                "$app/ContentView.kt",
                Regex("""val mapViewportState = rememberMapViewportState \{"""),
                "LiveTripMap's viewport",
                "511b2031b2274932",
            ),
            Mirrored(
                "ContentView viewport manager",
                "$app/ContentView.kt",
                Regex("""LaunchedEffect\(Unit\) \{(?=\s*mapViewModel\.setViewportManager)"""),
                "LiveTripMap's setViewportManager",
                "fe5ea157cd693eb9",
            ),
            Mirrored(
                "MapAndSheetPage map updates",
                "$app/pages/MapAndSheetPage.kt",
                Regex("""LaunchedEffect\(mapUpdate\) \{"""),
                "LiveTripMap's LaunchedEffect(mapUpdate)",
                "3a5a344c76381df9",
            ),
            Mirrored(
                "TripDetailsPage",
                "$app/pages/TripDetailsPage.kt",
                Regex("""fun TripDetailsPage\([\s\S]*?\n\) \{"""),
                "LiveTripScreen",
                "317c490a9cb79662",
            ),
            // Assumed, not copied.
            Mirrored(
                "subscribeToAlerts",
                "$app/state/subscribeToAlerts.kt",
                Regex("""fun subscribeToAlerts\([\s\S]*?\): AlertsStreamDataResponse\? \{"""),
                "activityAlerts: it must get the same AlertsViewModel (factory, key, owner)",
                "2493606550c6dab8",
            ),
            Mirrored(
                "ContentView socket attach",
                "$app/ContentView.kt",
                Regex("""LifecycleResumeEffect\(null\) \{(?=\s*socket\.attach)"""),
                "the layer's cold start, which relies on ContentView attaching the app's socket",
                "39cbcca7765b3b5b",
            ),
            Mirrored(
                "MapAndSheetPage error banner route",
                "$app/pages/MapAndSheetPage.kt",
                Regex("""LaunchedEffect\(currentNavEntry\) \{(?=\s*errorBannerViewModel)"""),
                "LiveTripLayer.leave, which resets the banner's route for upstream",
                "211903375ec0ff67",
            ),
            Mirrored(
                "TripDetailsView first activation",
                "$app/tripDetails/TripDetailsView.kt",
                Regex("""LaunchedEffect\(Unit\) \{(?=\s*tripDetailsVM\.setContext)"""),
                "LiveTripConnection: upstream's pages join the trip's channels on the app's socket",
                "8c640db35ca17637",
            ),
            Mirrored(
                "TripDetailsView resume activation",
                "$app/tripDetails/TripDetailsView.kt",
                Regex("""LifecycleResumeEffect\(Unit\) \{(?=\s*tripDetailsVM\.setActive)"""),
                "LiveTripConnection: upstream's pages join the trip's channels on the app's socket",
                "f35cc0ef0a2f860c",
            ),
            Mirrored(
                "MapLayerManager.setLayers",
                "$app/map/MapLayerManager.kt",
                Regex("""private suspend fun setLayers\([^)]*\) \{"""),
                "TripStopsLayerManager: it filters the stop layers that addLayers sets",
                "c7b13715e93b9645",
            ),
            Mirrored(
                "MapViewModel trip layer state",
                "$shared/viewModel/MapViewModel.kt",
                Regex("""LaunchedEffect\(\s*stopId,\s*stopMapData,[^)]*\) \{"""),
                "TripStopsLayerManager: it reads the trip's stops from State.TripDetails",
                "a7e3a6b63598757b",
            ),
            Mirrored(
                "MapViewModel updateMapDisplay",
                "$shared/viewModel/MapViewModel.kt",
                Regex("""private suspend fun updateMapDisplay\([^)]*\) \{"""),
                "TripStopsLayerManager: stop layers change only through addLayers",
                "d5958bfb4c798bf9",
            ),
            Mirrored(
                "TripStopRow tap",
                "$app/tripDetails/TripStopRow.kt",
                Regex("""val onTapRow: \(\) -> Unit = \{"""),
                "LiveTripScreen's stop taps: only a row that is not the target reaches the fork",
                "106f9ad0f8ee79f9",
            ),
            Mirrored(
                "TripDetailsView stop tap",
                "$app/tripDetails/TripDetailsView.kt",
                Regex("""fun onTapStop\(stop: TripDetailsStopList\.Entry\) \{"""),
                "LiveTripScreen's stop taps: a tap opens StopOverview of the parent station",
                "6f9e0b51c85a5c5f",
            ),
        )

    /** The repository root. Gradle runs unit tests in the module directory. */
    private val root: File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }

    /**
     * The text from [start] through the closing brace of the `{` it ends on. Not the first `{` in
     * the match: that may be a default lambda (`= {}`) in a parameter list.
     */
    private fun block(text: String, start: Regex): String? {
        val match = start.find(text) ?: return null
        val open = match.range.last
        check(text[open] == '{') { "$start must end on the block's opening brace" }
        var depth = 0
        for (i in open until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return text.substring(match.range.first, i + 1)
            }
        }
        return null
    }

    /** Whitespace changes, such as a reformat, keep the fingerprint. */
    private fun fingerprint(block: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(block.replace(Regex("""\s+"""), " ").toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(16)

    @Test
    fun `upstream code the fork copies is unchanged`() {
        val changed = mirrored.mapNotNull { m ->
            val text = File(root, m.upstreamFile).readText()
            val block =
                block(text, m.start)
                    ?: return@mapNotNull "${m.name}: not found in ${m.upstreamFile}. " +
                        "Find where upstream moved it, and review ${m.forkCopy}."
            check(block.length >= MIN_BLOCK_LENGTH) { "${m.name}: block too short: $block" }
            val now = fingerprint(block)
            if (now == m.fingerprint) null
            else
                "${m.name} (${m.upstreamFile}) changed: review ${m.forkCopy}, " +
                    "then set its fingerprint to \"$now\"."
        }

        assertTrue(changed.joinToString("\n", prefix = "Upstream changed:\n"), changed.isEmpty())
    }

    private companion object {
        /** Shorter than any real block: catches a start that matches an empty lambda. */
        const val MIN_BLOCK_LENGTH = 40
    }
}
