package com.canis.hejje.analyse

import com.canis.hejje.domain.QueryText
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The answer of a query on the screen: each figure with the unit its column has, and nothing invented. */
class QueryTextTest {
    private fun text(columns: List<String>, rows: List<List<Any?>>, l: Locale = Locale.UK) = QueryText(columns, rows, { "${it}ms" }, locale = l)
    private fun one(name: String, v: Any?, l: Locale = Locale.UK) = text(listOf(name), listOf(listOf(v)), l).columns[0].text(v)

    @Test fun eachFigure_hasTheUnitOfItsColumn() {
        for ((name, v, shown) in listOf(
            Triple("km", 12.345, "12.3 km"), Triple("sum_km", 1234.5, "1,235 km"), Triple("km", 7L, "7.0 km"), Triple("avg_kmh", 41.6, "42 km/h"), Triple("kmpl", 15.26, "15.3 km/L"),
            Triple("moving_min", 2.5, "150000ms"), Triple("minutes", 3L, "180000ms"), Triple("total_min", -1.5, "-1.5 min"), Triple("fuel_l", 4.256, "4.26 L"), Triple("sum_fuel_l", 42.56, "42.6 L"), Triple("idle_fuel_ml", 9.87, "9.9 ml"),
            Triple("peak_coolant_c", 91.0, "91 °C"), Triple("start_volts", 12.44, "12.4 V"), Triple("avg_rpm", 1834.6, "1,835 rpm"), Triple("climb_m", 1234.4, "1,234 m"), Triple("metres", 61.0, "61 m"),
            Triple("lat", 12.9716001, "12.97160"), Triple("hard_brakes_per_100_km", 3.14, "3.1"), Triple("trips", 12345L, "12,345"), Triple("anything", 1234.567, "1,234.57"), Triple("anything", .12345, "0.1235"),
            Triple("anything", 12000.0, "12,000"), Triple("anything", 0.0, "0"), Triple("id", 12345L, "12345"), Triple("trip_id", 12345L, "12345"), Triple("year", 2026L, "2026"), Triple("hour", 8L, "8"), Triple("day_no", 0L, "0"),
            Triple("KM", 5.0, "5.0 km"), Triple("min(km)", 5.25, "5.25"),
        )) assertEquals(name, shown, one(name, v))
    }

    @Test fun oneColumn_hasOneNumberOfDecimals() {
        val t = text(listOf("km"), listOf(listOf(3.14159), listOf(250.0), listOf(null)))
        assertEquals(listOf("3 km", "250 km", "–"), listOf(3.14159, 250.0, null).map(t.columns[0].text))
    }

    @Test fun german_hasACommaForDecimals() {
        assertEquals("12,3 km", one("km", 12.345, Locale.GERMANY)); assertEquals("1.235 km", one("km", 1234.5, Locale.GERMANY)); assertEquals("4,26 L", one("fuel_l", 4.256, Locale.GERMANY))
        assertEquals("1.234,57", one("anything", 1234.567, Locale.GERMANY)); assertEquals("0,1235", one("anything", .12345, Locale.GERMANY)); assertEquals("12.345", one("trips", 12345L, Locale.GERMANY))
        assertEquals("12,97160", one("lat", 12.9716001, Locale.GERMANY)); assertEquals("2026", one("year", 2026L, Locale.GERMANY)); assertEquals("-1,5 min", one("min", -1.5, Locale.GERMANY))
        val was = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try { assertEquals("the raw answer is as the database has it", "1234.5", QueryText.rawValue(1234.5)) } finally { Locale.setDefault(was) }
    }

    @Test fun nothing_text_andBlobs() {
        val t = text(listOf("a", "b", "c", "km"), listOf(listOf(null, "x", byteArrayOf(1, 2, 3), 1.0), listOf(null, 5L, null, "far")))
        assertEquals(listOf(false, false, false, false), t.columns.map { it.number })
        assertEquals(listOf("–", "x", "(3 bytes)", "1.0"), t.columns.map { it.text(listOf(null, "x", byteArrayOf(1, 2, 3), 1.0)[it.index]) })
        assertEquals("text in a column of km is no distance", "far", t.columns[3].text("far"))
        assertTrue(text(emptyList(), emptyList()).columns.isEmpty())
        assertFalse(text(listOf("km"), emptyList()).columns[0].number)
    }

