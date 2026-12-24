package com.canis.hejje.ui.analyse

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.QueryError
import com.canis.hejje.domain.Csv
import com.canis.hejje.domain.QueryText
import com.canis.hejje.domain.SqlEdits
import com.canis.hejje.domain.SqlHelp
import com.canis.hejje.domain.SqlText
import com.canis.hejje.ui.components.CardShape
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Look { NUMBERS, TRIPS, CHART, MAP, TABLE, RAW }

/**
 * Ask your trips in SQL. The answer decides how it is shown: numbers, trips, a chart or a map where that
 * says something, and always as a table and as the database gave it. Rows lead to the trips behind them.
 */
@Composable
fun AnalyseScreen(vm: AnalyseViewModel, onBack: () -> Unit, onTrip: (Long) -> Unit, onSpot: () -> Unit, onSaved: () -> Unit, onMap: () -> Unit) {
    val sql by vm.sql.collectAsStateWithLifecycle()
    val placed by vm.placed.collectAsStateWithLifecycle()
    val state by vm.query.collectAsStateWithLifecycle()
    val all by vm.state.collectAsStateWithLifecycle()
    val linked by vm.rowTrips.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val opened by vm.opened.collectAsStateWithLifecycle()
    val openedText by vm.openedText.collectAsStateWithLifecycle()
    val settings by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    val f = rememberFormatter(settings.miles)
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val palette = LocalPalette.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    LifecycleResumeEffect(vm) { vm.resumed(); onPauseOrDispose {} }

    // ---- The text being written ----
    val edits = vm.edits
    var steps by remember { mutableIntStateOf(0) }
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(sql, TextRange(sql.length))) }
    fun write(new: TextFieldValue) {
        edits.change(SqlEdits.Step(field.text, field.selection.min), new.text)
        steps++
        field = new
        vm.type(new.text)
    }
    fun step(to: SqlEdits.Step?) { if (to != null) { haptics.tick(); steps++; field = TextFieldValue(to.text, TextRange(to.cursor)); vm.type(to.text) } }
    fun put(text: String, from: Int = field.selection.min, cursor: Int = text.length) =
        write(TextFieldValue(field.text.substring(0, from) + text + field.text.substring(field.selection.max), TextRange(from + cursor)))
    // Replaced from elsewhere (an example, a saved query, a spot): the field follows, and Undo brings back what was there.
    LaunchedEffect(placed, sql) { if (sql != field.text) { edits.change(SqlEdits.Step(field.text, field.selection.min), sql); steps++; field = TextFieldValue(sql, TextRange(sql.length)) } }
    var typing by remember { mutableStateOf(false) }

    var sheet by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf("") }
    var look by rememberSaveable { mutableStateOf<Look?>(null) }

    // ---- The answer ----
    val done = state as? QueryState.Done
    val unit = remember(all.facts) { all.facts.mapNotNull { it.fuelUnit }.distinct().let { if (it.size > 1) null else it.firstOrNull() ?: "L" } }
    // Thousands of rows take a moment to write out: not while the page is drawn.
    val made by produceState<Made?>(null, done, unit, f) { value = done?.let { d -> withContext(Dispatchers.Default) { made(d, unit, f::duration) } } }
    val ready = made?.takeIf { it.of === done }
    val text = ready?.text
    val links = linked?.takeIf { it.of === done }
    var picked by remember(done) { mutableStateOf<Int?>(null) }
    var listed by remember(done) { mutableStateOf<Int?>(null) }
    var sort by remember(done) { mutableStateOf<Pair<Int, Boolean>?>(null) }
    BackHandler(picked != null) { picked = null }

    /** The trips row [i] of the answer is about or was made from. */
    fun tripsOf(i: Int): List<Long> {
        val id = text?.id
        val ids = if (id != null) listOfNotNull(done?.result?.rows?.getOrNull(i)?.get(id.index) as? Long) else links?.ids?.getOrNull(i).orEmpty()
        return ids.filter { it in all.trips }
    }
    fun follow(i: Int) { val l = tripsOf(i); haptics.tick(); if (l.size == 1) onTrip(l[0]) else if (l.isNotEmpty()) listed = i }

    val written = stringResource(R.string.analyse_csv_saved)
    val failed = stringResource(R.string.analyse_csv_failed)
    // The app may be closed while a place for the file is chosen: the page runs the same query again, and it is written then.
    var target by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> target = uri }
    LaunchedEffect(target, state) {
        val uri = target ?: return@LaunchedEffect
        if (state is QueryState.Failed || state is QueryState.None) { target = null; undo.show(failed) }
        else if (done != null) { target = null; vm.write(uri, { Csv.text(done.result.columns, done.result.rows.asSequence()) }) { ok -> undo.show(if (ok) written else failed) } }
    }
    val list = rememberLazyListState()
    // An answer below the edge of the page, under a long query, is brought up: once, when it comes.
    var brought by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(state) {
        if (state !is QueryState.Done && state !is QueryState.Failed || brought == System.identityHashCode(state)) return@LaunchedEffect
        brought = System.identityHashCode(state)
        repeat(2) { withFrameNanos {} }
        val page = list.layoutInfo
        if (!typing && page.visibleItemsInfo.none { it.index == 1 && it.offset + it.size <= page.viewportEndOffset }) list.animateScrollToItem(1)
    }
    // Cleared focus goes back to the editor on older phones, and the keyboard would stay over the answer: it is given away instead.
    val away = remember { FocusRequester() }
    fun run() { haptics.tick(); away.requestFocus(); keyboard?.hide(); vm.run(field.text) }
    val copied = stringResource(R.string.query_copied)
    fun copy(s: String, say: String = copied) { haptics.confirm(); scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("SQL", s))) }; undo.show(say) }

    Column(Modifier.fillMaxSize().imePadding()) {
        HejjeTopBar(stringResource(R.string.analyse_title), onBack) {
            IconButton(onClick = onSaved) { Icon(HejjeIcons.Bookmark, stringResource(R.string.analyse_saved)) }
            Box {
                IconButton(onClick = { menu = "export" }) { Icon(HejjeIcons.Share, stringResource(R.string.query_export)) }
                DropdownMenu(menu == "export", onDismissRequest = { menu = "" }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.analyse_csv)) }, enabled = done != null && done.result.rows.isNotEmpty(),
                        onClick = { menu = ""; file.launch("hejje-analyse-${LocalDate.now()}.csv") },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(stringResource(R.string.query_copy_sql)) }, enabled = field.text.isNotBlank(), onClick = { menu = ""; copy(field.text) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.query_share_sql)) }, enabled = field.text.isNotBlank(), onClick = {
                        menu = ""
                        runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, field.text), null)) }
                    })
                }
            }
        }
        Box(Modifier.focusRequester(away).focusTarget())
        val scroll = rememberScrollState()
        val across = rememberScrollState()
        val order = remember(done, sort) {
            val r = done?.result?.rows.orEmpty()
            val l = r.indices.toList()
            sort?.let { (c, down) -> l.sortedWith { a, b -> compareCells(r[a][c], r[b][c]) }.let { s -> if (down) s.filter { r[it][c] != null }.asReversed() + s.filter { r[it][c] == null } else s } } ?: l
        }
        // One row for each trip: they can be shown as in the trip list.
        val eachATrip = remember(done, text, all.trips) {
            val id = text?.id
            id != null && done!!.result.rows.let { r -> r.isNotEmpty() && r.all { it[id.index] in all.trips } && r.distinctBy { it[id.index] }.size == r.size }
        }
        val looks = buildList {
            if (done == null || text == null || done.result.rows.isEmpty()) return@buildList
            // Rows with a position are about the place, also when each is another trip.
            if (text.map) add(Look.MAP)
            if (eachATrip) add(Look.TRIPS) else if (done.result.rows.size == 1 && text.columns.size <= 8 && !text.map) add(Look.NUMBERS)
            if (text.chart) add(Look.CHART)
            add(Look.TABLE); add(Look.RAW)
        }
        val shown = look?.takeIf { it in looks } ?: looks.firstOrNull()
        val table = if (shown == Look.TABLE && text != null) ready.cells else null
        val widths = table?.let { columnWidths(it, MaterialTheme.typography.bodyMedium, 220.dp) }
        val raw = ready?.raw.orEmpty()
        val wide = remember(raw) { raw.maxOfOrNull { it.length }?.coerceAtMost(LINE) ?: 0 }
        val pick = picked?.takeIf { shown == Look.CHART }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = if (pick != null) 128.dp else 48.dp)) {
                item(key = "editor") {
                    HejjeCard(Modifier.padding(horizontal = ScreenPadding).fillMaxWidth(), padding = PaddingValues(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 16.dp)) {
                        val open = saved.firstOrNull { it.uuid == opened }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (open == null) stringResource(R.string.query_new) else if (field.text == openedText) open.name else stringResource(R.string.analyse_changed, open.name),
                                Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            // Read again after every step.
                            val (canUndo, canRedo) = steps.let { edits.canUndo to edits.canRedo }
                            IconButton(onClick = { step(edits.undo(SqlEdits.Step(field.text, field.selection.min))) }, enabled = canUndo) { Icon(HejjeIcons.Undo, stringResource(R.string.query_undo)) }
                            IconButton(onClick = { step(edits.redo(SqlEdits.Step(field.text, field.selection.min))) }, enabled = canRedo) { Icon(HejjeIcons.Undo, stringResource(R.string.query_redo), Modifier.graphicsLayer { scaleX = -1f }) }
                            Action(R.string.action_save, enabled = field.text.isNotBlank() && (open == null || field.text != openedText)) { sheet = "save" }
                        }
                        val bad = (state as? QueryState.Failed)?.takeIf { it.sql == field.text }?.error?.let { e ->
                            e.detail.takeIf { e.kind == QueryError.Kind.NO_SUCH_COLUMN || e.kind == QueryError.Kind.NO_SUCH_TABLE || e.kind == QueryError.Kind.NEAR }
                        }
                        SqlEditor(field, { new ->
                            val more = SqlHelp.indent(field.text, new.text, new.selection.min)
                            if (new.text == field.text) field = new
                            else if (more.isEmpty()) write(new)
                            else new.selection.min.let { at -> write(TextFieldValue(new.text.substring(0, at) + more + new.text.substring(at), TextRange(at + more.length))) }
                        }, bad, { typing = it }, Modifier.padding(top = 4.dp))
                        FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                            if (state is QueryState.Running) Button(onClick = { vm.stop() }) { Text(stringResource(R.string.query_stop)) }
                            else Button(onClick = { run() }, enabled = field.text.isNotBlank()) { Text(stringResource(R.string.query_run)) }
                            Action(R.string.query_schema) { sheet = "schema" }
                            Action(R.string.analyse_near) { onSpot() }
                        }
                    }
                }
                when (val s = state) {
                    QueryState.None -> item(key = "about") {
                        Text(stringResource(R.string.query_about), Modifier.padding(horizontal = ScreenPadding).padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                    }
                    QueryState.Running -> item(key = "running") { Reading(all.done, all.of) }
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
                                // The answer below is still that of the query before the change.
                                if (s.sql != field.text) Text(stringResource(R.string.query_older), style = MaterialTheme.typography.bodySmall, color = muted)
                                if (looks.size > 1) Box(Modifier.padding(top = 8.dp)) {
                                    Segments(looks.map { stringResource(nameOf(it)) }, looks.indexOf(shown)) { i -> haptics.tick(); look = looks[i] }
                                }
                            }
                        }
                        if (r.rows.isEmpty()) item(key = "none") { Text(stringResource(R.string.query_none), Modifier.padding(horizontal = ScreenPadding), style = MaterialTheme.typography.bodyMedium, color = muted) }
                        else if (text != null) when (shown) {
                            Look.NUMBERS -> item(key = "numbers") {
                                HejjeCard(Modifier.padding(horizontal = ScreenPadding).fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                                    Numbers(text.columns.map { Triple(it.title, it.text(r.rows[0][it.index]), "") }) { null }
                                    val n = tripsOf(0).size
                                    if (n > 0) TextButton(onClick = { follow(0) }, contentPadding = PaddingValues(0.dp)) {
                                        Text(if (n == 1) stringResource(R.string.query_open) else stringResource(R.string.query_see, n), color = palette.accentText)
                                    }
                                }
                            }
                            Look.TRIPS -> items(r.rows.size, key = { "trip-$it" }) { i ->
                                all.trips[r.rows[i][text.id!!.index] as Long]?.let { Box(Modifier.padding(horizontal = ScreenPadding)) {
                                        // What was asked for and the card does not say.
                                        val asked = text.columns.filter { c -> c.number && c != text.id && c.plain !in ON_CARD && r.rows[i][c.index] != null }.take(3)
                                        DatedTrip(it, f, onTrip, asked.joinToString("  ·  ") { c -> c.title + " " + c.text(r.rows[i][c.index]) })
                                    } }
                            }
                            Look.CHART -> item(key = "chart") {
                                HejjeCard(Modifier.padding(horizontal = ScreenPadding).fillMaxWidth(), padding = PaddingValues(16.dp)) {
                                    val label = text.label!!
                                    val names = remember(text) { r.rows.map { label.text(it[label.index]) } }
                                    val highest = stringResource(R.string.analyse_highest_is)
                                    val series = remember(text) { series(text, r.rows, names, highest) }
                                    val touch = { i: Int? -> haptics.tick(); picked = i }
                                    if (text.inOrder) ColumnCharts(series, r.rows.map { text.short(it[label.index]) }, names, 24, across, pick, touch)
                                    else BarCharts(series, names, names.map { "" }, pick, touch)
                                }
                            }
                            Look.MAP -> item(key = "map") { PointsCard(text, r.rows) { haptics.tick(); onMap() } }
                            Look.TABLE -> if (widths != null) {
                                val right = text.columns.map { it.number }
                                item(key = "table-head") { HeadRow(text.columns.map { c -> c.name + (sort?.takeIf { it.first == c.index }?.let { if (it.second) "  ↓" else "  ↑" } ?: "") }, widths, right, scroll) { i ->
                                    haptics.tick()
                                    sort = when (sort) { i to false -> i to true; i to true -> null; else -> i to false }
                                } }
                                items(order.size, key = { "row-$it" }) { n ->
                                    val i = order[n]
                                    TableRow(
                                        text.columns.map { it.text(r.rows[i][it.index]) }, widths, right, scroll, MaterialTheme.typography.bodyMedium,
                                        onClick = { follow(i) }.takeIf { tripsOf(i).isNotEmpty() },
                                    )
                                }
                                if (r.rows.indices.any { tripsOf(it).isNotEmpty() }) item(key = "table-note") {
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
                                            while (n < raw.size && size + raw[n].length < CLIP) size += raw[n++].length + 1
                                            copy(raw.take(n).joinToString("\n"), if (n == raw.size) copied else resources.getString(R.string.query_copied_part, n - 2))
                                        }) { Text(stringResource(R.string.query_copy), color = palette.accentText) }
                                    }
                                }
                                items(raw, contentType = { "raw" }) { line ->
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
                        if (all.unread > 0) item(key = "unread") {
                            Text(pluralStringResource(R.plurals.analyse_note_unread, all.unread, all.unread), Modifier.padding(horizontal = ScreenPadding, vertical = 16.dp), style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                    }
                }
            }
            this@Column.AnimatedVisibility(pick != null, Modifier.align(Alignment.BottomCenter), enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
                // Keeps its last words while it goes away.
                var last by remember { mutableStateOf(pick ?: 0) }
                if (pick != null) last = pick
                val rows = done?.result?.rows.orEmpty()
                val label = text?.label
                if (label != null && last < rows.size) {
                    val n = tripsOf(last).size
                    PickedBar(
                        label.text(rows[last][label.index]), if (n > 0) pluralStringResource(R.plurals.trip_count, n, n) else "",
                        onBefore = { haptics.tick(); picked = last - 1 }.takeIf { last > 0 }, onNext = { haptics.tick(); picked = last + 1 }.takeIf { last < rows.size - 1 },
                        action = if (n == 1) R.string.query_open else R.string.analyse_see, onTrips = { follow(last) }.takeIf { n > 0 },
                    )
                }
            }
        }
        if (typing) {
            val offers = remember(field) { if (field.selection.collapsed) SqlHelp.offers(field.text, field.selection.min) else emptyList() }
            SqlKeys(offers, { o -> haptics.tick(); put(if (o.text.endsWith("(")) o.text else o.text + " ", o.from) }, { s -> put(s) }, { if (field.text.isNotBlank()) run() })
        }
    }

    listed?.let { i ->
        val ids = tripsOf(i)
        val label = text?.label
        val trips = remember(i, all.trips, links) { ids.mapNotNull { all.trips[it] }.sortedByDescending { it.trip.startTime } }
        TripsSheet(label?.let { it.text(done!!.result.rows[i][it.index]) }.orEmpty(), trips, f, { listed = null }) { id -> listed = null; onTrip(id) }
    }
    when (sheet) {
        "save" -> {
            val open = saved.firstOrNull { it.uuid == opened }
            NameSheet(stringResource(R.string.query_save), open?.name.orEmpty(), open != null, { sheet = "" }) { name, asNew -> haptics.confirm(); vm.type(field.text); vm.save(name, asNew); sheet = "" }
        }
        "schema" -> SchemaSheet({ sheet = "" }) { word ->
            sheet = ""
            val before = field.text.substring(0, field.selection.min)
            val after = field.text.substring(field.selection.max)
            put((if (before.isNotEmpty() && before.last() !in " \n(.,") " " else "") + word + if (after.isNotEmpty() && after.first().isLetterOrDigit()) " " else "")
        }
    }
}

