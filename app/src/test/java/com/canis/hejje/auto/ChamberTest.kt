package com.canis.hejje.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.obd.Elm
import com.canis.hejje.obd.ElmSession
import com.canis.hejje.obd.FakeElm
import com.canis.hejje.obd.FuelLoop
import com.canis.hejje.obd.FuelType
import com.canis.hejje.obd.ObdPoller
import com.canis.hejje.obd.ObdProfile
import com.canis.hejje.obd.ObdSample
import com.canis.hejje.obd.Pid
import com.canis.hejje.recording.LiveTrace
import com.canis.hejje.ui.trips.headingLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/**
 * The combustion chamber panel: decoding of the new readings, what may be claimed from them, the
 * slowed-down cycle, and the drawing in each state (saved under build/screens/auto-chamber-*).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChamberTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    @Test fun newReadings_decode() {
        // 41 03 02 00 | 41 14 9B 80 | 41 15 82 FF | 41 24 6E 14 xx xx | 41 3C 1F 40 | 41 44 6E 14
        assertEquals(FuelLoop.CLOSED, Pid.fuelLoop(Pid.value(Pid.FUEL_STATUS, intArrayOf(0x02, 0x00)).toInt()))
        assertEquals(FuelLoop.LOAD_OR_DECEL, Pid.fuelLoop(0x04))
        assertEquals(FuelLoop.WARMING, Pid.fuelLoop(0x01))
        assertEquals(null, Pid.fuelLoop(0x00))
        assertEquals(0.775f, Pid.value(Pid.O2_PRE, intArrayOf(0x9B, 0x80)), 1e-4f)
        assertEquals(0.86f, Pid.value(Pid.LAMBDA_TARGET, intArrayOf(0x6E, 0x14)), 1e-3f)
        assertEquals(0.86f, Pid.value(Pid.LAMBDA, intArrayOf(0x6E, 0x14, 0x80, 0x00)), 1e-3f)
        // Several in one CAN reply, of different lengths.
        val r = Elm.mode01(listOf("410C0D48149B80030200"))
        assertEquals(setOf(Pid.RPM, Pid.O2_PRE, Pid.FUEL_STATUS), r.keys)
    }

    @Test fun poller_throttleAndLoadEveryCycle_andDetailMode() {
        val all = listOf(Pid.SPEED, Pid.RPM, Pid.THROTTLE, Pid.LOAD, Pid.MAF, Pid.COOLANT, Pid.O2_PRE, 0x15, 0x3C, Pid.LAMBDA_TARGET, Pid.FUEL_STATUS, Pid.VOLTS)
        val poller = ObdPoller(ElmSession(FakeElm()), ObdProfile("ELM327 v1.5", "6", all, multi = true))
        assertEquals(listOf(Pid.SPEED, Pid.RPM, Pid.THROTTLE, Pid.LOAD), poller.fast(false))
        assertEquals(listOf(Pid.SPEED, Pid.RPM, Pid.THROTTLE, Pid.MAF, Pid.O2_PRE, Pid.FUEL_STATUS), poller.fast(true))
        assertFalse(poller.slow(false).any { it in poller.fast(false) })
        assertTrue(Pid.LAMBDA_TARGET in poller.slow(true) && Pid.LOAD in poller.slow(true))
        assertFalse(Pid.LAMBDA_TARGET in poller.slow(false)) // only while the chamber shows
        // Readings nothing shows are never asked for: the sensor after the catalyst, its temperature.
        assertFalse(listOf(true, false).any { d -> 0x15 in poller.fast(d) + poller.slow(d) || 0x3C in poller.fast(d) + poller.slow(d) })
        // One PID per request: speed and rpm stay alone every cycle.
        val single = ObdPoller(ElmSession(FakeElm()), ObdProfile("ELM327 v1.5", "3", all, multi = false))
        assertEquals(listOf(Pid.SPEED, Pid.RPM), single.fast(true))
    }

    private fun sample(
        rpm: Float = 2000f, maf: Float = 10f, load: Float = 35f, status: Int? = 0x02, o2: Float = 0.45f,
        lambda: Float = Float.NaN, target: Float = Float.NaN, fuelRate: Float = Float.NaN, map: Float = Float.NaN, iat: Float = Float.NaN,
    ) = ObdSample(
        0, 0, speed = 50f, rpm = rpm, load = load, maf = maf, map = map, iat = iat, fuelRate = fuelRate,
        fuelStatus = status?.toFloat() ?: Float.NaN, o2Pre = o2, lambda = lambda, lambdaTarget = target,
    )

    private fun read(s: ObdSample) = ChamberReading.of(s, FuelType.PETROL, 1200, 4)

    @Test fun basicSensors_closedLoop_isApproximately14_7() {
        val r = read(sample())
        assertEquals(ChamberReading.Ratio.Held(14.7f), r.ratio())
        assertEquals(ChamberReading.Sure.APPROX, r.fuelSure)
        // 10 g/s air ÷ 14.7 = 0.680 g/s fuel; 2,000 rpm × 4 cylinders ÷ 120 = 66.7 squirts/s → 10.2 mg.
        assertEquals(10.2f, r.mgPerSquirt, 0.05f)
        assertEquals(10.68f, r.exhaustGs, 0.01f)
    }

    @Test fun basicSensors_fullLoad_saysOnlyWhatTheSensorSays() {
        val rich = read(sample(load = 92f, status = 0x04, o2 = 0.84f))
        assertEquals(ChamberReading.Ratio.SensorSays(rich = true), rich.ratio())
        assertFalse(rich.fuelCut)
        assertEquals(ChamberReading.Sure.EST, rich.fuelSure)
        // Between rich and lean the basic sensor says nothing: no claim.
        assertEquals(ChamberReading.Ratio.Unknown, read(sample(load = 92f, status = 0x04, o2 = 0.45f)).ratio())
    }

    @Test fun reportedRatio_isUsed_measuredBeforeTarget() {
        val target = read(sample(load = 92f, status = 0x04, o2 = 0.84f, target = 0.86f))
        assertEquals(ChamberReading.Ratio.Reported(0.86f * 14.7f, measured = false), target.ratio())
        assertEquals(ChamberReading.Sure.EXACT, target.fuelSure)
        val both = read(sample(load = 92f, status = 0x04, lambda = 0.88f, target = 0.86f))
        assertEquals(ChamberReading.Ratio.Reported(0.88f * 14.7f, measured = true), both.ratio())
        // The car's own fuel rate wins for the fuel: 4.5 L/h of petrol = 0.931 g/s.
        val rate = read(sample(fuelRate = 4.5f))
        assertEquals(ChamberReading.Sure.EXACT, rate.fuelSure)
        assertEquals(4.5f * 745f / 3600f, rate.fuelGs, 1e-3f)
    }

    @Test fun fuelCut_onlyWhenTheStatusSaysSo() {
        val cut = read(sample(rpm = 1800f, maf = 3f, load = 8f, status = 0x04, o2 = 0.05f))
        assertTrue(cut.fuelCut)
        assertEquals(ChamberReading.Ratio.FuelCut, cut.ratio())
        assertEquals(0f, cut.mgPerSquirt)
        assertEquals(3f, cut.exhaustGs, 1e-4f) // only air leaves
        // Closed throttle while the status says closed loop: not a fuel cut.
        assertFalse(read(sample(rpm = 1800f, load = 8f, status = 0x02, o2 = 0.05f)).fuelCut)
        // No status reported: no fuel cut is claimed, and the state is unknown.
        val none = read(sample(rpm = 1800f, load = 8f, status = null, o2 = 0.45f))
        assertFalse(none.fuelCut)
        assertEquals(null, none.loop)
        assertEquals(ChamberReading.Ratio.Unknown, none.ratio())
    }

    @Test fun noAirFlowSensor_marksEstimates() {
        val r = read(sample(maf = Float.NaN, map = 40f, iat = 30f))
        assertFalse(r.airMeasured)
        assertEquals(ChamberReading.Sure.EST, r.fuelSure)
    }

    @Test fun offeredOnlyWhenTheCarReportsEnough() {
        val full = listOf(Pid.SPEED, Pid.RPM, Pid.MAF, Pid.O2_PRE, Pid.FUEL_STATUS)
        assertTrue(ChamberReading.supported(ObdProfile("e", "6", full), FuelType.PETROL))
        assertFalse(ChamberReading.supported(ObdProfile("e", "6", full), FuelType.DIESEL))
        assertFalse(ChamberReading.supported(ObdProfile("e", "6", full - Pid.FUEL_STATUS), FuelType.PETROL))
        assertFalse(ChamberReading.supported(ObdProfile("e", "6", full - Pid.O2_PRE), FuelType.PETROL))
        assertFalse(ChamberReading.supported(ObdProfile("e", "6", full - Pid.MAF), FuelType.PETROL))
        assertTrue(ChamberReading.supported(ObdProfile("e", "6", full - Pid.MAF + Pid.MAP + Pid.IAT), FuelType.PETROL))
    }

    @Test fun cycleSpeed_asAsked() {
        assertEquals(2f, ChamberMotion.cycleSeconds(850f), 1e-4f)
        assertEquals(1f, ChamberMotion.cycleSeconds(3000f), 1e-4f)
        assertEquals(.5f, ChamberMotion.cycleSeconds(5000f), 1e-4f)
        assertEquals(14.2f, ChamberMotion.slowedBy(850f), 0.1f)
        assertEquals(25f, ChamberMotion.slowedBy(3000f), 0.1f)
    }

    @Test fun duringFuelCut_noPetrolAndOnlyAirLeaves() {
        val m = ChamberMotion(Random(1))
        val cut = read(sample(rpm = 1800f, maf = 3f, load = 8f, status = 0x04, o2 = 0.05f))
        repeat(60 * 6) { m.step(1 / 60f, cut) }
        assertTrue(m.fuel.isEmpty() && m.charge.none { it.fuel })
        assertTrue(m.gas.isNotEmpty() && m.gas.none { it.fuel })
        // Back on the throttle: petrol sprays and burnt gas leaves.
        val normal = read(sample())
        var sprayed = false
        var burntLeft = false
        repeat(60 * 4) {
            m.step(1 / 60f, normal)
            if (m.fuel.isNotEmpty()) sprayed = true
            if (m.gas.any { it.fuel }) burntLeft = true
        }
        assertTrue(sprayed)
        assertTrue(burntLeft)
    }

    @Test fun drawnChamber_inEveryState_staysInItsArea() {
        val trace = LiveTrace()
        val sim = DriveSim(lat = 12.92, lon = 77.67).apply { heading = 154.0 }.drive(60, 8f)
        sim.points.forEach(trace::add)
        val heading = trace.state.value.heading!!
        val renderer = CarClusterRenderer(app)
        val dir = File("build/screens").apply { mkdirs() }
        val w = 1280
        val h = 520
        val area = Rect(560, 0, w, h)
        val cases = listOf(
            Triple("cruise", sample(rpm = 2100f, maf = 10.3f), true),
            Triple("full-load", sample(rpm = 4200f, maf = 48f, load = 95f, status = 0x04, o2 = 0.84f), true),
            Triple("full-load-target", sample(rpm = 4200f, maf = 48f, load = 95f, status = 0x04, o2 = 0.84f, target = 0.86f), true),
            Triple("fuel-cut", sample(rpm = 1800f, maf = 3f, load = 8f, status = 0x04, o2 = 0.05f), true),
            Triple("idle", sample(rpm = 850f, maf = 2.4f, load = 21f), true),
            Triple("waiting", sample(), false),
        )
        for (dark in listOf(true, false)) for ((name, s, live) in cases) {
            if (!dark && name != "cruise") continue
            val m = ChamberMotion(Random(7))
            val reading = read(s)
            // Run a few cycles so air, petrol and exhaust are flowing.
            repeat(60 * 5) { m.step(1 / 60f, if (live) reading else null) }
            val frame = CarFrame(
                turn = heading, heading = headingLabel(heading), trace = trace.state.value, here = sim.points.last(), dark = dark,
                readout = "14:32", readoutLabel = "DRIVING", waiting = "Waiting for the OBD adapter",
                chamber = m, reading = if (live) reading else null,
            )
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            renderer.draw(Canvas(bitmap), w, h, area, 1.5f, frame)
            File(dir, "auto-chamber-$name${if (dark) "" else "-day"}.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            // Outside its area only the background (gradient and grid) shows.
            val ground = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { renderer.background(Canvas(it), w, h, 1.5f, dark) }
            for (y in 0 until h step 2) {
                for (x in 0 until area.left + 2) assertEquals("$name drew outside its area at $x,$y", ground.getPixel(x, y), bitmap.getPixel(x, y))
            }
        }
    }
}
