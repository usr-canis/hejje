package com.canis.hejje.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The land under a drive as satellites saw it: what grows there (NASA's yearly MODIS land cover, IGBP
 * classes) and how green it was in those 16 days (MODIS NDVI), made into a picture from above. Both come
 * as map tiles in which every colour stands for a value. A dot is about 500 m.
 */
object LandCover {
    /** Kinds of land, with their colours when bare and when lush. */
    enum class Kind(val dry: Int, val lush: Int, val evergreen: Boolean = false) {
        EVERGREEN(0x5C8650, 0x3F7443, true), DECIDUOUS(0xA89666, 0x78A55C), MIXED(0x8E925E, 0x5F9050),
        SHRUB(0xC2AE82, 0xA3B278), SAVANNA(0xBFB076, 0x8DB066), GRASS(0xDCC890, 0xB4D086), WETLAND(0xA9B38C, 0x86AE86),
        CROPS(0xE4D1A2, 0xC4D894), TOWN(0xDBD5CC, 0xD8D8CC), SNOW(0xFAFAFC, 0xFAFAFC), BARE(0xDDCBAA, 0xD6CCA8), WATER(0xA9CBE0, 0xA9CBE0),
    }

    /** The colours of the land cover tiles. */
    private val kinds = mapOf(
        0x218A21 to Kind.EVERGREEN, 0x31CC31 to Kind.EVERGREEN, 0x98CC31 to Kind.DECIDUOUS, 0x96FA96 to Kind.DECIDUOUS, 0x8DBA8D to Kind.MIXED,
        0xBA8D8D to Kind.SHRUB, 0xF5DEB3 to Kind.SHRUB, 0xDAEB9D to Kind.SAVANNA, 0xFFD500 to Kind.SAVANNA, 0xF0B967 to Kind.GRASS,
        0x4783B5 to Kind.WETLAND, 0xFAEF73 to Kind.CROPS, 0xFF0000 to Kind.TOWN, 0x999356 to Kind.CROPS, 0xFFFFFF to Kind.SNOW,
        0xBFBFBD to Kind.BARE, 0x86CAE3 to Kind.WATER,
    )

    /** The colours of the greenness tiles and their NDVI in thousandths. */
    private val greens: Map<Int, Double> = (
        "F1ECEC 0 F1ECED 5 EFE7E7 10 EFE7E8 15 ECE2E2 20 ECE2E3 25 E2D8D8 30 E2D8D9 35 E1D9D4 40 E1D9D5 45 E0DAD2 50 E0DAD3 55 " +
        "DDD5CB 60 DDD5CC 65 E5DBCD 70 E5DBCE 75 E1D2C5 80 E1D2C6 85 DFCEC1 90 DFCEC2 95 DDC9BC 100 DDC9BD 105 D7C4B3 110 D7C4B4 115 " +
        "D1C0AB 120 D1C0AC 125 CDBA9E 130 CDBA9F 135 C8B5A5 140 C8B5A6 145 C0B096 150 C0B097 155 B9AB9B 160 B9AB9C 165 B4A595 170 B4A596 175 " +
        "B09F8E 180 B09F8F 185 B09B89 190 B09B8A 195 B19883 200 B19884 205 B0957D 210 B0957E 215 B09278 220 B09279 225 AC8D73 230 AC8D74 235 " +
        "A9896E 240 A9896F 245 A58468 250 A58469 255 A18063 260 A18064 265 9D7C5E 270 9D7C5F 275 9A6E59 280 9A6E5A 285 965A46 290 965A47 295 " +
        "BFDE77 300 BFDE78 308 B0CF68 315 B0CF69 323 A7CC4B 330 A7CC4C 338 A4C63D 345 A4C63E 353 A0C030 360 A0C031 368 96BA20 375 96BA21 383 " +
        "8FB715 390 8FB716 398 87B30A 405 87B30B 413 80B005 420 80B006 428 78AD00 435 78AD01 443 6EAA00 450 6EAA01 458 64A600 465 64A601 473 " +
        "5DA300 480 5DA301 488 56A100 495 56A101 503 529800 510 529801 518 539700 525 539701 533 4E9400 540 4E9401 548 489000 555 489001 563 " +
        "438D00 570 438D01 578 3E8A00 585 3E8A01 593 398700 600 398701 610 338300 620 338301 630 2E8000 640 2E8001 650 297D00 660 297D01 670 " +
        "217800 680 217801 690 1D7500 700 1D7501 710 197300 720 197301 730 126E00 740 126E01 750 0A6900 760 0A6901 770 086700 780 086701 790 " +
        "056400 800 056401 810 006400 820 006401 830 006000 840 006001 850 005A00 860 005A01 870 005400 880 005401 890 004800 900 004801 910 " +
        "003C00 920 003C01 930 003600 940 003601 950 002400 960 002401 970 001800 980 001801 990 "
        ).trim().split(' ').chunked(2).associate { (c, v) -> c.toInt(16) to v.toInt() / 1000.0 }

    fun kind(argb: Int): Kind? = if (argb ushr 24 == 0) null else kinds[argb and 0xFFFFFF]

    /** NDVI, or null where the satellite saw none (cloud, water). */
    fun greenness(argb: Int): Double? = if (argb ushr 24 == 0) null else greens[argb and 0xFFFFFF]?.takeIf { it > 0.02 }

    /** Map tiles [x0] to [x1] and [y0] to [y1] at zoom [z]. */
    data class Area(val z: Int, val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
        val across get() = x1 - x0 + 1
        val down get() = y1 - y0 + 1
        val count get() = across * down
    }

