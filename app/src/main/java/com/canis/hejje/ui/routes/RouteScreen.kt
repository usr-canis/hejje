package com.canis.hejje.ui.routes

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.RouteBook
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.RouteRoad
import com.canis.hejje.domain.Usual
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.InfoTitle
import com.canis.hejje.ui.components.LinkRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.RowOf
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.Segments
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.SheetTitle
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.components.together
import com.canis.hejje.ui.detail.dayOf
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.map.OverlayButton
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.stretch.AllDrives
import com.canis.hejje.ui.stretch.ByHour
import com.canis.hejje.ui.stretch.ByMonth
import com.canis.hejje.ui.stretch.ChartDrive
import com.canis.hejje.ui.stretch.StretchMap
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * One route: every road taken between its two ends, each with its own distance, time and figures, never mixed, and every drive.
 * With [mine] it is looked at from the trip [tripId]: that trip's road first, and that trip marked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteScreen(tripId: Long, mine: Boolean, onBack: () -> Unit, onTrip: (Long) -> Unit) {
    val vm = hejjeViewModel(key = "route-$tripId-$mine") { RouteViewModel(it, tripId, mine) }
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    val f = rememberFormatter(settings.miles)
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    val scope = rememberCoroutineScope()
    val open: (Long) -> Unit = { haptics.tick(); onTrip(it) }
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var marking by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    val shown = state.shown
    val route = shown?.route
    val at = chosen.coerceIn(0, (route?.roads?.size ?: 1).coerceAtLeast(1) - 1)
    val road = route?.roads?.getOrNull(at)
    // Its road is drawn strong, the others it could be compared with pale.
    val line = remember(state.lines, at) { state.lines.getOrNull(at)?.let(::joined) }
    val others = remember(state.lines, at) { state.lines.filterIndexed { i, _ -> i != at }.flatten() + state.lines.getOrNull(at).orEmpty() }
    val frame = remember(state.lines) { state.lines.flatten() }
    val centre = remember { MapCentre() }
    val title = shown?.title(f).orEmpty()
    SheetPage(
        rememberPullSheet(), rememberLazyListState(), onBack, centre, more = R.string.route_more,
        map = { size ->
            StretchMap(
                lines = others, frame = frame, a = line?.takeIf { it.size > 0 }?.let { it.lat.first() to it.lon.first() }, b = line?.takeIf { it.size > 0 }?.let { it.lat.last() to it.lon.last() },
                stretch = line, onTap = { _, _, _ -> }, modifier = Modifier.fillMaxSize(), description = stringResource(R.string.route_map, title), size = size, centre = centre, fixed = true, loading = state.loading,
            )
            if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
        },
        end = {
            if (route != null) Box {
                OverlayButton(HejjeIcons.More, stringResource(R.string.action_more)) { haptics.tick(); menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    @Composable
                    fun entry(text: Int, action: () -> Unit) = DropdownMenuItem(text = { Text(stringResource(text)) }, onClick = { menu = false; action() })
                    val gone = stringResource(R.string.route_unmarked)
                    val away = stringResource(R.string.route_hidden_done)
                    val again = stringResource(R.string.route_shown_done)
                    if (!route.marked) entry(R.string.route_mark) { marking = true }
                    entry(R.string.segment_rename) { naming = true }
                    if (route.marked) entry(R.string.route_unmark) { scope.launch { val back = vm.book.unmark(route); undo.offer(gone) { back() } } }
                    entry(if (route.hidden) R.string.route_show else R.string.route_hide) { scope.launch { val back = vm.book.hide(route, !route.hidden); undo.offer(if (route.hidden) again else away) { back() } } }
                }
            }
        },
        head = {
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            if (route != null && route.drives.isNotEmpty()) {
                val zone = ZoneId.systemDefault()
                val days = remember(route) { route.drives.map { Insights.dayOf(it.start, zone) }.toSet().size }
                val n = route.drives.size
                Text(
                    if (n == 1) f.dayOf(route.drives[0].start) else stringResource(R.string.route_since, pluralStringResource(R.plurals.stretch_drives, n, n), pluralStringResource(R.plurals.route_days, days, days), f.dayOf(route.drives.last().start).together()),
                    Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) {
        if (shown == null || route == null || road == null) {
            if (!state.loading) item(key = "none") { EmptyState(stringResource(R.string.route_no_drives)) }
            return@SheetPage
        }
        val several = route.roads.size > 1
        if (several) item(key = "roads") {
            val names = route.roads.indices.map { shown.road(it) }
            // Two fit side by side; more are pushed along.
            if (names.size == 2) Segments(names, at, Modifier.fillMaxWidth().padding(top = 16.dp)) { haptics.tick(); chosen = it }
            else Row(Modifier.fillMaxWidth().padding(top = 16.dp).horizontalScroll(rememberScrollState())) { Segments(names, at, fill = false) { haptics.tick(); chosen = it } }
        }
        item(key = "figures") { RoadFigures(road, f) }
        if (several) item(key = "beside") {
            InfoTitle(stringResource(R.string.route_beside), stringResource(R.string.route_beside_note), Modifier.padding(top = 14.dp))
            Beside(shown, f)
        }
        val drives = road.whole.map { ChartDrive(it.start, it.time.totalMs, mine && it.id == tripId) }
        if (drives.size >= Usual.USUAL_FROM) item(key = "times") {
            InfoTitle(stringResource(R.string.times_all), null, Modifier.padding(top = 14.dp), reading = if (several) shown.road(at) else null)
            AllDrives(drives, road.usualMs!!, f, Usual.SAME_TRIP_MS, f::duration) { i -> open(road.whole[i].id) }
            SectionTitle(stringResource(R.string.times_by_hour))
            ByHour(drives, f::duration)
            SectionTitle(stringResource(R.string.times_by_month))
            ByMonth(drives, f::duration)
        }
        item(key = "all") { SectionTitle(stringResource(R.string.stretch_each)) }
        itemsIndexed(road.drives, key = { _, d -> d.id }) { i, d ->
            RowOf(i, road.drives.size, 0.dp) {
                LinkRow(
                    f.dayOf(d.start) + ", " + f.time(d.start),
                    listOfNotNull(
                        f.duration(d.time.totalMs), stringResource(R.string.similar_stood, f.duration(d.time.standingMs)), if (d.id in road.patchy) stringResource(R.string.route_gps_missing) else null,
                    ).joinToString(" · "), inset = 0.dp, end = if (mine && d.id == tripId) stringResource(R.string.usual_this) else null,
                ) { open(d.id) }
            }
        }
    }
    if (marking) MarkRoute(route?.drives?.firstOrNull { mine && it.id == tripId }?.id ?: road?.latest?.id ?: tripId, f) { marking = false }
    if (naming && route != null) {
        var name by rememberSaveable { mutableStateOf(title.take(RouteBook.NAME_MAX)) }
        ModalBottomSheet(onDismissRequest = { naming = false }, containerColor = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(horizontal = ScreenPadding).padding(bottom = 24.dp)) {
                SheetTitle(stringResource(R.string.segment_rename), stringResource(R.string.route_rename_note), 0.dp)
                Field(name, { name = it.take(RouteBook.NAME_MAX) }, Modifier.fillMaxWidth().padding(top = 12.dp), singleLine = true)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextAction(onClick = { naming = false }) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    TextAction(onClick = { haptics.confirm(); if (name.trim() != title) scope.launch { vm.book.rename(route, name) }; naming = false }) { Text(stringResource(R.string.action_save)) }
                }
            }
        }
    }
}

