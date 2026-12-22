package com.canis.hejje.domain

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Every road the drives took, each drawn once however often it was driven, and how often that was. Two
 * drives are on the same road where their lines run within about 30 to 60 m of each other.
 */
object DrivenRoads {
    /** One drive's lines, as the map may show them. */
    class Drive(val id: Long, val lines: List<Line>)

    class Line(val lat: DoubleArray, val lon: DoubleArray)

    /** A piece of road and how often it was driven: 0 once, 1 a few times ([FEW] or more), 2 often ([OFTEN] or more). */
    class Road(val lat: DoubleArray, val lon: DoubleArray, val level: Int, val meters: Double)

    class Roads(val roads: List<Road>, val drives: Int) {
        val meters: Double = roads.sumOf { it.meters }
        fun meters(level: Int) = roads.filter { it.level == level }.sumOf { it.meters }
    }

    /** A road touched on the map: the place on it, and the drives that passed there. */
    class Spot(val lat: Double, val lon: Double, val drives: List<Long>)

    const val FEW = 2
    const val OFTEN = 5

    fun level(drives: Int) = if (drives >= OFTEN) 2 else if (drives >= FEW) 1 else 0

    /** The points of a line no more than [STEP_M] apart; [own] are its own, the others lie between them. */
    private class Samples(val lat: DoubleArray, val lon: DoubleArray, val at: DoubleArray, val own: BooleanArray)

    private fun samples(l: Line, from: Double): Samples {
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>(); val at = ArrayList<Double>(); val own = ArrayList<Boolean>()
        var s = from
        for (i in l.lat.indices) {
            if (i > 0) {
                val d = Geo.distance(l.lat[i - 1], l.lon[i - 1], l.lat[i], l.lon[i])
                val n = (d / STEP_M).toInt()
                for (k in 1..n) {
                    val f = k / (n + 1.0)
                    lat += l.lat[i - 1] + (l.lat[i] - l.lat[i - 1]) * f; lon += l.lon[i - 1] + (l.lon[i] - l.lon[i - 1]) * f; at += s + d * f; own += false
                }
                s += d
            }
            lat += l.lat[i]; lon += l.lon[i]; at += s; own += true
        }
        return Samples(lat.toDoubleArray(), lon.toDoubleArray(), at.toDoubleArray(), own.toBooleanArray())
    }

    /** The roads of [drives], the first one's line standing for a road where several took it. [check] may stop the work by throwing. */
    fun of(drives: List<Drive>, check: () -> Unit = {}): Roads {
        val points = drives.sumOf { d -> d.lines.sumOf { it.lat.size } }
        if (points == 0) return Roads(emptyList(), 0)
        val mid = drives.sumOf { d -> d.lines.sumOf { l -> l.lat.sum() } } / points
        val kLat = 110_540.0 / CELL_M
        val kLon = 111_320.0 * cos(Math.toRadians(mid)) / CELL_M
        // A cell belongs to the first line through it; each drive that comes by counts there once.
        val cells = HashMap<Long, Cell>()
        class Drawn(val s: Samples, val cell: Array<Cell>, val from: Int, val to: Int)
        val drawn = ArrayList<Drawn>()
        for (d in drives) {
            check()
            var so = 0.0
            for (l in d.lines) {
                if (l.lat.size < 2) continue
                val s = samples(l, so)
                so = s.at.last() + APART_M
                val known = BooleanArray(s.lat.size)
                val cell = Array(s.lat.size) { i ->
                    val x = floor(s.lon[i] * kLon).toLong(); val y = floor(s.lat[i] * kLat).toLong()
                    val here = cells[key(x, y)]
                    // The line itself, a moment ago, is not a road already driven; on the way back it is.
                    fun old(c: Cell?) = c != null && (c.drive != d.id || s.at[i] - c.at > APART_M)
                    var c = here.takeIf(::old)
                    if (c == null) near@ for (dy in -1L..1L) for (dx in -1L..1L) { val o = cells[key(x + dx, y + dy)]; if (old(o)) { c = o; break@near } }
                    c?.also { known[i] = true; if (it.last != d.id) { it.last = d.id; it.drives++ } }
                        ?: here ?: Cell(d.id, s.at[i]).also { cells[key(x, y)] = it }
                }
                // A bend that comes back near itself is no gap in the road, and a wobble beside a road no new one.
                even(known, s.at, true, GAP_M)
                even(known, s.at, false, WHISKER_M)
                var i = 0
                while (i < known.size) {
                    if (known[i]) { i++; continue }
                    var j = i
                    while (j + 1 < known.size && !known[j + 1]) j++
                    // A little further at each end, to meet the road it leaves or joins.
                    drawn += Drawn(s, cell, maxOf(0, i - 2), minOf(known.lastIndex, j + 2))
                    i = j + 1
                }
            }
        }
        val out = ArrayList<Road>()
        for (d in drawn) {
            check()
            val n = d.to - d.from + 1
            if (n < 2) continue
            // The middle of a few neighbours: a road that only crosses this one does not count for it.
            val level = IntArray(n) { i -> (maxOf(0, i - 4)..minOf(n - 1, i + 4)).map { d.cell[d.from + it].drives }.sorted().let { level(it[it.size / 2]) } }
            var a = 0
            while (a < n - 1) {
                var b = a
                while (b + 1 < n && (level[b + 1] == level[a] || short(level, b + 1, d.s.at, d.from))) { level[b + 1] = level[a]; b++ }
                val end = minOf(b + 1, n - 1)
                val keep = (a..end).filter { it == a || it == end || d.s.own[d.from + it] }
                out += Road(
                    DoubleArray(keep.size) { d.s.lat[d.from + keep[it]] }, DoubleArray(keep.size) { d.s.lon[d.from + keep[it]] },
                    level[a], d.s.at[d.from + end] - d.s.at[d.from + a],
                )
                a = end
            }
        }
        return Roads(out.sortedBy { it.level }, drives.count { d -> d.lines.any { it.lat.size > 1 } })
    }

