package com.canis.hejje.ui.detail

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.PlaceRepository
import com.canis.hejje.domain.Coverage
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.HardEvent
import com.canis.hejje.domain.HardEvents
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.Moment
import com.canis.hejje.domain.Places
import com.canis.hejje.domain.PrivacyZones
import com.canis.hejje.domain.TimelineEntry
import com.canis.hejje.domain.Wildlife
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeDialog
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.MomentIcons
import com.canis.hejje.ui.components.Pick
import com.canis.hejje.ui.components.PullSheet
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.SheetShape
import com.canis.hejje.ui.components.SheetTitle
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.Tone
import com.canis.hejje.ui.components.VehicleChooser
import com.canis.hejje.ui.components.VehicleLabel
import com.canis.hejje.ui.components.countUp
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.components.onlyHeadWhenDown
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.components.sliderColors
import com.canis.hejje.ui.components.tripLabel
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.map.MapButton
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapEdge
import com.canis.hejje.ui.map.MapLook
import com.canis.hejje.ui.map.MapSizeButton
import com.canis.hejje.ui.map.OverlayButton
import com.canis.hejje.ui.map.PartPicker
import com.canis.hejje.ui.map.RecentreButton
import com.canis.hejje.ui.map.RouteSketch
import com.canis.hejje.ui.map.StatusIcons
import com.canis.hejje.ui.map.TripMap
import com.canis.hejje.ui.map.WildMark
import com.canis.hejje.ui.map.mapFrame
import com.canis.hejje.ui.map.partText
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.share.PaperMap
import com.canis.hejje.ui.share.ShareCard
import com.canis.hejje.ui.share.SharePage
import com.canis.hejje.ui.share.TripReport
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.trips.tripTitle
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class EditMode { TRIM, SPLIT }

