package com.canis.hejje.analyse

import com.canis.hejje.domain.Analyse
import com.canis.hejje.domain.AnalyseCsv
import com.canis.hejje.domain.AnalyseResult
import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.Csv
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Only
import com.canis.hejje.domain.Pick
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.Spot
import com.canis.hejje.domain.Way
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a spreadsheet gets: the same figures, exact, with the right unit in the title, in any language. */
class AnalyseCsvTest {
    private val today = LocalDate.of(2026, 12, 24)

    /** Reads it back as RFC 4180 says, apart from [Csv]. */
    private fun parse(text: String): List<List<String>> {
        assertTrue("the mark that says UTF-8", text.startsWith("\uFEFF"))
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val f = StringBuilder()
        var quoted = false
        var i = 1
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { f.append('"'); i++ }
                c == '"' -> quoted = !quoted
                quoted -> f.append(c)
                c == ',' -> { row += f.toString(); f.clear() }
                c == '\r' -> { assertEquals("lines end with CR LF", '\n', text[++i]); row += f.toString(); f.clear(); rows += row; row = ArrayList() }
                else -> { assertTrue("a bare line end", c != '\n'); f.append(c) }
            }
            i++
        }
        assertFalse("a quote left open", quoted)
        assertTrue("the last line ends too", row.isEmpty() && f.isEmpty())
        assertEquals("every row is as wide as the titles", setOf(rows[0].size), rows.map { it.size }.toSet())
        return rows
    }

    private fun <T> inLocale(l: Locale, block: () -> T): T {
        val was = Locale.getDefault()
        Locale.setDefault(l)
        try { return block() } finally { Locale.setDefault(was) }
    }

    @Test fun text_isReadBackAsItWas() {
        val values = listOf("plain", "a,b", "say \"hi\"", "two\nlines", "two\r\nlines", " edges ", "", "Lake O'Brien", "ಮನೆ é 🐅", "a;b")
        assertEquals(listOf(listOf("a \"b\"", "c,d"), listOf("1", "2")), parse(Csv.text(listOf("a \"b\"", "c,d"), sequenceOf(listOf<Any?>(1, 2L)))))
        assertEquals(values, parse(Csv.text(values.indices.map { "c$it" }, sequenceOf(values)))[1])
        assertEquals("\uFEFFa,b\r\n1,\r\n", Csv.text(listOf("a", "b"), sequenceOf(listOf(1L, null))))
        assertEquals("only the titles", "\uFEFFa\r\n", Csv.text(listOf("a"), emptySequence()))
    }

    @Test fun textThatLooksLikeAFormula_isMadeSafe_andNumbersStayNumbers() {
        assertEquals("'=1+1", Csv.field("=1+1"))
        assertEquals("'+91 5", Csv.field("+91 5")); assertEquals("'-x", Csv.field("-x")); assertEquals("'@SUM(A1)", Csv.field("@SUM(A1)"))
        assertEquals("\"'=HYPERLINK(\"\"x\"\",\"\"y\"\")\"", Csv.field("=HYPERLINK(\"x\",\"y\")"))
        assertEquals("'\tx", Csv.field("\tx")); assertEquals("\"'\r=x\"", Csv.field("\r=x"))
        assertEquals("a=b", Csv.field("a=b"))
        assertEquals("-12.5", Csv.field(-12.5)); assertEquals("-3", Csv.field(-3L)); assertEquals("-3", Csv.field(-3.0))
        assertEquals("a title can come from a query", "\uFEFF'=1\r\n", Csv.text(listOf("=1"), emptySequence()))
    }

    @Test fun numbers_areExact_withAPoint_inEveryLanguage() {
        for (l in listOf(Locale.GERMANY, Locale.FRANCE, Locale.forLanguageTag("ar-EG-u-nu-arab"), Locale.ROOT)) inLocale(l) {
            assertEquals("1234.5", Csv.field(1234.5)); assertEquals("0.0000001", Csv.field(1e-7)); assertEquals("12345678900000000000", Csv.field(1.23456789e19))
            assertEquals("0", Csv.field(0.0)); assertEquals("0", Csv.field(-0.0)); assertEquals("1200", Csv.field(1200.0)); assertEquals("1234567", Csv.field(1_234_567L))
            assertEquals("", Csv.field(null)); assertEquals("", Csv.field(Double.NaN)); assertEquals("", Csv.field(Double.POSITIVE_INFINITY))
            assertEquals("00ff10", Csv.field(byteArrayOf(0, -1, 16)))
            for (v in listOf(1 / 3.0, 2.5e-9, -98765.4321, Double.MAX_VALUE, 0.1 + 0.2)) assertEquals(v, Csv.field(v).toDouble(), 0.0)
        }
    }

    private fun drive(id: Long, day: Int, unit: String? = "L", passenger: Boolean = false) = DriveFacts(
        id = id, start = LocalDateTime.of(2026, 11, day, 7 + day % 12, 5, 9), vehicleId = if (unit == "kg") 3 else 1, passenger = passenger, from = "Copper Lane", to = if (id % 2 == 0L) "Mill Road, \"old\"" else null,
        tags = if (id % 3 == 0L) listOf("Work", "Errand") else emptyList(), distanceM = 7_123.456 * id, totalMs = 900_001L * id, movingMs = 700_003L * id, standingMs = 150_007L * id, topSpeed = 21.37 + id, cruising = if (id == 2L) null else 15.27,
        hardBrakes = id.toInt(), hardAccels = 1, climbM = 33.3 * id, fuel = unit?.let { .5123 * id }, fuelUnit = unit, economyM = if (unit == null) 0.0 else 7_000.0 * id, economyFuel = if (unit == null) 0.0 else .5 * id,
        idleFuel = unit?.let { .0456 }, coolant = unit?.let { 91.0 }, warmUpMs = if (unit == null) null else 333_000, rpmMs = if (unit == null) 0.0 else 1.7e9, rpmMovingMs = if (unit == null) 0 else 700_000, peakRpm = unit?.let { 4_321.5 },
        startVolts = unit?.let { 12.34 }, obdMs = 0, recordedMs = 850_000,
    )

    private val drives = listOf(drive(1, 3), drive(2, 4), drive(3, 4, null), drive(4, 20), drive(5, 21, passenger = true), drive(6, 28), drive(7, 29))

    /** Title and factor of each column, written down here on its own. */
    private fun column(p: Pick, miles: Boolean, fuel: String): Pair<String, Double> {
        val d = if (miles) "mi" else "km"
        val metre = if (miles) 1 / 1609.344 else 1 / 1000.0
        val (name, by) = when (p.measure) {
            Measure.TRIPS -> error("has a column of its own")
            Measure.DISTANCE -> "distance ($d)" to metre
            Measure.TOTAL_TIME -> "total time (min)" to 1 / 60_000.0
            Measure.MOVING -> "moving (min)" to 1 / 60_000.0
            Measure.STANDING -> "standing still (min)" to 1 / 60_000.0
            Measure.CLIMB -> if (miles) "climbed (ft)" to 1 / .3048 else "climbed (m)" to 1.0
            Measure.AVERAGE_SPEED -> "average speed ($d/h)" to 3600 * metre
            Measure.TOP_SPEED -> "top speed ($d/h)" to 3600 * metre
            Measure.CRUISING -> "cruising ($d/h)" to 3600 * metre
            // So many in 100 km are 1.609 times as many in 100 miles.
            Measure.HARD_BRAKES -> "hard braking" to if (miles && p.way == Way.PER_100_KM) 1.609344 else 1.0
            Measure.HARD_ACCELS -> "hard acceleration" to if (miles && p.way == Way.PER_100_KM) 1.609344 else 1.0
            Measure.FUEL -> "fuel used ($fuel)" to 1.0
            Measure.ECONOMY -> "economy ($d/$fuel)" to 1000 * metre
            Measure.IDLE_FUEL -> "fuel while idling ($fuel)" to 1.0
            Measure.COOLANT -> "coolant peak (°C)" to 1.0
            Measure.WARM_UP -> "warm-up (min)" to 1 / 60_000.0
            Measure.RPM -> "average RPM" to 1.0
            Measure.PEAK_RPM -> "top RPM" to 1.0
            Measure.BATTERY -> "battery at start (V)" to 1.0
        }
        return "$name, " + when (p.way) { Way.TOTAL -> "total"; Way.AVERAGE -> "average"; Way.HIGHEST -> "highest"; Way.LOWEST -> "lowest"; Way.PER_100_KM -> "per 100 $d" } to by
    }

    private fun picks(spot: Boolean) = Measure.entries.flatMap { m -> m.waysAt(spot).map { Pick(m, it) } }
    private fun result(split: Split, l: List<DriveFacts> = drives, spot: Spot? = null): AnalyseResult =
        Analyse.compute(AnalyseView(picks(spot != null), split = split, only = Only(spot = spot)), l, spot?.let { l.filter { it.id != 4L }.associate { t -> t.id to t.copy(distanceM = 312.5, standingMs = 41_000, movingMs = 25_000) } }, today)

    private fun same(what: String, expected: Double?, field: String) =
        if (expected == null) assertEquals(what, "", field) else assertTrue("$what: $expected, not $field", abs(expected - field.toDouble()) <= 1e-12 * maxOf(1.0, abs(expected)))

    private fun check(r: AnalyseResult, miles: Boolean, fuel: String, extra: Int = 0): List<List<String>> {
        val rows = parse(AnalyseCsv.table(r, miles) { "group ${it.key}" })
        val key = if (r.view.split == Split.NONE) 0 else 1
        assertEquals("trips", rows[0][key])
        val groups = if (key == 0) listOf(r.trips.size to r.all) else r.groups.map { it.trips.size to it.cells }
        assertEquals(groups.size, rows.size - 1)
        val shown = r.view.show.withIndex().filter { it.value.measure != Measure.TRIPS }
        assertEquals("nothing left out", key + 1 + 2 * shown.size + extra, rows[0].size)
        groups.forEachIndexed { g, (trips, cells) ->
            assertEquals(trips.toString(), rows[g + 1][key])
            shown.forEachIndexed { n, (i, p) ->
                val (title, by) = column(p, miles, fuel)
                val at = key + 1 + 2 * n
                assertEquals(title, rows[0][at]); assertEquals("$title, trips known", rows[0][at + 1])
                same("$p", cells[i].value?.let { it * by }, rows[g + 1][at]); assertEquals(cells[i].known.toString(), rows[g + 1][at + 1])
            }
        }
        return rows
    }

    @Test fun table_hasTheCellsInTheUnitItsTitleSays() {
        for (l in listOf(Locale.GERMANY, Locale.ROOT)) inLocale(l) { for (split in Split.entries) for (miles in listOf(false, true)) check(result(split), miles, "L") }
        for (miles in listOf(false, true)) check(result(Split.MONTH, listOf(drive(1, 3, "kg"), drive(2, 9, "kg"), drive(3, 10, null))), miles, "kg")
        check(result(Split.MONTH, emptyList()), false, "L")
        val days = check(result(Split.DAY), false, "L")
        assertEquals("day", days[0][0]); assertEquals(listOf("2026-11-03", "2026-11-04", "2026-11-05"), days.drop(1).take(3).map { it[0] })
        assertEquals("an empty day: nothing driven, no average", listOf("0", "0", "0", "", "0"), days[3].slice(1..5))
        assertEquals("2026-11-03 10:05:09", check(result(Split.TRIP), false, "L")[1][0])
        assertEquals("group 1", check(result(Split.VEHICLE), false, "L")[1][0])
        assertEquals("10", check(result(Split.HOUR), false, "L")[1][0])
    }

    @Test fun nearASpot_onlyWhatHappenedThere() {
        val spot = Spot(12.97, 77.59, 200)
        val r = result(Split.MONTH, spot = spot)
        val rows = check(r, false, "L")
        assertEquals("trip 4 never came by, 5 was as a passenger", "5", rows[1][1])
        assertEquals((5 * .3125).toString(), rows[1][rows[0].indexOf("distance (km), total")])
        val each = parse(AnalyseCsv.trips(r, false) { "car $it" })
        assertEquals(6, each.size)
        assertEquals("0.3125", each[1][each[0].indexOf("distance (km)")])
        for (whole in listOf("climbed (m)", "cruising (km/h)", "warm-up (min)", "battery at start (V)", "total time (min)")) assertFalse("$whole belongs to a whole trip", whole in each[0])
    }

    @Test fun trips_haveAllThatIsKnown_andSayTheirFuel() {
        for (miles in listOf(false, true)) {
            val r = Analyse.compute(AnalyseView(split = Split.NONE), listOf(drive(2, 9, "kg")) + drive(1, 3) + drive(3, 10, null), null, today)
            val rows = parse(AnalyseCsv.trips(r, miles) { "car $it" })
            val of = r.trips.sortedBy { it.start }
            assertEquals(listOf("started", "from", "to", "vehicle", "passenger", "tags"), rows[0].take(6)); assertEquals("fuel unit", rows[0].last())
            assertEquals(listOf("2026-11-09 16:05:09", "Copper Lane", "Mill Road, \"old\"", "car 3", "0", ""), rows[2].take(6))
            assertEquals("", rows[1][2]); assertEquals("Work; Errand", rows[3][5]); assertEquals(listOf("L", "kg", ""), rows.drop(1).map { it.last() })
            of.forEachIndexed { n, t ->
                Measure.entries.filter { it != Measure.TRIPS }.forEachIndexed { i, m ->
                    val (title, by) = column(Pick(m, m.ways[0]), miles, "unit")
                    assertEquals(title.substringBeforeLast(','), rows[0][6 + i]); same("$m of ${t.id}", Analyse.of(m, t)?.let { it * by }, rows[n + 1][6 + i])
                }
            }
        }
    }

    /** A gas car beside a petrol one, by vehicle: 5 kg must not stand in a column that says litres. */
    @Test fun litresAndKilograms_eachRowSaysWhich() {
        val l = listOf(drive(1, 3), drive(2, 4), drive(3, 5, "kg"), drive(4, 6, "kg"))
        val rows = check(result(Split.VEHICLE, l), false, "unit", extra = 1)
        assertEquals("fuel unit", rows[0].last())
        assertEquals(mapOf("group 1" to "L", "group 3" to "kg"), rows.drop(1).associate { it[0] to it.last() })
        val both = check(result(Split.NONE, l), false, "unit", extra = 1)[1]
        assertEquals("never added together", "", both.last())
        assertNotNull(parse(AnalyseCsv.table(Analyse.compute(AnalyseView(split = Split.VEHICLE), l, null, today), false) { "x" }).also { assertFalse("no fuel shown, no unit needed", "fuel unit" in it[0]) })
    }
}
