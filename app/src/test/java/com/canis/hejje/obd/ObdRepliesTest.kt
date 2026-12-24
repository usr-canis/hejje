package com.canis.hejje.obd

import com.canis.hejje.domain.Profile
import com.canis.hejje.domain.Route
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.SegmentData
import kotlinx.coroutines.test.runTest
import com.canis.hejje.domain.HejjeJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * No reading is invented from a damaged reply, and no RPM is shown that the engine cannot turn.
 * A trip showed "top RPM 11,162" on a car whose engine stops at 5,500: an adapter error.
 */
class ObdRepliesTest {
    private val fast = listOf(Pid.SPEED, Pid.RPM, Pid.THROTTLE, Pid.LOAD)

    private fun answer(raw: String, asked: List<Int> = fast) = Elm.answer(Elm.lines(raw), asked)
    private fun Elm.Answer.value(pid: Int) = values[pid]?.let { Pid.value(pid, it) } ?: Float.NaN

    // ---- Reading replies ----------------------------------------------------------------------

    @Test fun wholeMultiFrameReply_isRead_andCutToItsByteCount() {
        // 10 bytes: 41 0D 32 | 0C 1A F8 | 11 40 | 04 66, the last frame padded to 7 bytes.
        for (last in listOf("1:11400466000000", "1:11400466")) {
            val a = answer("00A\r0:410D320C1AF8\r$last\r\r")
            assertTrue(a.bad.isEmpty())
            assertEquals(50f, a.value(Pid.SPEED), 0f)
            assertEquals(1726f, a.value(Pid.RPM), 0f)
            assertEquals(0x40 * 100f / 255f, a.value(Pid.THROTTLE), 0.01f)
            assertEquals(0x66 * 100f / 255f, a.value(Pid.LOAD), 0.01f)
        }
        // The VIN (three frames) still reads.
        assertEquals("1D4GP00R55B123456", Elm.vin(Elm.lines("014\r0: 49 02 01 31 44 34\r1: 47 50 30 30 52 35 35\r2: 42 31 32 33 34 35 36\r")))
    }

    @Test fun tailOfALateReply_isNotRead() {
        // The end of a reply that came after its request timed out: frames without their count line.
        // A 0x41 byte inside it once read as "41 0C AE 68": 11,162 rpm.
        val a = answer("1:1100410CAE6800\r\r")
        assertTrue(a.values.isEmpty())
        assertEquals(listOf("1:1100410CAE6800"), a.bad)
        // Cut in the middle of a line: it does not start "41".
        val b = answer("AE410CAE6811\r\r")
        assertTrue(b.values.isEmpty())
        assertEquals(1, b.bad.size)
    }

    @Test fun framesMissingOutOfOrderOrCutShort_dropTheWholeReply() {
        val f0 = "0:410D320C1AF8"
        val cases = mapOf(
            "frame lost" to "011\r$f0\r2:14800380000000\r",
            "repeated" to "00A\r$f0\r1:11400466000000\r1:11400466000000\r",
            "short frame before the last" to "011\r$f0\r1:1140046603\r2:80148003800000\r",
            "odd length (a character lost)" to "00A\r$f0\r1:1140046600000\r",
            "fewer bytes than counted" to "011\r$f0\r1:11400466000000\r",
        )
        for ((why, raw) in cases) {
            val a = answer("$raw\r", fast + listOf(Pid.O2_PRE, Pid.FUEL_STATUS))
            assertTrue(why, a.values.isEmpty())
            assertTrue(why, a.bad.isNotEmpty())
        }
    }

    @Test fun twoEcus_interleaved_areNeverMixed_butOneAfterTheOther_bothRead() {
        val e1 = listOf("0:410D320C1AF8", "1:11400466000000")
        val e2 = listOf("0:410D330C1B00", "1:11410467000000")
        val mixed = answer(listOf("00A", e1[0], "00A", e2[0], e1[1], e2[1]).joinToString("\r"))
        assertTrue(mixed.values.isEmpty())
        val apart = answer((listOf("00A") + e1 + "00A" + e2).joinToString("\r"))
        assertTrue(apart.bad.isEmpty())
        // The first ECU to answer wins.
        assertEquals(1726f, apart.value(Pid.RPM), 0f)
    }

    @Test fun malformedPayloads_areNotRead() {
        for (raw in listOf(
            "410C1AF80C1B00", // RPM twice
            "410C1AF8FF12", // a PID Hejje does not know
            "410C1AF80D", // speed without its byte
            "41", // nothing
            "410C1A", // RPM cut short
        )) {
            val a = answer(raw)
            assertTrue(raw, a.values.isEmpty())
            assertEquals(raw, listOf(raw), a.bad)
        }
        // A single frame is fine.
        assertEquals(1726f, answer("410C1AF80D32").value(Pid.RPM), 0f)
    }

