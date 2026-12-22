package com.canis.hejje.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.domain.DrivenRoads
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.Period
import com.canis.hejje.domain.PeriodKind
import com.canis.hejje.domain.PrivacyZones
import com.canis.hejje.domain.Simplifier
import com.canis.hejje.domain.Zone
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.PullSheet
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.detail.Headline
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.stretch.StretchMap
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.Palette
import com.canis.hejje.ui.trips.TripCard
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The drives' lines, read from the phone once and kept while they stay the same: Insights and the roads page share them. */
class RoadLines(private val container: AppContainer) {
    private val lock = Mutex()
    private var kept: Pair<Any, List<DrivenRoads.Drive>>? = null

    /** Newest first, as [trips] are; without the private places the maps hide. */
    suspend fun of(trips: List<TripWithTags>): List<DrivenRoads.Drive> = lock.withLock {
        val hidden = if (container.settings.current.zonesInApp) container.db.zones().all().filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) } else emptyList()
        val key = trips.map { listOf(it.trip.id, it.trip.startTime, it.trip.endTime, it.trip.distanceM) } to hidden.map { listOf(it.lat, it.lon, it.radiusM) }
        kept?.takeIf { it.first == key }?.second ?: withContext(Dispatchers.Default) {
            container.trips.tracks().map { t ->
                DrivenRoads.Drive(t.tripId, t.segments.flatMap { PrivacyZones.trim(it.data.route, hidden) }.filter { it.size > 1 }.map { line(it.lat, it.lon) })
            }
        }.also { kept = key to it }
    }

    /** A line kept for all drives at once: only the points that give it its shape, within a few metres. */
    private fun line(lat: DoubleArray, lon: DoubleArray): DrivenRoads.Line {
        val keep = Simplifier.simplify(DoubleArray(lat.size) { Geo.x(lon[it], lon[0], lat[0]) }, DoubleArray(lat.size) { Geo.y(lat[it], lat[0]) }, 3.0)
        return DrivenRoads.Line(DoubleArray(keep.size) { lat[keep[it]] }, DoubleArray(keep.size) { lon[keep[it]] })
    }

    /** The roads of the drives with [ids], and those drives. */
    suspend fun roads(trips: List<TripWithTags>, ids: Set<Long>): Driven {
        val drives = of(trips).filter { it.id in ids }
        return withContext(Dispatchers.Default) { Driven(DrivenRoads.of(drives) { ensureActive() }, drives) }
    }
}

class Driven(val roads: DrivenRoads.Roads, val drives: List<DrivenRoads.Drive>)

/** Roads by how often they were driven: pale, the accent, and its strong shade. */
internal fun roadColor(palette: Palette, level: Int): Color = when (level) {
    0 -> lerp(palette.mapBackground, palette.accent, 0.5f)
    1 -> palette.accent
    else -> palette.accentText
}

internal val ROAD_DP = floatArrayOf(2.5f, 3.5f, 5f)

/**
 * All roads driven in the chosen time, on a card that opens their map. Drawn plainly, without a map
 * under it: that would be heavy inside a page that scrolls.
 */
