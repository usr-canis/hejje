package com.canis.hejje.domain

import java.math.BigDecimal

/** Comma-separated values as spreadsheets read them: RFC 4180, UTF-8 with its mark, a point in decimals everywhere. */
object Csv {
    fun text(columns: List<String>, rows: Sequence<List<Any?>>): String = buildString {
        append('\uFEFF')
        append(columns.joinToString(",") { field(it) }).append("\r\n")
        for (r in rows) append(r.joinToString(",") { field(it) }).append("\r\n")
    }

    /** Null is an empty field. Numbers are as exact as they are known. */
    fun field(v: Any?): String = when (v) {
        null -> ""
        is Double -> if (v.isFinite()) BigDecimal(v.toString()).stripTrailingZeros().toPlainString() else ""
        is Number -> v.toString()
        is ByteArray -> v.joinToString("") { "%02x".format(it) }
        else -> v.toString().let { s ->
            // A spreadsheet would run a text that begins like a formula.
            val safe = if (s.isNotEmpty() && s[0] in "=+-@\t\r") "'$s" else s
            if (safe.any { it in "\",\r\n" } || safe != safe.trim()) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
        }
    }
}
