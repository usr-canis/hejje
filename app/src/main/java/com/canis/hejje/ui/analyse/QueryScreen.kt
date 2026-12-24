package com.canis.hejje.ui.analyse

import android.content.ClipData
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.QueryError
import com.canis.hejje.domain.Csv
import com.canis.hejje.domain.QueryText
import com.canis.hejje.domain.SavedView
import com.canis.hejje.domain.SqlText
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.theme.LocalPalette
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Queries to start from. Every one of them runs in the tests. */
internal val EXAMPLES = listOf(
    R.string.query_example_economy to "select month, sum(km) as km,\n  case when count(distinct fuel_unit) <= 1\n    then sum(obd_km) / sum(obd_fuel_l) end as kmpl\nfrom trips\nwhere passenger = 0\ngroup by month\norder by month",
    R.string.query_example_longest to "select id, started, from_place, to_place,\n  km, total_min\nfrom trips\norder by km desc\nlimit 10",
    R.string.query_example_hour to "select hour, count(*) as trips,\n  sum(km) / sum(moving_min) * 60 as avg_kmh\nfrom trips\nwhere passenger = 0\ngroup by hour\norder by hour",
    R.string.query_example_junction to "-- put your junction's position here, twice each\nselect vehicle,\n  sum(standing_sec) / 60 as standing_min,\n  sum(idle_fuel_ml) / 1000 as idle_fuel_l,\n  count(distinct trip_id) as trips\nfrom readings r\njoin trips t on t.id = r.trip_id\nwhere lat between 12.9716 - 0.002\n    and 12.9716 + 0.002\n  and lon between 77.5946 - 0.002\n    and 77.5946 + 0.002\ngroup by vehicle_id",
    R.string.query_example_stand to "select place, sum(minutes) as minutes,\n  count(*) as stops\nfrom stops\ngroup by place\norder by minutes desc\nlimit 10",
    R.string.query_example_brakes to "select trip_id, at, g, lat, lon\nfrom hard_events\nwhere kind = 'brake'\norder by g desc\nlimit 20",
    R.string.query_example_warm to "select cast(coolant_c / 10 as int) * 10 as coolant_from_c,\n  sum(rpm_moving * rpm_sec) / sum(rpm_sec) as avg_rpm,\n  sum(rpm_sec) / 60 as minutes\nfrom readings\nwhere coolant_c is not null and rpm_sec > 0\ngroup by 1\norder by 1",
)

private val WORDS = (
    "select from where group by order having limit offset with as on join left inner cross union all except intersect distinct and or not in is null like glob between exists case when then else end " +
        "asc desc cast values recursive explain using"
    ).split(' ').toSet()

/** SQL's own words stand out, comments step back. The text itself stays as typed. */
private class SqlColours(val word: Color, val text: Color, val comment: Color) : VisualTransformation {
    fun of(sql: String): AnnotatedString {
        val parts = SqlText.parts(sql)
        return AnnotatedString.Builder(sql).apply {
            var i = 0
            while (i < sql.length) {
                val p = parts[i]
                var j = i + 1
                if (p == SqlText.Part.CODE) {
                    if (sql[i].isLetter() || sql[i] == '_') {
                        while (j < sql.length && parts[j] == p && (sql[j].isLetterOrDigit() || sql[j] == '_')) j++
                        if (sql.substring(i, j).lowercase() in WORDS) addStyle(SpanStyle(color = word, fontWeight = FontWeight.Medium), i, j)
                    }
                } else {
                    while (j < sql.length && parts[j] == p) j++
                    if (p != SqlText.Part.NAME) addStyle(SpanStyle(color = if (p == SqlText.Part.TEXT) text else comment), i, j)
                }
                i = j
            }
        }.toAnnotatedString()
    }

    override fun filter(text: AnnotatedString) = TransformedText(of(text.text), OffsetMapping.Identity)
}

