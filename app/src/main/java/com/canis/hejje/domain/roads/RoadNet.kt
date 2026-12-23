package com.canis.hejje.domain.roads

import com.canis.hejje.domain.Geo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/** A z14 map tile. */
data class TileKey(val x: Int, val y: Int) {
    companion object {
        const val Z = 14
        private const val N = 1 shl Z

        fun of(lat: Double, lon: Double): TileKey {
            val x = floor((lon + 180.0) / 360.0 * N).toInt().coerceIn(0, N - 1)
            val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            val y = floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * N).toInt().coerceIn(0, N - 1)
            return TileKey(x, y)
        }

        fun lon(x: Double): Double = x / N * 360.0 - 180.0
        fun lat(y: Double): Double = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / N))))
    }
}

/**
 * The roads around a drive, from map tiles, in a flat local frame (metres east and north of
 * [lat0], [lon0]) with a grid index for "which roads are near this point".
 */
class RoadNet(val lat0: Double, val lon0: Double, val pieces: List<Piece>, private val names: List<NameLine>) {
    /** One road line from one tile. [kind] says which pieces are the same road (tile borders cut roads into pieces). */
    class Piece(
        val id: Int,
        val kind: String,
        val cls: String,
        /** 1: one way along the line, -1: against it, 0: both ways. */
        val oneway: Int,
        val bridge: Boolean,
        val x: DoubleArray,
        val y: DoubleArray,
        /** Height above others: a flyover 1 or more, the ground 0, an underpass -1 or less. */
        val level: Int = if (bridge) 1 else 0,
    ) {
        /** Metres along the line at each vertex. */
        val s: DoubleArray = DoubleArray(x.size).also { s ->
            for (i in 1 until x.size) s[i] = s[i - 1] + hypot(x[i] - x[i - 1], y[i] - y[i - 1])
        }
        val length: Double get() = s.last()
        /** Under the ground: GPS means nothing there. */
        val tunnel: Boolean get() = level < 0 || "|tunnel|" in kind
    }

    class NameLine(val name: String, val cls: String, val x: DoubleArray, val y: DoubleArray)

    /** A point on a road: [piece], [seg] (vertex index of the segment), [along] metres along the piece, [d] metres away. */
    class Hit(val piece: Piece, val seg: Int, val along: Double, val px: Double, val py: Double, val d: Double, val bearing: Double)

    private val kx = 111_320.0 * cos(Math.toRadians(lat0))
    private val ky = 110_540.0

    fun x(lon: Double) = (lon - lon0) * kx
    fun y(lat: Double) = (lat - lat0) * ky
    fun lon(x: Double) = lon0 + x / kx
    fun lat(y: Double) = lat0 + y / ky

    private val cells = HashMap<Long, MutableList<Long>>()
    private val nameCells = HashMap<Long, MutableList<Long>>()

    init {
        for (p in pieces) for (i in 0 until p.x.size - 1) addSegment(cells, p.id, i, p.x[i], p.y[i], p.x[i + 1], p.y[i + 1])
        names.forEachIndexed { n, l -> for (i in 0 until l.x.size - 1) addSegment(nameCells, n, i, l.x[i], l.y[i], l.x[i + 1], l.y[i + 1]) }
    }

    private fun cell(cx: Int, cy: Int) = (cx.toLong() shl 32) xor (cy.toLong() and 0xFFFFFFFFL)

    private fun addSegment(into: HashMap<Long, MutableList<Long>>, owner: Int, i: Int, ax: Double, ay: Double, bx: Double, by: Double) {
        val x0 = floor(minOf(ax, bx) / CELL).toInt(); val x1 = floor(maxOf(ax, bx) / CELL).toInt()
        val y0 = floor(minOf(ay, by) / CELL).toInt(); val y1 = floor(maxOf(ay, by) / CELL).toInt()
        if ((x1 - x0 + 1).toLong() * (y1 - y0 + 1) > 400) return // absurdly long segment: skip
        val ref = (owner.toLong() shl 32) or i.toLong()
        for (cx in x0..x1) for (cy in y0..y1) into.getOrPut(cell(cx, cy)) { ArrayList(4) } += ref
    }

