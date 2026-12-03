package com.canis.hejje.auto

import com.canis.hejje.obd.ObdSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The car screen engine's moods: which reading picks which face, how long a face holds, and starting. */
class EngineMoodTest {
    private fun r(
        rpm: Float = 800f, throttle: Float = 0f, load: Float = 20f, coolant: Float = 90f, speed: Float = 0f,
        mil: Boolean = false, maxRpm: Int = 5500,
    ) = MoodReadings(rpm, throttle, load, coolant, speed, mil, maxRpm)

    @Test fun eachReading_picksItsMood_firstMatchWins() {
        assertEquals(Mood.IDLE, EngineMood.decide(r()))
        assertEquals(Mood.CRUISE, EngineMood.decide(r(rpm = 2000f, throttle = 20f, load = 40f, speed = 60f)))
        assertEquals(Mood.COAST, EngineMood.decide(r(rpm = 1800f, throttle = 0f, load = 0f, speed = 60f)))
        // Pedal up but the engine still working: not a fuel cut.
        assertEquals(Mood.CRUISE, EngineMood.decide(r(rpm = 1800f, throttle = 0f, load = 35f, speed = 60f)))
        assertEquals(Mood.PUSH, EngineMood.decide(r(rpm = 3000f, throttle = 85f, load = 60f, speed = 70f)))
        assertEquals(Mood.PUSH, EngineMood.decide(r(rpm = 2500f, throttle = 40f, load = 90f, speed = 70f)))
        assertEquals(Mood.COLD, EngineMood.decide(r(rpm = 1100f, coolant = 30f)))
        assertEquals(Mood.HOT, EngineMood.decide(r(coolant = 108f)))
        assertEquals(Mood.RUNNING, EngineMood.decide(r(rpm = 1500f, throttle = 10f, speed = 0f)))
        // The check-engine lamp comes first, even when hot and revving.
        assertEquals(Mood.CHECK, EngineMood.decide(r(rpm = 5000f, coolant = 110f, mil = true)))
        assertEquals(Mood.HOT, EngineMood.decide(r(rpm = 5000f, coolant = 110f)))
    }

    @Test fun revvingHigh_isSeventyPercentOfHighestRpm_onlyWhenSet() {
        // 70 % of 5,500 is 3,850.
        assertEquals(Mood.REV, EngineMood.decide(r(rpm = 3850f, throttle = 30f, speed = 40f)))
        assertEquals(Mood.CRUISE, EngineMood.decide(r(rpm = 3840f, throttle = 30f, speed = 40f)))
        assertEquals(Mood.CRUISE, EngineMood.decide(r(rpm = 6000f, throttle = 30f, speed = 40f, maxRpm = 0)))
    }

    @Test fun unknownReadings_neverPickAMood() {
        val n = Float.NaN
        assertEquals(Mood.IDLE, EngineMood.decide(r(throttle = n, load = n, coolant = n, speed = n)))
        assertEquals(Mood.CRUISE, EngineMood.decide(r(rpm = 2000f, throttle = 20f, load = n, speed = 50f)))
    }

    @Test fun aMood_holdsTwoSeconds_beforeTheNext() {
        val m = EngineMood()
        var t = 0f
        fun run(seconds: Float, reading: MoodReadings) = repeat((seconds * 10).toInt()) { t += .1f; m.update(t, reading) }
        run(3f, r())
        assertEquals(Mood.IDLE, m.mood)
        run(1f, r(rpm = 2000f, throttle = 20f, load = 40f, speed = 60f))
        assertEquals(Mood.CRUISE, m.mood) // idle had held long enough: changes at once
        run(1f, r(rpm = 3000f, throttle = 85f, load = 90f, speed = 70f))
        assertEquals(Mood.CRUISE, m.mood) // cruising only 1 s so far
        run(1.1f, r(rpm = 3000f, throttle = 85f, load = 90f, speed = 70f))
        assertEquals(Mood.PUSH, m.mood)
    }

    @Test fun adapterLostAndEngineOff_changeAtOnce() {
        val m = EngineMood()
        m.update(.1f, r())
        assertEquals(Look.IDLE, m.look)
        m.update(.2f, null)
        assertEquals(Look.NO_ADAPTER, m.look)
        assertTrue(m.look.grey)
        m.update(.3f, r(rpm = 0f))
        assertEquals(Look.OFF, m.look)
        assertEquals(Mark.ZZ, m.look.mark)
    }

    @Test fun starting_cranksCatchesAndSettles_byTheRealRpm() {
        val m = EngineMood()
        var t = 0f
        fun run(seconds: Float, rpm: Float) = repeat((seconds * 20).toInt()) { t += .05f; m.update(t, r(rpm = rpm)) }
        run(1f, 0f)
        assertEquals(Mood.OFF, m.mood)
        run(.3f, 250f)
        assertEquals(Look.CRANK_START, m.look) // eyes still closed
        run(.6f, 250f)
        assertEquals(Look.CRANKING, m.look)
        assertTrue(m.look.cranking)
        run(.5f, 1300f)
        assertEquals(Look.CAUGHT, m.look)
        run(.8f, 900f)
        assertEquals(Look.SETTLING, m.look)
        run(1f, 800f)
        assertEquals(Mood.IDLE, m.mood)
        // A start that does not catch falls back to off.
        run(3f, 0f)
        run(.5f, 250f)
        run(.2f, 0f)
        assertEquals(Mood.OFF, m.mood)
    }

    @Test fun engine_firesTwentyTimesSlower_andNotWhileCrankingOrCoasting() {
        val e = EngineMotion()
        fun s(rpm: Float, throttle: Float = 15f) = ObdSample(0, 0, speed = 0f, rpm = rpm, coolant = 90f, load = 25f, throttle = throttle)
        e.step(1 / 60f, s(1200f, 15f), 4)
        repeat(120) { e.step(1 / 60f, s(1200f, 20f), 4) }
        // 1,200 rpm is 20 turns a second: drawn as one.
        assertEquals(1f, e.turnsPerSecond, .02f)
        var lit = 0
        repeat(120) { e.step(1 / 60f, s(1200f, 20f), 4); if ((0 until 4).any { i -> e.lit(i, 4) }) lit++ }
        assertTrue("lit frames $lit", lit > 20)

        val off = EngineMotion()
        repeat(30) { off.step(1 / 60f, s(0f), 4) }
        repeat(40) {
            off.step(1 / 60f, s(250f), 4)
            assertFalse((0 until 4).any { i -> off.lit(i, 4) })
        }
        assertTrue(off.mood.look.cranking)
    }
}
