package com.canis.hejje.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canis.hejje.R
import com.canis.hejje.data.PlaceRepository
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Moment
import com.canis.hejje.domain.Places
import com.canis.hejje.domain.TimelineEntry
import com.canis.hejje.domain.TimelineEntry.Kind
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.MomentIcons
import com.canis.hejje.ui.components.MomentMark
import com.canis.hejje.ui.components.PulsingDot
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.together
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Looks up place names for timeline points, one at a time (cached on the phone after the first time). */
class TimelineNames(private val places: PlaceRepository, private val scope: CoroutineScope) {
    private val _names = MutableStateFlow<Map<String, String>>(emptyMap())
    val names: StateFlow<Map<String, String>> = _names
    private var job: Job? = null

    fun lookUp(points: List<TimelineEntry.Point>) {
        job?.cancel()
        job = scope.launch {
            for (p in points) {
                val key = PlaceRepository.keyOf(p.lat, p.lon)
                if (key in _names.value) continue
                val name = runCatching { places.name(p.lat, p.lon) }.getOrNull() ?: continue
                _names.update { it + (key to name) }
            }
        }
    }
}

/** The points of [entries] that need a looked-up name (not one of your places, not already named). */
@Composable
internal fun timelineLookups(entries: List<TimelineEntry>, startName: String?, endName: String?): List<TimelineEntry.Point> {
    val places = LocalPlaces.current
    return remember(entries, places, startName, endName) {
        entries.filterIsInstance<TimelineEntry.Point>().filter { p ->
            Places.placeAt(p.lat, p.lon, places) == null &&
                !(p.kind == Kind.START && startName != null) && !(p.kind == Kind.END && endName != null)
        }
    }
}

/**
 * The trip told in order: start, each leg with its numbers, every parked stop (the phone
 * disconnected from the car) with where and how long, and the finish. Tapping a stop shows it on
 * the map; tapping a leg fits that leg on the map.
 */
@Composable
internal fun TripTimeline(
    entries: List<TimelineEntry>,
    names: Map<String, String>,
    startName: String?,
    endName: String?,
    f: Formatter,
    /** Name a parked stop that is not one of your places yet. */
    onName: ((TimelineEntry.Point) -> Unit)? = null,
    /** What the user marked on the way; [onMoment] opens one. */
    moments: List<Moment> = emptyList(),
    onMoment: (Moment) -> Unit = {},
    /** The drive goes on: it ends where the vehicle is now. */
    ongoing: Boolean = false,
    onFocus: (points: List<Pair<Double, Double>>, spot: Pair<Double, Double>?, time: Long) -> Unit,
) {
    val places = LocalPlaces.current
    // Each moment stands after the leg or the stop it fell in.
    val after = remember(entries, moments) { moments.groupBy { m -> entries.indexOfLast { it.at <= m.time }.coerceIn(entries.indexOfFirst { it is TimelineEntry.Point }.coerceAtLeast(0), (entries.size - 2).coerceAtLeast(0)) } }
    Column(Modifier.fillMaxWidth()) {
        entries.forEachIndexed { i, e ->
            when (e) {
                is TimelineEntry.Point -> {
                    val here = Places.placeAt(e.lat, e.lon, places)
                    // One small control on parked stops: say what it was.
                    val parked = e.kind == Kind.PARKED
                    val nameIt = if (parked && here == null && onName != null && after[i].isNullOrEmpty()) ({ onName(e) }) else null
                    val name = here?.name
                        ?: (if (e.kind == Kind.START) startName else null)
                        ?: (if (e.kind == Kind.END) endName else null)
                        ?: names[PlaceRepository.keyOf(e.lat, e.lon)]
                    PointRow(e, name, first = e.kind == Kind.START, last = i == entries.size - 1, f, nameIt, ongoing) { onFocus(listOf(e.lat to e.lon), e.lat to e.lon, e.time) }
                }
                is TimelineEntry.Day -> DayRow(e, first = i == 0, f) { onFocus(line(e.lat, e.lon), null, e.time) }
                is TimelineEntry.Leg -> LegRow(e, f) {
                    onFocus(line(e.lat, e.lon), null, (e.start + e.end) / 2)
                }
            }
            after[i]?.sortedBy { it.time }?.forEach { m -> MomentRow(m, last = i == entries.size - 1, f) { onMoment(m) } }
        }
    }
}

private fun line(lat: DoubleArray, lon: DoubleArray): List<Pair<Double, Double>> =
    if (lat.isEmpty()) emptyList() else lat.indices.step((lat.size / 60).coerceAtLeast(1)).map { lat[it] to lon[it] } + (lat.last() to lon.last())