    /** The nearest point of every road piece within [radius] metres, nearest first. */
    fun near(px: Double, py: Double, radius: Double): List<Hit> {
        val best = HashMap<Int, Hit>()
        val r = (radius / CELL).toInt() + 1
        val cx = floor(px / CELL).toInt(); val cy = floor(py / CELL).toInt()
        for (gx in cx - r..cx + r) for (gy in cy - r..cy + r) {
            val list = cells[cell(gx, gy)] ?: continue
            for (ref in list) {
                val p = pieces[(ref ushr 32).toInt()]
                val i = (ref and 0xFFFFFFFFL).toInt()
                val h = project(p, i, px, py)
                if (h.d <= radius && (best[p.id]?.d ?: Double.MAX_VALUE) > h.d) best[p.id] = h
            }
        }
        return best.values.sortedBy { it.d }
    }

    private fun project(p: Piece, i: Int, px: Double, py: Double): Hit {
        val ax = p.x[i]; val ay = p.y[i]; val bx = p.x[i + 1]; val by = p.y[i + 1]
        val dx = bx - ax; val dy = by - ay
        val l2 = dx * dx + dy * dy
        val f = if (l2 <= 0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0.0, 1.0)
        val qx = ax + f * dx; val qy = ay + f * dy
        val bearing = (Math.toDegrees(atan2(dx, dy)) + 360) % 360
        return Hit(p, i, p.s[i] + f * (p.s[i + 1] - p.s[i]), qx, qy, hypot(px - qx, py - qy), bearing)
    }

    /** The point [along] metres along [p]. */
    fun pointAt(p: Piece, along: Double): Pair<Double, Double> {
        val a = along.coerceIn(0.0, p.length)
        var i = p.s.binarySearch(a).let { if (it >= 0) it else -it - 2 }.coerceIn(0, p.x.size - 2)
        while (i < p.x.size - 2 && p.s[i + 1] < a) i++
        val span = p.s[i + 1] - p.s[i]
        val f = if (span <= 0) 0.0 else (a - p.s[i]) / span
        return (p.x[i] + f * (p.x[i + 1] - p.x[i])) to (p.y[i] + f * (p.y[i + 1] - p.y[i]))
    }

    /** Where a road meets another: [along] metres on it is [otherAlong] metres on [other]. */
    class Link(val along: Double, val other: Piece, val otherAlong: Double)

    /** Part of a way over the roads: along [piece] from metre [from] to metre [to]. */
    class Leg(val piece: Piece, val from: Double, val to: Double)

    /** A way over connected roads: its [length], and the metres of it [against] one-way roads. */
    class Way(val legs: List<Leg>, val length: Double, val against: Double)

    private val linksOf = HashMap<Int, List<Link>>()

    /**
     * The places where [p] connects to other roads. Two roads connect where their ends meet (a
     * flyover starts at the end of its ramp), and where they touch or cross on the same level. A
     * road above or below another only passes it.
     */
    @Synchronized
    fun links(p: Piece): List<Link> = linksOf.getOrPut(p.id) {
        val out = ArrayList<Link>()
        fun link(a: Double, q: Piece, b: Double) {
            if (out.none { it.other.id == q.id && abs(it.along - a) < SAME && abs(it.otherAlong - b) < SAME }) out += Link(a, q, b)
        }
        val n = p.x.size
        // A ring in one piece: its end is its start.
        if (n > 3 && hypot(p.x[0] - p.x[n - 1], p.y[0] - p.y[n - 1]) < TOUCH) { link(0.0, p, p.length); link(p.length, p, 0.0) }
        val seen = HashSet<Long>()
        for (i in 0 until n - 1) {
            val x0 = floor((minOf(p.x[i], p.x[i + 1]) - TOUCH) / CELL).toInt(); val x1 = floor((maxOf(p.x[i], p.x[i + 1]) + TOUCH) / CELL).toInt()
            val y0 = floor((minOf(p.y[i], p.y[i + 1]) - TOUCH) / CELL).toInt(); val y1 = floor((maxOf(p.y[i], p.y[i + 1]) + TOUCH) / CELL).toInt()
            if ((x1 - x0 + 1).toLong() * (y1 - y0 + 1) > 400) continue
            seen.clear()
            for (cx in x0..x1) for (cy in y0..y1) for (ref in cells[cell(cx, cy)] ?: continue) {
                if (!seen.add(ref)) continue
                val q = pieces[(ref ushr 32).toInt()]
                if (q.id == p.id) continue
                val j = (ref and 0xFFFFFFFFL).toInt()
                val flat = q.level == p.level
                // My ends on the other road.
                for (e in intArrayOf(i, i + 1)) {
                    if (e != 0 && e != n - 1) continue
                    val h = project(q, j, p.x[e], p.y[e])
                    if (h.d < TOUCH && (flat || h.along < TOUCH || h.along > q.length - TOUCH)) link(p.s[e], q, h.along)
                }
                // The other's ends on me.
                for (e in intArrayOf(j, j + 1)) {
                    if (e != 0 && e != q.x.size - 1) continue
                    val h = project(p, i, q.x[e], q.y[e])
                    if (h.d < TOUCH && (flat || h.along < TOUCH || h.along > p.length - TOUCH)) link(h.along, q, q.s[e])
                }
                if (flat) cross(p, i, q, j)?.let { (a, b) -> link(a, q, b) }
            }
        }
        out.sortedBy { it.along }
    }

