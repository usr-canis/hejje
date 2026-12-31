package com.canis.hejje.ui.live

import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toColorInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.toMoment
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Moments
import com.canis.hejje.recording.LiveState
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.PullSheet
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.detail.TimeSection
import com.canis.hejje.ui.detail.TripElevation
import com.canis.hejje.ui.detail.TripSpeed
import com.canis.hejje.ui.detail.TripTimeline
import com.canis.hejje.ui.detail.timelineLookups
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.map.MapButton
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapEngine
import com.canis.hejje.ui.map.MapFrame
import com.canis.hejje.ui.map.MapGround
import com.canis.hejje.ui.map.MapLand
import com.canis.hejje.ui.map.MapStyle
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.FigureStyle
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.LocalReduceMotion
import com.canis.hejje.ui.trips.DriveButtons
import com.canis.hejje.ui.trips.ShownSpeed
import com.canis.hejje.ui.trips.Signals
import com.canis.hejje.ui.trips.WarningLine
import com.canis.hejje.ui.trips.elapsed
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView

/**
 * The drive being recorded, live: a sheet over its map, like a trip's page. Down, it leaves the speed,
 * the road and the area; in the middle also the drive's figures and Stop; up, the drive so far.
 * The screen stays on while it is open.
 */
@Composable
internal fun LiveScreen(onBack: () -> Unit) {
    val vm = hejjeViewModel { LiveViewModel(it) }
    val container = LocalContainer.current
    val now by vm.live.collectAsStateWithLifecycle()
    // Kept while the page slides away after the drive ended.
    val kept = remember { arrayOfNulls<LiveState>(1) }
    now?.let { kept[0] = it }
    val back by rememberUpdatedState(onBack)
    LaunchedEffect(now == null) { if (now == null) back() }
    val live = kept[0] ?: return
    val settings by vm.settings.collectAsStateWithLifecycle()
    val obd by container.obd.live.collectAsStateWithLifecycle()
    val adapter = obd.takeIf { settings.obdEnabled }
    val f = rememberFormatter(settings.miles)
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val owner = LocalLifecycleOwner.current
    val sheet = rememberPullSheet()
    val read = sheet.rest != PullSheet.Stop.DOWN
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.follow() } }
    LaunchedEffect(owner, read) { if (read) owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.tell() } }

    val centre = remember { MapCentre() }
    val place = remember { LivePlaceNames() }
    val reserve by vm.reserve.collectAsStateWithLifecycle()
    val soFar by vm.soFar.collectAsStateWithLifecycle()
    var look by remember { mutableStateOf<List<Pair<Double, Double>>?>(null) }
    var selected by remember { mutableIntStateOf(-1) }

    SheetPage(
        sheet, rememberLazyListState(), onBack, centre,
        map = { frame -> LiveMapView(vm, Modifier.fillMaxSize(), LiveKind.PAGE, frame, sheet, centre, place, look) },
        end = {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f), shadowElevation = 1.dp) {
                Box(Modifier.height(MapButton).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Signals(live, adapter, rememberNow(), MaterialTheme.colorScheme.onSurface, if (LocalPalette.current.isDark) Color(0xFFFFD98A) else Color(0xFF9A5B00))
                }
            }
        },
        head = {
            val area = reserve?.let { stringResource(R.string.live_reserve, it) } ?: place.area
            LiveHead(live, obd, place.road, area, f, MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.onSurfaceVariant)
            // With the speed, so it shows also while the map fills the screen.
            WarningLine(adapter, live.unwritten, Modifier.padding(top = 8.dp, bottom = 16.dp))
        },
        more = R.string.live_more,
        backLeaves = true,
    ) {
        item(key = "figures") {
            LiveFigures(live, f, MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.onSurfaceVariant)
            DriveButtons(live, Modifier.padding(top = 16.dp), mark = true)
        }
        val told = soFar?.takeIf { it.drive == live.startedAt }
        if (told == null) {
            if (vm.time() - live.startedAt < 90_000) item(key = "soon") {
                Text(
                    stringResource(R.string.live_soon), Modifier.padding(top = 28.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            item(key = "timeline") {
                TimeSection(told.stats, f, title = R.string.live_so_far) {
                    val names by vm.names.names.collectAsStateWithLifecycle()
                    // Where the vehicle is now is never looked up: it is gone again in a moment.
                    val lookups = timelineLookups(told.timeline, null, "")
                    LaunchedEffect(lookups) { vm.names.lookUp(lookups) }
                    val container = LocalContainer.current
                    val moments by remember(live.startedAt) { container.db.moments().observe().map { all -> Moments.during(all.map { it.toMoment() }, live.startedAt, Long.MAX_VALUE) } }.collectAsStateWithLifecycle(emptyList())
                    TripTimeline(told.timeline, names, null, place.road, f, moments = moments, ongoing = true) { points, _, _ -> haptics.tick(); look = points.toList(); sheet.showMap() }
                }
            }
            item(key = "speed") { TripSpeed(told.stats, told.chart, selected, { selected = it }, f, null, R.string.live_chart_hint) }
            item(key = "elevation") { TripElevation(told.stats, told.chart, selected, { selected = it }, told.baro, f) }
        }
    }
}

/** The road and area the vehicle is on, as the map says. */
@Stable
internal class LivePlaceNames {
    var road by mutableStateOf<String?>(null)
    var area by mutableStateOf<String?>(null)
}

/** Ticks every second while shown. */
@Composable
internal fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(com.canis.hejje.recording.DriveClock.app.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = com.canis.hejje.recording.DriveClock.app.now()
            delay(1_000)
        }
    }
    return now
}

