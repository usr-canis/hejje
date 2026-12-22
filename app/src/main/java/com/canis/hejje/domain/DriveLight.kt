package com.canis.hejje.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/**
 * The light a drive had: night, dawn, daylight, rain or mist at each place when the car was there,
 * from the time, the sun and (when known) the weather. The trip map is tinted with it. Worked out
 * from the visible route only, so a hidden place leaves no light behind.
 */
object DriveLight {
    /** One point of the drive's visible route. */
    class At(val lat: Double, val lon: Double, val time: Long)

    /** The sky at [time] (epoch ms). [rain] is mm over the hour before; [visKm] how far one could see. */
    class Sky(val time: Long, val cloud: Double, val rain: Double, val visKm: Double)

    class Sample(
        val lat: Double, val lon: Double, val time: Long, val d: Double, val sunEl: Double, val sunAz: Double,
        val cloud: Double, val rain: Double, val visKm: Double,
    ) {
        val dark: Boolean get() = sunEl < DARK_EL
        val raining: Boolean get() = rain >= 0.8
        val misty: Boolean get() = visKm < 1.1
    }

    /**
     * A road used twice, once in the dark and once in daylight: everything before [split] is the
     * first way, everything after it the second.
     * [spots] are places on that road.
     */
    class Ways(val split: Long, val spots: List<Pair<Double, Double>>, val km: Double)

    class Box(val south: Double, val west: Double, val north: Double, val east: Double)

    /** The light as a picture over [box] (rows evenly spaced on the map, north first), and where it is night as closed rings. */
    class Field(val size: Int, val argb: IntArray, val box: Box, val night: List<List<DoubleArray>>) {
        /** For a phone in dark mode: daylight is never brighter than half, the night stays as it is. */
        fun dimmed(): IntArray = IntArray(argb.size) {
            val c = argb[it]
            val a = (c ushr 24) / 255.0
            if (a >= DIM) return@IntArray c
            val more = DIM - a // what is still missing, laid under the light's own colour
            fun part(shift: Int) = (((c shr shift and 255) * a + (DIM_COLOR shr shift and 255) * more) / DIM).toInt() shl shift
            ((DIM * 255).toInt() shl 24) or part(16) or part(8) or part(0)
        }

        /** How dark the map is made at a place, 0 to 1. */
        fun shade(lat: Double, lon: Double): Float {
            val x = ((lon - box.west) / (box.east - box.west) * size).toInt()
            val y = ((merc(box.north) - merc(lat)) / (merc(box.north) - merc(box.south)) * size).toInt()
            return if (x in 0 until size && y in 0 until size) (argb[y * size + x] ushr 24) / 255f else 0f
        }
    }

    enum class Kind { SUNRISE, SUNSET, RAIN, MIST }

    /** Something the sky did on the way. [way] is the half of the trip it belongs to (0 or 1). */
    class Moment(val kind: Kind, val lat: Double, val lon: Double, val from: Long, val to: Long, val way: Int)

    /** Everything the map needs. [fields] holds one picture, or two (first way, second way) when there are [ways]. */
    class Scene(val samples: List<Sample>, val ways: Ways?, val fields: List<Field>, val moments: List<Moment>, val hasSky: Boolean) {
        fun wayOf(time: Long): Int = if (ways != null && time >= ways.split) 1 else 0

        /** The moment nearest to a place on the shown [way], or null when the drive came nowhere near. */
        fun near(lat: Double, lon: Double, way: Int, withinM: Double): Sample? =
            samples.filter { wayOf(it.time) == way }.minByOrNull { Geo.distance(lat, lon, it.lat, it.lon) }
                ?.takeIf { Geo.distance(lat, lon, it.lat, it.lon) <= withinM }
    }