    /** Where segment [i] of [p] and [j] of [q] cross: metres along each. */
    private fun cross(p: Piece, i: Int, q: Piece, j: Int): Pair<Double, Double>? {
        val rx = p.x[i + 1] - p.x[i]; val ry = p.y[i + 1] - p.y[i]
        val sx = q.x[j + 1] - q.x[j]; val sy = q.y[j + 1] - q.y[j]
        val den = rx * sy - ry * sx
        if (abs(den) < 1e-6) return null
        val dx = q.x[j] - p.x[i]; val dy = q.y[j] - p.y[i]
        val f = (dx * sy - dy * sx) / den
        val g = (dx * ry - dy * rx) / den
        if (f !in 0.0..1.0 || g !in 0.0..1.0) return null
        return p.s[i] + f * (p.s[i + 1] - p.s[i]) to q.s[j] + g * (q.s[j + 1] - q.s[j])
    }

    /**
     * The best way from [from] to each of [to] over connected roads, at most [limit] metres: the
     * shortest, going against a one-way road only when nothing else fits. Null where there is none.
     */
    fun ways(from: Hit, to: List<Hit>, limit: Double): List<Way?> {
        class At(val piece: Piece, val along: Double, val cost: Double, val prev: At?, val left: Double)
        val best = arrayOfNulls<At>(to.size)
        val end = DoubleArray(to.size) { Double.MAX_VALUE }
        val done = HashMap<Long, Double>()
        val queue = java.util.PriorityQueue<At>(compareBy { it.cost })
        queue += At(from.piece, from.along, 0.0, null, 0.0)
        while (true) {
            val at = queue.poll() ?: break
            if (at.cost > limit || end.all { it <= at.cost }) break
            val key = (at.piece.id.toLong() shl 32) or Math.round(at.along)
            if ((done[key] ?: Double.MAX_VALUE) <= at.cost) continue
            done[key] = at.cost
            for (k in to.indices) {
                if (to[k].piece.id != at.piece.id) continue
                val c = at.cost + weight(at.piece, at.along, to[k].along)
                if (c < end[k] && c <= limit) { end[k] = c; best[k] = at }
            }
            for (l in links(at.piece)) {
                val c = at.cost + weight(at.piece, at.along, l.along) + HOP
                if (c <= limit) queue += At(l.other, l.otherAlong, c, at, l.along)
            }
        }
        return to.indices.map { k ->
            var at: At = best[k] ?: return@map null
            val legs = ArrayList<Leg>()
            var stop = to[k].along
            while (true) {
                legs += Leg(at.piece, at.along, stop)
                stop = at.left
                at = at.prev ?: break
            }
            legs.reverse()
            Way(legs, legs.sumOf { abs(it.to - it.from) }, legs.sumOf { if ((it.to - it.from) * it.piece.oneway < 0) abs(it.to - it.from) else 0.0 })
        }
    }

