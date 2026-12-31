package com.canis.hejje.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.data.ExtraForm
import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.held
import com.canis.hejje.domain.BackupZone
import com.canis.hejje.domain.Coverage
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Gpx
import com.canis.hejje.domain.HardEvent
import com.canis.hejje.domain.HardEvents
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.Places
import com.canis.hejje.domain.PrivacyZones
import com.canis.hejje.domain.StartGap
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.Timeline
import com.canis.hejje.domain.TimelineEntry
import com.canis.hejje.domain.TripStats
import com.canis.hejje.domain.Wildlife
import com.canis.hejje.domain.Zone
import com.canis.hejje.engine.EngineTrip
import com.canis.hejje.engine.EngineVoice
import com.canis.hejje.obd.IntakeTrend
import com.canis.hejje.obd.ObdStats
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeDialog
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.Pick
import com.canis.hejje.ui.components.PullSheet
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.Tone
import com.canis.hejje.ui.components.VehicleChooser
import com.canis.hejje.ui.components.VehicleLabel
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.detail.ChartSeries
import com.canis.hejje.ui.detail.GroundState
import com.canis.hejje.ui.detail.IntakeSection
import com.canis.hejje.ui.detail.LandSection
import com.canis.hejje.ui.detail.MySighting
import com.canis.hejje.ui.detail.ObdSections
import com.canis.hejje.ui.detail.RoadSection
import com.canis.hejje.ui.detail.RouteSection
import com.canis.hejje.ui.detail.StyleSection
import com.canis.hejje.ui.detail.TimeSection
import com.canis.hejje.ui.detail.TripElevation
import com.canis.hejje.ui.detail.TripSpeed
import com.canis.hejje.ui.detail.TripTimeline
import com.canis.hejje.ui.detail.UsualSection
import com.canis.hejje.ui.detail.UsualState
import com.canis.hejje.ui.detail.WildPlaceSheet
import com.canis.hejje.ui.detail.WildState
import com.canis.hejje.ui.detail.WildlifeSection
import com.canis.hejje.ui.detail.cruisingText
import com.canis.hejje.ui.detail.faultCodes
import com.canis.hejje.ui.detail.startGapText
import com.canis.hejje.ui.engine.EngineRest
import com.canis.hejje.ui.engine.MoodGraph
import com.canis.hejje.ui.map.DriveSky
import com.canis.hejje.ui.map.MapButton
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapEdge
import com.canis.hejje.ui.map.MapFrame
import com.canis.hejje.ui.map.MapMarker
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.map.OverlayButton
import com.canis.hejje.ui.map.PartPicker
import com.canis.hejje.ui.map.RouteSketch
import com.canis.hejje.ui.map.TripMap
import com.canis.hejje.ui.map.WildMark
import com.canis.hejje.ui.map.partText
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.trips.tripTitle
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** All a trip's page shows, worked out once off the main thread, as the Android app does it. */
private class Opened(
    val page: TripPage, val stats: TripStats, val chart: ChartSeries, val timeline: List<TimelineEntry>, val obd: ObdStats?, val routes: List<MapRoute>, val markers: List<MapMarker>,
    val events: List<HardEvent>, val engine: EngineTrip?, val intake: FloatArray, val source: String, val gap: StartGap?, val gapM: Double?, val gapLine: List<MapRoute>, val cover: Coverage,
) {
    companion object {
        suspend fun of(container: AppContainer, id: String, settings: SettingsData, hidden: List<Zone>): Opened? {
            val lib = container.desk.library
            val p = lib.open(id) ?: return null
            val car = settings.car(p.row.vehicle)
            val stats = StatsCalculator.compute(p.segments, p.vehicle)
            val chart = ChartSeries.of(p.segments)
            val obd = ObdStats.compute(p.segments, car.rpmLimit, car.rpmTop)
            // As on the phone: private places are cut out when Settings says so, and the car's own fuel scale is learned from its drives.
            val unit = p.segments.firstNotNullOfOrNull { seg -> seg.data.obd?.takeIf { it.hasFuel }?.fuelUnit }
            val scale = (if (car.fuelLearned && unit != null) container.trips.learnedFuelScale(unit, settings.vehicle(p.row.vehicle).id) else null) ?: car.fuelScale
            val routes = p.segments.flatMap { s ->
                val economy = s.data.obd?.takeIf { it.hasFuel }?.economyAround(s.data.profile)
                PrivacyZones.trim(s.data.route, hidden).map { MapRoute.of(it, economy, s.data.profile.stepMs, scale, s.start) }
            }.filter { it.size > 0 }
            // Started by motion: what was not recorded, dashed, but never pointing at a hidden place.
            val gap = p.segments.firstOrNull()?.data?.startGap
            val from = p.segments.firstOrNull()?.data?.route?.takeIf { it.size > 0 }
            val gapM = if (gap != null && from != null) gap.estimatedM(from.lat[0], from.lon[0]) else null
            val gapLat = gap?.lat; val gapLon = gap?.lon
            val gapLine = if (gapLat != null && gapLon != null && from != null && !PrivacyZones.inside(gapLat, gapLon, hidden) && !PrivacyZones.inside(from.lat[0], from.lon[0], hidden))
                listOf(MapRoute(doubleArrayOf(gapLat, from.lat[0]), doubleArrayOf(gapLon, from.lon[0]), floatArrayOf(0f, 0f))) else emptyList()
            val raw = runCatching { lib.raw(id) }.getOrDefault(emptyList())
            val cover = Coverage.of(p.segments, raw)
            val markers = listOfNotNull(routes.firstOrNull()?.let { MapMarker(it.lat.first(), it.lon.first(), 0) }) +
                cover.parked(stats.stops).filter { !PrivacyZones.inside(it.lat, it.lon, hidden) }.map { MapMarker(it.lat, it.lon, 2) } +
                listOfNotNull(routes.lastOrNull()?.let { MapMarker(it.lat.last(), it.lon.last(), 1) }, gapLine.firstOrNull()?.let { MapMarker(it.lat[0], it.lon[0], 4) })
            return Opened(
                p, stats, chart, Timeline.of(p.segments, stats.stops), obd.takeUnless { p.row.passenger }, routes, markers,
                if (p.row.passenger || p.vehicle.unset) emptyList() else HardEvents.of(p.segments, p.vehicle), EngineTrip.of(p.segments, obd, car.maxRpm),
                if (obd == null) FloatArray(0) else runCatching { IntakeTrend.of(raw, chart.times, chart.spanMs) }.getOrDefault(FloatArray(0)), lib.deviceName(p.row.source), gap, gapM, gapLine, cover,
            )
        }
    }
}

