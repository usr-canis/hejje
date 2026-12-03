package com.canis.hejje.auto

import com.canis.hejje.obd.ObdSample
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * The car screen's engine, moving with the adapter's readings. The adapter answers a few times a
 * second; between answers every value eases towards the latest one (about a tenth of a second),
 * and the crank turns by its speed rather than jumping to a position, so the motion never stutters
 * when a reading arrives late. The crank turns 20 times slower than the real one, so the firing
 * and the pulleys can be followed by eye. Time comes from the caller, so the frame rate does not
 * change speed. The engine's face comes from [mood].
 */
internal class EngineMotion {
    /** Smoothed readings: rpm, throttle and engine load in %, coolant °C (NaN unknown). */
    var rpm = 0f
        private set
    var throttle = 0f
        private set
    var load = 0f
        private set
    var coolant = Float.NaN
        private set

    /** Crank angle in degrees, 0 until 720 (one full four-stroke cycle). */
    var theta = 0f
        private set

    /** Seconds since the motion started. */
    var clock = 0f
        private set

    /** Readings are arriving; false while the adapter is away (the engine is drawn still and grey). */
    var live = false
        private set

    val mood = EngineMood()

    /** Exhaust puffs, in engine drawing units. */
    val puffs = ArrayList<Puff>()

    class Puff(var x: Float, var y: Float, val vx: Float, var vy: Float, var r: Float, val cold: Boolean) {
        var life = 0f
    }

    private var closedThrottle = Float.NaN
    /** The last few throttle readings (each reading once, however many frames show it). */
    private val recentThrottle = FloatArray(CLOSED_READINGS) { Float.NaN }
    private var throttleReadings = 0
    private var lastSample: ObdSample? = null
    private val lastCycle = FloatArray(MAX_CYLINDERS) { Float.NaN }