    /** Below this sun height a drive was in the dark. */
    const val DARK_EL = -3.0
    private const val DIM = 0.52
    private const val DIM_COLOR = 0x12161C
    private const val HORIZON = -0.833
    private const val MAX_SAMPLES = 700
    private const val GRID = 320
    private const val MAX_LIGHTS = 160
    private const val LEVELS = 512
    private const val PARKED_STEP_MS = 5 * 60_000L

    /** Shared road shorter than this, or a smaller part of the trip, is not worth a switch. */
    private const val MIN_SHARED_M = 2000.0
    private const val MIN_SHARED_PART = 0.10

    fun scene(pieces: List<List<At>>, sky: List<Sky>? = null): Scene? {
        val s = samples(pieces, sky)
        if (s.size < 2) return null
        val ways = ways(s)
        val box = box(s)
        val fields = if (ways == null) listOf(field(firstPasses(s), box)) else listOf(s.filter { it.time < ways.split }, s.filter { it.time >= ways.split }).map { field(it, box) }
        return Scene(s, ways, fields, moments(s, ways, sky != null), sky != null)
    }

    /** The route at even steps, with the time spent parked filled in, since the light went on changing. */
    fun samples(pieces: List<List<At>>, sky: List<Sky>?): List<Sample> {
        val all = pieces.filter { it.isNotEmpty() }
        val length = all.sumOf { p -> (1 until p.size).sumOf { Geo.distance(p[it - 1].lat, p[it - 1].lon, p[it].lat, p[it].lon) } }
        val step = max(60.0, length / MAX_SAMPLES)
        val out = ArrayList<Sample>()
        var d = 0.0
        fun add(lat: Double, lon: Double, time: Long, at: Double) {
            val (el, az) = Sun.position(lat, lon, time)
            val w = skyAt(sky, time)
            out += Sample(lat, lon, time, at, el, az, w.cloud, w.rain, w.visKm)
        }
        for (p in all) {
            // Parked between two pieces of the same trip.
            out.lastOrNull()?.let { l -> parked(l.lat, l.lon, l.time, p[0]) { t -> add(l.lat, l.lon, t, d) } }
            add(p[0].lat, p[0].lon, p[0].time, d)
            var next = d + step
            for (i in 1 until p.size) {
                val a = p[i - 1]
                val b = p[i]
                val len = Geo.distance(a.lat, a.lon, b.lat, b.lon)
                parked(a.lat, a.lon, a.time, b) { t -> add(a.lat, a.lon, t, d) }
                while (next <= d + len && len > 0) {
                    val f = (next - d) / len
                    add(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f, a.time + ((b.time - a.time) * f).toLong(), next)
                    next += step
                }
                d += len
            }
            p.last().let { if (it.time > out.last().time) add(it.lat, it.lon, it.time, d) }
        }
        return out.sortedBy { it.time }
    }

    private inline fun parked(lat: Double, lon: Double, from: Long, b: At, add: (Long) -> Unit) {
        if (b.time - from <= 2 * PARKED_STEP_MS || Geo.distance(lat, lon, b.lat, b.lon) > 400) return
        // A phone left recording for days adds at most a day's worth of points.
        val step = max(PARKED_STEP_MS, (b.time - from) / 60)
        var t = from + step
        while (t < b.time) { add(t); t += step }
    }

    /** Without weather: a mostly clear, dry sky. */
    private val FAIR = Sky(0, 30.0, 0.0, 20.0)

    private fun skyAt(sky: List<Sky>?, time: Long): Sky {
        if (sky.isNullOrEmpty()) return FAIR
        val after = sky.indexOfFirst { it.time >= time }
        if (after < 0) return sky.last()
        val b = sky[after]
        val a = sky.getOrNull(after - 1) ?: return b
        val f = ((time - a.time).toDouble() / (b.time - a.time)).coerceIn(0.0, 1.0)
        // Rain is the sum of the hour before, so the next full hour holds what fell at this time.
        return Sky(time, a.cloud + (b.cloud - a.cloud) * f, b.rain, a.visKm + (b.visKm - a.visKm) * f)
    }

