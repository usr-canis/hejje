package com.canis.hejje.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.Moment
import com.canis.hejje.domain.Moments
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.MomentIcons
import com.canis.hejje.ui.components.MomentMark
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.ShapeMark

/**
 * What a moment was, or a parked stop ([moment] is null then): one of the kinds, one of the user's own words from
 * before ([own]), or a new word, which is among them the next time. With it the place's name and a note.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MomentSheet(
    moment: Moment?, whenWhere: String, own: List<String>, onDismiss: () -> Unit, onDelete: (() -> Unit)? = null,
    onSave: (kind: String, name: String, note: String) -> Unit,
) {
    var kind by rememberSaveable { mutableStateOf(moment?.kind.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(moment?.name.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(moment?.note.orEmpty()) }
    var other by rememberSaveable { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme
    // A word chosen before keeps its pill, also while it is the only moment with it.
    val words = remember(own, moment) { (listOfNotNull(moment?.kind?.takeIf { it.isNotEmpty() && it !in Moments.KINDS }) + own).distinctBy { it.lowercase() } }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.background) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding).padding(bottom = 24.dp)) {
            Text(stringResource(R.string.moment_what), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Text(whenWhere, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            // Four beside each other, each kind in its own shape.
            val all: List<String?> = Moments.KINDS + words + null
            Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(12.dp)) {
                for (row in all.chunked(4)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (k in row) {
                        val on = if (k == null) other else !other && kind == k
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).selectable(on, role = Role.Checkbox) {
                                if (k == null) { other = !other; kind = Moments.UNSAID } else { val same = kind == k && !other; other = false; kind = if (same) Moments.UNSAID else k }
                            }.padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (k != null) MomentMark(k, 60.dp, on)
                            else ShapeMark(HejjeIcons.Plus, blob = Blob.COOKIE, size = 60.dp, back = if (on) colors.primary else colors.surfaceContainerHigh, ink = if (on) colors.onPrimary else colors.onSurface)
                            Text(if (k != null) MomentIcons.label(k) else stringResource(R.string.moment_other), style = MaterialTheme.typography.labelMedium, color = colors.onSurface, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (other) {
                Field(
                    kind, { kind = it.take(Moments.MAX_KIND) }, Modifier.fillMaxWidth().padding(top = 16.dp).focusRequester(field), singleLine = true,
                    label = { Text(stringResource(R.string.moment_own_word)) }, supportingText = { Text(stringResource(R.string.moment_own_note)) },
                )
                LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
            }
            Field(name, { name = it.take(Moments.MAX_NAME) }, Modifier.fillMaxWidth().padding(top = 16.dp), singleLine = true, label = { Text(stringResource(R.string.food_name_hint)) })
            Field(note, { note = it.take(Moments.MAX_NOTE) }, Modifier.fillMaxWidth().padding(top = 8.dp), maxLines = 5, label = { Text(stringResource(R.string.detail_note_hint)) })
            Text(stringResource(R.string.moment_private), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (onDelete != null) TextButton(onDelete) { Text(stringResource(R.string.moment_delete), color = colors.error) }
                Spacer(Modifier.weight(1f))
                TextButton(onDismiss) { Text(stringResource(R.string.moment_not_now), color = colors.onSurfaceVariant) }
                // A moment may stay unsaid; a stop is only worth keeping once something was said.
                MainButton({ onSave(kind.trim(), name.trim(), note.trim()) }, Modifier.heightIn(min = 48.dp), enabled = if (other) kind.isNotBlank() else moment != null || kind.isNotBlank() || name.isNotBlank() || note.isNotBlank()) {
                    Text(stringResource(R.string.action_save))
                }
            }
        }
    }
}
