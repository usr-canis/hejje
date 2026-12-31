package com.canis.hejje.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class TripSummary(
    val id: Long,
    val start: Long,
    val end: Long,
    val distanceM: Double,
    val movingMs: Long,
    val maxSpeed: Float,
    val endPlace: String? = null,
    val tags: List<String> = emptyList(),
    val circuity: Double? = null,
    val twistiness: Double? = null,
    val altMax: Float? = null,
    val nightShare: Float = 0f,
    val idleMs: Long = 0,
    val bandsMs: List<Long>? = null,
    val cruising: Float? = null,
    /** Hard brakings and accelerations; null where nobody could have seen one. */
    val hardEvents: Int? = 0,
    val vehicleId: Long = Vehicle.FIRST_ID,
    val kind: VehicleKind = VehicleKind.CAR,
    val passenger: Boolean = false,
    /** From when to when it was on the way; what lies between was parked. */
    val parts: List<LongRange> = listOf(start..end),
    /** What each of its days had, where it was driven on more than one; empty: all of it on the day it began. */
    val days: List<TripDay> = emptyList(),
) {
    /** How far it went on each of its days. */
    fun byDay(zone: ZoneId): List<Pair<LocalDate, Double>> = if (days.isEmpty()) listOf(Insights.dayOf(start, zone) to distanceM) else days.map { it.day to it.distanceM }
}

data class Totals(val trips: Int = 0, val distanceM: Double = 0.0, val movingMs: Long = 0, val durationMs: Long = 0)

object Insights {
    /** Weeks start on Monday. */
    fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** How far was driven on each day. A trip over several days is on each of them with what it drove there. */
    fun daily(trips: List<TripSummary>, zone: ZoneId): Map<LocalDate, Double> = HashMap<LocalDate, Double>().apply { for (t in trips) for ((d, m) in t.byDay(zone)) merge(d, m, Double::plus) }

    fun dayOf(epochMs: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

    fun totals(trips: List<TripSummary>): Totals = Totals(
        trips.size, trips.sumOf { it.distanceM }, trips.sumOf { it.movingMs }, trips.sumOf { it.end - it.start },
    )
}
