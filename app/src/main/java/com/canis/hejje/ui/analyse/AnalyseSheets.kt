package com.canis.hejje.ui.analyse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.Analyse
import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Only
import com.canis.hejje.domain.Period
import com.canis.hejje.domain.PeriodKind
import com.canis.hejje.domain.Pick
import com.canis.hejje.domain.SavedView
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.TimePick
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.insights.PeriodPicker
import com.canis.hejje.ui.theme.LocalPalette
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

@Composable
fun SheetTitle(title: String, text: String? = null) {
    Column(Modifier.padding(horizontal = ScreenPadding).padding(bottom = 8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (text != null) Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SheetRow(title: String, text: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = ScreenPadding, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A sheet of choices that take effect at once: what is under it follows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceSheet(title: String, text: String?, onDismiss: () -> Unit, extra: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.Top) {
            // Android 8 gives a new window's first field the focus, and the keyboard comes up: here the title has it.
            Box(Modifier.weight(1f).focusTarget()) { SheetTitle(title, text) }
            extra()
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).imePadding().padding(horizontal = ScreenPadding).padding(bottom = 8.dp), content = content)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done), color = LocalPalette.current.accentText) }
        }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) = FilterChip(
    selected = on, onClick = onClick, enabled = enabled, label = { Text(text) },
    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = LocalPalette.current.accent.copy(alpha = 0.16f)),
)

