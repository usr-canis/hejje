package com.canis.hejje.domain

import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A trip's recorded pieces, for finding stretches. */
class TripTrack(val tripId: Long, val segments: List<Segment>)

/** One drive from A to B. [start] is when the car passed A (epoch ms). */
class StretchPass(
    val tripId: Long,
    val start: Long,
    val durationMs: Long,
    val distanceM: Double,
    val maxSpeed: Float,
    val stoppedMs: Long,
    val hardBrakes: Int,
    val lat: DoubleArray,
    val lon: DoubleArray,
    /** Parked on the way with the recording off, between two recordings of the trip: not part of [durationMs]. */
    val parkedMs: Long = 0,
) {
    /** Circuity and twistiness of this drive along the stretch. */
    val shape: RouteShape by lazy { RouteShape.of(listOf(lat to lon), distanceM, roundTrips = false) }

    /** When the car left A and reached B (epoch ms): the section of the trip this drive covers. */
    val end: Long get() = start + durationMs + parkedMs

    val avgSpeed: Float get() = if (durationMs > 0) (distanceM / (durationMs / 1000.0)).toFloat() else 0f
}

/** All drives along a stretch, newest first, with the typical, fastest and slowest. */
class StretchSummary(
    val passes: List<StretchPass>,
    val typicalMs: Long,
    val fastest: StretchPass,
    val slowest: StretchPass,
    val distanceM: Double,
    /** The typical (median) circuity and twistiness of the drives. */
    val shape: RouteShape = RouteShape.NONE,
)

/**
 * Finds every drive that went from point A to point B, using the stored routes, so it works for
 * all trips ever recorded. A drive counts when its route passes within [reach] of A and later of
 * B on the same trip; a stop on the way with the engine off is left out of its time: near enough is good enough, and more so on a long stretch. The time runs from leaving A (not from waiting there, e.g. at a red
 * light or before setting off) to first reaching B.
 */
object Stretches {
    const val MATCH_M = 40.0
    /** The most the ends may be missed by, however long the stretch: farther off is another road. */
    const val MAX_MATCH_M = 120.0
    /** The share of a stretch by which a drive may miss either end. */
    private const val MATCH_SHARE = 0.05

