package com.canis.hejje.ui.stretch

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.StretchPass
import com.canis.hejje.domain.StretchSummary
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.detail.RouteShapeTiles
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.trips.tripTitle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Pick two points on roads you drove and compare every drive between them. With [partOfTrip],
 * the points are picked on the trip [fromTrip] alone, to see the stats of that part of it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StretchScreen(
    fromTrip: Long?,
    onBack: () -> Unit,
    onSection: (tripId: Long, from: Long, to: Long) -> Unit,
    partOfTrip: Boolean = false,
    savedId: Long? = null,
    /** A segment found in the drives: its two points (aLat, aLon, bLat, bLon) and a name to suggest. */
    preset: DoubleArray? = null,
    suggestedName: String? = null,
) {
    val vm = hejjeViewModel(key = "stretch-$fromTrip-$partOfTrip-$savedId-${preset?.joinToString()}") {
        StretchViewModel(it, fromTrip, onlyTrip = partOfTrip, savedId = savedId, preset = preset)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    val f = rememberFormatter(settings.miles)
    val haptics = rememberHaptics()
    val summary = state.summary
    val shown = state.shown
    val stretchLine = remember(shown) { shown?.let { MapRoute(it.lat, it.lon, FloatArray(it.lat.size)) } }
    val part by vm.part.collectAsStateWithLifecycle()
    val undo = LocalUndo.current
    val scope = rememberCoroutineScope()
    val removed = stringResource(R.string.segment_removed)
    val undoLabel = stringResource(R.string.action_undo)

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var naming by remember { mutableStateOf(false) }
    // A moment picked in the part's chart or timeline, shown on the map.
    var selected by remember(part) { mutableIntStateOf(-1) }
    var spot by remember(part) { mutableStateOf<Pair<Double, Double>?>(null) }
    var focus by remember { mutableStateOf<List<Pair<Double, Double>>?>(null) }
    val picked = state.a != null && state.b != null
    // Its own name once saved, else the places at its ends.
    val known = segmentTitle(state.from, state.to) ?: suggestedName.takeIf { !state.hold && picked }
    val title = state.saved?.name ?: known.takeIf { picked } ?: stringResource(R.string.segment_title)
    val centre = remember { MapCentre() }
    // The flags stand where the drawn line begins and ends, not where a finger or another drive was.
    val a = shown?.takeIf { it.lat.isNotEmpty() }?.let { it.lat.first() to it.lon.first() } ?: state.a
    val b = shown?.takeIf { it.lat.isNotEmpty() }?.let { it.lat.last() to it.lon.last() } ?: state.b
    SheetPage(
        rememberPullSheet(), rememberLazyListState(), onBack, centre,
        map = { frame ->
            StretchMap(
                lines = state.lines, frame = state.frame, a = a, b = b, stretch = stretchLine, centre = centre,
                onTap = { lat, lon, reach -> if (!picked) { haptics.tick(); vm.tap(lat, lon, reach) } },
                modifier = Modifier.fillMaxSize(), description = stringResource(R.string.stretch_map_description), size = frame,
                onDrag = { end, lat, lon -> if (state.dragging < 0) haptics.tick(); vm.drag(end, lat, lon) }, onDragEnd = { haptics.tick(); vm.dragEnd() },
                dragging = state.dragging, hold = state.hold, focus = focus,
                highlight = if (state.dragging >= 0 || tab != 0) null else spot ?: part?.chart?.takeIf { selected in 0 until it.size }?.let { it.lat[selected] to it.lon[selected] },
            )
            if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
        },
        middle = {
            // While an end is dragged the finger may cover the page: how far and how long, up here.
            if (state.dragging >= 0 && shown != null) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface) {
                Text(
                    f.distance(shown.distanceM) + " · " + f.exact(shown.durationMs), style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        },
        end = {
            if (picked && summary != null) {
                val saved = state.saved != null
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f), shadowElevation = 1.dp) {
                    IconButton(onClick = {
                        haptics.tick()
                        if (!saved) naming = true else scope.launch {
                            val gone = vm.unsave() ?: return@launch
                            if (undo.snackbar.showSnackbar(removed, undoLabel) == SnackbarResult.ActionPerformed) vm.put(gone)
                        }
                    }) {
                        Icon(
                            HejjeIcons.Star, stringResource(if (saved) R.string.segment_unsave else R.string.segment_save),
                            tint = if (saved) LocalPalette.current.accent else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        head = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                if (state.saved != null) EdgeButton(R.string.segment_rename) { haptics.tick(); naming = true }
            }
            Guide(state, partOfTrip, part?.trip, f, onSwap = { haptics.tick(); vm.swap() }, onClear = { haptics.tick(); vm.clear() })
        },
    ) {
            when {
                state.a == null || state.b == null -> item(key = "intro") {
                    Text(
                        stringResource(if (partOfTrip) R.string.part_intro else R.string.stretch_intro), style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp),
                    )
                }
                state.searching && summary == null -> item(key = "searching") {
                    Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                summary == null && partOfTrip -> item(key = "none") {
                    Text(stringResource(R.string.part_none), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 16.dp))
                }
                summary == null -> item(key = "none") {
                    Column(Modifier.padding(top = 16.dp)) {
                        Text(stringResource(R.string.stretch_none), style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = { haptics.tick(); vm.swap() }, contentPadding = PaddingValues(0.dp)) {
                            Text(stringResource(R.string.stretch_swap))
                        }
                    }
                }
                partOfTrip && summary.passes.size == 1 -> {
                  item(key = "tabs") {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        val all = state.others?.takeIf { !state.othersSearching }?.passes?.size
                        listOf(stringResource(R.string.segment_this_drive), if (all != null) stringResource(R.string.segment_all_drives_n, all) else stringResource(R.string.segment_all_drives))
                            .forEachIndexed { i, label ->
                                SegmentedButton(
                                    selected = tab == i, onClick = { haptics.tick(); tab = i }, shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer, activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ),
                                ) { Text(label, maxLines = 1) }
                            }
                    }
                  }
                  val others = state.others
                  if (tab == 1) {
                    when {
                        others == null && state.othersSearching -> item(key = "others-searching") {
                            Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        }
                        others == null -> item(key = "others-none") {
                            Text(stringResource(R.string.stretch_none), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 16.dp))
                        }
                        else -> {
                            item(key = "others-summary") { SummaryCard(others, f) }
                            if (others.passes.size >= 3) {
                                item(key = "others-chart") {
                                    SectionTitle(stringResource(R.string.stretch_by_time))
                                    TimeOfDayChart(others.passes.map { ChartDrive(it.start, it.durationMs, it.tripId == state.fromTrip) }, others.typicalMs, f) { i -> haptics.tick(); others.passes[i].let { onSection(it.tripId, it.start, it.end) } }
                                }
                            }
                            item(key = "others-each") { SectionTitle(stringResource(R.string.stretch_each)) }
                            items(others.passes, key = { "o-${it.tripId}-${it.start}" }) { p ->
                                PassRow(p, f, thisTrip = p.tripId == state.fromTrip, others) { onSection(p.tripId, p.start, p.end) }
                            }
                        }
                    }
                  } else {
                    item(key = "part") {
                    val p = summary.passes.single()
                    Column(Modifier.padding(top = 16.dp)) {
                        Text(f.distance(p.distanceM) + " · " + f.exact(p.durationMs), style = MaterialTheme.typography.titleLarge)
                        Text(
                            f.time(p.start) + " – " + f.time(p.end), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Against the usual time through here, once there are a few drives to compare.
                        others?.takeIf { it.passes.size >= 3 && !state.othersSearching }?.let { o ->
                            val diff = p.durationMs - o.typicalMs
                            Text(
                                when {
                                    kotlin.math.abs(diff) < 30_000 -> stringResource(R.string.segment_usual_time)
                                    diff < 0 -> stringResource(R.string.segment_faster, f.exact(-diff))
                                    else -> stringResource(R.string.segment_slower, f.exact(diff))
                                },
                                style = MaterialTheme.typography.bodyMedium, color = LocalPalette.current.accentText, modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        (state.window ?: state.span)?.let { (t0, t1) ->
                            // Fine-tune: drag either end; the flags, the line and the figures follow.
                            val tune = stringResource(R.string.part_fine_tune)
                            Text(
                                tune, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp),
                            )
                            RangeSlider(
                                value = (p.start - t0).coerceIn(0, t1 - t0).toFloat()..(p.end - t0).coerceIn(0, t1 - t0).toFloat(), valueRange = 0f..(t1 - t0).toFloat(),
                                onValueChange = { r -> vm.fineTune(t0 + r.start.toLong(), t0 + r.endInclusive.toLong()) },
                                onValueChangeFinished = { haptics.tick() },
                                modifier = Modifier.semantics { contentDescription = tune },
                            )
                        }
                        StatRow {
                            StatTile(stringResource(R.string.stat_avg_speed), part?.stats?.let { f.speed(it.avgMovingSpeed) } ?: "–", Modifier.weight(1f))
                            StatTile(stringResource(R.string.stat_max_speed), f.speed(part?.stats?.let { maxOf(it.maxSpeed, it.avgMovingSpeed) } ?: p.maxSpeed), Modifier.weight(1f))
                        }
                    }
                    }
                    // The same as for a whole trip, a moment after the ends rest.
                    part?.let { section ->
                        sectionItems(
                            section, vm.timelineNames, f, selected,
                            onSelect = { if (it != selected) haptics.tick(); selected = it; spot = null },
                            onPlace = { points, at, _ -> haptics.tick(); focus = points; spot = at },
                        )
                    }
                  }
                }
                partOfTrip -> {
                    // The trip went past these points more than once (e.g. there and back again).
                    item(key = "times") {
                        Text(
                            pluralStringResource(R.plurals.part_several, summary.passes.size, summary.passes.size), style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                    items(summary.passes, key = { "${it.tripId}-${it.start}" }) { p ->
                        PassRow(p, f, thisTrip = false, summary) { onSection(p.tripId, p.start, p.end) }
                    }
                }
                else -> {
                    item(key = "summary") { SummaryCard(summary, f) }
                    if (summary.passes.size >= 3) {
                        item(key = "chart") {
                            SectionTitle(stringResource(R.string.stretch_by_time))
                            TimeOfDayChart(summary.passes.map { ChartDrive(it.start, it.durationMs, it.tripId == state.fromTrip) }, summary.typicalMs, f) { i -> haptics.tick(); summary.passes[i].let { onSection(it.tripId, it.start, it.end) } }
                        }
                    }
                    item(key = "each") { SectionTitle(stringResource(R.string.stretch_each)) }
                    items(summary.passes, key = { "${it.tripId}-${it.start}" }) { p ->
                        PassRow(p, f, thisTrip = p.tripId == state.fromTrip, summary) { onSection(p.tripId, p.start, p.end) }
                    }
                }
            }
    }
    if (naming) {
        val saved = state.saved
        var name by remember { mutableStateOf((saved?.name ?: known).orEmpty().take(NAME_MAX)) }
        val colors = MaterialTheme.colorScheme
        ModalBottomSheet(onDismissRequest = { naming = false }, containerColor = colors.surfaceContainerLow) {
            Column(Modifier.padding(horizontal = ScreenPadding).padding(bottom = 24.dp)) {
                Text(stringResource(if (saved != null) R.string.segment_rename else R.string.segment_save), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    name, { name = it.take(NAME_MAX) }, singleLine = true, placeholder = { Text(stringResource(R.string.segment_name_hint)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { naming = false }) { Text(stringResource(R.string.action_cancel), color = colors.onSurfaceVariant) }
                    TextButton(enabled = name.isNotBlank(), onClick = { haptics.confirm(); if (saved != null) vm.rename(name) else vm.save(name); naming = false }) {
                        Text(stringResource(R.string.action_save), color = LocalPalette.current.accentText)
                    }
                }
            }
        }
    }
}

private const val NAME_MAX = 60

/** A text button whose text ends on the page's edge. */
@Composable
private fun EdgeButton(text: Int, onClick: () -> Unit) =
    TextButton(onClick, Modifier.offset(x = 12.dp)) { Text(stringResource(text)) }

/** One line under the name: what to do next, or what was picked, and swap / start over once both ends are set. */
@Composable
private fun Guide(state: StretchState, partOfTrip: Boolean, trip: TripEntity?, f: Formatter, onSwap: () -> Unit, onClear: () -> Unit) {
    val text = when {
        state.message != null -> stringResource(state.message)
        state.loading -> stringResource(R.string.stretch_loading)
        state.a == null -> stringResource(if (partOfTrip) R.string.part_pick_start else R.string.stretch_pick_start)
        state.b == null -> stringResource(R.string.stretch_pick_end)
        partOfTrip && trip != null -> stringResource(R.string.section_part_of, tripTitle(trip, f, LocalPlaces.current))
        partOfTrip -> ""
        else -> stringResource(R.string.stretch_drag)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            color = if (state.message != null) LocalPalette.current.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.a != null && state.b != null && !partOfTrip) EdgeButton(R.string.stretch_swap_short, onClick = onSwap)
        if (state.a != null) EdgeButton(R.string.stretch_clear, onClick = onClear)
    }
}

@Composable
private fun SummaryCard(s: StretchSummary, f: Formatter) {
    HejjeCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(
            pluralStringResource(R.plurals.stretch_drives, s.passes.size, s.passes.size) + " · " + f.distance(s.distanceM),
            style = MaterialTheme.typography.titleMedium,
        )
        StatRow {
            // Small enough for minutes and seconds side by side.
            val small = MaterialTheme.typography.titleSmall
            StatTile(stringResource(R.string.stretch_typical), f.exact(s.typicalMs), Modifier.weight(1f), small)
            StatTile(stringResource(R.string.stretch_fastest), f.exact(s.fastest.durationMs), Modifier.weight(1f), small)
            StatTile(stringResource(R.string.stretch_slowest), f.exact(s.slowest.durationMs), Modifier.weight(1f), small)
        }
        RouteShapeTiles(s.shape)
        if (s.bestHour != null && s.worstHour != null) {
            Text(
                stringResource(R.string.stretch_hours, hour(s.bestHour.first), f.exact(s.bestHour.second), hour(s.worstHour.first), f.exact(s.worstHour.second)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun hour(h: Int) = String.format(Locale.ROOT, "%02d:00", h)

@Composable
private fun PassRow(p: StretchPass, f: Formatter, thisTrip: Boolean, s: StretchSummary, onClick: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val day = f.dayLabel(Insights.dayOf(p.start, zone), LocalDate.now(zone))
    val details = buildList {
        add(stringResource(R.string.stretch_avg, f.speed(p.avgSpeed)))
        if (p.stoppedMs >= 30_000) add(stringResource(R.string.stretch_waited, f.duration(p.stoppedMs)))
        if (p.hardBrakes > 0) add(pluralStringResource(R.plurals.hard_brake_count, p.hardBrakes, p.hardBrakes))
    }.joinToString(" · ")
    val mark = when {
        thisTrip -> stringResource(R.string.stretch_this_trip)
        p === s.fastest -> stringResource(R.string.stretch_fastest)
        else -> null
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("$day, ${f.time(p.start)}", style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(f.exact(p.durationMs), style = MaterialTheme.typography.titleMedium)
            if (mark != null) Text(mark, style = MaterialTheme.typography.labelMedium, color = LocalPalette.current.accentText)
        }
    }
}

/** Where drives of [times] ms sit between the quickest (0) and the slowest (1); close times are not blown up beyond a minute. */
internal fun timeScale(times: List<Long>): (Long) -> Float {
    val low = times.min()
    val high = times.max()
    val room = ((60_000 - (high - low)) / 2).coerceAtLeast(0)
    val span = (high - low + 2 * room).toFloat()
    return { (it - low + room) / span }
}

/** A dot of [TimeOfDayChart]: when a drive set off and how long it took; [mine] is the one being looked at. */
internal class ChartDrive(val start: Long, val ms: Long, val mine: Boolean)

/** Each drive as a dot: when it set off (across the day) against how long it took. A tap opens the drive. */
@Composable
internal fun TimeOfDayChart(s: List<ChartDrive>, typicalMs: Long, f: Formatter, onPick: (Int) -> Unit) {
    val palette = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val line = MaterialTheme.colorScheme.onSurfaceVariant
    val zone = ZoneId.systemDefault()
    val description = stringResource(R.string.stretch_chart_description)
    val typical = stringResource(R.string.stretch_typical_line)
    val pick by rememberUpdatedState(onPick)
    val dots = remember(s) {
        val at = timeScale(s.map { it.ms })
        s.map { p -> Triple(p, Instant.ofEpochMilli(p.start).atZone(zone).let { (it.hour * 60 + it.minute) / 1440f }, at(p.ms)) }
    }
    val typicalAt = remember(s) { timeScale(s.map { it.ms })(typicalMs) }
    // Room above for the slowest time and below for the quickest, so no dot covers its label.
    fun androidx.compose.ui.unit.Density.place(x: Float, y: Float, w: Float, h: Float) = Offset(w * x, h - 42.dp.toPx() - y * (h - 66.dp.toPx()))
    Canvas(
        Modifier.fillMaxWidth().height(176.dp).semantics { contentDescription = description }.pointerInput(dots) {
            detectTapGestures { o ->
                dots.map { (p, x, y) -> p to (place(x, y, size.width.toFloat(), size.height.toFloat()) - o).getDistance() }
                    .minByOrNull { it.second }?.takeIf { it.second <= 28.dp.toPx() }?.let { pick(s.indexOf(it.first)) }
            }
        },
    ) {
        val bottom = size.height - 18.dp.toPx()
        for (h in 0..24 step 6) {
            val x = size.width * h / 24f
            drawLine(grid, Offset(x, 0f), Offset(x, bottom), 1f)
            val label = measurer.measure(hour(h % 24).take(2), labelStyle)
            val lx = (x - label.size.width / 2f).coerceIn(0f, size.width - label.size.width)
            drawText(label, topLeft = Offset(lx, bottom + 4.dp.toPx()))
        }
        drawLine(grid, Offset(0f, bottom), Offset(size.width, bottom), 1f)
        drawText(measurer.measure(f.exact(s.maxOf { it.ms }), labelStyle), topLeft = Offset(4.dp.toPx(), 0f))
        val low = measurer.measure(f.exact(s.minOf { it.ms }), labelStyle)
        drawText(low, topLeft = Offset(4.dp.toPx(), bottom - low.size.height - 2.dp.toPx()))
        val y = place(0f, typicalAt, size.width, size.height).y
        drawLine(line.copy(alpha = 0.6f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
        val usual = measurer.measure(typical, labelStyle)
        drawText(usual, topLeft = Offset(size.width - usual.size.width - 4.dp.toPx(), y - usual.size.height - 2.dp.toPx()))
        for ((p, dx, dy) in dots.sortedBy { it.first.mine }) {
            val at = place(dx, dy, size.width, size.height)
            if (p.mine) {
                drawCircle(palette.accent, 6.dp.toPx(), at)
                drawCircle(palette.routeCasing, 6.dp.toPx(), at, style = Stroke(2.dp.toPx()))
            } else {
                drawCircle(palette.accent.copy(alpha = 0.55f), 4.5.dp.toPx(), at)
            }
        }
    }
}
