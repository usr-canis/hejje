package com.canis.hejje.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class PeriodKind { WEEK, MONTH, YEAR, ALL }

/** A calendar period, [from]..[to] inclusive; [back] counts periods before the current one. */
data class Period(val kind: PeriodKind, val from: LocalDate, val to: LocalDate, val back: Int) {
    operator fun contains(day: LocalDate) = day >= from && day <= to

    companion object {
        fun of(kind: PeriodKind, today: LocalDate, back: Int, firstDay: LocalDate?): Period = when (kind) {
            PeriodKind.WEEK -> Insights.weekStart(today).minusWeeks(back.toLong()).let { Period(kind, it, it.plusDays(6), back) }
            PeriodKind.MONTH -> today.withDayOfMonth(1).minusMonths(back.toLong()).let { Period(kind, it, it.plusMonths(1).minusDays(1), back) }
            PeriodKind.YEAR -> today.withDayOfYear(1).minusYears(back.toLong()).let { Period(kind, it, it.plusYears(1).minusDays(1), back) }
            PeriodKind.ALL -> Period(kind, minOf(firstDay ?: today, today), today, 0)
        }
    }
}

/** One bar of the overview chart: the distance driven [from]..[to], each day with what was driven on it. */
data class Bucket(val from: LocalDate, val to: LocalDate, val distanceM: Double)

/** How a list of parts of a whole is told: any number of them, and no crowd of slivers. */
object Parts {
    /**
     * How many of [values], the largest first, stand for themselves; what is left are together "others". Left are those under a 50th of the
     * whole that are also small beside the largest: of many even parts each is told. One alone is never "others".
     */
    fun alone(values: List<Double>): Int {
        val total = values.sum()
        val n = values.indexOfFirst { it < total / 50 && it < values.first() / 10 }
        return if (n < 0 || values.size - n < 2) values.size else n
    }
}

/** Places or tags: a name, the trips, and their distance. */
data class Group(val name: String, val ids: List<Long>, val distanceM: Double)

/** The figures of a period. A trip counts whole in the period it began in; the bars and the days driven go by each day itself. */
data class PeriodInsights(
    val period: Period,
    val totals: Totals,
    /** The same stretch of the period before: up to the same day while this one is still running. Null for all time. */
    val previous: Totals?,
    val buckets: List<Bucket>,
    val longest: TripSummary?,
    val topSpeed: TripSummary?,
    val highest: TripSummary?,
    /** On how many of the period's [days] so far something was driven. */
    val daysDriven: Int,
    val days: Int,
    val nightShare: Float,
    /** Share of driving time on weekdays 08-11 and 17-21. */
    val rushShare: Float,
    val idleMs: Long,
    val bandsMs: LongArray,
    /** Whose speed bands [bandsMs] uses (motor vehicles, or bicycles when the period has only those). */
    val bandsKind: VehicleKind = VehicleKind.CAR,
    /** The speed held longest across the period's trips, m/s; NaN with too little driving. */
    val cruising: Float,
    /** Hard accelerations and brakings, and the distance on which they could have been seen. */
    val hard: Int,
    val hardM: Double,
    val places: List<Group>,
    /** By tag; trips with several tags are a group of their own ("Commute + Work"), so that together they are the whole. */
    val tags: List<Group>,
    /** The trips whose place has no name, and those without a tag; null where there are none. */
    val noPlace: Group?,
    val noTag: Group?,
    /** Typical (median) distance driven ÷ straight line of the period's trips of 1 km or more. */
    val circuity: Double?,
    val mostWinding: TripSummary?,
)

object Periods {
    val RUSH_HOURS = listOf(8..10, 17..20)

