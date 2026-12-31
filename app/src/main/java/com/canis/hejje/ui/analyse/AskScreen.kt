package com.canis.hejje.ui.analyse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.QueryError
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.SqlEdits
import com.canis.hejje.domain.SqlHelp
import com.canis.hejje.engine.Lane
import com.canis.hejje.ui.LocalFocusRest
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LinkRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.Segments
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay

/**
 * Ask Engine: a chat with the database in SQL. A query is sent, the engine asks the database and says what came
 * back; the answer decides how it is shown, and its rows lead to the trips behind them. Leaving the page ends the chat.
 */
@Composable
fun AskScreen(vm: AnalyseViewModel, onBack: (() -> Unit)?, toTrip: (Long) -> Unit, toSpot: () -> Unit, toPinned: () -> Unit, toMap: () -> Unit, toAll: (String) -> Unit) {
    val placed by vm.placed.collectAsStateWithLifecycle()
    val asked by vm.asked.collectAsStateWithLifecycle()
    val answers by vm.answers.collectAsStateWithLifecycle()
    val links by vm.links.collectAsStateWithLifecycle()
    val asking by vm.asking.collectAsStateWithLifecycle()
    val all by vm.state.collectAsStateWithLifecycle()
    val pins by vm.pinned.collectAsStateWithLifecycle()
    val settings by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    val f = rememberFormatter(settings.miles)
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    val keyboard = LocalSoftwareKeyboardController.current
    val csv = rememberCsv(vm)
    LifecycleResumeEffect(vm) { vm.resumed(); onPauseOrDispose {} }

    // ---- The query being written ----
    val edits = vm.edits
    var steps by remember { mutableIntStateOf(0) }
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(vm.sql.value.let { TextFieldValue(it, TextRange(it.length)) }) }
    fun write(new: TextFieldValue) {
        edits.change(SqlEdits.Step(field.text, field.selection.min), new.text)
        steps++
        field = new
        vm.type(new.text)
    }
    fun step(to: SqlEdits.Step?) { if (to != null) { haptics.tick(); steps++; field = TextFieldValue(to.text, TextRange(to.cursor)); vm.type(to.text) } }
    fun put(text: String, from: Int = field.selection.min, cursor: Int = text.length) =
        write(TextFieldValue(field.text.substring(0, from) + text + field.text.substring(field.selection.max), TextRange(from + cursor)))
    // Replaced from elsewhere (sent, pinned, an example, a spot): the field follows, and Undo brings back what was there.
    // Only then: what is typed comes back a moment later, and would take letters away from a fast hand.
    LaunchedEffect(placed) {
        val now = vm.sql.value
        if (now != field.text) { edits.change(SqlEdits.Step(field.text, field.selection.min), now); steps++; field = TextFieldValue(now, TextRange(now.length)) }
    }
    var typing by remember { mutableStateOf(false) }
    var large by rememberSaveable { mutableStateOf(false) }
    BackHandler(large) { large = false }
    var schema by rememberSaveable { mutableStateOf(false) }
    var pinning by rememberSaveable { mutableStateOf<Long?>(null) }
    var menu by remember { mutableStateOf(false) }
    // Cleared focus goes back to the editor on older phones, and the keyboard would stay over the answer: it is given away instead.
    // To a place that outlives this page, or the next page's first field would get it.
    val rest = LocalFocusRest.current
    fun rest() { rest?.requestFocus(); keyboard?.hide() }
    val onTrip = { id: Long -> rest(); toTrip(id) }
    val onSpot = { rest(); toSpot() }
    val onPinned = { rest(); toPinned() }
    val onMap = { rest(); toMap() }
    val onAll = { look: String -> rest(); toAll(look) }
    fun send() { haptics.tick(); rest(); large = false; vm.type(field.text); vm.send() }

    // ---- The chat ----
    val list = rememberLazyListState()
    // A new question comes to the top, with room for its answer below: once for each.
    var brought by rememberSaveable { mutableStateOf(0L) }
    LaunchedEffect(asked.lastOrNull()?.id) {
        val id = asked.lastOrNull()?.id ?: return@LaunchedEffect
        if (id > brought) { brought = id; list.animateScrollToItem(asked.size - 1) }
    }
    // Its answer makes the page longer: only then is there room to bring the question all the way up.
    var settled by rememberSaveable { mutableStateOf(0L) }
    var listed by rememberSaveable { mutableStateOf<Pair<Long, Int>?>(null) }
    val cleared = stringResource(R.string.ask_cleared)
    val unpinned = stringResource(R.string.ask_unpinned)

    Column(Modifier.fillMaxSize().imePadding()) {
        HejjeTopBar(stringResource(R.string.analyse_title), onBack, MaterialTheme.typography.headlineMedium) {
            IconButton(onClick = onPinned) { Icon(HejjeIcons.Pushpin, stringResource(R.string.ask_pinned)) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(HejjeIcons.More, stringResource(R.string.action_more)) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.ask_clear)) }, enabled = asked.isNotEmpty(), onClick = {
                        menu = false; haptics.confirm()
                        val back = vm.clear()
                        undo.offer(cleared) { back() }
                    })
                }
            }
        }
        if (!large) Box(Modifier.weight(1f).fillMaxWidth()) {
            if (asked.isEmpty()) Hello(all, pins, vm.beginning) { q, uuid -> haptics.tick(); vm.place(q, uuid) }
            else LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 8.dp, bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                items(asked, key = { it.id }) { q ->
                    val state = answers[q.id]
                    LaunchedEffect(q.id, state == null) { if (state == null) vm.load(q.id) }
                    // Back from a trip the answers take a moment to be drawn again: until then each keeps its height, so the chat stays where it was.
                    var tall by rememberSaveable { mutableIntStateOf(0) }
                    var drawn by remember { mutableStateOf(false) }
                    val room = with(LocalDensity.current) { tall.toDp() }
                    Column(Modifier.fillMaxWidth().onSizeChanged { if (drawn) tall = it.height }.then(if (drawn) Modifier else Modifier.heightIn(min = room))) {
                        val pin = vm.pinOf(q, pins)
                        Question(
                            q, (state as? QueryState.Failed)?.let { badWord(it.error) }, pin?.e?.name,
                            onEdit = { haptics.tick(); vm.edit(q) },
                            onPin = { if (pin == null) pinning = q.id else { haptics.confirm(); vm.unpin(pin.e); undo.offer(unpinned) { vm.putBack(pin.e) } } },
                        )
                        // Long enough to be seen; most answers are there within a few thousandths of a second.
                        var seen by rememberSaveable { mutableStateOf(false) }
                        val still = LocalReduceMotion.current
                        LaunchedEffect(Unit) { if (!seen) { if (!still) delay(TALK_MS); seen = true } }
                        val answer = rememberAnswer(state as? QueryState.Done, links[q.id], all, f)
                        val here = seen && (answer != null || state is QueryState.Failed) || state is QueryState.Stopped
                        SideEffect { drawn = here }
                        LaunchedEffect(here) {
                            if (!here || q.id <= settled || q.id != asked.lastOrNull()?.id) return@LaunchedEffect
                            settled = q.id
                            repeat(2) { withFrameNanos {} }
                            list.animateScrollToItem(asked.size - 1)
                        }
                        when {
                            state is QueryState.Failed && seen -> EngineSays(if (state.error.kind == QueryError.Kind.TOO_LONG) Lane.LABOURING else Lane.WARNING, errorText(state.error), "")
                            state is QueryState.Stopped -> EngineSays(Lane.IDLING, stringResource(R.string.ask_stopped), "")
                            answer != null && seen -> Reply(
                                answer, all, f, q.sql, onCsv = { csv(q.id) },
                                onFollow = { i -> val l = answer.tripsOf(i); haptics.tick(); if (l.size == 1) onTrip(l[0]) else if (l.isNotEmpty()) listed = q.id to i },
                                onMap = { haptics.tick(); vm.show(q.id); onMap() }, onAll = { look -> haptics.tick(); vm.show(q.id); onAll(look.name) },
                            )
                            else -> Thinking(all)
                        }
                        listed?.takeIf { it.first == q.id }?.let { (_, row) -> if (answer != null) RowTripsSheet(answer, row, all, f, { listed = null }, onTrip) }
                    }
                }
            }
        }
        val failed = asked.lastOrNull()?.let { answers[it.id] as? QueryState.Failed }
        Writer(
            Modifier.then(if (large) Modifier.weight(1f) else Modifier).then(if (typing) Modifier else Modifier.navigationBarsPadding()),
            field, failed?.takeIf { it.sql == field.text.trim() }?.let { badWord(it.error) }, large, typing, asking,
            undo = { step(edits.undo(SqlEdits.Step(field.text, field.selection.min))) }.takeIf { steps.let { edits.canUndo } },
            redo = { step(edits.redo(SqlEdits.Step(field.text, field.selection.min))) }.takeIf { steps.let { edits.canRedo } },
            onChange = { new ->
                val more = SqlHelp.indent(field.text, new.text, new.selection.min)
                if (new.text == field.text) field = new
                else if (more.isEmpty()) write(new)
                else new.selection.min.let { at -> write(TextFieldValue(new.text.substring(0, at) + more + new.text.substring(at), TextRange(at + more.length))) }
            },
            onFocus = { typing = it }, onLarge = { haptics.tick(); large = !large }, onSchema = { schema = true }, onSpot = onSpot, onSend = ::send, onStop = { haptics.tick(); vm.stop() },
        )
        if (typing) {
            val offers = remember(field) { if (field.selection.collapsed) SqlHelp.offers(field.text, field.selection.min) else emptyList() }
            SqlKeys(offers, { o -> haptics.tick(); put(if (o.text.endsWith("(")) o.text else o.text + " ", o.from) }, { s -> put(s) })
        }
    }

    asked.firstOrNull { it.id == pinning }?.let { q ->
        val over = vm.cameFrom(q, pins)
        NameSheet(stringResource(R.string.query_save), over?.name.orEmpty(), over != null, { pinning = null }) { name, asNew -> haptics.confirm(); vm.pin(q, name, over.takeIf { !asNew }); pinning = null }
    }
    if (schema) SchemaSheet({ schema = false }) { word ->
        schema = false
        val before = field.text.substring(0, field.selection.min)
        val after = field.text.substring(field.selection.max)
        put((if (before.isNotEmpty() && before.last() !in " \n(.,") " " else "") + word + if (after.isNotEmpty() && after.first().isLetterOrDigit()) " " else "")
    }
}

