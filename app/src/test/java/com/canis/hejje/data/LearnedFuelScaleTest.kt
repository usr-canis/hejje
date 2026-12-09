package com.canis.hejje.data

import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.SegmentData
import com.canis.hejje.obd.FuelScale
import com.canis.hejje.obd.ObdTrack
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/** The fuel colours learned from the trips saved in the database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LearnedFuelScaleTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private lateinit var db: HejjeDb
    private lateinit var trips: TripRepository

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        db = HejjeDb.create(app, inMemory = true)
        trips = TripRepository(db)
    }

    @After fun tearDown() = db.close()

    /** About 31 km at 54 km/h, at [economy] km per litre throughout, with OBD readings all the way. */
    private fun trip(day: Int, economy: Float?): Segment {
        val s = DriveSim(t = DriveSim.T0 + day * 86_400_000L).drive(2_100, 15f).segment()
        val p = s.data.profile
        val n = p.size
        val obd = economy?.let { e ->
            ObdTrack(
                covered = IntArray(n) { p.stepMs }, rpm = FloatArray(n) { 2000f }, rpmMax = FloatArray(n) { 2000f },
                rpmMoving = FloatArray(n) { 2000f }, movingMs = IntArray(n) { p.stepMs }, idleMs = IntArray(n),
                fuel = FloatArray(n) { p.dist[it] / e }, idleFuel = FloatArray(n), coolant = FloatArray(n) { 90f },
                volts = FloatArray(n) { 14f }, speed = FloatArray(n) { 54f }, fuelUnit = "L", hasFuel = true,
            )
        }
        return Segment(s.start, s.end, SegmentData(s.data.route, p, s.data.events, s.data.baro, obd))
    }

    private suspend fun save(s: Segment) = trips.insertTrip(UUID.randomUUID().toString(), listOf(s), "", null, null, emptyList())

    @Test fun learnsFromSavedTrips_andAgainWhenANewTripArrives() = runBlocking {
        assertNull(trips.learnedFuelScale("L"))
        // A trip without OBD fuel figures teaches nothing.
        save(trip(0, null))
        assertNull(trips.learnedFuelScale("L"))
        // One steady 31 km trip at 15.3 km/L: ends 4 km/L apart around it.
        save(trip(1, 15.3f))
        assertEquals(FuelScale(17f, 13f, learned = true), trips.learnedFuelScale("L"))
        // A second, thriftier trip moves the green end to it; the red end stays at the thirstier habit.
        save(trip(2, 30.3f))
        assertEquals(FuelScale(31f, 15f, learned = true), trips.learnedFuelScale("L"))
        // Nothing learned for a fuel these trips didn't use.
        assertNull(trips.learnedFuelScale("kg"))
    }

    @Test fun fuelColourSettings_25And7ByDefault_andKeptInTheBackup() = runBlocking {
        val settings = app.container.settings
        settings.reset()
        val d = settings.data.value
        assertEquals(25, d.fuelGreen)
        assertEquals(7, d.fuelRed)
        assertEquals(false, d.fuelLearned)
        val saved = settings.export(d.copy(fuelGreen = 30, fuelRed = 10, fuelLearned = true))
        settings.import(saved)
        val back = settings.data.value
        assertEquals(30, back.fuelGreen)
        assertEquals(10, back.fuelRed)
        assertEquals(true, back.fuelLearned)
        settings.reset()
    }
}