private val ON_CARD = setOf("km", "day_no", "hour", "passenger", "vehicle_id", "lat", "lon")
private const val CLIP = 200_000
/** Longer lines are cut on the page; Copy and the file have all of them. */
private const val LINE = 2_000

@Composable
private fun Action(name: Int, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(stringResource(name), color = if (enabled) LocalPalette.current.accentText else androidx.compose.ui.graphics.Color.Unspecified) }

private fun nameOf(l: Look) = when (l) {
    Look.NUMBERS -> R.string.query_numbers
    Look.TRIPS -> R.string.insights_trips
    Look.CHART -> R.string.analyse_chart
    Look.MAP -> R.string.query_map
    Look.TABLE -> R.string.analyse_table
    Look.RAW -> R.string.query_raw
}

/** Up to six figures over the same rows; the one that stands out is named only when it is alone. */
private fun series(text: QueryText, rows: List<List<Any?>>, names: List<String>, highest: String): List<Series> = text.figures.take(6).map { c ->
    val v = rows.map { (it[c.index] as Number?)?.toDouble() }
    val top = v.withIndex().filter { it.value != null }.maxByOrNull { it.value!! }
    val shown = top?.let { c.text(rows[it.index][c.index]) }.orEmpty()
    val alone = top != null && rows.count { it[c.index] != null && c.text(it[c.index]) == shown } == 1
    Series(
        c.title, shown, if (alone) String.format(highest, names[top!!.index]) else "", v, rows.map { c.text(it[c.index]) }, List(v.size) { false },
        v.any { it != null && it < 0 } || c.plain.endsWith("_c") || c.plain.endsWith("volts"),
    )
}

