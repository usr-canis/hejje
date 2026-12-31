package com.canis.hejje.domain

import com.canis.hejje.obd.ObdStats
import kotlin.math.max
import kotlin.math.min

/** Five seconds of a trip, unpacked. Null: not known. */
class ReadingRow(
    val part: Int, val i: Int,
    /** Wall clock. */
    val t: Long,
    /** Its true length: the last one of a recording is usually shorter than the step. */
    val lengthMs: Long,
    val lat: Double?, val lon: Double?,
    val metres: Double, val movingMs: Long,
    /** m/s */
    val top: Double, val altitude: Double?,
    /** Time the adapter was reading, and with a known fuel figure. */
    val obdMs: Long, val fuelMs: Long,
    val coolant: Double?, val rpm: Double?, val peakRpm: Double?, val rpmMoving: Double?, val rpmMovingMs: Long, val volts: Double?,
    /** Thousandths of the fuel's unit. */
    val fuel: Double?, val idleFuel: Double?,
)

class StopRow(val t: Long, val ms: Long, val engineOnMs: Long, val lat: Double?, val lon: Double?)

class HardRow(val t: Long, val brake: Boolean, val g: Double, val lat: Double, val lon: Double)

/** A trip's recording taken apart into rows, for Analyse and its queries. Nothing is rounded or filled in. */
object AnalyseRows {
    /** Standing this long, engine on or off, is listed as a stop. */
    const val STOP_FROM_MS = 60_000L

    /** A window counts towards the economy when its fuel is known for this share of a full step (as in [ObdStats.compute]). */
    const val SEEN = 0.8

    fun readings(segments: List<Segment>, rpmLimit: Float): List<ReadingRow> = segments.sortedBy { it.start }.flatMapIndexed { part, s ->
        val p = s.data.profile
        val o = s.data.obd?.takeIf { it.size == p.size }
        val r = s.data.route
        List(p.size) { i ->
            val from = i.toLong() * p.stepMs
            // The parts add up to the recording exactly, as the trip's own figures do.
            val length = if (i < p.size - 1) p.stepMs.toLong() else max(0L, s.durationMs - from)
            val at = if (r.size > 0) r.indexAt((from + min(length, p.stepMs.toLong()) / 2.0) / 1000.0).toFloat() else 0f
            val believed = o != null && (o.rpmMax[i].isNaN() || o.rpmMax[i] <= rpmLimit)
            val fuelMs = o?.fuelSeen(i)?.toLong() ?: 0L
            // Without any RPM an older version stored a mean of 0.
            val rpmMoving = if (o != null && believed && !o.rpmMax[i].isNaN()) o.rpmMoving[i] else Float.NaN
            ReadingRow(
                part, i, s.start + from, length,
                if (r.size > 0) r.latAt(at) else null, if (r.size > 0) r.lonAt(at) else null,
                p.dist[i].toDouble(), p.moving[i].toLong(), p.vmax[i].toDouble(), p.alt[i].known(),
                o?.covered?.get(i)?.toLong() ?: 0L, fuelMs,
                o?.coolant?.get(i)?.known(), if (believed) o.rpm[i].known() else null, if (believed) o.rpmMax[i].known() else null,
                rpmMoving.known(), if (o != null && !rpmMoving.isNaN()) o.movingMs[i].toLong() else 0L,
                o?.volts?.get(i)?.known(), if (o != null && fuelMs > 0) o.fuel[i].toDouble() else null, if (o != null && fuelMs > 0) o.idleFuel[i].toDouble() else null,
            )
        }
    }

    private fun Float.known(): Double? = if (isNaN()) null else toDouble()

