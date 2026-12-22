package com.canis.hejje.ui.detail

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.auto.FollowAlong
import com.canis.hejje.data.PlaceRepository
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.HardEvent
import com.canis.hejje.domain.HardEvents
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.Places
import com.canis.hejje.domain.PrivacyZones
import com.canis.hejje.domain.RouteShape
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.TimelineEntry
import com.canis.hejje.domain.TripStats
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.components.BandBars
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.PullSheet
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.SeriesChart
import com.canis.hejje.ui.components.SpeedChart
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.VehicleChooser
import com.canis.hejje.ui.components.VehicleLabel
import com.canis.hejje.ui.components.countUp
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.components.tripLabel
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.map.MapButton
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapEdge
import com.canis.hejje.ui.map.MapLook
import com.canis.hejje.ui.map.MapSizeButton
import com.canis.hejje.ui.map.OverlayButton
import com.canis.hejje.ui.map.PartSlider
import com.canis.hejje.ui.map.RecentreButton
import com.canis.hejje.ui.map.RouteSketch
import com.canis.hejje.ui.map.StatusIcons
import com.canis.hejje.ui.map.TripMap
import com.canis.hejje.ui.map.WildMark
import com.canis.hejje.ui.map.mapFrame
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.share.ShareCard
import com.canis.hejje.ui.share.TripReport
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.trips.tripTitle
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class EditMode { TRIM, SPLIT }