/** The speed, and beside it the road and the area: always in view on the live page, also with the sheet down, and on the recording card. */
@Composable
internal fun LiveHead(live: LiveState, obd: com.canis.hejje.obd.ObdLive?, road: String?, area: String?, f: Formatter, text: Color, muted: Color, /** That it records is said above it already. */ told: Boolean = false) {
    val s = ShownSpeed.of(live, obd, rememberNow())
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 72.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val said = s.said(f)
        // As wide as a speed of three digits, so nothing beside it moves while the vehicle goes faster.
        Text(
            s.speed?.let { f.speedValue(it) } ?: "–", Modifier.widthIn(min = 124.dp).clearAndSetSemantics { contentDescription = said }, maxLines = 1,
            style = MaterialTheme.typography.displayLarge.copy(fontSize = 84.sp, lineHeight = 84.sp, letterSpacing = (-4).sp),
            color = if (s.unsure || s.speed == null) muted else text,
        )
        val status = stringResource(if (live.paused) R.string.drive_paused else if (live.hasFix) R.string.live_recording else R.string.notif_waiting_gps)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(f.speedUnit, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1)
            Text(
                road ?: area ?: if (told) "" else status, style = MaterialTheme.typography.titleMedium, color = text,
                maxLines = if (road != null && area != null) 1 else 3, overflow = TextOverflow.Ellipsis,
            )
            if (road != null && area != null) Text(area, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Distance and time, under the speed and the road. */
@Composable
internal fun LiveFigures(live: LiveState, f: Formatter, text: Color, muted: Color) {
    val now = rememberNow()
    @Composable
    fun figure(label: Int, value: String, modifier: Modifier) = Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = muted, maxLines = 1)
        Text(value, Modifier.padding(top = 2.dp), style = FigureStyle, color = text, maxLines = 1)
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(17.dp)) {
        figure(R.string.stat_distance, f.distance(live.distanceM), Modifier.width(FIRST))
        figure(R.string.live_time, elapsed(live.driveMs(now)), Modifier.weight(1f))
        live.parkedMs(now).takeIf { it > 0 }?.let { figure(R.string.live_parked, elapsed(it), Modifier.weight(1f)) }
    }
}

/** The first column of the figures: the speed, and the distance under it. */
private val FIRST = 148.dp

/** The recording card's picture of the drive so far: the whole route, and where the vehicle is on it. */
@Composable
internal fun LivePreview(modifier: Modifier = Modifier, place: LivePlaceNames = remember { LivePlaceNames() }) {
    val vm = hejjeViewModel { LiveViewModel(it) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.follow() } }
    LaunchedEffect(vm) { vm.road.collect { place.road = it } }
    LiveMapView(vm, modifier, LiveKind.DRIVE, place = place)
}