private enum class Look { NUMBERS, CHART, TABLE, RAW }

/** For what the choices of Analyse cannot say: a query in SQL on a read-only copy of the trips. */
@Composable
fun QueryScreen(vm: AnalyseViewModel, onBack: () -> Unit, onTrip: (Long) -> Unit) {
    val sql by vm.sql.collectAsStateWithLifecycle()
    val state by vm.query.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val opened by vm.openedQuery.collectAsStateWithLifecycle()
    val settings by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    val t = rememberAnalyseText(settings.miles)
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val palette = LocalPalette.current
    val mono = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(sql)) }
    // Set from elsewhere (an example, a saved query): the field follows.
    LaunchedEffect(sql) { if (sql != field.text) field = TextFieldValue(sql, TextRange(sql.length)) }
    var sheet by rememberSaveable { mutableStateOf("") }
    var look by rememberSaveable { mutableStateOf<Look?>(null) }
    val done = state as? QueryState.Done
    val all by vm.state.collectAsStateWithLifecycle()
    val unit = remember(all.facts) { all.facts.mapNotNull { it.fuelUnit }.distinct().let { if (it.size > 1) null else it.firstOrNull() ?: "L" } }
    // Thousands of rows take a moment to write out: not while the page is drawn.
    val made by produceState<Made?>(null, done, unit, t) { value = done?.let { d -> withContext(Dispatchers.Default) { made(d, unit, t.f::duration) } } }
    val ready = made?.takeIf { it.of === done }
    val text = ready?.text
    var picked by remember(done) { mutableStateOf<Int?>(null) }
    var sort by remember(done) { mutableStateOf<Pair<Int, Boolean>?>(null) }

    val written = stringResource(R.string.analyse_csv_saved)
    val failed = stringResource(R.string.analyse_csv_failed)
    // The app may be closed while a place for the file is chosen: the same query is then run again for it.
    var target by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    var asked by rememberSaveable { mutableStateOf("") }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> target = uri }
    LaunchedEffect(target, state) {
        val uri = target ?: return@LaunchedEffect
        if (state is QueryState.None && asked.isNotEmpty()) vm.run(asked, keep = false)
        else if (state is QueryState.Failed) { target = null; undo.show(failed) }
        else if (done != null) { target = null; vm.write(uri, { Csv.text(done.result.columns, done.result.rows.asSequence()) }) { ok -> undo.show(if (ok) written else failed) } }
    }
    fun run() { haptics.tick(); focus.clearFocus(); vm.run(field.text) }

    Column(Modifier.fillMaxSize().imePadding()) {
        HejjeTopBar(stringResource(R.string.analyse_query), onBack) {
            IconButton(onClick = { sheet = "save" }, enabled = field.text.isNotBlank()) { Icon(HejjeIcons.Bookmark, stringResource(R.string.query_save)) }
            IconButton(onClick = { asked = done?.sql.orEmpty(); file.launch("hejje-query-${LocalDate.now()}.csv") }, enabled = done != null && done.result.rows.isNotEmpty()) { Icon(HejjeIcons.Download, stringResource(R.string.analyse_csv)) }
        }
        val scroll = rememberScrollState()
        val across = rememberScrollState()
        val rows = remember(done, sort) {
            val r = done?.result?.rows.orEmpty()
            sort?.let { (i, down) -> r.sortedWith { a, b -> compareCells(a[i], b[i]) }.let { l -> if (down) l.filter { it[i] != null }.asReversed() + l.filter { it[i] == null } else l } } ?: r
        }
        val looks = buildList {
            if (done == null || text == null || done.result.rows.isEmpty()) return@buildList
            if (done.result.rows.size == 1 && text.columns.size <= 8) add(Look.NUMBERS) else if (text.chart) add(Look.CHART)
            add(Look.TABLE); add(Look.RAW)
        }
        val shown = look?.takeIf { it in looks } ?: looks.firstOrNull()
        val table = if (shown == Look.TABLE && text != null) ready!!.cells else null
        val widths = table?.let { columnWidths(it, MaterialTheme.typography.bodyMedium, 220.dp) }
        val raw = ready?.raw.orEmpty()
        val wide = remember(raw) { raw.maxOfOrNull { it.length }?.coerceAtMost(LINE) ?: 0 }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
            item(key = "editor") {
                HejjeCard(Modifier.padding(horizontal = ScreenPadding).fillMaxWidth(), padding = PaddingValues(16.dp)) {
                    val open = saved.firstOrNull { it.uuid == opened && it.kind == SavedView.QUERY }
                    if (open != null) Text(if (open.body == field.text) open.name else stringResource(R.string.analyse_changed, open.name), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleSmall)
                    val label = stringResource(R.string.query_field)
                    BasicTextField(
                        field, { field = it; if (it.text != sql) vm.type(it.text) }, Modifier.fillMaxWidth().heightIn(min = 120.dp).semantics { contentDescription = label },
                        textStyle = mono.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(palette.accent),
                        visualTransformation = SqlColours(palette.accentText, palette.brake, muted),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                        decorationBox = { inner -> Box { if (field.text.isEmpty()) Text(stringResource(R.string.query_hint), style = mono, color = muted); inner() } },
                    )
                    FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        if (state is QueryState.Running) Button(onClick = { vm.stop() }) { Text(stringResource(R.string.query_stop)) }
                        else Button(onClick = { run() }, enabled = field.text.isNotBlank()) { Text(stringResource(R.string.query_run)) }
                        TextButton(onClick = { sheet = "tables" }) { Text(stringResource(R.string.query_tables), color = palette.accentText) }
                        TextButton(onClick = { sheet = "examples" }) { Text(stringResource(R.string.query_examples), color = palette.accentText) }
                    }
                }
            }
            when (val s = state) {
                QueryState.None -> item(key = "about") {
                    Text(stringResource(R.string.query_about), Modifier.padding(horizontal = ScreenPadding).padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                }
                QueryState.Running -> item(key = "running") {
                    Row(Modifier.padding(ScreenPadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.query_running), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                is QueryState.Failed -> item(key = "failed") {
                    HejjeCard(Modifier.padding(horizontal = ScreenPadding).padding(top = 20.dp).fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                        Text(stringResource(R.string.query_failed), style = MaterialTheme.typography.titleMedium)
                        Text(errorText(s.error), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                    }
                }
                is QueryState.Done -> {
                    val r = s.result
                    item(key = "head") {
                        Column(Modifier.padding(horizontal = ScreenPadding).padding(top = 20.dp, bottom = 12.dp)) {
                            Text(
                                (if (r.more) stringResource(R.string.query_first_rows, r.rows.size) else pluralStringResource(R.plurals.row_count, r.rows.size, r.rows.size)) + "  ·  " + stringResource(R.string.query_ms, r.ms),
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium,
                            )
                            if (looks.size > 1) Box(Modifier.padding(top = 8.dp)) {
                                Segments(looks.map { stringResource(when (it) { Look.NUMBERS -> R.string.query_numbers; Look.CHART -> R.string.analyse_chart; Look.TABLE -> R.string.analyse_table; Look.RAW -> R.string.query_raw }) }, looks.indexOf(shown)) { haptics.tick(); look = looks[it] }
                            }
                        }
                    }
                    if (r.rows.isEmpty()) item(key = "none") { Text(stringResource(R.string.query_none), Modifier.padding(horizontal = ScreenPadding), style = MaterialTheme.typography.bodyMedium, color = muted) }
                    else if (text != null) when (shown) {
                        Look.NUMBERS -> item(key = "numbers") {
                            HejjeCard(Modifier.padding(horizontal = ScreenPadding).fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                                Numbers(text.columns.map { Triple(it.title, it.text(r.rows[0][it.index]), "") }) { null }
                            }
                        }
                        Look.CHART -> item(key = "chart") {
                            HejjeCard(Modifier.padding(horizontal = ScreenPadding).fillMaxWidth(), padding = PaddingValues(16.dp)) {
                                val label = text.label!!
                                val names = remember(text) { r.rows.map { label.text(it[label.index]) } }
                                val series = remember(text) {
                                    text.figures.take(6).map { c ->
                                        val v = r.rows.map { (it[c.index] as Number?)?.toDouble() }
                                        val top = v.withIndex().filter { it.value != null }.maxByOrNull { it.value!! }
                                        val one = top != null && v.count { it == top.value } == 1
                                        Series(c.title, top?.let { c.text(r.rows[it.index][c.index]) }.orEmpty(), if (one) t.standsOut(com.canis.hejje.domain.Way.HIGHEST, names[top!!.index]) else "", v,
                                            r.rows.map { c.text(it[c.index]) }, List(v.size) { false }, v.any { it != null && it < 0 } || c.plain.let { it.endsWith("_c") || it.endsWith("volts") })
                                    }
                                }
                                val touch = { i: Int? -> haptics.tick(); picked = i }
                                if (text.inOrder) {
                                    picked?.let { Text(names[it], Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.labelLarge, color = palette.accentText) }
                                    ColumnCharts(series, r.rows.map { text.short(it[label.index]) }, names, 24, across, picked, touch)
                                } else BarCharts(series, names, names.map { "" }, picked, touch)
                            }
                        }
                        Look.TABLE -> if (widths != null) {
                            val right = text.columns.map { it.number }
                            item(key = "table-head") { HeadRow(text.columns.map { c -> c.name + (sort?.takeIf { it.first == c.index }?.let { if (it.second) "  ↓" else "  ↑" } ?: "") }, widths, right, scroll) { i ->
                                haptics.tick()
                                sort = when (sort) { i to false -> i to true; i to true -> null; else -> i to false }
                            } }
                            val id = text.columns.firstOrNull { it.number && (it.plain == "trip_id" || it.plain == "id") }
                            items(rows.size, key = { "row-$it" }) { n ->
                                val row = rows[n]
                                val trip = (id?.let { row[it.index] } as? Long)?.takeIf { all.trips.containsKey(it) }
                                TableRow(text.columns.map { it.text(row[it.index]) }, widths, right, scroll, MaterialTheme.typography.bodyMedium, onClick = trip?.let { { onTrip(it) } })
                            }
                            if (id != null) item(key = "table-note") { Text(stringResource(R.string.query_open_trip), Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), style = MaterialTheme.typography.bodySmall, color = muted) }
                        }
                        Look.RAW -> {
                            item(key = "raw-head") {
                                Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.query_raw_about), Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                                    TextButton(onClick = {
                                        haptics.confirm()
                                        // The clipboard takes only so much; the file takes all of it.
                                        var n = 0
                                        var size = 0
                                        while (n < raw.size && size + raw[n].length < CLIP) size += raw[n++].length + 1
                                        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("SQL", raw.take(n).joinToString("\n")))) }
                                        undo.show(if (n == raw.size) resources.getString(R.string.query_copied) else resources.getString(R.string.query_copied_part, n - 2))
                                    }) { Text(stringResource(R.string.query_copy), color = palette.accentText) }
                                }
                            }
                            items(raw, contentType = { "raw" }) { line ->
                                SelectionContainer {
                                    // All as wide as the widest, or they would not scroll together.
                                    Text((if (line.length > LINE) line.take(LINE - 1) + "…" else line).padEnd(wide), Modifier.fillMaxWidth().horizontalScroll(across).padding(horizontal = ScreenPadding), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, lineHeight = MaterialTheme.typography.bodyMedium.lineHeight), softWrap = false)
                                }
                            }
                        }
                        null -> {}
                    }
                }
            }
        }
    }

    when (sheet) {
        "save" -> {
            val open = saved.firstOrNull { it.uuid == opened }
            NameSheet(stringResource(R.string.query_save), open?.name.orEmpty(), open != null, { sheet = "" }) { name, asNew -> haptics.confirm(); vm.type(field.text); vm.save(name, query = true, asNew = asNew); sheet = "" }
        }
        "tables" -> TablesSheet({ sheet = "" }) { word ->
            sheet = ""
            val a = field.text.substring(0, field.selection.min)
            val b = field.text.substring(field.selection.max)
            val put = (if (a.isNotEmpty() && a.last() !in " \n(.,") " " else "") + word + if (b.isNotEmpty() && b.first().let { it.isLetterOrDigit() }) " " else ""
            field = TextFieldValue(a + put + b, TextRange(a.length + put.length))
            vm.type(field.text)
        }
        "examples" -> ExamplesSheet(SqlColours(palette.accentText, palette.brake, muted), { sheet = "" }) { q -> sheet = ""; haptics.tick(); vm.example(q) }
    }
}

