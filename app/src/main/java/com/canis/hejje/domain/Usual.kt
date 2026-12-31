package com.canis.hejje.domain

import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** One drive as it is compared with others: the whole of a trip, or its way through a saved segment. */
class DriveTime(val tripId: Long, val start: Long, val totalMs: Long, val standingMs: Long, /** While moving, m/s. */ val speed: Float)

/**
 * How a drive compares with the similar drives before it. What can be said grows with how many there
 * are: one is only "last time", two are two drives, and from three there is a usual.
 */
class Usual(
    val me: DriveTime,
    /** The drives compared with, latest first. */
    val others: List<DriveTime>,
    /** Every similar drive, latest first: [others] and the ones left out for their age or time of day. */
    val all: List<DriveTime>,
    /** Whether [others] are only those that set off around the same time of day. */
    val sameHour: Boolean,
    /** Whether they are also only those of the same kind of day: Monday to Friday, or the weekend. */
    val sameDays: Boolean,
    val weekend: Boolean,
    private val sameMs: Long,
) {
    val n get() = others.size
    val usualMs: Long = quartile(others.map { it.totalMs }, 0.5)
    val usualStandingMs: Long = quartile(others.map { it.standingMs }, 0.5)
    val usualSpeed: Float = quartile(others.map { (it.speed * 1000).toLong() }, 0.5) / 1000f
    val diffMs get() = me.totalMs - usualMs
    val percent get() = if (usualMs > 0) (abs(diffMs) * 100.0 / usualMs).roundToLong().toInt() else 0
    val aboutSame get() = same(me.totalMs, usualMs, sameMs)

    /** Half of the drives took this long (Q1 to Q3); from eight drives. */
    val normal: LongRange? = if (n >= RANGE_FROM) quartile(others.map { it.totalMs }, 0.25)..quartile(others.map { it.totalMs }, 0.75) else null
    val fasterThan get() = others.count { it.totalMs > me.totalMs }
    val unusual: Boolean get() {
        val r = normal ?: return false
        val far = (r.last - r.first) * 1.5
        // Drives that hardly ever differ would make a minute more "unusual".
        return !aboutSame && (me.totalMs > r.last + far || me.totalMs < r.first - far)
    }

    /** The average, used only to split the difference: averages of the parts add up to it, medians do not. */
    val averageMs: Long = others.map { it.totalMs }.average().toLong()
    val standingDiffMs: Long = me.standingMs - others.map { it.standingMs }.average().toLong()
    val movingDiffMs: Long = me.totalMs - averageMs - standingDiffMs

    /** The average of the latest five and of the five before them; from ten drives. */
    val trend: Pair<Long, Long>? =
        if (n >= TREND_FROM) others.take(5).map { it.totalMs }.average().toLong() to others.subList(5, 10).map { it.totalMs }.average().toLong() else null

    companion object {
        const val USUAL_FROM = 3
        const val RANGE_FROM = 8
        const val TREND_FROM = 10
        private const val LATEST = 20
        private const val YEAR_MS = 365L * 86_400_000
        private const val HOUR_MIN = 60
        private const val SAME_HOUR_FROM = 5
        /** Less than this apart is no difference, for whole drives and for segments. */
        const val SAME_TRIP_MS = 60_000L
        const val SAME_SEGMENT_MS = 1_000L

        fun same(a: Long, b: Long, floorMs: Long) = abs(a - b) <= max(floorMs.toDouble(), b * 0.03)

        /** Compares [me] with those of [similar] that came before it; null when there are none. */
        fun of(me: DriveTime, similar: List<DriveTime>, sameMs: Long, zone: ZoneId = ZoneId.systemDefault()): Usual? {
            val all = similar.filter { it.start < me.start }.sortedByDescending { it.start }
            if (all.isEmpty()) return null
            val recent = all.filter { me.start - it.start <= YEAR_MS }.take(LATEST).takeIf { it.size >= RANGE_FROM } ?: all
            val then = minute(me.start, zone)
            val near = recent.filter { d -> abs(minute(d.start, zone) - then).let { min(it, 1440 - it) } <= HOUR_MIN }
            // Monday to Friday and the weekend are two kinds of traffic, where there are enough drives of each.
            val alike = near.filter { weekend(it.start, zone) == weekend(me.start, zone) }
            val days = alike.size >= SAME_HOUR_FROM
            val hour = days || near.size >= SAME_HOUR_FROM
            return Usual(me, if (days) alike else if (hour) near else recent, all, hour, days, weekend(me.start, zone), sameMs)
        }

        private fun weekend(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).dayOfWeek.value > 5

        private fun minute(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).let { it.hour * 60 + it.minute }

        /** The value [p] of the way through [values] when sorted, between two of them where it falls so. */
        fun quartile(values: List<Long>, p: Double): Long {
            val s = values.sorted()
            val i = (s.size - 1) * p
            val low = floor(i).toInt()
            return (s[low] + (s[min(low + 1, s.size - 1)] - s[low]) * (i - low)).roundToLong()
        }
    }
}

