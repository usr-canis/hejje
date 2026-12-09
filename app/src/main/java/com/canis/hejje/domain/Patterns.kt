package com.canis.hejje.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Patterns in the driving, worked out from the trips alone: the routes driven again and again (and the
 * best time to leave for them), time spent standing still in traffic, when the driving happens, and how
 * the last months compare. "On the road" is moving plus standing-still time; parked stops don't count.
 */
object Patterns {
    /** Trips whose ends lie this close together start or end at the same place. */
    const val SAME_PLACE_M = 300.0
    /** A route needs this many trips (in the look-back window) to count as regular. */
    const val MIN_ROUTE_TRIPS = 3
    /** How far back regular routes, traffic hours and driving times look. */
    const val LOOK_BACK_DAYS = 120L
    /** Short hops: trips under this distance. */
    const val SHORT_HOP_M = 3_000.0

    fun onRoadMs(t: TripSummary): Long = t.movingMs + t.idleMs

    // ---------------- A. Regular routes ----------------

    /** A route driven again and again, from one place to another. */
    data class Route(
        val from: String?,
        val to: String?,
        val trips: List<TripSummary>,
        /** Median time on the road, the quickest and the slowest. */
        val typicalMs: Long,
        val bestMs: Long,
        val worstMs: Long,
        val distanceM: Double,
        /** When leaving makes a real difference: the best and worst half-hours to set off. */
        val leave: LeaveTip?,
    )

    /** Leaving in the half-hour starting at [bestMinute] (minutes after midnight) takes about [bestMs]; at [worstMinute] about [worstMs]. */
    data class LeaveTip(val bestMinute: Int, val bestMs: Long, val worstMinute: Int, val worstMs: Long)

    private class Spot(var lat: Double, var lon: Double, var n: Int = 0, val names: MutableMap<String, Int> = HashMap())

    fun routes(trips: List<TripSummary>, today: LocalDate, zone: ZoneId, max: Int = 3): List<Route> =
        groups(trips, today, zone).map { (names, list) ->
            val times = list.map(::onRoadMs).sorted()
            Route(
                names.first, names.second, list.sortedByDescending { it.start },
                times[times.size / 2], times.first(), times.last(),
                list.map { it.distanceM }.sorted()[list.size / 2], leaveTip(list, zone),
            )
        }
            .sortedWith(compareByDescending<Route> { it.trips.size }.thenByDescending { it.trips.first().start })
            .take(max)

    /** The regular routes' trips (look-back window), each group with its start and end place names. */
    private fun groups(trips: List<TripSummary>, today: LocalDate, zone: ZoneId): List<Pair<Pair<String?, String?>, List<TripSummary>>> {
        val since = today.minusDays(LOOK_BACK_DAYS)
        val recent = trips.filter { Insights.dayOf(it.start, zone) >= since && it.distanceM >= 500 && onRoadMs(it) > 0 }
        // Places: trip ends grouped greedily within SAME_PLACE_M of a group's running centre.
        val spots = ArrayList<Spot>()
        fun spotOf(lat: Double, lon: Double, name: String?): Int {
            var best = -1
            var bestD = SAME_PLACE_M
            spots.forEachIndexed { i, s -> val d = Geo.distance(lat, lon, s.lat, s.lon); if (d <= bestD) { bestD = d; best = i } }
            val s = if (best >= 0) spots[best] else Spot(lat, lon).also { spots += it; best = spots.size - 1 }
            s.lat = (s.lat * s.n + lat) / (s.n + 1); s.lon = (s.lon * s.n + lon) / (s.n + 1); s.n++
            if (!name.isNullOrBlank()) s.names.merge(name, 1, Int::plus)
            return best
        }
        val keyed = recent.map { t -> Triple(spotOf(t.startLat, t.startLon, t.startPlace), spotOf(t.endLat, t.endLon, t.endPlace), t) }
        fun name(i: Int) = spots[i].names.maxByOrNull { it.value }?.key
        return keyed.filter { it.first != it.second }
            .groupBy({ it.first to it.second }, { it.third })
            .filter { it.value.size >= MIN_ROUTE_TRIPS }
            .map { (key, list) -> (name(key.first) to name(key.second)) to list }
    }

    /** The best and worst half-hours to set off, when at least two half-hours have two trips each and they differ by 3 min and 15% or more. */
    fun leaveTip(trips: List<TripSummary>, zone: ZoneId): LeaveTip? {
        val slots = trips.groupBy { t -> Instant.ofEpochMilli(t.start).atZone(zone).toLocalTime().let { (it.hour * 60 + it.minute) / 30 * 30 } }
            .filter { it.value.size >= 2 }
            .mapValues { (_, list) -> list.map(::onRoadMs).sorted().let { it[it.size / 2] } }
        if (slots.size < 2) return null
        val best = slots.minByOrNull { it.value }!!
        val worst = slots.maxByOrNull { it.value }!!
        val gain = worst.value - best.value
        if (gain < 3 * 60_000 || gain < best.value * 0.15) return null
        return LeaveTip(best.key, best.value, worst.key, worst.value)
    }

    // ---------------- B. Traffic ----------------

    data class Traffic(
        /** Standing still while driving (signals, jams), this month and last month. */
        val stillMs: Long,
        val lastStillMs: Long,
        /** Share of this month's time on the road spent standing still. */
        val stillShare: Float,
        /** Moving slower than 30 km/h this month. */
        val slowMs: Long,
        /** On the regular routes: the hour of setting off that takes longest compared with each route's usual time, and the quickest. */
        val busiest: HourDelay?,
        val calmest: HourDelay?,
    )