@Composable
internal fun RoadsCard(driven: Driven?, f: Formatter, onOpen: () -> Unit) {
    val palette = LocalPalette.current
    HejjeCard(Modifier.fillMaxWidth(), onClick = onOpen, padding = PaddingValues(0.dp)) {
        Canvas(Modifier.fillMaxWidth().height(184.dp).clipToBounds()) {
            drawRect(palette.mapBackground)
            val roads = driven?.roads?.roads.orEmpty()
            if (roads.isEmpty()) return@Canvas
            val south = roads.minOf { it.lat.min() }; val north = roads.maxOf { it.lat.max() }
            val west = roads.minOf { it.lon.min() }; val east = roads.maxOf { it.lon.max() }
            val lat0 = (south + north) / 2; val lon0 = (west + east) / 2
            val pad = 24.dp.toPx()
            val scale = min((size.width - 2 * pad) / max(200.0, Geo.x(east, lon0, lat0) - Geo.x(west, lon0, lat0)), (size.height - 2 * pad) / max(200.0, Geo.y(north, lat0) - Geo.y(south, lat0)))
            for (r in roads) {
                val path = Path()
                var last = Offset.Unspecified
                for (i in r.lat.indices) {
                    val p = Offset((size.width / 2 + Geo.x(r.lon[i], lon0, lat0) * scale).toFloat(), (size.height / 2 - Geo.y(r.lat[i], lat0) * scale).toFloat())
                    // Points closer than a pixel or so add nothing here.
                    if (i == 0) path.moveTo(p.x, p.y) else if (i < r.lat.size - 1 && (p - last).getDistance() < 1.5f) continue else path.lineTo(p.x, p.y)
                    last = p
                }
                drawPath(path, roadColor(palette, r.level), style = Stroke(ROAD_DP[r.level].dp.toPx() * 0.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.roads_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    driven?.let { stringResource(R.string.roads_of, f.distance(it.roads.meters)) } ?: stringResource(R.string.roads_drawing),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(HejjeIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

class RoadsViewModel(private val container: AppContainer) : ViewModel() {
    val state: StateFlow<InsightsState> = combine(container.trips.trips, container.settings.data, container.db.zones().observe()) { trips, settings, zones ->
        InsightsState(false, tripSummaries(trips, settings, zones), trips, settings)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InsightsState())

    suspend fun roads(trips: List<TripWithTags>, ids: Set<Long>) = container.roadLines.roads(trips, ids)
}

/**
 * Every road driven, on the trip page's sheet over the map: stronger the more often it was driven. A tap
 * on a road lists the drives that took it.
 */
@Composable
fun RoadsScreen(startKind: PeriodKind, startBack: Int, startWho: String, onBack: () -> Unit, onTrip: (Long) -> Unit) {
    val vm = hejjeViewModel { RoadsViewModel(it) }
    val all by vm.state.collectAsStateWithLifecycle()
    var kind by rememberSaveable { mutableStateOf(startKind) }
    var back by rememberSaveable { mutableIntStateOf(startBack) }
    var who by rememberSaveable { mutableStateOf(startWho) }
    val state = remember(all, who) { all.only(who) }
    val f = rememberFormatter(state.settings.miles)
    val haptics = rememberHaptics()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val days = remember(state) { state.summaries.associate { it.id to Insights.dayOf(it.start, zone) } }
    val first = remember(days) { days.values.minOrNull() }
    val period = Period.of(kind, today, back, first)
    val canGoBack = kind != PeriodKind.ALL && Period.of(kind, today, back + 1, first).to >= (first ?: today)
    val ids = remember(days, period) { days.filterValues { it in period }.keys }
    var driven by remember { mutableStateOf<Driven?>(null) }
    val centre = remember { MapCentre() }
    var spot by remember { mutableStateOf<DrivenRoads.Spot?>(null) }
    var shown by remember { mutableStateOf<Set<Long>?>(null) }
    LaunchedEffect(all.trips, all.loading, ids) {
        if (all.loading) return@LaunchedEffect
        driven = vm.roads(all.trips, ids)
        // Other drives: the map goes to them, unlike when one of these was only renamed.
        if (shown != ids) { spot = null; if (shown != null) centre.recentre() }
        shown = ids
    }
    val lines = remember(driven) { driven?.roads?.roads.orEmpty().map { MapRoute(it.lat, it.lon, FloatArray(it.lat.size)) } }
    val levels = remember(driven) { driven?.roads?.roads.orEmpty().map { it.level } }
    val sheet = rememberPullSheet()
    val list = rememberLazyListState()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    SheetPage(
        sheet, list, onBack, centre,
        map = { frame ->
            StretchMap(
                lines = lines, often = levels, frame = lines, a = null, b = null, stretch = null, centre = centre,
                onTap = { lat, lon, reach ->
                    val d = driven
                    if (d != null) {
                        spot = DrivenRoads.touch(lat, lon, reach, d.roads, d.drives)
                        if (spot != null) { haptics.tick(); if (sheet.rest == PullSheet.Stop.DOWN) sheet.go(PullSheet.Stop.MIDDLE) }
                    }
                },
                modifier = Modifier.fillMaxSize(), description = stringResource(R.string.roads_map_description), size = frame,
                highlight = spot?.let { it.lat to it.lon },
            )
            if (driven == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        },
        more = R.string.roads_more,
        head = {
            val d = driven
            Column(Modifier.padding(bottom = 16.dp)) {
                Headline(
                    if (d == null) stringResource(R.string.roads_title) else stringResource(R.string.roads_of, f.distance(d.roads.meters)),
                    periodLabel(period, today) + "  ·  " + pluralStringResource(R.plurals.stretch_drives, ids.size, ids.size),
                )
            }
        },
    ) {
        item(key = "period") {
            PeriodPicker(
                kind, period, today, canGoBack, Modifier.padding(bottom = 8.dp), sinceToo = false,
                onKind = { haptics.tick(); kind = it; back = 0 }, onBack = { haptics.tick(); back++ }, onForward = { haptics.tick(); back-- },
            )
        }
        item(key = "who") { WhoChips(all, who, 0.dp) { haptics.tick(); who = it } }
        val touched = spot
        if (touched != null) {
            item(key = "spot") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(stringResource(R.string.roads_here), Modifier.weight(1f))
                    Text(
                        stringResource(R.string.roads_clear), Modifier.padding(top = 18.dp).clickable { haptics.tick(); spot = null }.padding(vertical = 10.dp),
                        style = MaterialTheme.typography.labelLarge, color = LocalPalette.current.accentText,
                    )
                }
                Text(pluralStringResource(R.plurals.stretch_drives, touched.drives.size, touched.drives.size), style = MaterialTheme.typography.titleLarge)
            }
            items(touched.drives.mapNotNull { id -> all.trips.firstOrNull { it.trip.id == id } }, key = { "trip-${it.trip.id}" }) { t ->
                TripCard(t, f, Modifier.padding(top = 8.dp)) { onTrip(t.trip.id) }
            }
        }
        val d = driven
        if (d != null) item(key = "often") {
            SectionTitle(stringResource(R.string.roads_often))
            if (d.roads.meters <= 0) Text(stringResource(R.string.roads_none), style = MaterialTheme.typography.bodyMedium, color = muted)
            else {
                listOf(R.string.roads_often_many, R.string.roads_often_few, R.string.roads_often_once).forEachIndexed { i, label ->
                    val m = d.roads.meters(2 - i)
                    if (m > 0) OftenRow(stringResource(label), f.distance(m), (m / d.roads.meters).toFloat(), roadColor(LocalPalette.current, 2 - i))
                }
                Text(stringResource(R.string.roads_hint), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
            }
        }
    }
}

/** How much road was driven that often; its bar is the key to the map's colours. */
@Composable
private fun OftenRow(title: String, value: String, share: Float, color: Color) {
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {}) {
        Row(Modifier.fillMaxWidth()) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(
            Modifier.padding(top = 6.dp).fillMaxWidth().height(8.dp).drawBehind {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = r)
                if (share > 0) drawRoundRect(color, size = Size(max(size.height, size.width * share), size.height), cornerRadius = r)
            },
        )
    }
}
