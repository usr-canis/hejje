package com.canis.hejje.ui.analyse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.SavedView
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.trips.TripCard

/** The title takes the first focus: on older phones the first field would, and the keyboard would come up by itself. */
@Composable
fun SheetTitle(title: String, text: String? = null) {
    Column(Modifier.padding(horizontal = ScreenPadding).padding(bottom = 8.dp)) {
        Text(title, Modifier.focusTarget().semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (text != null) Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NameSheet(title: String, start: String, over: Boolean, onDismiss: () -> Unit, onSave: (name: String, asNew: Boolean) -> Unit) {
    var name by rememberSaveable { mutableStateOf(start) }
    val accent = LocalPalette.current.accentText
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.imePadding().padding(horizontal = ScreenPadding).padding(bottom = 24.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                name, { name = it.take(SavedView.NAME_MAX) }, singleLine = true, label = { Text(stringResource(R.string.analyse_name)) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (over) TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), true) }) { Text(stringResource(R.string.analyse_save_new), color = accent) }
                TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), !over) }) { Text(stringResource(if (over) R.string.analyse_save_over else R.string.action_save), color = if (name.isNotBlank()) accent else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

/** The trips one row was made from, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripsSheet(title: String, trips: List<TripWithTags>, f: Formatter, onDismiss: () -> Unit, onTrip: (Long) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        LazyColumn(contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp)) {
            item {
                val n = pluralStringResource(R.plurals.trip_count, trips.size, trips.size)
                Text(title.ifEmpty { n }, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (title.isNotEmpty()) Text(n, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.padding(top = 8.dp))
            }
            items(trips, key = { it.trip.id }) { DatedTrip(it, f, onTrip) }
        }
    }
}

/** A trip as in the trip list, with its day over it. */
@Composable
fun DatedTrip(item: TripWithTags, f: Formatter, onTrip: (Long) -> Unit, asked: String = "") {
    Column {
        Text(f.dayLabel(dayOf(item), java.time.LocalDate.now()), Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (asked.isNotEmpty()) Text(asked, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleSmall)
        TripCard(item, f) { onTrip(item.trip.id) }
    }
}

private fun dayOf(t: TripWithTags) = java.time.Instant.ofEpochMilli(t.trip.startTime).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
