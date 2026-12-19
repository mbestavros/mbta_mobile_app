package com.mbta.tid.mbta_app.android.forkSettings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mbta.tid.mbta_app.android.BuildConfig
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.more.MoreLink
import com.mbta.tid.mbta_app.android.util.SettingsCache
import com.mbta.tid.mbta_app.android.util.Typography
import com.mbta.tid.mbta_app.android.util.key
import com.mbta.tid.mbta_app.android.util.value
import com.mbta.tid.mbta_app.repositories.Settings
import com.mbta.tid.mbta_app.utils.SharedString
import org.koin.compose.koinInject

/**
 * The fork's settings: each feature's section ([ForkSettingsSections]), then upstream's preview
 * features and About. A section's row can open a page; Back returns to the list.
 */
@Composable
fun ForkSettingsScreen(sections: List<ForkSettingsSection>, onClose: () -> Unit) {
    var pageId by rememberSaveable { mutableStateOf<String?>(null) }
    val page = pageId?.let { id -> sections.flatMap { it.pages }.firstOrNull { it.id == id } }
    BackHandler(enabled = page != null) { pageId = null }

    // MaterialTheme sets no content color, so Text and Icon without a color would be black, which
    // is unreadable in dark mode. Upstream's pages get it from Scaffold; this Surface does the
    // same.
    Surface(
        Modifier.fillMaxSize(),
        color = colorResource(R.color.fill3),
        contentColor = colorResource(R.color.text),
    ) {
        ScreenContent(page, sections, onBack = { if (page != null) pageId = null else onClose() }) {
            pageId = it
        }
    }
}

@Composable
private fun ScreenContent(
    page: ForkSettingsPage?,
    sections: List<ForkSettingsSection>,
    onBack: () -> Unit,
    openPage: (String) -> Unit,
) {
    Column(
        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        Header(
            title = page?.title() ?: stringResource(R.string.fork_settings_title),
            backLabel =
                if (page != null) stringResource(R.string.fork_settings_title)
                else stringResource(R.string.back_button_label),
            onBack = onBack,
        )
        HorizontalDivider()
        Box(Modifier.weight(1f).fillMaxWidth().background(colorResource(R.color.fill1))) {
            if (page != null) {
                page.Content()
            } else {
                SettingsList(sections, openPage)
            }
        }
    }
}

/** The header of upstream's More sub-pages (Software licenses): a Back button and the title. */
@Composable
private fun Header(title: String, backLabel: String, onBack: () -> Unit) {
    Row(
        Modifier.statusBarsPadding()
            .padding(vertical = 8.dp, horizontal = 10.dp)
            .fillMaxWidth()
            .heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(colors = ButtonDefaults.key(), onClick = onBack) {
            Icon(
                painterResource(R.drawable.fa_chevron_left),
                modifier = Modifier.size(14.dp),
                contentDescription = null,
            )
            Text(backLabel, modifier = Modifier.padding(start = 4.dp))
        }
        Text(
            title,
            style = Typography.headlineSemibold,
            modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { heading() },
        )
    }
}

@Composable
private fun SettingsList(sections: List<ForkSettingsSection>, openPage: (String) -> Unit) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        sections.forEach { it.Content(openPage) }
        UpstreamPreviewsSection()
        AboutSection()
    }
}

/**
 * Upstream's feature flags. Upstream shows them only outside prod builds
 * (MoreSection.hiddenOnProd), and the fork's release is a prod build. Written through upstream's
 * [SettingsCache], so upstream's pages see a change at once. Upstream's own labels, so they're
 * translated.
 */
@Composable
internal fun UpstreamPreviewsSection(settingsCache: SettingsCache = koinInject()) {
    SettingsGroup(
        title = stringResource(R.string.fork_settings_previews_title),
        noteAbove = stringResource(R.string.fork_settings_previews_note),
        rows =
            UPSTREAM_PREVIEWS.map { (setting, label) ->
                {
                    val value = settingsCache.get(setting)
                    SettingsSwitchRow(label.value, value) { settingsCache.set(setting, it) }
                }
            },
    )
}

/** Upstream's preview flags, in the order of upstream's Feature Flags section. Debug mode last. */
internal val UPSTREAM_PREVIEWS: List<Pair<Settings, SharedString>> =
    listOf(
        Settings.SearchRouteResults to SharedString.RouteSearch,
        Settings.TimeOrderedDepartures to SharedString.TimeOrderedDepartures,
        Settings.DevDebugMode to SharedString.DebugMode,
    )

@Composable
private fun AboutSection() {
    SettingsGroup(
        title = stringResource(R.string.fork_settings_about_title),
        noteBelow = stringResource(R.string.fork_settings_about_note),
        rows =
            listOf(
                {
                    SettingsValueRow(
                        stringResource(R.string.fork_settings_about_version),
                        stringResource(
                            R.string.fork_settings_about_version_value,
                            BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE,
                        ),
                    )
                },
                {
                    SettingsValueRow(
                        stringResource(R.string.fork_settings_about_commit),
                        BuildConfig.FORK_COMMIT,
                    )
                },
                { MoreLink(stringResource(R.string.fork_settings_about_source), FORK_REPO_URL) },
                {
                    MoreLink(
                        stringResource(R.string.fork_settings_about_releases),
                        "$FORK_REPO_URL/releases",
                    )
                },
            ),
    )
}

internal const val FORK_REPO_URL = "https://github.com/mbestavros/mbta_mobile_app"