    /** Setting off in [hour], trips on regular routes take [ratio] times their route's usual (median) time. */
    data class HourDelay(val hour: Int, val ratio: Double)

    fun traffic(trips: List<TripSummary>, today: LocalDate, zone: ZoneId): Traffic {
        val month = YearMonth.from(today)
        val inMonth = { m: YearMonth -> trips.filter { YearMonth.from(Insights.dayOf(it.start, zone)) == m } }
        val now = inMonth(month)
        val road = now.sumOf(::onRoadMs)
        // Each trip on a regular route against that route's usual time, so short city hops and long
        // highway drives aren't compared with each other; then averaged by the hour of setting off.
        val ratios = groups(trips, today, zone).flatMap { (_, list) ->
            val usual = list.map(::onRoadMs).sorted()[list.size / 2].toDouble()
            list.map { Instant.ofEpochMilli(it.start).atZone(zone).hour to onRoadMs(it) / usual }
        }
        val byHour = ratios.groupBy({ it.first }, { it.second }).filter { it.value.size >= 3 }.map { (hour, r) -> HourDelay(hour, r.average()) }
        val spread = byHour.size >= 2 && byHour.maxOf { it.ratio } - byHour.minOf { it.ratio } >= .1
        return Traffic(
            stillMs = now.sumOf { it.idleMs },
            lastStillMs = inMonth(month.minusMonths(1)).sumOf { it.idleMs },
            stillShare = if (road > 0) now.sumOf { it.idleMs }.toFloat() / road else 0f,
            slowMs = now.sumOf { it.bandsMs.firstOrNull() ?: 0L },
            busiest = if (spread) byHour.maxByOrNull { it.ratio } else null,
            calmest = if (spread) byHour.minByOrNull { it.ratio } else null,
        )
    }

    // ---------------- C. When you drive ----------------

    data class Habits(
        /** Time on the road by day of week (Monday = 0) and hour, over the look-back window. */
        val grid: Array<LongArray>,
        val nightShare: Float,
        /** Weekdays 8-10 and 17-20. */
        val rushShare: Float,
        val typicalDistanceM: Double,
        val typicalMs: Long,
        val shortHops: Int,
        val trips: Int,
    )

    fun habits(trips: List<TripSummary>, today: LocalDate, zone: ZoneId): Habits {
        val since = today.minusDays(LOOK_BACK_DAYS)
        val recent = trips.filter { Insights.dayOf(it.start, zone) >= since }
        val grid = Array(7) { LongArray(24) }
        var total = 0L
        var night = 0.0
        var rush = 0L
        for (t in recent) {
            val road = onRoadMs(t)
            val span = (t.end - t.start).coerceAtLeast(1)
            if (road <= 0) continue
            total += road
            night += road * t.nightShare.toDouble()
            // Spread the trip's time on the road over the clock hours it spans.
            var at = t.start
            while (at < t.end) {
                val z = Instant.ofEpochMilli(at).atZone(zone)
                val next = minOf(t.end, z.withMinute(0).withSecond(0).withNano(0).plusHours(1).toInstant().toEpochMilli())
                val part = (next - at) * road / span
                grid[z.dayOfWeek.value - 1][z.hour] += part
                if (z.dayOfWeek < DayOfWeek.SATURDAY && (z.hour in 8..9 || z.hour in 17..19)) rush += part
                at = next
            }
        }
        val distances = recent.map { it.distanceM }.sorted()
        val times = recent.map(::onRoadMs).sorted()
        return Habits(
            grid = grid,
            nightShare = if (total > 0) (night / total).toFloat() else 0f,
            rushShare = if (total > 0) rush.toFloat() / total else 0f,
            typicalDistanceM = if (distances.isEmpty()) 0.0 else distances[distances.size / 2],
            typicalMs = if (times.isEmpty()) 0L else times[times.size / 2],
            shortHops = recent.count { it.distanceM < SHORT_HOP_M },
            trips = recent.size,
        )
    }

    // ---------------- E. The last months ----------------

    data class Month(val month: YearMonth, val distanceM: Double, val trips: Int, val onRoadMs: Long, val stillMs: Long)

    /** The last months, and last month up to today's day of the month, for a fair comparison with this month so far. */
    data class Months(val months: List<Month>, val lastSoFar: Month)

    /** The last [count] calendar months, oldest first, this month last. */
    fun months(trips: List<TripSummary>, today: LocalDate, zone: ZoneId, count: Int = 6): Months {
        val now = YearMonth.from(today)
        val byMonth = trips.groupBy { YearMonth.from(Insights.dayOf(it.start, zone)) }
        fun month(m: YearMonth, list: List<TripSummary>) = Month(m, list.sumOf { it.distanceM }, list.size, list.sumOf(::onRoadMs), list.sumOf { it.idleMs })
        val last = now.minusMonths(1)
        val lastSoFar = byMonth[last].orEmpty().filter { Insights.dayOf(it.start, zone).dayOfMonth <= today.dayOfMonth }
        return Months((count - 1 downTo 0).map { k -> now.minusMonths(k.toLong()).let { m -> month(m, byMonth[m].orEmpty()) } }, month(last, lastSoFar))
    }

    /** Change from [before] to [now] in whole percent; null when there is nothing to compare with. */
    fun change(now: Double, before: Double): Int? = if (before <= 0) null else ((now - before) / before * 100).roundToInt()
}