    /**
     * Moves on by [dt] seconds towards [sample] (null while no readings arrive) for an engine with
     * [cylinders]; [mil] is the check-engine lamp and [maxRpm] the engine's highest RPM (0 not set).
     */
    fun step(dt: Float, sample: ObdSample?, cylinders: Int, mil: Boolean = false, maxRpm: Int = 0) {
        val d = if (dt.isFinite()) dt.coerceIn(0f, MAX_STEP) else 0f
        clock += d
        live = sample != null
        var pedal = Float.NaN
        // Values no car sends (infinite) count as missing, so they cannot freeze the drawing.
        val s = sample?.let {
            if (it.rpm.isInfinite() || it.load.isInfinite() || it.coolant.isInfinite() || it.speed.isInfinite() || it.throttle.isInfinite()) {
                it.copy(rpm = finite(it.rpm), load = finite(it.load), coolant = finite(it.coolant), speed = finite(it.speed), throttle = finite(it.throttle))
            } else it
        }
        if (sample != null && s != null) {
            if (!s.rpm.isNaN()) rpm += (s.rpm - rpm) * ease(d, RPM_TAU)
            pedal = throttleOf(s, fresh = sample !== lastSample)
            lastSample = sample
            if (!pedal.isNaN()) throttle += (pedal - throttle) * ease(d, THROTTLE_TAU)
            if (!s.load.isNaN()) load += (s.load - load) * ease(d, LOAD_TAU)
            if (!s.coolant.isNaN()) coolant = if (coolant.isNaN()) s.coolant else coolant + (s.coolant - coolant) * ease(d, COOLANT_TAU)
        } else {
            rpm += (0f - rpm) * ease(d, STOP_TAU)
            throttle += (0f - throttle) * ease(d, THROTTLE_TAU)
            load += (0f - load) * ease(d, LOAD_TAU)
        }
        mood.update(clock, s?.let { MoodReadings(it.rpm, pedal, it.load, it.coolant, it.speed, mil, maxRpm) })

        theta = (theta + turnsPerSecond * 360f * d) % 720f

        // A puff each time a cylinder's exhaust valve opens (about 500° into its cycle).
        val n = cylinders.coerceIn(MIN_CYLINDERS, MAX_CYLINDERS)
        val firing = firing(n)
        val l = load / 100f
        for (i in 0 until n) {
            val cycle = mod(theta - firing[i], 720f)
            val before = lastCycle[i]
            if (running && !before.isNaN() && before < 500f && cycle >= 500f && cycle - before < 200f) {
                puffs += Puff(TAIL_X, TAIL_Y, (55f + 50f * l) * .6f, (-10f - 18f * l) * .6f, (4f + 7f * l) * .6f, !coolant.isNaN() && coolant < 50f)
            }
            lastCycle[i] = cycle
        }
        val it = puffs.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += d
            p.x += p.vx * d
            p.y += p.vy * d
            p.vy -= 3f * d
            p.r += 6f * d
            if (p.life > PUFF_LIFE) it.remove()
        }
        if (puffs.size > MAX_PUFFS) puffs.subList(0, puffs.size - MAX_PUFFS).clear()
    }

    /** The engine turns: readings arrive and it is over 50 rpm. */
    private val running: Boolean get() = live && rpm >= EngineMood.RUNNING_RPM

    /** Visible crank turns per second: the real ones (rpm / 60) divided by 20. */
    val turnsPerSecond: Float get() = if (running) rpm / 60f / SLOWER else 0f

    /** Still moving on screen: every mood moves while readings arrive; puffs fade after. */
    val animating: Boolean get() = live || puffs.isNotEmpty()

    /**
     * Throttle as 0–100 % from closed to open; from engine load when the car does not report it.
     * [fresh] is a new reading (the same reading is shown for several frames).
     */
    private fun throttleOf(s: ObdSample, fresh: Boolean): Float {
        if (s.throttle.isNaN()) return if (s.load.isNaN()) Float.NaN else ((s.load - 20f) / 0.8f).coerceIn(0f, 100f)
        // Absolute throttle sits at 10–20 % when closed: count from the lowest level that
        // [CLOSED_READINGS] readings in a row reached, so one wrong low reading does not move it.
        if (fresh) {
            recentThrottle[throttleReadings % CLOSED_READINGS] = s.throttle
            throttleReadings++
            if (throttleReadings >= CLOSED_READINGS) {
                val held = recentThrottle.max()
                closedThrottle = if (closedThrottle.isNaN()) held else min(closedThrottle, held)
            }
        }
        // Until then, the lowest of the first readings.
        val closed = if (!closedThrottle.isNaN()) closedThrottle
        else recentThrottle.filter { !it.isNaN() }.minOrNull() ?: s.throttle
        val span = max(100f - closed, 20f)
        return ((s.throttle - closed) / span * 100f).coerceIn(0f, 100f)
    }

    /**
     * Cylinder [i] is burning now: just after its top dead centre, for 0.18 s or less when the
     * next one fires sooner. None while coasting (fuel cut) or while the starter turns the engine.
     */
    fun lit(i: Int, cylinders: Int): Boolean {
        if (!running || mood.look.cranking || (throttle < 2f && rpm > 1300f && load < 20f)) return false
        val n = cylinders.coerceIn(MIN_CYLINDERS, MAX_CYLINDERS)
        val degreesPerSecond = turnsPerSecond * 360f
        val window = min(LIT_SECONDS * degreesPerSecond, .6f * 720f / n)
        return mod(theta - firing(n)[i], 720f) < window
    }

    companion object {
        const val MIN_CYLINDERS = 2
        const val MAX_CYLINDERS = 6
        /** The drawn crank turns this many times slower than the real one. */
        const val SLOWER = 20f
        private const val MAX_STEP = 0.1f
        private const val RPM_TAU = 0.11f
        private const val THROTTLE_TAU = 0.08f
        private const val LOAD_TAU = 0.12f
        private const val COOLANT_TAU = 1.5f
        private const val STOP_TAU = 0.6f
        private const val LIT_SECONDS = .18f
        const val PUFF_LIFE = 1.6f
        private const val MAX_PUFFS = 40

        /** The tail pipe's end, where puffs start (drawing units). */
        const val TAIL_X = 356f
        const val TAIL_Y = 140f

        /** Readings in a row that set the closed throttle position. */
        private const val CLOSED_READINGS = 3

        private fun ease(dt: Float, tau: Float) = 1f - exp(-dt / tau)
        private fun finite(v: Float) = if (v.isFinite()) v else Float.NaN
        fun mod(a: Float, n: Float) = ((a % n) + n) % n

        private val FIRING = Array(MAX_CYLINDERS + 1) { n ->
            FloatArray(n).also { k -> order(n).forEachIndexed { j, cyl -> k[cyl - 1] = j * 720f / n } }
        }

        /** The firing order of an engine with [n] cylinders (cylinder numbers from the front). */
        fun order(n: Int): IntArray = when (n) {
            2 -> intArrayOf(1, 2)
            3 -> intArrayOf(1, 2, 3)
            4 -> intArrayOf(1, 3, 4, 2)
            5 -> intArrayOf(1, 2, 4, 5, 3)
            6 -> intArrayOf(1, 5, 3, 6, 2, 4)
            else -> IntArray(0)
        }

        /** When each cylinder fires, in degrees of the 720° cycle (from its firing order). */
        fun firing(cylinders: Int): FloatArray = FIRING[cylinders.coerceIn(MIN_CYLINDERS, MAX_CYLINDERS)]
    }
}