@Composable
private fun Chips(modifier: Modifier = Modifier, content: @Composable () -> Unit) = FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
fun ShowSheet(view: AnalyseView, facts: List<DriveFacts>, t: AnalyseText, onDismiss: () -> Unit, onPick: (List<Pick>) -> Unit) {
    val known = remember(facts) { Measure.entries.filter { m -> facts.any { Analyse.of(m, it) != null } }.toSet() }
    val spot = view.only.spot != null
    ChoiceSheet(stringResource(R.string.analyse_show_title), stringResource(R.string.analyse_chosen, view.show.size, AnalyseView.MOST), onDismiss) {
        Measure.Group.entries.forEach { g ->
            SectionTitle(stringResource(when (g) { Measure.Group.TRIP -> R.string.analyse_group_trip; Measure.Group.SPEED -> R.string.analyse_group_speed; Measure.Group.ENGINE -> R.string.analyse_group_engine }), Modifier.offset(y = (-8).dp))
            Measure.entries.filter { it.group == g }.forEachIndexed { i, m ->
                val ways = m.waysAt(spot)
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(t.measure(m), style = MaterialTheme.typography.bodyLarge)
                    when {
                        ways.isEmpty() -> Quiet(stringResource(R.string.analyse_not_at_spot))
                        m !in known -> Quiet(stringResource(if (g == Measure.Group.ENGINE) R.string.analyse_no_adapter else R.string.analyse_unknown))
                        else -> Chips {
                            ways.forEach { w ->
                                val p = Pick(m, w)
                                val on = p in view.show
                                // One stays: without any there is nothing to see.
                                Chip(if (m == Measure.TRIPS) stringResource(R.string.analyse_count) else t.way(w), on, on || view.show.size < AnalyseView.MOST) {
                                    if (!on) onPick(view.show + p) else if (view.show.size > 1) onPick(view.show - p)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Quiet(text: String) = Text(text, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun SplitSheet(split: Split, t: AnalyseText, onDismiss: () -> Unit, onPick: (Split) -> Unit) {
    ChoiceSheet(stringResource(R.string.analyse_split), null, onDismiss) {
        Split.entries.forEach { s ->
            val note = when (s) { Split.NONE -> R.string.analyse_split_none_text; Split.HOUR -> R.string.analyse_split_hour_text; Split.PLACE -> R.string.analyse_split_place_text; else -> null }
            Row(Modifier.fillMaxWidth().selectable(s == split, role = Role.RadioButton) { onPick(s) }.heightIn(min = 52.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.split(s), style = MaterialTheme.typography.bodyLarge)
                    if (note != null) Text(stringResource(note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (s == split) Icon(HejjeIcons.Check, null, tint = LocalPalette.current.accentText)
            }
        }
    }
}

@Composable
fun TimeSheet(time: TimePick, first: LocalDate?, today: LocalDate, t: AnalyseText, onDismiss: () -> Unit, onPick: (TimePick) -> Unit) {
    val period = when (time.kind) { TimePick.Kind.LAST_DAYS, TimePick.Kind.RANGE -> null; else -> PeriodKind.valueOf(time.kind.name) }
    ChoiceSheet(stringResource(R.string.analyse_when), t.time(time, today), onDismiss) {
        val kind = period ?: PeriodKind.ALL
        val back = if (period == null) 0 else time.n
        val p = Period.of(kind, today, back, first)
        PeriodPicker(
            kind, p, today, kind != PeriodKind.ALL && Period.of(kind, today, back + 1, first).to >= (first ?: today), Modifier.padding(top = 8.dp), sinceToo = false, none = period == null,
            onKind = { onPick(TimePick.of(it, 0)) }, onBack = { onPick(TimePick.of(kind, back + 1)) }, onForward = { onPick(TimePick.of(kind, back - 1)) },
        )
        SectionTitle(stringResource(R.string.analyse_last))
        Chips { listOf(7, 30, 90, 365).forEach { n -> Chip(stringResource(R.string.analyse_days, n), time.kind == TimePick.Kind.LAST_DAYS && time.n == n) { onPick(TimePick(TimePick.Kind.LAST_DAYS, n)) } } }
        SectionTitle(stringResource(R.string.analyse_range))
        // Starting from what is chosen now, so that only one end needs changing.
        val (a, b) = time.range(today)
        fun range(from: LocalDateTime?, until: LocalDateTime?) = onPick(TimePick(TimePick.Kind.RANGE, from = from?.toString(), until = until?.toString()))
        End(stringResource(R.string.analyse_range_from), a, false, first ?: today, today, t) { range(it, b) }
        End(stringResource(R.string.analyse_range_until), b, true, today, today, t) { range(a, it) }
        if (a != null && b != null && a >= b) Text(stringResource(R.string.analyse_range_wrong), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        else Quiet(stringResource(R.string.analyse_range_note))
    }
}

/** One end of a time range: its day, and the time on it (or the whole day). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun End(label: String, at: LocalDateTime?, end: Boolean, open: LocalDate, today: LocalDate, t: AnalyseText, onPick: (LocalDateTime?) -> Unit) {
    var date by rememberSaveable { mutableStateOf(false) }
    var clock by rememberSaveable { mutableStateOf(false) }
    // Midnight at the end is the end of the day before.
    val whole = at?.toLocalTime() == LocalTime.MIDNIGHT
    val day = at?.toLocalDate()?.let { if (end && whole) it.minusDays(1) else it }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        OutlinedButton(onClick = { date = true }) { Text(day?.let { t.day(it, today) } ?: stringResource(R.string.analyse_any_day)) }
        OutlinedButton(onClick = { clock = true }, enabled = day != null) { Text(if (day == null || whole) stringResource(if (end) R.string.analyse_day_end else R.string.analyse_day_start) else t.clock(at.hour * 60 + at.minute)) }
    }
    if (date) {
        val state = rememberDatePickerState((day ?: open).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { date = false },
            confirmButton = {
                TextButton(onClick = {
                    date = false
                    state.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        onPick(if (at == null || whole) (if (end) d.plusDays(1) else d).atStartOfDay() else d.atTime(at.toLocalTime()))
                    }
                }) { Text(stringResource(R.string.action_done)) }
            },
            dismissButton = { TextButton(onClick = { date = false; onPick(null) }) { Text(stringResource(R.string.analyse_any_day)) } },
        ) { DatePicker(state, showModeToggle = true) }
    }
    if (clock && day != null) ClockDialog(if (whole) (if (end) 18 * 60 else 8 * 60) else at.hour * 60 + at.minute, stringResource(R.string.analyse_whole_day), { clock = false }) { min ->
        clock = false
        onPick(if (min == null || min == 0 && end) (if (end) day.plusDays(1) else day).atStartOfDay() else day.atTime(min / 60, min % 60))
    }
}

/** @param onPick minutes of the day, or null for [none] */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClockDialog(start: Int, none: String, onDismiss: () -> Unit, onPick: (Int?) -> Unit) {
    val state = rememberTimePickerState(start / 60, start % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss, confirmButton = { TextButton(onClick = { onPick(state.hour * 60 + state.minute) }) { Text(stringResource(R.string.action_done)) } },
        dismissButton = { TextButton(onClick = { onPick(null) }) { Text(none) } }, text = { TimePicker(state) },
    )
}

@Composable
fun OnlySheet(only: Only, facts: List<DriveFacts>, t: AnalyseText, onDismiss: () -> Unit, onSpot: () -> Unit, onPick: (Only) -> Unit) {
    var places by rememberSaveable { mutableStateOf(false) }
    var clock by rememberSaveable { mutableStateOf(0) }
    if (places) return PlaceSheet(only.place, facts, { places = false }) { onPick(only.copy(place = it)); places = false }
    ChoiceSheet(
        stringResource(R.string.analyse_only), t.only(only), onDismiss,
        extra = { if (only != Only()) TextButton(onClick = { onPick(Only()) }, Modifier.padding(end = 8.dp)) { Text(stringResource(R.string.action_clear), color = LocalPalette.current.accentText) } },
    ) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onSpot).heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.analyse_near), style = MaterialTheme.typography.bodyLarge)
                Text(only.spot?.let(t::spot) ?: stringResource(R.string.analyse_near_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { places = true }.heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.analyse_place), style = MaterialTheme.typography.bodyLarge)
                Text(only.place ?: stringResource(R.string.analyse_any_place), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val vehicles = remember(facts) { facts.filter { !it.passenger }.groupBy { it.vehicleId }.entries.sortedByDescending { it.value.size }.map { it.key } }
        val passenger = remember(facts) { facts.any { it.passenger } }
        if (vehicles.size > 1 || passenger || only.who != Only.MINE) {
            SectionTitle(stringResource(R.string.analyse_who))
            Chips {
                Chip(stringResource(R.string.filter_my_vehicles), only.who == Only.MINE) { onPick(only.copy(who = Only.MINE)) }
                if (vehicles.size > 1) vehicles.forEach { id -> Chip(t.vehicle(id), only.who == "v$id") { onPick(only.copy(who = "v$id")) } }
                if (passenger) Chip(stringResource(R.string.passenger), only.who == Only.PASSENGER) { onPick(only.copy(who = Only.PASSENGER)) }
            }
        }
        SectionTitle(stringResource(R.string.analyse_on_days))
        Chips {
            (1..7).forEach { d -> Chip(t.days(listOf(d)), d in only.days) { onPick(only.copy(days = (if (d in only.days) only.days - d else only.days + d).sorted().let { if (it.size == 7) emptyList() else it })) } }
            listOf(listOf(1, 2, 3, 4, 5), listOf(6, 7)).forEach { l -> Chip(t.days(l), only.days == l) { onPick(only.copy(days = if (only.days == l) emptyList() else l)) } }
        }
        SectionTitle(stringResource(R.string.analyse_set_off))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { clock = 1 }) { Text(only.fromMin?.let(t::clock) ?: stringResource(R.string.analyse_any_time)) }
            Text("–", style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = { clock = 2 }) { Text(only.untilMin?.let(t::clock) ?: stringResource(R.string.analyse_any_time)) }
        }
        val a = only.fromMin
        val b = only.untilMin
        if (a != null && b != null && a > b) Quiet(stringResource(R.string.analyse_past_midnight))
        val tags = remember(facts) { facts.flatMap { it.tags }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
        if (tags.isNotEmpty() || only.tag != null) {
            SectionTitle(stringResource(R.string.analyse_split_tag))
            Chips { (tags + listOfNotNull(only.tag)).distinct().forEach { g -> Chip(g, only.tag == g) { onPick(only.copy(tag = if (only.tag == g) null else g)) } } }
        }
        SectionTitle(stringResource(R.string.analyse_length))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val unit = if (t.f.miles) 1609.344 else 1000.0
            Metres(stringResource(R.string.analyse_at_least_label), only.minM, unit, t.f.distanceUnit, Modifier.weight(1f)) { onPick(only.copy(minM = it)) }
            Metres(stringResource(R.string.analyse_at_most_label), only.maxM, unit, t.f.distanceUnit, Modifier.weight(1f)) { onPick(only.copy(maxM = it)) }
        }
        if (only.minM != null && only.maxM != null && only.minM > only.maxM) Text(stringResource(R.string.analyse_length_wrong), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
    if (clock != 0) ClockDialog((if (clock == 1) only.fromMin else only.untilMin) ?: if (clock == 1) 17 * 60 else 21 * 60, stringResource(R.string.analyse_any_time), { clock = 0 }) { min ->
        onPick(if (clock == 1) only.copy(fromMin = min) else only.copy(untilMin = min))
        clock = 0
    }
}

@Composable
private fun Metres(label: String, metres: Double?, unit: Double, unitName: String, modifier: Modifier, onPick: (Double?) -> Unit) {
    fun text(m: Double?) = m?.let { java.math.BigDecimal(it / unit).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() }.orEmpty()
    fun read(s: String) = s.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
    var typed by rememberSaveable { mutableStateOf(text(metres)) }
    // Cleared from outside: the field follows.
    if (metres == null && read(typed) != null || metres != null && typed.isEmpty()) typed = text(metres)
    val wrong = typed.isNotEmpty() && read(typed) == null
    OutlinedTextField(
        typed, { s -> typed = s.take(8); onPick(read(typed)?.let { it * unit }) }, modifier, singleLine = true, label = { Text(label) }, suffix = { Text(unitName) }, isError = wrong,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

/** Where trips began or ended, the most frequent first. */
@Composable
private fun PlaceSheet(place: String?, facts: List<DriveFacts>, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val all = remember(facts) { facts.flatMap { listOfNotNull(it.from, it.to).distinct() }.groupingBy { it }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })) }
    var find by rememberSaveable { mutableStateOf("") }
    ChoiceSheet(stringResource(R.string.analyse_place), stringResource(R.string.analyse_place_text), onDismiss) {
        if (all.size > 8) OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), singleLine = true, placeholder = { Text(stringResource(R.string.analyse_find_place)) }, leadingIcon = { Icon(HejjeIcons.Search, null) })
        @Composable
        fun row(name: String, count: Int?, on: Boolean, pick: () -> Unit) = Row(Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton, onClick = pick).heightIn(min = 48.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (count != null) Text(count.toString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (on) Icon(HejjeIcons.Check, null, Modifier.padding(start = 12.dp), tint = LocalPalette.current.accentText)
        }
        if (find.isBlank()) row(stringResource(R.string.analyse_any_place), null, place == null) { onPick(null) }
        all.filter { it.key.contains(find.trim(), ignoreCase = true) }.take(60).forEach { (name, n) -> row(name, n, name == place) { onPick(name) } }
    }
}

/** Asks for a name; [over]: one is open already, to be replaced or left as it is. */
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
