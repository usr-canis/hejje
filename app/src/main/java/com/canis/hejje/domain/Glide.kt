package com.canis.hejje.domain

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Moves the vehicle smoothly between positions that arrive about once a second. Between two of them
 * it drives on at its speed, along the road ahead when that is known; a new position is not jumped
 * to but blended in over a moment. It never slides backwards while driving, and stands still while
 * the vehicle does. Pure logic: [fix] gives it a position, [step] moves it on by one frame.
 */
class Glide {
    private var lat0 = Double.NaN
    private var lon0 = 0.0
    private var kx = 1.0
    /** The way ahead, metres east and north, starting at the last position. */
    private var px = DoubleArray(0)
    private var py = DoubleArray(0)
    private var speed = 0.0
    /** Metres driven since the last position, as estimated. */
    private var ahead = 0.0
    private var sinceFix = 0.0
    /** How long and how far it may drive on without a new position. */
    private var coast = COAST
    private var reach = Double.MAX_VALUE
    private var x = 0.0
    private var y = 0.0

    /** How fast it is really moved on, m/s: nothing once it waits for a position. */
    var pace = 0.0
        private set
    val placed: Boolean get() = !lat0.isNaN()
    val lat: Double get() = lat0 + y / KY
    val lon: Double get() = lon0 + x / kx
    /** Degrees clockwise from north. */
    var heading = 0.0
        private set

    /**
     * A new position: [path] is the way ahead starting there (just the position when unknown),
     * [age] how many seconds ago it was measured. With a [tunnel] ahead it drives on through it
     * without GPS, to the end of [path] at most.
     */
    fun fix(path: List<Pair<Double, Double>>, heading: Float?, speed: Float, age: Double = 0.0, tunnel: Boolean = false) {
        val (la, lo) = path.firstOrNull() ?: return
        val first = !placed
        if (first) { lat0 = la; lon0 = lo; kx = KY * cos(Math.toRadians(la)) }
        val xs = ArrayList<Double>(path.size + 1); val ys = ArrayList<Double>(path.size + 1)
        for ((a, b) in path) {
            val nx = (b - lon0) * kx; val ny = (a - lat0) * KY
            if (xs.isNotEmpty() && hypot(nx - xs.last(), ny - ys.last()) < 0.5) continue
            xs += nx; ys += ny
        }
        if (xs.size == 1) {
            val h = Math.toRadians(heading?.toDouble() ?: this.heading)
            xs += xs[0] + sin(h) * 10; ys += ys[0] + cos(h) * 10
        }
        px = xs.toDoubleArray(); py = ys.toDoubleArray()
        coast = if (tunnel) COAST_TUNNEL else COAST
        reach = if (tunnel) (1 until px.size).sumOf { hypot(px[it] - px[it - 1], py[it] - py[it - 1]) } else Double.MAX_VALUE
        this.speed = speed.toDouble().takeIf { it.isFinite() && it >= STILL } ?: 0.0
        sinceFix = age.coerceIn(0.0, MAX_AGE)
        ahead = this.speed * sinceFix
        val (tx, ty) = at(ahead)
        if (first || hypot(tx - x, ty - y) > JUMP) {
            x = tx; y = ty
            this.heading = if (heading == null && path.size < 2) this.heading else tangent()
        }
    }

    /** The speed now, m/s, when it is known more often than the position. */
    fun speed(v: Float) {
        if (v.isFinite()) speed = if (v >= STILL) v.toDouble() else 0.0
    }

    /** One frame of [dt] seconds. False once there is nothing left to move until the next [fix]. */
    fun step(dt: Double): Boolean {
        if (!placed || dt <= 0) return false
        val (ax, ay) = at(ahead)
        val driving = speed > 0 && sinceFix < coast && ahead < reach
        pace = if (driving) speed else 0.0
        sinceFix += dt
        if (driving) ahead += speed * dt
        val (bx, by) = at(ahead)
        // On with the vehicle, and a little of what is still off.
        val ex = ax - x; val ey = ay - y
        val off = hypot(ex, ey)
        val still = !driving && off < WANDER
        val k = if (still) 0.0 else 1 - exp(-dt / BLEND)
        var dx = bx - ax + ex * k
        var dy = by - ay + ey * k
        val dir = tangent()
        if (driving) {
            val ux = sin(Math.toRadians(dir)); val uy = cos(Math.toRadians(dir))
            val along = dx * ux + dy * uy
            if (along < 0) { dx -= along * ux; dy -= along * uy }
        }
        x += dx; y += dy
        var turn = 0.0
        if (driving) {
            turn = angle(heading, dir)
            heading = (heading + turn * (1 - exp(-dt / TURN)) + 360) % 360
        }
        return driving || (!still && off > 0.2)
    }

    /** Where [d] metres along the way ahead is; straight on beyond its end. */
    private fun at(d: Double): Pair<Double, Double> {
        var left = d
        for (i in 0 until px.size - 1) {
            val len = hypot(px[i + 1] - px[i], py[i + 1] - py[i])
            if (left <= len || i == px.size - 2) {
                val f = left / len
                return (px[i] + f * (px[i + 1] - px[i])) to (py[i] + f * (py[i + 1] - py[i]))
            }
            left -= len
        }
        return x to y
    }

    /** Which way the road runs here, over a car's length or two so that corners are rounded. */
    private fun tangent(): Double {
        val (ax, ay) = at(maxOf(0.0, ahead - 2)); val (bx, by) = at(ahead + 8)
        return (atan2(bx - ax, by - ay) * 180 / PI + 360) % 360
    }

    companion object {
        private const val KY = 110_540.0
        /** Slower than this is standing still, m/s: GPS never quite reads zero. */
        private const val STILL = 0.5
        /** Standing still, a position this near is only GPS wandering, metres. */
        private const val WANDER = 12.0
        /** Farther off than this the position is simply taken, metres. */
        private const val JUMP = 120.0
        /** Without a new position it drives on this long, seconds. */
        private const val COAST = 3.0
        private const val COAST_TUNNEL = 180.0
        private const val MAX_AGE = 1.5
        /** How fast an error is blended out and the heading follows, seconds. */
        private const val BLEND = 0.5
        private const val TURN = 0.3

        /** From [from] to [to], the short way round, -180..180. */
        fun angle(from: Double, to: Double): Double = ((to - from) % 360 + 540) % 360 - 180

        /**
         * The end of the drive line, cut or drawn on so that it stops exactly at the vehicle
         * ([lat], [lon]): [tail] is its last stretch.
         */
        fun tip(tail: List<Pair<Double, Double>>, lat: Double, lon: Double): List<Pair<Double, Double>> {
            if (tail.isEmpty()) return emptyList()
            val k = KY * cos(Math.toRadians(lat))
            var best = Double.MAX_VALUE
            var cut = 0
            for (i in 0 until tail.size - 1) {
                val d = Simplifier.segmentDistance(
                    0.0, 0.0, (tail[i].second - lon) * k, (tail[i].first - lat) * KY, (tail[i + 1].second - lon) * k, (tail[i + 1].first - lat) * KY,
                )
                if (d <= best) { best = d; cut = i }
            }
            // Past the end of the line: all of it, then on to the vehicle.
            val (ea, eo) = tail.last()
            val end = hypot((eo - lon) * k, (ea - lat) * KY)
            val keep = if (end <= best + 0.01) tail.size else cut + 1
            return tail.subList(0, keep) + (lat to lon)
        }
    }
}
