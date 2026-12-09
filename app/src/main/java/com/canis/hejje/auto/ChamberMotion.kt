package com.canis.hejje.auto

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The combustion chamber's motion: one cylinder's four strokes, slowed down (one cycle in 2 s at
 * 850 rpm, 1 s at 3,000 and 0.5 s at 5,000), with air, petrol and exhaust as particles. Amounts are
 * relative: air to the least seen this drive (idle), squirts to the fuel each one carries, exhaust
 * to the gas per cycle. Drawing units: the bore is 132 wide, the head's underside at -168.
 */
internal class ChamberMotion(private val random: Random = Random.Default) {
    class P(var x: Float, var y: Float, var vx: Float = 0f, var vy: Float = 0f, var r: Float = 0f, val fuel: Boolean = false) {
        var life = 0f
    }

    /** Crank angle through the four-stroke cycle, 0 until 720; the intake valve opens at 0, the spark fires at 360. */
    var theta = 0f
        private set
    /** The injector is spraying. */
    var open = false
        private set
    /** Brightness of the burn, 1 just after the spark, and the fuel it burnt (mg). */
    var flash = 0f
        private set
    var flashMg = 0f
        private set
    var live = false
        private set
    /** Smoothed rpm (for the slowed-down note). */
    var rpm = 0f
        private set
    val air = ArrayList<P>()
    val fuel = ArrayList<P>()
    val charge = ArrayList<P>()
    /** Gas in the exhaust runner; `fuel` false means plain air (nothing burnt: fuel cut). */
    val gas = ArrayList<P>()

    private var air0 = Float.NaN
    private var airNow = 0f
    private var mg = 0f
    private var gCycle = 0f
    private var spawnA = 0f
    private var spawnF = 0f
    private var spawnG = 0f
    private var burnt = true

    val intakeValve: Float get() = if (theta < 180f) sin(theta / 180f * PI.toFloat()) else 0f
    val exhaustValve: Float get() = if (theta >= 540f) sin((theta - 540f) / 180f * PI.toFloat()) else 0f

