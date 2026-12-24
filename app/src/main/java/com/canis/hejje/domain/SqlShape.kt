package com.canis.hejje.domain

import com.canis.hejje.domain.SqlText.Part

/**
 * The parts of a query's last select: where its clauses begin and which tables it reads. Only as much as
 * is needed to help with it; null whenever that is not certain, and then the page simply helps less.
 */
class SqlShape private constructor(val sql: String, val tokens: List<Token>, private val select: Int, private val clauses: Map<String, Int>, val with: Set<String>, val sources: List<Source>) {
    class Token(val text: String, val from: Int, val to: Int, val depth: Int, val word: Boolean)

    /** A table after from or join, as it is called in the query. */
    class Source(val table: String, val alias: String) {
        val known: SqlTable? get() = SqlText.TABLES.firstOrNull { it.name == table }
    }

    /** Puts rows together: each row of the answer can stand for many. */
    val gathers: Boolean get() {
        val from = clauses["from"] ?: tokens.size
        return "group" in clauses || "having" in clauses || (select until from).any { tokens[it].word && tokens[it].text in GATHER && tokens.getOrNull(it + 1)?.text == "(" }
    }

    val distinct: Boolean get() = tokens.getOrNull(select + 1)?.text == "distinct"

    /** Where [clause] begins in the text; null without one. */
    fun at(clause: String): Int? = clauses[clause]?.let { tokens[it].from }

    /** Where what comes after [clause] begins, or the text ends (before a last semicolon). */
    fun after(clause: String): Int {
        val i = clauses.getValue(clause)
        return clauses.values.filter { it > i }.minOrNull()?.let { tokens[it].from } ?: (tokens.lastOrNull { it.text != ";" }?.to ?: sql.length)
    }

    /** Has [word] of its own, not inside brackets, between the beginning of [clause] and the next. */
    fun has(clause: String, word: String): Boolean = tokens.any { it.depth == 0 && it.word && it.text == word && it.from > at(clause)!! && it.from < after(clause) }

    companion object {
        private val CLAUSES = listOf("from", "where", "group", "having", "window", "order", "limit")
        private val GATHER = setOf("count", "sum", "avg", "min", "max", "total", "group_concat", "string_agg")
        private val NOT_ALIAS = CLAUSES.toSet() + setOf("on", "using", "join", "left", "right", "full", "inner", "outer", "cross", "natural", "indexed", "not", "union", "except", "intersect")

        fun tokens(sql: String): List<Token> {
            val parts = SqlText.parts(sql)
            val out = ArrayList<Token>()
            var depth = 0
            var i = 0
            while (i < sql.length) {
                val c = sql[i]
                var j = i + 1
                when {
                    parts[i] != Part.CODE -> {
                        val p = parts[i]
                        // Two texts can stand side by side: each ends at its own quote, which is not needed here.
                        while (j < sql.length && parts[j] == p) j++
                        if (p == Part.NAME) out += Token(sql.substring(i, j).trim('"', '`', '[', ']').lowercase(), i, j, depth, false) else if (p == Part.TEXT) out += Token("'", i, j, depth, false)
                    }
                    c.isLetterOrDigit() || c == '_' -> {
                        while (j < sql.length && parts[j] == Part.CODE && (sql[j].isLetterOrDigit() || sql[j] == '_')) j++
                        out += Token(sql.substring(i, j).lowercase(), i, j, depth, true)
                    }
                    c.isWhitespace() -> {}
                    else -> {
                        if (c == ')') depth--
                        out += Token(c.toString(), i, j, depth, false)
                        if (c == '(') depth++
                    }
                }
                i = j
            }
            return out
        }

        fun of(sql: String): SqlShape? {
            val t = tokens(sql)
            if (t.any { it.depth < 0 }) return null
            val top = t.withIndex().filter { it.value.depth == 0 && it.value.word }
            if (top.any { it.value.text in setOf("union", "except", "intersect", "values") }) return null
            val select = top.singleOrNull { it.value.text == "select" }?.index ?: return null
            val clauses = LinkedHashMap<String, Int>()
            for ((i, x) in top) if (i > select && x.text in CLAUSES && x.text !in clauses) clauses[x.text] = i
            val with = t.take(select).withIndex().filter { (i, x) -> x.depth == 0 && x.text !in setOf("with", "recursive", "as") && (x.word || i > 0) && t.getOrNull(i + 1)?.text in setOf("as", "(") && x.text != ")" }.map { it.value.text }.toSet()
            val sources = ArrayList<Source>()
            clauses["from"]?.let { from ->
                val end = clauses.values.filter { it > from }.minOrNull() ?: t.size
                val l = t.subList(from, end).filter { it.depth == 0 }
                l.forEachIndexed { i, x ->
                    if (x.text != "from" && x.text != "join" && x.text != ",") return@forEachIndexed
                    val name = l.getOrNull(i + 1) ?: return@forEachIndexed
                    if (name.text == "(" || name.text == "'") return@forEachIndexed
                    val n = if (l.getOrNull(i + 2)?.text == "as") i + 3 else i + 2
                    val alias = l.getOrNull(n)?.takeIf { (it.word || it.text.length > 1) && it.text !in NOT_ALIAS && it.text != ";" }?.text ?: name.text
                    sources += Source(if (name.text in with) "" else name.text, alias)
                }
            }
            return SqlShape(sql, t, select, clauses, with, sources)
        }
    }
}

