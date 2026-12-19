package com.mbta.tid.mbta_app.android.liveUpdate

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.forkSettings.BooleanSetting
import com.mbta.tid.mbta_app.android.forkSettings.ForkSettingsPage
import com.mbta.tid.mbta_app.android.forkSettings.ForkSettingsSection
import com.mbta.tid.mbta_app.android.forkSettings.ForkSettingsStore
import com.mbta.tid.mbta_app.android.forkSettings.SettingsCard
import com.mbta.tid.mbta_app.android.forkSettings.SettingsGroup
import com.mbta.tid.mbta_app.android.forkSettings.SettingsNavRow
import com.mbta.tid.mbta_app.android.forkSettings.SettingsSwitchRow
import com.mbta.tid.mbta_app.android.more.MoreButton
import com.mbta.tid.mbta_app.android.util.Typography
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.core.context.GlobalContext

/** The feature's settings, stored by the settings feature ([ForkSettingsStore]). */
object LiveUpdateSettings {
    /** The tracked-trip chip on every screen of the app ([OverlayDecision.showsChip]). */
    val SHOW_CHIP = BooleanSetting("liveUpdate.showChip", default = true)

    /** Live Update notifications go to connected watches ([LiveUpdateNotification]). */
    val SHOW_ON_WATCH = BooleanSetting("liveUpdate.showOnWatch", default = true)

    fun showOnWatch(context: Context): Boolean = ForkSettingsStore.get(context).get(SHOW_ON_WATCH)

    /**
     * Android's settings for the Live Update channel: lock screen, status bar chip, sound. Android
     * owns these, so the fork links to them instead of copying them.
     */
    fun channelSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, LiveUpdateNotification.CHANNEL_ID)
}

/**
 * The Live Updates group of the fork's settings. [LiveUpdateInitializer] registers it.
 *
 * The controller comes from Koin when the section is drawn, and may be missing: on a cold start
 * from the launcher shortcut, the settings screen can open before [LiveUpdateBootstrap] has run.
 * Nothing is tracked then, so the section just leaves out Stop tracking.
 */
object LiveUpdateSettingsSection : ForkSettingsSection {
    override val order = 0
    override val pages: List<ForkSettingsPage> = listOf(LiveUpdateDiagnosticsPage)

    @Composable
    override fun Content(openPage: (String) -> Unit) {
        val controller = remember { GlobalContext.getOrNull()?.getOrNull<LiveUpdateController>() }
        LiveUpdateSettingsGroup(controller, openPage)
    }
}

