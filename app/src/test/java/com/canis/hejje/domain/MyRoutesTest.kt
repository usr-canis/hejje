package com.canis.hejje.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyRoutesTest {
    private val zone = ZoneOffset.UTC
    private val ways = HashMap<Long, Course>()
    private val asked = ArrayList<Long>()
    private val holes = HashSet<Long>()
    private var id = 0L

    /** A way through [points] (degrees), with a position every 100 m. */
    private fun way(vararg points: Pair<Double, Double>): Course {
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>()
        points.toList().zipWithNext { (a, b), (c, d) ->
            val n = (Geo.distance(a, b, c, d) / 100).toInt().coerceAtLeast(1)
            for (i in 0..n) { lat += a + (c - a) * i / n; lon += b + (d - b) * i / n }
        }
        return Course.of(listOf(Segment(0, lat.size * 10_000L, SegmentData(Route(lat.toDoubleArray(), lon.toDoubleArray(), IntArray(lat.size) { it * 10_000 }, FloatArray(lat.size) { 10f }), Profile(5_000, FloatArray(0), IntArray(0), FloatArray(0), FloatArray(0), FloatArray(0))))))
    }

    private val home = 12.90 to 77.50
    private val office = 13.00 to 77.60
    private val hills = 13.30 to 77.70
    private val ring = way(home, 12.90 to 77.60, office)
    private val nice = way(home, 13.00 to 77.50, office)

    private fun drive(day: Int, way: Course, minutes: Int = 46, hour: Int = 8, a: Pair<Double, Double> = home, b: Pair<Double, Double> = office, kind: VehicleKind = VehicleKind.CAR, m: Double = 22_000.0, fuel: Pair<Double, String>? = null, off: Double = 0.0): RouteDrive {
        val start = LocalDateTime.of(2026, 1, 1, hour, 0).plusDays(day.toLong()).toInstant(zone).toEpochMilli()
        ways[++id] = way
        return RouteDrive(id, start + minutes * 60_000L, a.first + off, a.second, b.first + off, b.second, kind, m, DriveTime(id, start, minutes * 60_000L, 5 * 60_000L, 10f), fuel)
    }

    private fun find(all: List<RouteDrive>, marks: List<RouteMark> = emptyList()) = runBlocking { MyRoutes.find(all, marks, zone) { asked += it; Went(ways.getValue(it), it in holes) } }

    @Test fun fiveDaysWithinTwoMonths_makeARoute_fourDoNot() {
        val five = List(5) { drive(it * 10, ring) }
        assertEquals(5, find(five).single().drives.size)
        assertTrue(find(five.drop(1)).isEmpty())
        // As many, all on one day, or over half a year.
        assertTrue(find(List(6) { drive(3, ring, hour = 6 + it) }).isEmpty())
        assertTrue(find(List(6) { drive(it * 30, ring) }).isEmpty())
        // Once it was one, it stays one: the page shows what was driven.
        assertEquals(6, find(five + drive(300, ring)).single().drives.size)
    }

    @Test fun dayRule_countsDaysNotDrives_overAnyTwoMonths() {
        val d = LocalDate.of(2026, 1, 1)
        assertTrue(MyRoutes.often((0L..4).map { d.plusDays(it) }))
        assertTrue(MyRoutes.often(listOf(d) + (0L..4).map { d.plusDays(200 + it * 14) }))
        assertFalse(MyRoutes.often((0L..4).map { d.plusDays(it * 20) }))
        assertFalse(MyRoutes.often(List(9) { d }))
    }

    @Test fun anotherRoad_isPartOfTheRoute_withFiguresOfItsOwn_neverMixed() {
        val r = find(List(6) { drive(it, ring, 46, m = 22_400.0) } + List(3) { drive(10 + it, nice, 30, m = 31_800.0) }).single()
        assertEquals(listOf(6, 3), r.roads.map { it.n })
        assertEquals(listOf(46 * 60_000L, 30 * 60_000L), r.roads.map { it.usualMs })
        assertEquals(listOf(22_400.0, 31_800.0), r.roads.map { it.distanceM })
        assertEquals(9, r.drives.size)
        assertTrue("latest first", r.drives.zipWithNext().all { (a, b) -> a.start > b.start } && r.roads[0].drives.zipWithNext().all { (a, b) -> a.start > b.start })
    }

    @Test fun smallDetour_isTheSameRoad() {
        val detour = way(home, 12.90 to 77.55, 12.905 to 77.555, 12.90 to 77.56, 12.90 to 77.60, office)
        assertEquals(1, find(List(5) { drive(it, ring) } + drive(9, detour, 60, m = 23_000.0)).single().roads.size)
    }

    @Test fun theWayBack_anotherVehicle_andAnotherEnd_areNotIt() {
        val back = way(office, 12.90 to 77.60, home)
        val to = List(5) { drive(it, ring) }
        val all = find(to + List(5) { drive(it, back, hour = 18, a = office, b = home) } + List(5) { drive(it, ring, kind = VehicleKind.MOTORBIKE) } + drive(7, way(home, hills), b = hills))
        assertEquals(3, all.size); assertTrue(all.all { it.drives.size == 5 })
        // Within 300 m it is the same place, beyond it is not.
        assertEquals(6, find(to + drive(8, ring, off = 0.002)).single().drives.size)
        assertEquals(5, find(to + drive(8, ring, off = 0.004)).single().drives.size)
    }

    @Test fun homeToHome_isARouteOnlyByTheSameRoads() {
        val round = way(home, hills, 13.30 to 77.60, home)
        val other = way(home, 12.70 to 77.40, 12.70 to 77.50, home)
        val mixed = List(4) { drive(it, round, b = home, m = 90_000.0) } + List(4) { drive(20 + it, other, b = home, m = 50_000.0) }
        assertTrue("eight round trips, but no way five times", find(mixed).isEmpty())
        val all = find(mixed + drive(8, round, b = home, m = 90_000.0) + drive(30, other, b = home, m = 50_000.0))
        assertEquals(2, all.size); assertTrue(all.all { it.round && it.roads.size == 1 && it.drives.size == 5 })
        // Marked, each stays itself.
        val via = MyRoutes.via(all[0])!!
        val mark = RouteMark("u", "Hills", VehicleKind.CAR, home.first, home.second, home.first, home.second, via.first, via.second, marked = true)
        val named = find(mixed, listOf(mark)).single()
        assertEquals("Hills", named.name); assertEquals(4, named.drives.size)
    }

    @Test fun marked_countsFromTheFirstDrive_andNewOnesJoin() {
        val mark = RouteMark("u", "", VehicleKind.CAR, home.first, home.second, office.first, office.second, marked = true)
        val one = drive(1, ring)
        find(listOf(one), listOf(mark)).single().let { assertEquals(1, it.drives.size); assertTrue(it.marked); assertNull(it.name) }
        assertEquals(2, find(listOf(one, drive(40, nice)), listOf(mark)).single().drives.size)
        assertEquals("its trips gone, what was said stays", 0, find(emptyList(), listOf(mark)).single().drives.size)
        // Not marked any more: only what was driven often is there.
        assertTrue(find(listOf(one), listOf(mark.copy(marked = false))).isEmpty())
    }

    @Test fun hidden_staysHidden_andIsNotFoundAgain() {
        val mark = RouteMark("u", "", VehicleKind.CAR, home.first, home.second, office.first, office.second, hidden = true)
        val all = find(List(8) { drive(it, ring) }, listOf(mark))
        assertTrue(all.single().hidden)
    }

    @Test fun markedOnTwoDevices_isOneRoute_theFirstNameStays() {
        val a = RouteMark("a", "", VehicleKind.CAR, home.first, home.second, office.first, office.second, marked = true, createdAt = 5)
        val b = a.copy(uuid = "b", name = "Work", aLat = home.first + 0.001, createdAt = 9)
        val r = find(listOf(drive(1, ring)), listOf(b, a)).single()
        assertEquals(listOf("a", "b"), r.marks.map { it.uuid }); assertEquals("Work", r.name)
    }

    @Test fun figures_areTheMiddleDrive_andLitresNeverMeetKilograms() {
        val r = find(listOf(40, 41, 46, 50, 180).mapIndexed { i, m -> drive(i, ring, m, fuel = if (i < 3) 1.5 + i / 10.0 to "L" else 1.1 to "kg") }).single().roads.single()
        assertEquals(46 * 60_000L, r.usualMs); assertNull("too few for a range", r.half)
        assertEquals(Triple(1.1, "kg", 2), r.fuel)
        assertNull(find(List(5) { drive(it, ring) }).single().roads.single().fuel)
        assertEquals(42 * 60_000L..46 * 60_000L, find(List(9) { drive(it, ring, 40 + it) }).single().roads.single().half)
    }

    @Test fun aDriveWithAHole_isListed_butTellsNoFigure() {
        val all = List(5) { drive(it, ring, 46) } + List(4) { drive(10 + it, ring, 9, m = 5_000.0) }
        all.takeLast(4).forEach { holes += it.id }
        val r = find(all).single().roads.single()
        assertEquals(9, r.n); assertEquals(5, r.whole.size); assertEquals(46 * 60_000L, r.usualMs); assertEquals(22_000.0, r.distanceM!!, 0.0)
        all.forEach { holes += it.id }
        find(all).single().roads.single().let { assertNull(it.usualMs); assertNull(it.half); assertNull(it.distanceM); assertEquals(9, it.n) }
    }

    @Test fun around_aTrip_putsItsOwnRoadFirst_whetherOrNotItIsARoute() {
        val me = drive(9, nice)
        val all = List(4) { drive(it, ring) } + me
        val r = runBlocking { MyRoutes.around(me, all, emptyList()) { Went(ways.getValue(it)) } }
        assertEquals(listOf(1, 4), r.roads.map { it.n }); assertEquals(me.id, r.roads[0].drives.single().id)
    }

    /** Years of drives: only those whose ends are shared by enough others are ever unpacked. */
    @Test fun oneOffTrips_areNeverUnpacked() {
        val far = List(400) { drive(it, ring, a = 10.0 + it * 0.01 to 76.0, b = 11.0 + it * 0.01 to 76.5) }
        asked.clear()
        assertEquals(1, find(far + List(5) { drive(it, ring) }).size)
        assertTrue(asked.all { it > 400 })
    }

    /** From home and back by some way of its own, as errands go. */
    private fun errand(r: java.util.Random): Course = way(home, *Array(3) { home.first + r.nextDouble() * 0.06 - 0.03 to home.second + r.nextDouble() * 0.06 - 0.03 }, home)

    @Test fun sameRoads_isToldAsByTheWholeComparison_butFaster() {
        val r = java.util.Random(5)
        val all = List(12) { errand(r) } + List(12) { ring } + ring.let { listOf(way(home, 12.90 to 77.55, 12.905 to 77.555, 12.90 to 77.56, 12.90 to 77.60, office), way(home, 12.90 to 77.58, 12.92 to 77.60, office), nice, way(office, home), way(home, 12.90 to 77.60), Course.of(emptyList())) }
        var yes = 0
        for (a in all) for (b in all) assertEquals(a.common(b) >= Course.SAME_ROADS, a.same(b).also { if (it) yes++ })
        assertTrue("$yes", yes in 200..500)
    }

    @Test fun yearsOfErrands_areHeldAgainstEachOtherOnce() {
        val r = java.util.Random(3)
        val n = 80
        val errands = List(n) { drive(it, errand(r), b = home, m = 6_000.0) }
        assertTrue(find(errands).isEmpty())
        // Every two of them once: not every two again for each of them, which took most of the time in 1.54.
        assertTrue("${asked.size}", asked.size <= n * n + n)
        // Among them the one that is driven again and again is found all the same.
        val round = way(home, 12.93 to 77.53, 12.90 to 77.56, home)
        assertEquals(6, find(errands + List(6) { drive(it * 3, round, hour = 18, b = home, m = 9_000.0) }).single().drives.size)
    }
}
