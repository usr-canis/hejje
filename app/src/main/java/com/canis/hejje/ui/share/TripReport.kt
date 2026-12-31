package com.canis.hejje.ui.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import com.canis.hejje.R
import com.canis.hejje.domain.Coverage
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.HardEvent
import com.canis.hejje.domain.Route
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.TripStats
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.obd.ObdStats
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.detail.cruisingText
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A trip as a printable report: ISO A4 portrait, the drive on a light map and its figures first, then the trip page's
 * own sections in the same order (Timeline, Speed, Elevation, Driving style, Engine, Route). What the app keeps
 * behind an ⓘ is printed as a small note under each section, and every page carries the trip's name and "Page n of N".
 */
object TripReport {
    const val WIDTH = Paper.WIDTH
    const val HEIGHT = Paper.HEIGHT
    private const val MAP_W = WIDTH - 2 * 48
    private const val MAP_H = 280

    /** A line of the timeline; [mark]: the number of a moment on the map. */
    class Row(val time: String, val title: String, val detail: String, val mark: String? = null)

    class Content(
        val title: String,
        val date: String,
        val stats: TripStats,
        val cruising: Float?,
        val routes: List<Route>,
        val timeline: List<Row>,
        val speeds: FloatArray,
        val alts: FloatArray,
        val events: List<HardEvent>,
        val obd: ObdStats?,
        val baro: Boolean,
        val tags: List<String>,
        val note: String,
        val passenger: Boolean = false,
        /** The vehicle is not set yet: nothing that depends on it is shown. */
        val unset: Boolean = false,
        /** Started by motion: the sentence saying the start wasn't recorded; empty otherwise. */
        val gapNote: String = "",
        /** What was not measured. */
        val cover: Coverage? = null,
        /** The moments of the drive that have a place, as numbered in [timeline]. */
        val marks: List<PaperMap.Mark> = emptyList(),
        /** Metres on each kind of road; empty when they were not looked up. */
        val roads: Map<String, Double> = emptyMap(),
    )

    /** The land under the drive; null without internet: the report then says so. */
    suspend fun map(context: Context, c: Content): Bitmap? = frame(c)?.let { PaperMap.load(context, it, 3f, com.canis.hejje.ui.map.MapStyle.Names.ALL) }

    private fun frame(c: Content) = if (c.routes.any { it.size >= 2 }) PaperFrame.around(c.routes, MAP_W, MAP_H, 34) else null

    private fun paper(context: Context, c: Content, map: Bitmap?) = Paper(context, context.getString(R.string.pdf_report), "${c.title}  ·  ${c.date}", map != null)

    /** What of a report can be left out: its graphs, its roads, the car. */
    class Parts(val graphs: Boolean = true, val roads: Boolean = true, val car: Boolean = true)

    /** Writes the report as a PDF. */
    fun write(context: Context, c: Content, f: Formatter, out: OutputStream, map: Bitmap? = null, parts: Parts = Parts()) = paper(context, c, map).let { it.write(blocks(it, c, f, map, parts), out) }

    /** Draws its pages, the first [only] of them, onto canvases from [page]. */
    fun draw(context: Context, c: Content, f: Formatter, map: Bitmap? = null, only: Int = Int.MAX_VALUE, parts: Parts = Parts(), page: (Int) -> Canvas) =
        paper(context, c, map).let { it.draw(blocks(it, c, f, map, parts), only, page) }