/** From here on a trip's page is graphs, which a wide window has under the map. */
internal val GRAPHS = listOf("speed", "elevation", "style", "obd", "route", "engine")

/** The Android app's trip page: its map, and over it the sheet with the same sections in the same order. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TripView(desk: Desk, state: Desk.State, id: String, onBack: (() -> Unit)?, to: (Over) -> Unit, go: (String) -> Unit) {
    val container = LocalContainer.current
    val settings by container.settings.data.collectAsState()
    val f = rememberFormatter(settings.miles)
    val lib = desk.library
    val zones by remember { container.db.zones().observe() }.collectAsState(null)
    val hidden = remember(zones, settings.zonesInApp) { if (settings.zonesInApp) zones.orEmpty().filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) } else emptyList() }
    val read by produceState<Any?>(null, lib, id, state.version, settings.vehicles, hidden, zones == null) {
        if (zones != null) value = withContext(Dispatchers.Default) { runCatching { Opened.of(container, id, settings, hidden) }.getOrNull() ?: false }
    }
    val known by loaded(lib, state.version) { lib.tags() }
    val o = when (val r = read) {
        null -> { Box(Modifier.fillMaxSize().background(LocalPalette.current.mapBackground), Alignment.Center) { CircularProgressIndicator() }; return }
        is Opened -> r
        else -> { Box(Modifier.fillMaxSize(), Alignment.Center) { EmptyState("The drive of this trip has not come in yet. Sync again.") }; return }
    }
    val work = rememberCoroutineScope()
    val undo = LocalUndo.current
    val places = LocalPlaces.current
    val palette = LocalPalette.current
    val colors = MaterialTheme.colorScheme
    // Edits outlive the page: another trip may be opened before they are written.
    fun edit(change: (Library) -> Unit) = container.scope.launch(Dispatchers.IO) { change(lib); desk.changed() }
    val trip = o.page.row.trip
    val vehicle = o.page.vehicle
    val title = tripTitle(trip, f, places)
    val sheet = rememberPullSheet()
    val list = rememberLazyListState()
    val centre = remember { MapCentre() }
    var selected by remember { mutableIntStateOf(-1) }
    var picked by remember { mutableStateOf<HardEvent?>(null) }
    var spot by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var focus by remember { mutableStateOf<List<Pair<Double, Double>>?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var marking by remember { mutableStateOf(false) }
    var newTag by remember { mutableStateOf(false) }
    val hasFuel = o.obd?.fuel != null && o.routes.any { it.fuel != null }
    val byFuel = hasFuel && settings.routeByFuel
    val bySpeed = !byFuel && settings.routeBySpeed
    val chart = o.chart
    val highlight = spot ?: chart.takeIf { selected in 0 until it.size }?.let { it.lat[selected] to it.lon[selected] }

    // What the phone works out once the page has settled: the light and the land, the drives like it, the animals.
    val number = remember(id) { numberOf(id) }
    val drive = remember(id, o.page.segments.map { it.start to it.end }) { o.page.segments }
    val sky by remember(drive, hidden, settings.mapWeather, settings.mapLand) {
        container.extras.observe(number, listOf(Extras.WEATHER, Extras.GROUND)).flatMapLatest { DriveSky.of(drive, hidden, it, trip.startTime, trip.endTime, settings.mapWeather, settings.mapLand) }
    }.collectAsState(DriveSky())
    val ground by remember(drive) { container.extras.observe(number, listOf(Extras.ROAD, Extras.LAND)).map { GroundState.of(it, trip.startTime, trip.endTime, trip.distanceM) }.flowOn(Dispatchers.Default) }.collectAsState(GroundState())
    val saved by remember { container.db.roadSegments().observe() }.collectAsState(null)
    val usual by produceState(UsualState(), number, saved, trip.vehicleId, trip.passenger) {
        val roads = saved ?: return@produceState
        delay(600)
        val whole = runCatching { container.similar.of(number) }.getOrNull()
        val usual = whole?.usual.takeUnless { o.cover.patchy }
        value = UsualState(usual)
        if (whole != null && roads.isNotEmpty()) value = UsualState(usual, runCatching { container.similar.segments(number, roads) }.getOrDefault(emptyList()))
    }
    val wild by remember(drive, settings.mapWildlife, settings.mapLand, zones) {
        if (settings.mapWildlife) container.extras.observe(number, listOf(Extras.WILD)).map { WildState.of(it.held(Extras.WILD, trip.startTime, trip.endTime, ExtraForm::wild), trip.startTime, trip.endTime) }.flowOn(Dispatchers.Default)
        else flowOf(WildState())
    }.collectAsState(WildState())
    val mine by remember(drive) { container.db.sightings().observe().map { MySighting.on(it, drive) }.flowOn(Dispatchers.Default) }.collectAsState(emptyList())
    val marks = remember(wild, mine, hidden) {
        wild.places.flatMapIndexed { i, p ->
            val s = p.found.stretch
            if (p.spots.isEmpty()) listOfNotNull(p.found.mark?.let { WildMark("w$i", s.lat, s.lon, it, false, s.time, beside = true) })
            else Wildlife.shown(p.found).zip(p.spots).mapIndexed { n, (animal, at) -> WildMark("w$i", at.first, at.second, animal, false, s.time, rank = n) }
        } + mine.filterNot { PrivacyZones.inside(it.entity.lat, it.entity.lon, hidden) }.map { WildMark("m${it.entity.id}", it.entity.lat, it.entity.lon, it.animal, true, it.passed) }
    }
    var wildPlace by remember { mutableIntStateOf(-1) }
    var part by remember { mutableIntStateOf(0) }
    var follow by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    // Showing a place shows it in the light it had then.
    fun showPartAt(time: Long) { if (part != 0) sky.scene?.takeIf { it.parts.isNotEmpty() }?.let { part = it.partAt(time) } }

    val pick: (Int) -> Unit = { selected = it; spot = null; picked = null; chart.times.getOrNull(it)?.let(::showPartAt); if (it in 0 until chart.size) follow = chart.lat[it] to chart.lon[it] }

    // A wheel has no moment of letting go: once it rests, the sheet goes on to the nearest of its heights.
    LaunchedEffect(sheet) {
        snapshotFlow { sheet.top }.collectLatest { top ->
            delay(160)
            val near = PullSheet.Stop.entries.minBy { abs(sheet.at(it) - top) }
            if (abs(sheet.at(near) - top) > 1f) sheet.go(near)
        }
    }

    SheetPage(
        sheet, list, onBack, centre,
        map = { frame ->
            var drawn by remember { mutableStateOf(false) }
            if (o.routes.isNotEmpty() && sky.ready) TripMap(
                routes = o.routes, modifier = Modifier.fillMaxSize(), bySpeed = bySpeed, byFuel = byFuel, markers = o.markers, highlight = highlight, dashed = o.gapLine,
                description = stringResource(R.string.detail_map_description, title), focus = focus, follow = follow, scene = sky.scene, ground = sky.ground, part = part, frame = frame, centre = centre,
                onDrawn = { drawn = true }, wild = marks, onWild = { mark -> mark.drop(1).toLong().let { if (mark[0] == 'w') wildPlace = it.toInt() else to(Over.Sighting(number, it)) } },
            )
            // The route itself is there from the first moment; the map comes in behind it.
            AnimatedVisibility(!drawn, enter = EnterTransition.None, exit = fadeOut(tween(260, delayMillis = 120))) { RouteSketch(o.routes, o.markers, frame, Modifier.fillMaxSize()) }
            RouteColour(o, f, frame, byFuel, bySpeed, hasFuel, Modifier.align(Alignment.BottomStart)) { speed, fuel -> container.scope.launch { container.settings.update { it.copy(routeBySpeed = speed, routeByFuel = fuel) } } }
        },
        end = {
            var menu by remember { mutableStateOf(false) }
            Box {
                OverlayButton(HejjeIcons.More, stringResource(R.string.action_more)) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    @Composable fun entry(text: String, action: () -> Unit) = DropdownMenuItem({ Text(text) }, { menu = false; action() })
                    entry(stringResource(R.string.segment_select)) { to(Over.Stretch(trip = number, part = true)) }
                    if (!trip.passenger) entry(stringResource(R.string.route_mark)) { marking = true }
                    entry(stringResource(R.string.sighting_add)) { to(Over.Sighting(number, 0)) }
                    entry("Change the names of start and end") { naming = true }
                    entry("Save the end as a place") {
                        edit { it.savePlace(null, BackupZone(trip.endPlace?.substringBefore(", ") ?: "New place", trip.endLat, trip.endLon, 150.0, hide = false)) }
                        undo.show("Saved. Name it in Settings › Places.")
                    }
                    val about = stringResource(if (o.page.segments.any { it.data.roads?.gpsRoute != null }) R.string.gpx_on_roads else R.string.gpx_recorded)
                    entry(stringResource(R.string.detail_export_gpx)) {
                        val day = Insights.dayOf(trip.startTime, ZoneId.systemDefault())
                        val d = FileDialog(null as Frame?, "Save GPX", FileDialog.SAVE).apply { file = "hejje-$day-${f.time(trip.startTime).replace(":", "")}.gpx"; isVisible = true }
                        d.file?.let { name ->
                            work.launch(Dispatchers.IO) {
                                // As on the phone: private places are cut out.
                                val ok = runCatching { File(d.directory, name).writeText(Gpx.write(title, "Hejje", Gpx.pointsOf(o.page.segments, Places.zones(places)), about)) }.isSuccess
                                undo.show(if (ok) "Saved to $name" else "Could not write $name")
                            }
                        }
                    }
                }
            }
        },
        more = R.string.sheet_more, backLeaves = true,
        head = {
            sky.scene?.let { PartPicker(it, part, Modifier.padding(top = 4.dp, bottom = 12.dp)) { p -> part = p; centre.recentre() } }
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(
                    f.dayLabel(dayOf(trip.startTime), LocalDate.now()) + "  ·  " + f.time(trip.startTime) + " – " + f.time(trip.endTime) + "  ·  " + o.source,
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                )
                VehicleLabel(vehicle, trip.passenger) { choosing = true }
            }
        },
    ) {
        item(key = "figures") {
            val parked = com.canis.hejje.ui.detail.parkedMs(trip.stoppedMs, o.cover)
            StatRow(last = false, gap = 8.dp) {
                StatTile(stringResource(R.string.stat_distance), f.distance(trip.distanceM), Modifier.weight(1f), tone = Tone.DISTANCE)
                StatTile(com.canis.hejje.ui.detail.timeLabel(parked), com.canis.hejje.ui.detail.timeText(trip.driveMs, parked, f), Modifier.weight(1f), tone = Tone.TIME)
                StatTile(stringResource(R.string.stat_moving), f.duration(trip.movingMs), Modifier.weight(1f))
            }
            StatRow(first = false) {
                StatTile(stringResource(R.string.stat_avg_speed), f.speed(trip.avgMovingSpeed), Modifier.weight(1f))
                StatTile(stringResource(R.string.stat_cruising), cruisingText(trip.cruising, f), Modifier.weight(1f))
                StatTile(stringResource(R.string.stat_max_speed), f.speed(trip.maxSpeed), Modifier.weight(1f))
            }
        }
        sky.scene?.let { scene -> if (part != 0) item(key = "part") { partText(scene, part, f)?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) } } }
        o.gap?.let { gap -> item(key = "gap") { Text(startGapText(gap, o.gapM, f), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) } }
        o.page.twin?.let { other ->
            item(key = "twin") {
                HejjeCard(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text("Also recorded by ${lib.deviceName(other.source)}. ${if (o.page.row.twin != null) "That one" else "This one"} counts in the totals; both are kept.", style = MaterialTheme.typography.bodyMedium)
                    Row {
                        TextAction({ go(other.id) }) { Text("Show the other") }
                        TextAction({ edit { it.setSeparate(id, true) } }) { Text("Two different drives") }
                    }
                }
            }
        }
        item(key = "tags") {
            FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in (known.orEmpty() + o.page.row.tags).distinctBy { it.lowercase() }) { val on = o.page.row.tags.any { it.equals(t, true) }; Chip(on, t) { edit { it.setTag(id, t, !on) } } }
                Pick(false, { newTag = true }, { Text(stringResource(R.string.detail_new_tag)) }, leadingIcon = { Icon(HejjeIcons.Plus, null, Modifier.size(16.dp)) })
            }
        }
        item(key = "note") {
            var note by remember { mutableStateOf(trip.note) }
            // What was given to the library last. It saves by itself, a moment after the last letter.
            var given by remember { mutableStateOf(trip.note) }
            var typing by remember { mutableStateOf(false) }
            fun save() { if (note != given) { given = note; val text = note; edit { it.setNote(id, text) } } }
            // Changed on another device while this page is open.
            LaunchedEffect(trip.note, typing) { if (!typing && note == given) { note = trip.note; given = trip.note } }
            LaunchedEffect(note) { delay(600); save() }
            DisposableEffect(Unit) { onDispose { save() } }
            Field(note, { note = it }, Modifier.onFocusChanged { typing = it.isFocused; if (!it.isFocused) save() }.fillMaxWidth().padding(top = 12.dp), placeholder = { Text(stringResource(R.string.detail_note_hint)) }, minLines = 1, maxLines = 6)
        }
        item(key = "timeline") {
            TimeSection(o.stats, f, o.cover) {
                if (o.timeline.size > 2) {
                    TripTimeline(o.timeline, emptyMap(), trip.startPlace, trip.endPlace, f) { points, at, time -> showPartAt(time); focus = points; spot = at }
                }
            }
        }
        if (usual.drive != null || usual.segments.isNotEmpty()) item(key = "usual") { UsualSection(usual, f, onSimilar = { to(Over.Route(number, true)) }, onSaved = { to(Over.Stretch(saved = it)) }) }
        if (wild.places.isNotEmpty() || mine.isNotEmpty()) item(key = "wild") {
            WildlifeSection(wild, mine, f, onPlace = { wildPlace = it }, onSighting = { to(Over.Sighting(number, it)) }, onAdd = { to(Over.Sighting(number, 0)) })
        }
        item(key = "speed") { TripSpeed(o.stats, chart, selected, pick, f, stringResource(R.string.detail_chart_description, f.speed(trip.avgMovingSpeed), f.speed(trip.maxSpeed))) }
        item(key = "elevation") { TripElevation(o.stats, chart, selected, pick, trip.baro, f) }
        if (ground.roads.isNotEmpty()) item(key = "roads") { RoadSection(ground.roads, f) }
        if (Extras.long(trip.distanceM) && ground.lands.isNotEmpty()) item(key = "land") { LandSection(ground.lands, trip.distanceM, f) }
        item(key = "style") {
            StyleSection(
                o.stats, f, o.events, picked,
                onPick = { e ->
                    picked = e; spot = e?.let { it.lat to it.lon }; if (e != null) { follow = e.lat to e.lon; showPartAt(e.at) }
                    if (e != null && chart.size > 0) selected = chart.times.indices.minBy { abs(chart.times[it] - e.at) }
                },
                cursorAt = chart.times.getOrNull(selected), passenger = trip.passenger, unset = vehicle.unset, seen = o.cover.hardSeen, score = o.cover.fluidity, chart = chart,
            )
        }
        if (o.obd != null) item(key = "obd") { ObdSections(o.obd, f, faultCodes(o.obd), o.cover.healthRead) { IntakeSection(o.intake, selected, pick, remember(chart, f) { chart.over(f) }) } }
        item(key = "route") { RouteSection(o.stats.shape, f) }
        if (o.engine != null && o.obd != null && settings.showEngine) item(key = "engine") {
            val context = LocalContext.current
            val lines = remember(o, f) { EngineVoice.trip(context, o.engine, f) }
            EngineRest(o.engine.main, lines) {
                MoodGraph(o.engine, f, chart, chart.times.getOrNull(selected)) { run ->
                    if (run == null) { focus = null; spot = null; return@MoodGraph }
                    val points = chart.times.indices.filter { chart.times[it] in run.from..run.to }.map { chart.lat[it] to chart.lon[it] }
                    if (chart.size > 0) selected = chart.times.indices.minBy { abs(chart.times[it] - (run.from + run.to) / 2) }
                    focus = points.ifEmpty { listOf(chart.lat[selected] to chart.lon[selected]) }; spot = points.getOrNull(points.size / 2)
                }
            }
        }
    }

    wild.places.getOrNull(wildPlace)?.let { WildPlaceSheet(it, wild.month, f) { wildPlace = -1 } }
    if (choosing) VehicleChooser(settings.vehicles, settings.vehicle(trip.vehicleId).id, trip.passenger, onDone = { v, passenger -> choosing = false; edit { it.setVehicle(id, v, passenger) } }, onDismiss = { choosing = false })
    if (newTag) {
        var name by remember { mutableStateOf("") }
        Ask(stringResource(R.string.detail_new_tag), stringResource(R.string.action_add), name.isNotBlank(), { newTag = false }, { edit { it.setTag(id, name, true) } }) {
            Field(name, { name = it.take(24) }, singleLine = true, placeholder = { Text(stringResource(R.string.detail_tag_name)) })
        }
    }
    if (marking) com.canis.hejje.ui.routes.MarkRoute(number, f) { marking = false }
    if (naming) {
        var from by remember { mutableStateOf(trip.startPlace.orEmpty()) }
        var to by remember { mutableStateOf(trip.endPlace.orEmpty()) }
        Ask("Start and end", stringResource(R.string.action_save), from.isNotBlank() || to.isNotBlank(), { naming = false }, { edit { it.setPlaces(id, from, to) } }) {
            Field(from, { from = it }, singleLine = true, label = { Text("From") })
            Field(to, { to = it }, singleLine = true, label = { Text("To") })
        }
    }
}

/** A small question with one thing to do. */
@Composable
internal fun Ask(title: String, yes: String, ready: Boolean, close: () -> Unit, done: () -> Unit, content: @Composable () -> Unit) = HejjeDialog(
    close, { TextAction({ done(); close() }, enabled = ready) { Text(yes) } }, title = { Text(title) },
    dismissButton = { TextAction(close) { Text(stringResource(R.string.action_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) } },
    text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } },
)