    /** Moves on by [dt] seconds with [reading] (null while no readings arrive). */
    fun step(dt: Float, reading: ChamberReading?) {
        val d = dt.coerceIn(0f, 0.1f)
        live = reading != null
        if (reading == null) {
            open = false
            rpm += (0f - rpm) * ease(d, 0.6f)
            flash = 0f
            return
        }
        if (!reading.rpm.isNaN()) rpm = if (rpm == 0f) reading.rpm else rpm + (reading.rpm - rpm) * ease(d, 0.11f)
        val a = if (reading.airGs.isNaN()) airNow else reading.airGs
        airNow += (a - airNow) * ease(d, 0.12f)
        if (!reading.airGs.isNaN() && reading.airGs > 0.3f) air0 = if (air0.isNaN()) reading.airGs else min(air0, reading.airGs)
        val m = reading.mgPerSquirt.let { if (it.isNaN()) 0f else it }
        mg += (m - mg) * ease(d, 0.12f)
        gCycle += (reading.gPerCycle - gCycle) * ease(d, 0.12f)
        if (reading.fuelCut) mg = 0f

        val degPerSec = 720f / cycleSeconds(rpm)
        val before = theta
        theta = (theta + degPerSec * d) % 720f
        val crossedSpark = (before < 360f && theta >= 360f)
        // The squirt starts at 620°, onto the closed valve; it lasts longer the more fuel it carries.
        val squirtDeg = if (mg > 0.05f) min(170f, 20f + mg * 5f) else 0f
        open = squirtDeg > 0f && (theta - 620f + 720f) % 720f < squirtDeg
        val flow = if (air0.isNaN() || air0 <= 0f) 1f else (airNow / air0).coerceIn(0.6f, 12f)
        val pace = (2f / cycleSeconds(rpm)).coerceIn(1f, 2.6f)
        val valve = intakeValve
        val speed = (60f + 40f * sqrt(flow)) * (0.3f + 0.7f * valve) * pace

        spawnA += d * 14f * sqrt(flow) * pace
        while (spawnA >= 1f) { spawnA -= 1f; air += P(-196f, -214f + random.nextFloat() * 28f) }
        if (open) {
            val perSquirt = 6f + mg * 1.2f
            spawnF += d * perSquirt / maxOf(squirtDeg / degPerSec, 0.03f)
            while (spawnF >= 1f) {
                spawnF -= 1f
                val ang = INJECTOR_ANGLE + (random.nextFloat() - 0.5f) * 0.45f
                val v = 180f + random.nextFloat() * 80f
                fuel += P(INJECTOR_X, INJECTOR_Y, cos(ang) * v, sin(ang) * v, 4.6f, fuel = true)
            }
        }
        for (p in air) {
            p.x += (if (p.x > SEAT - 20f && valve < 0.05f) speed * 0.12f else speed) * d
            p.y = (p.y + (random.nextFloat() - 0.5f) * 20f * d).coerceIn(-214f, -186f)
        }
        for (p in fuel) {
            p.life += d
            p.vx += (speed - p.vx) * ease(d, 0.4f)
            p.vy *= exp(-d * 4f)
            p.x += p.vx * d
            p.y = (p.y + p.vy * d).coerceIn(-214f, -186f)
            p.r = maxOf(2f, 4.6f - p.life * 3f)
            if (p.x > SEAT - 4f && valve < 0.05f) { p.x = SEAT - 4f - random.nextFloat() * 10f; p.vx = 0f }
        }
        // Through the open valve into the cylinder.
        for (list in listOf(air, fuel)) {
            val it = list.iterator()
            while (it.hasNext()) {
                val p = it.next()
                if (p.x >= SEAT || (valve > 0.3f && p.x >= SEAT - 34f)) {
                    it.remove()
                    if (charge.size < MAX_CHARGE) charge += P(-40f + random.nextFloat() * 16f, -160f, (random.nextFloat() - 0.3f) * 120f, 60f + random.nextFloat() * 90f, fuel = p.fuel)
                }
            }
        }
        trim(air, MAX_AIR)
        trim(fuel, MAX_FUEL)
        for (p in charge) {
            p.x += p.vx * d
            p.y += p.vy * d
            p.vx = p.vx * exp(-d * 2f) + (random.nextFloat() - 0.5f) * 80f * d
            p.vy = p.vy * exp(-d * 2f) + (random.nextFloat() - 0.5f) * 80f * d
            if (p.x > 60f || p.x < -60f) { p.vx = -p.vx; p.x = p.x.coerceIn(-60f, 60f) }
        }
        // The spark burns what is in the cylinder; nothing burns without fuel (fuel cut).
        if (crossedSpark) {
            val hadFuel = charge.any { it.fuel }
            flash = if (hadFuel) 1f else 0f
            flashMg = mg
            burnt = hadFuel
            charge.clear()
        }
        flash = maxOf(0f, flash - d * 2.2f)
        // Exhaust stroke: as much gas leaves as went in.
        if (exhaustValve > 0.05f) {
            spawnG += d * (8f + 70f * gCycle) * pace * 2.2f
            while (spawnG >= 1f) { spawnG -= 1f; gas += P(40f + random.nextFloat() * 10f, -184f - random.nextFloat() * 30f, fuel = burnt) }
        }
        for (g in gas) {
            g.life += d
            g.x += (110f + 60f * sqrt(flow)) * pace * d
            g.y = (g.y + (random.nextFloat() - 0.5f) * 16f * d).coerceIn(-214f, -186f)
        }
        gas.removeAll { it.x > 196f }
        trim(gas, MAX_GAS)
    }

    private fun trim(list: ArrayList<P>, max: Int) {
        if (list.size > max) list.subList(0, list.size - max).clear()
    }

    /** Still moving on screen. */
    val animating: Boolean get() = live || air.isNotEmpty() || gas.isNotEmpty()

    companion object {
        const val SEAT = -56f
        const val INJECTOR_X = -98f
        const val INJECTOR_Y = -214f
        val INJECTOR_ANGLE = (50.0 * PI / 180.0).toFloat()
        private const val MAX_AIR = 300
        private const val MAX_FUEL = 120
        private const val MAX_CHARGE = 160
        private const val MAX_GAS = 220

        private fun ease(dt: Float, tau: Float) = 1f - exp(-dt / tau)

        /** Seconds per four-stroke cycle on screen: 2 at 850 rpm, 1 at 3,000, 0.5 at 5,000, straight lines between. */
        fun cycleSeconds(rpm: Float): Float = when {
            rpm.isNaN() || rpm <= 0f -> 2.4f
            rpm <= 850f -> min(2.4f, 2f + (850f - rpm) / 850f * 0.4f)
            rpm <= 3000f -> 2f - (rpm - 850f) / 2150f
            else -> maxOf(0.35f, 1f - (rpm - 3000f) / 2000f * 0.5f)
        }

        /** How many times slower than the real engine (one cycle is two turns: 120 / rpm seconds). */
        fun slowedBy(rpm: Float): Float = if (rpm <= 0f || rpm.isNaN()) 0f else cycleSeconds(rpm) / (120f / rpm)
    }
}
