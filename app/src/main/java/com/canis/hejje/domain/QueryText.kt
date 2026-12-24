package com.canis.hejje.domain

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * How the answer of a query is shown. The unit is read off the end of a column's name, as in the tables
 * (km, min, l, kmh…); the raw answer is always one touch away. [fuelUnit] is kg when all trips burn CNG,
 * and null when some do: a figure then goes without a unit.
 */
class QueryText(columns: List<String>, private val rows: List<List<Any?>>, private val duration: (Long) -> String, private val fuelUnit: String? = "L", private val locale: Locale = Locale.getDefault()) {
    class Column(val name: String, val index: Int, val number: Boolean, val title: String, val text: (Any?) -> String) {
        /** Without the table it came from: SQLite on Android 8 calls "t.week" just that, later ones "week". */
        val plain: String = plain(name)
    }

    val columns: List<Column> = columns.mapIndexed { i, name ->
        val v = rows.mapNotNull { it[i] }
        val number = v.isNotEmpty() && v.all { it is Number }
        val f = if (number) format(name, v.maxOf { abs((it as Number).toDouble()) }) else { x -> if (x is ByteArray) "(${x.size} bytes)" else x.toString() }
        Column(name, i, number, title(name)) { x -> if (x == null) NONE else f(x) }
    }

    /** Says which trip a row is about. */
    val id: Column? = this.columns.firstOrNull { it.number && it.plain == "trip_id" } ?: this.columns.firstOrNull { it.number && it.plain == "id" }
    /** Rows with a position belong on a map. */
    val lat: Column? = this.columns.firstOrNull { it.number && it.plain == "lat" }
    val lon: Column? = this.columns.firstOrNull { it.number && it.plain == "lon" }
    val map: Boolean = lat != null && lon != null && rows.any { at(it) != null }

    fun at(row: List<Any?>): Pair<Double, Double>? {
        val a = (row[(lat ?: return null).index] as? Number)?.toDouble() ?: return null
        val b = (row[(lon ?: return null).index] as? Number)?.toDouble() ?: return null
        return (a to b).takeIf { a in -85.0..85.0 && b in -180.0..180.0 }
    }

    private val first = this.columns.firstOrNull { it != id }
    /** The column that names the rows, when a chart makes sense. */
    val label: Column? = first?.takeIf { (!it.number || TIME.matches(it.plain) || it.plain.contains("_from")) && !ID.matches(it.plain) }
    val figures: List<Column> = this.columns.filter { it.number && it != label && !ID.matches(it.plain) && it.plain !in setOf("lat", "lon") }
    val chart: Boolean = label != null && figures.isNotEmpty() && rows.size in 2..MOST && this.columns.none { it.plain in setOf("lat", "lon") }

    /** The rows follow each other in time, or along a number: columns beside each other, else bars. */
    val inOrder: Boolean = label != null && (label.number || TIME.matches(label.plain)) &&
        (label.plain == "weekday" || rows.map { it[label.index] }.let { l -> l.all { it != null } && l.zipWithNext().all { (a, b) -> if (a is Number && b is Number) a.toDouble() < b.toDouble() else a.toString() < b.toString() } })

    private fun format(name: String, most: Double): (Any) -> String {
        // Where a group begins has the unit of what is grouped.
        val n = base(plain(name))
        fun ends(vararg s: String) = s.any { n == it || n.endsWith("_$it") }
        fun fix(d: Int, unit: String = ""): (Any) -> String = { v -> String.format(locale, "%,.${d}f", (v as Number).toDouble()) + unit }
        return when {
            ends("id", "year", "day_no", "hour", "sec") -> { v -> if (v is Double) plain(v) else v.toString() }
            n.contains("per_100_km") -> fix(1)
            ends("kmh") -> fix(0, " km/h")
            // Shares: whole ones without a decimal.
            ends("percent") -> { v -> (v as Number).toDouble().let { String.format(locale, if (it == Math.rint(it)) "%,.0f" else "%,.1f", it) + "%" } }
            ends("kmpl") -> fix(1, fuelUnit?.let { " km/$it" }.orEmpty())
            ends("km") -> fix(if (most < 100) 1 else 0, " km")
            ends("min", "minutes") -> { v -> (v as Number).toDouble().let { if (it < 0) String.format(locale, "%.1f min", it) else duration((it * 60_000).roundToLong()) } }
            ends("fuel_l", "l") -> fix(if (most < 10) 2 else 1, fuelUnit?.let { " $it" }.orEmpty())
            ends("ml") -> fix(1, when (fuelUnit) { "L" -> " ml"; "kg" -> " g"; else -> "" })
            ends("c") -> fix(0, " °C")
            ends("volts") -> fix(1, " V")
            ends("rpm") -> fix(0, " rpm")
            ends("m", "metres") -> fix(0, " m")
            ends("lat", "lon") -> { v -> String.format(locale, "%.5f", (v as Number).toDouble()) }
            else -> { v -> if (v is Double) plain(v) else String.format(locale, "%,d", (v as Number).toLong()) }
        }
    }