    /** Standing for [STOP_FROM_MS] or more, also with the engine off between two parts of a trip. */
    fun stops(rows: List<ReadingRow>): List<StopRow> {
        val out = ArrayList<StopRow>()
        var from = -1L
        var to = 0L
        var on = 0L
        var at: ReadingRow? = null
        fun end() {
            if (from >= 0 && to - from >= STOP_FROM_MS) out += StopRow(from, to - from, on, at?.lat, at?.lon)
            from = -1L
        }
        rows.forEachIndexed { k, r ->
            val still = r.movingMs * 10 < r.lengthMs || r.lengthMs == 0L
            val before = rows.getOrNull(k - 1)
            val gap = before != null && r.t > before.t + before.lengthMs
            if (gap) {
                if (from < 0) { from = before.t + before.lengthMs; on = 0; at = before }
                to = r.t
            }
            if (still) {
                if (from < 0) { from = r.t; on = 0; at = r }
                to = r.t + r.lengthMs
                if ((r.rpm ?: 0.0) >= com.canis.hejje.obd.ObdFuel.ENGINE_ON_RPM) on += r.lengthMs
            } else end()
        }
        end()
        return out
    }

    /** The hard events that count for [vehicle], as in the trip's own figures. */
    fun hard(segments: List<Segment>, vehicle: Vehicle): List<HardRow> = segments.sortedBy { it.start }.flatMap { s ->
        s.data.events.filter { StatsCalculator.counts(it.brake, it.peak, vehicle) }.map { HardRow(s.start + it.tMs, it.brake, it.peak / StatsCalculator.G.toDouble(), it.lat, it.lon) }
    }

    /** The passes of [whole] near a spot, from the [rows] and [events] inside it; null when it never came by. */
    fun near(whole: DriveFacts, rows: List<ReadingRow>, events: List<HardRow>, stepMs: Long = 5_000): DriveFacts? {
        if (rows.isEmpty()) return null
        val fuel = rows.filter { it.fuel != null }
        val eco = rows.filter { it.fuelMs >= stepMs * SEEN }
        return whole.copy(
            distanceM = rows.sumOf { it.metres }, totalMs = rows.sumOf { it.lengthMs }, movingMs = rows.sumOf { it.movingMs },
            standingMs = rows.sumOf { max(0L, it.lengthMs - it.movingMs) }, topSpeed = rows.maxOf { it.top }, cruising = null,
            hardBrakes = whole.hardBrakes?.let { events.count { it.brake } }, hardAccels = whole.hardAccels?.let { events.count { !it.brake } }, climbM = 0.0,
            fuel = if (fuel.isEmpty()) null else fuel.sumOf { it.fuel!! } / 1000.0, idleFuel = if (fuel.isEmpty()) null else fuel.sumOf { it.idleFuel!! } / 1000.0,
            economyM = eco.sumOf { it.metres }, economyFuel = eco.sumOf { it.fuel!! } / 1000.0,
            coolant = rows.mapNotNull { it.coolant }.maxOrNull(), warmUpMs = null,
            rpmMs = rows.sumOf { (it.rpmMoving ?: 0.0) * it.rpmMovingMs }, rpmMovingMs = rows.sumOf { it.rpmMovingMs },
            peakRpm = rows.mapNotNull { it.peakRpm }.maxOrNull(), startVolts = null,
            obdMs = rows.sumOf { it.obdMs }, recordedMs = rows.sumOf { it.lengthMs },
        )
    }

    /** The whole trip's figures, the same ones its page shows. */
    fun facts(whole: DriveFacts, stats: ObdStats?): DriveFacts {
        if (stats == null) return whole
        val s = stats.sums
        return whole.copy(
            fuel = if (stats.fuel != null) s.fuel else null, idleFuel = if (stats.idleFuel != null) s.idleFuel else null, fuelUnit = if (stats.fuel != null) stats.fuelUnit else null,
            economyM = s.economyM, economyFuel = s.economyFuel, coolant = stats.coolantMax?.toDouble(), warmUpMs = stats.warmUpMs,
            rpmMs = s.rpmMs, rpmMovingMs = s.rpmMovingMs, peakRpm = stats.rpmMax?.toDouble(), startVolts = stats.voltStart?.toDouble(), obdMs = s.coveredMs,
        )
    }
}