/** Slightly longer than the 300 ms screen transition. */
private const val MAP_AFTER_TRANSITION_MS = 320L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TripDetailScreen(
    tripId: Long,
    onBack: () -> Unit,
    onSegment: () -> Unit = {},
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
    val msgGpxSaved = stringResource(R.string.detail_gpx_saved)
    val shareTitle = stringResource(R.string.action_share)
    val labelDistance = stringResource(R.string.stat_distance)
    val labelDuration = stringResource(R.string.stat_time)
    val labelAvg = stringResource(R.string.stat_avg_speed)
    val labelShareAvg = stringResource(R.string.share_avg_speed)
    val labelTop = stringResource(R.string.stat_max_speed)
    val labelFluidity = stringResource(R.string.stat_smoothness)
    val labelMoving = stringResource(R.string.stat_moving)

    val gpx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null) vm.exportGpx(uri) { ok -> undo.show(if (ok) msgGpxSaved else msgFailed) }
    }


    val item = state.item
    val trip = item?.trip
    val places = com.canis.hejje.ui.LocalPlaces.current
    val title = trip?.let { tripTitle(it, f, places) }.orEmpty()
    val res = androidx.compose.ui.platform.LocalResources.current
    /** The trip as its report tells it. Hidden places stay out: the route is cut and their names left out. */
    suspend fun report(): TripReport.Content? {
        val t = state.item?.trip ?: return null
        val s = state.stats ?: return null
        val hidden = vm.zones()
        val names = vm.timelineNames.names.value
        // Hidden places stay out of the report, as on the share card: the route is cut and their names left out.
        fun named(lat: Double, lon: Double, name: String?) = if (PrivacyZones.inside(lat, lon, hidden)) res.getString(R.string.pdf_private) else name
        fun row(e: TimelineEntry): TripReport.Row = when (e) {
            is TimelineEntry.Point -> {
                val kind = res.getString(
                    when (e.kind) { TimelineEntry.Kind.START -> R.string.tl_start; TimelineEntry.Kind.PARKED -> R.string.stop_parked; TimelineEntry.Kind.UNRECORDED -> R.string.stat_unrecorded; TimelineEntry.Kind.END -> R.string.tl_finish },
                )
                val name = named(
                    e.lat, e.lon,
                    Places.placeAt(e.lat, e.lon, places)?.name
                        ?: (if (e.kind == TimelineEntry.Kind.START) t.startPlace else null)
                        ?: (if (e.kind == TimelineEntry.Kind.END) t.endPlace else null)
                        ?: names[PlaceRepository.keyOf(e.lat, e.lon)],
                )
                TripReport.Row(f.time(e.time), name ?: kind, if (e.kind == TimelineEntry.Kind.PARKED || e.kind == TimelineEntry.Kind.UNRECORDED) kind + " · " + f.duration(e.durationMs) else kind)
            }
            is TimelineEntry.Day -> TripReport.Row("", f.dayLabel(e.day, e.day.minusYears(1)), f.distance(e.distanceM) + " · " + f.duration(e.driveMs))
            is TimelineEntry.Leg -> TripReport.Row(
                "", "",
                listOf(
                    f.distance(e.distanceM), f.duration(e.end - e.start),
                    res.getString(R.string.tl_avg, f.speed(e.avgSpeed)), res.getString(R.string.tl_top, f.speed(e.maxSpeed)),
                ).joinToString(" · "),
            )
        }
        // Moments keep their number on the map, in the order they came; those in hidden places stay out.
        val marked = vm.moments.value.filter { m -> m.lat == null || m.lon == null || !PrivacyZones.inside(m.lat, m.lon, hidden) }
        val numbers = marked.withIndex().associate { (n, m) -> m.id to "${n + 1}" }
        val rows = state.timeline.map { e -> e.at to row(e) } +
            marked.map { m ->
                val kind = MomentIcons.label(res, m.kind)
                m.time to TripReport.Row(f.time(m.time), m.name.ifEmpty { kind }, listOf(if (m.name.isEmpty()) "" else kind, m.note).filter { it.isNotEmpty() }.joinToString(" · "), numbers[m.id])
            }
        val secret = PrivacyZones.inside(t.startLat, t.startLon, hidden) || PrivacyZones.inside(t.endLat, t.endLon, hidden)
        return TripReport.Content(
            title = if (secret) {
                Insights.dayOf(t.startTime, ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy"))
            } else title,
            // Its title is the date already where the places are private.
            date = (if (secret) "" else f.dateSpan(t.startTime, t.endTime)).ifEmpty { f.span(t.startTime, t.endTime) } +
                "  ·  " + state.settings.vehicle(t.vehicleId).tripLabel(context, t.passenger),
            stats = s, cruising = t.cruising,
            routes = state.segments.flatMap { PrivacyZones.trim(it.data.route, hidden) },
            timeline = rows.sortedBy { it.first }.map { it.second },
            marks = marked.mapNotNull { m -> if (m.lat != null && m.lon != null) PaperMap.Mark(m.lat, m.lon, numbers.getValue(m.id)) else null },
            speeds = state.chart.speeds, alts = state.chart.alts,
            events = if (t.passenger || state.settings.vehicle(t.vehicleId).unset) emptyList() else HardEvents.of(state.segments, state.settings.vehicle(t.vehicleId)).filterNot { PrivacyZones.inside(it.lat, it.lon, hidden) },
            obd = if (state.settings.obdEnabled && !t.passenger) state.obd else null,
            passenger = t.passenger, unset = state.settings.vehicle(t.vehicleId).unset,
            baro = t.baro, tags = item?.tags?.map { it.name }.orEmpty(), note = t.note,
            gapNote = state.startGap?.let { startGapText(res, it, state.startGapM, f) }.orEmpty(),
            cover = vm.cover.value, roads = vm.ground.value.roads,
        )
    }
    var sharing by rememberSaveable { mutableStateOf(false) }
    var marking by rememberSaveable { mutableStateOf(false) }
    // A stop or leg tapped in the timeline: where the map flies to, and the stop's spot.
    var focus by remember { mutableStateOf<List<Pair<Double, Double>>?>(null) }
    // Naming a parked stop from the timeline.
    var naming by remember { mutableStateOf<TimelineEntry.Point?>(null) }
    val moments by vm.moments.collectAsStateWithLifecycle()
    var saying by remember { mutableStateOf<Moment?>(null) }
    // Where a finger on a graph is: the map goes along.
    var follow by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var spot by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    // The map can fill the screen; it shows the drive's own light, the whole of it or one day or night at a time.
    val usual by vm.usual.collectAsStateWithLifecycle()
    val cover by vm.cover.collectAsStateWithLifecycle()
    val wild by vm.wild.collectAsStateWithLifecycle()
    val ground by vm.ground.collectAsStateWithLifecycle()
    val mine by vm.mine.collectAsStateWithLifecycle()
    val hiding by vm.hiding.collectAsStateWithLifecycle()
    var wildPlace by rememberSaveable { mutableIntStateOf(-1) }
    // The animals of each wild part of the drive, loosely in it (without the land, one on the road), and the user's own.
    val marks = remember(wild, mine, moments, hiding) {
        wild.places.flatMapIndexed { i, p ->
            val s = p.found.stretch
            if (p.spots.isEmpty()) listOfNotNull(p.found.mark?.let { WildMark("w$i", s.lat, s.lon, it, false, s.time, beside = true) })
            else Wildlife.shown(p.found).zip(p.spots).mapIndexed { n, (animal, at) -> WildMark("w$i", at.first, at.second, animal, false, s.time, rank = n) }
        } +
            mine.filterNot { PrivacyZones.inside(it.entity.lat, it.entity.lon, hiding) }.map { WildMark("m${it.entity.id}", it.entity.lat, it.entity.lon, it.animal, true, it.passed) } +
            moments.mapNotNull { m -> m.lat?.let { la -> m.lon?.let { lo -> WildMark("k${m.id}", la, lo, null, true, m.time, moment = m.kind) } } }.filterNot { PrivacyZones.inside(it.lat, it.lon, hiding) }
    }
    val sky by vm.sky.collectAsStateWithLifecycle()
    val sheet = rememberPullSheet()
    val list = rememberLazyListState()
    val full = sheet.rest == PullSheet.Stop.DOWN
    var part by rememberSaveable { mutableIntStateOf(0) }
    var look by remember { mutableStateOf(MapLook()) }
    BackHandler(full) { sheet.go(PullSheet.Stop.MIDDLE) }
    StatusIcons(look.topDark)
    val centre = remember { MapCentre() }
    // While one day or night is shown, a place in another one brings that one.
    fun showPartAt(time: Long) { if (part != 0) sky.scene?.takeIf { it.parts.isNotEmpty() }?.let { part = it.partAt(time) } }
    val highlightIndex = if (edit != null) editPoint else selected
    val highlight = spot ?: state.chart.takeIf { highlightIndex in 0 until it.size }?.let { it.lat[highlightIndex] to it.lon[highlightIndex] }

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(palette.mapBackground)) {
        // The page is a sheet over the map. The map keeps its size, and slides half as far as the sheet
        // so its middle stays the middle of what one sees: resizing it while pulling would stutter.
        val height = constraints.maxHeight.toFloat()
        val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        var headPx by rememberSaveable { mutableIntStateOf(0) }
        var touched by remember { mutableFloatStateOf(0f) }
        // Up, the page has the screen, with a strip of the map behind the buttons.
        val strip = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 72.dp
        val up = with(density) {
            val low = height - (if (headPx > 0) headPx.toFloat() else 96.dp.toPx()) - navigation.toPx()
            remember(height, low, strip) {
                strip.toPx().coerceAtMost(low).also { sheet.measure(it, (height * 0.55f).coerceIn(it, low), low) }
            }
        }
        // With the page all the way up the map is a strip: the sheet's edge comes down over what is above the
        // graph or place touched, which stays where it is, under the finger.
        fun showMap() = with(density) {
            sheet.uncover(touched, keep = 190.dp.toPx(), least = height * 0.36f, most = height - navigation.toPx() - 96.dp.toPx(), list::dispatchRawDelta)
        }
        val frame = mapFrame(full = false, topButtons = true, cover = with(density) { (height - sheet.at(if (sheet.rest == PullSheet.Stop.UP) PullSheet.Stop.MIDDLE else sheet.rest)).toDp() })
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
                    visible = mapReady && state.routes.isNotEmpty(),
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)),
                    exit = androidx.compose.animation.ExitTransition.None,
                ) {
                    TripMap(
                        routes = state.routes, modifier = Modifier.fillMaxSize(),
                        bySpeed = bySpeed, byFuel = byFuel, markers = state.markers, highlight = highlight, dashed = state.startGapLine,
                        description = stringResource(R.string.detail_map_description, title), focus = focus, follow = follow,
                        scene = sky.scene, ground = sky.ground, part = part, frame = frame, onLook = { look = it }, centre = centre, onDrawn = { mapDrawn = true },
                        wild = marks, onWild = { id -> haptics.tick(); id.drop(1).toLong().let { when (id[0]) { 'w' -> wildPlace = it.toInt(); 'k' -> saying = moments.firstOrNull { m -> m.id == it }; else -> onSighting(it) } } },
                    )
                }
                // The route itself is there from the first moment; the map comes in behind it.
                androidx.compose.animation.AnimatedVisibility(
                    visible = !mapDrawn, enter = androidx.compose.animation.EnterTransition.None,
                    exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(260, delayMillis = 120)),
                ) { RouteSketch(state.routes, state.markers, frame, Modifier.fillMaxSize()) }
            }
            // These ride on the sheet's edge, and go when it comes up to the buttons on top.
            if (sheet.top > up + with(density) { 96.dp.toPx() }) Box(Modifier.fillMaxSize().offset { IntOffset(0, (sheet.top - height).roundToInt()) }) {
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
                        modifier = Modifier.minimumInteractiveComponentSize(),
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
                Modifier.fillMaxWidth().height(with(density) { (height - up).toDp() }).offset { IntOffset(0, sheet.top.roundToInt()) }.nestedScroll(sheet.scroll)
                    .pointerInput(Unit) { awaitEachGesture { touched = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position.y } },
                shape = SheetShape, color = colors.background, shadowElevation = 4.dp,
            ) {
            LazyColumn(
                Modifier.fillMaxSize().imePadding().onlyHeadWhenDown(sheet, headPx, colors.background), list,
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
                            Modifier.align(Alignment.CenterHorizontally).size(96.dp, 28.dp)
                                .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = pull) {
                                    sheet.step()
                                }.semantics { contentDescription = pull },
                            contentAlignment = Alignment.TopCenter,
                        ) { Box(Modifier.padding(top = 12.dp).size(44.dp, 5.dp).clip(CircleShape).background(colors.onSurfaceVariant.copy(alpha = .55f))) }
                        // Its place is kept while the light is worked out, so that the name does not jump.
                        if (!sky.ready) Spacer(Modifier.height(62.dp))
                        sky.scene?.let { PartPicker(it, part, Modifier.padding(top = 4.dp, bottom = 12.dp)) { p -> haptics.tick(); part = p; centre.recentre() } }
                        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                        // The row is as tall as its touch target, so the gaps around the text come with it.
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                            Text(
                                f.daySpan(trip.startTime, trip.endTime),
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
                            TextAction(onClick = { choosingVehicle = true }) { Text(stringResource(R.string.action_change)) }
                        }
                    }
                    val parkedMs = parkedMs(trip.stoppedMs, cover)
                    StatRow(last = false, gap = 8.dp) {
                        StatTile(labelDistance, f.distanceValue(countUp(trip.distanceM.toFloat()).toDouble()) + " " + f.distanceUnit, Modifier.weight(1f), tone = Tone.DISTANCE)
                        StatTile(timeLabel(parkedMs), timeText(countUp(trip.driveMs.toFloat()).toLong(), parkedMs, f), Modifier.weight(1.25f), tone = Tone.TIME)
                        StatTile(stringResource(R.string.stat_moving), f.duration(countUp(trip.movingMs.toFloat()).toLong()), Modifier.weight(1f))
                    }
                    StatRow(first = false) {
                        StatTile(labelAvg, f.speed(countUp(trip.avgMovingSpeed)), Modifier.weight(1f))
                        StatTile(stringResource(R.string.stat_cruising), cruisingText(trip.cruising, trip.movingMs, f), Modifier.weight(1.25f))
                        StatTile(stringResource(R.string.stat_max_speed), f.speed(trip.maxSpeed), Modifier.weight(1f))
                    }
                    // New on this drive: said here too, for the car's health is far down the page.
                    val fault by vm.fault.collectAsStateWithLifecycle()
                    fault?.takeIf { state.settings.obdEnabled }?.let { new ->
                        val codes by vm.codes.collectAsStateWithLifecycle()
                        Spacer(Modifier.height(8.dp))
                        ListRow(
                            com.canis.hejje.data.NewFaults.text(new, codes) { id, a -> res.getString(id, *a) }, null,
                            { ShapeMark(HejjeIcons.Warning, blob = Blob.TRIANGLE, back = colors.tertiaryContainer, ink = colors.onTertiaryContainer) }, inset = 0.dp,
                            end = { Icon(HejjeIcons.ChevronDown, null, tint = colors.onSurfaceVariant) },
                        ) {
                            haptics.tick()
                            // The car's health is the foot of its section, just above the route's.
                            val below = if (state.engine != null && state.settings.showEngine) 2 else 1
                            scope.launch { list.animateScrollToItem(list.layoutInfo.totalItemsCount - below, -(list.layoutInfo.viewportSize.height * .6f).toInt()) }
                        }
                    }
                    sky.scene?.let { partText(it, part, f, state.segments) }?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
                    // Started by motion: the first part isn't in the figures above, and the page says so.
                    state.startGap?.let { gap ->
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Top) {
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
                    FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.allTags.forEach { tag ->
                            val on = item.tags.any { it.id == tag.id }
                            Pick(
                                selected = on, onClick = { haptics.tick(); vm.setTag(tag.name, !on) }, label = { Text(tag.name) }
                            )
                        }
                        Pick(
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
                    Field(
                        value = note, onValueChange = { note = it }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        placeholder = { Text(stringResource(R.string.detail_note_hint)) }, minLines = 1, maxLines = 6,
                    )
                }
                val stats = state.stats
                if (stats != null) {
                    val chart = state.chart
                    val pick: (Int) -> Unit = { if (it != selected) haptics.tick(); selected = it; spot = null; picked = null
                        chart.times.getOrNull(it)?.let(::showPartAt)
                        if (it in 0 until chart.size) { follow = chart.lat[it] to chart.lon[it]; showMap() }
                    }
                    item(key = "timeline") {
                        TimeSection(stats, f, cover) {
                            if (state.timeline.size > 2 || moments.isNotEmpty()) {
                                val names by vm.timelineNames.names.collectAsStateWithLifecycle()
                                val lookups = timelineLookups(state.timeline, trip.startPlace, trip.endPlace)
                                LaunchedEffect(lookups) { vm.timelineNames.lookUp(lookups) }
                                TripTimeline(
                                    state.timeline, names, trip.startPlace, trip.endPlace, f,
                                    onName = { naming = it }, moments = moments, onMoment = { haptics.tick(); saying = it },
                                ) { points, at, time ->
                                    haptics.tick()
                                    showPartAt(time)
                                    focus = points
                                    spot = at
                                    showMap()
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
                        TripSpeed(stats, chart, selected, pick, f, stringResource(R.string.detail_chart_description, f.speed(trip.avgMovingSpeed), f.speed(trip.maxSpeed)))
                    }
                    item(key = "elevation") {
                        TripElevation(stats, chart, selected, pick, trip.baro, f)
                    }
                    if (ground.roads.isNotEmpty()) item(key = "roads") { RoadSection(ground.roads, f) }
                    if (Extras.long(trip.distanceM) && ground.lands.isNotEmpty()) item(key = "land") { LandSection(ground.lands, trip.distanceM, f) }
                    item(key = "style") {
                        val vehicle = state.settings.vehicle(trip.vehicleId)
                        val events = remember(state.segments, vehicle) { if (trip.passenger || vehicle.unset) emptyList() else HardEvents.of(state.segments, vehicle) }
                        StyleSection(
                            stats, f, events, picked,
                            onPick = { e ->
                                picked = e
                                // Show where it happened on the map, and line the other charts up with it.
                                spot = e?.let { it.lat to it.lon }
                                if (e != null) { haptics.tick(); follow = e.lat to e.lon; showPartAt(e.at); showMap() }
                                if (e != null && chart.size > 0) {
                                    selected = chart.times.indices.minBy { kotlin.math.abs(chart.times[it] - e.at) }
                                }
                            },
                            cursorAt = chart.times.getOrNull(selected),
                            passenger = trip.passenger, unset = vehicle.unset, seen = cover?.hardSeen, score = cover?.fluidity ?: Coverage.Score.MEASURED, chart = chart,
                        )
                    }
                    if (obdStats != null) item(key = "obd") {
                        val intake by vm.intake.collectAsStateWithLifecycle()
                        val codes by vm.codes.collectAsStateWithLifecycle()
                        ObdSections(obdStats, f, codes, cover?.healthRead) { IntakeSection(intake, selected, pick, remember(chart, f) { chart.over(f) }) }
                    }
                    item(key = "route") { RouteSection(stats.shape, f) }
                    // The engine rests here, past everything else; only when the adapter saw the drive.
                    val engine = state.engine
                    if (engine != null && obdStats != null && state.settings.showEngine) item(key = "engine") {
                        val context = LocalContext.current
                        val lines = remember(engine, f) { com.canis.hejje.engine.EngineVoice.trip(context, engine, f) }
                        com.canis.hejje.ui.engine.EngineRest(engine.main, lines) {
                            com.canis.hejje.ui.engine.MoodGraph(engine, f, chart, chart.times.getOrNull(selected)) { run ->
                                if (run == null) { focus = null; spot = null; return@MoodGraph }
                                haptics.tick()
                                showMap()
                                showPartAt((run.from + run.to) / 2)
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
            Spacer(Modifier.weight(1f))
            Row {
                OverlayButton(HejjeIcons.Share, shareTitle) { if (trip != null) { haptics.confirm(); sharing = true } }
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
                        if (trip?.passenger == false) entry(R.string.route_mark, state.routes.isNotEmpty()) { marking = true }
                        entry(R.string.sighting_add, state.routes.isNotEmpty()) { onSighting(0) }
                        HorizontalDivider()
                        entry(R.string.detail_trim, state.chart.size > 2) { editPoint = 0; edit = EditMode.TRIM }
                        entry(R.string.detail_split, state.chart.size > 2) { editPoint = state.chart.size / 2; edit = EditMode.SPLIT }
                        entry(R.string.detail_merge, state.previous != null || state.next != null) { merging = true }
                        HorizontalDivider()
                        entry(R.string.share_trip, state.stats != null) { sharing = true }
                        HorizontalDivider()
                        entry(R.string.action_delete) { vm.delete { u -> haptics.confirm(); undo.show(if (u != null) msgDeleted else msgFailed, u) } }
                    }
                }
            }
        }
    }

    if (marking) com.canis.hejje.ui.routes.MarkRoute(tripId, f) { marking = false }
    if (sharing && trip != null) {
        // Hidden places are cut out before anything is drawn; no name of the trip is on the picture, for it could tell one.
        var hidden by remember { mutableStateOf<List<com.canis.hejje.domain.Zone>?>(null) }
        LaunchedEffect(Unit) { hidden = vm.zones() }
        val card = remember(state.segments, hidden, cover, trip) {
            hidden?.let { zones ->
                val zone = ZoneId.systemDefault()
                val from = Insights.dayOf(trip.startTime, zone)
                val to = Insights.dayOf(trip.endTime, zone)
                val day = DateTimeFormatter.ofPattern("EEE d MMM")
                val year = DateTimeFormatter.ofPattern("EEE d MMM yyyy")
                ShareCard.Content(
                    state.segments.flatMap { PrivacyZones.trim(it.data.route, zones) },
                    if (from == to) "${from.format(year)}, ${f.time(trip.startTime)} – ${f.time(trip.endTime)}"
                    else "${from.format(if (from.year == to.year) day else year)} ${f.time(trip.startTime)} – ${to.format(year)} ${f.time(trip.endTime)}",
                    f.distanceValue(trip.distanceM), f.distanceUnit,
                    listOf(
                        ShareCard.Stat(labelDuration, f.duration(trip.driveMs)), ShareCard.Stat(labelShareAvg, f.speed(trip.avgMovingSpeed)),
                        ShareCard.Stat(labelTop, f.speed(trip.maxSpeed)),
                        if (state.settings.vehicle(trip.vehicleId).hasFluidity(trip.passenger) && cover?.fluidity != Coverage.Score.NOT) ShareCard.Stat(labelFluidity, (if (cover?.fluidity == Coverage.Score.ABOUT) "≈ " else "") + "${trip.smoothness} / 100")
                        else ShareCard.Stat(labelMoving, f.duration(trip.movingMs)),
                    ),
                )
            }
        }
        val name = "hejje-${Insights.dayOf(trip.startTime, ZoneId.systemDefault())}-${f.time(trip.startTime).replace(":", "").replace(" ", "")}"
        val cut = hidden.orEmpty().any { z -> state.segments.any { s -> (0 until s.data.route.size).any { i -> com.canis.hejje.domain.Geo.distance(s.data.route.lat[i], s.data.route.lon[i], z.lat, z.lon) < z.radiusM } } }
        SharePage(card, ::report, f, name, cut, onGpx = { gpx.launch("$name.gpx") }) { sharing = false }
    }

    wild.places.getOrNull(wildPlace)?.let { WildPlaceSheet(it, wild.month, f) { wildPlace = -1 } }

    val own by vm.ownKinds.collectAsStateWithLifecycle()
    val kept = stringResource(R.string.moment_not_marked)
    val gone = stringResource(R.string.moment_deleted)
    if (naming != null || saying != null) {
        val m = saying
        val stop = naming
        val names by vm.timelineNames.names.collectAsStateWithLifecycle()
        val lat = m?.lat ?: stop?.lat
        val lon = m?.lon ?: stop?.lon
        val where = if (lat != null && lon != null) Places.placeAt(lat, lon, places)?.name ?: names[PlaceRepository.keyOf(lat, lon)] else null
        fun close() { naming = null; saying = null }
        MomentSheet(
            m, listOfNotNull(where, f.time(m?.time ?: stop!!.time)).joinToString(", "), own, onDismiss = ::close,
            onDelete = if (m == null) null else ({ haptics.confirm(); close(); vm.deleteMoment(m) { back -> if (back != null) undo.offer(gone) { back() } else undo.show(msgFailed) } }),
        ) { kind, name, note ->
            haptics.confirm()
            vm.saveMoment(m, stop, kind, name, note) { ok -> if (!ok) undo.show(kept) }
            close()
        }
    }

    if (merging) {
        // Merge with the trip just before or just after, saying when each was.
        HejjeDialog(
            onDismissRequest = { merging = false },
            title = { Text(stringResource(R.string.detail_merge)) },
            text = {
                Column {
                    state.previous?.let { p ->
                        TextAction(onClick = { merging = false; vm.merge(p.id) { u -> haptics.confirm(); undo.show(if (u != null) msgMerged else msgFailed, u) } }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.detail_merge_previous_at, f.daySpan(p.startTime, p.endTime)), modifier = Modifier.fillMaxWidth())
                        }
                    }
                    state.next?.let { n ->
                        TextAction(onClick = { merging = false; vm.merge(n.id) { u -> haptics.confirm(); undo.show(if (u != null) msgMerged else msgFailed, u) } }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.detail_merge_next_at, f.daySpan(n.startTime, n.endTime)), modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextAction(onClick = { merging = false }) { Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant) } },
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
        HejjeDialog(
            onDismissRequest = { newTag = false },
            title = { Text(stringResource(R.string.detail_new_tag)) },
            text = { Field(name, { name = it.take(24) }, singleLine = true, placeholder = { Text(stringResource(R.string.detail_tag_name)) }) },
            confirmButton = {
                TextAction(enabled = name.isNotBlank(), onClick = { vm.setTag(name, true); newTag = false }) {
                    Text(stringResource(R.string.action_add))
                }
            },
            dismissButton = { TextAction(onClick = { newTag = false }) { Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant) } },
        )
    }

    val mode = edit
    if (mode != null && state.chart.size > 2) {
        val last = (state.chart.size - 1).toFloat()
        var range by remember(mode) { mutableStateOf(0f..last) }
        var cut by remember(mode) { mutableFloatStateOf(last / 2) }
        val sliderColors = sliderColors()
        ModalBottomSheet(onDismissRequest = { edit = null }, containerColor = colors.background) {
            Column(Modifier.padding(horizontal = ScreenPadding).padding(bottom = 24.dp)) {
                SheetTitle(stringResource(if (mode == EditMode.TRIM) R.string.detail_trim else R.string.detail_split), stringResource(if (mode == EditMode.TRIM) R.string.detail_trim_hint else R.string.detail_split_hint), inset = 0.dp)
                if (mode == EditMode.TRIM) {
                    RangeSlider(
                        value = range, valueRange = 0f..last, colors = sliderColors,
                        onValueChange = {
                            editPoint = (if (it.start != range.start) it.start else it.endInclusive).roundToInt()
                            range = it
                        },
                    )
                    Text(
                        state.chart.time(range.start.roundToInt(), f) + " – " + state.chart.time(range.endInclusive.roundToInt(), f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                } else {
                    Slider(value = cut, valueRange = 1f..(last - 1).coerceAtLeast(1f), colors = sliderColors, onValueChange = { cut = it; editPoint = it.roundToInt() })
                    Text(f.time(state.chart.times[cut.roundToInt()]), style = MaterialTheme.typography.titleMedium)
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextAction(onClick = { edit = null }) { Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant) }
                    TextAction(onClick = {
                        val t = trip ?: return@TextAction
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