@Composable
internal fun LiveUpdateSettingsGroup(
    controller: LiveUpdateController?,
    openPage: (String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { ForkSettingsStore.get(context) }
    val showChip by store.state(LiveUpdateSettings.SHOW_CHIP).collectAsState()
    val showOnWatch by store.state(LiveUpdateSettings.SHOW_ON_WATCH).collectAsState()
    val session by (controller?.session ?: remember { MutableStateFlow(null) }).collectAsState()
    var confirmStop by rememberSaveable { mutableStateOf(false) }
    val tripName =
        LiveUpdateSwitch.currentTripName(session)?.let { (route, headsign) ->
            stringResource(R.string.live_update_title, route, headsign)
        }

    val rows =
        buildList<@Composable () -> Unit> {
            add {
                SettingsSwitchRow(
                    stringResource(R.string.live_update_settings_chip),
                    showChip,
                    note = stringResource(R.string.live_update_settings_chip_note),
                ) {
                    store.set(LiveUpdateSettings.SHOW_CHIP, it)
                }
            }
            add {
                SettingsSwitchRow(
                    stringResource(R.string.live_update_settings_watch),
                    showOnWatch,
                    note = stringResource(R.string.live_update_settings_watch_note),
                ) {
                    store.set(LiveUpdateSettings.SHOW_ON_WATCH, it)
                }
            }
            add {
                SettingsNavRow(
                    stringResource(R.string.live_update_settings_notifications),
                    note = stringResource(R.string.live_update_settings_notifications_note),
                    external = true,
                ) {
                    openChannelSettings(context)
                }
            }
            add {
                SettingsNavRow(
                    stringResource(R.string.live_update_diagnostics_title),
                    note = stringResource(R.string.live_update_diagnostics_note),
                ) {
                    openPage(LiveUpdateDiagnosticsPage.ID)
                }
            }
            if (session != null && controller != null) {
                add {
                    MoreButton(
                        label = stringResource(R.string.live_update_card_stop),
                        action = { confirmStop = true },
                        note =
                            tripName?.let {
                                stringResource(R.string.live_update_settings_stop_note, it)
                            },
                    )
                }
            }
        }
    SettingsGroup(title = stringResource(R.string.live_update_settings_title), rows = rows)

    if (confirmStop && session != null && controller != null) {
        StopTrackingDialog(
            tripName,
            onConfirm = {
                confirmStop = false
                controller.stopNow()
            },
            onDismiss = { confirmStop = false },
        )
    }
}

private fun openChannelSettings(context: Context) {
    // The page fails to open for a channel that doesn't exist yet.
    LiveUpdateNotification.ensureChannel(context)
    try {
        context.startActivity(LiveUpdateSettings.channelSettingsIntent(context))
    } catch (e: ActivityNotFoundException) {
        Log.w(LIVE_UPDATE_TAG, "No notification settings page", e)
    }
}

/** Asks before Stop tracking, which has no Undo here. Styled like [SwitchTripDialog]. */
@Composable
private fun StopTrackingDialog(tripName: String?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.live_update_card_stop), style = Typography.body)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.live_update_settings_keep), style = Typography.body)
            }
        },
        title = {
            Text(
                stringResource(R.string.live_update_switch_title),
                style = Typography.headlineBold,
            )
        },
        text = {
            Text(
                if (tripName != null) {
                    stringResource(R.string.live_update_settings_stop_text, tripName)
                } else {
                    stringResource(R.string.live_update_settings_stop_text_unknown)
                },
            )
        },
        containerColor = colorResource(R.color.fill3),
    )
}

/**
 * The [LiveUpdateDiagnostics] log, newest first, with Share (as plain text) and Clear. Until now it
 * could only be read with adb.
 */
object LiveUpdateDiagnosticsPage : ForkSettingsPage {
    const val ID = "liveUpdate.diagnostics"
    override val id = ID

    @Composable
    override fun title(): String = stringResource(R.string.live_update_diagnostics_title)

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val diagnostics = remember { LiveUpdateDiagnostics(context) }
        var entries by remember { mutableStateOf(diagnostics.entries().asReversed()) }
        DiagnosticsContent(
            entries,
            onShare = { shareDiagnostics(context, entries) },
            onClear = {
                diagnostics.clear()
                entries = emptyList()
            },
        )
    }
}

@Composable
internal fun DiagnosticsContent(entries: List<String>, onShare: () -> Unit, onClear: () -> Unit) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (entries.isEmpty()) {
            Text(stringResource(R.string.live_update_diagnostics_empty), style = Typography.body)
            return@Column
        }
        SettingsCard {
            MoreButton(stringResource(R.string.live_update_diagnostics_share), onShare)
            HorizontalDivider()
            MoreButton(stringResource(R.string.live_update_diagnostics_clear), onClear)
        }
        SettingsCard {
            SelectionContainer {
                Column {
                    entries.forEachIndexed { index, entry ->
                        Text(
                            entry,
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = Typography.footnote.copy(fontFamily = FontFamily.Monospace),
                        )
                        if (index < entries.lastIndex) HorizontalDivider()
                    }
                }
            }
        }
    }
}

private fun shareDiagnostics(context: Context, entries: List<String>) {
    val subject = context.getString(R.string.live_update_diagnostics_share_subject)
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, entries.joinToString("\n"))
    context.startActivity(Intent.createChooser(send, subject))
}
