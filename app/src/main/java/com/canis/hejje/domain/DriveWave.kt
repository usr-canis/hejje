package com.canis.hejje.domain

/** A drive as one line, in the order it went: moving, standing still, parked, and what nobody measured. */
object DriveWave {
    enum class Kind { MOVING, STANDING, PARKED, NO_GPS, UNRECORDED }

    data class Part(val kind: Kind, val ms: Long)

    /** More of one kind would only be specks: the shorter ones then belong to what is around them. */
    private const val MOST = 14

    fun of(s: TripStats, cover: Coverage? = null): List<Part> {
        class Mark(val from: Long, val to: Long, val kind: Kind)
        val real = cover?.parked(s.stops) ?: s.stops
        val marks = s.stops.filter { it.parked }.map { Mark(it.start, it.start + it.durationMs, if (it in real) Kind.PARKED else Kind.UNRECORDED) } +
            s.waits.map { Mark(it.first, it.last, Kind.STANDING) } +
            cover?.gaps.orEmpty().map { Mark(it.first, it.last, Kind.NO_GPS) }
        val kept = marks.groupBy { it.kind }.values.flatMap { of -> of.sortedByDescending { it.to - it.from }.take(MOST) }
        // Where two lie over each other, what is known least of all is said.
        val first = listOf(Kind.UNRECORDED, Kind.PARKED, Kind.NO_GPS, Kind.STANDING)
        val at = (kept.flatMap { listOf(it.from, it.to) } + s.start + s.end).filter { it in s.start..s.end }.distinct().sorted()
        val out = ArrayList<Part>()
        for ((a, b) in at.zipWithNext()) {
            val here = kept.filter { it.from <= a && it.to >= b }.map { it.kind }
            val kind = first.firstOrNull { it in here } ?: Kind.MOVING
            val last = out.lastOrNull()
            if (last?.kind == kind) out[out.size - 1] = Part(kind, last.ms + b - a) else out += Part(kind, b - a)
        }
        return out
    }

    /**
     * How wide each part is, of [room]: by its time, but wide enough to be seen. Parked time says nothing
     * about the drive's length, so each of those is as wide as [parked].
     */
    fun widths(parts: List<Part>, room: Float, parked: Float, least: Float): FloatArray {
        if (parts.isEmpty()) return FloatArray(0)
        fun off(p: Part) = p.kind == Kind.PARKED || p.kind == Kind.UNRECORDED
        val rest = parts.count(::off)
        val dots = if (rest == 0) 0f else minOf(parked, room * .4f / rest)
        val total = parts.filterNot(::off).sumOf { it.ms }.coerceAtLeast(1)
        val left = room - dots * rest
        val raw = FloatArray(parts.size) { i -> if (off(parts[i])) dots else maxOf(least, left * parts[i].ms / total) }
        val over = raw.sum() / room
        return FloatArray(raw.size) { raw[it] / over }
    }
}
