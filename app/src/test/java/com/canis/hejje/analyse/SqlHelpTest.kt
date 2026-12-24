package com.canis.hejje.analyse

import com.canis.hejje.domain.Spot
import com.canis.hejje.domain.SqlEdits
import com.canis.hejje.domain.SqlHelp
import com.canis.hejje.domain.SqlShape
import com.canis.hejje.domain.SqlSpot
import com.canis.hejje.domain.SqlText
import com.canis.hejje.domain.SqlTrips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The help around the editor: what it offers, undoes and reads out of a query. Unsure means no help, never wrong help. */
class SqlHelpTest {
    /** Offers where the bar | stands. */
    private fun offers(sql: String): List<String> = sql.indexOf('|').let { SqlHelp.offers(sql.replace("|", ""), it) }.map { it.text }

    @Test fun offers_whatFitsThere() {
        assertEquals(SqlText.TABLES.map { it.name }, offers("select * from |"))
        assertEquals(listOf("trips", "trip_tags"), offers("select * from tri|").sorted().reversed().sortedBy { it != "trips" })
        assertEquals("km", offers("select k| from trips").first())
        assertTrue("only of that table", offers("select r.| from trips t join readings r on r.trip_id = t.id").let { "coolant_c" in it && "to_place" !in it })
        assertTrue("moving_min" in offers("select mov| from trips"))
        assertTrue("a column by its later words", "peak_coolant_c" in offers("select cool| from trips"))
        assertTrue("sum(" in offers("select su|")); assertTrue("group by" in offers("select 1 from trips gro|"))
    }

    @Test fun offers_nothing_whereNothingBelongs() {
        for (s in listOf("|", "select |", "select 12|", "select 'tri|", "select 'tri|'", "-- tri|", "select 1 /* tri|", "select tri|ps", "select x.|")) assertEquals(s, emptyList<String>(), offers(s))
        assertTrue("after a closed text", offers("select 'a' fr|").contains("from"))
        assertTrue("after a comment's line", offers("-- a\nsel|").contains("select"))
    }

    @Test fun everyPlaceInAQuery_canBeTypedAt() {
        for (s in listOf("select \"a b\", 'x''y' -- c\nfrom [trips] t /* d */ where (km > 1.5);", "'", "((", "))", "", "select from from, ,", "ಕಿಮೀ 🐅 '🐅")) for (i in 0..s.length) {
            SqlHelp.offers(s, i).forEach { assertTrue(it.from in 0..i) }
            SqlShape.of(s.take(i)); SqlTrips.ask(s.take(i)); SqlSpot.add(s.take(i), Spot(1.0, 2.0))
        }
    }

    @Test fun aNewLine_beginsUnderTheOneBefore() {
        assertEquals("  ", SqlHelp.indent("a\n  b", "a\n  b\n", 6)); assertEquals("", SqlHelp.indent("a", "a\n", 2)); assertEquals("", SqlHelp.indent("  a", "  ab", 4))
        assertEquals("pasted as it is", "", SqlHelp.indent("  a", "  a\nb\n", 6))
    }

    @Test fun undo_goesAWordAtATime_andRedoComesBack() {
        val e = SqlEdits()
        var now = ""
        fun type(s: String) = s.forEach { c -> e.change(SqlEdits.Step(now, now.length), now + c); now += c }
        fun undo() { now = e.undo(SqlEdits.Step(now, now.length))!!.text }
        type("select km")
        undo(); assertEquals("select", now.trim()); undo(); assertEquals("", now); assertFalse(e.canUndo)
        now = e.redo(SqlEdits.Step(now, 0))!!.text; now = e.redo(SqlEdits.Step(now, 0))!!.text
        assertEquals("select km", now); assertFalse(e.canRedo)
        e.change(SqlEdits.Step(now, 9), "x"); now = "x"; undo(); assertEquals("select km", now)
        type("h"); assertFalse("typed on: nothing ahead", e.canRedo)
        val many = SqlEdits(3)
        repeat(9) { many.change(SqlEdits.Step("$it", 0), "${it + 1}") }
        var n = 0
        while (many.undo(SqlEdits.Step("", 0)) != null) n++
        assertEquals(3, n)
    }

    @Test fun tripsAreAskedFor_onlyWhereThatIsClear() {
        assertEquals("select month , group_concat(distinct \"t\".id) from trips t group by month", SqlTrips.ask("select month from trips t group by month"))
        assertEquals("select km , cast(\"trips\".id as text) from trips", SqlTrips.ask("select km from trips"))
        assertTrue(SqlTrips.ask("select sum(metres) from readings")!!.contains("group_concat(distinct \"readings\".trip_id)"))
        for (s in listOf(
            "select 1", "select distinct month from trips", "select km from trips union select km from trips", "select a.km from trips a join trips b on a.id = b.id", "select name from places",
            "with trips as (select 1 as id) select id from trips", "select * from (select km from trips)", "values (1)", "select km from trips)",
        )) assertNull(s, SqlTrips.ask(s))
        assertNotNull("a select inside is not the last one", SqlTrips.ask("select km, (select max(km) from trips) as top from trips t"))
    }

    @Test fun links_areOnlyGiven_whenNothingElseChanged() {
        val rows = listOf(listOf<Any?>("a", 1.5), listOf<Any?>("b", null))
        assertEquals(listOf(listOf(1L, 2L), listOf(3L)), SqlTrips.ids(rows, listOf(listOf("a", 1.5, "1,2"), listOf("b", null, "3"))))
        assertNull(SqlTrips.ids(rows, listOf(listOf("a", 1.5, "1,2")))); assertNull(SqlTrips.ids(rows, listOf(listOf("b", null, "3"), listOf("a", 1.5, "1"))))
        assertEquals("no trip behind it", listOf(emptyList<Long>()), SqlTrips.ids(listOf(listOf(0L)), listOf(listOf(0L, null))))
        assertEquals("alike: the trips of both", listOf(listOf(1L, 2L), listOf(1L, 2L)), SqlTrips.ids(listOf(listOf("a"), listOf("a")), listOf(listOf("a", "1"), listOf("a", "2"))))
    }

    @Test fun aSpot_isAddedWhereItBelongs() {
        val s = Spot(12.5, -77.25, 200, "Lake\njunction")
        val a = SqlSpot.add("select month, sum(km) from trips where km > 1 or passenger = 0 -- mine\ngroup by month;", s)!!
        assertTrue(a, a.contains("where (km > 1 or passenger = 0 -- mine\n  )\n  -- within 200 m of Lake junction\n  and id in (select trip_id from readings"))
        assertTrue(a, a.contains("\ngroup by month"))
        assertTrue(SqlSpot.add("select g from hard_events order by g", s)!!.contains("hard_events\n-- within 200 m of Lake junction\nwhere (lat - 12.5)"))
        assertNull(SqlSpot.add("select 1", s)); assertNull(SqlSpot.add("select name from places", s)); assertNull(SqlSpot.add("", s))
    }
}
