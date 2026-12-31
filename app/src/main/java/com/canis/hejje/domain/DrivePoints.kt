package com.canis.hejje.domain

import kotlin.math.max

/** A drive's route as few points with their time: where and when to ask for the weather it had. */
object DrivePoints {
    /** One route point. [d] is metres along the visible route; [piece] changes where a hidden place was cut out. */
    class Pt(val lat: Double, val lon: Double, val time: Long, val ele: Float, val piece: Int, val d: Double)

    private const val MAX_POINTS = 4000

    /** The visible route, thinned to at most a few thousand points. */
    fun points(pieces: List<List<Gpx.Point>>): List<Pt> {
        val raw = ArrayList<Pt>()
        var d = 0.0
        pieces.filter { it.size >= 2 }.forEachIndexed { k, piece ->
            piece.forEachIndexed { i, p ->
                if (i > 0) d += Geo.distance(piece[i - 1].lat, piece[i - 1].lon, p.lat, p.lon)
                raw += Pt(p.lat, p.lon, p.time, p.ele, k, d)
            }
        }
        if (raw.size < 2) return raw
        val step = max(20.0, d / MAX_POINTS)
        val out = ArrayList<Pt>()
        for ((i, p) in raw.withIndex()) {
            val last = out.lastOrNull()
            if (last == null || i == raw.lastIndex || p.piece != last.piece || p.d - last.d >= step || raw[i + 1].piece != p.piece) out += p
        }
        return out
    }
}
