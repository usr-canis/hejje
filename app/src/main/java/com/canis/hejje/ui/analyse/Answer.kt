package com.canis.hejje.ui.analyse

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.QueryError
import com.canis.hejje.domain.Csv
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.QueryText
import com.canis.hejje.domain.SqlText
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The ways an answer can be looked at. The answer decides which of them say something. */
enum class Look { NUMBERS, TRIPS, CHART, MAP, TABLE, RAW }

/** An answer written out, with the trips behind its rows. */
class Answer(val done: QueryState.Done, val text: QueryText, val cells: List<List<String>>, val raw: List<String>, private val links: RowTrips?, private val all: AnalyseState) {
    val rows: List<List<Any?>> = done.result.rows

    /** The trips row [i] is about or was made from. */
    fun tripsOf(i: Int): List<Long> {
        val id = text.id
        val ids = if (id != null) listOfNotNull(rows.getOrNull(i)?.get(id.index) as? Long) else links?.ids?.getOrNull(i).orEmpty()
        return ids.filter { it in all.trips }
    }

    fun trip(i: Int) = text.id?.let { all.trips[rows[i][it.index] as? Long] }

    val looks: List<Look> = buildList {
        if (rows.isEmpty()) return@buildList
        // Rows with a position are about the place, also when each is another trip.
        if (text.map) add(Look.MAP)
        // One row for each trip: they can be shown as in the trip list.
        if (text.id != null && rows.all { it[text.id.index] in all.trips } && rows.distinctBy { it[text.id.index] }.size == rows.size) add(Look.TRIPS)
        else if (rows.size == 1 && text.columns.size <= 8 && !text.map) add(Look.NUMBERS)
        if (text.chart) add(Look.CHART)
        add(Look.TABLE); add(Look.RAW)
    }

    /** The first figure of a chart where it is highest: its name, the figure, the row. Null for a tie or without a chart. */
    fun highest(): Triple<String, String, String>? {
        val c = text.figures.firstOrNull()?.takeIf { text.chart } ?: return null
        val top = rows.filter { it[c.index] != null }.maxByOrNull { (it[c.index] as Number).toDouble() } ?: return null
        val shown = c.text(top[c.index])
        return if (rows.count { it[c.index] != null && c.text(it[c.index]) == shown } == 1) Triple(c.title, shown, text.named(top)) else null
    }

    /** What was asked for and a trip's card does not say. */
    fun beside(i: Int): String = text.columns.filter { c -> c.number && c != text.id && c.plain !in ON_CARD && rows[i][c.index] != null }.take(3).joinToString("  ·  ") { c -> c.title + " " + c.text(rows[i][c.index]) }
}

/** Thousands of rows take a moment to write out: not while the page is drawn. Null until then. */
@Composable
fun rememberAnswer(done: QueryState.Done?, links: RowTrips?, all: AnalyseState, f: Formatter): Answer? {
    val unit = remember(all.facts) { all.facts.mapNotNull { it.fuelUnit }.distinct().let { if (it.size > 1) null else it.firstOrNull() ?: "L" } }
    val made by produceState<Made?>(null, done, unit, f) { value = done?.let { d -> withContext(Dispatchers.Default) { made(d, unit, f::duration) } } }
    return remember(made, done, links, all.trips) { made?.takeIf { it.of === done }?.let { Answer(it.of, it.text, it.cells, it.raw, links?.takeIf { l -> l.of === done }, all) } }
}

private class Made(val of: QueryState.Done, val text: QueryText, val cells: List<List<String>>, val raw: List<String>)

private fun made(d: QueryState.Done, unit: String?, duration: (Long) -> String): Made {
    val text = QueryText(d.result.columns, d.result.rows, duration, unit)
    return Made(d, text, text.columns.map { c -> listOf(c.name + "  ↓") + d.result.rows.map { c.text(it[c.index]) } }, QueryText.raw(d.result.columns, d.result.rows))
}

