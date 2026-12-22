package com.canis.hejje.domain.roads

import com.canis.hejje.domain.Geo
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.sqrt

/** One position to match: [t] seconds, [v] m/s, [acc] how exact the GPS said it was, metres (NaN: not known). */
class MatchPoint(val lat: Double, val lon: Double, val t: Double, val v: Float, val acc: Float = Float.NaN)

/**
 * The drive drawn along the roads. Per vertex: position, time, speed, and whether the line that
 * ends at it runs on a road ([onRoad]); off-road parts keep the GPS positions.
 */
class Matched(
    val lat: DoubleArray,
    val lon: DoubleArray,
    val t: DoubleArray,
    val v: FloatArray,
    val onRoad: BooleanArray,
    /** For each input point, the matched road piece, or -1 when off-road. */
    val pieceOf: IntArray,
    /** For each vertex, the input point it stands for, or -1 for a vertex of the road's own shape. */
    val src: IntArray,
) {
    val size: Int get() = lat.size

    /** Metres of line, all of it and the part on roads. */
    fun lengths(): Pair<Double, Double> {
        var all = 0.0
        var road = 0.0
        for (i in 1 until size) {
            val d = Geo.distance(lat[i - 1], lon[i - 1], lat[i], lon[i])
            all += d
            if (onRoad[i]) road += d
        }
        return all to road
    }
}

/**
 * Map matching: finds the most likely sequence of roads for a drive (a hidden Markov model,
 * solved with Viterbi). Each point may sit on one of the nearby roads or "off-road"; a road is
 * likely when it is close, runs the same way as the drive and the distance along it between
 * points agrees with the distance driven. From one road to another it only goes where they connect
 * ([RoadNet.ways]), and is drawn round that corner. Weak GPS (under a flyover or a metro line) may
 * be farther from the road being driven; good GPS away from every road (a car park, a campus, a
 * track not on the map) keeps its real path.
 */
object RoadMatcher {
    /** GPS spread around the road's centre line with a good fix, and at most with a weak one, metres. */
    private const val SIGMA = 7.0
    private const val SIGMA_WEAK = 16.0
    /** How far a road may be and still be matched, metres (with a good fix; farther with a weak one). */
    const val RADIUS = 25.0
    /** Tolerance for "distance along the road vs distance driven", metres. */
    private const val BETA = 6.0
    /** Another kind of road (a ramp, a bridge) is a little less likely than staying on this one. */
    private const val SWITCH = 0.5
    /** With vague GPS: a right-angle turn, and moving against the way the drive is heading. */
    private const val TURN = 1.0
    private const val BACKWARDS = 3.0
    /** Driving against a one-way road. */
    private const val WRONG_WAY = 6.0
    /** Leaving the roads or coming back to them: believed of a good fix, hardly of a vague one, which would hop between streets that do not meet. */
    private const val OFF_SWITCH = 2.5
    private const val OFF_SWITCH_UNKNOWN = 6.0
    private const val OFF_SWITCH_WEAK = 9.0
    private const val MAX_CANDIDATES = 6
    /** A road part shorter than this between off-road parts is noise. */
    private const val MIN_ROAD_RUN = 30.0
    /** Off-road parts shorter than this between roads are wobble: drawn along the roads. */
    const val MIN_OFF_RUN = 50.0
    /** A fix this inexact or worse is weak: away from the road, it is the GPS that is wrong, metres. */
    const val WEAK_ACC = 25f
    /** A fix this exact is believed, even over a tunnel, metres. */
    const val GOOD_ACC = 12f
    /** Drift beside a road: at most this long and this far from it, metres, when the GPS did not say how exact it was. */
    private const val MAX_DRIFT_RUN = 600.0
    private const val MAX_DRIFT = 45.0
    /** How long weak GPS may wander off the road being driven, metres. */
    const val MAX_WEAK_RUN = 300.0
    private const val GAP_S = 20.0
    private const val BACKSTEP = 12.0
    /** Two stretches of line this close are the same road, there and back, metres. */
    private const val SAME_LINE = 0.1
    private const val GAP_M = 150.0
    /** Without GPS (a tunnel) the way between is taken from the roads when at most this long, metres. */
    private const val MAX_GAP_WAY = 3_000.0

    private val OFF_COST = 0.5 * (RADIUS / SIGMA) * (RADIUS / SIGMA)

    private fun sigma(p: MatchPoint) = if (p.acc.isNaN()) SIGMA else (p.acc * 0.7).coerceIn(SIGMA, SIGMA_WEAK)