/** Slightly longer than the 300 ms screen transition. */
private const val MAP_AFTER_TRANSITION_MS = 320L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TripDetailScreen(
    tripId: Long,
    onBack: () -> Unit,
    onSegment: () -> Unit = {},
    onReplay: () -> Unit = {},
    onSimilar: () -> Unit = {},
    onSaved: (Long) -> Unit = {},
    /** Opens an own sighting, or with 0 a new one. */
    onSighting: (Long) -> Unit = {},
) {
    val vm = hejjeViewModel(key = "trip-$tripId") { TripDetailViewModel(it, tripId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val f = rememberFormatter(state.settings.miles)
    val undo = LocalUndo.current
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalPalette.current
    // How the route is coloured: fuel economy needs the trip's OBD fuel figures; otherwise speed or plain.
    val hasFuel = state.obd?.fuel != null && state.routes.any { it.fuel != null }
    val byFuel = hasFuel && state.settings.routeByFuel
    val bySpeed = !byFuel && state.settings.routeBySpeed
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current

    LaunchedEffect(state.missing) { if (state.missing) onBack() }

    var selected by rememberSaveable { mutableIntStateOf(-1) }
    var picked by remember { mutableStateOf<HardEvent?>(null) }
    var merging by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<EditMode?>(null) }
    var newTag by remember { mutableStateOf(false) }
    var choosingVehicle by remember { mutableStateOf(false) }
    var editPoint by remember { mutableIntStateOf(-1) }

    val msgDeleted = stringResource(R.string.detail_deleted)
    val msgTrimmed = stringResource(R.string.detail_trimmed)
    val msgSplit = stringResource(R.string.detail_split_done)
    val msgMerged = stringResource(R.string.detail_merged)
    val msgFailed = stringResource(R.string.detail_edit_failed)
    val msgFollowStarted = stringResource(R.string.follow_started)
    val msgFollowNotified = stringResource(R.string.follow_notified)
    val msgFollowWaiting = stringResource(R.string.follow_waiting)
    val msgGpxSaved = stringResource(R.string.detail_gpx_saved)
    val msgPdfSaved = stringResource(R.string.detail_pdf_saved)
    val shareTitle = stringResource(R.string.action_share)
    val labelDistance = stringResource(R.string.stat_distance)
    val labelDuration = stringResource(R.string.stat_duration)
    val labelAvg = stringResource(R.string.stat_avg_speed)
    val labelShareAvg = stringResource(R.string.share_avg_speed)
    val labelTop = stringResource(R.string.stat_max_speed)
    val labelFluidity = stringResource(R.string.stat_smoothness)

    val gpx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null) vm.exportGpx(uri) { ok -> undo.show(if (ok) msgGpxSaved else msgFailed) }
    }


    val item = state.item
    val trip = item?.trip
    val places = com.canis.hejje.ui.LocalPlaces.current
    val title = trip?.let { tripTitle(it, f, places) }.orEmpty()
    val res = androidx.compose.ui.platform.LocalResources.current
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val t = state.item?.trip
        val s = state.stats
        if (uri == null || t == null || s == null) return@rememberLauncherForActivityResult
        scope.launch {
            val hidden = vm.zones()
            val names = vm.timelineNames.names.value
            // Hidden places stay out of the report, as on the share card: the route is cut and their names left out.
            fun named(lat: Double, lon: Double, name: String?) = if (PrivacyZones.inside(lat, lon, hidden)) res.getString(R.string.pdf_private) else name
            val content = TripReport.Content(
                title = if (PrivacyZones.inside(t.startLat, t.startLon, hidden) || PrivacyZones.inside(t.endLat, t.endLon, hidden)) {
                    Insights.dayOf(t.startTime, ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy"))
                } else title,
                date = Insights.dayOf(t.startTime, ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy")) + "  ·  " + f.time(t.startTime) + " – " + f.time(t.endTime) +
                    "  ·  " + state.settings.vehicle(t.vehicleId).tripLabel(context, t.passenger),
                stats = s, cruising = t.cruising,
                routes = state.segments.flatMap { PrivacyZones.trim(it.data.route, hidden) },
                timeline = state.timeline.map { e ->
                    when (e) {
                        is TimelineEntry.Point -> {
                            val kind = res.getString(
                                when (e.kind) { TimelineEntry.Kind.START -> R.string.tl_start; TimelineEntry.Kind.PARKED -> R.string.stop_parked; TimelineEntry.Kind.END -> R.string.tl_finish },
                            )
                            val name = named(
                                e.lat, e.lon,
                                Places.placeAt(e.lat, e.lon, places)?.name
                                    ?: (if (e.kind == TimelineEntry.Kind.START) t.startPlace else null)
                                    ?: (if (e.kind == TimelineEntry.Kind.END) t.endPlace else null)
                                    ?: names[PlaceRepository.keyOf(e.lat, e.lon)],
                            )
                            TripReport.Row(f.time(e.time), name ?: kind, if (e.kind == TimelineEntry.Kind.PARKED) kind + " · " + f.duration(e.durationMs) else kind)
                        }
                        is TimelineEntry.Leg -> TripReport.Row(
                            "", "",
                            listOf(
                                f.distance(e.distanceM), f.duration(e.end - e.start),
                                res.getString(R.string.tl_avg, f.speed(e.avgSpeed)), res.getString(R.string.tl_top, f.speed(e.maxSpeed)),
                            ).joinToString(" · "),
                        )
                    }
                },
                speeds = state.chart.speeds, alts = state.chart.alts,
                events = if (t.passenger || state.settings.vehicle(t.vehicleId).unset) emptyList() else HardEvents.of(state.segments, state.settings.vehicle(t.vehicleId)).filterNot { PrivacyZones.inside(it.lat, it.lon, hidden) },
                obd = if (state.settings.obdEnabled && !t.passenger) state.obd else null,
                passenger = t.passenger, unset = state.settings.vehicle(t.vehicleId).unset,
                baro = t.baro, tags = item?.tags?.map { it.name }.orEmpty(), note = t.note,
                gapNote = state.startGap?.let { startGapText(res, it, state.startGapM, f) }.orEmpty(),
            )
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)!!.use { TripReport.write(context, content, f, it) } }.isSuccess
            }
            undo.show(if (ok) msgPdfSaved else msgFailed)
        }
    }
    // A stop or leg tapped in the timeline: where the map flies to, and the stop's spot.
    var focus by remember { mutableStateOf<List<Pair<Double, Double>>?>(null) }
    // Naming a parked stop from the timeline.
    var naming by remember { mutableStateOf<TimelineEntry.Point?>(null) }
    var spot by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    // The map can fill the screen; it shows the drive's own light, the whole of it or one day or night at a time.
    val usual by vm.usual.collectAsStateWithLifecycle()
    val wild by vm.wild.collectAsStateWithLifecycle()
    val mine by vm.mine.collectAsStateWithLifecycle()
    val hiding by vm.hiding.collectAsStateWithLifecycle()
    var wildPlace by rememberSaveable { mutableIntStateOf(-1) }
    // One mark for each wild part of the drive, in the middle of the road driven through it, and the user's own.
    val marks = remember(wild, mine, hiding) {
        wild.places.mapIndexedNotNull { i, p -> p.found.mark?.let { WildMark("w$i", p.found.stretch.lat, p.found.stretch.lon, it, false, p.found.stretch.time) } } +
            mine.filterNot { PrivacyZones.inside(it.entity.lat, it.entity.lon, hiding) }.map { WildMark("m${it.entity.id}", it.entity.lat, it.entity.lon, it.animal, true, it.passed) }
    }
    val sky by vm.sky.collectAsStateWithLifecycle()
    val sheet = rememberPullSheet()
    val list = rememberLazyListState()
    val full = sheet.rest == PullSheet.Stop.DOWN
    var part by rememberSaveable { mutableIntStateOf(0) }
    var look by remember { mutableStateOf(MapLook()) }
    BackHandler(full) { sheet.go(PullSheet.Stop.MIDDLE) }
    StatusIcons(if (sky.scene != null) look.topDark else null)
    val centre = remember { MapCentre() }
    // Showing a place shows it in the light it had then.
    fun showPartAt(time: Long) { sky.scene?.let { part = it.partAt(time) } }
    val highlightIndex = if (edit != null) editPoint else selected
    val highlight = spot ?: state.chart.takeIf { highlightIndex in 0 until it.size }?.let { it.lat[highlightIndex] to it.lon[highlightIndex] }

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(palette.mapBackground)) {
        // The page is a sheet over the map. The map keeps its size, and slides half as far as the sheet
        // so its middle stays the middle of what one sees: resizing it while pulling would stutter.
        val height = constraints.maxHeight.toFloat()
        val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        var headPx by rememberSaveable { mutableIntStateOf(0) }
        val up = with(density) {
            val low = height - (if (headPx > 0) headPx.toFloat() else 96.dp.toPx()) - navigation.toPx()
            remember(height, low) {
                maxOf(height * 0.32f, 230.dp.toPx()).coerceAtMost(low).also { sheet.measure(it, (height * 0.55f).coerceIn(it, low), low) }
            }
        }
        val frame = mapFrame(full = false, topButtons = true, cover = with(density) { (height - sheet.at(sheet.rest)).toDp() })
        // Read by a screen reader, the list scrolls without a finger: the sheet comes up with it.
        LaunchedEffect(list) {
            snapshotFlow { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 }
                .collect { if (it && sheet.rest != PullSheet.Stop.UP) sheet.go(PullSheet.Stop.UP) }
        }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().offset { IntOffset(0, (-(height - sheet.top) / 2).roundToInt()) }) {
                // The map is heavy to create, so it waits until the screen has finished sliding in
                // (no stutter during the transition), then fades in and draws the route.
                var mapReady by rememberSaveable { mutableStateOf(false) }
                var mapDrawn by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    if (!mapReady) {
                        delay(MAP_AFTER_TRANSITION_MS)
                        mapReady = true
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = mapReady && state.routes.isNotEmpty() && sky.ready,
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)),
                    exit = androidx.compose.animation.ExitTransition.None,
                ) {
                    TripMap(
                        routes = state.routes, modifier = Modifier.fillMaxSize(),
                        bySpeed = bySpeed, byFuel = byFuel, markers = state.markers, highlight = highlight, dashed = state.startGapLine,
                        description = stringResource(R.string.detail_map_description, title), focus = focus,
                        light = sky.scene, ground = sky.ground, part = part, frame = frame, onLook = { look = it }, centre = centre, onDrawn = { mapDrawn = true },
                        wild = marks, onWild = { id -> haptics.tick(); id.drop(1).toLong().let { if (id[0] == 'w') wildPlace = it.toInt() else onSighting(it) } },
                    )
                }
                // The route itself is there from the first moment; the map comes in behind it.
                androidx.compose.animation.AnimatedVisibility(
                    visible = !mapDrawn, enter = androidx.compose.animation.EnterTransition.None,
                    exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(260, delayMillis = 120)),
                ) { RouteSketch(state.routes, state.markers, frame, Modifier.fillMaxSize()) }
            }
            // These ride on the sheet's edge.
            Box(Modifier.fillMaxSize().offset { IntOffset(0, (sheet.top - height).roundToInt()) }) {
                // The route's colour: speed, then fuel economy (trips with OBD fuel figures), then plain;
                // a small legend beside the chip shows the colour scale.
                RecentreButton(centre, Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = MapEdge + MapButton + 8.dp + frame.bottom))
                MapSizeButton(full, Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = MapEdge + frame.bottom)) {
                    haptics.tick()
                    scope.launch {
                        // The trip's name is what stays in view.
                        if (!full) list.scrollToItem(0)
                        sheet.go(if (full) PullSheet.Stop.MIDDLE else PullSheet.Stop.DOWN)
                    }
                }
                // Level with the button; a wide legend goes on a second line rather than under the map credit.
                FlowRow(
                    Modifier.align(Alignment.BottomStart).padding(start = ScreenPadding, end = ScreenPadding + MapButton + 48.dp, bottom = MapEdge + frame.bottom)
                        .heightIn(min = MapButton),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = {
                            haptics.tick()
                            when {
                                byFuel -> vm.setRouteColour(bySpeed = false, byFuel = false)
                                bySpeed && hasFuel -> vm.setRouteColour(bySpeed = true, byFuel = true)
                                bySpeed -> vm.setRouteColour(bySpeed = false, byFuel = false)
                                else -> vm.setRouteColour(bySpeed = true, byFuel = false)
                            }
                        },
                        shape = CircleShape, color = colors.surfaceContainerLow.copy(alpha = 0.94f),
                    ) {
                        Text(
                            stringResource(
                                when { byFuel -> R.string.detail_colour_fuel; bySpeed -> R.string.detail_colour_speed; else -> R.string.detail_colour_plain },
                            ),
                            style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    if (byFuel || bySpeed) {
                        val scale = state.fuelScale
                        val (from, to) = if (byFuel) ObdFormat.scaleEnds(scale.frugal, scale.thirsty, state.obd?.fuelUnit ?: "L", f.miles)
                        // The speed scale is fixed at 0 to 120 km/h (75 mph).
                        else "0" to f.speed(120f / 3.6f)
                        val colours = if (byFuel) palette.fuelRamp else palette.speedRamp
                        // A learned fuel scale says so: its ends are this car's, not the fixed ones.
                        val yours = byFuel && scale.learned
                        val legend = when {
                            yours -> stringResource(R.string.detail_fuel_legend_yours, from, to)
                            byFuel -> stringResource(R.string.detail_fuel_legend, from, to)
                            else -> stringResource(R.string.detail_speed_legend, from, to)
                        }
                        Surface(shape = CircleShape, color = colors.surfaceContainerLow.copy(alpha = 0.94f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp).semantics(mergeDescendants = true) { contentDescription = legend },
                            ) {
                                if (yours) {
                                    Text(
                                        stringResource(R.string.detail_fuel_yours), style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurface, modifier = Modifier.padding(end = 6.dp),
                                    )
                                }
                                Text(from, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                                Box(
                                    Modifier.padding(horizontal = 5.dp).width(32.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                                        .background(Brush.horizontalGradient(colours)),
                                )
                                Text(to, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Surface(
                Modifier.fillMaxWidth().height(with(density) { (height - up).toDp() }).offset { IntOffset(0, sheet.top.roundToInt()) }.nestedScroll(sheet.scroll),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), color = colors.background, shadowElevation = 4.dp,
            ) {
            LazyColumn(
                Modifier.fillMaxSize().imePadding(), list,
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp + navigation),
            ) {
                if (trip == null) return@LazyColumn
                val vehicle = state.settings.vehicle(trip.vehicleId)
                // What stays in view when the map fills the screen: the trip's name, when it was and in what.
                item(key = "title") {
                    Column(Modifier.fillMaxWidth().onSizeChanged { headPx = it.height }) {
                        val raised = sheet.rest == PullSheet.Stop.UP
                        val pull = stringResource(if (raised) R.string.sheet_less else R.string.sheet_more)
                        Box(
                            Modifier.align(Alignment.CenterHorizontally).size(64.dp, 24.dp)
                                .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = pull) {
                                    sheet.go(if (sheet.rest == PullSheet.Stop.MIDDLE) PullSheet.Stop.UP else PullSheet.Stop.MIDDLE)
                                }.semantics { contentDescription = pull },
                            contentAlignment = Alignment.TopCenter,
                        ) { Box(Modifier.padding(top = 8.dp).size(32.dp, 4.dp).clip(CircleShape).background(colors.outlineVariant)) }
                        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                        val zone = ZoneId.systemDefault()
                        // The row is as tall as its touch target, so the gaps around the text come with it.
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                            Text(
                                f.dayLabel(Insights.dayOf(trip.startTime, zone), LocalDate.now(zone)) + "  ·  " +
                                    f.time(trip.startTime) + " – " + f.time(trip.endTime),
                                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                            )
                            VehicleLabel(vehicle, trip.passenger) { haptics.tick(); choosingVehicle = true }
                        }
                    }
                }
                item(key = "head") {
                    // A bicycle doing 82 km/h was not a bicycle: say so instead of showing odd figures quietly.
                    if (trip.maxSpeed * 3.6f > vehicle.kind.implausibleKmh) {
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(HejjeIcons.Warning, null, Modifier.size(18.dp), tint = LocalPalette.current.accent)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.vehicle_check, vehicle.label(), f.speed(trip.maxSpeed)),
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { choosingVehicle = true }) { Text(stringResource(R.string.action_change), color = LocalPalette.current.accentText) }
                        }
                    }
                    StatRow {
                        val small = MaterialTheme.typography.titleMedium
                        StatTile(labelDistance, f.distanceValue(countUp(trip.distanceM.toFloat()).toDouble()) + " " + f.distanceUnit, Modifier.weight(1f), small)
                        StatTile(stringResource(R.string.stat_total_time), f.duration(countUp(trip.totalMs.toFloat()).toLong()), Modifier.weight(1f), small)
                        StatTile(stringResource(R.string.stat_moving), f.duration(countUp(trip.movingMs.toFloat()).toLong()), Modifier.weight(1f), small)
                    }
                    StatRow {
                        val small = MaterialTheme.typography.titleMedium
                        StatTile(labelAvg, f.speed(countUp(trip.avgMovingSpeed)), Modifier.weight(1f), small)
                        StatTile(stringResource(R.string.stat_cruising), cruisingText(trip.cruising, f), Modifier.weight(1f), small)
                        StatTile(stringResource(R.string.stat_max_speed), f.speed(trip.maxSpeed), Modifier.weight(1f), small)
                    }
                    // Started by motion: the first part isn't in the figures above, and the page says so.
                    state.startGap?.let { gap ->
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
                            Icon(HejjeIcons.Info, null, Modifier.size(18.dp).padding(top = 1.dp), tint = colors.onSurfaceVariant)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                startGapText(gap, state.startGapM, f),
                                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                // The car's figures, only with OBD on and for trips the adapter saw.
                val obdStats = if (state.settings.obdEnabled && !trip.passenger) state.obd else null
                item(key = "tags") {
                    FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.allTags.forEach { tag ->
                            val on = item.tags.any { it.id == tag.id }
                            FilterChip(
                                selected = on, onClick = { haptics.tick(); vm.setTag(tag.name, !on) }, label = { Text(tag.name) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.primaryContainer, selectedLabelColor = colors.onPrimaryContainer,
                                ),
                            )
                        }
                        FilterChip(
                            selected = false, onClick = { newTag = true }, label = { Text(stringResource(R.string.detail_new_tag)) },
                            leadingIcon = { Icon(HejjeIcons.Plus, null, Modifier.size(16.dp)) },
                        )
                    }
                }
                item(key = "note") {
                    var note by rememberSaveable(trip.id) { mutableStateOf(trip.note) }
                    LaunchedEffect(note) {
                        if (note != trip.note) {
                            delay(600)
                            vm.setNote(note)
                        }
                    }
                    // Leaving the trip (or scrolling the note away) before the pause above: save now.
                    val typed by rememberUpdatedState(note)
                    val saved by rememberUpdatedState(trip.note)
                    DisposableEffect(trip.id) {
                        onDispose { if (typed != saved) vm.setNote(typed) }
                    }
                    OutlinedTextField(
                        value = note, onValueChange = { note = it }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        placeholder = { Text(stringResource(R.string.detail_note_hint)) }, minLines = 1, maxLines = 6,
                    )
                }
                val stats = state.stats
                if (stats != null) {
                    val chart = state.chart
                    val pick: (Int) -> Unit = { if (it != selected) haptics.tick(); selected = it; spot = null; picked = null; if (part != 0) chart.times.getOrNull(it)?.let(::showPartAt) }
                    item(key = "timeline") {
                        TimeSection(stats, f) {
                            if (state.timeline.size > 2) {
                                val names by vm.timelineNames.names.collectAsStateWithLifecycle()
                                val lookups = timelineLookups(state.timeline, trip.startPlace, trip.endPlace)
                                LaunchedEffect(lookups) { vm.timelineNames.lookUp(lookups) }
                                Spacer(Modifier.height(8.dp))
                                TripTimeline(
                                    state.timeline, names, trip.startPlace, trip.endPlace, f,
                                    onName = { naming = it }, onRemind = { haptics.tick(); vm.setRemind(it.id, it.rating < 0) },
                                ) { points, at, time ->
                                    haptics.tick()
                                    showPartAt(time)
                                    focus = points
                                    spot = at
                                }
                            }
                        }
                    }
                    if (usual.drive != null || usual.segments.isNotEmpty()) {
                        item(key = "usual") {
                            UsualSection(usual, f, onSimilar = { haptics.tick(); onSimilar() }, onSaved = { haptics.tick(); onSaved(it) })
                        }
                    }
                    if (wild.places.isNotEmpty() || mine.isNotEmpty()) {
                        item(key = "wild") {
                            WildlifeSection(wild, mine, f, onPlace = { haptics.tick(); wildPlace = it }, onSighting = { haptics.tick(); onSighting(it) }, onAdd = { haptics.tick(); onSighting(0) })
                        }
                    }
                    item(key = "speed") {
                        SpeedSection(stats, f) {
                            SpeedChart(
                                chart.speeds, selected, onSelect = pick, formatter = f,
                                description = stringResource(R.string.detail_chart_description, f.speed(trip.avgMovingSpeed), f.speed(trip.maxSpeed)),
                            )
                            // One readout for every chart: the moment picked, its speed and height.
                            Text(
                                if (selected in 0 until chart.size) {
                                    listOfNotNull(
                                        f.time(chart.times[selected]), f.speed(chart.speeds[selected]),
                                        chart.alts.getOrNull(selected)?.takeUnless { it.isNaN() }?.let { f.height(it) },
                                    ).joinToString("  ·  ")
                                } else stringResource(R.string.detail_chart_hint),
                                style = if (selected in 0 until chart.size) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
                                color = if (selected in 0 until chart.size) colors.onSurface else colors.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                    item(key = "elevation") {
                        ElevationSection(stats, trip.baro, f) {
                            // At least 20 m tall, so a flat road's GPS noise does not look like hills.
                            val known = chart.alts.filter { !it.isNaN() }
                            if (known.size >= 2) {
                                val lo = known.min()
                                val hi = known.max()
                                val mid = (lo + hi) / 2f
                                val span = maxOf(20f, hi - lo)
                                val low = kotlin.math.floor((mid - span / 2f) / 10f) * 10f
                                val high = kotlin.math.ceil((mid + span / 2f) / 10f) * 10f
                                SeriesChart(
                                    chart.alts, low, high, f.height(high), f.height(low),
                                    stringResource(R.string.detail_elevation_chart_description, f.height(lo), f.height(hi)),
                                    selected = selected, onSelect = pick, valueLabel = { f.height(it) },
                                )
                            }
                        }
                    }
                    item(key = "style") {
                        val vehicle = state.settings.vehicle(trip.vehicleId)
                        val events = remember(state.segments, vehicle) { if (trip.passenger || vehicle.unset) emptyList() else HardEvents.of(state.segments, vehicle) }
                        StyleSection(
                            stats, f, events, picked,
                            onPick = { e ->
                                picked = e
                                // Show where it happened on the map, and line the other charts up with it.
                                spot = e?.let { it.lat to it.lon }
                                focus = e?.let { listOf(it.lat to it.lon) }
                                if (e != null && chart.size > 0) {
                                    selected = chart.times.indices.minBy { kotlin.math.abs(chart.times[it] - e.at) }
                                }
                            },
                            cursorAt = chart.times.getOrNull(selected),
                            passenger = trip.passenger, unset = vehicle.unset,
                        )
                    }
                    if (obdStats != null) item(key = "obd") { ObdSections(obdStats, f) }
                    item(key = "route") { RouteSection(stats.shape, f) }
                    // The engine rests here, past everything else; only when the adapter saw the drive.
                    val engine = state.engine
                    if (engine != null && obdStats != null && state.settings.showEngine) item(key = "engine") {
                        val context = LocalContext.current
                        val lines = remember(engine, f) { com.canis.hejje.engine.EngineVoice.trip(context, engine, f) }
                        com.canis.hejje.ui.engine.EngineRest(engine.main, lines) {
                            com.canis.hejje.ui.engine.MoodGraph(engine, f) { run ->
                                if (run == null) { focus = null; spot = null; return@MoodGraph }
                                haptics.tick()
                                val points = vm.pointsBetween(run.from, run.to)
                                focus = points
                                spot = points.getOrNull(points.size / 2)
                                if (chart.size > 0) {
                                    val mid = (run.from + run.to) / 2
                                    selected = chart.times.indices.minBy { kotlin.math.abs(chart.times[it] - mid) }
                                }
                            }
                        }
                    }
                }
            }
            }
        }

        // Floating buttons over the map.
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = ScreenPadding, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OverlayButton(HejjeIcons.Back, stringResource(R.string.action_back)) { if (full) sheet.go(PullSheet.Stop.MIDDLE) else onBack() }
            // The days and nights of the drive, only when it had both.
            Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                sky.scene?.parts?.takeIf { it.isNotEmpty() }?.let { PartSlider(it, part, f) { p -> haptics.tick(); part = p } }
            }
            Row {
                OverlayButton(HejjeIcons.Share, shareTitle) {
                    val t = trip ?: return@OverlayButton
                    haptics.confirm()
                    scope.launch {
                        val zones = vm.zones()
                        val bitmap = withContext(Dispatchers.Default) {
                            ShareCard.render(
                                context, state.segments.flatMap { PrivacyZones.trim(it.data.route, zones) },
                                // Place names could reveal a hidden place, so the card shows only the date and time.
                                date = Insights.dayOf(t.startTime, ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE · d MMM yyyy")),
                                time = "${f.time(t.startTime)} – ${f.time(t.endTime)}",
                                distance = t.distanceM / if (f.miles) 1609.344 else 1000.0,
                                unit = f.distanceUnit.uppercase(),
                                stats = listOf(
                                    ShareCard.Stat(labelDuration, f.duration(t.totalMs)), ShareCard.Stat(labelShareAvg, f.speed(t.avgMovingSpeed)),
                                    ShareCard.Stat(labelTop, f.speed(t.maxSpeed)), ShareCard.Stat(labelFluidity, "${t.smoothness}/100"),
                                ),
                            )
                        }
                        runCatching { ShareCard.share(context, bitmap, shareTitle) }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box {
                    OverlayButton(HejjeIcons.More, stringResource(R.string.action_more)) { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        @Composable
                        fun entry(text: Int, enabled: Boolean = true, action: () -> Unit) = DropdownMenuItem(
                            text = { Text(stringResource(text)) }, enabled = enabled, onClick = { menu = false; action() },
                        )
                        // Four groups: look closer, change the trip, take it elsewhere, remove it.
                        entry(R.string.segment_select, state.routes.isNotEmpty()) { onSegment() }
                        entry(R.string.replay_menu, state.routes.isNotEmpty()) { onReplay() }
                        entry(R.string.sighting_add, state.routes.isNotEmpty()) { onSighting(0) }
                        entry(R.string.follow_menu, state.routes.isNotEmpty()) {
                            haptics.confirm()
                            undo.show(
                                when (vm.followAlong()) {
                                    FollowAlong.Asked.STARTED -> msgFollowStarted
                                    FollowAlong.Asked.NOTIFIED -> msgFollowNotified
                                    FollowAlong.Asked.WAITING -> msgFollowWaiting
                                },
                            )
                        }
                        HorizontalDivider()
                        entry(R.string.detail_trim, state.chart.size > 2) { editPoint = 0; edit = EditMode.TRIM }
                        entry(R.string.detail_split, state.chart.size > 2) { editPoint = state.chart.size / 2; edit = EditMode.SPLIT }
                        entry(R.string.detail_merge, state.previous != null || state.next != null) { merging = true }
                        HorizontalDivider()
                        entry(R.string.detail_export_pdf, state.stats != null) {
                            val day = trip?.let { Insights.dayOf(it.startTime, ZoneId.systemDefault()) } ?: LocalDate.now()
                            pdf.launch("hejje-$day-${trip?.let { f.time(it.startTime).replace(":", "") }}.pdf")
                        }
                        entry(R.string.detail_export_gpx) {
                            val day = trip?.let { Insights.dayOf(it.startTime, ZoneId.systemDefault()) } ?: LocalDate.now()
                            gpx.launch("hejje-$day-${trip?.let { f.time(it.startTime).replace(":", "") }}.gpx")
                        }
                        HorizontalDivider()
                        entry(R.string.action_delete) { vm.delete { u -> haptics.confirm(); undo.show(if (u != null) msgDeleted else msgFailed, u) } }
                    }
                }
            }
        }
    }

    wild.places.getOrNull(wildPlace)?.let { WildPlaceSheet(it, wild.month, f) { wildPlace = -1 } }

    naming?.let { p ->
        StopNameSheet(onDismiss = { naming = null }) { purpose, name ->
            haptics.confirm()
            vm.nameStop(p, purpose, name)
            naming = null
        }
    }

    if (merging) {
        // Merge with the trip just before or just after, saying when each was.
        AlertDialog(
            onDismissRequest = { merging = false },
            title = { Text(stringResource(R.string.detail_merge)) },
            text = {
                Column {
                    state.previous?.let { p ->
                        TextButton(onClick = { merging = false; vm.merge(p.id) { u -> haptics.confirm(); undo.show(if (u != null) msgMerged else msgFailed, u) } }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.detail_merge_previous_at, f.time(p.startTime) + " – " + f.time(p.endTime)), modifier = Modifier.fillMaxWidth())
                        }
                    }
                    state.next?.let { n ->
                        TextButton(onClick = { merging = false; vm.merge(n.id) { u -> haptics.confirm(); undo.show(if (u != null) msgMerged else msgFailed, u) } }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.detail_merge_next_at, f.time(n.startTime) + " – " + f.time(n.endTime)), modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { merging = false }) { Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant) } },
        )
    }

    if (choosingVehicle && trip != null) {
        VehicleChooser(
            state.settings.vehicles, state.settings.vehicle(trip.vehicleId).id, trip.passenger,
            onDone = { id, passenger -> choosingVehicle = false; vm.setVehicle(id, passenger) },
            onDismiss = { choosingVehicle = false },
        )
    }
    if (newTag) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newTag = false },
            title = { Text(stringResource(R.string.detail_new_tag)) },
            text = { OutlinedTextField(name, { name = it.take(24) }, singleLine = true, placeholder = { Text(stringResource(R.string.detail_tag_name)) }) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { vm.setTag(name, true); newTag = false }) {
                    Text(stringResource(R.string.action_add), color = palette.accentText)
                }
            },
            dismissButton = { TextButton(onClick = { newTag = false }) { Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant) } },
        )
    }

    val mode = edit
    if (mode != null && state.chart.size > 2) {
        val last = (state.chart.size - 1).toFloat()
        var range by remember(mode) { mutableStateOf(0f..last) }
        var cut by remember(mode) { mutableFloatStateOf(last / 2) }
        val sliderColors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent)
        ModalBottomSheet(onDismissRequest = { edit = null }, containerColor = colors.surfaceContainerLow) {
            Column(Modifier.padding(horizontal = ScreenPadding).padding(bottom = 24.dp)) {
                Text(stringResource(if (mode == EditMode.TRIM) R.string.detail_trim else R.string.detail_split), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(if (mode == EditMode.TRIM) R.string.detail_trim_hint else R.string.detail_split_hint),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                )
                if (mode == EditMode.TRIM) {
                    RangeSlider(
                        value = range, valueRange = 0f..last, colors = sliderColors,
                        onValueChange = {
                            editPoint = (if (it.start != range.start) it.start else it.endInclusive).roundToInt()
                            range = it
                        },
                    )
                    Text(
                        f.time(state.chart.times[range.start.roundToInt()]) + " – " + f.time(state.chart.times[range.endInclusive.roundToInt()]),
                        style = MaterialTheme.typography.titleMedium,
                    )
                } else {
                    Slider(value = cut, valueRange = 1f..(last - 1).coerceAtLeast(1f), colors = sliderColors, onValueChange = { cut = it; editPoint = it.roundToInt() })
                    Text(f.time(state.chart.times[cut.roundToInt()]), style = MaterialTheme.typography.titleMedium)
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { edit = null }) { Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant) }
                    TextButton(onClick = {
                        val t = trip ?: return@TextButton
                        haptics.confirm()
                        val from = if (range.start.roundToInt() == 0) t.startTime else state.chart.times[range.start.roundToInt()]
                        val to = if (range.endInclusive.roundToInt() >= state.chart.size - 1) t.endTime else state.chart.times[range.endInclusive.roundToInt()]
                        when (mode) {
                            EditMode.TRIM -> vm.trim(from, to) { u -> undo.show(if (u != null) msgTrimmed else msgFailed, u) }
                            EditMode.SPLIT -> vm.split(state.chart.times[cut.roundToInt()]) { u -> undo.show(if (u != null) msgSplit else msgFailed, u) }
                        }
                        edit = null
                    }) { Text(stringResource(R.string.action_apply), color = palette.accentText) }
                }
            }
        }
    }
}

/** "First ≈ 0.6 km from where you parked not recorded · not in the figures", or, unknown, that the start wasn't recorded. */
@Composable
internal fun startGapText(gap: com.canis.hejje.domain.StartGap, metres: Double?, f: Formatter): String =
    startGapText(androidx.compose.ui.platform.LocalResources.current, gap, metres, f)

internal fun startGapText(res: android.content.res.Resources, gap: com.canis.hejje.domain.StartGap, metres: Double?, f: Formatter): String =
    if (metres == null) {
        res.getString(R.string.detail_gap_unknown)
    } else {
        res.getString(
            if (gap.from == com.canis.hejje.domain.StartGap.HOME) R.string.detail_gap_home else R.string.detail_gap_parked,
            f.distance(metres),
        )
    }