/** Asks for a place and writes an answer there. */
@Composable
fun rememberCsv(vm: AnalyseViewModel): (Long) -> Unit {
    val answers by vm.answers.collectAsStateWithLifecycle()
    val undo = LocalUndo.current
    val written = stringResource(R.string.analyse_csv_saved)
    val failed = stringResource(R.string.analyse_csv_failed)
    var id by rememberSaveable { mutableStateOf(-1L) }
    var target by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { target = it }
    val state = answers[id]
    LaunchedEffect(target, state) {
        val uri = target ?: return@LaunchedEffect
        when (state) {
            // The phone closed the app meanwhile, and the chat with it.
            null -> if (vm.asked.value.none { it.id == id }) { target = null; undo.show(failed) } else vm.load(id)
            QueryState.Running -> {}
            is QueryState.Done -> { target = null; vm.write(uri, { Csv.text(state.result.columns, state.result.rows.asSequence()) }) { ok -> undo.show(if (ok) written else failed) } }
            else -> { target = null; undo.show(failed) }
        }
    }
    return { i -> id = i; file.launch("hejje-ask-engine-${LocalDate.now()}.csv") }
}

@Composable
fun rememberCopy(): (text: String, say: String?) -> Unit {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    val copied = stringResource(R.string.query_copied)
    return { s, say -> haptics.confirm(); scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("SQL", s))) }; undo.show(say ?: copied) }
}

/** What can be taken out of the app: the answer as a file, the query as text. */
@Composable
fun ExportMenu(sql: String, rows: Boolean, onCsv: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val copy = rememberCopy()
    val context = LocalContext.current
    Box {
        IconButton(onClick = { open = true }) { Icon(HejjeIcons.Share, stringResource(R.string.query_export)) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.analyse_csv)) }, enabled = rows, onClick = { open = false; onCsv() })
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.query_copy_sql)) }, onClick = { open = false; copy(sql, null) })
            DropdownMenuItem(text = { Text(stringResource(R.string.query_share_sql)) }, onClick = {
                open = false
                runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, sql), null)) }
            })
        }
    }
}

/** The figures of an answer as charts; a row that is touched says what it is and leads to its trips. */
@Composable
fun AnswerChart(a: Answer, onFollow: (Int) -> Unit) {
    val haptics = rememberHaptics()
    val label = a.text.label ?: return
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    val pick = picked?.takeIf { it in a.rows.indices }
    val names = remember(a.text) { a.rows.map(a.text::named) }
    val highest = stringResource(R.string.analyse_highest_is)
    val tie = stringResource(R.string.analyse_highest)
    val series = remember(a.text) { series(a.text, a.rows, names, highest, tie) }
    val touch = { i: Int? -> haptics.tick(); picked = i }
    if (a.text.inOrder) ColumnCharts(series, remember(a.text) { a.rows.map { a.text.short(it[label.index]) } }, names, a.text.axis, 24, rememberScrollState(), pick, touch)
    else BarCharts(series, names, a.text.axis, pick, touch)
    if (pick != null) {
        HorizontalDivider(Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        val n = a.tripsOf(pick).size
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { touch(pick - 1) }, enabled = pick > 0) { Icon(HejjeIcons.ChevronRight, stringResource(R.string.analyse_previous), Modifier.graphicsLayer { rotationZ = 180f }) }
            Column(Modifier.weight(1f)) {
                Text(names[pick], style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (n > 0) Text(pluralStringResource(R.plurals.trip_count, n, n), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (n > 0) TextButton(onClick = { onFollow(pick) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(if (n == 1) R.string.query_open else R.string.analyse_see), color = LocalPalette.current.accentText) }
            IconButton(onClick = { touch(pick + 1) }, enabled = pick < a.rows.size - 1) { Icon(HejjeIcons.ChevronRight, stringResource(R.string.analyse_next)) }
        }
    }
}

/** One row: its figures side by side. */
@Composable
fun AnswerNumbers(a: Answer, onFollow: (Int) -> Unit) {
    Numbers(a.text.columns.map { Triple(it.title, it.text(a.rows[0][it.index]), "") }) { null }
    val n = a.tripsOf(0).size
    if (n > 0) TextButton(onClick = { onFollow(0) }, contentPadding = PaddingValues(0.dp)) {
        Text(if (n == 1) stringResource(R.string.query_open) else stringResource(R.string.query_see, n), color = LocalPalette.current.accentText)
    }
}

/** The first few rows of an answer inside the chat: enough to see what it is. All of them have a page of their own. */
@Composable
fun FirstRows(a: Answer, look: Look, f: Formatter, onFollow: (Int) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (look) {
        Look.TRIPS -> Column {
            val places = LocalPlaces.current
            for (i in 0 until minOf(TRIPS, a.rows.size)) {
                val t = a.trip(i)?.trip ?: continue
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().clickable { onFollow(i) }.heightIn(min = 64.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(com.canis.hejje.ui.trips.tripTitle(t, f, places), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val day = f.dayLabel(java.time.Instant.ofEpochMilli(t.startTime).atZone(java.time.ZoneId.systemDefault()).toLocalDate(), LocalDate.now())
                        Text(day + "  ·  " + f.distance(t.distanceM), style = MaterialTheme.typography.bodyMedium, color = muted)
                        a.beside(i).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                    Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp), tint = muted)
                }
            }
        }
        Look.TABLE -> Column {
            val scroll = rememberScrollState()
            val style = MaterialTheme.typography.bodyMedium
            val widths = columnWidths(remember(a.cells) { a.cells.map { it.take(ROWS + 1) } }, style, 160.dp)
            val right = a.text.columns.map { it.number }
            HeadRow(a.text.columns.map { it.name }, widths, right, scroll, null)
            for (i in 0 until minOf(ROWS, a.rows.size)) TableRow(a.text.columns.map { it.text(a.rows[i][it.index]) }, widths, right, scroll, style, onClick = { onFollow(i) }.takeIf { a.tripsOf(i).isNotEmpty() })
        }
        Look.RAW -> Text(
            remember(a.raw) { a.raw.take(ROWS + 2).joinToString("\n") { if (it.length > LINE) it.take(LINE - 1) + "…" else it } },
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), softWrap = false,
        )
        else -> {}
    }
}

