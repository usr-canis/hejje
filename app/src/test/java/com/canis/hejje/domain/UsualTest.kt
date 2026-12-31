package com.canis.hejje.domain

import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsualTest {
    private val zone = ZoneOffset.UTC
    /** The [day]th working day from a Monday on: weekends are a kind of their own. */
    private fun at(day: Int, hour: Int = 8, min: Int = 0) = LocalDateTime.of(2026, 1, 5, hour, min).plusDays(day / 5 * 7L + day % 5).toInstant(zone).toEpochMilli()
    private var id = 0L
    private fun drive(day: Int, minutes: Double, standing: Double = 5.0, hour: Int = 8) = DriveTime(++id, at(day, hour), (minutes * 60_000).toLong(), (standing * 60_000).toLong(), 10f)
    private fun compare(me: DriveTime, others: List<DriveTime>) = Usual.of(me, others, Usual.SAME_TRIP_MS, zone)

    @Test fun moreCanBeSaid_theMoreDrivesThereAre() {
        val me = drive(300, 40.0)
        fun with(n: Int) = compare(me, List(n) { drive(200 + it, 30.0 + it % 3) })
        assertNull(with(0))
        assertEquals(1, with(1)!!.n)
        assertNull(with(7)!!.normal); assertNotNull(with(8)!!.normal)
        assertNull(with(9)!!.trend); assertNotNull(with(10)!!.trend)
        // Only drives before this one: a later one is not "last time".
        assertNull(compare(me, listOf(drive(301, 30.0))))
    }

    @Test fun usualIsTheMiddle_soOneBadDayDoesNotMoveIt() {
        val u = compare(drive(300, 36.0), listOf(30.0, 30.0, 31.0, 29.0, 180.0).mapIndexed { i, m -> drive(200 + i, m) })!!
        assertEquals(30 * 60_000L, u.usualMs)
        assertEquals(6 * 60_000L, u.diffMs); assertEquals(20, u.percent); assertFalse(u.aboutSame)
    }

    @Test fun aboutTheSame_isAMinuteOrThreePercent_whicheverIsLarger() {
        fun same(me: Double, usual: Double) = compare(drive(300, me), List(3) { drive(200 + it, usual) })!!.aboutSame
        assertTrue(same(11.0, 10.0)); assertFalse(same(11.1, 10.0))
        assertTrue(same(103.0, 100.0)); assertFalse(same(103.2, 100.0))
        val segment = Usual.of(DriveTime(1, at(9), 21_500, 0, 9f), List(3) { DriveTime(2, at(it), 20_000, 0, 9f) }, Usual.SAME_SEGMENT_MS, zone)!!
        assertFalse("a segment is compared to the second", segment.aboutSame)
    }

    @Test fun usual_isTheLatestTwentyOfTheYear_orAllWhenThatIsTooFew() {
        // 25 drives this year: the latest 20, not the five slow ones before.
        val many = List(25) { drive(400 - it, if (it < 20) 30.0 else 90.0) }
        assertEquals(20, compare(drive(401, 30.0), many)!!.n)
        // Three this year and six before: all nine.
        val few = List(3) { drive(500 - it, 30.0) } + List(6) { drive(20 + it, 40.0) }
        assertEquals(9, compare(drive(501, 30.0), few)!!.n)
        // Eight this year: the old ones no longer count.
        val enough = List(8) { drive(500 - it, 30.0) } + List(6) { drive(20 + it, 40.0) }
        compare(drive(501, 30.0), enough)!!.let { assertEquals(8, it.n); assertEquals(14, it.all.size) }
    }

    @Test fun sameTimeOfDay_countsOnlyWithFiveOfThem_andWrapsAtMidnight() {
        val evening = List(6) { drive(200 + it, 50.0, hour = 18) }
        val morning = List(5) { drive(220 + it, 30.0, hour = 8) }
        compare(drive(300, 31.0, hour = 9), evening + morning)!!.let { assertTrue(it.sameHour); assertEquals(5, it.n); assertEquals(30 * 60_000L, it.usualMs); assertEquals(11, it.all.size) }
        compare(drive(300, 31.0, hour = 9), evening + morning.take(4))!!.let { assertFalse(it.sameHour); assertEquals(10, it.n) }
        assertTrue(compare(drive(300, 31.0, hour = 0), List(5) { drive(200 + it, 30.0, hour = 23) })!!.sameHour)
    }

    @Test fun weekdaysAndWeekendsAreTwoKinds_whereThereAreEnough() {
        fun on(id: Int, date: java.time.LocalDate, minutes: Double) = DriveTime(id.toLong(), date.atTime(9, 0).toInstant(zone).toEpochMilli(), (minutes * 60_000).toLong(), 0L, 10f)
        val monday = java.time.LocalDate.of(2026, 3, 2)
        val weekdays = (0 until 6).map { on(it, monday.plusDays(it % 5L + 7L * (it / 5)), 50.0) }
        val weekends = (0 until 5).map { on(20 + it, monday.plusDays(5L + it % 2 + 7L * (it / 2)), 25.0) }
        val tuesday = Usual.of(on(99, monday.plusDays(29), 48.0), weekdays + weekends, Usual.SAME_TRIP_MS, zone)!!
        assertEquals(Triple(true, false, 6), Triple(tuesday.sameDays, tuesday.weekend, tuesday.n)); assertEquals(50 * 60_000L, tuesday.usualMs)
        val saturday = Usual.of(on(99, monday.plusDays(33), 26.0), weekdays + weekends, Usual.SAME_TRIP_MS, zone)!!
        assertEquals(Triple(true, true, 5), Triple(saturday.sameDays, saturday.weekend, saturday.n)); assertEquals(25 * 60_000L, saturday.usualMs)
        // Too few of the same kind of day: all of that hour, as before.
        val few = Usual.of(on(99, monday.plusDays(33), 26.0), weekdays + weekends.take(2), Usual.SAME_TRIP_MS, zone)!!
        assertFalse(few.sameDays); assertTrue(few.sameHour); assertEquals(8, few.n)
    }

    @Test fun range_rank_andUnusual() {
        val others = listOf(28, 29, 30, 30, 31, 32, 33, 34).mapIndexed { i, m -> drive(200 + i, m.toDouble()) }
        val u = compare(drive(300, 31.5), others)!!
        assertEquals(29.75 * 60_000, u.normal!!.first.toDouble(), 1.0); assertEquals(32.25 * 60_000, u.normal!!.last.toDouble(), 1.0)
        assertEquals(3, u.fasterThan); assertFalse(u.unusual)
        assertTrue(compare(drive(300, 37.0), others)!!.unusual)
        assertFalse(compare(drive(300, 35.5), others)!!.unusual)
        // Always the same to the second: a few more seconds are nothing unusual.
        assertFalse(compare(drive(300, 30.5), List(9) { drive(200 + it, 30.0) })!!.unusual)
    }

    @Test fun theSplit_addsUpToTheDifferenceFromTheAverage() {
        val u = compare(drive(300, 50.0, 15.0), listOf(drive(1, 30.0, 4.0), drive(2, 40.0, 9.0), drive(3, 35.0, 5.0)))!!
        assertEquals(35 * 60_000L, u.averageMs)
        assertEquals(9 * 60_000L, u.standingDiffMs); assertEquals(6 * 60_000L, u.movingDiffMs)
    }

    @Test fun trend_isTheLatestFiveAgainstTheFiveBefore() {
        val u = compare(drive(300, 30.0), List(12) { drive(250 - it, if (it < 5) 30.0 else if (it < 10) 40.0 else 99.0) })!!
        assertEquals(30 * 60_000L to 40 * 60_000L, u.trend)
    }

    private fun way(vararg legs: Pair<Double, Int>, noise: Double = 0.0, seed: Int = 1): Course {
        val s = DriveSim(positionNoiseM = noise, seed = seed)
        for ((heading, seconds) in legs) { s.heading = heading; s.drive(seconds, 15f) }
        return Course.of(listOf(s.segment()))
    }

    @Test fun sameRoads_isAboutTheRoads_theDirection_andTheWayBetween() {
        val a = way(0.0 to 300, 90.0 to 300)
        assertTrue(a.common(way(0.0 to 300, 90.0 to 300, noise = 6.0, seed = 3)) > 0.95)
        // The same two ends by the other two sides of the block.
        assertTrue(a.common(way(90.0 to 300, 0.0 to 300)) < 0.1)
        // Out and back on one road is not the same as only out.
        val out = way(0.0 to 300)
        val back = way(0.0 to 300, 180.0 to 300)
        assertEquals(0.5, out.common(back), 0.05); assertEquals(out.common(back), back.common(out), 1e-9)
        // What tells two ways apart is the corner between them.
        assertNotNull(a.apart(way(90.0 to 300, 0.0 to 300)))
        assertNull(a.apart(a))
    }
}