    fun compute(all: List<TripSummary>, period: Period, today: LocalDate, zone: ZoneId, /** The time of day the period has come to. */ clock: LocalTime = LocalTime.MAX): PeriodInsights {
        val day = { t: TripSummary -> Insights.dayOf(t.start, zone) }
        val trips = all.filter { day(it) in period }
        val previous = previousRange(period, today)?.let { (a, b) ->
            // While it runs, the last day counts up to the same time of day: the evening is still to come today as well.
            val same = if (today in period) a.plusDays(ChronoUnit.DAYS.between(period.from, today)) else null
            Insights.totals(all.filter { t -> day(t).let { it in a..b && (it != same || Instant.ofEpochMilli(t.start).atZone(zone).toLocalTime() <= clock) } })
        }
        val daily = Insights.daily(all, zone).filterKeys { it in period }
        val until = minOf(period.to, today)

        // Speed bands only add up across trips that share them: motor vehicles, or else bicycles.
        val bandsKind = if (trips.isEmpty() || trips.any { it.kind.motorised }) VehicleKind.CAR else VehicleKind.BICYCLE
        val bands = LongArray(bandsKind.bandsKmh.size + 1)
        trips.filter { it.kind.bandsKmh.contentEquals(bandsKind.bandsKmh) }
            .forEach { t -> t.bandsMs?.forEachIndexed { i, v -> if (i < bands.size) bands[i] += v } }
        val moving = trips.sumOf { it.movingMs }.coerceAtLeast(1)
        val driven = trips.sumOf { t -> t.parts.sumOf { it.last - it.first } }.coerceAtLeast(1)
        // Hard braking depends on the vehicle: trips whose vehicle is not set yet are left out, and those where nobody could have seen one.
        val told = trips.filter { it.vehicleId != Vehicle.UNSET_ID && it.hardEvents != null }
        val circuities = trips.filter { it.distanceM >= 1_000 }.mapNotNull { it.circuity }.sorted()
        fun groups(of: (TripSummary) -> List<String>) = trips.flatMap { t -> of(t).map { it to t } }.groupBy({ it.first }, { it.second })
            .map { (name, list) -> Group(name, list.map { it.id }, list.sumOf { it.distanceM }) }
            .sortedWith(compareByDescending<Group> { it.ids.size }.thenByDescending { it.distanceM })

        fun rest(of: (TripSummary) -> Boolean) = trips.filter(of).takeIf { it.isNotEmpty() }?.let { l -> Group("", l.map { it.id }, l.sumOf { it.distanceM }) }

        return PeriodInsights(
            period = period,
            totals = Insights.totals(trips),
            previous = previous,
            buckets = buckets(period, daily),
            longest = trips.maxByOrNull { it.distanceM },
            topSpeed = trips.maxByOrNull { it.maxSpeed },
            highest = trips.filter { it.altMax != null }.maxByOrNull { it.altMax!! },
            daysDriven = daily.count { it.value > 0 && it.key <= until },
            days = (ChronoUnit.DAYS.between(period.from, until) + 1).toInt().coerceAtLeast(0),
            nightShare = (trips.sumOf { it.nightShare.toDouble() * it.movingMs } / moving).toFloat(),
            rushShare = (trips.sumOf { rushMs(it, zone) }.toDouble() / driven).toFloat(),
            idleMs = trips.sumOf { it.idleMs },
            bandsMs = bands,
            bandsKind = bandsKind,
            cruising = cruising(trips),
            hard = told.sumOf { it.hardEvents!! },
            hardM = told.sumOf { it.distanceM },
            places = groups { listOfNotNull(it.endPlace?.takeIf(String::isNotBlank)) },
            tags = groups { t -> listOfNotNull(t.tags.sorted().joinToString(" + ").ifEmpty { null }) },
            noPlace = rest { it.endPlace.isNullOrBlank() },
            noTag = rest { it.tags.isEmpty() },
            circuity = if (circuities.isEmpty()) null else (circuities[(circuities.size - 1) / 2] + circuities[circuities.size / 2]) / 2,
            mostWinding = trips.filter { it.distanceM >= 2_000 && (it.twistiness ?: 0.0) >= RouteShape.STRAIGHT_MAX }.maxByOrNull { it.twistiness!! },
        )
    }

    /**
     * What a period is compared with: the period before, cut to as many days as have passed when
     * this one is still running, so a half-done month is not compared with a whole one.
     */
    fun previousRange(p: Period, today: LocalDate): Pair<LocalDate, LocalDate>? {
        val prevFrom = when (p.kind) {
            PeriodKind.WEEK -> p.from.minusWeeks(1)
            PeriodKind.MONTH -> p.from.minusMonths(1)
            PeriodKind.YEAR -> p.from.minusYears(1)
            PeriodKind.ALL -> return null
        }
        val prevTo = p.from.minusDays(1)
        if (today !in p) return prevFrom to prevTo
        val elapsed = ChronoUnit.DAYS.between(p.from, today)
        return prevFrom to minOf(prevTo, prevFrom.plusDays(elapsed))
    }

    private fun buckets(p: Period, byDay: Map<LocalDate, Double>): List<Bucket> {
        fun sum(a: LocalDate, b: LocalDate) = byDay.entries.filter { it.key >= a && it.key <= b }.sumOf { it.value }
        val months = ChronoUnit.MONTHS.between(p.from.withDayOfMonth(1), p.to.withDayOfMonth(1)).toInt() + 1
        return when {
            p.kind == PeriodKind.WEEK || p.kind == PeriodKind.MONTH ->
                generateSequence(p.from) { it.plusDays(1) }.takeWhile { it <= p.to }.map { Bucket(it, it, byDay[it] ?: 0.0) }.toList()
            p.kind == PeriodKind.YEAR || months <= 12 ->
                (0 until months).map { i -> p.from.withDayOfMonth(1).plusMonths(i.toLong()).let { m -> Bucket(m, m.plusMonths(1).minusDays(1), sum(m, m.plusMonths(1).minusDays(1))) } }
            else -> (p.from.year..p.to.year).map { y -> LocalDate.of(y, 1, 1).let { a -> Bucket(a, a.plusYears(1).minusDays(1), sum(a, a.plusYears(1).minusDays(1))) } }
        }
    }

    /** How much of a trip fell in weekday rush hours, ms. A night parked on the way is no part of it. */
    fun rushMs(t: TripSummary, zone: ZoneId): Long {
        var total = 0L
        var day = Insights.dayOf(t.start, zone)
        val last = Insights.dayOf(t.end, zone)
        while (day <= last) {
            if (day.dayOfWeek != DayOfWeek.SATURDAY && day.dayOfWeek != DayOfWeek.SUNDAY) {
                for (h in RUSH_HOURS) {
                    val a = day.atTime(h.first, 0).atZone(zone).toInstant().toEpochMilli()
                    val b = day.atTime(h.last + 1, 0).atZone(zone).toInstant().toEpochMilli()
                    for (p in t.parts) total += (minOf(b, p.last) - maxOf(a, p.first)).coerceAtLeast(0)
                }
            }
            day = day.plusDays(1)
        }
        return total
    }

    /**
     * The cruising speed most of the moving time went at. The trips without one count too: where they are most of the driving,
     * the period has none either.
     */
    private fun cruising(trips: List<TripSummary>): Float {
        val steps = LongArray(400 / StatsCalculator.CRUISE_STEP_KMH)
        for (t in trips) {
            val c = t.cruising ?: continue
            if (c.isNaN()) continue
            val i = ((c * 3.6f) / StatsCalculator.CRUISE_STEP_KMH).toInt().coerceIn(0, steps.size - 1)
            steps[i] += t.movingMs
        }
        return StatsCalculator.cruising(steps, trips.sumOf { it.movingMs })
    }
}
