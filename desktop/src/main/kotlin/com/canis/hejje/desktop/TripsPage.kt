package com.canis.hejje.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.components.CardShape
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.Pick
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.Wordmark
import com.canis.hejje.ui.trips.TripCard
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

/** What is searched for and where the list stands: kept while another page or a trip is open. */
class TripsMemory {
    var filter by mutableStateOf(Filter(twins = false))
    var searching by mutableStateOf(false)
    /** The last Ctrl+F that was answered. */
    var searches = 0
    val rows = mutableStateListOf<TripRow>()
    var total by mutableStateOf<Int?>(null)
    var all by mutableStateOf(0)
    val list = LazyListState()
}

/** The Android app's Trips tab: the state of the backup, the tags, then each day's trips. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TripsList(memory: TripsMemory, desk: Desk, state: Desk.State, keys: Keys, searches: Int, chosen: String?, onSync: () -> Unit, open: (String) -> Unit) {
    val container = LocalContainer.current
    val settings by container.settings.data.collectAsState()
    val f = rememberFormatter(settings.miles)
    var filter by memory::filter
    var searching by memory::searching
    var total by memory::total
    var all by memory::all
    val rows = memory.rows
    val list = memory.list
    val focus = remember { FocusRequester() }
    val lib = desk.library
    val scope = rememberCoroutineScope()
    val tags by loaded(lib, state.version) { lib.usedTags() }
    LaunchedEffect(searches) { if (searches > memory.searches) { memory.searches = searches; searching = true; delay(50); runCatching { focus.requestFocus() } } }
    val now by rememberUpdatedState(chosen)
    LaunchedEffect(filter, state.version) {
        // Typing is one search, not one for each letter.
        if (total != null) delay(120)
        val (n, page) = withContext(Dispatchers.IO) { all = lib.count(Filter(twins = false)); lib.count(filter) to lib.trips(filter, maxOf(Library.PAGE, rows.size)) }
        total = n; rows.clear(); rows += page
    }
    LaunchedEffect(filter) {
        var asked = 0
        snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) to rows.size }.collect { (last, size) ->
            if (size >= Library.PAGE && last > size - 20 && size > asked && size < (total ?: 0)) {
                asked = size
                val more = withContext(Dispatchers.IO) { lib.trips(filter, Library.PAGE, size) }
                val known = rows.mapTo(HashSet()) { it.id }
                rows += more.filter { it.id !in known }
            }
        }
    }
    val days = rows.groupBy { dayOf(it.start) }
    keys.step = { d ->
        val i = rows.indexOfFirst { it.id == now } + d
        if (i in rows.indices) {
            open(rows[i].id)
            // The card and the tags come first, and each day has a heading.
            scope.launch { list.animateScrollToItem((i + days.keys.toList().indexOf(dayOf(rows[i].start)) + 1).coerceAtLeast(0)) }
        }
        true
    }
    Column(Modifier.fillMaxSize()) {
        if (searching) Search(desk, state, filter, focus, close = { searching = false; filter = Filter(twins = false) }) { filter = it }
        else Row(Modifier.fillMaxWidth().height(56.dp).padding(start = ScreenPadding, end = ScreenPadding - 12.dp), Arrangement.End, Alignment.CenterVertically) {
            IconButton({ searching = true; scope.launch { delay(50); runCatching { focus.requestFocus() } } }) { Icon(HejjeIcons.Search, stringResource(R.string.action_search)) }
        }
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 24.dp)) {
                if (!searching) {
                    item(key = "top") { SyncCard(state, f, onSync) { keys.sync() } }
                    val names = tags.orEmpty()
                    if (names.isNotEmpty()) item(key = "tags") {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding).padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
                            for (t in names) Chip(filter.tag == t, t) { filter = filter.copy(tag = if (filter.tag == t) null else t) }
                        }
                    }
                }
                if (total == 0) item(key = "empty") {
                    if (state.busy != null && all == 0) EmptyState("Fetching your trips from GitHub…")
                    else if (all > 0) EmptyState(stringResource(R.string.trips_no_match))
                    else if (!state.connected) EmptyState("Connect the GitHub repository your phones back up to, and your trips appear here.") { Button(onSync) { Text("Connect") } }
                    else EmptyState(state.error ?: "No trips in the repository yet. Back up from a phone, then sync.")
                }
                days.entries.forEachIndexed { index, (day, trips) ->
                    stickyHeader(key = "day-$day") {
                        Row(
                            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = ScreenPadding).padding(top = if (index == 0) 12.dp else 24.dp, bottom = 10.dp),
                            Arrangement.SpaceBetween,
                        ) {
                            Text(f.dayLabel(day, LocalDate.now()), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                            Text(f.distance(trips.sumOf { it.distanceM }), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    trips.forEachIndexed { i, t -> item(key = t.id) {
                        // The one open beside the list has the accent's edge.
                        val on = if (t.id == chosen) Modifier.border(2.dp, LocalPalette.current.accent, CardShape) else Modifier
                        TripCard(t.item, f, Modifier.padding(horizontal = ScreenPadding).padding(top = if (i == 0) 0.dp else 3.dp).then(on), settings.fuelUnit(t.vehicle, t.start), first = i == 0 || t.id == chosen, last = i == trips.lastIndex || t.id == chosen) { open(t.id) }
                    } }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

/** The card at the top of the Android app's Trips tab. Where the phone has the parked car, this has the sync. */
@Composable
private fun SyncCard(state: Desk.State, f: Formatter, more: () -> Unit, sync: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    Column(
        Modifier.padding(horizontal = ScreenPadding).padding(top = 8.dp, bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.primaryContainer).padding(20.dp),
    ) {
        Wordmark(TextStyle(fontSize = 28.sp, color = ink), LocalPalette.current.accentText)
        Row(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = more).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(syncLine(state, f), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = if (state.error != null && !state.offline) MaterialTheme.colorScheme.error else ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp), tint = ink)
        }
        Button(if (state.connected) sync else more, Modifier.padding(top = 8.dp).fillMaxWidth().height(48.dp), enabled = state.busy == null) {
            Text(if (!state.connected) "Connect to GitHub" else stringResource(if (state.busy == null) R.string.github_sync_now else R.string.github_syncing), style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** The state of the backup in a few words. */
@Composable
internal fun syncLine(s: Desk.State, f: Formatter): String = when {
    !s.connected -> "Not connected"
    s.busy != null -> if (s.left > 0) "${s.busy}, ${s.left} trips to come" else s.busy + "…"
    s.offline -> "Offline"
    s.error != null -> s.error
    s.waiting > 0 -> "${s.waiting} ${if (s.waiting == 1) "edit" else "edits"} to send"
    s.verified > 0 -> stringResource(R.string.github_up_to_date) + " · " + f.relative(s.verified, System.currentTimeMillis())
    else -> stringResource(R.string.github_never)
}

@Composable
internal fun Chip(on: Boolean, text: String, click: () -> Unit) = Pick(on, click, { Text(text, maxLines = 1) })

/** A chip that opens a list to choose one from. */
@Composable
private fun <T> Choice(label: String, now: T?, all: List<Pair<T, String>>, pick: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Chip(now != null, all.firstOrNull { it.first == now }?.second ?: label) { open = true }
        DropdownMenu(open, { open = false }) {
            if (now != null) DropdownMenuItem({ Text("Any") }, { pick(null); open = false })
            if (all.isEmpty()) DropdownMenuItem({ Text("None yet") }, { open = false }, enabled = false)
            for ((v, name) in all) DropdownMenuItem({ Text(name) }, { pick(v); open = false })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Search(desk: Desk, state: Desk.State, f: Filter, focus: FocusRequester, close: () -> Unit, change: (Filter) -> Unit) {
    val lib = desk.library
    val lists by loaded(lib, state.version) { Triple(lib.devices().filter { it.trips > 0 }.map { it.id to it.name }, lib.usedTags().map { it to it }, lib.places().map { it.id to it.zone.name }) }
    var dates by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(onBack = close)
    Column(Modifier.padding(horizontal = ScreenPadding).padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
        Field(
            f.text, { change(f.copy(text = it)) }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("Search places, notes, tags") }, singleLine = true,
            leadingIcon = { Icon(HejjeIcons.Search, null) }, trailingIcon = { IconButton(close) { Icon(HejjeIcons.Close, "Close search") } },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(f.from != null || f.to != null, if (f.from == null && f.to == null) "Dates" else "${f.from ?: "…"} to ${f.to ?: "…"}") { dates = !dates }
            Choice("Place", f.place, lists?.third.orEmpty()) { change(f.copy(place = it)) }
            Choice("Tag", f.tag, lists?.second.orEmpty()) { change(f.copy(tag = it)) }
            // All that a device recorded, also what counts on another.
            Choice("Device", f.device, lists?.first.orEmpty()) { change(f.copy(device = it, twins = it != null)) }
        }
        if (dates) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateField("From", f.from, Modifier.weight(1f)) { change(f.copy(from = it)) }
            DateField("To", f.to, Modifier.weight(1f)) { change(f.copy(to = it)) }
        }
    }
}

@Composable
private fun DateField(label: String, now: LocalDate?, modifier: Modifier, set: (LocalDate?) -> Unit) {
    var text by remember(now) { mutableStateOf(now?.toString().orEmpty()) }
    val date = runCatching { LocalDate.parse(text.trim()) }.getOrNull()
    Field(text, { text = it; if (it.isBlank()) set(null) else runCatching { LocalDate.parse(it.trim()) }.getOrNull()?.let(set) }, modifier, label = { Text(label) }, placeholder = { Text("2026-12-31") }, singleLine = true, isError = text.isNotBlank() && date == null)
}
