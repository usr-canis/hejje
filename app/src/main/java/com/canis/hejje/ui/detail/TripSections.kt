package com.canis.hejje.ui.detail

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.Coverage
import com.canis.hejje.domain.DriveWave
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.HardEvent
import com.canis.hejje.domain.RouteShape
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.TripStats
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.ui.components.BandBars
import com.canis.hejje.ui.components.InfoTitle
import com.canis.hejje.ui.components.PartTitle
import com.canis.hejje.ui.components.SeriesChart
import com.canis.hejje.ui.components.SpeedChart
import com.canis.hejje.ui.components.StatGrid
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.WaveLegend
import com.canis.hejje.ui.components.WaveLine
import kotlin.math.roundToInt

/*
 * The trip page's sections, in one fixed order: Timeline, Speed, Elevation, Driving style, (Engine),
 * Route. Each opens with its figures; how they are measured sits behind the title's ⓘ.
 * A part of a trip uses the same sections, so both pages read the same way.
 */

/** "3 · up to 0.42 g": how many, and how hard the hardest was. */
@Composable
internal fun hardLabel(count: Int, hardestG: Float, approx: Boolean = false): String =
    if (count == 0 || hardestG.isNaN()) count.toString()
    else stringResource(if (approx) R.string.stat_hard_value_approx else R.string.stat_hard_value, count, "%.2f".format(hardestG))

/** Where a trip's time went, with what was not measured apart from it. */
internal class TimeParts(val moving: Long, val idle: Long, val parked: Long, val noGps: Long, val unrecorded: Long) {
    companion object {
        fun of(s: TripStats, c: Coverage?) = if (c == null) TimeParts(s.movingMs, s.idleMs, s.stoppedMs, 0, 0) else TimeParts(
            (s.movingMs - c.noGpsMovingMs).coerceAtLeast(0), (s.idleMs - (c.noGpsMs - c.noGpsMovingMs)).coerceAtLeast(0),
            (s.stoppedMs - c.unrecordedMs).coerceAtLeast(0), c.noGpsMs, c.unrecordedMs,
        )
    }
}

/** Parked between two parts of the trip, without a way driven unrecorded; under a minute is none. */
internal fun parkedMs(stoppedMs: Long, c: Coverage?): Long = (stoppedMs - (c?.unrecordedMs ?: 0)).takeIf { it >= 60_000 } ?: 0

/** "Time", or "Time / parked" when the vehicle was parked on the way: beside each other, never added up. */
@Composable
internal fun timeLabel(parkedMs: Long): String = stringResource(if (parkedMs > 0) R.string.stat_time_parked else R.string.stat_time)
/** "2 h 48 / 12 h 4", "26 / 25 min": both on one line, so an hour's minutes go without their word, and minutes say it once. */
internal fun timeText(driveMs: Long, parkedMs: Long, f: Formatter): String {
    if (parkedMs <= 0) return f.duration(driveMs)
    fun short(ms: Long, alone: Boolean) = f.duration(ms).let { t ->
        val hour = ms >= 3_600_000
        if (hour || !alone) t.substringBeforeLast(' ') else t
    }
    val sameUnit = driveMs in 60_000 until 3_600_000 && parkedMs in 60_000 until 3_600_000
    return short(driveMs, alone = !sameUnit) + " / " + short(parkedMs, alone = true)
}

/** What the figures leave out, in a sentence or two; null when nothing worth a word is missing. */
internal fun coverText(res: android.content.res.Resources, c: Coverage, f: Formatter): String? = listOfNotNull(
    if (c.noGpsMs > 0) res.getString(if (c.between) R.string.cover_between else R.string.cover_ends, f.duration(c.noGpsMs)) else null,
    if (c.unrecordedMs > 0) res.getString(R.string.cover_unrecorded, f.duration(c.unrecordedMs)) else null,
).joinToString(" ").ifEmpty { null }

