package com.canis.hejje.ui.routes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.NamedPlace
import com.canis.hejje.domain.RouteRoad
import com.canis.hejje.domain.Usual
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.Chevron
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.InfoTitle
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.RouteThumb
import com.canis.hejje.ui.components.RowOf
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.together
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.insights.WhoChips
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.stretch.segmentTitle
import com.canis.hejje.ui.trips.tripTitle

/** What a route is called: the name it was given, else the places at its ends; a round trip also by where it goes. */
@Composable
internal fun RouteShown.title(f: Formatter, places: List<NamedPlace> = LocalPlaces.current): String {
    route.name?.let { return it }
    val ends = trip?.let { tripTitle(it, f, places) } ?: return stringResource(R.string.route_unnamed)
    return when {
        !route.round -> ends
        via != null -> stringResource(R.string.route_round_via, ends, via)
        else -> stringResource(R.string.route_round, ends)
    }
}

/** What one of its roads is called; those nothing is known about are counted. */
@Composable
internal fun RouteShown.road(i: Int): String = names.getOrNull(i)?.let { if (it.road) it.text else stringResource(R.string.similar_via, it.text) } ?: stringResource(R.string.route_road, i + 1)

/** "22.4 km · usually 46 min", or what the latest took while there are too few to speak of a usual time. */
@Composable
private fun figures(r: RouteRoad, f: Formatter): String {
    val m = r.distanceM; val ms = r.usualMs
    if (m == null || ms == null) return stringResource(R.string.route_no_figures)
    val time = if (r.whole.size >= Usual.USUAL_FROM) stringResource(R.string.similar_usually, f.duration(ms)) else stringResource(R.string.route_latest_took, f.duration(r.whole.first().time.totalMs))
    return stringResource(R.string.usual_joined, f.distance(m).together(), time.together())
}