    @Test fun answerToOtherPids_isLate_notDamaged() {
        val a = answer("410D320C1AF8", listOf(Pid.COOLANT))
        assertTrue(a.values.isEmpty())
        assertTrue(a.bad.isEmpty())
        assertTrue(a.other)
    }

    // ---- Polling ------------------------------------------------------------------------------

    private val profile = ObdProfile("ELM327 v1.5", "6", listOf(Pid.SPEED, Pid.RPM, Pid.COOLANT, Pid.MAF, Pid.FUEL_LEVEL, Pid.VOLTS), multi = true)

    @Test fun rpmTheEngineCannotTurn_isLeftOut_andLogged() = runTest {
        val car = FakeElm(supported = FakeElm().supported + Pid.FUEL_LEVEL).apply { speed = 40; rpm = 11_162 }
        val left = ArrayList<String>()
        val poller = ObdPoller(ElmSession(car), profile, { testScheduler.currentTime }, { 0L }, rpmLimit = { RpmLimit.of(5_500) }, onLeftOut = { left += it })
        val s = poller.cycle()
        assertTrue(s.rpm.isNaN())
        assertEquals("speed is still read", 40f, s.speed, 0f)
        assertEquals(listOf("11,162 rpm"), left)
        // At the limiter (5,500 with 10% to spare): believed.
        car.rpm = 6_000
        assertEquals(6_000f, poller.cycle().rpm, 0f)
        car.rpm = 6_100
        assertTrue(poller.cycle().rpm.isNaN())
        // Not set: 10,000.
        car.rpm = 9_000
        assertEquals(9_000f, ObdPoller(ElmSession(car), profile, { 0L }, { 0L }).cycle().rpm, 0f)
    }

    @Test fun damagedReply_givesNoReading() = runTest {
        val car = FakeElm(supported = FakeElm().supported + Pid.FUEL_LEVEL).apply { speed = 40; rpm = 1_500 }
        val left = ArrayList<String>()
        val poller = ObdPoller(ElmSession(car), profile, { testScheduler.currentTime }, { 0L }, onLeftOut = { left += it })
        car.replace = { cmd -> if (cmd == "010D0C") "1:1100410CAE6800" else null }
        val s = poller.cycle()
        assertTrue(s.rpm.isNaN())
        assertTrue(s.speed.isNaN())
        assertEquals(listOf("reply 1:1100410CAE6800"), left)
        car.replace = { null }
        assertEquals(1_500f, poller.cycle().rpm, 0f)
    }

    @Test fun lateReplies_doNotCountAsTheCarNotAnswering() = runTest {
        val car = FakeElm(supported = FakeElm().supported + Pid.FUEL_LEVEL)
        val poller = ObdPoller(ElmSession(car), profile, { testScheduler.currentTime }, { 0L })
        // Fuel level always gets the answer to the request before it (speed and RPM).
        car.replace = { cmd -> if (cmd == "012F") "410D320C1AF8" else null }
        repeat(20) { poller.cycle() }
        assertTrue("still asked: a late reply is not 'no data'", car.sent.count { it == "012F" } > 3)
        // The late reply's values are not taken for this cycle's either.
        car.rpm = 900
        car.replace = { cmd -> if (cmd == "010D0C") "410D3205" + "7B" else null }
        val s = poller.cycle()
        assertTrue(s.rpm.isNaN())
    }

    @Test fun aSensorThatStopsAnswering_hasNoValue_insteadOfItsLastOne() = runTest {
        val car = FakeElm(supported = FakeElm().supported + Pid.FUEL_LEVEL).apply { speed = 40; coolant = 88; maf = 9.0 }
        val poller = ObdPoller(ElmSession(car), profile, { testScheduler.currentTime }, { testScheduler.currentTime * 1_000_000 })
        repeat(8) { poller.cycle() }
        var s = poller.cycle()
        assertEquals(88f, s.coolant, 0f)
        assertEquals(9f, s.maf, .01f)
        car.replace = { cmd -> if (cmd == "0105" || cmd == "0110") "NO DATA" else null }
        val from = testScheduler.currentTime
        while (testScheduler.currentTime - from < 5_000) s = poller.cycle()
        assertEquals("a reading or two missed changes nothing", 88f, s.coolant, 0f)
        while (testScheduler.currentTime - from < 30_000) s = poller.cycle()
        assertTrue("coolant", s.coolant.isNaN())
        assertTrue("air flow", s.maf.isNaN())
        assertEquals("what still answers stays", 12.6f, s.volts, .01f)
        assertEquals(40f, s.speed, 0f)
    }