    private fun plain(v: Double): String = if (v == Math.rint(v) && abs(v) < 1e15) String.format(locale, "%,d", v.toLong()) else String.format(locale, if (abs(v) < 1) "%.4f" else "%,.2f", v)

    /** What the numbers or names under a chart are: "Hour", "Steepness, from". */
    val axis: String get() = label?.title.orEmpty()

    /** One row, called so that it is understood by itself: "Hour 18", "Steepness from 5"; a month or a place already is. */
    fun named(row: List<Any?>): String {
        val l = label ?: return ""
        val s = l.text(row[l.index])
        runCatching { java.time.YearMonth.parse(s) }.getOrNull()?.let { return it.format(java.time.format.DateTimeFormatter.ofPattern("MMM yyyy", locale)) }
        runCatching { java.time.LocalDate.parse(s) }.getOrNull()?.let { return (if (l.plain == "week") "Week of " else "") + it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", locale)) }
        return if (!NUMBER.matches(s)) s else if (isFrom(l.plain)) title(base(l.plain)) + " from " + s else l.title + " " + s
    }

    /** Room for a few letters under a column. */
    fun short(v: Any?): String {
        val s = label?.text?.invoke(v) ?: return NONE
        val month = if (label.plain == "month") runCatching { java.time.YearMonth.parse(s) }.getOrNull() else null
        return when {
            month != null -> month.month.getDisplayName(java.time.format.TextStyle.SHORT, locale)
            s.matches(DAY) -> s.substring(8, 10) + "/" + s.substring(5, 7)
            else -> s.take(8)
        }
    }

    companion object {
        private val DAY = Regex("\\d{4}-\\d\\d-\\d\\d.*")
        const val NONE = "–"
        const val MOST = 400
        private val TIME = Regex("(?i)date|day|week|weekday|month|year|hour|start|started|ended|at|day_no|t|time")
        private val ID = Regex("(?i)(trip_)?id")
        private val NUMBER = Regex("-?\\d[\\d.,\u00a0\u202f]*( ?[^\\d\\s]{1,5})?")
        private fun isFrom(n: String) = n.endsWith("_from") || "_from_" in n
        private fun base(n: String) = if (isFrom(n)) n.replaceFirst(Regex("_from(?=_|$)"), "") else n
        fun isId(name: String) = ID.matches(plain(name))
        private val WORDS = mapOf(
            "km" to "Distance", "kmpl" to "Economy", "moving_min" to "Moving", "standing_min" to "Standing still", "total_min" to "Total time", "kmh" to "Speed", "at" to "Time",
            "min" to "Time", "minutes" to "Time", "rpm" to "RPM", "avg_rpm" to "Average RPM", "peak_rpm" to "Top RPM", "avg_kmh" to "Average speed", "top_kmh" to "Top speed",
        )
        private val WAYS = mapOf("avg" to "average", "average" to "average", "max" to "highest", "highest" to "highest", "min" to "lowest", "lowest" to "lowest", "sum" to "total", "total" to "total")

        private val FROM = Regex("\\w+\\.\\w+")
        fun plain(name: String): String = (if (FROM.matches(name)) name.substringAfter('.') else name).lowercase()

        /** "sum_standing_min" is "Standing still, total"; a name of your own stays as you wrote it. */
        fun title(name: String): String {
            val n = plain(name)
            WORDS[n]?.let { return it }
            if (isFrom(n)) return title(base(n)) + ", from"
            val way = WAYS[n.substringBefore('_')].takeIf { '_' in n }
            val rest = if (way != null) n.substringAfter('_') else n
            if (way != null) WORDS[rest]?.let { return "$it, $way" }
            if (!n.matches(Regex("[a-z0-9_]+"))) return name
            val words = rest.replace(Regex("_(km|min|l|c|kmh|m|ml|sec|percent)$"), "").replace('_', ' ').trim().ifEmpty { rest }
            return words.replaceFirstChar { it.uppercase() } + if (way != null) ", $way" else ""
        }

        /** The answer as the database gave it, as text in lines: names, then rows, NULL where there is nothing. */
        fun raw(columns: List<String>, rows: List<List<Any?>>): List<String> {
            val all = rows.map { r -> r.map(::rawValue) }
            val number = columns.indices.map { i -> rows.any { it[i] != null } && rows.all { it[i] == null || it[i] is Number } }
            // A very long text does not push everything after it out of reach.
            val width = columns.indices.map { i -> maxOf(columns[i].length, all.maxOfOrNull { it[i].length } ?: 0).coerceAtMost(48) }
            fun line(r: List<String>) = r.indices.joinToString(" | ") { i -> if (number[i]) r[i].padStart(width[i]) else r[i].padEnd(width[i]) }.trimEnd()
            return listOf(line(columns), width.joinToString("-+-") { "-".repeat(it) }) + all.map(::line)
        }

        fun rawValue(v: Any?): String = when (v) {
            null -> "NULL"
            is ByteArray -> "x'" + v.take(24).joinToString("") { "%02x".format(it) } + (if (v.size > 24) "…'" else "'")
            else -> v.toString().replace("\n", "\\n").replace("\r", "\\r")
        }
    }
}