    @Test fun titles_arePlainWords() {
        for ((name, title) in mapOf(
            "km" to "Distance", "sum_km" to "Distance, total", "sum_standing_min" to "Standing still, total", "highest_top_kmh" to "Top speed, highest", "avg_kmh" to "Average speed", "avg_rpm" to "Average RPM", "lowest_kmpl" to "Economy, lowest",
            "avg_peak_coolant_c" to "Peak coolant, average", "trips" to "Trips", "from_place" to "From place", "min" to "Time", "max_km" to "Distance, highest", "fuel_l" to "Fuel", "idle_fuel_ml" to "Idle fuel",
            "sum(km)" to "sum(km)", "My Kilometres" to "My Kilometres", "ದೂರ" to "ದೂರ", "at" to "Time",
        )) assertEquals(name, title, QueryText.title(name))
    }

    @Test fun aChart_saysWhatItsNumbersAre() {
        val slope = text(listOf("steepness_from_percent", "avg_rpm"), listOf(listOf(0L, 1600.0), listOf(5L, 1550.0)))
        assertEquals("Steepness, from", slope.axis); assertEquals("5%", slope.short(5L)); assertEquals("Steepness from 5%", slope.named(listOf(5L, 1550.0)))
        val plain = text(listOf("steepness_from", "avg_rpm"), listOf(listOf(0L, 1600.0), listOf(5L, 1550.0)))
        assertEquals("Steepness, from", plain.axis); assertEquals("Steepness from 5", plain.named(listOf(5L, 1550.0)))
        assertEquals("Coolant from 85 °C", text(listOf("coolant_from_c", "km"), listOf(listOf(85L, 1.0))).named(listOf(85L, 1.0)))
        val hour = text(listOf("hour", "km"), listOf(listOf("08", 1.0), listOf("18", 2.0)))
        assertEquals("Hour", hour.axis); assertEquals("Hour 18", hour.named(listOf("18", 2.0)))
        assertEquals("Oct 2026", text(listOf("month", "km"), listOf(listOf("2026-10", 1.0))).named(listOf("2026-10", 1.0)))
        assertEquals("Week of 2 Nov 2026", text(listOf("week", "km"), listOf(listOf("2026-11-02", 1.0))).named(listOf("2026-11-02", 1.0)))
        assertEquals("From place", QueryText.title("from_place"))
        assertEquals("4.5%", text(listOf("idle_percent"), listOf(listOf(4.49))).let { it.columns[0].text(4.49) })
    }

    @Test fun aChart_onlyWhereOneSaysSomething() {
        fun months(vararg m: String?) = text(listOf("month", "km"), m.mapIndexed { i, x -> listOf(x, i * 1.5) })
        assertTrue(months("2026-09", "2026-10").let { it.chart && it.inOrder })
        months("2026-10", "2026-09").let { assertTrue(it.chart); assertFalse("sorted by something else", it.inOrder) }
        assertFalse("the same month twice", months("2026-10", "2026-10").inOrder); assertFalse(months(null, "2026-10").inOrder)
        assertFalse("one row is no chart", months("2026-10").chart); assertFalse(months().chart)
        assertTrue(text(listOf("hour", "trips"), listOf(listOf(9L, 2L), listOf(10L, 3L))).let { it.chart && it.inOrder && it.label!!.name == "hour" && it.figures.map { f -> f.name } == listOf("trips") })
        assertTrue("numbers in the order of numbers", text(listOf("coolant_from_c", "avg_rpm"), listOf(listOf(90L, 1.0), listOf(100L, 2.0))).let { it.chart && it.inOrder })
        assertTrue("Mon to Sun", text(listOf("weekday", "km"), listOf(listOf("Mon", 1.0), listOf("Fri", 2.0))).inOrder)
        text(listOf("place", "km"), listOf(listOf("A", 1.0), listOf("B", 2.0))).let { assertTrue(it.chart); assertFalse(it.inOrder) }
        text(listOf("id", "km"), listOf(listOf(1L, 1.0), listOf(2L, 2.0))).let { assertNull("a trip's number names nothing", it.label); assertFalse(it.chart) }
        assertFalse("figures only", text(listOf("km", "trips"), listOf(listOf(1.0, 1L), listOf(2.0, 2L))).chart)
        assertFalse("words only", text(listOf("place", "note"), listOf(listOf("A", "b"), listOf("B", "c"))).chart)
        assertFalse("places belong on a map", text(listOf("at", "lat", "lon", "g"), listOf(listOf("a", 1.0, 2.0, .3), listOf("b", 1.0, 2.0, .4))).chart)
        fun many(n: Int) = text(listOf("day_no", "km"), List(n) { listOf(it.toLong(), 1.0) }).chart
        assertTrue(many(QueryText.MOST)); assertFalse(many(QueryText.MOST + 1))
    }