    private fun blocks(paper: Paper, c: Content, f: Formatter, map: Bitmap?, parts: Parts): List<Paper.Block> = with(paper) {
        val s = c.stats
        val out = ArrayList<Paper.Block>()
        out += header(c.title, c.date)
        frame(c)?.let { frame ->
            val h = MAP_H.toFloat()
            out += Paper.Block(h, gapBefore = 8f) { cv, top ->
                val box = RectF(Paper.MARGIN, top, WIDTH - Paper.MARGIN, top + h)
                PaperMap.draw(context, cv, box, frame, map, c.routes, bySpeed = false, marks = c.marks, corner = 12f)
                cv.drawRoundRect(box, 12f, 12f, stroke(Paper.RULE, .8f))
            }
            if (map == null) out += paragraph(str(R.string.pdf_no_map), 8.5f, Paper.MUTED, gap = 5f, withPrevious = true)
        }
        // The headline figures, as on the trip page.
        val parked = com.canis.hejje.ui.detail.parkedMs(s.stoppedMs, c.cover)
        out += panel(
            listOf(
                str(R.string.stat_distance) to f.distance(s.distanceM),
                str(if (parked > 0) R.string.stat_time_parked else R.string.stat_time) to com.canis.hejje.ui.detail.timeText(s.driveMs, parked, f),
                str(R.string.stat_moving) to f.duration(s.movingMs),
                str(R.string.stat_avg_speed) to f.speed(s.avgMovingSpeed),
                str(R.string.stat_cruising) to cruisingText(context.resources, c.cruising, c.stats.movingMs, f),
                str(R.string.stat_max_speed) to f.speed(s.maxSpeed),
            ),
            columns = 3,
        )
        if (c.gapNote.isNotBlank()) out += paragraph(c.gapNote, 10f, Paper.MUTED, gap = 4f)
        if (c.tags.isNotEmpty()) out += paragraph(str(R.string.pdf_tags, c.tags.joinToString(", ")), 10f, Paper.INK, gap = 4f)
        if (c.note.isNotBlank()) out += paragraph(str(R.string.pdf_note, c.note.trim()), 10f, Paper.INK, gap = 4f)

        // Timeline.
        out += title(str(R.string.detail_timeline))
        out += timeLine(s, c.cover, f)
        c.cover?.let { com.canis.hejje.ui.detail.coverText(context.resources, it, f) }?.let { out += paragraph(it, 10f, Paper.MUTED, gap = 4f) }
        val stops = c.cover?.parked(s.stops) ?: s.stops
        out += figures(
            listOf(
                str(R.string.stat_stops) to if (stops.isEmpty()) str(R.string.stops_none) else str(R.string.stops_value, stops.size, f.duration(stops.sumOf { it.durationMs })),
                str(R.string.stat_night) to str(R.string.percent, (s.nightShare * 100).roundToInt()),
            ),
            columns = 3,
        )
        c.timeline.forEach { r -> out += timelineRow(r.time, r.mark, r.title, r.detail) }
        out += note(str(R.string.timeline_note))

        if (parts.graphs) {
        // Speed.
        out += title(str(R.string.detail_speed))
        val from = f.timeIn(s.start, s.start, s.end)
        val to = f.timeIn(s.end, s.start, s.end)
        if (c.speeds.size >= 2) {
            // The same scale as on the trip's page.
            val unit = if (f.miles) 2.236936f else 3.6f
            val high = max(20f, kotlin.math.ceil(c.speeds.max() * unit / 20f) * 20f) / unit
            out += chart(c.speeds, 0f, high, f.speed(high), f.speed(0f), from, to, Paper.ACCENT)
        }
        out += bands(str(R.string.detail_speed_bands), s.bandsMs.toList(), f) { f.band(it, s.kind) + " " + f.speedUnit }
        out += note(str(R.string.cruising_note))

        // Elevation.
        out += title(str(R.string.detail_elevation))
        if (s.altMin.isNaN()) {
            out += paragraph(str(R.string.detail_no_elevation), 10f, Paper.MUTED)
        } else {
            val known = c.alts.filter { !it.isNaN() }
            if (known.size >= 2) {
                val lo = known.min()
                val hi = known.max()
                val span = maxOf(20f, hi - lo)
                val mid = (lo + hi) / 2
                out += chart(c.alts, mid - span / 2, mid + span / 2, f.height(mid + span / 2), f.height(mid - span / 2), from, to, Paper.ACCENT)
            }
            out += figures(
                listOf(
                    str(R.string.stat_gain) to f.height(s.elevGain), str(R.string.stat_loss) to f.height(s.elevLoss),
                    str(R.string.stat_alt_min) to f.height(s.altMin), str(R.string.stat_alt_max) to f.height(s.altMax),
                ),
                columns = 4,
            )
            out += note(str(if (c.baro) R.string.detail_elevation_baro else R.string.detail_elevation_gps))
        }

        }

        // Roads.
        val kinds = com.canis.hejje.domain.Extras.ROADS.filter { (c.roads[it] ?: 0.0) >= 50 }
        if (parts.roads && kinds.isNotEmpty()) {
            out += title(str(R.string.road_title))
            out += figures(kinds.map { str(com.canis.hejje.ui.detail.roadName(it)) to f.distance(c.roads.getValue(it)) })
            c.roads[com.canis.hejje.domain.Extras.UNKNOWN]?.takeIf { it >= 100 }?.let { out += paragraph(str(R.string.road_unknown, f.distance(it)), 10f, Paper.MUTED, gap = 4f) }
        }

        // Driving style.
        out += title(str(R.string.detail_style))
        val kind = s.kind
        val approx = kind.twoWheeler || s.sensorShare < 0.05f
        val cornering = if (kind.twoWheeler) {
            if (s.lean.isNaN()) str(R.string.not_measured) else str(R.string.lean_value, s.lean.roundToInt())
        } else if (!s.cornering.isNaN() && s.sensorShare >= 0.2f) str(
            when {
                s.cornering < StatsCalculator.GENTLE_CORNERING -> R.string.cornering_gentle
                s.cornering < StatsCalculator.FIRM_CORNERING -> R.string.cornering_moderate
                else -> R.string.cornering_firm
            },
        ) else "–"
        fun hard(n: Int, g: Float) =
            if (n == 0 || g.isNaN()) n.toString() else str(if (approx) R.string.stat_hard_value_approx else R.string.stat_hard_value, n, "%.2f".format(g))
        if (c.passenger) {
            out += paragraph(str(R.string.detail_passenger), 10f, Paper.MUTED, gap = 4f)
        } else if (c.unset) {
            out += paragraph(str(R.string.detail_style_unset), 10f, Paper.MUTED, gap = 4f)
        } else {
        out += figures(
            listOf(
                str(R.string.stat_smoothness) to if (c.cover?.fluidity == com.canis.hejje.domain.Coverage.Score.NOT) str(R.string.not_measured) else when (kind) {
                    VehicleKind.CAR if c.cover?.fluidity != com.canis.hejje.domain.Coverage.Score.ABOUT -> str(R.string.stat_smoothness_value, s.smoothness)
                    VehicleKind.BICYCLE -> str(R.string.not_measured)
                    else -> str(R.string.fluidity_approx, s.smoothness)
                },
                str(if (kind.twoWheeler) R.string.stat_lean else R.string.stat_cornering) to cornering,
                str(R.string.hard_accel_short) to if (kind.motorised) hard(s.hardAccels, s.hardestAccelG) else str(R.string.not_measured),
                str(R.string.hard_brake_short) to hard(s.hardBrakes, s.hardestBrakeG),
            ),
            columns = 4,
        )
        if (c.events.isNotEmpty()) {
            out += tableRow(listOf(str(R.string.pdf_col_time), str(R.string.pdf_col_event), str(R.string.pdf_col_force), str(R.string.pdf_col_speed)), COLS_EVENTS, header = true)
            c.events.sortedBy { it.at }.forEach { e ->
                out += tableRow(
                    listOf(f.time(e.at), str(if (e.brake) R.string.hard_brake_short else R.string.hard_accel_short), (if (approx) "≈ " else "") + "%.2f g".format(e.g), f.speed(e.speed)),
                    COLS_EVENTS, dot = if (e.brake) Paper.BRAKE else Paper.ACCENT,
                )
            }
        } else if (s.hardAccels + s.hardBrakes == 0 && (c.cover == null || c.cover.hardSeen != null)) {
            out += paragraph(str(if (c.cover?.hardSeen != false) R.string.hard_none else R.string.hard_not_seen), 10f, Paper.MUTED, gap = 4f)
        }
        out += note(
            when {
                kind == VehicleKind.BICYCLE -> str(R.string.detail_bicycle_note)
                kind.twoWheeler -> str(R.string.detail_two_wheeler_note)
                s.sensorShare >= 0.05f -> str(R.string.detail_sensor_note, (s.sensorShare * 100).roundToInt())
                else -> str(R.string.detail_gps_note)
            },
        )
        }

        // Engine, with the OBD adapter.
        c.obd?.takeIf { parts.car }?.let { o ->
            out += title(str(R.string.obd_engine_section))
            // Only what the car reported on this trip.
            out += figures(
                buildList {
                    if (o.fuel != null) {
                        add(str(R.string.obd_fuel_used) to ObdFormat.fuel(o.fuel, o.fuelUnit))
                        add(str(R.string.obd_economy) to (o.economy?.let { ObdFormat.economy(it, o.fuelUnit, f.miles) } ?: "–"))
                    }
                    o.idleMs?.let { add(str(R.string.obd_idling) to f.duration(it)) }
                    if (o.idleMs != null) o.idleFuel?.let { add(str(R.string.obd_idle_fuel) to ObdFormat.fuel(it, o.fuelUnit)) }
                    if (o.rpmMax != null) add(str(R.string.obd_rpm_avg_top) to (if (o.rpmAvg == null) "–" else "%,d / %,d".format(o.rpmAvg.roundToInt(), o.rpmMax.roundToInt())))
                    o.coolantMax?.let { add(str(R.string.obd_coolant_peak) to ObdFormat.temp(it)) }
                    if (o.voltStart != null && o.voltEnd != null) add(str(R.string.obd_battery) to "%.1f → %.1f V".format(o.voltStart, o.voltEnd))
                },
            )
            val pct = (o.share * 100).roundToInt()
            if (pct < com.canis.hejje.ui.detail.ALL_READ) out += paragraph(str(R.string.obd_part_read, pct), 10f, Paper.MUTED, gap = 4f)
            o.rpmBandsMs?.takeIf { it.sum() > 0 }?.let { out += bands(str(R.string.insights_rpm_bands), it.toList(), f) { i -> ObdFormat.rpmBand(i, o.rpmEdges) } }
        }

        // Route.
        out += title(str(R.string.detail_route))
        val shape = s.shape
        out += figures(
            listOf(
                str(R.string.stat_vs_straight) to (if (shape.circuity.isNaN()) str(R.string.shape_round_trip) else str(R.string.times_value, "%.1f".format(shape.circuity))),
                str(R.string.stat_bends) to (if (shape.twistiness.isNaN()) "–" else str(com.canis.hejje.ui.detail.twistLabel(shape.twistiness))),
            ),
            columns = 3,
        )
        val turning = if (shape.twistiness.isNaN()) "" else " " + str(R.string.shape_turning, shape.twistiness.roundToInt())
        out += note(
            when {
                shape.straightM < 0 -> str(R.string.shape_unknown)
                shape.circuity.isNaN() -> str(R.string.shape_round_trip_note) + turning
                else -> str(R.string.shape_note, f.distance(shape.straightM)) + turning
            },
        )
        return out
    }

    private val COLS_EVENTS = listOf(0.2f, 0.3f, 0.25f, 0.25f)

}
