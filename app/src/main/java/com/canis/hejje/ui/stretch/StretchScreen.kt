package com.canis.hejje.ui.stretch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.StretchPass
import com.canis.hejje.domain.StretchSummary
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.RowOf
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.Segments
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.detail.RouteShapeTiles
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.trips.tripTitle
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
                Surface(shape = CircleShape, color = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f), shadowElevation = 1.dp) {
                    IconButton(onClick = {
                        haptics.tick()
                        if (!saved) naming = true else scope.launch {
                            val gone = vm.unsave() ?: return@launch
                            if (undo.snackbar.showSnackbar(removed, undoLabel) == SnackbarResult.ActionPerformed) vm.put(gone)
                        }
                    }) {
                        Icon(
                            HejjeIcons.Star, stringResource(if (saved) R.string.segment_unsave else R.string.segment_save),
                            tint = if (saved) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        head = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).semantics { heading() })
                if (state.saved != null) IconButton({ haptics.tick(); naming = true }) { Icon(HejjeIcons.Pencil, stringResource(R.string.segment_rename), Modifier.size(20.dp)) }
            }
            Guide(state, summary, partOfTrip, part?.trip, f, onSwap = { haptics.tick(); vm.swap() }, onClear = { haptics.tick(); vm.clear() })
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
                        TonalButton({ haptics.tick(); vm.swap() }, Modifier.padding(top = 16.dp)) {
                            Icon(HejjeIcons.Swap, null, Modifier.padding(end = 8.dp).size(20.dp))
                            Text(stringResource(R.string.stretch_swap))
                        }
                    }
                }
                partOfTrip && summary.passes.size == 1 -> {
                  item(key = "tabs") {
                    val all = state.others?.takeIf { !state.othersSearching }?.passes?.size
                    Segments(
                        listOf(stringResource(R.string.segment_this_drive), if (all != null) stringResource(R.string.segment_all_drives_n, all) else stringResource(R.string.segment_all_drives)),
                        tab, Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) { haptics.tick(); tab = it }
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
                                    val drives = remember(others) { others.passes.map { ChartDrive(it.start, it.durationMs, it.tripId == state.fromTrip) } }
                                    SectionTitle(stringResource(R.string.times_all))
                                    AllDrives(drives, others.typicalMs, f, f::exact) { i -> haptics.tick(); others.passes[i].let { onSection(it.tripId, it.start, it.end) } }
                                    SectionTitle(stringResource(R.string.stretch_by_time))
                                    ByTimeOfDay(drives, f::exact)
                                    Hours(others, f)
                                }
                            }
                            item(key = "others-each") { SectionTitle(stringResource(R.string.stretch_each)) }
                            itemsIndexed(others.passes, key = { _, it -> "o-${it.tripId}-${it.start}" }) { i, p ->
                                RowOf(i, others.passes.size, 0.dp) { PassRow(p, f, thisTrip = p.tripId == state.fromTrip, others) { onSection(p.tripId, p.start, p.end) } }
                            }
                        }
                    }
                  } else {
                    item(key = "part") {
                    val p = summary.passes.single()
                    Column(Modifier.padding(top = 16.dp)) {
                        Text(f.distance(p.distanceM) + " · " + f.exact(p.durationMs), style = MaterialTheme.typography.titleLarge)
                        Text(
                            listOfNotNull(f.time(p.start) + " – " + f.time(p.end), if (p.parkedMs >= 30_000) stringResource(R.string.stretch_parked, f.duration(p.parkedMs)) else null).joinToString(" · "), style = MaterialTheme.typography.bodyMedium,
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
                    itemsIndexed(summary.passes, key = { _, it -> "${it.tripId}-${it.start}" }) { i, p ->
                        RowOf(i, summary.passes.size, 0.dp) { PassRow(p, f, thisTrip = false, summary) { onSection(p.tripId, p.start, p.end) } }
                    }
                }
                else -> {
                    item(key = "summary") { SummaryCard(summary, f) }
                    if (summary.passes.size >= 3) {
                        item(key = "chart") {
                                    val drives = remember(summary) { summary.passes.map { ChartDrive(it.start, it.durationMs, it.tripId == state.fromTrip) } }
                                    SectionTitle(stringResource(R.string.times_all))
                                    AllDrives(drives, summary.typicalMs, f, f::exact) { i -> haptics.tick(); summary.passes[i].let { onSection(it.tripId, it.start, it.end) } }
                                    SectionTitle(stringResource(R.string.stretch_by_time))
                                    ByTimeOfDay(drives, f::exact)
                                    Hours(summary, f)
                        }
                    }
                    item(key = "each") { SectionTitle(stringResource(R.string.stretch_each)) }
                    itemsIndexed(summary.passes, key = { _, it -> "${it.tripId}-${it.start}" }) { i, p ->
                        RowOf(i, summary.passes.size, 0.dp) { PassRow(p, f, thisTrip = p.tripId == state.fromTrip, summary) { onSection(p.tripId, p.start, p.end) } }
                    }
                }
            }
    }
    if (naming) {
        val saved = state.saved
        var name by remember { mutableStateOf((saved?.name ?: known).orEmpty().take(NAME_MAX)) }
        val colors = MaterialTheme.colorScheme
        ModalBottomSheet(onDismissRequest = { naming = false }, containerColor = colors.background) {
            Column(Modifier.padding(horizontal = ScreenPadding).padding(bottom = 24.dp)) {
                Text(stringResource(if (saved != null) R.string.segment_rename else R.string.segment_save), style = MaterialTheme.typography.titleMedium)
                Field(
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

/** One line under the name: what to do next, or what was picked, and swap / start over once both ends are set. */
@Composable
private fun Guide(state: StretchState, summary: StretchSummary?, partOfTrip: Boolean, trip: TripEntity?, f: Formatter, onSwap: () -> Unit, onClear: () -> Unit) {
    val text = when {
        state.message != null -> stringResource(state.message)
        state.loading -> stringResource(R.string.stretch_loading)
        state.a == null -> stringResource(if (partOfTrip) R.string.part_pick_start else R.string.stretch_pick_start)
        state.b == null -> stringResource(R.string.stretch_pick_end)
        partOfTrip && trip != null -> stringResource(R.string.section_part_of, tripTitle(trip, f, LocalPlaces.current))
        partOfTrip -> ""
        summary != null -> stringResource(R.string.stretch_drag_of, f.distance(summary.distanceM), pluralStringResource(R.plurals.stretch_drives, summary.passes.size, summary.passes.size))
        else -> stringResource(R.string.stretch_drag)
    }
    if (text.isNotEmpty()) Text(
        text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
        color = if (state.message != null) LocalPalette.current.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (state.a != null) Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.b != null && !partOfTrip) TonalButton(onSwap) {
            Icon(HejjeIcons.Swap, null, Modifier.padding(end = 8.dp).size(20.dp))
            Text(stringResource(R.string.stretch_swap_short))
        }
        TonalButton(onClear) { Text(stringResource(R.string.stretch_clear)) }
    }
}

/** The usual time first: it is what the page is opened for. Under it the quickest and the slowest. */
@Composable
private fun SummaryCard(s: StretchSummary, f: Formatter) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 16.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp, 22.dp, 6.dp, 6.dp)).background(colors.primaryContainer).padding(horizontal = 16.dp, vertical = 14.dp)
                .semantics(mergeDescendants = true) {},
        ) {
            Text(stringResource(R.string.stretch_typical), style = MaterialTheme.typography.labelLarge, color = colors.onPrimaryContainer)
            Text(f.exact(s.typicalMs), style = MaterialTheme.typography.displaySmall, color = colors.onPrimaryContainer)
        }
        StatRow(first = false) {
            StatTile(stringResource(R.string.stretch_fastest), f.exact(s.fastest.durationMs), Modifier.weight(1f))
            StatTile(stringResource(R.string.stretch_slowest), f.exact(s.slowest.durationMs), Modifier.weight(1f))
        }
        RouteShapeTiles(s.shape)
    }
}

