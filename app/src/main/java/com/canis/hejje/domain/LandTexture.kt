package com.canis.hejje.domain

import java.util.Random
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What grows on the land, seen from close above, as light and shade only: the colour comes from the land
 * under it. Each is an ARGB picture that repeats without a seam. Drawn to suit the kind of land, not
 * from where single trees or furrows are.
 */
object LandTexture {
    enum class Kind { TREES, BUSHES, GRASS, FIELDS }

    private const val DARK = 0x18241A
    private const val LIGHT = 0xFFFFF0

    fun of(kind: Kind, size: Int): IntArray {
        val out = IntArray(size * size)
        val r = Random(7)
        when (kind) {
            Kind.TREES -> crowns(out, size, r, 900, 1.9, 2.7)
            Kind.BUSHES -> crowns(out, size, r, 170, 1.2, 1.7)
            Kind.GRASS -> repeat(520) {
                val x = r.nextInt(size); val y = r.nextInt(size)
                val a = shade((r.nextDouble() - 0.55) * 0.4)
                for (k in 0..(1 + r.nextInt(3)) * size / 128) out[(y + k) % size * size + (x + k / 3) % size] = a
            }
            Kind.FIELDS -> fields(out, size, r, 0, 0, size, size)
        }
        return out
    }

    /** Lighter (above 0) or darker (below 0). */
    private fun shade(v: Double): Int {
        val a = (kotlin.math.abs(v) * 255).roundToInt().coerceIn(0, 255)
        return (a shl 24) or if (v >= 0) LIGHT else DARK
    }

    /** Round tops lit from the top of the map, each with its shadow below. */
    private fun crowns(out: IntArray, size: Int, r: Random, n: Int, least: Double, more: Double) {
        val unit = size / 128.0
        repeat(n) {
            val cx = r.nextInt(size); val cy = r.nextInt(size)
            val rad = (least + r.nextDouble() * more) * unit
            val own = (r.nextDouble() - 0.5) * 0.18
            val reach = (rad * 1.6).toInt() + 1
            for (dy in -reach..reach) for (dx in -reach..reach) {
                val at = Math.floorMod(cy + dy, size) * size + Math.floorMod(cx + dx, size)
                val d = sqrt((dx * dx + dy * dy).toDouble()) / rad
                val under = sqrt((dx - rad * 0.25) * (dx - rad * 0.25) + (dy - rad * 0.45) * (dy - rad * 0.45)) / rad
                if (d <= 1) out[at] = shade(own + 0.12 - 0.24 * (d * d) - 0.14 * dy / rad) else if (under <= 1.05) out[at] = shade(-0.2)
            }
        }
    }

    /** A patchwork: each field a little lighter or darker, with its furrows and a hedge around it. */
    private fun fields(out: IntArray, size: Int, r: Random, x: Int, y: Int, w: Int, h: Int) {
        val least = size / 7
        if (maxOf(w, h) > size / 3 || (maxOf(w, h) > least * 2 && r.nextInt(3) > 0)) {
            val part = 0.35 + r.nextDouble() * 0.3
            if (w >= h) {
                val a = (w * part).toInt()
                fields(out, size, r, x, y, a, h); fields(out, size, r, x + a, y, w - a, h)
            } else {
                val a = (h * part).toInt()
                fields(out, size, r, x, y, w, a); fields(out, size, r, x, y + a, w, h - a)
            }
            return
        }
        val tone = (r.nextDouble() - 0.5) * 0.2
        val upright = r.nextBoolean()
        val every = (3 + r.nextInt(2)) * size / 128
        for (j in 0 until h) for (i in 0 until w) {
            val furrow = (if (upright) i else j) % every < every / 2
            out[(y + j) * size + x + i] = shade(if (i < size / 128 || j < size / 128) -0.24 else tone + if (furrow) -0.04 else 0.03)
        }
    }
}