    /**
     * Whether the same road was driven both in the dark and in daylight, and where the trip then
     * splits in two. The split leaves as much of that road as possible with one pass on each side;
     * where it can, it falls in the longest stop there, otherwise at the farthest point.
     */
    fun ways(s: List<Sample>): Ways? {
        val total = s.last().d
        if (total < MIN_SHARED_M * 2) return null
        val step = total / s.size
        val reach = max(120.0, step * 0.75)
        val grid = Near(s, reach)
        // For each point, the farthest later pass in the other light.
        val from = LongArray(s.size)
        val to = LongArray(s.size)
        val twice = BooleanArray(s.size)
        for (i in s.indices) {
            var j = -1
            grid.each(s[i].lat, s[i].lon) { k ->
                if (k > i && s[k].dark != s[i].dark && abs(s[k].sunEl - s[i].sunEl) >= 8 && s[k].d - s[i].d > reach * 2 && k > j) j = k
            }
            if (j < 0) continue
            twice[i] = true
            from[i] = s[i].time; to[i] = s[j].time
        }
        fun part(i: Int) = if (i == 0) 0.0 else min(s[i].d - s[i - 1].d, step * 2)
        val covered = DoubleArray(s.size) // shared metres with one pass before and one after sample k
        for (i in s.indices) if (twice[i]) {
            val m = part(i)
            for (k in i + 1 until s.size) { if (s[k].time > to[i]) break; covered[k] += m }
        }
        val best = covered.max()
        if (best < MIN_SHARED_M || 2 * best < total * MIN_SHARED_PART) return null
        val good = s.indices.filter { covered[it] >= best * 0.97 }
        // Between two samples far apart in time the car stood still: the middle of the longest such stop.
        var stop: LongRange? = null
        var start = good.first()
        for (k in good) {
            if (k > start && s[k].d - s[start].d > 1.0) start = k
            val r = s[start].time..s[k].time
            if (r.last - r.first > 2 * PARKED_STEP_MS && r.last - r.first > (stop?.let { it.last - it.first } ?: 0)) stop = r
        }
        val split = stop?.let { (it.first + it.last) / 2 } ?: good.maxBy { Geo.distance(s[0].lat, s[0].lon, s[it].lat, s[it].lon) }.let { s[it].time }
        val spots = s.indices.filter { twice[it] && split in (from[it] + 1)..to[it] }.map { s[it].lat to s[it].lon }
        return Ways(split, spots, best / 1000)
    }

    /** Drops later passes over a road already driven, so each place keeps its first light. */
    private fun firstPasses(s: List<Sample>): List<Sample> {
        val reach = max(300.0, s.last().d / s.size * 1.5)
        val grid = Near(s, reach)
        return s.filterIndexed { i, p ->
            var first = true
            grid.each(p.lat, p.lon) { k -> if (p.time - s[k].time > 45 * 60_000L && p.d - s[k].d > reach * 2) first = false }
            first
        }
    }

    /** Finds samples around a place quickly. */
    private class Near(private val s: List<Sample>, private val reach: Double) {
        private val dLat = reach / 110_540.0
        private val dLon = reach / (111_320.0 * cos(Math.toRadians(s[0].lat)).coerceAtLeast(0.05))
        private val cells = s.indices.groupBy { cell(s[it].lat, s[it].lon) }
        private fun cell(lat: Double, lon: Double) = Math.floor(lat / dLat).toInt() to Math.floor(lon / dLon).toInt()
        inline fun each(lat: Double, lon: Double, use: (Int) -> Unit) {
            val (y, x) = cell(lat, lon)
            for (a in y - 1..y + 1) for (b in x - 1..x + 1) for (k in cells[a to b].orEmpty()) if (Geo.distance(lat, lon, s[k].lat, s[k].lon) <= reach) use(k)
        }
    }