    private fun offSwitch(p: MatchPoint) = when {
        p.acc.isNaN() -> OFF_SWITCH_UNKNOWN
        p.acc <= GOOD_ACC -> OFF_SWITCH
        else -> OFF_SWITCH_WEAK
    }

    /** How far over the roads two points may be apart that are [driven] metres apart by GPS. */
    private fun reach(driven: Double, a: RoadNet.Hit, b: Double) = 1.5 * driven + 40 + a.d + b

    /** [startKind]: the first point is known to be on this kind of road (from matching the part before). */
    fun match(points: List<MatchPoint>, net: RoadNet, startKind: String? = null): Matched {
        val n = points.size
        val px = DoubleArray(n) { net.x(points[it].lon) }
        val py = DoubleArray(n) { net.y(points[it].lat) }
        val heading = DoubleArray(n) { Double.NaN }
        for (i in 0 until n) {
            if (points[i].v < 2.5f) continue
            val a = maxOf(0, i - 1); val b = min(n - 1, i + 1)
            val dx = px[b] - px[a]; val dy = py[b] - py[a]
            if (dx * dx + dy * dy >= 25.0) heading[i] = (Math.toDegrees(atan2(dx, dy)) + 360) % 360
        }
        val gc = DoubleArray(n) { if (it == 0) 0.0 else hyp(px[it] - px[it - 1], py[it] - py[it - 1]) }
        val state = arrayOfNulls<RoadNet.Hit>(n)
        val sigma = DoubleArray(n) { sigma(points[it]) }
        val off = DoubleArray(n) { offSwitch(points[it]) }
        // Independent chunks at GPS gaps (a tunnel): nothing is known about the road between.
        var start = 0
        for (i in 1..n) {
            val gap = i == n || (points[i].t - points[i - 1].t > GAP_S && gc[i] > GAP_M) || gc[i] > 4 * GAP_M
            if (!gap) continue
            viterbi(start, i, px, py, heading, gc, sigma, off, net, state, if (start == 0) startKind else null)
            start = i
        }
        val keep = clean(state, gc, points, net)
        return build(points, px, py, gc, state, keep, net)
    }

    private fun viterbi(from: Int, to: Int, px: DoubleArray, py: DoubleArray, heading: DoubleArray, gc: DoubleArray, sigma: DoubleArray, off: DoubleArray, net: RoadNet, out: Array<RoadNet.Hit?>, startKind: String?) {
        val m = to - from
        if (m <= 0) return
        val cands = Array(m) { k -> net.near(px[from + k], py[from + k], RADIUS * sigma[from + k] / SIGMA).take(MAX_CANDIDATES) }
        // State s of step k: 0..cands[k].size-1 a road, cands[k].size: off-road.
        val cost = Array(m) { DoubleArray(cands[it].size + 1) }
        val back = Array(m) { IntArray(cands[it].size + 1) }
        for (k in 0 until m) {
            val i = from + k
            val c = cands[k]
            val prev = if (k > 0) cands[k - 1] else emptyList()
            val reach = c.maxOfOrNull { it.d } ?: 0.0
            val ways = prev.map { a -> net.ways(a, c, reach(gc[i], a, reach)) }
            for (s in 0..c.size) {
                var emit = if (s == c.size) OFF_COST else emission(c[s], heading[i], sigma[i])
                if (k == 0) {
                    if (startKind != null && (s == c.size || c[s].piece.kind != startKind || c[s].d > 2)) emit += 20.0
                    cost[k][s] = emit
                    continue
                }
                var best = Double.MAX_VALUE
                var arg = 0
                for (q in 0..prev.size) {
                    val tr = when {
                        q == prev.size && s == c.size -> 0.0
                        q == prev.size || s == c.size -> off[i]
                        else -> transition(prev[q], c[s], ways[q][s] ?: continue, gc[i], heading[i], off[i] > OFF_SWITCH, net)
                    }
                    val v = cost[k - 1][q] + tr
                    if (v < best) { best = v; arg = q }
                }
                cost[k][s] = best + emit
                back[k][s] = arg
            }
        }
        var s = cost[m - 1].indices.minByOrNull { cost[m - 1][it] } ?: return
        for (k in m - 1 downTo 0) {
            out[from + k] = cands[k].getOrNull(s)
            if (k > 0) s = back[k][s]
        }
    }

