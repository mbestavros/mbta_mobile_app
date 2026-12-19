package com.mbta.tid.mbta_app.android.forkSettings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.mbta.tid.mbta_app.android.BuildConfig
import com.mbta.tid.mbta_app.android.MyApplicationTheme
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.util.SettingsCache
import com.mbta.tid.mbta_app.android.util.value
import com.mbta.tid.mbta_app.repositories.MockSettingsRepository
import com.mbta.tid.mbta_app.repositories.Settings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ForkSettingsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val saved = mutableListOf<Map<Settings, Boolean>>()

    private fun string(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private fun isSwitch() = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    @Before
    fun startKoinWithSettings() {
        val repository =
            MockSettingsRepository(
                settings = Settings.entries.associateWith { false },
                onSaveSettings = { synchronized(saved) { saved += it } },
            )
        startKoin { modules(module { single { SettingsCache(repository) } }) }
    }

    @After fun tearDownKoin() = stopKoin()

    /** A section with a row that opens its page. */
    private object FakeSection : ForkSettingsSection {
        override val order = 0
        override val pages = listOf<ForkSettingsPage>(FakePage)

        @Composable
        override fun Content(openPage: (String) -> Unit) {
            SettingsGroup(
                "Fake section",
                rows = listOf({ SettingsNavRow("Open fake page") { openPage(FakePage.id) } }),
            )
        }
    }

    private object FakePage : ForkSettingsPage {
        override val id = "test.fakePage"

        @Composable override fun title() = "Fake page"

        @Composable
        override fun Content() {
            Text("Fake page body")
        }
    }

    private fun render(sections: List<ForkSettingsSection> = listOf(FakeSection)): () -> Int {
        var closes = 0
        compose.setContent {
            MyApplicationTheme { ForkSettingsScreen(sections, onClose = { closes++ }) }
        }
        compose.waitForIdle()
        return { closes }
    }

    @Test
    fun `the screen is headed and lists feature sections, upstream previews and about`() {
        render()

        compose.onNodeWithText(string(R.string.fork_settings_title)).assert(isHeading())
        compose.onNodeWithText("Fake section").assert(isHeading())
        compose
            .onNodeWithText(string(R.string.fork_settings_previews_title))
            .performScrollTo()
            .assert(isHeading())
        compose
            .onNodeWithText(string(R.string.fork_settings_about_title))
            .performScrollTo()
            .assert(isHeading())
    }

    @Test
    fun `back on the list closes the screen`() {
        val closes = render()

        compose
            .onNode(hasText(string(R.string.back_button_label)) and hasClickAction())
            .performClick()

        assertEquals(1, closes())
    }

    @Test
    fun `a row opens its page, and both back buttons return to the list`() {
        val closes = render()

        compose.onNodeWithText("Open fake page").assertHasClickAction().performClick()
        compose.onNodeWithText("Fake page").assert(isHeading())
        compose.onNodeWithText("Fake page body").assertExists()
        compose.onNodeWithText("Fake section").assertDoesNotExist()

        // The header's back button names where it goes.
        compose
            .onNode(hasText(string(R.string.fork_settings_title)) and hasClickAction())
            .performClick()
        compose.onNodeWithText("Fake section").assertExists()

        // System back too.
        compose.onNodeWithText("Open fake page").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Fake page body").assertExists()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Fake section").assertExists()
        assertEquals(0, closes())
    }

    @Test
    fun `upstream previews are switches that write upstream's settings`() {
        var labels = emptyList<String>()
        compose.setContent {
            labels = UPSTREAM_PREVIEWS.map { it.second.value }
            MyApplicationTheme { ForkSettingsScreen(emptyList(), onClose = {}) }
        }
        compose.waitForIdle()
        assertEquals(3, labels.size)

        labels.forEach { label ->
            compose
                .onNodeWithText(label, substring = true)
                .performScrollTo()
                .assert(isSwitch())
                .assertIsOff()
        }
        compose.onNodeWithText(labels.first(), substring = true).performClick().assertIsOn()

        compose.waitUntil { synchronized(saved) { saved.isNotEmpty() } }
        assertEquals(
            mapOf(Settings.SearchRouteResults to true),
            synchronized(saved) { saved.last() },
        )
    }

    @Test
    fun `about shows the version, build and commit`() {
        render(emptyList())

        compose
            .onNodeWithText(BuildConfig.VERSION_NAME, substring = true)
            .performScrollTo()
            .assertExists()
        compose.onNodeWithText(BuildConfig.FORK_COMMIT).performScrollTo().assertExists()
        compose
            .onNodeWithText(string(R.string.fork_settings_about_source))
            .performScrollTo()
            .assertHasClickAction()
        compose
            .onAllNodesWithText(string(R.string.fork_settings_about_releases))
            .assertCountEquals(1)
        assertTrue(BuildConfig.FORK_COMMIT.isNotBlank())
    }

    @Test
    @Config(qualifiers = "+night")
    fun `in dark mode, text gets the theme's light text color, not black`() {
        var contentColor = Color.Unspecified
        val section =
            object : ForkSettingsSection {
                override val order = 0

                @Composable
                override fun Content(openPage: (String) -> Unit) {
                    contentColor = LocalContentColor.current
                }
            }
        compose.setContent {
            MyApplicationTheme(darkTheme = true) {
                ForkSettingsScreen(listOf(section), onClose = {})
            }
        }
        compose.waitForIdle()

        val text = Color(RuntimeEnvironment.getApplication().getColor(R.color.text))
        assertEquals(text, contentColor)
        // R.color.text is light at night, so a regression to the default (black) fails here.
        assertTrue(text.luminance() > 0.5f)
    }

    @Test
    fun `registered sections are listed in order`() {
        val second =
            object : ForkSettingsSection {
                override val order = 20

                @Composable override fun Content(openPage: (String) -> Unit) {}
            }
        val first =
            object : ForkSettingsSection {
                override val order = 10

                @Composable override fun Content(openPage: (String) -> Unit) {}
            }

        ForkSettingsSections.register(second)
        ForkSettingsSections.register(first)
        ForkSettingsSections.register(first)

        val ours = ForkSettingsSections.all().filter { it === first || it === second }
        assertEquals(listOf(first, second), ours)
    }
}
