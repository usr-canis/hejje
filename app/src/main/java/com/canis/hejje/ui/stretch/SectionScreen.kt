package com.canis.hejje.ui.stretch

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.PrivacyZones
import com.canis.hejje.domain.RouteShape
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.Timeline
import com.canis.hejje.domain.TimelineEntry
import com.canis.hejje.domain.TripEditor
import com.canis.hejje.domain.TripStats
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.Zone
import com.canis.hejje.obd.ObdStats
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.SpeedChart
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.detail.ChartSeries
import com.canis.hejje.ui.detail.ObdSections
import com.canis.hejje.ui.detail.StatsSections
import com.canis.hejje.ui.detail.TimelineNames
import com.canis.hejje.ui.detail.TripTimeline
import com.canis.hejje.ui.detail.faultCodes
import com.canis.hejje.ui.detail.timelineLookups
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.map.DriveSky
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapLook
import com.canis.hejje.ui.map.MapMarker
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.map.PartPicker
import com.canis.hejje.ui.map.StatusIcons
import com.canis.hejje.ui.map.TripMap
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.trips.tripTitle
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SectionState(
    val loading: Boolean = true,
    val trip: TripEntity? = null,
    val stats: TripStats? = null,
    val baro: Boolean = false,
    val chart: ChartSeries = ChartSeries.EMPTY,
    val routes: List<MapRoute> = emptyList(),
    val markers: List<MapMarker> = emptyList(),
    val settings: SettingsData = SettingsData(),
    val timeline: List<TimelineEntry> = emptyList(),
    /** RPM, fuel and engine figures of the part, when the OBD adapter was connected. */
    val obd: ObdStats? = null,
    /** What of the part was not measured. */
    val cover: com.canis.hejje.domain.Coverage? = null,
)

/** A loaded part, with what its map's light is worked out from. */
internal class LoadedSection(val state: SectionState, val part: List<Segment>, val hidden: List<Zone>)

/** The part of a trip between [from] and [to] (epoch ms), with the same stats as a whole trip. */
internal suspend fun loadSection(container: AppContainer, tripId: Long, from: Long, to: Long): LoadedSection {
    val trip = container.trips.trip(tripId)
    val segments = container.trips.segments(tripId)
    val settings = container.settings.current
    val hidden = if (settings.zonesInApp) {
        container.db.zones().all().filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) }
    } else emptyList()
    return withContext(Dispatchers.Default) {
        val part = TripEditor.trim(segments, from, to)
        if (part.isEmpty()) return@withContext LoadedSection(SectionState(loading = false, trip = trip, settings = settings), part, hidden)
        val computed = StatsCalculator.compute(part, container.trips.vehicleOf(trip?.vehicleId))
        // Measured between the two chosen points, so always against the straight line.
        val shape = RouteShape.of(part.map { it.data.route.lat to it.data.route.lon }, computed.distanceM, roundTrips = false)
        val routes = part.flatMap { s -> PrivacyZones.trim(s.data.route, hidden).map { MapRoute.of(it, null, s.data.profile.stepMs, start = s.start) } }.filter { it.size > 0 }
        val markers = buildList {
            routes.firstOrNull()?.let { add(MapMarker(it.lat.first(), it.lon.first(), 0)) }
            routes.lastOrNull()?.let { add(MapMarker(it.lat.last(), it.lon.last(), 1)) }
        }
        LoadedSection(
            SectionState(
                loading = false, trip = trip, stats = computed.copy(shape = shape), baro = part.any { it.data.baro },
                chart = ChartSeries.of(part), routes = routes, markers = markers, settings = settings,
                timeline = Timeline.of(part, computed.stops),
                obd = settings.car(trip?.vehicleId).let { car -> ObdStats.compute(part, car.rpmLimit, car.rpmTop) },
                cover = com.canis.hejje.domain.Coverage.of(part, runCatching { container.trips.raw(tripId) }.getOrDefault(emptyList())),
            ),
            part, hidden,
        )
    }
}

/** The part of one trip between [from] and [to] (epoch ms). */
class SectionViewModel(container: AppContainer, tripId: Long, from: Long, to: Long) : ViewModel() {
    private val _state = MutableStateFlow(SectionState(settings = container.settings.current))
    val state: StateFlow<SectionState> = _state

    /** The light that part of the drive had, for its map. */
    private val _sky = MutableStateFlow(DriveSky())
    val sky: StateFlow<DriveSky> = _sky

    /** Place names for the timeline's stops. */
    val timelineNames = TimelineNames(container.places, viewModelScope)

    init {
        viewModelScope.launch {
            val loaded = loadSection(container, tripId, from, to)
            _state.value = loaded.state
            val s = loaded.state.settings
            val trip = loaded.state.trip
            container.extras.observe(tripId, listOf(Extras.WEATHER, Extras.GROUND)).collectLatest { known ->
                DriveSky.of(loaded.part, loaded.hidden, known, trip?.startTime ?: from, trip?.endTime ?: to, s.mapWeather, s.mapLand).collect { _sky.value = it }
            }
        }
    }
}

