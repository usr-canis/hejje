package com.canis.hejje.analyse

import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Only
import com.canis.hejje.domain.Pick
import com.canis.hejje.domain.SavedView
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.Spot
import com.canis.hejje.domain.TimePick
import com.canis.hejje.domain.Way
import com.canis.hejje.ui.analyse.READY
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** A saved view opens as exactly what was saved, or not at all: never as something close to it. */
class SavedViewTest {
    private fun same(v: AnalyseView) = assertEquals(v, SavedView.decode(SavedView.encode(v)))

    @Test fun everyView_comesBackTheSame() {
        same(AnalyseView())
        READY.forEach { same(it.second) }
        for (m in Measure.entries) for (w in m.ways) for (s in Split.entries) same(AnalyseView(listOf(Pick(m, w)), split = s))
        for (k in TimePick.Kind.entries) for (n in listOf(0, 1, 7, 400)) same(AnalyseView(time = TimePick(k, n)))
        same(AnalyseView(time = TimePick(TimePick.Kind.RANGE, from = "2026-11-03T18:00", until = "2026-11-04T00:30")))
        same(AnalyseView(time = TimePick(TimePick.Kind.RANGE, until = "2026-11-04T00:30:15")))
        val onlys = listOf(Only.MINE, Only.PASSENGER, "v0", "v1", "v42").map { Only(who = it) } + listOf(
            Only(days = (1..7).toList()), Only(fromMin = 0, untilMin = 1439), Only(fromMin = 1200, untilMin = 1440), Only(place = "Lake O'Brien, \"old\" 🐅\n"), Only(tag = ""),
            Only(minM = 1609.344 * 3), Only(minM = .1 + .2, maxM = 1e7), Only(spot = Spot(12.971600000000001, -77.5946, 500, "Copper Lane")), Only(spot = Spot(-89.9, 179.99)),
        )
        for (o in onlys) for (t in listOf(true, false)) same(AnalyseView(only = o, table = t))
        same(AnalyseView(Measure.entries.flatMap { m -> m.ways.map { Pick(m, it) } }.take(AnalyseView.MOST), TimePick(TimePick.Kind.LAST_DAYS, 30), Split.TAG, onlys[5].copy(place = "a", tag = "b", spot = Spot(1.0, 2.0, 100)), true))
    }

    @Test fun whatWasSavedOnce_stillMeansTheSame() {
        assertEquals("left out means the first choice", AnalyseView(), SavedView.decode("{}"))
        assertEquals(
            AnalyseView(listOf(Pick(Measure.STANDING, Way.TOTAL)), TimePick(TimePick.Kind.MONTH, 1), Split.HOUR, Only("v2", listOf(1, 5), 480, 600, "a", "b", 5.0, 9.0, Spot(1.5, 2.5, 300, "c")), true),
            SavedView.decode("""{"show":[{"measure":"STANDING","way":"TOTAL"}],"time":{"kind":"MONTH","n":1},"split":"HOUR","only":{"who":"v2","days":[1,5],"fromMin":480,"untilMin":600,"place":"a","tag":"b","minM":5.0,"maxM":9.0,"spot":{"lat":1.5,"lon":2.5,"radiusM":300,"name":"c"}},"table":true}"""),
        )
    }

    @Test fun aViewFromANewerHejje_isNotShownWithoutWhatItAsksFor() {
        for (body in listOf(
            """{"weather":"RAIN"}""", """{"only":{"driver":"x"}}""", """{"time":{"kind":"ALL","zone":"UTC"}}""", """{"only":{"spot":{"lat":1.0,"lon":2.0,"shape":"square"}}}""",
            """{"show":[{"measure":"DISTANCE","way":"TOTAL","of":2}]}""", """{"show":[{"measure":"NOISE","way":"TOTAL"}]}""", """{"show":[{"measure":"DISTANCE","way":"MEDIAN"}]}""",
            """{"split":"SEASON"}""", """{"time":{"kind":"QUARTER"}}""", """{"show":[{"measure":"TRIPS","way":"HIGHEST"}]}""", """{"show":[]}""",
        )) assertNull(body, SavedView.decode(body))
        // Someone or some day this version does not know: it would quietly show the drives of all days, or of yours.
        for (body in listOf(
            """{"only":{"who":"everyone"}}""", """{"only":{"who":"v"}}""", """{"only":{"who":"van"}}""", """{"only":{"who":""}}""", """{"only":{"days":[8]}}""", """{"only":{"days":[0,1]}}""",
            """{"only":{"fromMin":-5}}""", """{"only":{"untilMin":1500}}""", """{"only":{"spot":{"lat":1.0,"lon":2.0,"radiusM":0}}}""", """{"only":{"spot":{"lat":1.0,"lon":2.0,"radiusM":-200}}}""",
            """{"only":{"spot":{"lat":91.0,"lon":2.0}}}""",
        )) assertNull(body, SavedView.decode(body))
    }

    @Test fun damaged_isNull_andNeverACrash() {
        for (body in listOf(
            "", " ", "null", "[]", "1", "\"x\"", "{", "}", "{]", "not json", "{\"show\":null}", "{\"show\":{}}", "{\"split\":3}", "{\"table\":\"maybe\"}", "{\"time\":{\"n\":\"x\"}}", "{\"time\":{\"n\":99999999999}}",
            "{\"time\":{\"kind\":\"RANGE\",\"from\":\"yesterday\"}}", "{\"time\":{\"kind\":\"RANGE\",\"until\":\"2026-02-30T00:00\"}}", "{\"time\":{\"kind\":\"YEAR\",\"n\":2147483647}}", "{\"only\":{\"spot\":{\"lat\":1.0}}}",
            "{\"only\":{\"spot\":{\"lat\":NaN,\"lon\":1.0}}}", "{\"only\":{\"minM\":\"far\"}}", "\u0000", "[".repeat(100_000), "{\"only\":".repeat(50_000),
        )) assertNull(body.take(60), SavedView.decode(body))
        val whole = SavedView.encode(AnalyseView(time = TimePick(TimePick.Kind.MONTH, 2), only = Only(tag = "Work", spot = Spot(1.0, 2.0))))
        assertNotNull(SavedView.decode(whole))
        for (i in 0 until whole.length) assertNull("cut off after $i", SavedView.decode(whole.take(i)))
    }
}
