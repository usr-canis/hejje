package com.canis.hejje.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.car.app.CarContext
import androidx.car.app.model.ListTemplate
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.testing.TestCarContext
import androidx.car.app.versioning.CarAppApiLevels
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.recording.LiveTrace
import com.canis.hejje.ui.trips.headingLabel
import org.junit.Assert.assertEquals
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

    @Test fun dashboardTemplateHasNoSavedPlacesOrActions() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val car = TestCarContext.createCarContext(app).apply {
            CarContext::class.java.getDeclaredField("mCarAppApiLevel").apply { isAccessible = true }
                .setInt(this, CarAppApiLevels.LEVEL_7)
        }
        val template = ClusterScreen(car).onGetTemplate() as MapWithContentTemplate
        val content = template.contentTemplate as ListTemplate
        assertTrue(content.singleList!!.items.isEmpty())
        assertEquals(null, template.actionStrip)
    }

    @Test fun speedHistoryResetsBetweenDrivesAndKeepsGpsGaps() {
        val history = CarSpeedHistory()
        history.record(1000, 2000, 10f)
        history.record(1000, 2000, 15f)
        history.record(1000, 14_000, 20f)
        assertEquals(listOf(1f, 1f, 13f), history.samples().map { it.seconds })
        assertTrue(history.samples()[1].metresPerSecond.isNaN())
        history.record(15_000, 16_000, 5f)
        assertEquals(listOf(SpeedSample(1f, 5f)), history.samples())
    }

    @Test fun drawnCluster_usesVisibleAreaInBothThemes() {
        val trace = LiveTrace()
        val sim = DriveSim(lat = 13.05, lon = 77.7).apply { heading = 10.0 }.drive(60, 15f).apply { heading = 40.0 }.drive(60, 24f, turnPerSec = 0.4)
        sim.points.forEach(trace::add)
        val heading = trace.state.value.heading!!
        val dir = File("build/screens").apply { mkdirs() }
        val renderer = CarClusterRenderer(app)
        val speeds = listOf(0, 22, 39, 28, 44, 61, 56, 34, 60, 75, 92, 80, 71, 45, 22, 50, 74, 85, 82, 78)

        fun frame(dark: Boolean, startOfDrive: Boolean): CarFrame {
            val end = if (startOfDrive) 84f else 4722f
            val history = if (startOfDrive) speeds.take(5) else speeds
            val speed = history.last()
            return CarFrame(
                turn = heading, heading = headingLabel(heading), trace = trace.state.value, here = sim.points.last(),
                odometer = if (startOfDrive) .7f else 124.7f,
                distanceUnit = "KM", elapsed = if (startOfDrive) "1:24" else "1:18:42", timeLabel = "DRIVING TIME",
                tripLabel = "TRIP", dark = dark, speed = speed / 3.6f, speedText = "$speed km/h",
                speedLabel = "SPEED OVER TIME", elevation = "428 m", elapsedSeconds = end,
                speedSamples = history.mapIndexed { index, kmh -> SpeedSample(index * end / history.lastIndex, kmh / 3.6f) },
            )
        }

        fun capture(name: String, frame: CarFrame) {
            val bitmap = Bitmap.createBitmap(1280, 600, Bitmap.Config.ARGB_8888)
            renderer.draw(Canvas(bitmap), 1280, 600, Rect(0, 0, 1280, 600), 1.5f, frame)
            File(dir, "auto-cluster-$name.png").outputStream().use {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }

        capture("dark", frame(dark = true, startOfDrive = false))
        capture("light", frame(dark = false, startOfDrive = false))
        capture("early", frame(dark = true, startOfDrive = true))
        val restricted = Bitmap.createBitmap(1280, 600, Bitmap.Config.ARGB_8888)
        renderer.draw(Canvas(restricted), 1280, 600, Rect(410, 70, 1280, 600), 1.5f, frame(dark = true, startOfDrive = false))
        assertEquals(restricted.getPixel(100, 300), restricted.getPixel(300, 300))
    }
}