/** How many rows the chat shows of [look]; the others need the page. */
fun shownInChat(look: Look?): Int = when (look) { Look.TRIPS -> TRIPS; Look.TABLE, Look.RAW -> ROWS; else -> Int.MAX_VALUE }
private const val TRIPS = 3
private const val ROWS = 6

/** One answer with all its rows. */
@Composable
fun AnswerScreen(vm: AnalyseViewModel, start: Look?, onBack: () -> Unit, onTrip: (Long) -> Unit, onMap: () -> Unit) {
    val id by vm.shown.collectAsStateWithLifecycle()
    val asked by vm.asked.collectAsStateWithLifecycle()
    val answers by vm.answers.collectAsStateWithLifecycle()
    val linked by vm.links.collectAsStateWithLifecycle()
    val all by vm.state.collectAsStateWithLifecycle()
    val pins by vm.pinned.collectAsStateWithLifecycle()
    val settings by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    val f = rememberFormatter(settings.miles)
    val haptics = rememberHaptics()
    val csv = rememberCsv(vm)
    val copy = rememberCopy()
    val resources = LocalResources.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val question = asked.firstOrNull { it.id == id }
    val state = answers[id]
    LaunchedEffect(id, state == null) { vm.load(id) }
    // Its question is gone, or it could not be answered again: the chat says why.
    LaunchedEffect(state, asked) { if (state is QueryState.Failed || state is QueryState.Stopped || question == null) onBack() }
    val a = rememberAnswer(state as? QueryState.Done, linked[id], all, f)
    var look by rememberSaveable { mutableStateOf(start) }
    var sort by rememberSaveable { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var listed by rememberSaveable { mutableStateOf<Int?>(null) }
    fun follow(i: Int) { val l = a?.tripsOf(i).orEmpty(); haptics.tick(); if (l.size == 1) onTrip(l[0]) else if (l.isNotEmpty()) listed = i }

    Column(Modifier.fillMaxSize()) {
        HejjeTopBar(question?.let { q -> vm.pinOf(q, pins)?.e?.name } ?: stringResource(R.string.query_answer), onBack) {
            if (question != null) ExportMenu(question.sql, a?.rows?.isNotEmpty() == true) { csv(id) }
        }
        if (a == null) { Thinking(all, Modifier.padding(ScreenPadding)); return@Column }
        val scroll = rememberScrollState()
        val across = rememberScrollState()
        val order = remember(a.rows, sort) {
            val l = a.rows.indices.toList()
            sort?.takeIf { it.first < a.text.columns.size }?.let { (c, down) -> l.sortedWith { x, y -> compareCells(a.rows[x][c], a.rows[y][c]) }.let { s -> if (down) s.filter { a.rows[it][c] != null }.asReversed() + s.filter { a.rows[it][c] == null } else s } } ?: l
        }
        val shown = look?.takeIf { it in a.looks } ?: a.looks.firstOrNull()
        val widths = if (shown == Look.TABLE) columnWidths(a.cells, MaterialTheme.typography.bodyMedium, 220.dp) else null
        val wide = remember(a.raw) { a.raw.maxOfOrNull { it.length }?.coerceAtMost(LINE) ?: 0 }
        val card = Modifier.padding(horizontal = ScreenPadding).fillMaxWidth()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
            item(key = "head") {
                Column(Modifier.padding(horizontal = ScreenPadding).padding(bottom = 12.dp)) {
                    Text(rowCount(a.done), style = MaterialTheme.typography.titleMedium)
                    if (a.looks.size > 1) Box(Modifier.padding(top = 8.dp)) { Segments(a.looks.map { stringResource(nameOf(it)) }, a.looks.indexOf(shown)) { i -> haptics.tick(); look = a.looks[i] } }
                }
            }
            when (shown) {
                Look.NUMBERS -> item(key = "numbers") { HejjeCard(card, padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) { AnswerNumbers(a, ::follow) } }
                Look.CHART -> item(key = "chart") { HejjeCard(card, padding = PaddingValues(16.dp)) { AnswerChart(a, ::follow) } }
                Look.MAP -> item(key = "map") { HejjeCard(card, onClick = { haptics.tick(); onMap() }, padding = PaddingValues(0.dp)) { PointsPreview(a.text, a.rows) } }
                Look.TRIPS -> items(a.rows.size, key = { "trip-$it" }) { i -> a.trip(i)?.let { Box(Modifier.padding(horizontal = ScreenPadding)) { DatedTrip(it, f, onTrip, a.beside(i)) } } }
                Look.TABLE -> if (widths != null) {
                    val right = a.text.columns.map { it.number }
                    item(key = "table-head") { HeadRow(a.text.columns.map { c -> c.name + (sort?.takeIf { it.first == c.index }?.let { if (it.second) "  ↓" else "  ↑" } ?: "") }, widths, right, scroll) { i ->
                        haptics.tick()
                        sort = when (sort) { i to false -> i to true; i to true -> null; else -> i to false }
                    } }
                    items(order.size, key = { "row-$it" }) { n ->
                        val i = order[n]
                        TableRow(a.text.columns.map { it.text(a.rows[i][it.index]) }, widths, right, scroll, MaterialTheme.typography.bodyMedium, onClick = { follow(i) }.takeIf { a.tripsOf(i).isNotEmpty() })
                    }
                    if (a.rows.indices.any { a.tripsOf(it).isNotEmpty() }) item(key = "table-note") {
                        Text(stringResource(R.string.query_open_trip), Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
                Look.RAW -> {
                    item(key = "raw-head") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.query_raw_about), Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                            TextButton(onClick = {
                                // The clipboard takes only so much; the file takes all of it.
                                var n = 0
                                var size = 0
                                while (n < a.raw.size && size + a.raw[n].length < CLIP) size += a.raw[n++].length + 1
                                copy(a.raw.take(n).joinToString("\n"), if (n == a.raw.size) null else resources.getString(R.string.query_copied_part, n - 2))
                            }) { Text(stringResource(R.string.query_copy), color = LocalPalette.current.accentText) }
                        }
                    }
                    items(a.raw, contentType = { "raw" }) { line ->
                        SelectionContainer {
                            // All as wide as the widest, or they would not scroll together.
                            Text(
                                (if (line.length > LINE) line.take(LINE - 1) + "…" else line).padEnd(wide), Modifier.fillMaxWidth().horizontalScroll(across).padding(horizontal = ScreenPadding),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), maxLines = 1, softWrap = false,
                            )
                        }
                    }
                }
                null -> {}
            }
        }
    }
    if (a != null) RowTripsSheet(a, listed, all, f, { listed = null }, onTrip)
}