    private class Cell(val drive: Long, val at: Double) { var last = drive; var drives = 1 }

    private fun key(x: Long, y: Long) = x * 4_000_000_007L + y

    /** Turns runs of [value] shorter than [meters] that lie between others into the others; at a line's ends only whiskers go. */
    private fun even(v: BooleanArray, at: DoubleArray, value: Boolean, meters: Double) {
        var i = 0
        while (i < v.size) {
            if (v[i] != value) { i++; continue }
            var j = i
            while (j + 1 < v.size && v[j + 1] == value) j++
            val inside = if (value) i > 0 && j < v.size - 1 else i > 0 || j < v.size - 1
            if (inside && at[j] - at[i] < meters) for (k in i..j) v[k] = !value
            i = j + 1
        }
    }

    /** Whether the run of one level that starts at [i] is too short to be told apart. */
    private fun short(level: IntArray, i: Int, at: DoubleArray, from: Int): Boolean {
        var j = i
        while (j + 1 < level.size && level[j + 1] == level[i]) { j++; if (at[from + j] - at[from + i] >= WHISKER_M) return false }
        return true
    }

    /** The road nearest to a touch, within [reachM] of it, and who drove there, in the order of [drives]. */
    fun touch(lat: Double, lon: Double, reachM: Double, roads: Roads, drives: List<Drive>): Spot? {
        val kx = 111_320.0 * cos(Math.toRadians(lat))
        var best = reachM
        var at: Pair<Double, Double>? = null
        for (r in roads.roads) nearest(r.lat, r.lon, lat, lon, kx, best)?.let { (d, p) -> best = d; at = p }
        val (la, lo) = at ?: return null
        return Spot(la, lo, drives.filter { d -> d.lines.any { nearest(it.lat, it.lon, la, lo, kx, SAME_M) != null } }.map { it.id })
    }

    /** How far the line passes from a place, m, and where; null when not within [within]. */
    private fun nearest(lats: DoubleArray, lons: DoubleArray, lat: Double, lon: Double, kx: Double, within: Double): Pair<Double, Pair<Double, Double>>? {
        var best = within
        var at: Pair<Double, Double>? = null
        for (i in 1 until lats.size) {
            val ay = (lats[i - 1] - lat) * 110_540; val by = (lats[i] - lat) * 110_540
            if ((ay > best && by > best) || (ay < -best && by < -best)) continue
            val ax = (lons[i - 1] - lon) * kx; val bx = (lons[i] - lon) * kx
            val dx = bx - ax; val dy = by - ay
            val f = if (dx == 0.0 && dy == 0.0) 0.0 else (-(ax * dx + ay * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            val d = hypot(ax + dx * f, ay + dy * f)
            if (d <= best) { best = d; at = lats[i - 1] + (lats[i] - lats[i - 1]) * f to lons[i - 1] + (lons[i] - lons[i - 1]) * f }
        }
        return at?.let { best to it }
    }

    private const val CELL_M = 30.0
    private const val STEP_M = 25.0
    /** A line that comes back to itself after this far is on a road already driven. */
    private const val APART_M = 200.0
    private const val GAP_M = 220.0
    private const val WHISKER_M = 120.0
    private const val SAME_M = 45.0
}
