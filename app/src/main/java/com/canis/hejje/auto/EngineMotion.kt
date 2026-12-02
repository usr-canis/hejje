package com.canis.hejje.auto

import com.canis.hejje.obd.ObdSample
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * The car screen's engine, moving with the adapter's readings. The adapter answers a few times a
 * second; between answers every value eases towards the latest one (about a tenth of a second),
 * and the crank turns by its speed rather than jumping to a position, so the motion never stutters
 * when a reading arrives late. Time comes from the caller, so the frame rate does not change speed.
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

    /** How hard the engine shakes on its mounts, in drawing units. */
    var shake = 0f
        private set

    /** Seconds since the motion started (drives the shake and heat haze). */
    var clock = 0f
        private set

    /** Readings are arriving; false while the adapter is away (the engine is drawn still and faded). */
    var live = false
        private set

    /** Exhaust puffs, in engine drawing units from the tail pipe. */
    val puffs = ArrayList<Puff>()

    class Puff(var x: Float, var y: Float, val vx: Float, var vy: Float, var r: Float, val heavy: Boolean) {
        var life = 0f
    }

    private var jolt = 0f
    private var lastThrottle = 0f
    private var closedThrottle = Float.NaN
    private val lastCycle = FloatArray(MAX_CYLINDERS) { Float.NaN }

    /** Moves on by [dt] seconds towards [sample] (null while no readings arrive) for an engine with [cylinders]. */
    fun step(dt: Float, sample: ObdSample?, cylinders: Int) {
        val d = dt.coerceIn(0f, MAX_STEP)
        clock += d
        live = sample != null
        if (sample != null) {
            if (!sample.rpm.isNaN()) rpm += (sample.rpm - rpm) * ease(d, RPM_TAU)
            val t = throttleOf(sample)
            if (!t.isNaN()) throttle += (t - throttle) * ease(d, THROTTLE_TAU)
            if (!sample.load.isNaN()) load += (sample.load - load) * ease(d, LOAD_TAU)
            if (!sample.coolant.isNaN()) coolant = if (coolant.isNaN()) sample.coolant else coolant + (sample.coolant - coolant) * ease(d, COOLANT_TAU)
        } else {
            rpm += (0f - rpm) * ease(d, STOP_TAU)
            throttle += (0f - throttle) * ease(d, THROTTLE_TAU)
            load += (0f - load) * ease(d, LOAD_TAU)
        }

        // Visible crank speed: the real one scaled down (850 rpm turns about half a turn a second).
        val turns = if (rpm < 50f) 0f else 0.12f + rpm / 1000f * 0.42f
        theta = (theta + turns * 360f * d) % 720f

        // Shake: a little always, more under load at high revs, a lot with the pedal past ~60 %,
        // and a jolt when the throttle opens quickly.
        val opening = (throttle - lastThrottle) / max(d, 1e-3f)
        lastThrottle = throttle
        if (live && opening > 60f) jolt = max(jolt, min(5f, opening / 45f))
        jolt *= exp(-d / 0.25f)
        val target = if (!live || rpm < 50f) 0f else
            0.45f + 1.4f * (load / 100f) * (rpm / 3000f) + 6.5f * ((throttle - 55f) / 40f).coerceIn(0f, 1f) + jolt
        shake += (target - shake) * ease(d, 0.15f)

        // A puff each time a cylinder's exhaust valve opens (about 500° into its cycle).
        val n = cylinders.coerceIn(MIN_CYLINDERS, MAX_CYLINDERS)
        val firing = firing(n)
        for (i in 0 until n) {
            val cycle = mod(theta - firing[i], 720f)
            val before = lastCycle[i]
            if (live && !before.isNaN() && before < 500f && cycle >= 500f && cycle - before < 200f) {
                val l = load / 100f
                val half = halfWidth(n)
                puffs += Puff(half + 84f, 34f, 55f + 50f * l, -10f - 18f * l, 4f + 7f * l, throttle > 60f)
            }
            lastCycle[i] = cycle
        }
        val it = puffs.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += d
            p.x += p.vx * d
            p.y += p.vy * d
            p.vy -= 6f * d
            p.r += 14f * d
            if (p.life > PUFF_LIFE) it.remove()
        }
        if (puffs.size > MAX_PUFFS) puffs.subList(0, puffs.size - MAX_PUFFS).clear()
    }

    /** Still moving on screen (turning, shaking, or puffs fading). */
    val animating: Boolean get() = rpm > 50f || shake > 0.05f || puffs.isNotEmpty()

    /** Throttle as 0–100 % from closed to open; from engine load when the car does not report it. */
    private fun throttleOf(s: ObdSample): Float {
        if (s.throttle.isNaN()) return if (s.load.isNaN()) Float.NaN else ((s.load - 20f) / 0.8f).coerceIn(0f, 100f)
        // Absolute throttle sits at 10–20 % when closed: count from the lowest seen.
        closedThrottle = if (closedThrottle.isNaN()) s.throttle else min(closedThrottle, s.throttle)
        val span = max(100f - closedThrottle, 20f)
        return ((s.throttle - closedThrottle) / span * 100f).coerceIn(0f, 100f)
    }

    /** Combustion brightness 0–1 of cylinder [i] now: just after top dead centre; none while coasting (fuel cut). */
    fun flash(i: Int, cylinders: Int): Float {
        if (!live || (throttle < 2f && rpm > 1300f)) return 0f
        val cycle = mod(theta - firing(cylinders)[i], 720f)
        if (cycle >= 100f) return 0f
        val f = 1f - cycle / 100f
        return f * kotlin.math.sqrt(f) * (0.35f + 0.65f * throttle / 100f)
    }

    companion object {
        const val MIN_CYLINDERS = 2
        const val MAX_CYLINDERS = 6
        private const val MAX_STEP = 0.1f
        private const val RPM_TAU = 0.11f
        private const val THROTTLE_TAU = 0.08f
        private const val LOAD_TAU = 0.12f
        private const val COOLANT_TAU = 1.5f
        private const val STOP_TAU = 0.6f
        const val PUFF_LIFE = 1.6f
        private const val MAX_PUFFS = 40

        private fun ease(dt: Float, tau: Float) = 1f - exp(-dt / tau)
        fun mod(a: Float, n: Float) = ((a % n) + n) % n

        /** Half the block's width in drawing units (64 per cylinder plus the ends). */
        fun halfWidth(cylinders: Int) = (cylinders * 64f + 40f) / 2f

        private val FIRING = Array(MAX_CYLINDERS + 1) { n ->
            val order = when (n) {
                2 -> intArrayOf(1, 2)
                3 -> intArrayOf(1, 2, 3)
                4 -> intArrayOf(1, 3, 4, 2)
                5 -> intArrayOf(1, 2, 4, 5, 3)
                6 -> intArrayOf(1, 5, 3, 6, 2, 4)
                else -> IntArray(0)
            }
            FloatArray(n).also { k -> order.forEachIndexed { j, cyl -> k[cyl - 1] = j * 720f / n } }
        }

        /** When each cylinder fires, in degrees of the 720° cycle (from its firing order). */
        fun firing(cylinders: Int): FloatArray = FIRING[cylinders.coerceIn(MIN_CYLINDERS, MAX_CYLINDERS)]
    }
}