    @Test fun distanceWithoutAFuelFigure_doesNotImproveTheEconomy() {
        // Two minutes at 60 km/h; the air flow is known for the first only.
        val n = 24
        val samples = (0 until 480).map { i -> ObdSample(i * 250L, 0, speed = 60f, rpm = 2_000f, maf = if (i < 240) 10f else Float.NaN) }
        val track = ObdTrack.build(samples, 0, 5_000, n, FuelType.PETROL, 1_200, null)!!
        fun all(v: Float) = FloatArray(n) { v }
        val drive = com.canis.hejje.domain.Profile(5_000, all(83.3333f), IntArray(n) { 5_000 }, all(16.7f), all(Float.NaN), all(0f))
        fun stats(t: ObdTrack) = ObdStats.compute(listOf(com.canis.hejje.domain.Segment(0, 120_000, com.canis.hejje.domain.SegmentData(com.canis.hejje.domain.Route.EMPTY, drive, obd = t))))!!
        val litres = 10f / 14.7f / 745f * 60f
        assertEquals(litres, stats(track).fuel!!, litres * .01f)
        assertEquals(1f / litres, stats(track).economy!!, 1f / litres * .01f)
        assertTrue("no fuel per hour where it is not known", stats(track).fuelSeries.last().isNaN())
        // A part of it keeps what was known, and a trip saved before this counts as it did.
        assertEquals(0, track.slice(12, 24).fuelMs!!.sum())
        val text = HejjeJson.encodeToString(ObdTrack.serializer(), ObdTrack(covered = track.covered, fuel = track.fuel, hasFuel = true))
        assertFalse("old trips stay the same in backups", "fuelMs" in text)
    }

    @Test fun anEngineThatIsOff_doesNotMeanFuelIsKnown() {
        val samples = (0 until 80).map { i -> ObdSample(i * 250L, 0, speed = 0f, rpm = if (i < 40) 0f else 900f) }
        assertFalse(ObdTrack.build(samples, 0, 5_000, 4, FuelType.PETROL, 0, null)!!.hasFuel)
    }

    // ---- Trips stored before readings were checked ------------------------------------------------

    private fun drive(glitch: Float?): List<ObdSample> {
        val out = ArrayList<ObdSample>()
        var t = 0L
        while (t < 60_000) {
            out += ObdSample(t, 0, speed = 40f, rpm = if (glitch != null && t == 27_500L) glitch else 2_000f, maf = 8f)
            t += 500
        }
        return out
    }

    private fun segment(track: ObdTrack?): Segment {
        val n = 12
        val step = 5_000
        val p = Profile(step, FloatArray(n) { 55f }, IntArray(n) { step }, FloatArray(n), FloatArray(n) { Float.NaN }, FloatArray(n))
        return Segment(0, 60_000, SegmentData(Route.EMPTY, p, obd = track))
    }

    @Test fun storedImpossibleReading_isLeftOutOfTopAverageAndChart() {
        // As older versions stored it: no limit.
        val old = ObdTrack.build(drive(11_162f), 0, 5_000, 12, FuelType.PETROL, 1200, null, rpmLimit = Float.POSITIVE_INFINITY)!!
        assertEquals(11_162f, old.rpmMax.max(), 0f)
        for (limit in listOf(RpmLimit.of(5_500), RpmLimit.UNSET)) {
            val s = ObdStats.compute(listOf(segment(old)), limit)!!
            assertEquals(2_000f, s.rpmMax!!, 0f)
            assertEquals(2_000f, s.rpmAvg!!, 0.5f)
            assertEquals(1, s.rpmLeftOut)
            assertTrue("that window has no RPM on the chart", s.rpmSeries[5].isNaN())
            assertEquals(11, s.rpmSeries.count { !it.isNaN() })
            assertEquals(limit, s.rpmLimit, 0f)
        }
        // Within the limit: kept as it is.
        val high = ObdTrack.build(drive(5_900f), 0, 5_000, 12, FuelType.PETROL, 1200, null)!!
        val s = ObdStats.compute(listOf(segment(high)), RpmLimit.of(5_500))!!
        assertEquals(5_900f, s.rpmMax!!, 0f)
        assertEquals(0, s.rpmLeftOut)
        assertFalse(s.rpmSeries.any { it.isNaN() })
    }

    @Test fun newTrips_leaveImpossibleReadingsOutWhenStored() {
        val track = ObdTrack.build(drive(11_162f), 0, 5_000, 12, FuelType.PETROL, 1200, null, rpmLimit = RpmLimit.of(5_500))!!
        assertEquals(2_000f, track.rpmMax.max(), 0f)
        // The window's mean is not pulled up by it.
        assertEquals(2_000f, track.rpm[5], 0.5f)
        val s = ObdStats.compute(listOf(segment(track)), RpmLimit.of(5_500))!!
        assertEquals(0, s.rpmLeftOut)
        assertEquals(6_050f, RpmLimit.of(5_500), 0.5f)
        assertEquals(10_000f, RpmLimit.of(0), 0f)
    }
}