/** Where the vehicle is parked, with the arrow on it, or the tiger asleep; [justNow] it still has to lie down. */
@Composable
internal fun ParkedPreview(justNow: Boolean, modifier: Modifier = Modifier) {
    val vm = hejjeViewModel { LiveViewModel(it) }
    // Only once the map engine is there: the app opens without waiting for it.
    var ready by remember { mutableStateOf(MapEngine.ready) }
    var dark by remember { mutableStateOf(false) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    // Only a tiger has a head, and snores.
    var head by remember(settings.liveTiger) { mutableStateOf<PointF?>(null) }
    LaunchedEffect(Unit) {
        if (!ready) { withTimeoutOrNull(4_000) { snapshotFlow { MapEngine.ready }.first { it } }; ready = true }
    }
    Box(modifier) {
        if (ready) {
            LiveMapView(vm, Modifier.fillMaxSize(), LiveKind.PARKED, asleep = !justNow, onDark = { dark = it }, onHead = { head = it })
            // From just over its head, wherever that is; not before it sleeps.
            head?.let { h -> Snores(Color(LiveColors.of(dark).label.toColorInt()), Modifier.offset { IntOffset((h.x - 8.dp.toPx()).roundToInt(), (h.y - 17.dp.toPx()).roundToInt()) }) }
        }
    }
}

/** Three small z's rising from the sleeper, a few pictures a second: hardly any work. */
@Composable
private fun Snores(color: Color, modifier: Modifier) {
    val calm = LocalReduceMotion.current
    var at by remember { mutableFloatStateOf(-1f) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        delay(800)
        if (calm) { at = .5f; return@LaunchedEffect }
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { at = (System.currentTimeMillis() % 4_800) / 4_800f; delay(90) } }
    }
    Box(modifier.clearAndSetSemantics {}) {
        for (i in 0..2) Text(
            "z", Modifier.graphicsLayer {
                val t = if (at < 0) 0f else (at + i / 3f) % 1f
                alpha = if (at < 0) 0f else (minOf(t * 5, (1 - t) * 2.5f)).coerceIn(0f, .85f)
                translationX = -14.dp.toPx() * t; translationY = -34.dp.toPx() * t
                scaleX = .8f + .6f * t; scaleY = scaleX
            }, style = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold), color = color,
        )
    }
}

/**
 * The map, under the page's [sheet], or without one as a small picture. By day light and by night dark, as
 * the sun is there. Where the map engine is missing, the line and an arrow alone.
 */