    /** The tiles over [box], as sharp as [most] of them allow. */
    fun area(box: DriveLight.Box, most: Int): Area {
        for (z in MAX_ZOOM downTo 1) {
            val last = (1 shl z) - 1
            fun at(v: Double) = floor(v * (1 shl z)).toInt().coerceIn(0, last)
            val a = Area(z, at(x(box.west)), at(y(box.north)), at(x(box.east)), at(y(box.south)))
            if (a.count <= most) return a
        }
        return Area(0, 0, 0, 0, 0)
    }

    /** A picture over [box], rows evenly spaced on the map, north first. */
    class Picture(val width: Int, val height: Int, val argb: IntArray, val box: DriveLight.Box)

    /**
     * Draws [box] from the pixels of the tiles of [area]: [types], and [green] or null when there is no
     * measurement, which then is the usual year's [usual] (0 to 1). With [soft] its edges fade out, to
     * lie on a wider picture without a seam.
     */
    fun picture(box: DriveLight.Box, area: Area, types: IntArray, green: IntArray?, usual: Double, soft: Boolean): Picture {
        val across = area.across * TILE
        val down = area.down * TILE
        val scale = TILE * (1 shl area.z).toDouble()
        val left = x(box.west) * scale - area.x0 * TILE
        val top = y(box.north) * scale - area.y0 * TILE
        val wide = (x(box.east) - x(box.west)) * scale
        val high = (y(box.south) - y(box.north)) * scale
        val w = wide.roundToInt().coerceIn(2, MAX_SIZE)
        val h = high.roundToInt().coerceIn(2, MAX_SIZE)
        val rgb = Array(3) { FloatArray(w * h) }
        for (j in 0 until h) for (i in 0 until w) {
            val sx = (left + (i + 0.5) * wide / w).toInt().coerceIn(0, across - 1)
            val sy = (top + (j + 0.5) * high / h).toInt().coerceIn(0, down - 1)
            val kind = kind(types[sy * across + sx]) ?: Kind.WATER
            var sum = 0.0
            var n = 0
            // A little smoothing: single dots of the measurement are noisy, and clouds leave holes.
            if (green != null) for (dy in -1..1) for (dx in -1..1) {
                val px = sx + dx; val py = sy + dy
                if (px in 0 until across && py in 0 until down) greenness(green[py * across + px])?.let { sum += it; n++ }
            }
            val f = (if (n > 0) (sum / n - BARE) / (LUSH - BARE) else if (kind.evergreen) max(usual, 0.9) else usual).coerceIn(0.0, 1.0)
            for (c in 0..2) {
                val s = 16 - 8 * c
                val dry = kind.dry shr s and 255
                rgb[c][j * w + i] = (dry + ((kind.lush shr s and 255) - dry) * f).toFloat()
            }
        }
        val out = IntArray(w * h)
        val blurred = Array(3) { blur(rgb[it], w, h) }
        for (j in 0 until h) for (i in 0 until w) {
            val k = j * w + i
            val edge = min(min(i, w - 1 - i) / (w * FADE), min(j, h - 1 - j) / (h * FADE))
            val a = if (soft) (edge.coerceIn(0.0, 1.0) * 255).roundToInt() else 255
            out[k] = (a shl 24) or (blurred[0][k].roundToInt() shl 16) or (blurred[1][k].roundToInt() shl 8) or blurred[2][k].roundToInt()
        }
        return Picture(w, h, out, box)
    }

    private fun blur(v: FloatArray, w: Int, h: Int): FloatArray {
        val a = FloatArray(v.size)
        for (j in 0 until h) for (i in 0 until w) a[j * w + i] = (v[j * w + max(0, i - 1)] + 2 * v[j * w + i] + v[j * w + min(w - 1, i + 1)]) / 4
        val b = FloatArray(v.size)
        for (j in 0 until h) for (i in 0 until w) b[j * w + i] = (a[max(0, j - 1) * w + i] + 2 * a[j * w + i] + a[min(h - 1, j + 1) * w + i]) / 4
        return b
    }

    /** The year of land cover that suits a drive at [time]; the newest there is for later drives. */
    fun year(time: Long): Int = Instant.ofEpochMilli(time).atZone(ZoneOffset.UTC).year.coerceIn(2001, NEWEST_YEAR)

    /** The start of the 16 days of [time], then those before it: greenness is published some five weeks late. */
    fun periods(time: Long): List<LocalDate> {
        var day = Instant.ofEpochMilli(time).atZone(ZoneOffset.UTC).toLocalDate()
        return List(4) {
            val start = day.withDayOfYear(1 + (day.dayOfYear - 1) / 16 * 16)
            day = start.minusDays(1)
            start
        }
    }

    /** The dot of the whole world's picture at zoom [z] that a place falls on. */
    fun dot(lat: Double, lon: Double, z: Int): Pair<Int, Int> {
        val n = TILE shl z
        return floor(x(lon) * n).toInt().coerceIn(0, n - 1) to floor(y(lat) * n).toInt().coerceIn(0, n - 1)
    }

    private fun x(lon: Double) = (lon + 180) / 360
    private fun y(lat: Double) = (1 - DriveLight.merc(lat) / PI) / 2

    const val TILE = 256
    const val MAX_ZOOM = 8
    private const val NEWEST_YEAR = 2024
    private const val MAX_SIZE = 768
    private const val FADE = 0.1
    /** NDVI of land gone dry, and of land as green as it gets. */
    private const val BARE = 0.30
    private const val LUSH = 0.75
}
