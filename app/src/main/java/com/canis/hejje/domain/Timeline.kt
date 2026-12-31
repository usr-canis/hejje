package com.canis.hejje.domain

import java.time.LocalDate
import java.time.ZoneId

/** One line of a trip's timeline. */
sealed interface TimelineEntry {
    /**
     * A place in the drive: where it started, a stop, or where it ended. [durationMs] is how long a
     * stop lasted.
     */
    data class Point(val kind: Kind, val time: Long, val lat: Double, val lon: Double, val durationMs: Long = 0) : TimelineEntry

    /** A new day begins here, on a trip over more than one: how far it went on [day] and how long that took, with its line on the map. */
    class Day(val day: LocalDate, val time: Long, val distanceM: Double, val driveMs: Long, val lat: DoubleArray, val lon: DoubleArray) : TimelineEntry

    /** The driving between two points, with its own numbers and its line on the map. */
    class Leg(
        val start: Long,
        val end: Long,
        val distanceM: Double,
        val movingMs: Long,
        val avgSpeed: Float,
        val maxSpeed: Float,
        val circuity: Double,
        val lat: DoubleArray,
        val lon: DoubleArray,
    ) : TimelineEntry

    /** When it is, or begins. */
    val at: Long get() = when (this) { is Point -> time; is Leg -> start; is Day -> time }

    enum class Kind {
        START,

        /** The phone disconnected from the car (engine off) and later connected again. */
        PARKED,

        /** The next part begins elsewhere: the vehicle was driven, and nothing recorded it. */
        UNRECORDED,
        END,
    }
}

/**
 * A trip told in order: start, each leg, each parked stop (the phone disconnected from the car),
 * end. Standing still with the car still connected (traffic, signals) stays part of the leg. On a trip
 * over several days each day has its heading, and a leg over midnight is two.
 */
object Timeline {
    private const val MIN_LEG_M = 20.0

    fun of(segments: List<Segment>, stops: List<Stop>, zone: ZoneId = ZoneId.systemDefault()): List<TimelineEntry> {
        val segs = segments.sortedBy { it.start }.filter { it.data.route.size > 0 }
        if (segs.isEmpty()) return emptyList()
        val first = segs.first().data.route
        // The trip ends with the segment that ends last (one can lie inside another).
        val lastSeg = segs.maxBy { it.end }
        val last = lastSeg.data.route
        val days = TripDays.of(segs, zone).takeIf { it.size > 1 }.orEmpty().associateBy { it.day }
        val out = ArrayList<TimelineEntry>()
        var told: LocalDate? = null
        fun add(at: Long, e: TimelineEntry) {
            val day = Insights.dayOf(at, zone)
            days[day]?.takeIf { told == null || day > told!! }?.let { d ->
                val part = TripEditor.trim(segs, d.from, d.to)
                out += TimelineEntry.Day(d.day, d.from, d.distanceM, d.driveMs, part.flatMap { it.data.route.lat.asList() }.toDoubleArray(), part.flatMap { it.data.route.lon.asList() }.toDoubleArray())
                told = d.day
            }
            out += e
        }
        fun legs(from: Long, to: Long) {
            var a = from
            while (a < to) {
                val b = if (days.isEmpty()) to else minOf(to, TripDays.midnightAfter(Insights.dayOf(a, zone), zone))
                leg(segs, a, b)?.let { add(a, it) }
                a = b
            }
        }
        add(segs.first().start, TimelineEntry.Point(TimelineEntry.Kind.START, segs.first().start, first.lat[0], first.lon[0]))
        val unrecorded = Coverage.unrecorded(segs)
        var legStart = segs.first().start
        for (stop in stops.filter { it.parked }.sortedBy { it.start }) {
            legs(legStart, stop.start)
            // Parked on the stroke of midnight still belongs to the day driven.
            out += TimelineEntry.Point(if (stop.start in unrecorded) TimelineEntry.Kind.UNRECORDED else TimelineEntry.Kind.PARKED, stop.start, stop.lat, stop.lon, stop.durationMs)
            legStart = stop.start + stop.durationMs
        }
        legs(legStart, lastSeg.end)
        out += TimelineEntry.Point(TimelineEntry.Kind.END, lastSeg.end, last.lat[last.size - 1], last.lon[last.size - 1])
        return out
    }

    private fun leg(segments: List<Segment>, from: Long, to: Long): TimelineEntry.Leg? {
        if (to <= from) return null
        val part = TripEditor.trim(segments, from, to)
        if (part.isEmpty()) return null
        val s = StatsCalculator.compute(part)
        if (s.distanceM < MIN_LEG_M) return null
        val lat = part.flatMap { it.data.route.lat.asList() }.toDoubleArray()
        val lon = part.flatMap { it.data.route.lon.asList() }.toDoubleArray()
        return TimelineEntry.Leg(from, to, s.distanceM, s.movingMs, s.avgMovingSpeed, s.maxSpeed, s.shape.circuity, lat, lon)
    }
}