@Composable
fun SectionScreen(tripId: Long, from: Long, to: Long, onBack: () -> Unit, onTrip: (Long) -> Unit) {
    val vm = hejjeViewModel(key = "section-$tripId-$from-$to") { SectionViewModel(it, tripId, from, to) }
    val state by vm.state.collectAsStateWithLifecycle()
    val f = rememberFormatter(state.settings.miles)
    val haptics = rememberHaptics()
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    var follow by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var focus by remember { mutableStateOf<List<Pair<Double, Double>>?>(null) }
    var spot by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    val stats = state.stats
    val trip = state.trip

    val sky by vm.sky.collectAsStateWithLifecycle()
    var part by rememberSaveable { mutableIntStateOf(0) }
    var look by remember { mutableStateOf(MapLook()) }
    StatusIcons(if (sky.scene != null) look.topDark else null)
    // Showing a place shows it in the light it had then.
    fun showPartAt(time: Long) { if (part != 0) sky.scene?.takeIf { it.parts.isNotEmpty() }?.let { part = it.partAt(time) } }

    val centre = remember { MapCentre() }
    SheetPage(
        rememberPullSheet(), rememberLazyListState(), onBack, centre,
        map = { frame ->
            if (sky.ready) TripMap(
                state.routes, Modifier.fillMaxSize(), bySpeed = state.settings.routeBySpeed, markers = state.markers,
                highlight = spot ?: state.chart.takeIf { selected in 0 until it.size }?.let { it.lat[selected] to it.lon[selected] },
                description = stringResource(R.string.section_map_description), focus = focus, follow = follow,
                scene = sky.scene, ground = sky.ground, part = part, frame = frame, onLook = { look = it }, centre = centre,
            )
            if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
        },
        head = {
            if (stats == null || trip == null) {
                if (!state.loading) Text(stringResource(R.string.section_missing), style = MaterialTheme.typography.bodyLarge)
                return@SheetPage
            }
            val zone = ZoneId.systemDefault()
            sky.scene?.let { PartPicker(it, part, Modifier.padding(top = 4.dp, bottom = 12.dp)) { p -> haptics.tick(); part = p } }
            Text(
                f.dayLabel(Insights.dayOf(stats.start, zone), LocalDate.now(zone)) + "  ·  " + f.time(stats.start) + " – " + f.time(stats.end),
                style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.section_part_of, tripTitle(trip, f, LocalPlaces.current)), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            )
        },
    ) {
        if (stats == null || trip == null) return@SheetPage
        item(key = "figures") {
            Column {
                StatRow(last = false) {
                    StatTile(stringResource(R.string.stat_distance), f.distance(stats.distanceM), Modifier.weight(1f))
                    StatTile(if (stats.stoppedMs >= 60_000) stringResource(R.string.stat_time_parked) else stringResource(R.string.stat_time), f.exact(stats.driveMs) + if (stats.stoppedMs >= 60_000) " / " + f.duration(stats.stoppedMs) else "", Modifier.weight(1f))
                }
                StatRow(first = false) {
                    StatTile(stringResource(R.string.stat_avg_speed), f.speed(stats.avgMovingSpeed), Modifier.weight(1f))
                    StatTile(stringResource(R.string.stat_max_speed), f.speed(stats.maxSpeed), Modifier.weight(1f))
                }
                TonalButton(onClick = { haptics.tick(); onTrip(trip.id) }, modifier = Modifier.padding(top = 16.dp)) {
                    Text(stringResource(R.string.section_open_trip))
                }
            }
        }
        sectionItems(
            state, vm.timelineNames, f, selected,
            onSelect = { if (it != selected) haptics.tick(); selected = it; spot = null; state.chart.times.getOrNull(it)?.let(::showPartAt); if (it in 0 until state.chart.size) follow = state.chart.lat[it] to state.chart.lon[it] },
            onPlace = { points, at, time -> haptics.tick(); showPartAt(time); focus = points; spot = at },
        )
    }
}

/** What follows a part's figures: its speed, timeline, the sections of a whole trip, and the car's data. */
internal fun LazyListScope.sectionItems(
    state: SectionState, timelineNames: TimelineNames, f: Formatter, selected: Int, onSelect: (Int) -> Unit,
    onPlace: (points: List<Pair<Double, Double>>, at: Pair<Double, Double>?, time: Long) -> Unit,
) {
    val stats = state.stats ?: return
    item(key = "speed-chart") {
        Column {
            SectionTitle(stringResource(R.string.detail_speed_over_time))
            SpeedChart(
                state.chart.speeds, selected, onSelect = onSelect, formatter = f,
                description = stringResource(R.string.detail_chart_description, f.speed(stats.avgMovingSpeed), f.speed(stats.maxSpeed)),
            )
            Text(
                if (selected in 0 until state.chart.size) f.time(state.chart.times[selected]) else stringResource(R.string.detail_chart_hint),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
    if (state.timeline.size > 2) item(key = "timeline") {
        val names by timelineNames.names.collectAsStateWithLifecycle()
        val lookups = timelineLookups(state.timeline, null, null)
        LaunchedEffect(lookups) { timelineNames.lookUp(lookups) }
        Column {
            SectionTitle(stringResource(R.string.detail_timeline))
            TripTimeline(state.timeline, names, null, null, f, onFocus = onPlace)
        }
    }
    item(key = "stats") {
        StatsSections(stats, state.baro, f, state.cover, passenger = state.trip?.passenger == true, unset = state.trip?.vehicleId == Vehicle.UNSET_ID)
    }
    state.obd?.let { obd -> item(key = "obd") { ObdSections(obd, f, faultCodes(obd), state.cover?.healthRead) } }
}
