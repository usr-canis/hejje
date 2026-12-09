package com.canis.hejje.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Regular routes, the best time to leave, traffic, driving times and the last months, from plain trip summaries. */
class PatternsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 9)   // a Wednesday
    private val min = 60_000L
    private var id = 1L

    private fun at(day: LocalDate, time: String) = ZonedDateTime.of(day, LocalTime.parse(time), zone).toInstant().toEpochMilli()

    private fun trip(start: Long, movingMin: Int, idleMin: Int, km: Double, from: Pair<Double, Double>, to: Pair<Double, Double>, fromName: String? = null, toName: String? = null, night: Float = 0f) =
        TripSummary(
            id++, start, start + (movingMin + idleMin) * min, km * 1000, movingMin * min, 15f, toName,
            idleMs = idleMin * min, bandsMs = listOf(movingMin * min / 2, movingMin * min / 2, 0, 0, 0), nightShare = night,
            startLat = from.first, startLon = from.second, endLat = to.first, endLon = to.second, startPlace = fromName,
        )

    private val home = 12.9716 to 77.5946
    private val office = 12.9900 to 77.6100
    private val homeish = 12.9725 to 77.5952   // ~120 m from home: the same place

    @Test fun routes_findsTheCommuteAndTheBestTimeToLeave() {
        val trips = ArrayList<TripSummary>()
        // Ten weekday commutes: early ones take 25 min, late ones 45 min (20 min standing still).
        for (k in 1..10) {
            val day = today.minusDays(k.toLong())
            val early = k % 2 == 0
            trips += trip(at(day, if (early) "07:40" else "09:10"), 25, if (early) 0 else 20, 9.0, if (k == 3) homeish else home, office, "Home", "Office")
        }
        trips += trip(at(today.minusDays(2), "18:30"), 30, 5, 9.2, office, home, "Office", "Home")   // only once: not regular
        val routes = Patterns.routes(trips, today, zone)
        assertEquals(1, routes.size)
        val r = routes[0]
        assertEquals("Home", r.from); assertEquals("Office", r.to); assertEquals(10, r.trips.size)
        assertEquals(25 * min, r.bestMs); assertEquals(45 * min, r.worstMs)
        val tip = assertNotNull(r.leave).let { r.leave!! }
        assertEquals(7 * 60 + 30, tip.bestMinute); assertEquals(25 * min, tip.bestMs)
        assertEquals(9 * 60, tip.worstMinute); assertEquals(45 * min, tip.worstMs)
    }

    @Test fun leaveTip_onlyWhenItMatters() {
        val same = (1..6).map { k -> trip(at(today.minusDays(k.toLong()), if (k % 2 == 0) "07:40" else "09:10"), 25, if (k % 2 == 0) 0 else 1, 9.0, home, office) }
        assertNull("a minute's difference isn't worth a tip", Patterns.leaveTip(same, zone))
        val oneSlot = (1..4).map { k -> trip(at(today.minusDays(k.toLong()), "08:05"), 25, k, 9.0, home, office) }
        assertNull("one half-hour only", Patterns.leaveTip(oneSlot, zone))
    }

    @Test fun routes_ignoresOldTripsAndRoundTrips() {
        val old = (1..5).map { k -> trip(at(today.minusDays(200L + k), "08:00"), 20, 0, 9.0, home, office) }
        val loops = (1..5).map { k -> trip(at(today.minusDays(k.toLong()), "17:00"), 20, 0, 6.0, home, homeish) }
        assertTrue(Patterns.routes(old + loops, today, zone).isEmpty())
    }

    @Test fun traffic_sumsStandingStillAndFindsTheSlowHours() {
        val trips = ArrayList<TripSummary>()
        for (k in 0..5) {
            // To the office: 20 min at 07:10, 30 min at 08:40. Home in the evening: 40 min, always.
            trips += trip(at(today.minusDays(k.toLong()), if (k % 2 == 0) "07:10" else "08:40"), 20, if (k % 2 == 0) 0 else 10, 12.0, home, office)
            trips += trip(at(today.minusDays(k.toLong()), "18:10"), 20, 20, 12.0, office, home)
        }
        trips += trip(at(today.minusMonths(1).withDayOfMonth(15), "12:00"), 30, 10, 20.0, home, office)
        val t = Patterns.traffic(trips, today, zone)
        assertEquals(6 * 20 * min + 3 * 10 * min, t.stillMs)
        assertEquals(10 * min, t.lastStillMs)
        assertEquals(150f / (6 * 20 * 2 + 150), t.stillShare, 1e-4f)
        assertEquals(12 * 10 * min, t.slowMs)
        // Usual time to the office is 30 min (median of 20, 20, 20, 30, 30, 30 is the upper middle): 08:40 is "usual", 07:10 a third quicker.
        assertEquals(7, t.calmest!!.hour); assertEquals(2.0 / 3, t.calmest!!.ratio, 1e-6)
        assertTrue(t.busiest!!.hour in listOf(8, 18)); assertEquals(1.0, t.busiest!!.ratio, 1e-6)
    }

    @Test fun habits_spreadTimeOverHoursAndCountRushAndNight() {
        val wed = today   // Wednesday
        val trips = listOf(
            trip(at(wed, "08:30"), 60, 0, 30.0, home, office),                  // 08:30-09:30, all rush hour
            trip(at(wed.minusDays(3), "22:30"), 60, 0, 30.0, office, home, night = 1f),   // Sunday 22:30-23:30
            trip(at(wed.minusDays(1), "12:00"), 5, 0, 2.0, home, office),        // a short hop
        )
        val h = Patterns.habits(trips, today, zone)
        assertEquals(30 * min, h.grid[2][8]); assertEquals(30 * min, h.grid[2][9])
        assertEquals(30 * min, h.grid[6][22]); assertEquals(30 * min, h.grid[6][23])
        assertEquals(60f / 125, h.rushShare, 1e-4f)
        assertEquals(60f / 125, h.nightShare, 1e-4f)
        assertEquals(1, h.shortHops); assertEquals(3, h.trips)
        assertEquals(30_000.0, h.typicalDistanceM, 0.0)
    }

    @Test fun months_lastSixWithChange() {
        val trips = listOf(
            trip(at(today.withDayOfMonth(2), "10:00"), 30, 6, 20.0, home, office),
            trip(at(today.minusMonths(1).withDayOfMonth(3), "10:00"), 30, 0, 10.0, home, office),
            trip(at(today.minusMonths(9), "10:00"), 30, 0, 99.0, home, office),
        )
        val all = Patterns.months(trips, today, zone)
        val m = all.months
        assertEquals(6, m.size)
        assertEquals(10_000.0, all.lastSoFar.distanceM, 0.0)   // 3 November is before 9 December's day of month
        assertEquals(12, m.last().month.monthValue)
        assertEquals(20_000.0, m.last().distanceM, 0.0); assertEquals(6 * min, m.last().stillMs)
        assertEquals(10_000.0, m[4].distanceM, 0.0)
        assertEquals(0.0, m.first().distanceM, 0.0)
        assertEquals(100, Patterns.change(20_000.0, 10_000.0)); assertNull(Patterns.change(5.0, 0.0))
    }
}