/** Which trips the rows of a query's answer come from, asked from the database itself. */
object SqlTrips {
    /**
     * [sql] with one more column at the end: the ids of the trips each row was made from. Null when there is
     * no telling. Adding it can change what some queries give, so its answer is only used when [ids] finds
     * everything else in it exactly as before.
     */
    fun ask(sql: String): String? {
        val s = SqlShape.of(sql) ?: return null
        val from = s.at("from") ?: return null
        if (s.distinct) return null
        val trips = s.sources.filter { it.table == "trips" }
        val by = when {
            trips.size > 1 -> return null
            trips.size == 1 -> trips[0].alias to "id"
            else -> (s.sources.firstOrNull { "trip_id" in it.known?.columns.orEmpty() } ?: return null).alias to "trip_id"
        }
        val id = "\"${by.first}\".${by.second}"
        return sql.substring(0, from) + (if (s.gathers) ", group_concat(distinct $id) " else ", cast($id as text) ") + sql.substring(from)
    }

    /** The trips of each of [rows], from the answer to [ask]; null unless the rest of it is the same, row by row. */
    fun ids(rows: List<List<Any?>>, asked: List<List<Any?>>): List<List<Long>>? {
        if (rows.size != asked.size) return null
        val same = rows.indices.all { i -> asked[i].size == rows[i].size + 1 && rows[i].indices.all { c -> same(rows[i][c], asked[i][c]) } }
        if (!same) return null
        val each = asked.map { r -> (r.last() as? String)?.split(',')?.map { it.toLongOrNull() ?: return null }.orEmpty() }
        // Two rows that look alike may have changed places: each stands for the trips of both.
        val alike = rows.indices.groupBy { rows[it] }
        return rows.indices.map { i -> alike.getValue(rows[i]).let { l -> if (l.size == 1) each[i] else l.flatMap { each[it] }.distinct() } }
    }

    private fun same(a: Any?, b: Any?) = if (a is ByteArray && b is ByteArray) a.contentEquals(b) else a == b
}

/** Writes a spot on the map into a query. */
object SqlSpot {
    /** What happened there, for each vehicle: to start from. */
    fun query(s: Spot): String =
        "select vehicle,\n  count(distinct trip_id) as trips,\n  sum(standing_sec) / 60 as standing_min,\n  sum(idle_fuel_ml) / 1000 as idle_fuel_l,\n" +
            "  case when sum(moving_sec) > 0\n    then sum(metres) / sum(moving_sec) * 3.6 end as avg_kmh\nfrom readings r\njoin trips t on t.id = r.trip_id\n" +
            "where passenger = 0\n  ${note(s)}\n  and ${AnalyseSql.circle(s, "r.")}\ngroup by vehicle_id"

    /**
     * [sql] for that spot only: the rows recorded there, or with only trips in it, the trips that passed.
     * Null when it cannot tell where the condition belongs.
     */
    fun add(sql: String, s: Spot): String? {
        val shape = SqlShape.of(sql) ?: return null
        if (shape.at("from") == null) return null
        fun of(x: SqlShape.Source) = if (shape.sources.size > 1) "\"${x.alias}\"." else ""
        val here = listOf("readings", "hard_events", "stops").firstNotNullOfOrNull { t -> shape.sources.firstOrNull { it.table == t } }
        val trips = shape.sources.firstOrNull { it.table == "trips" }
        val condition = when {
            here != null -> AnalyseSql.circle(s, of(here))
            trips != null -> "${of(trips)}id in (select trip_id from readings\n    where ${AnalyseSql.circle(s, "")})"
            else -> return null
        }
        val where = shape.at("where")
        val end = shape.after(if (where != null) "where" else "from")
        // What stood before the next clause is left as it was, also a comment at its end.
        val before = sql.substring(0, end).trimEnd()
        val rest = sql.substring(end).let { if (it.isBlank()) "" else "\n" + it.trimStart() }
        if (where == null) return "$before\n${note(s)}\nwhere $condition$rest"
        val open = where + "where".length
        val old = if (shape.has("where", "or")) before.substring(0, open) + " (" + before.substring(open).trimStart() + "\n  )" else before
        return "$old\n  ${note(s)}\n  and $condition$rest"
    }

    /** The condition alone, for a place in the text the person chose. */
    fun condition(s: Spot): String = "(${AnalyseSql.circle(s, "")})"

    private fun note(s: Spot) = "-- within ${s.radiusM} m of " + s.name.replace(Regex("\\s+"), " ").trim().ifEmpty { "this spot" }
}