    private fun weight(p: Piece, from: Double, to: Double): Double = abs(to - from) * if ((to - from) * p.oneway < 0) AGAINST else 1.0

    /**
     * The road on from [h] for [metres], up along its line or down: over its end onto the road that
     * goes on straightest. A tunnel does not count towards [metres], so the way always comes out of it.
     */
    fun ahead(h: Hit, up: Boolean, metres: Double): List<Pair<Double, Double>> {
        val out = arrayListOf(h.px to h.py)
        var p = h.piece; var at = h.along; var fwd = up; var left = metres; var under = MAX_TUNNEL
        repeat(60) {
            val go = if (p.tunnel) under else left
            val to = (if (fwd) at + go else at - go).coerceIn(0.0, p.length)
            shape(p, at, to).forEach { out += it }
            out += pointAt(p, to)
            if (p.tunnel) under -= abs(to - at) else left -= abs(to - at)
            if (left < 1.0 || under < 1.0) return out
            val n = p.x.size
            val b = if (fwd) atan2(p.x[n - 1] - p.x[n - 2], p.y[n - 1] - p.y[n - 2]) else atan2(p.x[0] - p.x[1], p.y[0] - p.y[1])
            var next: Triple<Piece, Double, Boolean>? = null
            var bend = Math.toRadians(50.0)
            for (l in links(p)) {
                if (abs(l.along - to) > TOUCH * 2) continue
                for (f in booleanArrayOf(true, false)) {
                    val q = l.other
                    if (q.oneway * (if (f) 1 else -1) < 0) continue
                    val far = (if (f) l.otherAlong + 10 else l.otherAlong - 10).coerceIn(0.0, q.length)
                    if (abs(far - l.otherAlong) < 3) continue
                    val (ax, ay) = pointAt(q, l.otherAlong); val (bx, by) = pointAt(q, far)
                    val turn = abs(((atan2(bx - ax, by - ay) - b) + 3 * PI) % (2 * PI) - PI)
                    if (turn < bend) { bend = turn; next = Triple(q, l.otherAlong, f) }
                }
            }
            val (q, s, f) = next ?: return out
            p = q; at = s; fwd = f
        }
        return out
    }

    /** The corners of [p]'s line strictly between metres [from] and [to], in that order. */
    fun shape(p: Piece, from: Double, to: Double): List<Pair<Double, Double>> {
        val inside = p.s.indices.filter { p.s[it] > minOf(from, to) + 0.01 && p.s[it] < maxOf(from, to) - 0.01 }
        return (if (to >= from) inside else inside.reversed()).map { p.x[it] to p.y[it] }
    }

    /**
     * The name of the road at this point (nearest named line of [cls] within 15 m, else any class); null when unnamed.
     * [keep] stays unless another is clearly nearer: a flyover and the road under it lie on each other.
     */
    fun nameAt(px: Double, py: Double, cls: String?, keep: String? = null): String? {
        var best: String? = null
        var bestD = Double.MAX_VALUE
        val cx = floor(px / CELL).toInt(); val cy = floor(py / CELL).toInt()
        for (gx in cx - 1..cx + 1) for (gy in cy - 1..cy + 1) {
            val list = nameCells[cell(gx, gy)] ?: continue
            for (ref in list) {
                val l = names[(ref ushr 32).toInt()]
                val i = (ref and 0xFFFFFFFFL).toInt()
                val d = com.canis.hejje.domain.Simplifier.segmentDistance(px, py, l.x[i], l.y[i], l.x[i + 1], l.y[i + 1]) + (if (cls != null && l.cls != cls) 6.0 else 0.0) + (if (keep != null && l.name != keep) KEEP else 0.0)
                if (d < bestD && d < 15.0 + 6.0 + (if (keep != null && l.name != keep) KEEP else 0.0)) { bestD = d; best = l.name }
            }
        }
        return best
    }