private const val TALK_MS = 500L

private fun badWord(e: QueryError): String? = e.detail.takeIf { e.kind == QueryError.Kind.NO_SUCH_COLUMN || e.kind == QueryError.Kind.NO_SUCH_TABLE || e.kind == QueryError.Kind.NEAR }

/** Before the first question: the engine asleep, and queries to begin with. */
@Composable
private fun Hello(all: AnalyseState, pins: List<Pinned>, beginning: String, onPick: (String, String?) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp)) {
        val colors = MaterialTheme.colorScheme
        val face = engineShown()
        Row(Modifier.padding(horizontal = ScreenPadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Beside large letters or on a narrow phone it stands back: what it says needs the room.
            val narrow = LocalConfiguration.current.let { it.screenWidthDp / it.fontScale < 340 }
            if (face) EngineFace(null, if (narrow) 72.dp else 120.dp)
            Surface(Modifier.weight(1f), shape = RoundedCornerShape(24.dp, 24.dp, 24.dp, if (face) 6.dp else 24.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                Column(Modifier.padding(16.dp)) {
                    if (face) Text(stringResource(R.string.ask_asleep), Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.ask_about), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        SectionTitle(stringResource(R.string.ask_begin), Modifier.padding(horizontal = ScreenPadding))
        val pinned = pins.filter { it.sql != null }.take(CHIPS)
        RowGroup {
            pinned.forEach { p -> LinkRow(p.e.name, stringResource(R.string.ask_pinned), HejjeIcons.Pushpin) { onPick(p.sql!!, p.e.uuid) } }
            LinkRow(stringResource(R.string.ask_insights), icon = HejjeIcons.Insights) { onPick(beginning, null) }
            EXAMPLES.take((3 - pinned.size).coerceAtLeast(0)).forEach { (name, q) -> LinkRow(stringResource(name), icon = HejjeIcons.Insights) { onPick(q, null) } }
        }
    }
}

private const val CHIPS = 6

/** What was sent, on the right as in any chat; a long query opens with a tap. */
@Composable
private fun ColumnScope.Question(q: Asked, bad: String?, pin: String?, onEdit: () -> Unit, onPin: () -> Unit) {
    val colours = sqlColours()
    var open by rememberSaveable { mutableStateOf(false) }
    var cut by remember { mutableStateOf(false) }
    val accent = LocalPalette.current.accentText
    Surface(
        Modifier.align(Alignment.End).padding(start = 32.dp), shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            remember(q.sql, bad, colours) { colours.of(q.sql, bad) }, Modifier.clickable(enabled = cut || open) { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), maxLines = if (open) Int.MAX_VALUE else 8, overflow = TextOverflow.Ellipsis, onTextLayout = { cut = it.hasVisualOverflow },
        )
    }
    Row(Modifier.align(Alignment.End).padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextAction(onClick = onEdit, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(stringResource(R.string.ask_edit), color = accent) }
        val unpin = stringResource(R.string.ask_unpin)
        TextAction(onClick = onPin, Modifier.semantics { if (pin != null) onClick(unpin, null) }, contentPadding = PaddingValues(start = 12.dp)) {
            Icon(HejjeIcons.Pushpin, null, Modifier.size(18.dp), tint = accent)
            Text(pin ?: stringResource(R.string.ask_pin), Modifier.padding(start = 6.dp), color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What came back: a few words from the engine, and the answer in the shape that fits it. */
@Composable
private fun Reply(a: Answer, all: AnalyseState, f: Formatter, sql: String, onCsv: () -> Unit, onFollow: (Int) -> Unit, onMap: () -> Unit, onAll: (Look) -> Unit) {
    val haptics = rememberHaptics()
    val ms = stringResource(R.string.query_ms, a.done.result.ms)
    if (a.rows.isEmpty()) { EngineSays(Lane.IDLING, stringResource(R.string.query_none), ms); Unread(all); return }
    // The first figure's highest, when a single row has it.
    val most = remember(a) { a.highest() }
    val count = rowCount(a.done)
    val export = @Composable { ExportMenu(sql, true, onCsv) }
    if (most != null) EngineSays(Lane.CALM, stringResource(R.string.ask_highest, most.first, most.second, most.third), "$count  ·  $ms", trailing = export) else EngineSays(Lane.CALM, count, ms, trailing = export)
    var look by rememberSaveable { mutableStateOf<Look?>(null) }
    val shown = look?.takeIf { it in a.looks } ?: a.looks.first()
    HejjeCard(Modifier.padding(top = 8.dp).fillMaxWidth(), padding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 4.dp)) {
            Segments(a.looks.map { stringResource(nameOf(it)) }, a.looks.indexOf(shown), fill = false) { i -> haptics.tick(); look = a.looks[i] }
        }
        when (shown) {
            Look.NUMBERS -> Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) { AnswerNumbers(a, onFollow) }
            Look.CHART -> Column(Modifier.padding(16.dp)) { AnswerChart(a, onFollow) }
            Look.MAP -> Column(Modifier.clickable(onClick = onMap)) { PointsPreview(a.text, a.rows) }
            else -> {
                FirstRows(a, shown, f, onFollow)
                if (a.rows.size > shownInChat(shown)) TextAction(onClick = { onAll(shown) }, Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                    Text(stringResource(R.string.analyse_show_all, a.rows.size))
                }
            }
        }
    }
    Unread(all)
}

/** What the answer does not hold because it could not be read: said also when nothing was found. */
@Composable
fun Unread(all: AnalyseState) {
    if (all.unread > 0) Text(pluralStringResource(R.plurals.analyse_note_unread, all.unread, all.unread), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Where a query is written, at the bottom as in any chat. [large]: over the whole page, for long ones. */
@Composable
private fun Writer(
    modifier: Modifier, field: TextFieldValue, bad: String?, large: Boolean, typing: Boolean, asking: Boolean, undo: (() -> Unit)?, redo: (() -> Unit)?,
    onChange: (TextFieldValue) -> Unit, onFocus: (Boolean) -> Unit, onLarge: () -> Unit, onSchema: () -> Unit, onSpot: () -> Unit, onSend: () -> Unit, onStop: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier.padding(horizontal = 12.dp).padding(top = 4.dp, bottom = 12.dp).fillMaxWidth(), shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp)) {
            SqlEditor(
                field, onChange, bad, onFocus, (if (large) Modifier.weight(1f) else Modifier).padding(end = 12.dp),
                min = 24.dp, max = if (large) 2_000.dp else 168.dp,
            )
            val words = @Composable { m: Modifier ->
                Row(m.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    TextAction(onSchema, Modifier.offsetStart(), contentPadding = PaddingValues(horizontal = 10.dp)) { Text(stringResource(R.string.query_schema)) }
                    TextAction(onSpot, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(stringResource(R.string.analyse_near)) }
                }
            }
            // With large letters the two words have a row of their own, once there are more buttons beside them.
            val narrow = LocalConfiguration.current.let { it.screenWidthDp / it.fontScale < 340 } && field.text.isNotEmpty()
            if (narrow) words(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (narrow) Spacer(Modifier.weight(1f)) else words(Modifier.weight(1f))
                if (typing || redo != null || undo != null && field.text.isNotEmpty()) {
                    IconButton({ undo?.invoke() }, enabled = undo != null) { Icon(HejjeIcons.Undo, stringResource(R.string.query_undo), Modifier.size(20.dp)) }
                    if (redo != null) IconButton(redo) { Icon(HejjeIcons.Undo, stringResource(R.string.query_redo), Modifier.size(20.dp).graphicsLayer { scaleX = -1f }) }
                }
                if (large || field.text.count { it == '\n' } >= 5) IconButton(onLarge) { Icon(if (large) HejjeIcons.ChevronDown else HejjeIcons.Expand, stringResource(if (large) R.string.ask_smaller else R.string.ask_larger), Modifier.size(20.dp), tint = muted) }
                FilledIconButton(
                    if (asking) onStop else onSend, enabled = asking || field.text.isNotBlank(),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = LocalPalette.current.accent, contentColor = LocalPalette.current.onAccent),
                ) { Icon(if (asking) HejjeIcons.Stop else HejjeIcons.Send, stringResource(if (asking) R.string.query_stop else R.string.ask_send)) }
            }
        }
    }
}

/** Its text, not its touch area, starts where the query does. */
private fun Modifier.offsetStart(): Modifier = this.then(Modifier.graphicsLayer { translationX = -10.dp.toPx() })