/** The drive as a line in the order it went, the time that was not driving, and what is known of the rest. */
@Composable
internal fun TimeSection(s: TripStats, f: Formatter, cover: Coverage? = null, title: Int = R.string.detail_timeline, timeline: @Composable () -> Unit = {}) {
    InfoTitle(stringResource(title), stringResource(R.string.timeline_note))
    val times = TimeParts.of(s, cover)
    val wave = remember(s, cover) { DriveWave.of(s, cover) }
    val said = listOf(
        R.string.stat_moving to times.moving, R.string.stat_idle to times.idle, R.string.stat_stopped to times.parked,
        R.string.stat_no_gps to times.noGps, R.string.stat_unrecorded to times.unrecorded,
    ).filter { it.second >= 1_000 }.map { (label, ms) -> stringResource(label) + " " + f.duration(ms) }.joinToString(", ")
    WaveLine(wave, said)
    WaveLegend(wave, Modifier.padding(top = 8.dp))
    val res = LocalResources.current
    cover?.let { coverText(res, it, f) }?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    val stops = cover?.parked(s.stops) ?: s.stops
    val none = stringResource(R.string.stops_none)
    StatGrid(
        listOf(
            stringResource(R.string.stat_idle) to if (times.idle < 1_000) none else f.duration(times.idle),
            stringResource(R.string.stat_stopped) to if (times.parked < 1_000) none else f.duration(times.parked),
            stringResource(R.string.stat_stops) to if (stops.isEmpty()) none else stringResource(R.string.stops_value, stops.size, f.duration(stops.sumOf { it.durationMs })),
            stringResource(R.string.stat_night) to stringResource(R.string.percent, (s.nightShare * 100).roundToInt()),
        ),
        gap = 16.dp,
    )
    Spacer(Modifier.height(8.dp))
    timeline()
}

/** The speed chart, then time spent in each speed band. */
@Composable
internal fun SpeedSection(s: TripStats, f: Formatter, chart: @Composable () -> Unit = {}) {
    InfoTitle(stringResource(R.string.detail_speed), stringResource(R.string.cruising_note), reading = stringResource(R.string.speed_top, f.speed(s.maxSpeed)).takeIf { s.maxSpeed > 0 })
    chart()
    PartTitle(stringResource(R.string.detail_speed_bands))
    BandBars(s.bandsMs.toList(), f, label = { "${f.band(it, s.kind)} ${f.speedUnit}" })
}

/** [SpeedSection] with its chart. One readout serves this and the height chart: the moment [selected], its speed and height. */
@Composable
internal fun TripSpeed(s: TripStats, chart: ChartSeries, selected: Int, onSelect: (Int) -> Unit, f: Formatter, description: String?, hint: Int = R.string.detail_chart_hint) = SpeedSection(s, f) {
    SpeedChart(chart.speeds, selected, onSelect = onSelect, formatter = f, description = description ?: stringResource(R.string.detail_speed), over = remember(chart, f) { chart.over(f) })
    val on = selected in 0 until chart.size
    Text(
        if (on) {
            listOfNotNull(
                chart.time(selected, f),
                // On a long drive one step of the chart is the mean of a minute or more.
                f.speed(chart.speeds[selected]).let { if ((chart.times.last() - chart.times.first()) / chart.size > 30_000) stringResource(R.string.chart_average, it) else it },
                chart.alts.getOrNull(selected)?.takeUnless { it.isNaN() }?.let { f.height(it) },
            ).joinToString("  ·  ")
        } else stringResource(hint),
        style = if (on) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
        color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/** [ElevationSection] with its chart: at least 20 m tall, so a flat road's GPS noise does not look like hills. */
@Composable
internal fun TripElevation(s: TripStats, chart: ChartSeries, selected: Int, onSelect: (Int) -> Unit, baro: Boolean, f: Formatter) = ElevationSection(s, baro, f) {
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
            selected = selected, onSelect = onSelect, valueLabel = { f.height(it) }, over = remember(chart, f) { chart.over(f) },
        )
    }
}

