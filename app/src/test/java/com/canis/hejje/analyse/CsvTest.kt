package com.canis.hejje.analyse

import com.canis.hejje.domain.Csv
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a spreadsheet gets: the same figures, exact, with the right unit in the title, in any language. */
class CsvTest {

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
}
