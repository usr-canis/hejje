package com.canis.hejje.domain

import com.canis.hejje.ui.components.dayShades
import com.canis.hejje.ui.components.nearestDay
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A trip over several days: each day has what was driven on it, and is named. */
class TripDaysTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val friday = LocalDate.of(2026, 12, 25)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private fun drive(from: Long, minutes: Int, v: Float = 15f, after: DriveSim? = null) =
        (if (after == null) DriveSim(t = from) else DriveSim(t = from, lat = after.lat, lon = after.lon)).drive(minutes * 60, v)

    /** Friday 23:40 to Saturday 00:20, parked all Sunday, and Monday morning. */
    private val trip = drive(at(friday, 23, 40), 40).let { a ->
        val b = drive(at(friday.plusDays(1), 8), 30, after = a)
        listOf(a, b, drive(at(friday.plusDays(3), 9), 20, after = b)).map { it.segment() }
    }
    private val stats = StatsCalculator.compute(trip)

    @Test fun eachDayHasWhatWasDrivenOnIt_andTogetherTheyAreTheTrip() {
        val days = TripDays.of(trip, zone)
        assertEquals("a day only parked through is none", listOf(friday, friday.plusDays(1), friday.plusDays(3)), days.map { it.day })
        assertEquals(stats.distanceM, days.sumOf { it.distanceM }, 0.01)
        assertEquals(trip.sumOf { it.end - it.start }, days.sumOf { it.driveMs })
        assertEquals(20 * 60_000.0, days[0].driveMs.toDouble(), 5_000.0)
        assertEquals("cut at midnight, by the recorded steps", 20 * 60 * 15.0, days[0].distanceM, 200.0)
        assertEquals(at(friday.plusDays(1), 0), days[1].from)
        assertEquals(50 * 60 * 15.0, days[1].distanceM, 300.0)
        assertEquals(1, TripDays.of(listOf(drive(at(friday, 9), 10).segment()), zone).size)
        // A part of it, and nothing where nothing was driven.
        assertEquals(days[2].distanceM, TripDays.between(trip, days[2].from, days[2].to)!!.first, 1.0)
        assertNull(TripDays.between(trip, at(friday.plusDays(2), 0), at(friday.plusDays(3), 0)))
    }

    @Test fun theTimeline_namesEachDay_andCutsALegAtMidnight() {
        val entries = Timeline.of(trip, stats.stops, zone)
        val kinds = entries.map { when (it) { is TimelineEntry.Point -> it.kind.name; is TimelineEntry.Leg -> "LEG"; is TimelineEntry.Day -> it.day.dayOfWeek.name } }
        assertEquals(listOf("FRIDAY", "START", "LEG", "SATURDAY", "LEG", "PARKED", "LEG", "PARKED", "MONDAY", "LEG", "END"), kinds)
        val legs = entries.filterIsInstance<TimelineEntry.Leg>()
        assertEquals(at(friday.plusDays(1), 0), legs[0].end); assertEquals(legs[0].end, legs[1].start)
        val saturday = entries.filterIsInstance<TimelineEntry.Day>()[1]
        assertEquals(TripDays.of(trip, zone)[1].distanceM, saturday.distanceM, 0.0)
        assertTrue("it has its line on the map", saturday.lat.size > 10)
        // On one day there is no heading.
        val one = listOf(drive(at(friday, 9), 10).segment())
        assertTrue(Timeline.of(one, emptyList(), zone).none { it is TimelineEntry.Day })
    }

    @Test fun bothDatesAreSaid_whereTheDayChanges() {
        val f = Formatter(false, locale = Locale.UK)
        val now = at(LocalDate.of(2026, 12, 31), 12)
        assertEquals("06:00 – 20:00", f.span(at(friday, 6), at(friday, 20), zone, now))
        assertEquals("06:00 – Sun, 27 Dec 20:00", f.span(at(friday, 6), at(friday.plusDays(2), 20), zone, now))
        assertEquals("Fri, 25 Dec  ·  06:00 – 20:00", f.daySpan(at(friday, 6), at(friday, 20), zone, now))
        assertEquals("Fri, 25 Dec 06:00 – Sun, 27 Dec 20:00", f.daySpan(at(friday, 6), at(friday.plusDays(2), 20), zone, now))
        assertEquals("Fri, 25 Dec 2026 06:00 – Sun, 27 Dec 2026 20:00", f.dateSpan(at(friday, 6), at(friday.plusDays(2), 20), zone))
        assertEquals("14:05", f.timeIn(at(friday, 14, 5), at(friday, 6), at(friday, 20), zone))
        assertEquals("Sat 14:05", f.timeIn(at(friday.plusDays(1), 14, 5), at(friday, 6), at(friday.plusDays(2), 20), zone))
        assertEquals("26 Dec 14:05", f.timeIn(at(friday.plusDays(1), 14, 5), at(friday, 6), at(friday.plusDays(9), 20), zone))
    }

    private fun summary(id: Long, from: Long, to: Long, km: Double, days: List<TripDay> = emptyList()) = TripSummary(id, from, to, km * 1000, 3_600_000, 20f, days = days)

    @Test fun theCalendar_theBarsAndTheDaysDriven_goByEachDay_theTripIsCountedOnce() {
        val sunday = friday.plusDays(2)
        val long = summary(1, at(friday, 6), at(sunday, 20), 900.0, listOf(friday to 300.0, friday.plusDays(1) to 412.0, sunday to 188.0).map { (d, km) -> TripDay(d, at(d, 6), at(d, 20), km * 1000, 3_600_000) })
        val short = summary(2, at(friday.plusDays(3), 9), at(friday.plusDays(3), 10), 20.0)
        val all = listOf(long, short)
        val daily = Insights.daily(all, zone)
        assertEquals(412_000.0, daily[friday.plusDays(1)]!!, 0.0)
        assertEquals(all.sumOf { it.distanceM }, daily.values.sum(), 0.01)
        val today = LocalDate.of(2026, 12, 29)
        val month = Periods.compute(all, Period.of(PeriodKind.MONTH, today, 0, null), today, zone)
        assertEquals(2, month.totals.trips)
        assertEquals("26 December has a bar", 412_000.0, month.buckets[25].distanceM, 0.0)
        assertEquals(4, month.daysDriven); assertEquals("so far", 29, month.days)
        val week = Periods.compute(all, Period.of(PeriodKind.WEEK, today, 1, null), today, zone)
        assertEquals(3, week.daysDriven); assertEquals("a week that is over", 7, week.days)
    }

    @Test fun aTripIsFoundByEachOfItsDays() {
        val trips = listOf(SearchTrip(1, at(friday, 6), 900_000.0, "Home", "Goa", end = at(friday.plusDays(2), 20)), SearchTrip(2, at(friday, 9), 9_000.0, "Home", "Office", end = at(friday, 10)))
        fun find(q: String) = TripSearch.search(TripSearch.parse(q, LocalDate.of(2026, 12, 31), false), trips, zone).map { it.id }
        assertEquals(listOf(1L), find("saturday"))
        assertEquals(setOf(1L, 2L), find("friday").toSet())
        assertEquals(listOf(1L), find("26 december"))
        assertEquals(listOf(1L), find("weekend"))
    }

    @Test fun oneVeryLongDay_leavesTheOtherShadesApart_andATapBesideADayOpensIt() {
        val daily = mapOf(friday to 8.0, friday.plusDays(1) to 12.0, friday.plusDays(2) to 30.0, friday.plusDays(3) to 1_400.0, friday.plusDays(4) to 0.0)
        assertEquals(listOf(.5f, .75f, 1f, 1f).size, dayShades(daily).size)
        assertEquals(listOf(.25f, .5f, .75f, 1f), dayShades(daily).toSortedMap().values.map { minOf(1f, it) })
        assertEquals("all the same: one shade", 1, dayShades(mapOf(friday to 5.0, friday.plusDays(1) to 5.0)).values.toSet().size)
        val today = LocalDate.of(2026, 12, 31); val one = mapOf(friday to 5.0)
        val beside = friday.minusDays(1)
        assertEquals("the edge towards it", friday, nearestDay(beside, 0f, .4f, one, today))
        assertEquals("itself, where it was driven", friday, nearestDay(friday, .4f, .4f, one, today))
        assertEquals("the week after, same day", friday, nearestDay(friday.minusDays(7), .4f, 0f, one, today))
        assertEquals("nothing near", friday.minusDays(10), nearestDay(friday.minusDays(10), .4f, 0f, one, today))
        // Sunday is at the bottom of its column and Monday at the top of the next: they do not touch.
        assertEquals(friday.plusDays(3), nearestDay(friday.plusDays(3), 0f, -.4f, mapOf(friday.plusDays(2) to 5.0), today))
    }
}