/** At which hours it goes quickest and slowest, once that says anything. */
@Composable
private fun Hours(s: StretchSummary, f: Formatter) {
    val best = s.bestHour ?: return
    val worst = s.worstHour ?: return
    Text(
        stringResource(R.string.stretch_hours, hour(best.first), f.exact(best.second), hour(worst.first), f.exact(worst.second)),
        Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun hour(h: Int) = String.format(Locale.ROOT, "%02d:00", h)

@Composable
private fun PassRow(p: StretchPass, f: Formatter, thisTrip: Boolean, s: StretchSummary, onClick: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val day = f.dayLabel(Insights.dayOf(p.start, zone), LocalDate.now(zone))
    val details = buildList {
        add(stringResource(if (p.parkedMs >= 30_000) R.string.stretch_avg_parked else R.string.stretch_avg, f.speed(p.avgSpeed)))
        if (p.parkedMs >= 30_000) add(stringResource(R.string.stretch_parked, f.duration(p.parkedMs)))
        if (p.stoppedMs >= 30_000) add(stringResource(R.string.stretch_waited, f.duration(p.stoppedMs)))
        if (p.hardBrakes > 0) add(pluralStringResource(R.plurals.hard_brake_count, p.hardBrakes, p.hardBrakes))
    }.joinToString(" · ")
    val mark = when {
        thisTrip -> stringResource(R.string.stretch_this_trip)
        p === s.fastest -> stringResource(R.string.stretch_fastest)
        else -> null
    }
    ListRow("$day, ${f.time(p.start)}", details, inset = 0.dp, onClick = onClick, end = {
        Column(horizontalAlignment = Alignment.End) {
            Text(f.exact(p.durationMs), style = MaterialTheme.typography.titleMedium)
            if (mark != null) Text(mark, style = MaterialTheme.typography.labelMedium, color = LocalPalette.current.accentText)
        }
    })
}