/** How a road went: the usual time and what it rests on, then the figures of the middle drive. */
@Composable
private fun RoadFigures(r: RouteRoad, f: Formatter) {
    val colors = MaterialTheme.colorScheme
    val usual = r.whole.size >= Usual.USUAL_FROM
    Column(Modifier.padding(top = 16.dp)) {
        val ms = r.usualMs
        if (ms == null) { Text(stringResource(R.string.route_no_figures_long), style = MaterialTheme.typography.bodyLarge); return@Column }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp, 22.dp, 6.dp, 6.dp)).background(colors.primaryContainer).padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) {},
        ) {
            Text(stringResource(if (usual) R.string.stretch_typical else R.string.route_latest), style = MaterialTheme.typography.labelLarge, color = colors.onPrimaryContainer)
            Text(f.duration(if (usual) ms else r.whole.first().time.totalMs), style = MaterialTheme.typography.displaySmall, color = colors.onPrimaryContainer)
            Text(
                listOfNotNull(
                    r.distanceM?.let { f.distance(it) }, pluralStringResource(R.plurals.stretch_drives, r.whole.size, r.whole.size),
                    r.half?.let { stringResource(R.string.route_half, f.duration(it.first), f.duration(it.last)) },
                ).joinToString(" · ") { it.together() }, style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer,
            )
        }
        val times = r.whole.map { it.time.totalMs }
        StatRow(first = false, last = false) {
            StatTile(stringResource(R.string.stretch_fastest), f.duration(times.min()), Modifier.weight(1f))
            StatTile(stringResource(R.string.stretch_slowest), f.duration(times.max()), Modifier.weight(1f))
        }
        StatRow(first = false, last = false) {
            StatTile(stringResource(R.string.usual_standing), f.duration(r.standingMs ?: 0), Modifier.weight(1f))
            StatTile(stringResource(R.string.stat_avg_speed), r.speed?.let { f.speed(it) } ?: "–", Modifier.weight(1f))
        }
        StatRow(first = false) {
            r.fuel?.let { (v, unit, n) ->
                val name = stringResource(R.string.route_fuel)
                StatTile(if (n < r.whole.size) name + ", " + pluralStringResource(R.plurals.stretch_drives, n, n) else name, ObdFormat.fuel(v.toFloat(), unit), Modifier.weight(1f))
            }
            StatTile(stringResource(R.string.route_last), r.latest.let { f.dayOf(it.start) + " " + f.time(it.start) }, Modifier.weight(1f))
        }
        if (r.patchy.isNotEmpty()) Text(
            pluralStringResource(R.plurals.route_left_out, r.patchy.size, r.patchy.size), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
        )
    }
}