    /** Red, green, blue (0 to 255) and strength (0 to 1) of the light for a sun height and sky. */
    fun light(sunEl: Double, cloud: Double, rain: Double, visKm: Double): DoubleArray {
        val k = STOPS.indexOfFirst { sunEl <= it[0] }.coerceAtLeast(1)
        val a = STOPS[k - 1]
        val b = STOPS[k]
        val f = ((sunEl - a[0]) / (b[0] - a[0])).coerceIn(0.0, 1.0)
        val c = DoubleArray(4) { a[it + 1] + (b[it + 1] - a[it + 1]) * f }
        fun towards(r: Double, g: Double, bl: Double, s: Double, part: Double) {
            val t = doubleArrayOf(r, g, bl, s)
            for (i in 0..3) c[i] += (t[i] - c[i]) * part
        }
        val day = ((sunEl + 4) / 10).coerceIn(0.0, 1.0)
        // Clouds grey the day, but leave some of the colour of a low sun.
        towards(128.0, 138.0, 150.0, 0.26, day * (cloud / 100).pow(2) * (0.12 + 0.33 * ((sunEl - 4) / 16).coerceIn(0.0, 1.0)))
        towards(66.0, 88.0, 110.0, 0.40, 0.9 * ((sunEl + 6) / 8).coerceIn(0.0, 1.0) * min(1.0, rain / 3).pow(0.6))
        towards(206.0, 208.0, 216.0, 0.52, 0.6 * ((2.2 - visKm) / 1.8).coerceIn(0.0, 1.0) * ((sunEl + 9) / 9).coerceIn(0.0, 1.0))
        return c
    }

    /** Sun height, then colour and strength: deep blue night, violet, sunset red, gold, plain day. */
    private val STOPS = arrayOf(
        doubleArrayOf(-90.0, 11.0, 16.0, 38.0, 0.89), doubleArrayOf(-9.0, 13.0, 19.0, 44.0, 0.86), doubleArrayOf(-5.0, 46.0, 38.0, 92.0, 0.70),
        doubleArrayOf(-1.5, 168.0, 74.0, 108.0, 0.50), doubleArrayOf(1.0, 255.0, 122.0, 84.0, 0.46), doubleArrayOf(5.0, 255.0, 164.0, 96.0, 0.34),
        doubleArrayOf(14.0, 255.0, 216.0, 150.0, 0.15), doubleArrayOf(30.0, 255.0, 240.0, 205.0, 0.03), doubleArrayOf(90.0, 255.0, 255.0, 255.0, 0.0),
    )

    /** The larger side of the drive's area, in metres (at least 25 km). */
    private fun size(s: List<Sample>): Double {
        val lat = (s.minOf { it.lat } + s.maxOf { it.lat }) / 2
        val high = (s.maxOf { it.lat } - s.minOf { it.lat }) * 110_540.0
        val wide = (s.maxOf { it.lon } - s.minOf { it.lon }) * 111_320.0 * cos(Math.toRadians(lat))
        return max(25_000.0, max(high, wide))
    }

    /** The area the light is worked out for: far more than the map can show, see [coverZoom]. */
    private fun box(s: List<Sample>): Box = box(s, COVER)

    /** The drive with some country around it: what its map shows most. */
    fun around(s: List<Sample>): Box = box(s, 1.0)

