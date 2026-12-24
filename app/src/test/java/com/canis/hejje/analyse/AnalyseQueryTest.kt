package com.canis.hejje.analyse

import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.AnalyseDb
import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.TripRepository
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.domain.AnalyseSql
import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Only
import com.canis.hejje.domain.Pick
import com.canis.hejje.domain.SavedView
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.Spot
import com.canis.hejje.domain.SqlSpot
import com.canis.hejje.domain.SqlTrips
import com.canis.hejje.domain.TimePick
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.domain.Way
import com.canis.hejje.ui.analyse.EXAMPLES
import java.time.LocalDate
import kotlin.math.abs
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the page adds around a query must be as right as the query: the trips behind a row, a spot, dates that move. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnalyseQueryTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private val today = LocalDate.of(2026, 12, 24)
    private val garage = listOf(Vehicle(1, "Red Fox"), Vehicle(2, "Moth", VehicleKind.MOTORBIKE), Vehicle(3, "Gus", fuelType = 2))
    private val db by lazy { HejjeDb.create(app, inMemory = true) }
    private val trips by lazy { TripRepository(db) { garage } }
    private val copy by lazy { AnalyseDb(app, db, trips, { SettingsData(vehiclesJson = Garage.encode(garage)) }, { it.name }, { AnalyseWorld.ZONE }) }
    private lateinit var facts: List<DriveFacts>

    @Before fun fill() = runBlocking {
        AnalyseWorld.fill(db, trips)
        copy.refresh()
        facts = copy.facts()
    }

    @After fun close() { runBlocking { copy.delete() }; db.close() }

    /** The page's own way: null where it offers nothing. */
    private suspend fun links(sql: String): List<List<Long>>? = SqlTrips.ids(copy.query(sql).rows, copy.query(SqlTrips.ask(sql) ?: return null).rows)

    private suspend fun spots(r: Random, n: Int) = facts.shuffled(r).take(n).map { f -> trips.segments(f.id).first().data.route.let { route -> r.nextInt(route.size).let { Spot(route.lat[it], route.lon[it], Spot.RADII.random(r)) } } }

    @Test fun theTripsBehindEachRow_areExactlyThose() = runBlocking {
        val r = Random(5)
        val spots = spots(r, 4)
        var linked = 0
        repeat(300) { n ->
            val spot = if (n % 5 == 0) spots.random(r) else null
            val view = AnalyseView(
                Measure.entries.flatMap { m -> m.waysAt(spot != null).map { Pick(m, it) } }.shuffled(r).take(4), TimePick(), (Split.entries - Split.TRIP).random(r),
                Only(who = listOf(Only.MINE, Only.PASSENGER, "v1", "v3").random(r), tag = if (r.nextInt(4) == 0) "Work" else null, spot = spot),
            )
            val want = Analyse.compute(view, facts, spot?.let { copy.near(it, facts) }, today)
            val sql = AnalyseSql.of(view, today, mixed = true)
            val got = links(sql)
            assertNotNull(sql, got)
            val mine = (if (view.split == Split.NONE) listOf(want.trips) else want.groups.map { it.trips }).map { l -> l.map { it.id }.toSet() }.filter { it.isNotEmpty() }
            // Two rows with the same figures stand for the trips of both: only told apart rows are compared.
            val rows = copy.query(sql).rows
            val alone = rows.indices.filter { i -> rows.count { it == rows[i] } == 1 && got!![i].isNotEmpty() }
            for (i in alone) { assertTrue("${got!![i]}\n$sql", got[i].toSet() in mine); assertEquals("no trip twice", got[i].size, got[i].toSet().size); linked++ }
            if (alone.size == rows.size) assertEquals(sql, mine.toSet(), got!!.map { it.toSet() }.toSet())
        }
        println("compared $linked rows with the trips behind them")
        assertTrue("$linked", linked > 800)
    }

    @Test fun plainRows_leadToTheirTrip_andTotalsToAll() = runBlocking {
        val sql = "select date, km from trips where passenger = 0 order by km desc"
        links(sql)!!.zip(facts.filter { !it.passenger }.sortedByDescending { it.distanceM }).forEach { (ids, t) -> assertEquals(listOf(t.id), ids) }
        assertEquals(listOf(facts.map { it.id }.toSet()), links("select sum(km) from trips")!!.map { it.toSet() })
        val top = facts.maxBy { it.distanceM }
        assertEquals("the longest, but made from all of them", facts.size, links("select started, max(km) from trips")!!.single().size)
        assertEquals(listOf(top.id), links("select started, km from trips order by km desc limit 1")!!.single())
        links("select at, g from hard_events order by g desc limit 10")!!.zip(copy.query("select trip_id from hard_events order by g desc limit 10").rows).forEach { (ids, row) -> assertTrue(row[0] as Long in ids) }
        assertEquals("a running total has no one trip told wrong", null, links("select km, sum(km) over (order by started) from trips"))
        for ((_, e) in EXAMPLES) links(e)
    }

    @Test fun aSpotAddedToAQuery_givesTheFiguresOfTheSpot() = runBlocking {
        for (s in spots(Random(8), 12)) {
            val near = copy.near(s, facts)
            val r = copy.query(SqlSpot.add("select trip_id, sum(metres), sum(standing_sec) from readings group by trip_id order by trip_id", s)!!).rows
            assertEquals(near.keys.sorted(), r.map { it[0] })
            for ((id, m, sec) in r) { assertEquals(near.getValue(id as Long).distanceM, m as Double, 1e-6); assertEquals(near.getValue(id).standingMs / 1000.0, sec as Double, 1e-6) }
            assertEquals(near.keys.sorted(), copy.query(SqlSpot.add("select id from trips order by id", s)!!).rows.map { it[0] })
            assertEquals("an or stays inside its own brackets", near.keys.sorted(), copy.query(SqlSpot.add("select id from trips where passenger = 0 or passenger = 1 order by id;", s)!!).rows.map { it[0] })
            assertEquals(near.size.toLong(), copy.query(SqlSpot.add("select count(distinct t.id) from trips t join readings r on r.trip_id = t.id", s)!!).rows[0][0])
            val here = copy.query(SqlSpot.query(s))
            assertEquals(near.values.count { !it.passenger }.toLong(), here.rows.sumOf { it[1] as Long })
            assertEquals(near.values.filter { !it.passenger }.sumOf { it.standingMs } / 60_000.0, here.rows.sumOf { it[2] as Double }, 1e-6)
        }
    }

    /** "Last month" in a saved query means the month before the day it runs, on any day. */
    @Test fun datesThatMove_areTheSameDaysAsTheAppCounts() = runBlocking {
        for (day in listOf("2026-12-24", "2026-12-28", "2026-12-27", "2027-01-01", "2027-03-31", "2028-02-29", "2026-10-31", "2026-11-02").map(LocalDate::parse)) for (kind in listOf(TimePick.Kind.WEEK, TimePick.Kind.MONTH, TimePick.Kind.YEAR, TimePick.Kind.LAST_DAYS)) for (n in listOf(0, 1, 2, 7, 30)) {
            val t = TimePick(kind, n)
            val sql = AnalyseSql.of(AnalyseView(time = t), day, live = true)
            val (from, until) = Regex("t.started >= (date.*\\))\\s+and t.started < (date.*\\))").find(sql)!!.destructured
            val got = copy.query("select $from, $until".replace("'now', 'localtime'", "'$day'")).rows.single()
            val want = t.range(day)
            assertEquals("$t on $day", listOf(want.first!!.toLocalDate().toString(), want.second!!.toLocalDate().toString()), got)
        }
        copy.query(AnalyseSql.of(AnalyseView(time = TimePick(TimePick.Kind.MONTH, 1)), today, live = true))
        Unit
    }

    @Test fun viewsSavedIn147_openAsAQueryWithTheSameFigures() = runBlocking {
        for (body in listOf(
            """{"show":[{"measure":"DISTANCE","way":"TOTAL"},{"measure":"ECONOMY","way":"AVERAGE"}],"split":"WEEK"}""",
            """{"show":[{"measure":"STANDING","way":"TOTAL"}],"time":{"kind":"RANGE","from":"2026-09-03T18:00","until":"2026-11-04T00:30"},"split":"HOUR","only":{"days":[1,2,3,4,5]}}""",
        )) {
            val v = SavedView.decode(body)!!
            val want = Analyse.compute(v, facts, null, today).groups.filter { it.trips.isNotEmpty() }
            val got = copy.query(AnalyseSql.of(v, today, mixed = true, live = true)).rows
            assertEquals(want.map { it.trips.size.toLong() }, got.map { it[1] })
            want.zip(got).forEach { (g, row) -> val km = g.cells[0].value!! / if (v.show[0].measure == Measure.DISTANCE) 1000 else 60_000; assertTrue(abs(km - row[2] as Double) < 1e-9 * maxOf(1.0, km)) }
        }
    }
}