/** The trips behind row [row] of an answer. */
@Composable
fun RowTripsSheet(a: Answer, row: Int?, all: AnalyseState, f: Formatter, onDismiss: () -> Unit, onTrip: (Long) -> Unit) {
    if (row == null || row !in a.rows.indices) return
    val trips = remember(a, row) { a.tripsOf(row).mapNotNull { all.trips[it] }.sortedByDescending { it.trip.startTime } }
    TripsSheet(a.text.named(a.rows[row]), trips, f, onDismiss) { id -> onDismiss(); onTrip(id) }
}

@Composable
fun rowCount(d: QueryState.Done): String {
    val n = d.result.rows.size
    return if (d.result.more) stringResource(R.string.query_first_rows, n) else pluralStringResource(R.plurals.row_count, n, n)
}

private val ON_CARD = setOf("km", "day_no", "hour", "passenger", "vehicle_id", "lat", "lon")
private const val CLIP = 200_000
/** Longer lines are cut on the page; Copy and the file have all of them. */
private const val LINE = 2_000

fun nameOf(l: Look) = when (l) {
    Look.NUMBERS -> R.string.query_numbers
    Look.TRIPS -> R.string.insights_trips
    Look.CHART -> R.string.analyse_chart
    Look.MAP -> R.string.query_map
    Look.TABLE -> R.string.analyse_table
    Look.RAW -> R.string.query_raw
}