private const val CLIP = 200_000
/** Longer lines are cut on the page; Copy and the file have all of them. */
private const val LINE = 2_000

private class Made(val of: QueryState.Done, val text: QueryText, val cells: List<List<String>>, val raw: List<String>)

private fun made(d: QueryState.Done, unit: String?, duration: (Long) -> String): Made {
    val text = QueryText(d.result.columns, d.result.rows, duration, unit)
    return Made(d, text, text.columns.map { c -> listOf(c.name + "  ↓") + d.result.rows.map { c.text(it[c.index]) } }, QueryText.raw(d.result.columns, d.result.rows))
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
private fun HeadRow(names: List<String>, widths: List<androidx.compose.ui.unit.Dp>, right: List<Boolean>, scroll: androidx.compose.foundation.ScrollState, onSort: (Int) -> Unit) {
    val style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace)
    @Composable
    fun cell(i: Int, modifier: Modifier) = Box(modifier.clickable(onClickLabel = stringResource(R.string.query_sort)) { onSort(i) }.heightIn(min = 48.dp), contentAlignment = if (right[i]) Alignment.CenterEnd else Alignment.CenterStart) {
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
private fun errorText(e: QueryError): String = when (e.kind) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TablesSheet(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val mono = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        val words = LocalResources.current.getStringArray(R.array.query_columns).associate { it.substringBefore('=') to it.substringAfter('=') }
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item { SheetTitle(stringResource(R.string.query_tables), stringResource(R.string.query_tables_text)) }
            SqlText.TABLES.forEach { table ->
                item(key = table.name) {
                    Column(Modifier.fillMaxWidth().clickable { onPick(table.name) }.padding(horizontal = ScreenPadding).padding(top = 20.dp, bottom = 8.dp)) {
                        Text(table.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace), color = LocalPalette.current.accentText)
                        Text(words[table.name].orEmpty(), style = MaterialTheme.typography.bodyMedium, color = muted)
                    }
                }
                items(table.columns, key = { table.name + "." + it }) { c ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(c) }.heightIn(min = 48.dp).padding(horizontal = ScreenPadding, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(c, Modifier.weight(0.45f), style = mono)
                        Text(words[table.name + "." + c] ?: words[c].orEmpty(), Modifier.weight(0.55f), style = MaterialTheme.typography.bodyMedium, color = muted)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExamplesSheet(colours: SqlColours, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item { SheetTitle(stringResource(R.string.query_examples)) }
            items(EXAMPLES) { (name, q) ->
                Column(Modifier.fillMaxWidth().clickable { onPick(q) }.padding(horizontal = ScreenPadding, vertical = 12.dp)) {
                    Text(stringResource(name), style = MaterialTheme.typography.titleSmall)
                    Text(colours.of(q), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                }
                HorizontalDivider(Modifier.padding(horizontal = ScreenPadding), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