@Composable
private fun LiveMapView(
    vm: LiveViewModel, modifier: Modifier, kind: LiveKind = LiveKind.PAGE, frame: MapFrame = MapFrame(false, 0.dp, 0.dp), sheet: PullSheet? = null,
    centre: MapCentre = remember { MapCentre() }, place: LivePlaceNames = remember { LivePlaceNames() }, look: List<Pair<Double, Double>>? = null,
    asleep: Boolean = false, onDark: (Boolean) -> Unit = {}, onHead: (PointF) -> Unit = {},
) {
    val overview = kind != LiveKind.PAGE
    val context = LocalContext.current
    val container = LocalContainer.current
    val density = LocalDensity.current
    val calm = LocalReduceMotion.current
    val theme = LocalPalette.current.isDark
    val settings by vm.settings.collectAsStateWithLifecycle()
    val line by vm.line.collectAsStateWithLifecycle()
    val fix by vm.fix.collectAsStateWithLifecycle()
    val places by vm.places.collectAsStateWithLifecycle()
    // Looked up again every minute: the sun sets while one drives.
    val minute = rememberNow() / 60_000
    val here = if (kind == LiveKind.PARKED) null else fix?.let { it.lat to it.lon }
    val spot = here ?: settings.parkedLat?.let { la -> settings.parkedLon?.let { lo -> la to lo } }
    val dark = remember(minute, spot == null) { spot?.let { (la, lo) -> LiveColors.night(la, lo, minute * 60_000) } ?: theme }
    LaunchedEffect(dark) { onDark(dark) }
    val colors = LiveColors.of(dark)
    val described = stringResource(R.string.live_map_description)
    // Another vehicle on the map: a map made anew.
    key(settings.liveTiger) {
        BoxWithConstraints(modifier.semantics { contentDescription = described }) {
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            // The map slides half as far as the sheet: what of it is free moves with it.
            fun free(top: Float?): Rect {
                if (top == null) return Rect(0, 0, width, height)
                val off = (height - top) / 2
                return with(density) { Rect(0, (off + frame.top.toPx()).roundToInt(), width, (off + top - 12.dp.toPx()).roundToInt()) }
            }
            val mapView = remember {
                try {
                    MapEngine.init(context, container)
                    MapView(
                        context,
                        MapLibreMapOptions.createFromAttributes(context).logoEnabled(false).compassEnabled(false).textureMode(true)
                            .attributionGravity(android.view.Gravity.BOTTOM or android.view.Gravity.END).attributionMargins(MapStyle.creditMargins(context, frame))
                            .foregroundLoadColor(colors.background.toColorInt())
                            // Where the vehicle was last parked, until the first position.
                            .apply { val la = settings.parkedLat; val lo = settings.parkedLon; if (la != null && lo != null) camera(CameraPosition.Builder().target(LatLng(la, lo)).zoom(15.0).build()) },
                    )
                } catch (_: Throwable) {
                    null
                }
            }
            if (mapView == null) {
                LiveCanvas(if (kind == LiveKind.PARKED) emptyList() else line, if (kind == LiveKind.PARKED) spot?.let { LiveFix(it.first, it.second, null, 0f, 0) } else fix, colors, free(sheet?.top), overview, Modifier.fillMaxSize())
                return@BoxWithConstraints
            }
            val puck = remember { PuckView(context) }
            val tiger = if (!settings.liveTiger) null else remember { TigerView(context, if (overview) 150 else 390, calm).also { it.overview = kind == LiveKind.DRIVE; it.parked = kind == LiveKind.PARKED; it.asleep = asleep; it.onHead = onHead } }
            val map = remember { LiveMap(mapView, tiger, puck, density.density, kind) }
            // A card scrolled away is kept, so that it need not be made again, but nothing in it moves.
            var seen by remember { mutableStateOf(true) }
            if (overview) {
                val list = LocalPinnableContainer.current
                DisposableEffect(list) { val pin = list?.pin(); onDispose { pin?.release() } }
            }
            val names by rememberUpdatedState(place)
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            DisposableEffect(mapView, lifecycle) {
                var started = false
                var resumed = false
                tiger?.onFailed = { if (started && seen) map.start() }
                mapView.onCreate(null)
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> { mapView.onStart(); started = true; if (seen) map.start() }
                        Lifecycle.Event.ON_RESUME -> { mapView.onResume(); resumed = true }
                        Lifecycle.Event.ON_PAUSE -> { mapView.onPause(); resumed = false }
                        Lifecycle.Event.ON_STOP -> { map.stop(); mapView.onStop(); started = false }
                        else -> Unit
                    }
                }
                map.onMoved = { centre.moved = it }
                map.onChanged = { if (kind == LiveKind.PAGE) names.road = map.road; names.area = map.area }
                lifecycle.addObserver(observer)
                mapView.getMapAsync(map::attach)
                onDispose {
                    lifecycle.removeObserver(observer)
                    map.detach()
                    if (resumed) mapView.onPause()
                    if (started) mapView.onStop()
                    mapView.onDestroy()
                }
            }
            // Under a sheet pulled all the way up there is hardly any map left: it stays as it was a little below that.
            LaunchedEffect(map, width, height, frame.top) { snapshotFlow { sheet?.let { maxOf(it.top, height * 0.32f) } }.collect { map.visible = free(it) } }
            // The land along the whole drive so far; it changes only every half degree.
            var styled by remember { mutableStateOf<org.maplibre.android.maps.Style?>(null) }
            DisposableEffect(map) { map.onStyle = { styled = it }; onDispose { map.onStyle = null } }
            val shown = remember(kind == LiveKind.PARKED, line.size / 50, spot?.let { (la, lo) -> (la * 20).toInt() to (lo * 20).toInt() }) {
                MapGround.box((if (kind == LiveKind.PARKED) emptySequence() else line.asSequence()) + listOfNotNull(spot).asSequence(), .5)
            }
            MapLand(styled, shown, colors.land, calm)
            LaunchedEffect(map, dark, settings.live3d) {
                puck.colors = colors
                tiger?.dark = dark
                map.setStyle("$dark:${settings.live3d}", LiveMapStyle.json(colors, settings.live3d && !overview))
            }
            LaunchedEffect(map, seen) { if (!seen) map.stop() else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) map.start() }
            if (!overview) LaunchedEffect(map, frame) {
                mapView.getMapAsync { m ->
                    val (l, t, r, b) = MapStyle.creditMargins(context, frame)
                    m.uiSettings.setAttributionMargins(l, t, r, b)
                    m.uiSettings.setAttributionTintColor(colors.labelMinor.toColorInt())
                }
            }
            if (kind == LiveKind.PARKED) LaunchedEffect(map, spot) { spot?.let { (la, lo) -> map.park(la, lo) } }
            else {
                LaunchedEffect(map, places) { map.setPlaces(places) }
                LaunchedEffect(map, line) { map.setRoute(line) }
                LaunchedEffect(map, fix) { fix?.let(map::setFix) }
                if (kind == LiveKind.PAGE) LaunchedEffect(map) { combine(vm.road, vm.roadKnown) { r, k -> r to k }.collect { (r, k) -> map.tellRoad(r, k) } }
                LaunchedEffect(map, centre.asked) { if (centre.asked > 0) map.recenter() }
                LaunchedEffect(map, look) { look?.let(map::look) }
                // The speed comes more often than the position.
                LaunchedEffect(map) {
                    vm.live.collect { l ->
                        val time = vm.time()
                        l?.let { LiveViewModel.liveSpeed(it, time) }?.let(map::setSpeed)
                        puck.fresh = l != null && time - l.lastFixAt <= LiveViewModel.FRESH_MS
                    }
                }
            }
            AndroidView(
                { FrameLayout(it).apply { addView(mapView); addView(puck); tiger?.let { t -> addView(t, FrameLayout.LayoutParams(t.side, t.side)) } } },
                Modifier.fillMaxSize().then(if (overview) Modifier.onGloballyPositioned { c -> seen = !c.boundsInWindow().isEmpty } else Modifier),
            )
        }
    }
}

