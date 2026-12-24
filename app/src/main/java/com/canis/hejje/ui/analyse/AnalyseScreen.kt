package com.canis.hejje.ui.analyse

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.domain.Analyse
import com.canis.hejje.domain.AnalyseCsv
import com.canis.hejje.domain.AnalyseGroup
import com.canis.hejje.domain.AnalyseResult
import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Only
import com.canis.hejje.domain.PeriodKind
import com.canis.hejje.domain.SavedView
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.TimePick
import com.canis.hejje.domain.Way
import com.canis.hejje.ui.components.CardShape
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.trips.TripCard
import java.time.LocalDate

private enum class Ask { SHOW, TIME, SPLIT, ONLY, SAVE, CSV }

/**
 * Pick what to see of which trips, and how to split it: every figure from the same few choices. Four lines
 * say what is shown and change it; below are the charts, or the same figures as a table.
 */
@Composable
fun AnalyseScreen(vm: AnalyseViewModel, onBack: () -> Unit, onTrip: (Long) -> Unit, onSpot: () -> Unit, onSaved: () -> Unit, onQuery: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val opened by vm.opened.collectAsStateWithLifecycle()
    val settings by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    val t = rememberAnalyseText(settings.miles)
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    var ask by rememberSaveable { mutableStateOf<Ask?>(null) }
    var picked by rememberSaveable(view) { mutableStateOf<Int?>(null) }
    var menu by remember { mutableStateOf(false) }
    // The trips behind a group (its place in the result), or all of them (-1).
    var listed by rememberSaveable { mutableStateOf<Int?>(null) }
    val result = state.result
    val current = result?.takeIf { it.view.copy(table = view.table) == view }
    val pick = picked?.takeIf { it < (current?.groups?.size ?: 0) }
    BackHandler(pick != null) { picked = null }
    LifecycleResumeEffect(vm) { vm.resumed(); onPauseOrDispose {} }

    // The file is written once a place for it is chosen; the app may have been closed meanwhile.
    var csv by rememberSaveable { mutableStateOf("") }
    val done = stringResource(R.string.analyse_csv_saved)
    val failed = stringResource(R.string.analyse_csv_failed)
    var target by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> target = uri }
    LaunchedEffect(target, current, state.failed) {
        val uri = target
        val r = current
        if (uri != null && state.failed) { target = null; undo.show(failed) }
        else if (uri != null && r != null) {
            target = null
            val rows = csv == CSV_TRIPS
            vm.write(uri, { if (rows) AnalyseCsv.trips(r, settings.miles, t::vehicle) else AnalyseCsv.table(r, settings.miles, { g -> t.group(r.view.split, g, state.today) }) }) { ok -> undo.show(if (ok) done else failed) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        HejjeTopBar(stringResource(R.string.analyse_title), onBack) {
            IconButton(onClick = onSaved) { Icon(HejjeIcons.Bookmark, stringResource(R.string.analyse_saved)) }
            IconButton(onClick = { ask = Ask.CSV }, enabled = current != null && current.trips.isNotEmpty()) { Icon(HejjeIcons.Download, stringResource(R.string.analyse_csv)) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(HejjeIcons.More, stringResource(R.string.action_more)) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.analyse_as_query)) }, onClick = { menu = false; vm.asQuery(); onQuery() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.analyse_query)) }, onClick = { menu = false; onQuery() })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(stringResource(R.string.analyse_start_over)) }, onClick = { menu = false; haptics.tick(); vm.openReady(AnalyseView()) })
                }
            }
        }
        if (state.loading) return@Column Reading(state.done, state.of)
        if (state.failed) return@Column EmptyState(stringResource(R.string.analyse_failed)) { TextButton(onClick = vm::retry) { Text(stringResource(R.string.analyse_retry)) } }
        if (state.facts.isEmpty()) return@Column EmptyState(stringResource(R.string.insights_empty))
        Box(Modifier.fillMaxSize()) {
            val across = key(view.split) { rememberScrollState() }
            val tableScroll = rememberScrollState()
            val names = remember(result, t) { result?.groups?.map { t.group(result.view.split, it, state.today) }.orEmpty() }
            val notes = result?.let { notes(it, state.unread) }
            val table = if (result != null && view.table && result.view.split != Split.NONE) tableOf(result, names, t) else null
            val widths = table?.let { columnWidths(it.columns, MaterialTheme.typography.bodyMedium, 220.dp) }
            LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(bottom = if (pick != null) 128.dp else 48.dp)) {
                item(key = "choices") {
                    HejjeCard(Modifier.padding(horizontal = ScreenPadding).fillMaxWidth(), padding = PaddingValues(0.dp)) {
                        Choice(stringResource(R.string.analyse_show), t.show(view.show)) { ask = Ask.SHOW }
                        Choice(stringResource(R.string.analyse_when), t.time(view.time, state.today)) { ask = Ask.TIME }
                        Choice(stringResource(R.string.analyse_split), t.split(view.split)) { ask = Ask.SPLIT }
                        Choice(stringResource(R.string.analyse_only), t.only(view.only), last = true) { ask = Ask.ONLY }
                    }
                }
                if (result == null) return@LazyColumn
                item(key = "head") {
                    val open = saved.firstOrNull { it.uuid == opened && it.kind == SavedView.VIEW }
                    val changed = open != null && SavedView.decode(open.body) != view
                    Column(Modifier.padding(horizontal = ScreenPadding).padding(top = 20.dp, bottom = 12.dp)) {
                        if (open != null) Text(
                            if (changed) stringResource(R.string.analyse_changed, open.name) else open.name, Modifier.padding(bottom = 4.dp),
                            style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        // Large text on a small phone: the buttons go under the count.
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                            val n = result.trips.size
                            Row(
                                Modifier.clickable(n > 0, stringResource(R.string.analyse_see_trips), Role.Button) { haptics.tick(); listed = -1 }.heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(pluralStringResource(R.plurals.trip_count, n, n), maxLines = 1, style = if (open != null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium)
                                if (n > 0) Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val split = result.view.split != Split.NONE
                            // On its own, its text ends on the page's edge.
                            Row(Modifier.offset(x = if (split) 0.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (open == null || changed) TextButton(onClick = { ask = Ask.SAVE }) { Text(stringResource(R.string.action_save), color = LocalPalette.current.accentText) }
                            if (split) Segments(listOf(stringResource(R.string.analyse_chart), stringResource(R.string.analyse_table)), if (view.table) 1 else 0) { i ->
                                haptics.tick(); vm.change { it.copy(table = i == 1) }
                            }
                            }
                        }
                        if (result.view.only.spot != null) Text(stringResource(R.string.analyse_spot_note), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                when {
                    result.trips.isEmpty() -> item(key = "none") {
                        HejjeCard(Modifier.padding(horizontal = ScreenPadding).fillMaxWidth()) {
                            Text(stringResource(R.string.analyse_none), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(if (result.view.only.spot != null) R.string.analyse_none_spot else R.string.analyse_none_text), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val any = TimePick.of(PeriodKind.ALL, 0)
                            if (view.time != any) TextButton(onClick = { haptics.tick(); vm.change { it.copy(time = any) } }, Modifier.offset(x = (-12).dp)) { Text(stringResource(R.string.analyse_show_all_time)) }
                            if (view.only != Only()) TextButton(onClick = { haptics.tick(); vm.change { it.copy(only = Only()) } }, Modifier.offset(x = (-12).dp)) { Text(stringResource(R.string.analyse_clear_only)) }
                        }
                    }
                    result.view.split == Split.NONE -> item(key = "numbers") {
                        HejjeCard(Modifier.padding(horizontal = ScreenPadding).fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                            Numbers(result.view.show.mapIndexed { i, p ->
                                val best = result.all[i].trip?.let { id -> result.trips.firstOrNull { it.id == id } }
                                Triple(t.pick(p), t.value(p, result.all[i]), best?.let { t.trip(it, state.today) } ?: note(result, i, names, t))
                            }) { i -> result.all[i].trip?.let { id -> { onTrip(id) } } }
                        }
                    }
                    table != null && widths != null -> {
                        item(key = "table-head") {
                            TableRow(table.columns.map { it[0] }, widths, table.right, tableScroll, MaterialTheme.typography.labelLarge, MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(names.size, key = { "row-$it" }) { i ->
                            TableRow(table.columns.map { it[i + 1] }, widths, table.right, tableScroll, MaterialTheme.typography.bodyMedium, dim = table.dim[i], onClick = { haptics.tick(); listed = i }.takeIf { result.groups[i].trips.isNotEmpty() })
                        }
                        // A tag's trips may be under other tags too: rows are not always parts of one whole.
                        item(key = "table-all") { TableRow(table.columns.map { it.last() }, widths, table.right, tableScroll, MaterialTheme.typography.titleSmall) }
                    }
                    else -> item(key = "charts") {
                        HejjeCard(Modifier.padding(horizontal = ScreenPadding).fillMaxWidth(), padding = PaddingValues(16.dp)) {
                            val series = remember(result, t) { series(result, names, t) }
                            val touch = { i: Int? -> haptics.tick(); picked = i }
                            if (result.view.split.inOrder) {
                                val labels = remember(result, t) { result.groups.mapIndexed { i, g -> t.short(result.view.split, g, result.groups.getOrNull(i - 1)) } }
                                ColumnCharts(series, labels, names, if (result.view.split == Split.HOUR || result.view.split == Split.DAY) 13 else 32, across, pick, touch)
                            } else BarCharts(series, names, result.groups.map { pluralStringResource(R.plurals.trip_count, it.trips.size, it.trips.size) }, pick, touch)
                        }
                    }
                }
                val lines = notes.orEmpty()
                if (lines.isNotEmpty()) item(key = "notes") {
                    Column(Modifier.padding(horizontal = ScreenPadding).padding(top = 16.dp)) {
                        lines.forEach { Text(it, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(pick != null && !view.table, Modifier.align(Alignment.BottomCenter), enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
                // Keeps its last words while it goes away.
                var last by remember { mutableStateOf(pick ?: 0) }
                if (pick != null) last = pick
                val g = current?.groups?.getOrNull(last)
                if (g != null) PickedBar(
                    names.getOrElse(last) { "" }, pluralStringResource(R.plurals.trip_count, g.trips.size, g.trips.size),
                    onBefore = { haptics.tick(); picked = last - 1 }.takeIf { last > 0 }, onNext = { haptics.tick(); picked = last + 1 }.takeIf { last < names.size - 1 },
                    onTrips = { if (g.trips.size == 1) onTrip(g.trips[0].id) else listed = last }.takeIf { g.trips.isNotEmpty() },
                )
            }
        }
    }

    val close = { ask = null }
    when (ask) {
        Ask.SHOW -> ShowSheet(view, state.facts, t, close) { p -> haptics.tick(); vm.change { it.copy(show = p) } }
        Ask.TIME -> TimeSheet(view.time, state.facts.minOfOrNull { it.start.toLocalDate() }, state.today, t, close) { p -> haptics.tick(); vm.change { it.copy(time = p) } }
        Ask.SPLIT -> SplitSheet(view.split, t, close) { x -> haptics.tick(); vm.change { it.copy(split = x) }; close() }
        Ask.ONLY -> OnlySheet(view.only, state.facts, t, close, onSpot = { close(); onSpot() }) { o -> haptics.tick(); vm.change { it.copy(only = o) } }
        Ask.SAVE -> {
            val open = saved.firstOrNull { it.uuid == opened }
            NameSheet(stringResource(R.string.analyse_save_title), open?.name.orEmpty(), open != null, close) { name, asNew -> haptics.confirm(); vm.save(name, query = false, asNew = asNew); close() }
        }
        Ask.CSV -> if (current != null) CsvSheet(current, close) { rows ->
            close(); csv = if (rows) CSV_TRIPS else CSV_TABLE
            file.launch("hejje-${if (rows) "trips" else "analyse"}-${LocalDate.now()}.csv")
        }
        null -> {}
    }
    listed?.let { i ->
        val g = if (i < 0) result?.trips else result?.groups?.getOrNull(i)?.trips
        if (g == null) listed = null
        else TripsSheet(if (i < 0) null else result?.groups?.get(i)?.let { t.group(view.split, it, state.today) }, g, state, t, { listed = null }) { id -> listed = null; onTrip(id) }
    }
}

private const val CSV_TRIPS = "trips"
private const val CSV_TABLE = "table"

/** The first visit unpacks every trip once. */
@Composable
private fun Reading(done: Int, of: Int) {
    Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(top = 24.dp)) {
        Text(stringResource(R.string.analyse_reading), style = MaterialTheme.typography.titleMedium)
        Text(
            if (of > 0) stringResource(R.string.analyse_reading_of, done, of) else stringResource(R.string.analyse_reading_text), Modifier.padding(top = 4.dp, bottom = 16.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (of > 0) LinearProgressIndicator({ done.toFloat() / of }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun Choice(label: String, value: String, last: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!last) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

/** Two or three ways to look at the same thing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Segments(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow {
        labels.forEachIndexed { i, l ->
            SegmentedButton(
                selected = i == selected, onClick = { onPick(i) }, shape = SegmentedButtonDefaults.itemShape(i, labels.size), icon = {},
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                colors = SegmentedButtonDefaults.colors(activeContainerColor = MaterialTheme.colorScheme.primaryContainer, activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer),
            ) { Text(l, maxLines = 1, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

/** The column touched: its name and trips, and the ones beside it for fingers wider than a column. */
@Composable
private fun PickedBar(name: String, count: String, onBefore: (() -> Unit)?, onNext: (() -> Unit)?, onTrips: (() -> Unit)?) {
    Surface(
        Modifier.navigationBarsPadding().padding(horizontal = ScreenPadding, vertical = 16.dp).fillMaxWidth(), shape = CardShape, color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 6.dp,
    ) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onBefore?.invoke() }, enabled = onBefore != null) { Icon(HejjeIcons.ChevronRight, stringResource(R.string.analyse_previous), Modifier.graphicsLayer { rotationZ = 180f }) }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(count, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onTrips != null) TextButton(onClick = onTrips, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(R.string.analyse_see), color = LocalPalette.current.accentText) }
            IconButton(onClick = { onNext?.invoke() }, enabled = onNext != null) { Icon(HejjeIcons.ChevronRight, stringResource(R.string.analyse_next)) }
        }
    }
}

/** What stands out, and for how many trips it is known at all. */
private fun note(r: AnalyseResult, i: Int, names: List<String>, t: AnalyseText): String {
    val p = r.view.show[i]
    val c = r.all[i]
    val best = Analyse.standsOut(r, i) { t.value(p, it) }?.let { names[r.groups.indexOf(it)] }
    return listOfNotNull(
        best?.let { t.standsOut(p.way, it) },
        if (p.measure == Measure.TRIPS || c.known == r.trips.size || c.mixed) null else if (c.known == 0) t.unknown() else t.known(c.known, r.trips.size),
    ).joinToString("  ·  ")
}

private fun series(r: AnalyseResult, names: List<String>, t: AnalyseText): List<Series> = r.view.show.mapIndexed { i, p ->
    Series(t.pick(p), t.value(p, r.all[i]), note(r, i, names, t), r.groups.map { it.cells[i].value }, r.groups.map { t.value(p, it.cells[i]) }, r.groups.map { it.cells[i].few }, p.measure.offZero)
}

/** By column: its title, a cell for each group, and the one of everything together. */
private class TableText(val columns: List<List<String>>, val right: List<Boolean>, val dim: List<List<Boolean>>)

@Composable
private fun tableOf(r: AnalyseResult, names: List<String>, t: AnalyseText): TableText {
    val all = stringResource(R.string.analyse_everything)
    val trips = stringResource(R.string.insights_trips)
    return remember(r, names, t) {
        val picks = r.view.show.withIndex().filter { it.value.measure != Measure.TRIPS }
        TableText(
            listOf(listOf(t.split(r.view.split)) + names + all, listOf(trips) + r.groups.map { t.whole(it.trips.size.toDouble()) } + t.whole(r.trips.size.toDouble())) +
                picks.map { (i, p) -> listOf(t.pick(p)) + r.groups.map { t.value(p, it.cells[i]) } + t.value(p, r.all[i]) },
            listOf(false) + List(picks.size + 1) { true },
            r.groups.map { g -> listOf(false, false) + picks.map { g.cells[it.index].few } },
        )
    }
}

/** What to know about the figures shown; only what applies. */
@Composable
private fun notes(r: AnalyseResult, unread: Int): List<String> = buildList {
    val show = r.view.show
    if (unread > 0) add(pluralStringResource(R.plurals.analyse_note_unread, unread, unread))
    if (r.trips.isEmpty()) return@buildList
    if (r.groups.any { g -> g.trips.isNotEmpty() && g.cells.any { it.few && it.value != null } } || r.all.any { it.few && it.value != null }) add(stringResource(R.string.analyse_note_few, Analyse.FEW))
    if (show.any { it.measure.fuel }) add(stringResource(R.string.analyse_note_fuel))
    if (show.any { it.measure == Measure.ECONOMY && it.way != Way.AVERAGE }) add(stringResource(R.string.analyse_note_economy))
    val share = r.obdShare
    if (show.any { it.measure.group == Measure.Group.ENGINE } && share != null && share < 0.95) add(stringResource(R.string.analyse_note_obd, (share * 100).toInt()))
    if (r.view.split == Split.TAG && r.trips.any { it.tags.size > 1 }) add(stringResource(R.string.analyse_note_tags))
    if (r.view.split == Split.HOUR || r.view.split == Split.DAY || r.view.split == Split.WEEKDAY) add(stringResource(R.string.analyse_note_start))
}

/** The trips behind a figure, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripsSheet(title: String?, trips: List<DriveFacts>, state: AnalyseState, t: AnalyseText, onDismiss: () -> Unit, onTrip: (Long) -> Unit) {
    val at = remember(state.facts) { state.facts.associate { it.id to it.start.toLocalDate() } }
    val list = remember(trips, state.trips) { trips.sortedByDescending { it.start }.mapNotNull { state.trips[it.id] } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        LazyColumn(contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp)) {
            item {
                val n = pluralStringResource(R.plurals.trip_count, list.size, list.size)
                Text(title ?: n, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (title != null) Text(n, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.result?.view?.only?.spot != null) Text(stringResource(R.string.analyse_whole_trips), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.padding(top = 8.dp))
            }
            items(list, key = { it.trip.id }) { item ->
                Column {
                    at[item.trip.id]?.let { Text(t.day(it, state.today), Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    TripCard(item, t.f) { onTrip(item.trip.id) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CsvSheet(r: AnalyseResult, onDismiss: () -> Unit, onPick: (trips: Boolean) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(bottom = 24.dp)) {
            SheetTitle(stringResource(R.string.analyse_csv), stringResource(R.string.analyse_csv_text))
            val n = r.groups.size.coerceAtLeast(1)
            SheetRow(stringResource(R.string.analyse_csv_table), pluralStringResource(R.plurals.row_count, n, n)) { onPick(false) }
            SheetRow(stringResource(R.string.analyse_csv_trips), pluralStringResource(R.plurals.row_count, r.trips.size, r.trips.size)) { onPick(true) }
        }
    }
}