    /** How far from A and B a drive may pass and still count, metres. */
    fun reach(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double =
        (Geo.distance(aLat, aLon, bLat, bLon) * MATCH_SHARE).coerceIn(MATCH_M, MAX_MATCH_M)

    /** A and B must be at least this far apart. */
    const val MIN_GAP_M = 2 * MATCH_M
    private const val SAME_SPOT_M = 5.0
    /** Standing near a point this long is waiting there, not passing it, seconds. */
    private const val LINGER_S = 10.0
    /** Two passes this close to a dragged end are on the same road. */
    private const val SAME_ROAD_M = 25.0
    private const val MAX_PASS_MS = 3 * 3_600_000L

    /** The nearest point on any driven route to ([lat], [lon]) within [maxM] metres, or null. */
    fun snap(lat: Double, lon: Double, tracks: List<TripTrack>, maxM: Double): Pair<Double, Double>? {
        var best = maxM
        var out: Pair<Double, Double>? = null
        for (track in tracks) for (seg in track.segments) {
            val r = seg.data.route
            if (r.size == 0) continue
            if (r.size == 1) {
                val d = Geo.distance(lat, lon, r.lat[0], r.lon[0])
                if (d <= best) { best = d; out = r.lat[0] to r.lon[0] }
                continue
            }
            for (e in 0 until r.size - 1) {
                val (d, u) = closest(r, e, lat, lon)
                if (d <= best) {
                    best = d
                    out = (r.lat[e] + u * (r.lat[e + 1] - r.lat[e])) to (r.lon[e] + u * (r.lon[e + 1] - r.lon[e]))
                }
            }
        }
        return out
    }

    fun find(aLat: Double, aLon: Double, bLat: Double, bLon: Double, tracks: List<TripTrack>): List<StretchPass> {
        val all = ArrayList<StretchPass>()
        for (track in tracks) for (run in runs(track)) all += passes(track.tripId, run, aLat, aLon, bLat, bLon)
        if (all.isEmpty()) return all
        // A drive that went somewhere else between A and B is not this stretch: keep only routes of a
        // similar length to the shortest one (which still allows a different road between the two).
        val shortest = all.minOf { it.distanceM }
        val limit = max(shortest * 1.5, shortest + 1_000)
        return all.filter { it.distanceM <= limit }.sortedByDescending { it.start }
    }

    /**
     * When [track] came closest to ([lat], [lon]) (epoch ms, along its route line), or null when it
     * never came within [maxM]. Looks across all its recordings.
     */
    fun timeNear(track: TripTrack, lat: Double, lon: Double, maxM: Double = MATCH_M): Long? {
        var best = maxM
        var at: Long? = null
        for (s in track.segments) {
            val r = s.data.route
            for (e in 0 until r.size - 1) {
                val (u, d) = project(r, e, lat, lon)
                if (d <= best) {
                    best = d
                    at = s.start + ((r.time[e] + u * (r.time[e + 1] - r.time[e])) * 1000).toLong()
                }
            }
            if (r.size == 1 && Geo.distance(lat, lon, r.lat[0], r.lon[0]) <= best) {
                best = Geo.distance(lat, lon, r.lat[0], r.lon[0])
                at = s.start + r.t[0] * 1000L
            }
        }
        return at
    }

    /**
     * The time (epoch ms) at which [track] was where a dragged end is held, [lat], [lon]. On a road
     * driven more than once it is the time nearest to [near], so a drag never jumps to another pass.
     */
    fun timeAlong(track: TripTrack, lat: Double, lon: Double, near: Long): Long? {
        val edges = ArrayList<DoubleArray>()
        for (s in track.segments) {
            val r = s.data.route
            for (e in 0 until r.size - 1) {
                val (u, d) = project(r, e, lat, lon)
                edges += doubleArrayOf(d, s.start + (r.time[e] + u * (r.time[e + 1] - r.time[e])) * 1000.0)
            }
        }
        val reach = (edges.minOfOrNull { it[0] } ?: return null) + SAME_ROAD_M
        // Each time the drive came by, at its closest.
        var best: DoubleArray? = null
        var visit: DoubleArray? = null
        fun close() {
            val v = visit ?: return
            if (best.let { it == null || kotlin.math.abs(v[1] - near) < kotlin.math.abs(it[1] - near) }) best = v
            visit = null
        }
        for (e in edges) {
            if (e[0] > reach) close() else if (visit.let { it == null || e[0] < it[0] }) visit = e
        }
        close()
        return best?.get(1)?.toLong()
    }

    /** Where along edge [e] of [r] the point is closest (0..1) and how far it is from there (m). */
    private fun project(r: Route, e: Int, lat: Double, lon: Double): Pair<Double, Double> {
        val k = cos(Math.toRadians(lat)) * 111_320.0
        val ax = (r.lon[e] - lon) * k
        val ay = (r.lat[e] - lat) * 111_320.0
        val dx = (r.lon[e + 1] - r.lon[e]) * k
        val dy = (r.lat[e + 1] - r.lat[e]) * 111_320.0
        val len = dx * dx + dy * dy
        val u = if (len == 0.0) 0.0 else (-(ax * dx + ay * dy) / len).coerceIn(0.0, 1.0)
        return u to hypot(ax + u * dx, ay + u * dy)
    }

    /** When [track] starts and ends (epoch ms), or null when it has no segments. */
    fun span(track: TripTrack): Pair<Long, Long>? =
        if (track.segments.isEmpty()) null else track.segments.minOf { it.start } to track.segments.maxOf { it.end }

    /**
     * The part of [track] from [from] to [to] (epoch ms), along its route line: where it starts and
     * ends, its distance, top speed and parked time between segments, which its duration leaves out. Null when nothing is in range.
     */
    fun slice(track: TripTrack, from: Long, to: Long): StretchPass? {
        if (to <= from) return null
        val lat = ArrayList<Double>()
        val lon = ArrayList<Double>()
        var dist = 0.0
        var top = 0f
        var parked = 0L
        var lastEnd = -1L
        val later = runs(track).flatMap { it.drop(1) }.toSet()
        for (s in track.segments.sortedBy { it.start }) {
            if (s.end <= from || s.start >= to) continue
            // Parked between two segments, within the part; not where it was driven unrecorded.
            if (lastEnd >= 0 && s in later) parked += max(0L, min(s.start, to) - max(lastEnd, from))
            lastEnd = s.end
            val r = s.data.route
            if (r.size == 0) continue
            val ia = r.indexAt((max(from, s.start) - s.start) / 1000.0)
            val ib = r.indexAt((min(to, s.end) - s.start) / 1000.0)
            var first = true
            fun put(fi: Double) {
                val i = fi.toInt().coerceIn(0, r.size - 1)
                val j = min(i + 1, r.size - 1)
                val f = fi - i
                val y = r.lat[i] + (r.lat[j] - r.lat[i]) * f
                val x = r.lon[i] + (r.lon[j] - r.lon[i]) * f
                // Distance only along this segment's line, not across the gap from the last one.
                if (!first) dist += Geo.distance(lat.last(), lon.last(), y, x)
                first = false
                lat += y
                lon += x
            }
            put(ia)
            var k = ia.toInt() + 1
            while (k < ib) { put(k.toDouble()); k++ }
            if (ib > ia) put(ib)
            for (i in ia.toInt()..min(ib.toInt() + 1, r.size - 1)) top = max(top, r.v[i])
        }
        if (lat.isEmpty()) return null
        return StretchPass(track.tripId, from, to - from - parked, dist, top, 0, 0, lat.toDoubleArray(), lon.toDoubleArray(), parked)
    }

    fun summarize(passes: List<StretchPass>, zone: ZoneId = ZoneId.systemDefault()): StretchSummary? {
        if (passes.isEmpty()) return null
        return StretchSummary(
            passes = passes,
            typicalMs = median(passes.map { it.durationMs }),
            fastest = passes.minBy { it.durationMs },
            slowest = passes.maxBy { it.durationMs },
            distanceM = passes.map { it.distanceM }.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 },
            shape = typicalShape(passes.map { it.shape }),
        )
    }

