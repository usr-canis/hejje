package com.canis.hejje.ui.live

import com.canis.hejje.ui.live.Tiger.Act
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TigerTest {
    private val body = TigerBody.read(File("src/main/assets/tiger.bin").inputStream())

    private fun Tiger.Mind.run(seconds: Double, kmh: Double, parked: Boolean = false, asleep: Boolean = false) =
        repeat(Math.round(seconds * 60).toInt()) { step(1.0 / 60, kmh, parked, asleep) }

    /** `tiger/golden.txt` was recorded from the drawing the tiger was designed in: the app's moves the same. */
    @Test fun movesAsItWasDesigned() {
        val mind = Tiger.Mind()
        File("src/test/resources/tiger/golden.txt").readLines().forEach { row ->
            val (name, act, clock, pose, bones, tail) = row.split("|")
            fun nums(s: String) = s.split(",").map(String::toDouble)
            fun same(what: String, want: List<Double>, got: List<Double>, by: Double = 2e-3) {
                assertEquals("$name $what", want.size, got.size)
                want.indices.forEach { assertTrue("$name $what[$it]: ${want[it]} but ${got[it]}", abs(want[it] - got[it]) < by) }
            }
            val how = name.split(" ")
            mind.run(how[0].toDouble(), how[1].toDouble(), parked = how.size > 2)
            assertEquals(name, act, mind.act.name.lowercase())
            same("clock", nums(clock), listOf(mind.turn, mind.breath, mind.tail))
            same("pose", nums(pose), mind.pose.map { it.toDouble() })
            val m = Tiger.bones(mind.pose, body)
            same("bones", nums(bones), m.flatMap { it.toList() })
            val t = Tiger.tail(mind.pose, m[0], mind.tail)
            assertEquals(row.substringAfterLast("|").toInt(), t.size)
            same("tail", nums(tail), t.filterIndexed { i, _ -> i % 37 == 0 }.map { it.toDouble() })
        }
    }

    private operator fun <T> List<T>.component6() = this[5]

    @Test fun gait_followsTheSpeed_andDoesNotFlutterBetweenTwo() {
        val m = Tiger.Mind()
        m.run(3.0, 10.0); assertEquals(Act.WALK, m.act)
        m.run(3.0, 30.0); assertEquals(Act.TROT, m.act)
        m.run(4.0, 80.0); assertEquals(Act.RUN, m.act)
        m.run(3.0, 42.0); assertEquals(Act.RUN, m.act)
        m.run(3.0, 30.0); assertEquals(Act.TROT, m.act)
        m.run(3.0, 15.0); assertEquals(Act.TROT, m.act)
        m.run(3.0, 0.0); assertTrue(!m.act.moves)
    }

    @Test fun afterADrive_itLiesDownThenSleeps_andFoundParkedItSleepsAtOnce() {
        val m = Tiger.Mind()
        m.run(2.5, 0.0, parked = true); assertEquals(Act.LIE, m.act)
        m.run(4.0, 0.0, parked = true); assertEquals(Act.SLEEP, m.act)
        // Found asleep: the first picture already shows it lying.
        val found = Tiger.Mind()
        found.run(1.3, 0.0, parked = true, asleep = true)
        assertEquals(Act.SLEEP, found.act)
    }

    @Test fun nothingJumps_betweenTwoPictures() {
        val m = Tiger.Mind()
        var was: List<Double>? = null
        var step: List<Double>? = null
        var worst = 0.0
        for (i in 0 until 60 * 40) {
            val v = when (i / 60) { in 0..4 -> 0.0; in 5..11 -> 12.0; in 12..18 -> 35.0; in 19..27 -> 90.0; else -> 0.0 }
            m.step(1.0 / 60, v)
            val paws = Tiger.bones(m.pose, body).let { b -> (0..3).flatMap { l -> Tiger.LEGS[l][3].let { (x, y, z) -> Tiger.apply(b[7 + 3 * l], x, y, z).toList() } } }
            val now = was?.let { w -> paws.indices.map { paws[it] - w[it] } }
            // A paw may be quick, but its speed never changes all at once.
            step?.let { s -> now?.forEachIndexed { k, d -> worst = maxOf(worst, abs(d - s[k])) } }
            was = paws; step = now
        }
        println("tiger: sharpest change $worst")
        assertTrue("$worst", worst < .1)
    }

    @Test fun theZs_startAtItsHead() {
        // As on the parked card: it faces left, seen from above at a slant.
        val (right, up) = Tiger.crown(Tiger.bones(Tiger.sleep(), body), Math.toRadians(-92.0), Math.toRadians(50.0) + .17)
        assertTrue("$right to the right", right in -1.1..-.4)
        assertTrue("$up up", up in .0..0.9)
    }

    @Test fun oneRuleForItsSize_growsWithTheMap_withinLimits() {
        // At zoom 16.8 in Bengaluru, 1 m is about 1.5 dp.
        assertEquals(26.0, Tiger.size(1.494), .1)
        // In the middle it is the map's own scale: twice as close, twice as big.
        assertEquals(2.0, Tiger.size(2.4) / Tiger.size(1.2), .01)
        var was = 0.0
        for (z in 0..22) { val s = Tiger.size(156_543.0.let { 1 / (it * .974 / Math.pow(2.0, z.toDouble() + 1)) }); assertTrue(s >= was); assertTrue("$z: $s", s in 14.0..85.0); was = s }
    }
}