/** What the route's colour says, and its scale; a click changes it: speed, fuel economy, plain. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RouteColour(o: Opened, f: Formatter, frame: MapFrame, byFuel: Boolean, bySpeed: Boolean, hasFuel: Boolean, modifier: Modifier, set: (speed: Boolean, fuel: Boolean) -> Unit) {
    val palette = LocalPalette.current
    val back = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f)
    Row(modifier.padding(start = ScreenPadding, end = ScreenPadding + MapButton, bottom = MapEdge + 8.dp + frame.cover / 2), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Surface({ if (byFuel) set(false, false) else if (bySpeed) set(hasFuel, hasFuel) else set(true, false) }, shape = CircleShape, color = back) {
            Text(stringResource(if (byFuel) R.string.detail_colour_fuel else if (bySpeed) R.string.detail_colour_speed else R.string.detail_colour_plain), Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium)
        }
        if (byFuel || bySpeed) {
            val scale = o.routes.first().fuelScale
            val (from, to) = if (byFuel) ObdFormat.scaleEnds(scale.frugal, scale.thirsty, o.obd?.fuelUnit ?: "L", f.miles) else "0" to f.speed(120f / 3.6f)
            Surface(shape = CircleShape, color = back) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(from, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(Modifier.padding(horizontal = 5.dp).width(32.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Brush.horizontalGradient(if (byFuel) palette.fuelRamp else palette.speedRamp)))
                    Text(to, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