    private fun emission(h: RoadNet.Hit, heading: Double, sigma: Double): Double {
        var c = 0.5 * (h.d / sigma) * (h.d / sigma)
        if (!heading.isNaN()) {
            val diff = abs(((heading - h.bearing) % 360 + 540) % 360 - 180) // 0..180, 0 = along the line
            val ow = h.piece.oneway
            val d = when (ow) {
                0 -> min(diff, 180 - diff)
                1 -> diff
                else -> 180 - diff
            }
            // Weak GPS wanders: its direction says less too.
            val trust = SIGMA / sigma
            c += trust * min(6.0, 0.5 * (d / 30.0) * (d / 30.0))
            if (ow != 0 && d > 110) c += trust * 4.0 // against a one-way road: most likely the other carriageway
        }
        return c
    }

    private fun transition(a: RoadNet.Hit, b: RoadNet.Hit, way: RoadNet.Way, driven: Double, heading: Double, vague: Boolean, net: RoadNet): Double {
        var c = abs(way.length - driven) / BETA + (if (way.against > 3) WRONG_WAY else 0.0) + if (a.piece.kind == b.piece.kind) 0.0 else SWITCH
        if (!vague || way.length < 1) return c
        // Vague GPS wanders over side streets and back along the road: each turn, and going against
        // the way the drive is heading, needs more than one stray position to be believed.
        var last = Double.NaN
        for (leg in way.legs) {
            val l = abs(leg.to - leg.from)
            if (l < 1) continue
            val step = min(l, 5.0) * if (leg.to > leg.from) 1 else -1
            val into = bearing(net, leg.piece, leg.from, leg.from + step)
            if (!last.isNaN()) c += TURN * turned(last, into) / 90
            last = bearing(net, leg.piece, leg.to - step, leg.to)
        }
        if (!heading.isNaN() && !last.isNaN() && turned(last, heading) > 120) c += BACKWARDS
        return c
    }

    private fun bearing(net: RoadNet, p: RoadNet.Piece, from: Double, to: Double): Double {
        val a = net.pointAt(p, from); val b = net.pointAt(p, to)
        return Math.toDegrees(atan2(b.first - a.first, b.second - a.second))
    }

    /** Degrees between two directions, 0..180. */
    private fun turned(a: Double, b: Double) = abs(((b - a) % 360 + 540) % 360 - 180)

    /** 0: off-road (keep GPS), 1: on a road, 2: wobble between roads (drop, draw along the roads). */
    private fun clean(state: Array<RoadNet.Hit?>, gc: DoubleArray, points: List<MatchPoint>, net: RoadNet): IntArray {
        val n = state.size
        val keep = IntArray(n) { if (state[it] != null) 1 else 0 }
        fun runs(value: Int): List<IntRange> {
            val out = ArrayList<IntRange>()
            var i = 0
            while (i < n) {
                if (keep[i] != value) { i++; continue }
                var j = i
                while (j + 1 < n && keep[j + 1] == value) j++
                out += i..j
                i = j + 1
            }
            return out
        }
        fun length(r: IntRange): Double {
            var d = 0.0
            for (k in r.first + 1..r.last) d += gc[k]
            return d
        }
        // Short bits of road between off-road parts: noise.
        for (r in runs(1)) {
            val inside = r.first > 0 && r.last < n - 1
            if (inside && length(r) < MIN_ROAD_RUN) for (k in r) keep[k] = 0
        }
        // Short off-road parts between roads: wobble.
        for (r in runs(0)) {
            if (r.first == 0 || r.last == n - 1) continue
            val span = Geo.distance(points[r.first - 1].lat, points[r.first - 1].lon, points[r.last + 1].lat, points[r.last + 1].lon)
            val along = length(r.first - 1..r.last + 1)
            val short = span < MIN_OFF_RUN && along < MIN_OFF_RUN * 1.5
            // Only when the roads connect there; else the real path is drawn, not a straight cut.
            val a = state[r.first - 1] ?: continue; val b = state[r.last + 1] ?: continue
            if (short) {
                if (net.ways(a, listOf(b), reach(along, a, b.d))[0] != null) for (k in r) keep[k] = 2
                continue
            }
            // Longer: only where the GPS cannot be believed, because it says so or the way between is a tunnel.
            val weak = along < MAX_WEAK_RUN && r.all { points[it].acc >= WEAK_ACC }
            if (!weak && r.any { points[it].acc <= GOOD_ACC }) continue
            val way = net.ways(a, listOf(b), min(MAX_GAP_WAY, span * 1.4 + 50))[0] ?: continue
            if (weak || drifted(r, along, a, b, points, net)) { for (k in r) keep[k] = 2; continue }
            val under = way.legs.sumOf { if (it.piece.tunnel) abs(it.to - it.from) else 0.0 }
            if (under >= way.length * 0.4) for (k in r) keep[k] = 2
        }
        for (k in 0 until n) if (keep[k] != 1) state[k] = null
        return keep
    }