/** Every road's figures in a column of its own; with more than two they are pushed along beside their names. */
@Composable
private fun Beside(s: RouteShown, f: Formatter) {
    val roads = s.route.roads
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    @Composable
    fun line(label: String, head: Boolean = false, cell: @Composable (Int) -> String) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1.1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            val few = roads.size == 2
            Row(Modifier.weight(if (few) 2f else 1.9f).then(if (few) Modifier else Modifier.horizontalScroll(scroll)), verticalAlignment = Alignment.CenterVertically) {
                for (i in roads.indices) Text(
                    cell(i), (if (few) Modifier.weight(1f) else Modifier.width(104.dp)).padding(start = 8.dp, top = 8.dp, bottom = 8.dp), textAlign = TextAlign.End,
                    style = if (head) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall, color = if (head) colors.onSurfaceVariant else colors.onSurface,
                )
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
    Column {
        line("", true) { s.road(it) }
        line(stringResource(R.string.stat_distance)) { i -> roads[i].distanceM?.let { f.distance(it) } ?: "–" }
        line(stringResource(R.string.route_usual_time)) { i -> roads[i].usualMs?.let { f.duration(it) } ?: "–" }
        line(stringResource(R.string.usual_standing)) { i -> roads[i].standingMs?.let { f.duration(it) } ?: "–" }
        line(stringResource(R.string.stat_avg_speed)) { i -> roads[i].speed?.let { f.speed(it) } ?: "–" }
        if (roads.any { it.fuel != null }) line(stringResource(R.string.route_fuel)) { i -> roads[i].fuel?.let { ObdFormat.fuel(it.first.toFloat(), it.second) } ?: "–" }
        line(stringResource(R.string.route_drives)) { roads[it].n.toString() }
    }
}

/** The parts of one drive as one line where they meet; where they do not (a hidden place left out), the longest of them. */
internal fun joined(parts: List<MapRoute>): MapRoute? {
    val out = ArrayList<MutableList<MapRoute>>()
    for (p in parts) {
        val last = out.lastOrNull()?.last()
        if (last != null && Geo.distance(last.lat.last(), last.lon.last(), p.lat.first(), p.lon.first()) <= MEET_M) out.last() += p else out += mutableListOf(p)
    }
    return out.maxByOrNull { l -> l.sumOf { it.size } }?.let { l ->
        MapRoute(l.map { it.lat }.reduce(DoubleArray::plus), l.map { it.lon }.reduce(DoubleArray::plus), l.map { it.v }.reduce(FloatArray::plus))
    }
}

private const val MEET_M = 300.0
