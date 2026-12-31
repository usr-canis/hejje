package com.canis.hejje.obd

import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.obd.EngineVoice.Say
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EngineVoiceTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private fun live(t: Int, coolant: Float = 90f, volts: Float = 14f, mil: Boolean = false, codes: List<String> = emptyList(), lowFrom: Int? = null, status: ObdStatus = ObdStatus.LIVE) =
        ObdLive(status, ObdSample(t * 1000L, 0, speed = 50f, rpm = 2000f, coolant = coolant, volts = volts), mil = mil, codes = codes, lowSince = lowFrom?.let { it * 1000L })

    /** What is said over [seconds], by the second it is said in. */
    private fun drive(seconds: Int, v: EngineVoice = EngineVoice(), at: (Int) -> ObdLive): List<Pair<Int, Say>> = (0 until seconds).mapNotNull { t ->
        v.due(at(t), t * 1000L)?.let { v.spoken(it, t * 1000L); t to it }
    }

    @Test fun threeTimes_thenNeverAgainInThisDrive() {
        assertEquals(listOf(0, 120, 300).map { it to Say.LAMP }, drive(7200) { live(it, mil = true) })
        val back = drive(7200) { live(it, mil = it / 600 % 2 == 0) }
        assertEquals("it goes and comes back all the time", 3, back.size)
    }

    @Test fun hot_onlyWhenItStaysHot_andNotOnceItCooled() {
        assertEquals(emptyList<Any>(), drive(600) { live(it, coolant = if (it % 20 < 14) 106f else 100f) })
        assertEquals(listOf(25 to Say.HOT), drive(3600) { live(it, coolant = if (it in 10..100) 108f else 95f) })
        assertEquals("a sensor that is silent says nothing", emptyList<Any>(), drive(600) { live(it, coolant = Float.NaN) })
    }

    @Test fun battery_afterAMinute() = assertEquals(listOf(65, 185, 365).map { it to Say.BATTERY }, drive(3600) { live(it, volts = 11.9f, lowFrom = 5) })

    @Test fun together_oneAfterTheOther_theHotEngineFirst() {
        val all = drive(3600) { live(it + 100, coolant = 110f, volts = 11.9f, mil = it >= 15, lowFrom = if (it >= 15) 0 else null) }
        assertEquals(listOf(15 to Say.HOT, 35 to Say.LAMP, 55 to Say.BATTERY), all.take(3))
        assertEquals(9, all.size)
        assertTrue(all.zipWithNext().all { (a, b) -> b.first - a.first >= 20 })
    }

    @Test fun withoutTheAdapter_nothing() = assertEquals(emptyList<Any>(), drive(600) { live(it, mil = true, status = ObdStatus.LOST) })

    private class Heard(var call: Boolean = false) : EngineSpeaker.Voice {
        val all = ArrayList<String>()
        var released = 0
        override fun say(text: String, failed: () -> Unit): Boolean { if (!call) all += text; return !call }
        override fun release() { released++ }
    }

    @Test fun theWords_theCall_theSwitch_andTheNextDrive() = runBlocking {
        val c = app.container
        val heard = Heard(call = true)
        var now = 0L
        val s = EngineSpeaker(app, c.settings, c.controller, emptyFlow(), c.scope, { c.faultCodes }, { now }, heard)
        s.heard(live(0, mil = true, codes = listOf("P0301")), "a")
        assertEquals("waits for the call to end", 0, heard.all.size)
        heard.call = false; now = 5_000
        s.heard(live(5, mil = true, codes = listOf("P0301")), "a")
        assertEquals(listOf("The check engine light is on. It points to a misfire in cylinder 1. Please have it checked soon."), heard.all)
        s.heard(live(6, mil = true), null); assertEquals(1, heard.released)
        now = 10_000; s.heard(live(10, mil = true, codes = listOf("P1234")), "b")
        assertEquals("a maker's own code is not guessed", "The check engine light is on. Please have it checked soon.", heard.all.last())
        assertEquals("The engine is running a little hot, at 108 degrees. Please stop when it’s safe and let it cool.", s.text(Say.HOT, live(0, coolant = 108.2f)))
        val cat = s.text(Say.LAMP, live(0, mil = true, codes = listOf("P0420", "P0171")))
        assertEquals("The check engine light is on. It points to this: The catalytic converter cleans the exhaust less than it should. Please have it checked soon.", cat)
        c.settings.update { it.copy(engineVoice = false) }
        s.heard(live(0, mil = true), "c"); assertEquals(2, heard.all.size)
        c.settings.update { it.copy(engineVoice = true) }
    }
}