    /**
     * Whether the off-road part [r] is only GPS drift: the roads go the same way, about as far, and
     * stay near it all along. A real path away from the roads is longer, shorter or farther off.
     */
    private fun drifted(r: IntRange, along: Double, a: RoadNet.Hit, b: RoadNet.Hit, points: List<MatchPoint>, net: RoadNet): Boolean {
        if (along > MAX_DRIFT_RUN || r.count { points[it].acc <= GOOD_ACC } * 4 > r.count()) return false
        val way = net.ways(a, listOf(b), along * 1.4 + 30)[0] ?: return false
        if (way.length < along * 0.6) return false
        val line = way.legs.flatMap { listOf(net.pointAt(it.piece, it.from)) + net.shape(it.piece, it.from, it.to) + net.pointAt(it.piece, it.to) }
        return r.all { i ->
            val x = net.x(points[i].lon); val y = net.y(points[i].lat)
            val allowed = if (points[i].acc.isNaN()) MAX_DRIFT else (10 + 1.8 * points[i].acc).coerceAtMost(MAX_DRIFT + 15)
            (1 until line.size).any { com.canis.hejje.domain.Simplifier.segmentDistance(x, y, line[it - 1].first, line[it - 1].second, line[it].first, line[it].second) <= allowed }
        }
    }

    /** How far the line may run on and come back again before that is taken for real, metres. */
    private fun spur(p: MatchPoint) = when {
        p.acc.isNaN() -> 35.0
        else -> (8 + p.acc * 1.5).coerceIn(BACKSTEP, 50.0)
    }

    private fun build(points: List<MatchPoint>, px: DoubleArray, py: DoubleArray, gc: DoubleArray, state: Array<RoadNet.Hit?>, keep: IntArray, net: RoadNet): Matched {
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>(); val t = ArrayList<Double>()
        val v = ArrayList<Float>(); val road = ArrayList<Boolean>(); val src = ArrayList<Int>()
        val spur = ArrayList<Double>(); var spurNow = BACKSTEP
        fun add(x: Double, y: Double, time: Double, speed: Float, onRoad: Boolean, from: Int = -1) {
            lat += net.lat(y); lon += net.lon(x); t += time; v += speed; road += onRoad; src += from; spur += spurNow
        }
        var prev = -1 // last input point drawn
        var since = 0.0 // metres by GPS since then
        for (i in points.indices) {
            if (prev >= 0) since += gc[i]
            if (keep[i] == 2) continue
            var h = state[i]
            val p = points[i]
            spurNow = spur(p)
            if (prev < 0) {
                if (h != null) add(h.px, h.py, p.t, p.v, false, i) else add(px[i], py[i], p.t, p.v, false, i)
                prev = i
                continue
            }
            val a = state[prev]
            val gap = (prev + 1..i).any { gc[it] > 4 * GAP_M } || (p.t - points[prev].t > GAP_S && gc[i] > GAP_M)
            var way: RoadNet.Way? = null
            if (h != null && a != null) {
                val limit = if (gap || i - prev > 1) maxOf(min(MAX_GAP_WAY, hyp(h.px - a.px, h.py - a.py) * 1.4 + 50), if (gap) 0.0 else min(MAX_GAP_WAY, reach(since, a, h.d) + BACKSTEP)) else reach(since, a, h.d) + BACKSTEP
                way = net.ways(a, listOf(h), limit)[0]
                // A few metres backwards is GPS jitter at a stop, not a U-turn.
                if (way != null && !gap && way.length < BACKSTEP && backwards(net, lat, lon, way)) {
                    h = a
                    state[i] = a
                    way = null
                    add(a.px, a.py, p.t, p.v, true, i)
                    prev = i
                    since = 0.0
                    continue
                }
            }
            if (way != null) {
                // Follow the roads' own shape between the two points, round every corner on the way.
                var done = 0.0
                val total = way.length.coerceAtLeast(0.01)
                for ((k, leg) in way.legs.withIndex()) {
                    var at = net.pointAt(leg.piece, leg.from)
                    val stops = net.shape(leg.piece, leg.from, leg.to) + if (k < way.legs.size - 1) listOf(net.pointAt(leg.piece, leg.to)) else emptyList()
                    for (q in stops) {
                        done += hyp(q.first - at.first, q.second - at.second); at = q
                        val f = (done / total).coerceAtMost(1.0)
                        add(q.first, q.second, points[prev].t + f * (p.t - points[prev].t), points[prev].v + (p.v - points[prev].v) * f.toFloat(), true)
                    }
                }
            }
            if (h != null) add(h.px, h.py, p.t, p.v, way != null, i) else add(px[i], py[i], p.t, p.v, false, i)
            prev = i
            since = 0.0
        }
        val keepAt = withoutSpurs(DoubleArray(lat.size) { net.x(lon[it]) }, DoubleArray(lat.size) { net.y(lat[it]) }, road, spur)
        fun <T> ArrayList<T>.only() = keepAt.map { this[it] }
        val pieceOf = IntArray(points.size) { state[it]?.piece?.id ?: -1 }
        return Matched(
            lat.only().toDoubleArray(), lon.only().toDoubleArray(), t.only().toDoubleArray(), v.only().toFloatArray(),
            road.only().toBooleanArray(), pieceOf, src.only().toIntArray(),
        )
    }