/** The routes driven again and again, those the person marked, and their segments: roads one repeats. What was driven, and no advice. */
@Composable
fun RoutesScreen(onRoute: (tripId: Long) -> Unit, onNewSegment: () -> Unit, onSegment: (Long) -> Unit, onFound: (points: DoubleArray, name: String) -> Unit) {
    val vm = hejjeViewModel { RoutesViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val segments by vm.segments.collectAsStateWithLifecycle()
    val found by vm.found.collectAsStateWithLifecycle()
    val used by vm.used.collectAsStateWithLifecycle()
    val who by vm.who.collectAsStateWithLifecycle()
    val settings by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    val f = rememberFormatter(settings.miles)
    val haptics = rememberHaptics()
    var choosing by rememberSaveable { mutableStateOf(false) }
    var marking by rememberSaveable { mutableStateOf<Long?>(null) }
    var old by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        HejjeTopBar(stringResource(R.string.routes_title), titleStyle = MaterialTheme.typography.headlineMedium)
        if (state.none) { EmptyState(stringResource(R.string.routes_none_yet)); return@Column }
        @Composable
        fun row(r: RouteShown) = ListRow(
            r.title(f),
            listOfNotNull(
                r.route.roads.firstOrNull()?.let { figures(it, f) } ?: stringResource(R.string.route_no_drives),
                listOfNotNull(
                    r.route.roads.takeIf { it.size > 1 }?.let { roads ->
                        val shown = roads.take(ROADS).mapIndexed { i, road -> stringResource(R.string.route_road_drives, r.road(i), pluralStringResource(R.plurals.stretch_drives, road.n, road.n).together()) }
                        (shown + listOfNotNull((roads.size - ROADS).takeIf { it > 0 }?.let { n -> pluralStringResource(R.plurals.route_roads_more, n, n) })).joinToString(", ")
                    } ?: r.route.drives.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.stretch_drives, it, it) },
                    if (r.route.marked) stringResource(R.string.route_marked) else null,
                ).joinToString(" · ").takeIf { it.isNotEmpty() },
            ).joinToString("\n"),
            { r.trip?.let { RouteThumb(it.thumb, Modifier.size(48.dp), back = if (r.route.marked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) } ?: ShapeMark(HejjeIcons.Path, size = 48.dp) }, inset = 0.dp, lines = 5,
            end = if (r.trip != null) ({ Chevron() }) else null, onClick = r.trip?.let { t -> { haptics.tick(); onRoute(t.id) } },
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp)) {
            item(key = "count") {
                Text(
                    listOfNotNull(
                        if (state.loading) null else pluralStringResource(R.plurals.route_count, state.routes.size, state.routes.size),
                        segments.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.segment_count, it, it) },
                    ).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                InfoTitle(stringResource(R.string.routes_section), stringResource(R.string.routes_note))
                if (state.loading) Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else if (state.routes.isEmpty()) Text(stringResource(R.string.routes_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            itemsIndexed(state.routes) { i, r -> RowOf(i, state.routes.size, 0.dp) { row(r) } }
            item(key = "mark") {
                MainButton({ haptics.tick(); choosing = true }, Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    Icon(HejjeIcons.Plus, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.route_mark_trip))
                }
            }
            item(key = "segments") {
                SectionTitle(stringResource(R.string.segments_title))
                Text(
                    stringResource(if (segments.isEmpty() && found.isEmpty()) R.string.segments_empty else R.string.segments_about), Modifier.padding(bottom = 16.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                WhoChips(used.first, used.second, settings, who, 0.dp) { haptics.tick(); vm.who.value = it }
            }
            itemsIndexed(segments, key = { _, s -> "s-${s.id}" }) { i, s -> RowOf(i, segments.size, 0.dp) { SegmentRow(true, s.name, s.distanceM, s.drives, s.typicalMs, s.bestMs, f) { haptics.tick(); onSegment(s.id) } } }
            if (found.isNotEmpty()) item(key = "suggested") { InfoTitle(stringResource(R.string.segments_found), null, reading = stringResource(R.string.segments_found_when)) }
            itemsIndexed(found) { i, s ->
                val title = segmentTitle(s.from, s.to) ?: stringResource(R.string.segment_untitled, s.number)
                RowOf(i, found.size, 0.dp) { SegmentRow(false, title, s.distanceM, s.drives, s.typicalMs, s.bestMs, f) { haptics.tick(); onFound(s.points, title) } }
            }
            item(key = "new") { TonalButton({ haptics.tick(); onNewSegment() }, Modifier.fillMaxWidth().padding(top = 16.dp)) { Text(stringResource(R.string.segments_new)) } }
            if (state.hidden.isNotEmpty()) {
                val n = state.hidden.size + 1
                item(key = "hidden") {
                    Spacer(Modifier.size(28.dp))
                    RowOf(0, if (old) n else 1, 0.dp) {
                        ListRow(
                            stringResource(R.string.routes_hidden), pluralStringResource(R.plurals.route_count, n - 1, n - 1), inset = 0.dp,
                            end = { Icon(HejjeIcons.ChevronRight, null, Modifier.size(20.dp).then(if (old) Modifier.rotated() else Modifier), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                        ) { haptics.tick(); old = !old }
                    }
                }
                if (old) itemsIndexed(state.hidden) { i, r -> RowOf(i + 1, n, 0.dp) { row(r) } }
            }
        }
    }
    if (choosing) ChooseTrip(f, onDismiss = { choosing = false }) { choosing = false; marking = it }
    marking?.let { id -> MarkRoute(id, f) { marking = null } }
}

/** So many roads are named in a row of the list; the page has all of them. */
private const val ROADS = 2

private fun Modifier.rotated() = graphicsLayer { rotationZ = 90f }

/** A segment that was kept, with the star, or one that was found; how long it is, how often it was driven and the usual time. */
@Composable
private fun SegmentRow(kept: Boolean, name: String, distanceM: Double?, drives: Int, typicalMs: Long?, bestMs: Long?, f: Formatter, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    ListRow(
        name,
        listOf(
            listOfNotNull(distanceM?.let { f.distance(it) }, typicalMs?.let { stringResource(R.string.segment_usual, f.exact(it)) }),
            listOfNotNull(pluralStringResource(R.plurals.stretch_drives, drives, drives), bestMs?.let { stringResource(R.string.segment_best, f.exact(it)) }),
        ).filter { it.isNotEmpty() }.joinToString("\n") { l -> l.joinToString(" · ") { it.together() } },
        { if (kept) ShapeMark(HejjeIcons.Star, back = c.secondaryContainer, ink = c.onSecondaryContainer) else ShapeMark(HejjeIcons.Path) },
        inset = 0.dp, end = { Chevron() }, onClick = onClick,
    )
}
