package com.canis.hejje.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.CardShape
import com.canis.hejje.ui.components.Chevron
import com.canis.hejje.ui.components.HejjeDialog
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.rowTile
import com.canis.hejje.ui.theme.LocalPalette

@Composable
fun SettingRow(
    title: String,
    summary: String? = null,
    chevron: Boolean = false,
    enabled: Boolean = true,
    inset: androidx.compose.ui.unit.Dp = ScreenPadding,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) = ListRow(title, summary, icon?.let { { ShapeMark(it) } }, inset, enabled, end = if (chevron) { { Chevron() } } else null, onClick = onClick)

@Composable
fun SwitchRow(title: String, summary: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.rowTile().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = LocalPalette.current.accent, checkedThumbColor = LocalPalette.current.onAccent),
        )
    }
}

/** Pick one option from a short list. */
@Composable
fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, onDismiss: () -> Unit) {
    HejjeDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(value == selected, role = Role.RadioButton) { onSelect(value); onDismiss() }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(value == selected, null, colors = RadioButtonDefaults.colors(selectedColor = LocalPalette.current.accent))
                        Spacer(Modifier.width(12.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextAction(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) } },
    )
}

/** Good, bad or only so ([ok] null), as a mark; only what is wrong stands out. */
@Composable
internal fun StateMark(ok: Boolean?, wrong: ImageVector = HejjeIcons.Warning) = MaterialTheme.colorScheme.let { c ->
    when (ok) {
        true -> ShapeMark(HejjeIcons.Check)
        false -> ShapeMark(wrong, blob = Blob.TRIANGLE, back = c.tertiaryContainer, ink = c.onTertiaryContainer)
        null -> ShapeMark(HejjeIcons.Minus)
    }
}

/** How things stand, in one line at the top of a page. */
@Composable
internal fun StateCard(ok: Boolean, title: String, note: String, inset: androidx.compose.ui.unit.Dp = 0.dp) = MaterialTheme.colorScheme.let { c ->
    Row(
        Modifier.padding(horizontal = inset).fillMaxWidth().clip(CardShape).background(if (ok) c.primaryContainer else c.tertiaryContainer).padding(16.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (ok) ShapeMark(HejjeIcons.Check, blob = Blob.SUN, size = 56.dp, back = c.primary, ink = c.onPrimary)
        else ShapeMark(HejjeIcons.Warning, blob = Blob.TRIANGLE, size = 56.dp, back = c.onTertiaryContainer, ink = c.tertiaryContainer)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (ok) c.onPrimaryContainer else c.onTertiaryContainer)
            Text(note, style = MaterialTheme.typography.bodyMedium, color = if (ok) c.onPrimaryContainer else c.onTertiaryContainer)
        }
    }
}