/** The height chart, then climb, descent and the lowest and highest points. */
@Composable
internal fun ElevationSection(s: TripStats, baro: Boolean, f: Formatter, chart: @Composable () -> Unit = {}) {
    InfoTitle(
        stringResource(R.string.detail_elevation),
        if (s.altMin.isNaN()) null else stringResource(if (baro) R.string.detail_elevation_baro else R.string.detail_elevation_gps),
    )
    if (s.altMin.isNaN()) {
        Text(stringResource(R.string.detail_no_elevation), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    chart()
    StatRow(last = false, gap = 16.dp) {
        StatTile(stringResource(R.string.stat_gain), f.height(s.elevGain), Modifier.weight(1f))
        StatTile(stringResource(R.string.stat_loss), f.height(s.elevLoss), Modifier.weight(1f))
    }
    StatRow(first = false) {
        StatTile(stringResource(R.string.stat_alt_min), f.height(s.altMin), Modifier.weight(1f))
        StatTile(stringResource(R.string.stat_alt_max), f.height(s.altMax), Modifier.weight(1f))
    }
}

/** Fluidity and cornering, then every hard acceleration and braking by how hard it was. */
@Composable
internal fun StyleSection(
    s: TripStats, f: Formatter, events: List<HardEvent>,
    picked: HardEvent? = null, onPick: (HardEvent?) -> Unit = {}, cursorAt: Long? = null, passenger: Boolean = false,
    unset: Boolean = false,
    /** Hard braking could have been seen; null: not known, and then nothing is said of there being none. */
    seen: Boolean? = true,
    /** Whether the speed is known well enough for a score. */
    score: Coverage.Score = Coverage.Score.MEASURED,
    /** The other graphs of the trip, for this one to be in line with them. */
    chart: ChartSeries? = null,
) {
    if (passenger || unset) {
        // Someone else drove: nothing here would describe you. Or the vehicle is not said yet, and
        // what counts as hard braking depends on it.
        InfoTitle(stringResource(R.string.detail_style), null)
        Text(
            stringResource(if (passenger) R.string.detail_passenger else R.string.detail_style_unset),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val kind = s.kind
    // Only the phone's motion sensors measure g directly; from GPS alone it is worked out, so approximate.
    val approx = kind.twoWheeler || s.sensorShare < 0.05f
    InfoTitle(
        stringResource(R.string.detail_style),
        when {
            kind == VehicleKind.BICYCLE -> stringResource(R.string.detail_bicycle_note)
            kind.twoWheeler -> stringResource(R.string.detail_two_wheeler_note)
            s.sensorShare >= 0.05f -> stringResource(R.string.detail_sensor_note, (s.sensorShare * 100).roundToInt())
            else -> stringResource(R.string.detail_gps_note)
        } + if (kind == VehicleKind.BICYCLE) "" else "\n\n" + stringResource(R.string.fluidity_note) + when (score) {
            Coverage.Score.MEASURED -> ""
            Coverage.Score.ABOUT -> "\n\n" + stringResource(R.string.fluidity_about_note)
            Coverage.Score.NOT -> "\n\n" + stringResource(R.string.fluidity_not_note)
        },
    )
    StatRow {
        // Fluidity rests on how smoothly speed changes; a bicycle's pedalling makes that meaningless.
        // Where hard events could not be seen it is an estimate, and without the speed there is none.
        when {
            kind == VehicleKind.BICYCLE -> {}
            score == Coverage.Score.NOT -> StatTile(stringResource(R.string.stat_smoothness), stringResource(R.string.not_measured), Modifier.weight(1f))
            kind == VehicleKind.CAR && score == Coverage.Score.MEASURED -> StatTile(stringResource(R.string.stat_smoothness), stringResource(R.string.stat_smoothness_value, s.smoothness), Modifier.weight(1f))
            else -> StatTile(stringResource(R.string.stat_smoothness), stringResource(R.string.fluidity_approx, s.smoothness), Modifier.weight(1f))
        }
        if (kind.twoWheeler) {
            StatTile(
                stringResource(R.string.stat_lean),
                if (s.lean.isNaN()) stringResource(R.string.not_measured) else stringResource(R.string.lean_value, s.lean.roundToInt()),
                Modifier.weight(1f),
            )
        } else if (!s.cornering.isNaN() && s.sensorShare >= 0.2f) {
            val label = when {
                s.cornering < StatsCalculator.GENTLE_CORNERING -> R.string.cornering_gentle
                s.cornering < StatsCalculator.FIRM_CORNERING -> R.string.cornering_moderate
                else -> R.string.cornering_firm
            }
            StatTile(stringResource(R.string.stat_cornering), stringResource(label), Modifier.weight(1f))
        }
    }
    if (kind.twoWheeler && !s.lean.isNaN()) {
        Text(stringResource(R.string.lean_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    }
    val accelText = if (kind.motorised) hardLabel(s.hardAccels, s.hardestAccelG, approx) else stringResource(R.string.not_measured)
    val brakeText = hardLabel(s.hardBrakes, s.hardestBrakeG, approx)
    if (events.isEmpty() && s.hardAccels + s.hardBrakes == 0) {
        if (seen != null) Text(stringResource(if (seen) R.string.hard_none else R.string.hard_not_seen), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    } else if (events.isEmpty()) {
        // Counted, but without the moments (a part of a trip): the counts alone.
        StatRow(gap = 16.dp) {
            StatTile(stringResource(R.string.hard_accel_short), accelText, Modifier.weight(1f))
            StatTile(stringResource(R.string.hard_brake_short), brakeText, Modifier.weight(1f))
        }
    } else {
        Spacer(Modifier.height(8.dp))
        HardEventsChart(
            events, s.start, s.end, picked, onPick, f,
            accelLabel = stringResource(R.string.hard_accel_short) + "  " + accelText,
            brakeLabel = stringResource(R.string.hard_brake_short) + "  " + brakeText,
            cursorAt = cursorAt, chart = chart,
        )
    }
}

/** How directly and how twistily the road went, in plain words. */
@Composable
internal fun RouteSection(shape: RouteShape, f: Formatter) {
    val turning = if (shape.twistiness.isNaN()) "" else " " + stringResource(R.string.shape_turning, shape.twistiness.roundToInt())
    InfoTitle(
        stringResource(R.string.detail_route),
        when {
            shape.straightM < 0 -> stringResource(R.string.shape_unknown)
            shape.circuity.isNaN() -> stringResource(R.string.shape_round_trip_note) + turning
            else -> stringResource(R.string.shape_note, f.distance(shape.straightM)) + turning
        },
    )
    RouteShapeTiles(shape)
}

@Composable
internal fun RouteShapeTiles(shape: RouteShape) {
    StatRow {
        StatTile(
            stringResource(R.string.stat_vs_straight),
            if (shape.circuity.isNaN()) stringResource(R.string.shape_round_trip)
            else stringResource(R.string.times_value, String.format(LocalConfiguration.current.locales[0], "%.1f", shape.circuity)),
            Modifier.weight(1f),
        )
        StatTile(
            stringResource(R.string.stat_bends),
            if (shape.twistiness.isNaN()) "–" else stringResource(twistLabel(shape.twistiness)),
            Modifier.weight(1f),
        )
    }
}

@StringRes
internal fun twistLabel(degPerKm: Double): Int = when {
    degPerKm < RouteShape.STRAIGHT_MAX -> R.string.twist_straight
    degPerKm < RouteShape.MODERATE_MAX -> R.string.twist_moderate
    else -> R.string.twist_winding
}

/** "≈ 55 km/h"; "No steady speed" where none was held; a dash when there was too little driving to tell. */
@Composable
internal fun cruisingText(mps: Float?, movingMs: Long, f: Formatter): String = LocalContext.current.resources.let { cruisingText(it, mps, movingMs, f) }

internal fun cruisingText(res: android.content.res.Resources, mps: Float?, movingMs: Long, f: Formatter): String =
    if (mps != null && !mps.isNaN()) res.getString(R.string.approx_value, f.speed(mps)) else if (movingMs >= StatsCalculator.CRUISE_MIN_MS) res.getString(R.string.cruising_none) else "–"


/** A part of a trip: the same sections as a whole trip, in the same order, without the charts. */
@Composable
internal fun StatsSections(s: TripStats, baro: Boolean, f: Formatter, cover: Coverage?, passenger: Boolean = false, unset: Boolean = false) {
    Column {
        TimeSection(s, f, cover)
        SpeedSection(s, f)
        ElevationSection(s, baro, f)
        StyleSection(s, f, emptyList(), passenger = passenger, unset = unset, seen = cover?.hardSeen, score = cover?.fluidity ?: Coverage.Score.MEASURED)
        RouteSection(s.shape, f)
    }
}

@Composable
internal fun Headline(text: String, note: String, /** It is the name of the page. */ page: Boolean = false) {
    Text(text, style = if (page) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge)
    Text(note, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