    private fun box(s: List<Sample>, times: Double): Box {
        val half = size(s) * times
        val lat = (s.minOf { it.lat } + s.maxOf { it.lat }) / 2
        val lon = (s.minOf { it.lon } + s.maxOf { it.lon }) / 2
        val dLat = half / 110_540.0
        val dLon = half / (111_320.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.1))
        return Box((lat - dLat).coerceAtLeast(-85.0), (lon - dLon).coerceAtLeast(-180.0), (lat + dLat).coerceAtMost(85.0), (lon + dLon).coerceAtMost(180.0))
    }

    /** The lit area reaches this many times the drive's size from its middle. */
    private const val COVER = 7.0

    /**
     * The farthest a map of [widthDp] by [heightDp] may zoom out so that it never shows a place outside
     * [light], wherever in [middle] its middle is.
     */
    fun coverZoom(light: Box, middle: Box, widthDp: Double, heightDp: Double): Double {
        val x = min(middle.west - light.west, light.east - middle.east) / 360
        val y = min(merc(middle.south) - merc(light.south), merc(light.north) - merc(middle.north)) / (2 * PI)
        if (x <= 0 || y <= 0) return Double.MAX_VALUE
        // The world is 512 dp wide at zoom 0 and doubles with each level.
        return ln(max(widthDp / 2 / x, heightDp / 2 / y) / 512) / ln(2.0)
    }

    internal fun merc(lat: Double) = ln(tan(PI / 4 + Math.toRadians(lat) / 2))
    internal fun unmerc(y: Double) = Math.toDegrees(2 * atan(exp(y)) - PI / 2)

    /**
     * The scene of every place in [box]: the moment of the drive nearest to it, and the sun's true height
     * at that place at that moment, so evening comes from the east also far from the road. Where two
     * moments are about as near, they blend over a distance that suits the drive's size.
     */
    fun field(s: List<Sample>, box: Box, n: Int = GRID): Field {
        val k = max(1, (s.size + MAX_LIGHTS - 1) / MAX_LIGHTS)
        val at = s.filterIndexed { i, _ -> i % k == 0 || i == s.size - 1 }
        val m = at.size
        val blend = max(800.0, size(s) * 0.05)
        // The light of each moment by the sine of the sun's height, colours times strength.
        val table = Array(m) { i ->
            FloatArray(LEVELS * 4).also { t ->
                for (q in 0 until LEVELS) {
                    val c = light(Math.toDegrees(kotlin.math.asin(q * 2.0 / (LEVELS - 1) - 1)), at[i].cloud, at[i].rain, at[i].visKm)
                    for (j in 0..2) t[q * 4 + j] = (c[j] * c[3]).toFloat()
                    t[q * 4 + 3] = c[3].toFloat()
                }
            }
        }
        val sun = Array(m) { Sun.direction(at[it].time) }
        val top = merc(box.north)
        val span = top - merc(box.south)
        val argb = IntArray(n * n)
        val far = DoubleArray(m)
        for (y in 0 until n) {
            val lat = unmerc(top - span * (y + 0.5) / n)
            val c = cos(Math.toRadians(lat))
            val up = kotlin.math.sin(Math.toRadians(lat))
            for (x in 0 until n) {
                val lon = box.west + (box.east - box.west) * (x + 0.5) / n
                val ux = c * cos(Math.toRadians(lon))
                val uy = c * kotlin.math.sin(Math.toRadians(lon))
                var closest = Double.MAX_VALUE
                for (i in 0 until m) {
                    val dx = (at[i].lon - lon) * c * 111_320.0
                    val dy = (at[i].lat - lat) * 110_540.0
                    val d = dx * dx + dy * dy
                    far[i] = d
                    if (d < closest) closest = d
                }
                closest = Math.sqrt(closest)
                val limit = (closest + 5 * blend).pow(2)
                var w = 0.0; var r = 0.0; var g = 0.0; var b = 0.0; var a = 0.0
                for (i in 0 until m) if (far[i] <= limit) {
                    val f = exp((closest - Math.sqrt(far[i])) / blend)
                    val v = sun[i]
                    val q = (((ux * v[0] + uy * v[1] + up * v[2]) + 1) / 2 * (LEVELS - 1) + 0.5).toInt().coerceIn(0, LEVELS - 1) * 4
                    val t = table[i]
                    w += f; r += t[q] * f; g += t[q + 1] * f; b += t[q + 2] * f; a += t[q + 3] * f
                }
                fun ch(z: Double) = (z / max(a, 1e-12) + 0.5).toInt().coerceIn(0, 255)
                argb[y * n + x] = ((a / w * 255 + 0.5).toInt().coerceIn(0, 255) shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
            }
        }
        val night = outlines(n) { x, y -> (argb[y * n + x] ushr 24) > NIGHT_ALPHA }.mapNotNull(::plain).map { rings ->
            rings.map { r ->
                DoubleArray(r.size) { i -> if (i % 2 == 0) box.west + (box.east - box.west) * r[i] / n else unmerc(top - span * r[i] / n) }
            }
        }
        // Each ring as lon, lat, lon, lat...; every area's outer ring first.
        return Field(n, argb, box, night)
    }

    private const val NIGHT_ALPHA = 143

    /** Outlines are followed to within this many cells of the picture, and specks smaller than this many are left out. */
    private const val PLAIN_CELLS = 0.75
    private const val SPECK_CELLS = 6.0

    /**
     * An area (outer ring, then holes) with as few corners as follow it closely: the map tests every
     * road and name against these, so thousands of small steps make it slow to open. Null for a speck.
     */
    internal fun plain(rings: List<DoubleArray>): List<DoubleArray>? {
        if (abs(area(rings[0])) < SPECK_CELLS) return null
        return rings.filter { abs(area(it)) >= SPECK_CELLS }.map { r ->
            val n = r.size / 2
            val keep = Simplifier.simplify(DoubleArray(n) { r[2 * it] }, DoubleArray(n) { r[2 * it + 1] }, PLAIN_CELLS)
            if (keep.size < 4) r else DoubleArray(keep.size * 2) { r[2 * keep[it / 2] + it % 2] }
        }
    }

    /**
     * The outlines of the marked cells: for every joined area its outer ring, then its holes. Rings
     * run through the middle of the cell edges, which rounds the steps, and are closed.
     */
    internal fun outlines(n: Int, on: (Int, Int) -> Boolean): List<List<DoubleArray>> {
        fun inside(x: Int, y: Int) = x in 0 until n && y in 0 until n && on(x, y)
        // Directed edges with the marked cell on the right hand (map y grows downwards).
        val next = HashMap<Pair<Int, Int>, ArrayList<Pair<Int, Int>>>()
        fun edge(ax: Int, ay: Int, bx: Int, by: Int) { next.getOrPut(ax to ay) { ArrayList(2) }.add(bx to by) }
        for (y in 0 until n) for (x in 0 until n) if (inside(x, y)) {
            if (!inside(x, y - 1)) edge(x, y, x + 1, y)
            if (!inside(x + 1, y)) edge(x + 1, y, x + 1, y + 1)
            if (!inside(x, y + 1)) edge(x + 1, y + 1, x, y + 1)
            if (!inside(x - 1, y)) edge(x, y + 1, x, y)
        }
        val outer = ArrayList<DoubleArray>()
        val holes = ArrayList<DoubleArray>()
        while (next.isNotEmpty()) {
            val start = next.keys.first()
            val pts = ArrayList<Pair<Int, Int>>()
            var at = start
            var dir = 0 to 0
            do {
                pts += at
                val o = next.getValue(at)
                // Where two areas touch at a corner, turn right to stay on the same one.
                val here = at
                val to = if (o.size == 1) o[0] else o.maxBy { dir.first * (it.second - here.second) - dir.second * (it.first - here.first) }
                o.remove(to)
                if (o.isEmpty()) next.remove(at)
                dir = (to.first - at.first) to (to.second - at.second)
                at = to
            } while (at != start)
            val m = pts.size
            val ring = DoubleArray((m + 1) * 2)
            for (i in 0..m) {
                val a = pts[i % m]
                val b = pts[(i + 1) % m]
                ring[2 * i] = (a.first + b.first) / 2.0; ring[2 * i + 1] = (a.second + b.second) / 2.0
            }
            if (area(ring) > 0) outer += ring else holes += ring
        }
        val out = outer.map { arrayListOf(it) }
        for (h in holes) out.filter { contains(it[0], h[0], h[1]) }.minByOrNull { area(it[0]) }?.add(h)
        return out
    }

    private fun area(r: DoubleArray): Double {
        var s = 0.0
        for (i in 0 until r.size / 2 - 1) s += r[2 * i] * r[2 * i + 3] - r[2 * i + 2] * r[2 * i + 1]
        return s / 2
    }

    internal fun contains(r: DoubleArray, x: Double, y: Double): Boolean {
        var c = false
        for (i in 0 until r.size / 2 - 1) {
            val ax = r[2 * i]; val ay = r[2 * i + 1]; val bx = r[2 * i + 2]; val by = r[2 * i + 3]
            if ((ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax) c = !c
        }
        return c
    }

    private fun moments(s: List<Sample>, ways: Ways?, sky: Boolean): List<Moment> {
        val out = ArrayList<Moment>()
        fun way(t: Long) = if (ways != null && t >= ways.split) 1 else 0
        for (i in 1 until s.size) {
            val a = s[i - 1]
            val b = s[i]
            if ((a.sunEl < HORIZON) == (b.sunEl < HORIZON) || b.time - a.time > 3_600_000) continue
            val f = (HORIZON - a.sunEl) / (b.sunEl - a.sunEl)
            val t = a.time + ((b.time - a.time) * f).toLong()
            out += Moment(if (b.sunEl > a.sunEl) Kind.SUNRISE else Kind.SUNSET, a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f, t, t, way(t))
        }
        if (sky) {
            fun spells(kind: Kind, ok: (Sample) -> Boolean) {
                var run = ArrayList<Sample>()
                fun end() {
                    if (run.size > 1 && run.last().time - run.first().time >= 15 * 60_000L) {
                        val m = run[run.size / 2]
                        out += Moment(kind, m.lat, m.lon, run.first().time, run.last().time, way(m.time))
                    }
                    run = ArrayList()
                }
                for (p in s) if (ok(p)) { if (run.isNotEmpty() && p.time - run.last().time > 25 * 60_000L) end(); run += p }
                end()
            }
            spells(Kind.RAIN) { it.raining }
            spells(Kind.MIST) { it.misty }
        }
        return out.sortedBy { it.from }
    }

    /** For each point of a route: whether the other half of the trip used the same road (within [reachM]). */
    fun shared(points: List<List<At>>, split: Long, reachM: Double = 60.0): List<BooleanArray> {
        val dLat = reachM / 110_540.0
        val lat0 = points.firstOrNull { it.isNotEmpty() }?.first()?.lat ?: return emptyList()
        val kx = 111_320.0 * cos(Math.toRadians(lat0)).coerceAtLeast(0.05)
        val dLon = reachM / kx
        fun cell(lat: Double, lon: Double) = (Math.floor(lat / dLat).toLong() shl 32) xor (Math.floor(lon / dLon).toLong() and 0xffffffffL)
        val seen = listOf(HashSet<Long>(), HashSet<Long>())
        for (p in points) for (i in 1 until p.size) {
            val a = p[i - 1]
            val b = p[i]
            val set = seen[if ((a.time + b.time) / 2 < split) 0 else 1]
            val n = max(1, (hypot((a.lat - b.lat) * 110_540, (a.lon - b.lon) * kx) / (reachM / 2)).toInt())
            for (k in 0..n) set += cell(a.lat + (b.lat - a.lat) * k / n, a.lon + (b.lon - a.lon) * k / n)
        }
        return points.map { p ->
            BooleanArray(p.size) { i ->
                val other = seen[if (p[i].time < split) 1 else 0]
                (-1..1).any { y -> (-1..1).any { x -> cell(p[i].lat + y * dLat, p[i].lon + x * dLon) in other } }
            }
        }
    }
}
