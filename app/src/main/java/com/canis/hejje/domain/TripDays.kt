package com.canis.hejje.domain

import java.time.LocalDate
import java.time.ZoneId

/** What one day had of a trip: its distance, and its time on the way (what was parked is no part of it). */
data class TripDay(val day: LocalDate, val from: Long, val to: Long, val distanceM: Double, val driveMs: Long)

/** A trip over midnight, or over several days, told by day. */
object TripDays {
    /** The days [segments] were driven on, from the recorded steps themselves: together they are the whole trip. A day only parked through is none of them. */
    fun of(segments: List<Segment>, zone: ZoneId): List<TripDay> {
        val days = sortedMapOf<LocalDate, TripDay>()
        fun add(day: LocalDate, from: Long, to: Long, m: Double, ms: Long) {
            val d = days[day]
            days[day] = if (d == null) TripDay(day, from, to, m, ms) else TripDay(day, minOf(d.from, from), maxOf(d.to, to), d.distanceM + m, d.driveMs + ms)
        }
        for (s in segments) {
            val p = s.data.profile
            var from = s.start
            var i = 0
            do {
                val day = Insights.dayOf(from, zone)
                val to = minOf(s.end, midnightAfter(day, zone))
                var m = 0.0
                while (i < p.size && (s.start + i.toLong() * p.stepMs < to || to == s.end)) m += p.dist[i++]
                add(day, from, to, m, to - from)
                from = to
            } while (from < s.end)
        }
        return days.values.toList()
    }

    /** How far it went from [from] to [to], and how long it was on the way then; null where nothing was. */
    fun between(segments: List<Segment>, from: Long, to: Long): Pair<Double, Long>? {
        var m = 0.0
        var ms = 0L
        for (s in segments) {
            val p = s.data.profile
            for (i in 0 until p.size) if (s.start + i.toLong() * p.stepMs in from until to) m += p.dist[i]
            ms += (minOf(s.end, to) - maxOf(s.start, from)).coerceAtLeast(0)
        }
        return if (ms > 0) m to ms else null
    }

    fun midnightAfter(day: LocalDate, zone: ZoneId): Long = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /** Whether [from] and [to] lie on two different days. */
    fun several(from: Long, to: Long, zone: ZoneId) = Insights.dayOf(from, zone) != Insights.dayOf(to, zone)
}