/** Where a new day of the trip begins: which, how far it went on it and how long that took. */
@Composable
private fun DayRow(d: TimelineEntry.Day, first: Boolean, f: Formatter, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(onClick = onClick).semantics(mergeDescendants = true) { heading(); role = Role.Button }.heightIn(min = 48.dp).padding(top = if (first) 0.dp else 16.dp, bottom = 8.dp),
    verticalArrangement = Arrangement.Center,
) {
    Text(f.dayLabel(d.day, LocalDate.now()), style = MaterialTheme.typography.titleMedium)
    Text(f.distance(d.distanceM).together() + " · " + f.duration(d.driveMs).together(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** As wide as "23:59" is with the phone's text size, and at least what it was. */
@Composable
internal fun timeWidth(): Dp = maxOf(48.dp, with(LocalDensity.current) { 40.sp.toDp() } + 4.dp)
private val RAIL_WIDTH = 40.dp
private val MARK = 40.dp

@Composable
private fun PointRow(
    p: TimelineEntry.Point, name: String?, first: Boolean, last: Boolean, f: Formatter,
    onName: (() -> Unit)?, ongoing: Boolean, onClick: () -> Unit,
) {
    val label = stringResource(
        when (p.kind) { Kind.START -> R.string.tl_start; Kind.PARKED -> R.string.stop_parked; Kind.UNRECORDED -> R.string.stat_unrecorded; Kind.END -> if (ongoing) R.string.live_now else R.string.tl_finish },
    )
    val duration = if (p.kind == Kind.PARKED || p.kind == Kind.UNRECORDED) f.duration(p.durationMs) else null
    val title = name ?: label
    val subtitle = when {
        name == null -> duration
        duration != null -> "$label · $duration"
        else -> label
    }
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onClick).semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            f.time(p.time), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.width(timeWidth()), maxLines = 1, softWrap = false,
        )
        Box(Modifier.width(RAIL_WIDTH).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Rail(top = !first, bottom = !last, dotted = p.kind == Kind.PARKED || p.kind == Kind.UNRECORDED)
            if (ongoing && p.kind == Kind.END) PulsingDot() else Marker(p.kind)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 10.dp, bottom = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onName != null) {
            TextAction(onClick = onName) { Text(stringResource(R.string.tl_name)) }
        }
    }
}

@Composable
private fun MomentRow(m: Moment, last: Boolean, f: Formatter, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onClick).semantics(mergeDescendants = true) { role = Role.Button },
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(f.time(m.time), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.width(timeWidth()), maxLines = 1, softWrap = false)
    Box(Modifier.width(RAIL_WIDTH).fillMaxHeight(), contentAlignment = Alignment.Center) {
        Rail(top = true, bottom = !last)
        MomentMark(m.kind, MARK)
    }
    Column(Modifier.weight(1f).padding(start = 12.dp, top = 10.dp, bottom = 10.dp)) {
        val kind = MomentIcons.label(m.kind)
        Text(m.name.ifEmpty { kind }, style = MaterialTheme.typography.titleSmall, maxLines = 2)
        val under = listOfNotNull(kind.takeIf { m.name.isNotEmpty() && m.kind.isNotEmpty() }, m.note.ifEmpty { null }, if (m.kind.isEmpty() && m.name.isEmpty() && m.note.isEmpty()) stringResource(R.string.moment_what) else null)
        if (under.isNotEmpty()) Text(under.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
    }
}

@Composable
private fun LegRow(leg: TimelineEntry.Leg, f: Formatter, onClick: () -> Unit) {
    val main = listOf(
        f.distance(leg.distanceM), f.duration(leg.end - leg.start),
        stringResource(R.string.tl_avg, f.speed(leg.avgSpeed)), stringResource(R.string.tl_top, f.speed(leg.maxSpeed)),
    ).joinToString(" · ") { it.together() }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onClick).semantics(mergeDescendants = true) { role = Role.Button }) {
        Box(Modifier.width(timeWidth()))
        Box(Modifier.width(RAIL_WIDTH).fillMaxHeight()) { Rail(top = true, bottom = true) }
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
            Text(main, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!leg.circuity.isNaN()) {
                Text(
                    stringResource(R.string.tl_circuity, String.format(LocalConfiguration.current.locales[0], "%.1f", leg.circuity)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The line through the drive; dotted where the vehicle stood parked or nobody knows. */
@Composable
private fun Rail(top: Boolean, bottom: Boolean, dotted: Boolean = false) {
    val color = if (dotted) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f) else MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
        val x = size.width / 2
        val w = 4.dp.toPx()
        val dots = if (dotted) PathEffect.dashPathEffect(floatArrayOf(.1f, 8.dp.toPx())) else null
        val cap = if (dotted) StrokeCap.Round else StrokeCap.Butt
        if (top) drawLine(color, Offset(x, 0f), Offset(x, size.height / 2), w, cap, dots)
        if (bottom) drawLine(color, Offset(x, size.height), Offset(x, size.height / 2), w, cap, dots)
    }
}

@Composable
private fun Marker(kind: Kind) {
    val colors = MaterialTheme.colorScheme
    when (kind) {
        Kind.START -> ShapeMark(HejjeIcons.Flag, blob = Blob.CIRCLE, size = MARK, back = colors.primary, ink = colors.onPrimary)
        Kind.END -> ShapeMark(HejjeIcons.Flag, blob = Blob.CIRCLE, size = MARK, back = colors.inverseSurface, ink = colors.inverseOnSurface)
        Kind.UNRECORDED, Kind.PARKED -> Box(Modifier.size(MARK).clip(Blob.SQUARE.shape).background(colors.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            Text(if (kind == Kind.PARKED) "P" else "?", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        }
    }
}
