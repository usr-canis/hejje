package com.canis.hejje.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.car.app.CarContext
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.testing.TestCarContext
import androidx.car.app.versioning.CarAppApiLevels
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.recording.LiveState
import com.canis.hejje.recording.LiveTrace
import com.canis.hejje.ui.trips.headingLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarClusterTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()

    @Test fun dashboardTemplateShowsTheTripCardInItsPanel() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val car = TestCarContext.createCarContext(app).apply {
            CarContext::class.java.getDeclaredField("mCarAppApiLevel").apply { isAccessible = true }
                .setInt(this, CarAppApiLevels.LEVEL_7)
        }
        val screen = ClusterScreen(car)
        val template = screen.onGetTemplate() as MapWithContentTemplate
        val tiles = (template.contentTemplate as GridTemplate).singleList!!.items.map { it as GridItem }
        assertEquals(listOf("000.0 km", "–", "–", "–"), tiles.map { it.title.toString() })
        assertEquals(listOf("Trip", "Avg speed", "Elevation", "Top speed"), tiles.map { it.text.toString() })
        // Not recording: the header says how to start.
        assertEquals("Open Hejje on your phone to start recording", (template.contentTemplate as GridTemplate).header?.title.toString())
        assertEquals(null, template.actionStrip)
    }

    @Test fun carSpeed_isThePhonesSmoothedSpeed_andBlankWithoutGps() {
        val now = 1_000_000L
        val fix = DriveSim(lat = 13.05, lon = 77.7).drive(2, 20f).points.last().copy(speed = 40f)
        val live = LiveState(startedAt = 0, manual = false, hasFix = true, lastFixAt = now - 1_000, last = fix, speed = 12f)
        // The smoothed speed, not the raw GPS one (a 40 m/s glitch here).
        assertEquals(12f, carSpeed(live, now))
        assertNull(carSpeed(live.copy(gap = true), now)) // GPS lost too long to estimate a speed
        assertNull(carSpeed(live.copy(hasFix = false), now))
        assertNull(carSpeed(live, now + 20_000)) // no fix for 20 s
    }

    @Test fun tripCard_odometerReading() {
        fun card(km: Float) = CarCard(km, "km", "826 m", "42 km/h", "88 km/h", "Trip", "Elevation", "Avg speed", "Top speed")
        assertEquals("012.4 km", card(12.4f).trip)
        assertEquals("012.3 km", card(12.39f).trip)
        assertEquals("1234.5 km", card(1234.5f).trip)
    }

    @Test fun drawnCluster_usesVisibleAreaInBothThemes() {
        val trace = LiveTrace()
        val sim = DriveSim(lat = 13.05, lon = 77.7).apply { heading = 10.0 }.drive(60, 15f).apply { heading = 40.0 }.drive(60, 24f, turnPerSec = 0.4)
        sim.points.forEach(trace::add)
        val heading = trace.state.value.heading!!
        val dir = File("build/screens").apply { mkdirs() }
        val renderer = CarClusterRenderer(app)

        fun frame(dark: Boolean, startOfDrive: Boolean): CarFrame {
            return CarFrame(
                turn = heading, heading = headingLabel(heading), trace = trace.state.value, here = sim.points.last(),
                dark = dark, readout = if (startOfDrive) "0:04" else "16:45",
            )
        }

        fun capture(name: String, frame: CarFrame) {
            val bitmap = Bitmap.createBitmap(1280, 600, Bitmap.Config.ARGB_8888)
            renderer.draw(Canvas(bitmap), 1280, 600, Rect(620, 0, 1280, 600), 1.5f, frame)
            File(dir, "auto-cluster-$name.png").outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }

        capture("dark", frame(dark = true, startOfDrive = false))
        capture("light", frame(dark = false, startOfDrive = false))
        capture("early", frame(dark = true, startOfDrive = true))
        // A wide car screen puts the speed beside the compass.
        val wide = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888)
        renderer.draw(Canvas(wide), 1920, 720, Rect(760, 0, 1920, 720), 1.5f, frame(dark = true, startOfDrive = false))
        File(dir, "auto-cluster-wide.png").outputStream().use { assertTrue(wide.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        // A narrow area (a small car screen beside the panel) stacks the speed under the compass.
        val narrow = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        renderer.draw(Canvas(narrow), 800, 600, Rect(420, 0, 800, 600), 1.5f, frame(dark = true, startOfDrive = false))
        File(dir, "auto-cluster-narrow.png").outputStream().use { assertTrue(narrow.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val restricted = Bitmap.createBitmap(1280, 600, Bitmap.Config.ARGB_8888)
        renderer.draw(Canvas(restricted), 1280, 600, Rect(410, 70, 1280, 600), 1.5f, frame(dark = true, startOfDrive = false))
        assertEquals(restricted.getPixel(100, 300), restricted.getPixel(300, 300))
    }

    /** As seen in a car: a compass area narrower than tall; heading and driving time stay inside it. */
    @Test fun compassText_fitsANarrowArea() {
        val trace = LiveTrace()
        val sim = DriveSim(lat = 12.92, lon = 77.67).apply { heading = 154.0 }.drive(60, 8f)
        sim.points.forEach(trace::add)
        val heading = trace.state.value.heading!!
        val frame = CarFrame(
            turn = heading, heading = headingLabel(heading), trace = trace.state.value, here = sim.points.last(),
            dark = true, readout = "1:14:32",
        )
        val area = Rect(900, 0, 1280, 520)
        val bitmap = Bitmap.createBitmap(1280, 520, Bitmap.Config.ARGB_8888)
        CarClusterRenderer(app).draw(Canvas(bitmap), 1280, 520, area, 1.5f, frame)
        File(File("build/screens").apply { mkdirs() }, "auto-cluster-time-narrow.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        // Below the dial only the two text lines are drawn: every inked pixel stays inside the area, off its edges.
        var left = Int.MAX_VALUE
        var right = Int.MIN_VALUE
        for (y in area.top + area.height() * 3 / 4 until area.bottom) {
            val ground = bitmap.getPixel(area.left + 2, y)
            for (x in area.left + 2 until area.right) {
                val p = bitmap.getPixel(x, y)
                val diff = listOf(16, 8, 0).sumOf { kotlin.math.abs((p shr it and 0xFF) - (ground shr it and 0xFF)) }
                if (diff > 60) { left = minOf(left, x); right = maxOf(right, x) }
            }
        }
        assertTrue("readout found", left <= right)
        assertTrue("text inside the area: $left..$right in ${area.left}..${area.right}", left > area.left + 4 && right < area.right - 4)
    }
}
