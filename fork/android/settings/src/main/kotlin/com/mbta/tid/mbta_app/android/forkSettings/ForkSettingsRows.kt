package com.mbta.tid.mbta_app.android.forkSettings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mbta.tid.mbta_app.android.R
import com.mbta.tid.mbta_app.android.component.LabeledSwitch
import com.mbta.tid.mbta_app.android.more.MoreButton
import com.mbta.tid.mbta_app.android.util.Typography

/*
 * The rows of the settings screen. They look like upstream's More page (MoreSectionView), so the
 * fork's settings read as part of the app. Links and buttons use upstream's MoreButton and
 * MoreLink directly.
 */

/**
 * A titled group of rows in a bordered card, with a divider between rows. Put each row in [rows] as
 * its own composable; the dividers go between them.
 */
@Composable
fun SettingsGroup(
    title: String?,
    noteAbove: String? = null,
    noteBelow: String? = null,
    rows: List<@Composable () -> Unit>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Column(Modifier.padding(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = Typography.subheadlineSemibold,
                    modifier = Modifier.semantics { heading() },
                )
                if (noteAbove != null) Text(noteAbove, style = Typography.footnote)
            }
        }
        SettingsCard {
            rows.forEachIndexed { index, row ->
                row()
                if (index < rows.lastIndex) HorizontalDivider()
            }
        }
        if (noteBelow != null) Text(noteBelow, style = Typography.footnote)
    }
}

/** The bordered card that holds a group's rows, as on upstream's More page. */
@Composable
fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.clip(MaterialTheme.shapes.medium)
            .border(1.dp, colorResource(R.color.halo), MaterialTheme.shapes.medium)
            .background(colorResource(R.color.fill3)),
        content = content,
    )
}

/**
 * A switch with a label and an optional [note] below it. The whole row toggles, and screen readers
 * hear the label, the note and the state as one switch (upstream's [LabeledSwitch]).
 */
@Composable
fun SettingsSwitchRow(
    label: String,
    value: Boolean,
    note: String? = null,
    onValueChange: (Boolean) -> Unit,
) {
    LabeledSwitch(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp).sizeIn(minHeight = 32.dp),
        label = {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(label, style = Typography.body)
                if (note != null) {
                    Text(
                        note,
                        modifier = Modifier.padding(top = 2.dp).alpha(NOTE_ALPHA),
                        style = Typography.footnote,
                    )
                }
            }
        },
        value = value,
        onValueChange = onValueChange,
    )
}

/** A label and a value that can't be changed, such as the version. */
@Composable
fun SettingsValueRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .sizeIn(minHeight = 32.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = Typography.body, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Text(value, style = Typography.body, modifier = Modifier.alpha(NOTE_ALPHA))
    }
}

/**
 * A row that opens something: a page of this screen (a chevron), or a screen outside the app
 * ([external], an arrow). The icon is drawn only: screen readers hear the label and the note.
 */
@Composable
fun SettingsNavRow(
    label: String,
    note: String? = null,
    external: Boolean = false,
    onClick: () -> Unit,
) {
    MoreButton(
        label = label,
        action = onClick,
        note = note,
        icon = {
            Icon(
                painterResource(
                    if (external) R.drawable.arrow_up_right else R.drawable.fa_chevron_right,
                ),
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = colorResource(R.color.deemphasized),
            )
        },
    )
}

private const val NOTE_ALPHA = 0.6f
