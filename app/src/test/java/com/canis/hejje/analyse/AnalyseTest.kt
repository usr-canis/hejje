package com.canis.hejje.analyse

import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.AnalyseDb
import com.canis.hejje.data.QueryError
import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.TripRepository
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.domain.AnalyseSql
import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Only
import com.canis.hejje.domain.Pick
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.Spot
import com.canis.hejje.domain.SqlText
import com.canis.hejje.domain.TimePick
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.domain.Way
import com.canis.hejje.obd.ObdStats
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every figure is worked out twice, apart: added up in Kotlin ([Analyse]) and in the database ([AnalyseSql]).
 * Both must agree with each other and with the trips' own figures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnalyseTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private val today = LocalDate.of(2026, 12, 24)
    private val garage = listOf(Vehicle(1, "Red Fox"), Vehicle(2, "Moth", VehicleKind.MOTORBIKE), Vehicle(3, "Gus", fuelType = 2))
    private val db by lazy { HejjeDb.create(app, inMemory = true) }
    private val trips by lazy { TripRepository(db) { garage } }
    private val copy by lazy { AnalyseDb(app, db, trips, { SettingsData(vehiclesJson = com.canis.hejje.domain.Garage.encode(garage)) }, { it.name }, { AnalyseWorld.ZONE }) }
    private lateinit var facts: List<DriveFacts>

    @Before fun fill() = runBlocking {
        AnalyseWorld.fill(db, trips)
        copy.refresh()
        facts = copy.facts()
    }

    @After fun close() { runBlocking { copy.delete() }; db.close() }

    @Test fun kotlinAndTheDatabase_agreeOnEveryFigure() = runBlocking {
        val r = Random(11)
        val spots = facts.indices.shuffled(r).take(6).map { i ->
            val e = trips.trip(facts[i].id)!!
            val route = trips.segments(e.id).first().data.route
            val k = r.nextInt(route.size)
            Spot(route.lat[k], route.lon[k], Spot.RADII.random(r))
        }
        var values = 0
        var shown = 0
        repeat(700) { n ->
            val spot = if (n % 4 == 0) spots.random(r) else null
            val all = Measure.entries.flatMap { m -> m.waysAt(spot != null).map { Pick(m, it) } }
            val view = AnalyseView(all.shuffled(r).take(6), time(r), Split.entries.random(r), only(r).copy(spot = spot))
            val result = Analyse.compute(view, facts, spot?.let { copy.near(it, facts) }, today)
            val sql = AnalyseSql.of(view, today, mixed = true)
            val got = copy.query(sql)
            val groups = if (view.split == Split.NONE) listOf<Pair<Any, List<Cell>>>("" to result.all).filter { result.trips.isNotEmpty() }
            else result.groups.filter { it.trips.isNotEmpty() }.map { key(view.split, it.key) to it.cells }
            val rows = got.rows.filter { view.split != Split.NONE || it[0] != 0L }.associateBy { row -> if (view.split == Split.NONE) "" else rowKey(view.split, row) }
            assertEquals("$view\n$sql", groups.map { it.first.toString() }.toSet(), rows.keys.map { it.toString() }.toSet())
            for ((k, cells) in groups) {
                val row = rows.entries.first { it.key.toString() == k.toString() }.value
                val named = got.columns.zip(row).toMap()
                view.show.forEachIndexed { i, p ->
                    val v = if (p.measure == Measure.TRIPS) (named.getValue("trips") as Number).toDouble() else (named.entries.first { it.key == columnOf(p, view.split == Split.TRIP) }.value as Number?)?.toDouble()
                    val mine = cells[i].value?.let { it * unit(p.measure) }
                    values++
                    if (mine != null) shown++
                    assertTrue("$k $p: kotlin $mine, database $v\n$view\n$sql", if (mine == null || v == null) mine == v else abs(mine - v) <= 1e-9 * maxOf(1.0, abs(mine)))
                }
            }
        }
        println("compared $values figures, $shown known")
        assertTrue("not enough to prove anything: $shown of $values", shown > 5_000 && values > shown)
    }

    private fun time(r: Random) = when (r.nextInt(6)) {
        0 -> TimePick(TimePick.Kind.WEEK, r.nextInt(15)); 1 -> TimePick(TimePick.Kind.MONTH, r.nextInt(5)); 2 -> TimePick(TimePick.Kind.LAST_DAYS, r.nextInt(1, 120))
        3 -> TimePick(TimePick.Kind.RANGE, from = if (r.nextInt(4) == 0) null else "2026-09-%02dT%02d:%02d".format(r.nextInt(1, 31), r.nextInt(24), r.nextInt(60)), until = if (r.nextInt(4) == 0) null else "2026-1%d-%02dT%02d:%02d".format(r.nextInt(3), r.nextInt(1, 29), r.nextInt(24), r.nextInt(60)))
        else -> TimePick()
    }

    private fun only(r: Random) = Only(
        who = listOf(Only.MINE, Only.MINE, Only.PASSENGER, "v0", "v1", "v2", "v3").random(r), days = if (r.nextInt(4) == 0) (1..7).shuffled(r).take(r.nextInt(1, 6)) else emptyList(),
        fromMin = if (r.nextInt(3) == 0) r.nextInt(1440) else null, untilMin = if (r.nextInt(3) == 0) r.nextInt(1440) else null,
        place = if (r.nextInt(6) == 0) AnalyseWorld.PLACES.filterNotNull().random(r) else null, tag = if (r.nextInt(6) == 0) "Work" else null,
        minM = if (r.nextInt(5) == 0) 2_500.0 else null, maxM = if (r.nextInt(5) == 0) 6_000.0 else null,
    )

    private fun key(s: Split, k: Any): Any = when (s) {
        Split.MONTH -> k.toString().take(7); Split.YEAR -> k.toString().take(4)
        Split.WEEKDAY -> (k as DayOfWeek).name.take(3).lowercase()
        Split.VEHICLE -> garage.firstOrNull { it.id == k }?.name ?: ""
        else -> k
    }

    private fun rowKey(s: Split, row: List<Any?>): Any = if (s == Split.WEEKDAY) row[0].toString().lowercase() else row[0] ?: ""

    private fun columnOf(p: Pick, single: Boolean): String = Regex(" as (\\w+)$").find(AnalyseSql.of(AnalyseView(listOf(p), split = if (single) Split.TRIP else Split.NONE), today).substringBefore("\nfrom"))!!.groupValues[1]

    private fun unit(m: Measure): Double = when (m) {
        Measure.DISTANCE -> 1 / 1000.0
        Measure.TOTAL_TIME, Measure.MOVING, Measure.STANDING, Measure.WARM_UP -> 1 / 60_000.0
        Measure.AVERAGE_SPEED, Measure.TOP_SPEED, Measure.CRUISING -> 3.6
        else -> 1.0
    }

    @Test fun totals_areTheTripsOwn_andTheReadingsAddUpToThem() = runBlocking {
        val own = trips.all()
        assertEquals(own.size, facts.size)
        val sums = copy.query("select trip_id, sum(metres), sum(moving_sec), sum(seconds), sum(fuel_ml) / 1000, max(coolant_c), max(peak_rpm) from readings group by trip_id").rows.associateBy { it[0] }
        for (e in own) {
            val f = facts.single { it.id == e.id }
            val segs = trips.segments(e.id)
            val s = ObdStats.compute(segs)
            assertEquals(e.distanceM, f.distanceM, 0.0); assertEquals(e.movingMs, f.movingMs); assertEquals(e.idleMs, f.standingMs); assertEquals(e.driveMs, f.totalMs)
            assertEquals(s?.fuel, f.fuel?.toFloat()); assertEquals(s?.economy, Analyse.of(Measure.ECONOMY, f)?.toFloat()); assertEquals(s?.rpmAvg, Analyse.of(Measure.RPM, f)?.toFloat())
            assertEquals(s?.coolantMax, f.coolant?.toFloat()); assertEquals(s?.warmUpMs, f.warmUpMs); assertEquals(s?.voltStart, f.startVolts?.toFloat())
            val r = sums.getValue(e.id)
            assertEquals(f.distanceM, r[1] as Double, 1e-6); assertEquals(f.movingMs / 1000.0, r[2] as Double, 1e-6)
            assertEquals("the last step has its true length", segs.sumOf { it.durationMs } / 1000.0, r[3] as Double, 1e-6)
            if (f.fuel != null) assertEquals(f.fuel!!, r[4] as Double, 1e-9)
            assertEquals(f.coolant, r[5]); assertEquals(f.peakRpm, r[6])
        }
    }

    @Test fun aSpotAroundEverything_isTheWholeTrip() = runBlocking {
        val one = facts.first { it.fuel != null && (it.hardBrakes ?: 0) > 0 }
        val at = trips.trip(one.id)!!
        val near = copy.near(Spot(at.startLat, at.startLon, 100_000), facts).getValue(one.id)
        assertEquals(one.distanceM, near.distanceM, 1e-6); assertEquals(one.movingMs, near.movingMs); assertEquals(one.standingMs, near.standingMs)
        assertEquals(one.fuel!!, near.fuel!!, 1e-9); assertEquals(one.economyM, near.economyM, 1e-6); assertEquals(one.economyFuel, near.economyFuel, 1e-9)
        assertEquals(one.idleFuel!!, near.idleFuel!!, 1e-9); assertEquals(one.hardBrakes, near.hardBrakes); assertEquals(one.coolant, near.coolant)
        assertEquals(one.rpmMs, near.rpmMs, 1e-3); assertEquals(one.obdMs, near.obdMs)
        assertTrue("never passed", copy.near(Spot(0.0, 0.0, 500), facts).isEmpty())
    }

    @Test fun missing_isNeverZero_andLitresAreNeverAddedToKilograms() {
        fun trip(id: Long, fuel: Double?, unit: String?, km: Double = 5.0) = facts[0].copy(id = id, fuel = fuel, fuelUnit = unit, economyM = if (fuel == null) 0.0 else km * 1000, economyFuel = fuel ?: 0.0, distanceM = km * 1000, coolant = null)
        val total = Pick(Measure.FUEL, Way.TOTAL)
        val avg = Pick(Measure.FUEL, Way.AVERAGE)
        assertEquals(Cell(3.0, 2, few = false, unit = "L"), Analyse.cell(total, listOf(trip(1, 1.0, "L"), trip(2, 2.0, "L"), trip(3, null, null))))
        assertEquals("the unknown one is left out, not zero", 1.5, Analyse.cell(avg, listOf(trip(1, 1.0, "L"), trip(2, 2.0, "L"), trip(3, null, null))).value!!, 0.0)
        assertNull(Analyse.cell(total, listOf(trip(1, null, null))).value)
        assertNull(Analyse.cell(Pick(Measure.COOLANT, Way.HIGHEST), listOf(trip(1, 1.0, "L"))).value)
        val both = Analyse.cell(total, listOf(trip(1, 1.0, "L"), trip(2, 2.0, "kg")))
        assertNull(both.value); assertTrue(both.mixed)
        // 100 km on 5 L and 10 km on 2 L: 110 km on 7 L, not the mean of 20 and 5.
        assertEquals(110 / 7.0, Analyse.cell(Pick(Measure.ECONOMY, Way.AVERAGE), listOf(trip(1, 5.0, "L", 100.0), trip(2, 2.0, "L", 10.0))).value!!, 1e-12)
    }

    @Test fun fewTrips_areShownButNotJudged_andATieHasNoWinner() {
        fun trip(id: Long, month: Int, volts: Double) = facts[0].copy(id = id, passenger = false, start = java.time.LocalDateTime.of(2026, month, 3, 8, 0).plusDays(id % 9), startVolts = volts)
        val l = (1L..5).map { trip(it, 9, 12.60) } + (6L..10).map { trip(it, 10, 12.51) } + (11L..12).map { trip(it, 12, 14.0) }
        val view = AnalyseView(listOf(Pick(Measure.BATTERY, Way.AVERAGE)), split = Split.MONTH)
        val r = Analyse.compute(view, l, null, today)
        assertEquals("November is there, with nothing in it", listOf(5, 5, 0, 2), r.groups.map { it.trips.size })
        assertNull(r.groups[2].cells[0].value)
        assertTrue(r.groups[3].cells[0].few)
        assertEquals(LocalDate.of(2026, 9, 1), Analyse.standsOut(r, 0) { "%.1f".format(it.value) }!!.key)
        assertNull("12.6 and 12.51 look the same rounded to whole volts", Analyse.standsOut(r, 0) { "%.0f".format(it.value) })
    }

    @Test fun theCopyFollowsEveryChange_andOnlyReadsWhatChanged() = runBlocking {
        var read = -1
        copy.refresh { _, of -> read = of }
        assertEquals("nothing changed, nothing read", -1, read)
        val id = facts.first { !it.passenger }.id
        trips.setTag(id, "Copper", true); trips.setNote(id, "new")
        copy.refresh { _, of -> read = of }
        assertEquals("a tag and a note need no new reading", -1, read)
        assertEquals(1, copy.facts().count { "Copper" in it.tags })
        assertEquals(listOf(listOf<Any?>("new")), copy.query("select note from trips where id = $id").rows)
        trips.delete(id)
        trips.setVehicle(facts.last().id, 2L, false)
        copy.refresh { _, of -> read = of }
        assertEquals(1, read)
        assertEquals(facts.size - 1, copy.facts().size)
        assertEquals(0L, copy.query("select count(*) from readings where trip_id = $id").rows[0][0])
        // Damaged: made again.
        app.getDatabasePath(AnalyseDb.NAME).writeText("not a database at all, not even close")
        copy.refresh()
        assertEquals(facts.size - 1, copy.facts().size)
    }

    @Test fun queries_canOnlyRead_andSayWhatIsWrong() = runBlocking {
        suspend fun error(sql: String, limit: Long = 10_000) = try { copy.query(sql, limit); fail("ran: $sql"); null } catch (e: QueryError) { e }!!
        for (bad in listOf("delete from _trips", "drop view trips", "update _trips set metres = 0", "attach database 'x' as y", "pragma user_version = 3", "create table a (b)", "-- x\ninsert into places values (1,2,3,4)"))
            assertEquals(bad, QueryError.Kind.NOT_READING, error(bad).kind)
        assertEquals(QueryError.Kind.NOT_READING, error("with a as (select 1) delete from _trips").kind)
        assertEquals(QueryError.Kind.MORE_THAN_ONE, error("select 1; select 2").kind)
        assertEquals(QueryError.Kind.EMPTY, error(" -- nothing\n ").kind)
        assertEquals("trip", error("select * from trip").let { assertEquals(QueryError.Kind.NO_SUCH_TABLE, it.kind); it.detail })
        assertEquals("trips", SqlText.meant("trip", table = true)); assertEquals("moving_min", SqlText.meant("t.moving_mins", table = false))
        assertEquals(QueryError.Kind.NO_SUCH_COLUMN, error("select kms from trips").kind)
        assertEquals(QueryError.Kind.NEAR, error("select from trips").kind)
        val from = System.currentTimeMillis()
        assertEquals(QueryError.Kind.TOO_LONG, error("with recursive n(x) as (select 1 union all select x + 1 from n) select count(*) from n", 500).kind)
        assertTrue("stopped in time", System.currentTimeMillis() - from < 5_000)
        assertEquals("still works, and nothing changed", facts.size.toLong(), copy.query("select count(*) from trips;").rows[0][0])
        assertEquals("a semicolon inside a text is no second query", "a;b", copy.query("select 'a;b' -- c;d").rows[0][0])
        val many = copy.query("with recursive n(x) as (select 1 union all select x + 1 from n where x < 20) select x, null, x / 2.0, 'é' from n", maxRows = 5)
        assertEquals(5, many.rows.size); assertTrue(many.more); assertEquals(listOf(1L, null, .5, "é"), many.rows[0])
        assertFalse(copy.query("select 1 union select 2", maxRows = 2).more)
    }

    /** Stopped while the phone is so busy that nothing in the background gets its turn. */
    @Test fun aStoppedQuery_ends_alsoOnABusyPhone() = runBlocking {
        val free = java.util.concurrent.CountDownLatch(1)
        val busy = (1..256).map { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { free.await() } }
        try {
            val asked = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { runCatching { copy.query("with recursive n(x) as (select 1 union all select x + 1 from n where x < 150000000) select count(*) from n", 60_000) } }
            Thread.sleep(1_500)
            asked.cancel()
            val from = System.currentTimeMillis()
            while (!asked.isCompleted && System.currentTimeMillis() - from < 8_000) Thread.sleep(20)
            assertTrue("it still runs", asked.isCompleted)
        } finally { free.countDown() }
        busy.forEach { it.join() }
        assertEquals(1L, copy.query("select 1").rows[0][0])
    }

    @Test fun aFile_getsEveryRow_alsoThoseThePageHasNoRoomFor() = runBlocking {
        val sql = "with recursive n(x) as (select 1 union all select x + 1 from n where x < 7000) select x, 'é' as y from n"
        assertTrue("the page is cut", copy.query(sql).let { it.more && it.rows.size == AnalyseDb.MAX_ROWS })
        val text = StringBuilder()
        copy.all(sql, { text.append(com.canis.hejje.domain.Csv.head(it)) }) { text.append(com.canis.hejje.domain.Csv.line(it)) }
        val lines = text.toString().trim().lines()
        assertEquals(7001, lines.size); assertEquals("7000,é", lines.last())
    }

    @Test fun climbWithoutAnyHeight_isNotKnown_andNotZero() = runBlocking {
        val id = facts.first().id
        val e = db.trips().trip(id)!!
        db.trips().update(e.copy(altMin = null, altMax = null, elevGain = 0f))
        copy.refresh()
        assertEquals(listOf<Any?>(null), copy.query("select climb_m from trips where id = $id").rows[0])
        assertNull(copy.facts().first { it.id == id }.climbM)
    }

    @Test fun theListOfTables_isWhatTheDatabaseHas() = runBlocking {
        for (t in SqlText.TABLES) assertEquals(t.name, t.columns, copy.query("select * from ${t.name} limit 1").columns)
        assertEquals("whole numbers divide without losing the rest", 0.5, copy.query("select 1.0 * moving_min / (moving_min * 2) from trips where moving_min > 0 limit 1").rows[0][0])
        val t = copy.query("select date, weekday, day_no, week, month, hour, started, at, sec from trips join readings on trip_id = id order by at limit 1").rows.single()
        val d = LocalDate.parse(t[0] as String)
        assertEquals(d.dayOfWeek.name.take(3).lowercase(), (t[1] as String).lowercase()); assertEquals(d.dayOfWeek.value - 1L, t[2])
        assertEquals(com.canis.hejje.domain.Insights.weekStart(d).toString(), t[3]); assertEquals(t[6], t[7]); assertEquals(0.0, t[8])
    }

    @Test fun waitsOnTheWay_areFound() = runBlocking {
        val w = copy.waits()
        w.zipWithNext().forEach { (a, b) -> assertTrue(a.second >= b.second) }
        assertNotNull(w)
    }
}
