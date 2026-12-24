package com.canis.hejje.domain

import com.canis.hejje.data.QueryError
import com.canis.hejje.data.QueryError.Kind

/** One column of a table queries can read. The words shown for it are in the app's texts, by its name. */
class SqlTable(val name: String, val columns: List<String>)

/** Looks at the text of a query before and after the database does. It never changes what it means. */
object SqlText {
    val TABLES = listOf(
        SqlTable(
            "trips",
            ("id date start started ended year month week weekday day_no hour from_place to_place vehicle vehicle_id tags note passenger km total_min moving_min standing_min avg_kmh top_kmh cruise_kmh " +
                "hard_brakes hard_accels climb_m fuel_l kmpl obd_km obd_fuel_l idle_fuel_l fuel_unit peak_coolant_c warmup_min avg_rpm rpm_min peak_rpm start_volts obd_min recorded_min").split(' '),
        ),
        SqlTable(
            "readings",
            ("trip_id at sec seconds lat lon metres moving_sec standing_sec kmh max_kmh altitude_m coolant_c rpm peak_rpm rpm_moving rpm_sec volts fuel_ml idle_fuel_ml fuel_sec obd_sec").split(' '),
        ),
        SqlTable("stops", "trip_id at minutes engine_on_min place lat lon".split(' ')),
        SqlTable("hard_events", "trip_id at kind g lat lon".split(' ')),
        SqlTable("trip_tags", "trip_id tag".split(' ')),
        SqlTable("places", "name lat lon radius_m".split(' ')),
    )

    /** Columns that hold text; all others are numbers. */
    val WORDY = "date start started ended year month week weekday from_place to_place vehicle tags note fuel_unit at place kind tag name".split(' ').toSet()

    /** The unit a column's figures are in, read off the end of its name. */
    fun unit(column: String): String? = when {
        column in WORDY || column == "day_no" -> null
        column == "km" || column.endsWith("_km") -> "km"
        column == "kmh" || column.endsWith("_kmh") -> "km/h"
        column == "kmpl" -> "km/L"
        column.endsWith("_min") || column == "minutes" -> "min"
        column.endsWith("_sec") || column == "sec" || column == "seconds" -> "s"
        column.endsWith("_l") -> "L"
        column.endsWith("_ml") -> "ml"
        column.endsWith("_c") -> "°C"
        column.endsWith("volts") -> "V"
        column == "rpm" || column.endsWith("_rpm") || column == "rpm_moving" -> "rpm"
        column == "metres" || column.endsWith("_m") -> "m"
        column == "lat" || column == "lon" -> "°"
        column == "g" -> "g"
        else -> null
    }

    /** What each character of [sql] is: code, or inside a text, a quoted name or a comment. */
    enum class Part { CODE, TEXT, NAME, COMMENT }

    fun parts(sql: String): Array<Part> {
        val out = Array(sql.length) { Part.CODE }
        var i = 0
        fun until(end: Int, p: Part) { val e = end.coerceAtMost(sql.length); while (i < e) out[i++] = p }
        while (i < sql.length) when {
            sql.startsWith("--", i) -> until(sql.indexOf('\n', i).let { if (it < 0) sql.length else it }, Part.COMMENT)
            sql.startsWith("/*", i) -> until(sql.indexOf("*/", i + 2).let { if (it < 0) sql.length else it + 2 }, Part.COMMENT)
            sql[i] in "'\"`[" -> {
                val close = if (sql[i] == '[') ']' else sql[i]
                var j = i + 1
                // A doubled quote stands for itself.
                while (j < sql.length) if (sql[j] == close) { if (close != ']' && sql.getOrNull(j + 1) == close) j += 2 else break } else j++
                until(j + 1, if (sql[i] == '\'') Part.TEXT else Part.NAME)
            }
            else -> i++
        }
        return out
    }

    /** [sql] as the one reading statement it must be, without a last semicolon. */
    fun single(sql: String): String {
        val p = parts(sql)
        val code = String(CharArray(sql.length) { if (p[it] == Part.CODE) sql[it] else if (p[it] == Part.COMMENT) ' ' else '_' })
        if (code.isBlank()) throw QueryError(Kind.EMPTY)
        val end = code.indexOf(';')
        if (end >= 0 && code.substring(end + 1).any { it != ';' && !it.isWhitespace() }) throw QueryError(Kind.MORE_THAN_ONE)
        val word = code.trimStart(' ', '\n', '\t', '\r', '(').takeWhile { it.isLetter() }.lowercase()
        if (word !in setOf("select", "with", "values")) throw QueryError(Kind.NOT_READING, word)
        return if (end >= 0) sql.substring(0, end) else sql
    }

    /** SQLite's message as something that can be said in plain words. */
    fun explain(message: String): QueryError {
        val m = message.substringBefore(" (code ").substringBefore(", while compiling")
        Regex("no such table: (\\S+)").find(m)?.let { return QueryError(Kind.NO_SUCH_TABLE, it.groupValues[1]) }
        Regex("no such column: (\\S+)").find(m)?.let { return QueryError(Kind.NO_SUCH_COLUMN, it.groupValues[1]) }
        Regex("near \"(.*?)\": syntax error", RegexOption.DOT_MATCHES_ALL).find(m)?.let { return QueryError(Kind.NEAR, it.groupValues[1]) }
        if ("incomplete input" in m) return QueryError(Kind.CUT_SHORT)
        if ("readonly" in m || "read-only" in m) return QueryError(Kind.NOT_READING)
        return QueryError(Kind.OTHER, m)
    }

    /** The table or column that was probably meant. */
    fun meant(name: String, table: Boolean): String? {
        val n = name.substringAfterLast('.').trim('"', '`', '[', ']').lowercase()
        val all = if (table) TABLES.map { it.name } else TABLES.flatMap { it.columns }.distinct()
        if (n.length < 2) return null
        return all.map { it to if (n.length > 2 && (n in it || it.length > 2 && it in n)) 1 else apart(n, it) }.minBy { it.second }.takeIf { it.second <= 3 && it.second < n.length }?.first
    }

    private fun apart(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            for (j in b.indices) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
            row = next
        }
        return row[b.length]
    }
}