/** Up to six figures over the same rows; the one that stands out is named only when it is alone. */
private fun series(text: QueryText, rows: List<List<Any?>>, names: List<String>, highest: String, tie: String): List<Series> = text.figures.take(6).map { c ->
    val v = rows.map { (it[c.index] as Number?)?.toDouble() }
    val top = v.withIndex().filter { it.value != null }.maxByOrNull { it.value!! }
    val shown = top?.let { c.text(rows[it.index][c.index]) }.orEmpty()
    val alone = top != null && rows.count { it[c.index] != null && c.text(it[c.index]) == shown } == 1
    Series(
        c.title, shown, if (alone) String.format(highest, names[top!!.index]) else if (top != null) tie else "", v, rows.map { c.text(it[c.index]) }, List(v.size) { false },
        v.any { it != null && it < 0 } || c.plain.endsWith("_c") || c.plain.endsWith("volts"),
    )
}

/** Ways to look at the same thing. */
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

/** Nothing last, numbers before texts. */
private fun compareCells(a: Any?, b: Any?): Int = when {
    a == null || b == null -> if (a == b) 0 else if (a == null) 1 else -1
    a is Long && b is Long -> a.compareTo(b)
    a is Number && b is Number -> a.toDouble().compareTo(b.toDouble())
    a is Number -> -1
    b is Number -> 1
    else -> a.toString().compareTo(b.toString())
}

@Composable
internal fun HeadRow(names: List<String>, widths: List<Dp>, right: List<Boolean>, scroll: ScrollState, onSort: ((Int) -> Unit)?) {
    val style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace)
    @Composable
    fun cell(i: Int, modifier: Modifier) = Box(modifier.then(if (onSort == null) Modifier else Modifier.clickable(onClickLabel = stringResource(R.string.query_sort)) { onSort(i) }).heightIn(min = 48.dp), contentAlignment = if (right[i]) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(names[i], style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
    Column {
        Row(Modifier.fillMaxWidth().padding(start = ScreenPadding)) {
            cell(0, Modifier.size(widths[0], 48.dp))
            Box(Modifier.weight(1f).horizontalScroll(scroll), contentAlignment = Alignment.CenterEnd) {
                Row(Modifier.padding(end = ScreenPadding)) { for (i in 1 until names.size) cell(i, Modifier.padding(start = 20.dp).size(widths[i], 48.dp)) }
            }
        }
        HorizontalDivider(Modifier.padding(start = ScreenPadding), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
fun errorText(e: QueryError): String = when (e.kind) {
    QueryError.Kind.EMPTY -> stringResource(R.string.query_error_empty)
    QueryError.Kind.NOT_READING -> stringResource(R.string.query_error_reading)
    QueryError.Kind.MORE_THAN_ONE -> stringResource(R.string.query_error_two)
    QueryError.Kind.TOO_LONG -> stringResource(R.string.query_error_long, e.detail)
    QueryError.Kind.NO_SUCH_TABLE, QueryError.Kind.NO_SUCH_COLUMN -> {
        val table = e.kind == QueryError.Kind.NO_SUCH_TABLE
        val meant = SqlText.meant(e.detail, table)
        stringResource(if (table) R.string.query_error_table else R.string.query_error_column, e.detail) + " " + (meant?.let { stringResource(R.string.query_error_meant, it) } ?: stringResource(R.string.query_error_see))
    }
    QueryError.Kind.NEAR -> stringResource(R.string.query_error_near, e.detail)
    QueryError.Kind.CUT_SHORT -> stringResource(R.string.query_error_short)
    QueryError.Kind.OTHER -> e.detail.ifEmpty { stringResource(R.string.analyse_failed) }
}