    companion object {
        const val CELL = 40.0
        /** Roads this close at an end meet there, metres (tiles are drawn to about 0.6 m). */
        private const val TOUCH = 1.6
        /** Another road must be this much nearer before the name changes, metres. */
        private const val KEEP = 8.0
        /** Two links closer than this are the same one. */
        private const val SAME = 3.0
        /** Changing road counts as this many metres more, going against a one-way road this many times its length. */
        private const val HOP = 1.0
        private const val AGAINST = 4.0
        /** The longest tunnel followed without GPS, metres. */
        private const val MAX_TUNNEL = 3_000.0

        /** Road classes a car or motorbike drives on (OpenMapTiles "transportation" classes). */
        private val ROADS = setOf("motorway", "trunk", "primary", "secondary", "tertiary", "minor", "service", "track", "raceway", "busway")

        /**
         * Builds the road network from decoded tiles. [bicycle] adds paths and cycleways.
         * Every tile keeps a little of its neighbours' roads at the edges; that overlap is harmless.
         */
        fun build(tiles: Map<TileKey, ByteArray>, lat0: Double, lon0: Double, bicycle: Boolean): RoadNet {
            val kx = 111_320.0 * cos(Math.toRadians(lat0))
            val ky = 110_540.0
            val pieces = ArrayList<Piece>()
            val names = ArrayList<NameLine>()
            for ((key, bytes) in tiles) {
                val layers = try { Mvt.decode(bytes, setOf("transportation", "transportation_name")) } catch (_: Exception) { continue }
                for (layer in layers) {
                    val ext = layer.extent.toDouble()
                    for (f in layer.features) {
                        val cls = f.tags["class"] as? String ?: continue
                        val base = cls.removeSuffix("_construction")
                        if (cls.endsWith("_construction")) continue
                        val road = base in ROADS || (bicycle && base == "path")
                        if (!road) continue
                        for (line in f.lines) {
                            val n = line.size / 2
                            if (n < 2) continue
                            val xs = DoubleArray(n) { (TileKey.lon(key.x + line[2 * it] / ext) - lon0) * kx }
                            val ys = DoubleArray(n) { (TileKey.lat(key.y + line[2 * it + 1] / ext) - lat0) * ky }
                            if (layer.name == "transportation") {
                                val oneway = (f.tags["oneway"] as? Long)?.toInt()?.coerceIn(-1, 1) ?: 0
                                val bridge = f.tags["brunnel"] == "bridge"
                                val kind = "$base|${f.tags["subclass"] ?: ""}|${f.tags["brunnel"] ?: ""}|$oneway|${f.tags["ramp"] ?: ""}|${f.tags["layer"] ?: ""}"
                                val level = (f.tags["layer"] as? Long)?.toInt() ?: when (f.tags["brunnel"]) { "bridge" -> 1; "tunnel" -> -1; else -> 0 }
                                pieces += Piece(pieces.size, kind, base, oneway, bridge, xs, ys, level)
                            } else {
                                val name = (f.tags["name"] as? String)?.takeIf { it.isNotBlank() }
                                    ?: (f.tags["ref"] as? String)?.takeIf { it.isNotBlank() } ?: continue
                                names += NameLine(name, base, xs, ys)
                            }
                        }
                    }
                }
            }
            return RoadNet(lat0, lon0, pieces, names)
        }

        /** The tiles a drive passes through, with their neighbours when it runs within [margin] metres of an edge. */
        fun tilesFor(lat: DoubleArray, lon: DoubleArray, margin: Double = 60.0): Set<TileKey> {
            val out = LinkedHashSet<TileKey>()
            for (i in lat.indices) {
                val dLat = margin / 110_540.0
                val dLon = margin / (111_320.0 * cos(Math.toRadians(lat[i])))
                for (a in -1..1) for (b in -1..1) out += TileKey.of(lat[i] + a * dLat, lon[i] + b * dLon)
                if (i > 0) { // long straight stretches: also the tiles between points
                    val d = Geo.distance(lat[i - 1], lon[i - 1], lat[i], lon[i])
                    val steps = (d / 500.0).toInt()
                    for (k in 1..steps) {
                        val f = k.toDouble() / (steps + 1)
                        out += TileKey.of(lat[i - 1] + f * (lat[i] - lat[i - 1]), lon[i - 1] + f * (lon[i] - lon[i - 1]))
                    }
                }
            }
            return out
        }
    }
}

private fun hypot(a: Double, b: Double) = sqrt(a * a + b * b)
