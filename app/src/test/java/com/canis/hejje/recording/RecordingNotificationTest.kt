package com.canis.hejje.recording

import android.app.Notification
import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.RawPoint
import com.canis.hejje.domain.roads.RoadNet
import com.canis.hejje.notify.Notifier
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the notification of a drive says: how far, and on which road. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en")
class RecordingNotificationTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private val f = Formatter()
    private val start = 1_790_000_000_000L
    private fun point(lat: Double, lon: Double, t: Long, acc: Float = 5f) = DriveSim(lat = lat, lon = lon).drive(2, 20f).points.last().copy(lat = lat, lon = lon, t = t, acc = acc)

    @Test fun itSaysTheDistanceAndTheRoad_andWhatIsMissing() {
        val n = Notifier(app)
        val live = LiveState(startedAt = start, manual = true, distanceM = 12_400.0, hasFix = true, lastFixAt = start + 600_000, last = point(12.9, 77.6, start + 600_000))
        assertEquals("Recording · 12.4 km" to "Hosur Road", n.drive(live, "Hosur Road", "Pulsar", f))
        assertEquals("no road known", "Recording · 12.4 km" to "Pulsar", n.drive(live, null, "Pulsar", f))
        assertEquals("Recording" to "Waiting for GPS…", n.drive(live.copy(hasFix = false), null, "Pulsar", f))
        assertEquals("a lost GPS is said", "Recording · 12.4 km" to "No GPS since " + f.time(start + 600_000), n.drive(live.copy(gap = true), "Hosur Road", null, f))
        assertEquals("Paused · 12.4 km" to "Since " + f.time(start + 700_000), n.drive(live.copy(pausedAt = start + 700_000), "Hosur Road", null, f))
    }

    @Test fun itsButtonsStay_andNoSignalIsInIt() {
        val n = Notifier(app).recording(start, "Recording · 12.4 km", "Hosur Road", finishing = false, chip = "12 km", pause = false)
        assertEquals(listOf("Mark moment", "Pause", "Stop"), n.actions.map { it.title.toString() })
        val said = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT).map { n.extras.getCharSequence(it).toString() }
        assertEquals(listOf("Recording · 12.4 km", "Hosur Road"), said)
        assertFalse(said.any { "GPS" in it || "●" in it || "OBD" in it })
        assertTrue("the time counts by itself", n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
    }

    /** Two roads crossing, east to west and south to north, at 12.9, 77.6. */
    private fun crossing(): RoadNet {
        fun line(name: String, x: DoubleArray, y: DoubleArray) = RoadNet.NameLine(name, "primary", x, y)
        return RoadNet(12.9, 77.6, emptyList(), listOf(line("Hosur Road", doubleArrayOf(-900.0, 900.0), doubleArrayOf(0.0, 0.0)), line("Side Street", doubleArrayOf(0.0, 0.0), doubleArrayOf(-900.0, 900.0))))
    }

    private fun RoadNow.at(p: RawPoint, scope: CoroutineScope) = runBlocking { see(p, scope); scope.coroutineContext.job.children.forEach { it.join() }; for (ms in 1..2) see(p.copy(t = p.t + ms), scope); name }

    @Test fun theRoadIsNamed_aStreetOnlyCrossedIsNot() {
        val scope = CoroutineScope(Job())
        val road = RoadNow { _, _ -> crossing() }
        assertEquals("Hosur Road", road.at(point(12.9, 77.596, start), scope))
        // At the crossing itself the other street is as near for a moment.
        road.see(point(12.9002, 77.6, start + 2_000), scope)
        assertEquals("Hosur Road", road.name)
        // Turned into it: named once it is seen again.
        assertEquals("Side Street", road.at(point(12.903, 77.6, start + 9_000), scope))
        road.forget(); assertNull(road.name)
    }

    @Test fun withoutInternet_thereIsNoRoad_andItIsNotAskedForAllTheTime() {
        val scope = CoroutineScope(Job()); var asked = 0
        val road = RoadNow { _, _ -> asked++; throw IOException("offline") }
        for (s in 0..29) assertNull(road.at(point(12.9, 77.596, start + s * 1_000L), scope))
        assertEquals(1, asked)
        assertNull(road.at(point(12.9, 77.596, start + 31_000L), scope))
        assertEquals("tried again further on", 2, asked)
    }
}
