package com.canis.hejje.analyse

import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.R
import com.canis.hejje.data.AnalyseDb
import com.canis.hejje.data.QueryResult
import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.TripRepository
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.domain.Analyse
import com.canis.hejje.domain.AnalyseSql
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Pick
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.SqlText
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.VehicleKind
import com.canis.hejje.domain.Way
import com.canis.hejje.ui.analyse.EXAMPLES
import com.canis.hejje.ui.analyse.READY
import java.time.DayOfWeek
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

/** What Hejje offers ready-made: the example queries, the ready views and the words for every column. */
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
        assertEquals(facts.sumOf { it.hardBrakes }.coerceAtMost(20), example(R.string.query_example_brakes).rows.size)
        val warm = example(R.string.query_example_warm).rows
        val sums = copy.query("select sum(rpm_moving * rpm_sec), sum(rpm_sec) from readings where coolant_c is not null and rpm_sec > 0").rows.single()
        same("no reading twice or left out", (sums[1] as Double) / 60, warm.sumOf { it[2] as Double }); same("rpm", sums[0] as Double, warm.sumOf { (it[1] as Double) * (it[2] as Double) * 60 })
    }

    @Test fun everyReadyView_isTheSameInTheDatabase() = runBlocking {
        for ((name, view) in READY) {
            val r = Analyse.compute(view, facts, null, today)
            val got = copy.query(AnalyseSql.of(view, today, mixed = true))
            val groups = r.groups.filter { it.trips.isNotEmpty() }
            assertTrue(app.getString(name), groups.size > 1)
            fun key(k: Any) = when (view.split) { Split.WEEKDAY -> (k as DayOfWeek).name.take(3).lowercase().replaceFirstChar { it.uppercase() }; else -> k.toString() }
            val rows = got.rows.associateBy { (it[0] ?: "").toString() }
            assertEquals(groups.map { key(it.key) }.toSet(), rows.keys); assertEquals("no group twice", got.rows.size, rows.size)
            for (g in groups) {
                val row = rows.getValue(key(g.key))
                assertEquals(g.trips.size.toLong(), row[1])
                // Trips have the column every query begins with; the rest follow in the order they were picked.
                val rest = view.show.indices.filter { view.show[it].measure != Measure.TRIPS }
                assertEquals(2 + rest.size, row.size)
                rest.forEachIndexed { n, i ->
                    val by = when (view.show[i].measure) { Measure.DISTANCE -> 1 / 1000.0; Measure.MOVING, Measure.STANDING, Measure.WARM_UP -> 1 / 60_000.0; Measure.AVERAGE_SPEED -> 3.6; else -> 1.0 }
                    same("${app.getString(name)} ${g.key} ${view.show[i]}", g.cells[i].value?.let { it * by }, row[2 + n])
                }
            }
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
