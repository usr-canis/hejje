package com.canis.hejje.analyse

import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.R
import com.canis.hejje.data.AnalyseDb
import com.canis.hejje.data.QueryResult
import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.TripRepository
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Pick
import com.canis.hejje.domain.SqlText
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.domain.Way
import com.canis.hejje.ui.analyse.EXAMPLES
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What Hejje offers ready-made: the example queries and the words for every column. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnalyseReadyTest {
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

    private fun same(what: String, a: Double?, b: Any?) =
        assertTrue("$what: $a, not $b", if (a == null || b == null) a == b else abs(a - (b as Number).toDouble()) <= 1e-9 * maxOf(1.0, abs(a)))

    private suspend fun example(name: Int, from: String = "", to: String = ""): QueryResult = copy.query(EXAMPLES.single { it.first == name }.second.replace(from, to))

    @Test fun everyExample_runs_andFindsSomething() = runBlocking {
        for ((name, sql) in EXAMPLES) {
            val r = copy.query(sql)
            assertTrue(app.getString(name), r.rows.isNotEmpty() && r.rows.any { row -> row.any { it != null } })
            assertTrue("no column without a name", r.columns.all { Regex("[a-z0-9_]+").matches(it) })
        }
    }

    @Test fun theExamples_giveTheTripsOwnFigures() = runBlocking {
        val mine = facts.filter { !it.passenger }
        val hours = example(R.string.query_example_hour).rows
        assertEquals(mine.map { it.start.hour.toLong() }.distinct().sorted(), hours.map { it[0] })
        for ((h, n, kmh) in hours) {
            val l = mine.filter { it.start.hour.toLong() == h }
            assertEquals(l.size.toLong(), n); same("hour $h", l.sumOf { it.distanceM } / l.sumOf { it.movingMs } * 3600, kmh)
        }
        val longest = example(R.string.query_example_longest).rows
        facts.sortedByDescending { it.distanceM }.take(10).forEachIndexed { i, t -> assertEquals(t.id, longest[i][0]); same("km", t.distanceM / 1000, longest[i][4]); same("min", t.totalMs / 60_000.0, longest[i][5]) }
        val economy = example(R.string.query_example_economy).rows
        assertTrue("the invented drives burn litres and kilograms", economy.any { it[2] == null })
        for ((month, km, kmpl) in economy + example(R.string.query_example_economy, "passenger = 0", "passenger = 0 and fuel_unit = 'L'").rows.also { assertTrue(it.all { r -> r[2] != null }) }) {
            val l = mine.filter { it.start.toString().startsWith(month as String) }.let { l -> if (economy.any { it[0] == month && it[1] == km }) l else l.filter { it.fuelUnit == "L" } }
            same("$month", l.sumOf { it.distanceM } / 1000, km)
            same("$month economy", Analyse.cell(Pick(Measure.ECONOMY, Way.AVERAGE), l).value, kmpl)
        }
        assertEquals(facts.sumOf { it.hardBrakes ?: 0 }.coerceAtMost(20), example(R.string.query_example_brakes).rows.size)
        val warm = example(R.string.query_example_warm).rows
        val sums = copy.query("select sum(rpm_moving * rpm_sec), sum(rpm_sec) from readings where coolant_c is not null and rpm_sec > 0").rows.single()
        same("no reading twice or left out", (sums[1] as Double) / 60, warm.sumOf { it[2] as Double }); same("rpm", sums[0] as Double, warm.sumOf { (it[1] as Double) * (it[2] as Double) * 60 })
    }

    @Test fun theExamplesOfPlacesTrafficAndEngine_giveTheTripsOwnFigures() = runBlocking {
        val mine = facts.filter { !it.passenger }
        val places = example(R.string.analyse_ready_places).rows
        assertEquals(mine.map { it.to }.toSet(), places.map { it[0] }.toSet())
        for ((to, n, km) in places) mine.filter { it.to == to }.let { l -> assertEquals(l.size.toLong(), n); same("$to", l.sumOf { it.distanceM } / 1000, km) }
        val traffic = example(R.string.analyse_ready_traffic).rows
        assertEquals("Monday to Friday, in order", listOf("mon", "tue", "wed", "thu", "fri"), traffic.map { (it[0] as String).lowercase() })
        traffic.forEachIndexed { d, (_, n, moving, standing, kmh) ->
            val l = mine.filter { it.start.dayOfWeek.value == d + 1 }
            assertEquals(l.size.toLong(), n); val tens = l.sumOf { it.distanceM } / 10_000
            same("moving", l.sumOf { it.movingMs } / 60_000.0 / tens, moving); same("standing", l.sumOf { it.standingMs } / 60_000.0 / tens, standing)
            same("speed", l.sumOf { it.distanceM } / l.sumOf { it.movingMs } * 3600, kmh)
        }
        for ((week, n, coolant, warm, volts) in example(R.string.analyse_ready_engine).rows) {
            val l = mine.filter { com.canis.hejje.domain.Insights.weekStart(it.start.toLocalDate()).toString() == week }
            fun avg(v: List<Double>) = v.takeIf { it.isNotEmpty() }?.average()
            assertEquals(l.size.toLong(), n); same("coolant", avg(l.mapNotNull { it.coolant }), coolant); same("warm-up", avg(l.mapNotNull { it.warmUpMs?.div(60_000.0) }), warm); same("volts", avg(l.mapNotNull { it.startVolts }), volts)
        }
    }

    @Test fun everyTableAndColumn_isExplained() {
        val words = app.resources.getStringArray(R.array.query_columns).map { it.substringBefore('=') to it.substringAfter('=', "") }
        val names = SqlText.TABLES.flatMap { t -> t.columns + t.name }.toSet()
        assertEquals("not explained", emptySet<String>(), names - words.filter { it.second.isNotBlank() }.map { it.first }.toSet())
        assertEquals("explains nothing", emptySet<String>(), words.map { it.first }.toSet() - names)
        assertEquals("explained twice", emptyList<String>(), words.groupBy { it.first }.filter { it.value.size > 1 }.keys.toList())
    }
}
