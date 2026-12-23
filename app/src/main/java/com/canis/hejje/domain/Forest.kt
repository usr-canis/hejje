package com.canis.hejje.domain

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * The wild place a stretch of a drive goes through, as a soft shape: the whole tiger reserve within its
 * borders, else the wild land within [REACH_KM] of the road. It knows nothing of where animals were
 * recorded, so neither do the marks scattered in it.
 */
class Forest private constructor(val box: DriveLight.Box, private val w: Int, private val h: Int, private val cover: FloatArray, private val road: List<DriveLight.At>) {
    private val kmLat = 110.57
    private val kmLon = 111.32 * cos(Math.toRadians((box.south + box.north) / 2))

    /** How much a place belongs to it, 0 to 1. */
    fun at(lat: Double, lon: Double): Float {
        val x = (lon - box.west) / (box.east - box.west) * w - 0.5
        val y = (box.north - lat) / (box.north - box.south) * h - 0.5
        val i = floor(x).toInt(); val j = floor(y).toInt()
        fun c(a: Int, b: Int) = if (a in 0 until w && b in 0 until h) cover[b * w + a] else 0f
        val fx = (x - i).toFloat(); val fy = (y - j).toFloat()
        return (c(i, j) * (1 - fx) + c(i + 1, j) * fx) * (1 - fy) + (c(i, j + 1) * (1 - fx) + c(i + 1, j + 1) * fx) * fy
    }

    private fun km(aLat: Double, aLon: Double, bLat: Double, bLon: Double) = hypot((aLat - bLat) * kmLat, (aLon - bLon) * kmLon)

    /**
     * Loose places for [count] marks: chance ones within reach of the road but off it, apart from each other
     * and from [taken]. The same every time the trip is opened. Fewer, or none, when there is no room.
     */
    fun places(count: Int, taken: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        val chance = Random(((box.south * 1000).toInt() * 31 + (box.west * 1000).toInt()).toLong())
        val out = ArrayList<Pair<Double, Double>>()
        repeat(count) {
            var best: Pair<Double, Double>? = null
            var most = 0.0
            repeat(TRIES) {
                val near = road[chance.nextInt(road.size)]
                val lat = near.lat + (chance.nextDouble() * 2 - 1) * SCATTER_KM / kmLat
                val lon = near.lon + (chance.nextDouble() * 2 - 1) * SCATTER_KM / kmLon
                if (at(lat, lon) < 0.7f) return@repeat
                val off = road.minOf { km(lat, lon, it.lat, it.lon) }
                if (off < OFF_ROAD_KM) return@repeat
                val apart = min(off * 2, (out + taken).minOfOrNull { km(lat, lon, it.first, it.second) } ?: Double.MAX_VALUE)
                if (apart > most) { most = apart; best = lat to lon }
            }
            best?.let { out += it }
        }
        return out
    }

    companion object {
        /** Wild land this far from the road counts as the place the road goes through. */
        const val REACH_KM = 6.0
        private const val SCATTER_KM = 7.0
        private const val OFF_ROAD_KM = 0.8
        private const val TRIES = 60
        private const val DOT_KM = 0.4
        private const val MOST = 180

        /** Corners around the road of [s], so the land that far is known too. */
        fun reach(s: Wildlife.Stretch): List<Pair<Double, Double>> {
            val d = REACH_KM / 110.0 * 1.05
            return listOf(s.points.minOf { it.lat } - d, s.points.maxOf { it.lat } + d).flatMap { la -> listOf(s.points.minOf { it.lon } - d, s.points.maxOf { it.lon } + d).map { la to it } }
        }

        fun of(s: Wildlife.Stretch, reserves: List<Reserve>, kind: (Double, Double) -> LandCover.Kind?): Forest? {
            val reserve = s.reserve?.let { n -> reserves.firstOrNull { it.name == n } }
            // The road, a point every few hundred metres at most: enough to measure from.
            val road = s.points.filterIndexed { i, _ -> i % max(1, s.points.size / 120) == 0 }
            val corners = reach(s)
            val margin = 0.015
            val box = reserve?.bounds?.let { DriveLight.Box(it.south - margin, it.west - margin, it.north + margin, it.east + margin) }
                ?: DriveLight.Box(corners.minOf { it.first }, corners.minOf { it.second }, corners.maxOf { it.first }, corners.maxOf { it.second })
            val kLon = 111.32 * cos(Math.toRadians((box.south + box.north) / 2))
            val w = ceil((box.east - box.west) * kLon / DOT_KM).toInt().coerceIn(8, MOST)
            val h = ceil((box.north - box.south) * 110.57 / DOT_KM).toInt().coerceIn(8, MOST)
            val c = FloatArray(w * h) { k ->
                val lat = box.north - (k / w + 0.5) / h * (box.north - box.south)
                val lon = box.west + (k % w + 0.5) / w * (box.east - box.west)
                if (reserve != null) { if (reserve.contains(lat, lon)) 1f else 0f }
                else if (!Wildlife.wild(kind(lat, lon))) 0f
                else {
                    val off = road.minOf { hypot((it.lat - lat) * 110.57, (it.lon - lon) * kLon) }
                    ((REACH_KM - off) / 1.5).coerceIn(0.0, 1.0).toFloat()
                }
            }
            val soft = blur(blur(c, w, h), w, h)
            return if (soft.any { it > 0.5f }) Forest(box, w, h, soft, road) else null
        }

        private fun blur(v: FloatArray, w: Int, h: Int): FloatArray {
            fun pass(a: FloatArray, dx: Int, dy: Int) = FloatArray(w * h) { k ->
                var sum = 0f
                for (t in -2..2) { val x = k % w + t * dx; val y = k / w + t * dy; if (x in 0 until w && y in 0 until h) sum += a[y * w + x] }
                sum / 5
            }
            return pass(pass(v, 1, 0), 0, 1)
        }
    }
}
