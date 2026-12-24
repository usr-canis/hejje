package com.canis.hejje.domain

import com.canis.hejje.domain.SqlText.Part

/** What could be typed next in a query. */
object SqlHelp {
    val WORDS = (
        "select from where group by order having limit offset with as on join left inner cross union all except intersect distinct and or not in is null like glob between exists case when then else end " +
            "asc desc cast values recursive explain using over partition window"
        ).split(' ').toSet()
    val FUNCTIONS = "count sum avg min max total round abs coalesce ifnull nullif length lower upper substr replace trim instr printf date time datetime strftime julianday group_concat".split(' ')
    /** Offered while typing: whole beginnings, as they are written. */
    private val OFFERED = listOf("select", "from", "where", "group by", "order by", "having", "limit", "join", "left join", "and", "or", "not", "in", "is null", "is not null", "between", "like", "distinct", "case when", "then", "else", "end", "as", "asc", "desc", "with")
    private const val MOST = 12

    class Offer(val text: String, /** Where what is typed of it begins. */ val from: Int)

    /** Offers for the word that ends at [at]; none inside texts and comments. */
    fun offers(sql: String, at: Int): List<Offer> {
        if (at > sql.length) return emptyList()
        val parts = SqlText.parts(sql)
        // A comment or an open text goes on where it is being typed.
        if (at > 0 && parts[at - 1] != Part.CODE && (at == sql.length || parts[at] == parts[at - 1]) && !(parts[at - 1] != Part.COMMENT && closed(sql, at))) return emptyList()
        if (at < sql.length && (sql[at].isLetterOrDigit() || sql[at] == '_')) return emptyList()
        var from = at
        while (from > 0 && parts[from - 1] == Part.CODE && (sql[from - 1].isLetterOrDigit() || sql[from - 1] == '_')) from--
        val typed = sql.substring(from, at).lowercase()
        if (typed.firstOrNull()?.isDigit() == true) return emptyList()
        val tokens = SqlShape.tokens(sql)
        val before = tokens.filter { it.to <= from }
        val used = tables(tokens)
        val names = SqlText.TABLES.map { it.name }
        val list: List<String> = if (before.lastOrNull()?.text == "." && from > 0 && sql[from - 1] == '.') {
            used[before.getOrNull(before.size - 2)?.text]?.columns.orEmpty()
        } else if (before.lastOrNull()?.text.let { it == "from" || it == "join" }) names
        else if (typed.isEmpty()) return emptyList()
        else (used.values.distinct().ifEmpty { SqlText.TABLES }).flatMap { it.columns }.distinct() + names + FUNCTIONS.map { "$it(" } + OFFERED
        return (list.filter { it.startsWith(typed) } + list.filter { typed.length > 1 && "_$typed" in it }).distinct().filter { it != typed }.let { if (typed.isEmpty()) it else it.take(MOST) }.map { Offer(it, from) }
    }

    private fun closed(sql: String, at: Int): Boolean = SqlText.parts(sql.substring(0, at) + " x").last() == Part.CODE

    /** The tables read anywhere in the query, by every name they go by. */
    private fun tables(t: List<SqlShape.Token>): Map<String, SqlTable> = buildMap {
        t.forEachIndexed { i, x ->
            if (x.text != "from" && x.text != "join" && x.text != ",") return@forEachIndexed
            val table = SqlText.TABLES.firstOrNull { it.name == t.getOrNull(i + 1)?.text } ?: return@forEachIndexed
            put(table.name, table)
            val a = t.getOrNull(if (t.getOrNull(i + 2)?.text == "as") i + 3 else i + 2)
            if (a != null && a.word && a.text !in WORDS) put(a.text, table)
        }
    }

    /** A new line begins as far in as the one before it. */
    fun indent(old: String, new: String, cursor: Int): String {
        if (new.length != old.length + 1 || cursor !in 1..new.length || new[cursor - 1] != '\n') return ""
        return new.substring(0, cursor - 1).substringAfterLast('\n').takeWhile { it == ' ' }
    }
}

/** Undo and redo for the query being written: a word at a time, not a letter. */
class SqlEdits(private val most: Int = 200) {
    data class Step(val text: String, val cursor: Int)

    private val back = ArrayDeque<Step>()
    private val ahead = ArrayDeque<Step>()
    private var typing = false
    val canUndo: Boolean get() = back.isNotEmpty()
    val canRedo: Boolean get() = ahead.isNotEmpty()

    /** [old] is about to become [new]. */
    fun change(old: Step, new: String) {
        if (old.text == new) return
        // Letter after letter of the same word is one step.
        val one = new.length == old.text.length + 1 && old.cursor in 0..old.text.length && new.startsWith(old.text.substring(0, old.cursor))
        val letter = one && !new[old.cursor].isWhitespace()
        if (!(letter && typing && back.isNotEmpty())) {
            back.addLast(old)
            if (back.size > most) back.removeFirst()
        }
        // A space goes with the word after it.
        typing = one
        ahead.clear()
    }

    fun undo(now: Step): Step? = back.removeLastOrNull()?.also { ahead.addLast(now); typing = false }
    fun redo(now: Step): Step? = ahead.removeLastOrNull()?.also { back.addLast(now); typing = false }
}