/** The way a drive went, as points about [STEP_M] apart, to tell whether two drives used the same roads. */
class Course private constructor(private val lat: DoubleArray, private val lon: DoubleArray, private val turn: DoubleArray) {
    val size get() = lat.size

    private val kLon = if (size == 0) 1.0 else cos(Math.toRadians(lat[0])) * M_PER_DEG
    private val grid: Map<Long, List<Int>> by lazy { (0 until size).groupBy { cell(x(it), y(it)) } }

    private fun x(i: Int) = lon[i] * kLon
    private fun y(i: Int) = lat[i] * M_PER_DEG
    private fun cell(x: Double, y: Double) = floor(x / STEP_M).toLong() * 100_000_000L + floor(y / STEP_M).toLong()

    /** Whether this drive used the road at point [i] of [other], in the same direction. */
    private fun has(other: Course, i: Int): Boolean {
        val px = other.lon[i] * kLon
        val py = other.lat[i] * M_PER_DEG
        for (dx in -1..1) for (dy in -1..1) for (j in grid[cell(px + dx * STEP_M, py + dy * STEP_M)].orEmpty()) {
            // Points lie anywhere along the road: only the distance across it matters.
            val ex = px - x(j)
            val ey = py - y(j)
            val along = ex * kotlin.math.sin(turn[j]) + ey * cos(turn[j])
            val across = ex * cos(turn[j]) - ey * kotlin.math.sin(turn[j])
            if (abs(along) <= STEP_M && abs(across) <= ROAD_M && abs(angle(turn[j] - other.turn[i])) <= SAME_WAY) return true
        }
        return false
    }

    private fun share(of: Course) = if (of.size == 0) 0.0 else (0 until of.size).count { has(of, it) } / of.size.toDouble()

    /** The part of the longer way round that both drives have in common, 0 to 1. */
    fun common(other: Course): Double = min(share(other), other.share(this))

    /** Whether it went within [reachM] of a place. */
    fun passes(la: Double, lo: Double, reachM: Double): Boolean = (0 until size).any { Geo.distance(lat[it], lon[it], la, lo) <= reachM }

    /** The point of it farthest from a place. */
    fun farthest(la: Double, lo: Double): Pair<Double, Double>? = (0 until size).maxByOrNull { Geo.distance(lat[it], lon[it], la, lo) }?.let { lat[it] to lon[it] }

    /** The points of this way that [other] did not take, one every 100 m. */
    fun without(other: Course): List<Pair<Double, Double>> = (0 until size).filter { !other.has(this, it) }.map { lat[it] to lon[it] }

    /** The place on this way that lies farthest from [other]: what tells the two routes apart. */
    fun apart(other: Course): Pair<Double, Double>? = (0 until size step 5).filter { !other.has(this, it) }.maxByOrNull { i ->
        (0 until other.size step 5).minOfOrNull { j -> Geo.distance(lat[i], lon[i], other.lat[j], other.lon[j]) } ?: 0.0
    }?.let { lat[it] to lon[it] }

    companion object {
        private const val STEP_M = 100.0
        private const val ROAD_M = 50.0
        private const val M_PER_DEG = 111_320.0
        private const val SAME_WAY = PI / 3
        /** Both ends within this, and this much of the way the same: a similar drive. */
        const val ENDS_M = 300.0
        const val SAME_ROADS = 0.8

        private fun angle(a: Double): Double {
            var r = a % (2 * PI)
            if (r > PI) r -= 2 * PI
            if (r < -PI) r += 2 * PI
            return r
        }

        fun of(segments: List<Segment>): Course {
            val lat = ArrayList<Double>()
            val lon = ArrayList<Double>()
            val turn = ArrayList<Double>()
            for (s in segments.sortedBy { it.start }) {
                val r = s.data.route
                var left = 0.0
                for (e in 0 until r.size - 1) {
                    val d = Geo.distance(r.lat[e], r.lon[e], r.lat[e + 1], r.lon[e + 1])
                    if (d <= 0) continue
                    val way = kotlin.math.atan2((r.lon[e + 1] - r.lon[e]) * cos(Math.toRadians(r.lat[e])), r.lat[e + 1] - r.lat[e])
                    var at = left
                    while (at < d) {
                        lat += r.lat[e] + (r.lat[e + 1] - r.lat[e]) * at / d
                        lon += r.lon[e] + (r.lon[e + 1] - r.lon[e]) * at / d
                        turn += way
                        at += STEP_M
                    }
                    left = at - d
                }
            }
            return Course(lat.toDoubleArray(), lon.toDoubleArray(), turn.toDoubleArray())
        }
    }
}