/** The drive so far and the arrow, without a map. */
@Composable
private fun LiveCanvas(line: List<Pair<Double, Double>>, fix: LiveFix?, c: LiveColors, free: Rect, overview: Boolean, modifier: Modifier) {
    val density = LocalDensity.current.density
    val fill = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val path = remember { Path() }
    Canvas(modifier.background(Color(c.background.toColorInt()))) {
        val at = fix ?: return@Canvas
        val (above, below) = framing(free, density)
        val whole = if (overview) Overview.of(Overview.with(Overview.box(line), at.lat, at.lon), size.width / density, size.height / density) else null
        val turn = Math.toRadians(if (overview) 0.0 else (at.heading ?: 0f).toDouble())
        val kx = Geo.distance(at.lat, at.lon, at.lat, at.lon + 0.01) / 0.01
        val ky = 110_540.0
        // Pixels to a metre.
        val scale = if (whole != null) (512 * Math.pow(2.0, whole[2]) * density / (360 * kx)).toFloat() else 0.9f * density
        val px = if (whole != null) Offset((size.width / 2 + (at.lon - Overview.lon(whole[0])) * kx * scale).toFloat(), (size.height / 2 - (at.lat - Overview.lat(whole[1])) * ky * scale).toFloat())
        else Offset(size.width / 2, ((free.top + above + free.bottom - below) / 2).toFloat())
        val pts = line.map { (la, lo) ->
            val x = (lo - at.lon) * kx; val y = (la - at.lat) * ky
            Offset(px.x + ((x * cos(turn) - y * kotlin.math.sin(turn)) * scale).toFloat(), px.y - ((x * kotlin.math.sin(turn) + y * cos(turn)) * scale).toFloat())
        }
        if (pts.size > 1) {
            val way = androidx.compose.ui.graphics.Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
            drawPath(way, Color(c.routeCasing.toColorInt()), style = Stroke(16 * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(way, Color(c.route.toColorInt()), style = Stroke(11 * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(way, Color(c.stripes.toColorInt()), style = Stroke(11 * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * density, 7 * density))))
        }
        drawIntoCanvas { drawPuck(it.nativeCanvas, PointF(px.x, px.y), if (overview) at.heading ?: 0f else 0f, c, true, density, fill, path) }
    }
}