    private fun typicalShape(shapes: List<RouteShape>): RouteShape {
        fun mid(v: List<Double>) = v.filter { !it.isNaN() }.sorted().let { if (it.isEmpty()) Double.NaN else (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
        val straight = shapes.map { it.straightM }.filter { it >= 0 }
        return RouteShape(if (straight.isEmpty()) -1.0 else mid(straight), mid(shapes.map { it.circuity }), mid(shapes.map { it.twistiness }))
    }

    private fun median(values: List<Long>): Long {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** Distance (m) from the point to edge [e] of the route, and where along the edge (0..1) it is closest. */
    private fun closest(r: Route, e: Int, lat: Double, lon: Double): Pair<Double, Double> {
        val ax = Geo.x(r.lon[e], lon, lat)
        val ay = Geo.y(r.lat[e], lat)
        val bx = Geo.x(r.lon[e + 1], lon, lat)
        val by = Geo.y(r.lat[e + 1], lat)
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val u = if (len2 <= 1e-9) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
        val px = ax + u * dx
        val py = ay + u * dy
        return sqrt(px * px + py * py) to u
    }

    private class Visit(val edge: Int, val u: Double, val tSec: Double, val atA: Boolean)

    /**
     * Each time the route comes near the point. When the car lingers there (waiting, or parked at
     * the start), [leaving] picks the moment it moves on, otherwise the moment it arrives.
     */
    private fun visits(r: Route, lat: Double, lon: Double, reach: Double, leaving: Boolean): List<Visit> {
        val n = r.size - 1
        if (n < 1) return emptyList()
        val d = DoubleArray(n)
        val u = DoubleArray(n)
        for (e in 0 until n) closest(r, e, lat, lon).let { d[e] = it.first; u[e] = it.second }
        val out = ArrayList<Visit>()
        var e = 0
        while (e < n) {
            if (d[e] > reach) { e++; continue }
            var end = e
            while (end + 1 < n && d[end + 1] <= reach) end++
            var nearest = Double.MAX_VALUE
            for (i in e..end) nearest = min(nearest, d[i])
            fun time(i: Int) = r.time[i] + u[i] * (r.time[i + 1] - r.time[i])
            // Where it is closest; only a car that lingered there counts from when it moved on (or came).
            val close = (e..end).first { d[it] <= nearest + 0.01 }
            val linger = if (leaving) (end downTo e).first { d[it] <= nearest + SAME_SPOT_M } else (e..end).first { d[it] <= nearest + SAME_SPOT_M }
            val pick = if (kotlin.math.abs(time(linger) - time(close)) >= LINGER_S) linger else close
            val t = time(pick)
            out += Visit(pick, u[pick], t, leaving)
            e = end + 1
        }
        return out
    }

    /**
     * The recordings of [track] in the order driven, those with only a stop between them together. Where the car was
     * driven and nobody recorded it, the time is not known: a drive does not go on across that.
     */
    fun runs(track: TripTrack): List<List<Segment>> {
        val out = ArrayList<MutableList<Segment>>()
        for (s in track.segments.filter { it.data.route.size > 1 }.sortedBy { it.start }) {
            val last = out.lastOrNull()?.last()?.data?.route
            val r = s.data.route
            if (last != null && Geo.distance(last.lat[last.size - 1], last.lon[last.size - 1], r.lat[0], r.lon[0]) <= Coverage.APART_M) out.last() += s
            else out += mutableListOf(s)
        }
        return out
    }

    private class At(val seg: Int, val visit: Visit, val ms: Long)

    private fun passes(tripId: Long, run: List<Segment>, aLat: Double, aLon: Double, bLat: Double, bLon: Double): List<StretchPass> {
        val reach = reach(aLat, aLon, bLat, bLon)
        val events = run.flatMapIndexed { i, s ->
            val r = s.data.route
            (visits(r, aLat, aLon, reach, leaving = true) + visits(r, bLat, bLon, reach, leaving = false))
                .sortedBy { it.tSec }.map { At(i, it, s.start + (it.tSec * 1000).toLong()) }
        }
        if (events.none { it.visit.atA } || events.none { !it.visit.atA }) return emptyList()
        val out = ArrayList<StretchPass>()
        var lastA: At? = null
        for (v in events) {
            if (v.visit.atA) { lastA = v; continue }
            val a = lastA ?: continue
            lastA = null
            val pass = build(tripId, run, a, v)
            if (pass.durationMs <= 0 || pass.durationMs > MAX_PASS_MS || pass.distanceM <= 0) continue
            out += pass
        }
        return out
    }

    private fun build(tripId: Long, run: List<Segment>, a: At, b: At): StretchPass {
        // The stretch's own line: from the point at A, through the route, to the point at B.
        val lat = ArrayList<Double>()
        val lon = ArrayList<Double>()
        var distance = 0.0
        var stopped = 0.0
        var top = 0f
        var brakes = 0
        var away = 0L
        for (k in a.seg..b.seg) {
            val seg = run[k]
            val r = seg.data.route
            // Between two recordings the car was parked: that time is not driving.
            if (k > a.seg) away += max(0L, seg.start - run[k - 1].end)
            val from = if (k == a.seg) a.visit else null
            val to = if (k == b.seg) b.visit else null
            var first = true
            fun put(y: Double, x: Double) {
                if (!first) distance += Geo.distance(lat.last(), lon.last(), y, x)
                first = false
                lat += y
                lon += x
            }
            fun at(v: Visit) = put(r.lat[v.edge] + v.u * (r.lat[v.edge + 1] - r.lat[v.edge]), r.lon[v.edge] + v.u * (r.lon[v.edge + 1] - r.lon[v.edge]))
            from?.let(::at)
            val nodes = (if (from == null) 0 else from.edge + 1)..(to?.edge ?: (r.size - 1))
            for (i in nodes) { put(r.lat[i], r.lon[i]); top = max(top, r.v[i]) }
            to?.let(::at)

            // Top speed, standing time and hard braking from the 5-second record within the stretch.
            val p = seg.data.profile
            val fromMs = if (from == null) 0.0 else from.tSec * 1000
            val toMs = if (to == null) (seg.end - seg.start).toDouble() else to.tSec * 1000
            for (i in 0 until p.size) {
                val ws = i.toDouble() * p.stepMs
                val overlap = min(ws + p.stepMs, toMs) - max(ws, fromMs)
                if (overlap <= 0) continue
                stopped += (p.stepMs - p.moving[i]).coerceAtLeast(0) * (overlap / p.stepMs)
                if (overlap >= p.stepMs / 2.0) top = max(top, p.vmax[i])
            }
            brakes += seg.data.events.count { it.brake && it.tMs >= fromMs && it.tMs <= toMs }
        }
        return StretchPass(
            tripId = tripId,
            start = a.ms,
            durationMs = b.ms - a.ms - away,
            distanceM = distance,
            maxSpeed = top,
            stoppedMs = stopped.toLong(),
            hardBrakes = brakes,
            lat = lat.toDoubleArray(),
            lon = lon.toDoubleArray(),
            parkedMs = away,
        )
    }
}
