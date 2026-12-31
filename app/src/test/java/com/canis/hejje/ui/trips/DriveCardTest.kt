package com.canis.hejje.ui.trips

import com.canis.hejje.data.SettingsData
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.obd.EngineLimits
import com.canis.hejje.obd.ObdLive
import com.canis.hejje.obd.ObdSample
import com.canis.hejje.obd.ObdStatus
import com.canis.hejje.recording.LiveState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DriveCardTest {
    private val now = 1_000_000L
    private fun live(acc: Float = 5f, age: Long = 500) = LiveState(startedAt = 0, manual = false, hasFix = true, lastFixAt = now - age,
        last = DriveSim(lat = 13.05, lon = 77.7).drive(2, 20f).points.last().copy(acc = acc))
    private fun adapter(age: Long) = ObdLive(ObdStatus.LIVE, ObdSample(now - age, 0, speed = 86f))

    @Test fun gpsCircles_followHowNearAndFreshThePositionIs() {
        assertEquals(listOf(4, 3, 2, 1), listOf(5f, 12f, 25f, 60f).map { Signal.gps(live(it), now) })
        assertEquals("unknown accuracy", 3, Signal.gps(live(Float.NaN), now))
        assertEquals("late", 1, Signal.gps(live(age = 6_000), now))
        assertEquals("gone", 0, Signal.gps(live(age = 11_000), now))
        assertEquals("none yet", 0, Signal.gps(live().copy(hasFix = false), now))
        assertEquals("tunnel", 1, Signal.gps(live().copy(gap = true), now))
    }

    @Test fun obdCircles_onlyWithAnAdapter_andFadeAsItGoesQuiet() {
        assertNull(Signal.obd(null, now))
        assertNull(Signal.obd(ObdLive(ObdStatus.OFF), now))
        assertEquals(listOf(4, 3, 2, 1), listOf(500L, 4_000L, 7_000L, 20_000L).map { Signal.obd(adapter(it), now) })
        assertEquals(1, Signal.obd(ObdLive(ObdStatus.CONNECTING), now))
        assertEquals(0, Signal.obd(ObdLive(ObdStatus.LOST), now))
    }

    private fun engine(coolant: Float = 88f, volts: Float = 14.1f, rpm: Float = 2140f, mil: Boolean = false, low: Long? = null) =
        ObdLive(ObdStatus.LIVE, ObdSample(0, 0, speed = 86f, rpm = rpm, coolant = coolant, volts = volts), mil = mil, lowSince = low)

    private fun first(live: ObdLive?) = driveWarnings(live).firstOrNull()

    @Test fun warnings_onlyWhenSomethingIsWrong_mostSeriousFirst() {
        assertNull(first(null))
        assertNull(first(engine()))
        assertEquals(DriveWarning.HOT, first(engine(coolant = 106f)))
        assertEquals(DriveWarning.BATTERY, first(engine(volts = 12.1f, low = -60_000)))
        assertNull("only just", first(engine(volts = 12.1f, low = -20_000)))
        assertEquals("a lit lamp hides no hot engine", listOf(DriveWarning.HOT, DriveWarning.CHECK_ENGINE), driveWarnings(engine(coolant = 110f, mil = true)))
        assertEquals(listOf(DriveWarning.HOT, DriveWarning.CHECK_ENGINE, DriveWarning.BATTERY), driveWarnings(engine(coolant = 110f, mil = true, volts = 12.1f, low = -60_000)))
        assertEquals(listOf(DriveWarning.UNWRITTEN, DriveWarning.HOT), driveWarnings(engine(coolant = 110f), unwritten = true))
        fun since(before: Long?, volts: Float, rpm: Float) = EngineLimits.lowSince(before, ObdSample(9, 0, rpm = rpm, volts = volts))
        assertEquals(9L, since(null, 12.1f, 900f))
        assertEquals(5L, since(5, 12.1f, 900f))
        assertEquals("one reading missing", 5L, since(5, 12.1f, Float.NaN))
        assertNull("engine off", since(5, 12.1f, 0f))
        assertNull("charging", since(5, 13.9f, 900f))
        assertEquals(DriveWarning.ADAPTER_LOST, first(ObdLive(ObdStatus.LOST, connected = true)))
        assertEquals(DriveWarning.ADAPTER_MISSING, first(ObdLive(ObdStatus.LOST)))
    }

    private fun trip(lat: Double, lon: Double, place: String?) = TripEntity(
        uuid = "u", startTime = 0, endTime = 1, distanceM = 0.0, movingMs = 0, idleMs = 0, stoppedMs = 0, maxSpeed = 0f,
        stopCount = 0, stopMs = 0, elevGain = 0f, elevLoss = 0f, altMin = null, altMax = null, hardBrakes = 0, hardAccels = 0,
        smoothness = 0, bands = "", nightShare = 0f, startLat = 0.0, startLon = 0.0, endLat = lat,
        endLon = lon, startPlace = null, endPlace = place, thumb = ByteArray(0), segmentCount = 1, baro = false,
    )

    @Test fun parkedPlace_isTheNewestDrivesEnd_whenTheCarIsStillThere() {
        val parked = SettingsData(parkedLat = 12.9750, parkedLon = 77.6050, parkedAt = 1)
        assertEquals("Indiranagar", parkedPlace(trip(12.9752, 77.6051, "Indiranagar, Bengaluru"), parked))
        // Parked somewhere else since (about 1.1 km away): no name rather than a wrong one.
        assertNull(parkedPlace(trip(12.9850, 77.6050, "Indiranagar, Bengaluru"), parked))
        assertNull(parkedPlace(trip(12.9752, 77.6051, null), parked))
        assertNull(parkedPlace(null, parked))
        assertNull(parkedPlace(trip(12.9752, 77.6051, "Indiranagar, Bengaluru"), SettingsData()))
    }
}