    /** Whether [way] sets off back the way the line came. */
    private fun backwards(net: RoadNet, lat: List<Double>, lon: List<Double>, way: RoadNet.Way): Boolean {
        val ex = net.x(lon.last()); val ey = net.y(lat.last())
        val k = (lat.size - 2 downTo 0).firstOrNull { hyp(net.x(lon[it]) - ex, net.y(lat[it]) - ey) > 0.5 } ?: return false
        val (tx, ty) = net.pointAt(way.legs.last().piece, way.legs.last().to)
        val dx = tx - ex; val dy = ty - ey
        val cx = ex - net.x(lon[k]); val cy = ey - net.y(lat[k])
        return dx * cx + dy * cy < -0.7 * hyp(dx, dy) * hyp(cx, cy)
    }

    /**
     * The vertices to keep: a point put past a turning makes the line overshoot the corner and come
     * back, and GPS drift makes it go back and forth. Such a spur shorter than [spur] goes; a real
     * U-turn is longer. At the line's own ends only a spur shorter than [BACKSTEP] goes.
     */
    private fun withoutSpurs(x: DoubleArray, y: DoubleArray, road: List<Boolean>, spur: List<Double>): List<Int> {
        val out = x.indices.toMutableList()
        fun len(a: Int, b: Int) = hyp(x[out[a]] - x[out[b]], y[out[a]] - y[out[b]])
        /** The point [d] metres from vertex [i] along the line, and the vertex before it; null past its end. */
        fun walk(i: Int, step: Int, d: Double): Triple<Double, Double, Int>? {
            var k = i; var left = d
            while (k + step in out.indices) {
                if (!road[out[maxOf(k, k + step)]]) return null
                val l = len(k, k + step)
                if (l >= left && l > 0) {
                    val f = left / l
                    return Triple(x[out[k]] + f * (x[out[k + step]] - x[out[k]]), y[out[k]] + f * (y[out[k + step]] - y[out[k]]), k)
                }
                left -= l; k += step
            }
            return null
        }
        fun apart(i: Int, d: Double): Double? {
            val a = walk(i, -1, d) ?: return null; val b = walk(i, 1, d) ?: return null
            return hyp(a.first - b.first, a.second - b.second)
        }
        /** How far it is from vertex [i] to the line's own end, when that is nearer than [BACKSTEP]. */
        fun toEnd(i: Int, step: Int): Double? {
            var k = i; var d = 0.0
            while (k + step in out.indices) { d += len(k, k + step); k += step; if (d > BACKSTEP) return null }
            return d
        }
        var i = 1
        while (i < out.size - 1) {
            if ((apart(i, 1.0) ?: 9.0) > SAME_LINE) { i++; continue }
            // It comes back on itself: up to where do the two sides run together?
            val limit = spur[out[i]]
            var d = 1.0
            while (d < limit + 3 && (apart(i, d + 0.5) ?: 9.0) < SAME_LINE) d += 0.5
            val end = listOfNotNull(toEnd(i, -1), toEnd(i, 1)).minOrNull()
            val atEnd = end != null && d + 1 >= end
            // It must have left again by then (or be the line's end), else it is a real U-turn.
            if (!atEnd && (d >= limit || (apart(i, d + 3) ?: 0.0) < 0.5)) { i++; continue }
            // Cut just before the two sides part, so the corner itself stays.
            val from = walk(i, -1, d - 0.5)!!.third; val to = walk(i, 1, d - 0.5)!!.third
            for (k in to downTo from) if (k != 0 && k != out.size - 1) out.removeAt(k)
            i = maxOf(1, from - 1)
        }
        return out
    }

    private fun hyp(a: Double, b: Double) = sqrt(a * a + b * b)
}
