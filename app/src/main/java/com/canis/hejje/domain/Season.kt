package com.canis.hejje.domain

import java.time.Instant
import java.time.ZoneOffset
import java.util.Random
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What the land looks like from above at a time of year: where it rains by season (India), brown before
 * the rains and lush after them; where there is a winter, green in summer, gold in autumn and dull in
 * winter. It is the usual year for that latitude, worked out on the phone, not that very year's weather.
 */
object Season {
    /** Colours as 0xRRGGBB. */
    class Land(val ground: Int, val town: Int, val grass: Int, val farm: Int, val wood: Int, val park: Int)

    // How green it is in the middle of each month, January first, north of the equator.
    private val rains = doubleArrayOf(0.5, 0.35, 0.2, 0.1, 0.2, 0.5, 0.8, 0.95, 1.0, 0.95, 0.8, 0.65)
    private val summers = doubleArrayOf(0.1, 0.1, 0.3, 0.7, 0.95, 1.0, 0.95, 0.85, 0.7, 0.5, 0.2, 0.1)
    private val leavesTurn = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.25, 1.0, 0.6, 0.0)

    private val dry = Land(0xEBDFC5, 0xE3DBCF, 0xDCC893, 0xE1CC98, 0x9C9762, 0xC9C68E)
    private val lush = Land(0xE3EACF, 0xDFDDD3, 0xB9D792, 0xC6DD96, 0x6E9A58, 0xA5CC88)
    private val winter = Land(0xE8E3D8, 0xDFDBD4, 0xCFC8A8, 0xD8CDB0, 0xA0967F, 0xC2C0A0)
    private const val GOLD = 0xCF9B4E

    fun of(lat: Double, time: Long): Land {
        // Half a year later south of the equator.
        val day = (Instant.ofEpochMilli(time).atZone(ZoneOffset.UTC).dayOfYear + if (lat < 0) 182 else 0) % 365
        val far = abs(lat)
        // Hardly any seasons at the equator, where it rains all year.
        val green = 0.85 + (at(rains, day) - 0.85) * (far / 10).coerceIn(0.25, 1.0)
        val warm = blend(dry, lush, green)
        val wintry = ((far - 28) / 10).coerceIn(0.0, 1.0)
        if (wintry == 0.0) return warm
        val cool = blend(winter, lush, at(summers, day)).let { c ->
            val gold = at(leavesTurn, day)
            Land(c.ground, c.town, c.grass, c.farm, mix(c.wood, GOLD, gold * 0.8), mix(c.park, GOLD, gold * 0.35))
        }
        return blend(warm, cool, wintry)
    }

    /** Between the middles of two months. */
    private fun at(months: DoubleArray, day: Int): Double {
        val m = (day - 15) / 30.42 + 12
        val i = m.toInt()
        return months[i % 12] + (months[(i + 1) % 12] - months[i % 12]) * (m - i)
    }

    private fun blend(a: Land, b: Land, f: Double) = Land(
        mix(a.ground, b.ground, f), mix(a.town, b.town, f), mix(a.grass, b.grass, f), mix(a.farm, b.farm, f), mix(a.wood, b.wood, f), mix(a.park, b.park, f),
    )

    private fun mix(a: Int, b: Int, f: Double): Int {
        fun part(shift: Int): Int { val x = a shr shift and 255; val y = b shr shift and 255; return (x + (y - x) * f).roundToInt().coerceIn(0, 255) shl shift }
        return part(16) or part(8) or part(0)
    }

    /** Treetops from above in the colour of the [wood], as an ARGB picture of [size] x [size] that repeats without a seam. */
    fun treetops(wood: Int, size: Int): IntArray {
        val out = IntArray(size * size)
        val r = Random(7)
        val unit = size / 128.0
        repeat(900) {
            val cx = r.nextDouble() * size; val cy = r.nextDouble() * size
            val rad = (1.9 + r.nextDouble() * 2.7) * unit
            val own = (r.nextDouble() - 0.5) * 0.22
            val reach = (rad * 1.6).toInt() + 1
            for (dy in -reach..reach) for (dx in -reach..reach) {
                val at = Math.floorMod(cy.toInt() + dy, size) * size + Math.floorMod(cx.toInt() + dx, size)
                // Lit from the top of the map, so the shadow falls below.
                val shade = sqrt((dx - rad * 0.25) * (dx - rad * 0.25) + (dy - rad * 0.45) * (dy - rad * 0.45)) / rad
                val d = sqrt((dx * dx + dy * dy).toDouble()) / rad
                if (d <= 1) {
                    val light = own + 0.16 - 0.34 * (d * d) - 0.2 * dy / rad
                    out[at] = 0xFF000000.toInt() or if (light >= 0) mix(wood, 0xFFFFF0, light) else mix(wood, 0x1F2A1C, -light)
                } else if (shade <= 1.05) {
                    val under = out[at]
                    out[at] = if (under == 0) 0x90000000.toInt() or mix(wood, 0x1F2A1C, 0.6) else (under and 0xFF000000.toInt()) or mix(under and 0xFFFFFF, 0x1F2A1C, 0.35)
                }
            }
        }
        return out
    }

    /**
     * Where the hills are lit from, degrees: the side the sun was on, but always from the top half of the
     * map. Lit from below, the eye takes hills for valleys.
     */
    fun hillLight(sunAz: Double): Double {
        val az = ((sunAz % 360) + 360) % 360
        return if (az <= 180) az.coerceIn(25.0, 70.0) else min(az, 335.0).coerceAtLeast(290.0)
    }
}