    @Test fun raw_isWhatTheDatabaseGave_inLine() {
        assertEquals(
            listOf("place |   km", "------+-----", "A     |  1.5", "NULL  | NULL", "B\\nC  |   12"),
            QueryText.raw(listOf("place", "km"), listOf(listOf("A", 1.5), listOf(null, null), listOf("B\nC", 12L))),
        )
        assertEquals("only NULL: like text", listOf("a", "----", "NULL"), QueryText.raw(listOf("a"), listOf(listOf(null))))
        assertEquals(listOf("a | b", "--+--"), QueryText.raw(listOf("a", "b"), emptyList()))
        val long = "x".repeat(500)
        val r = QueryText.raw(listOf("note", "km"), listOf(listOf(long, 1.0), listOf("short", 22.5)))
        assertEquals("shown whole", "$long |  1.0", r[2]); assertEquals("the others stay near", "short" + " ".repeat(43) + " | 22.5", r[3]); assertEquals(48 + 3 + 4, r[1].length)
        assertEquals("x'00ff'", QueryText.rawValue(byteArrayOf(0, -1))); assertEquals("x'" + "07".repeat(24) + "…'", QueryText.rawValue(ByteArray(25) { 7 })); assertEquals("a\\r\\nb", QueryText.rawValue("a\r\nb"))
    }

    /** "%Y-%W" looks like a month and is a week: it once closed the app. */
    @Test fun shortNames_onlyReadAMonthAsAMonth() {
        fun short(name: String, v: String) = QueryText(listOf(name, "km"), listOf(listOf(v, 1.0), listOf("z", 2.0)), { "" }, locale = Locale.UK).short(v)
        assertEquals("2026-45", short("week", "2026-45"))
        assertEquals("2026-05", short("week", "2026-05"))
        assertEquals("2026-45", short("month", "2026-45"))
        assertEquals("Nov", short("month", "2026-11"))
        assertEquals("03/11", short("date", "2026-11-03"))
    }

    @Test fun fuel_isInTheUnitOfTheCars_orInNone() {
        fun text(unit: String?) = QueryText(listOf("fuel_l", "kmpl", "idle_fuel_ml"), listOf(listOf(4.0, 15.5, 20.0)), { "" }, unit, Locale.UK).columns.zip(listOf(4.0, 15.5, 20.0)).map { (c, v) -> c.text(v) }
        assertEquals(listOf("4.00 L", "15.5 km/L", "20.0 ml"), text("L"))
        assertEquals(listOf("4.00 kg", "15.5 km/kg", "20.0 g"), text("kg"))
        assertEquals(listOf("4.00", "15.5", "20.0"), text(null))
    }

    /** SQLite on Android 8 answers "select t.week" with a column called "t.week". */
    @Test fun columns_areReadTheSame_withTheirTableInFront() {
        val rows = listOf(listOf<Any?>("2026-11-02", 12.5, 90.0), listOf<Any?>("2026-11-09", 8.0, 30.0))
        val a = QueryText(listOf("t.week", "t.km", "total_moving_min"), rows, { "$it ms" }, locale = Locale.UK)
        val b = QueryText(listOf("week", "km", "total_moving_min"), rows, { "$it ms" }, locale = Locale.UK)
        assertTrue(a.chart && a.inOrder)
        assertEquals(b.columns.map { it.title }, a.columns.map { it.title })
        assertEquals(b.columns.map { it.text(rows[0][it.index]) }, a.columns.map { it.text(rows[0][it.index]) })
        assertTrue(QueryText(listOf("t.id", "t.km"), listOf(listOf(1L, 2.0), listOf(2L, 3.0)), { "" }).label == null)
    }
}