/** The first visit unpacks every trip once; later ones only what is new. */
@Composable
private fun Reading(done: Int, of: Int) {
    val first = of > 0 && done < of
    Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(top = 24.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(if (first) R.string.analyse_reading else R.string.query_running), Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.titleMedium)
        if (first) Text(stringResource(R.string.analyse_reading_of, done, of), Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (first) LinearProgressIndicator({ done.toFloat() / of }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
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

/** The row touched in a chart: its name and trips, and the ones beside it for fingers wider than a column. */
@Composable
private fun PickedBar(name: String, count: String, onBefore: (() -> Unit)?, onNext: (() -> Unit)?, action: Int, onTrips: (() -> Unit)?) {
    Surface(
        Modifier.navigationBarsPadding().padding(horizontal = ScreenPadding, vertical = 16.dp).fillMaxWidth(), shape = CardShape, color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 6.dp,
    ) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onBefore?.invoke() }, enabled = onBefore != null) { Icon(HejjeIcons.ChevronRight, stringResource(R.string.analyse_previous), Modifier.graphicsLayer { rotationZ = 180f }) }
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (count.isNotEmpty()) Text(count, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onTrips != null) TextButton(onClick = onTrips, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(action), color = LocalPalette.current.accentText) }
            IconButton(onClick = { onNext?.invoke() }, enabled = onNext != null) { Icon(HejjeIcons.ChevronRight, stringResource(R.string.analyse_next)) }
        }
    }
}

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
private fun HeadRow(names: List<String>, widths: List<Dp>, right: List<Boolean>, scroll: ScrollState, onSort: (Int) -> Unit) {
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
