package com.canis.hejje.qa

import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.BackupManager
import com.canis.hejje.data.ImportResult
import com.canis.hejje.data.RawBuffer
import com.canis.hejje.data.TripRepository
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.RawDao
import com.canis.hejje.data.db.RawPointEntity
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Gpx
import com.canis.hejje.domain.RawPoint
import com.canis.hejje.domain.RecordingStateMachine
import com.canis.hejje.domain.RecordingStateMachine.Effect
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.TripEditor
import com.canis.hejje.domain.TripProcessor
import com.canis.hejje.domain.Zone
import com.canis.hejje.ui.detail.TripDetailViewModel
import com.canis.hejje.ui.map.latLngOrNull
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.time.Instant

/**
 * The problems found by the three outside test reports on v1.18.1 (and checked again here),
 * each with the behaviour it must have now.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReportedIssuesTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private lateinit var db: HejjeDb
    private lateinit var trips: TripRepository
    private lateinit var backup: BackupManager
    private val t0 = 1_764_800_000_000L

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        db = HejjeDb.create(app, inMemory = true)
        trips = TripRepository(db)
        backup = BackupManager(app, db, trips, app.container.settings)
        runBlocking { app.container.settings.reset() }
    }

    @After fun tearDown() = db.close()

    // ------------------------------------------------------------ recording safety

    private class FlakyDao(var failNext: Boolean) : RawDao {
        val rows = ArrayList<RawPointEntity>()
        override suspend fun insert(points: List<RawPointEntity>) {
            if (failNext) { failNext = false; error("disk full") }
            rows += points
        }
        override suspend fun points(session: String) = rows.filter { it.session == session }.sortedBy { it.t }
        override suspend fun firstTime(session: String) = rows.filter { it.session == session }.minOfOrNull { it.t }
        override suspend fun lastTime(session: String) = rows.filter { it.session == session }.maxOfOrNull { it.t }
        override suspend fun times(session: String) = rows.filter { it.session == session }.map { it.t }
        override suspend fun sessions() = rows.map { it.session }.distinct()
        override suspend fun delete(session: String) { rows.removeAll { it.session == session } }
        override suspend fun deleteAll() = rows.clear()
        fun seconds(t0: Long) = rows.map { (it.t - t0) / 1000 }
    }

    private fun fix(s: Int) = RawPoint(t0 + s * 1000L, 13.0 + s * 0.0001, 77.0)

    @Test fun failedWrite_keepsItsFixes_forTheNextWrite() = runBlocking {
        val dir = Files.createTempDirectory("journal").toFile()
        val dao = FlakyDao(failNext = true)
        val buffer = RawBuffer(dir, dao)
        buffer.append("s", fix(0))
        buffer.append("s", fix(1))
        assertTrue(runCatching { buffer.flush() }.isFailure)
        assertEquals(2, buffer.pendingCount)
        buffer.append("s", fix(2))
        buffer.flush()
        assertEquals(listOf(0L, 1L, 2L), dao.seconds(t0))
        // Nothing left over that a restart would store twice.
        buffer.recover()
        assertEquals(listOf(0L, 1L, 2L), dao.seconds(t0))
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test fun failedWrite_thenRestart_recoversEveryFix() = runBlocking {
        val dir = Files.createTempDirectory("journal").toFile()
        val dao = FlakyDao(failNext = true)
        val buffer = RawBuffer(dir, dao)
        buffer.append("s", fix(0))
        buffer.append("s", fix(1))
        assertTrue(runCatching { buffer.flush() }.isFailure)
        // A later batch is stored, then the app is killed before the first one is written again.
        val other = RawBuffer(dir, dao)
        other.append("s", fix(2))
        other.flush()
        RawBuffer(dir, dao).recover()
        assertEquals(listOf(0L, 1L, 2L), dao.seconds(t0).sorted())
    }

    @Test fun note_isSaved_evenWhenTheTripPageCloses() = runBlocking {
        val id = app.container.trips.insertTrip("n", listOf(seg(0, 60)), "", null, null, emptyList())
        val store = ViewModelStore()
        val vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = TripDetailViewModel(app.container, id) as T
        })[TripDetailViewModel::class.java]
        vm.setNote("Fuel at Hebbal")
        vm.setNote("Fuel at Hebbal, full tank")
        // The page closes at once: its ViewModel is cleared while the write is under way.
        store.clear()
        val deadline = System.currentTimeMillis() + 5_000
        while (app.container.trips.trip(id)?.note != "Fuel at Hebbal, full tank" && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertEquals("Fuel at Hebbal, full tank", app.container.trips.trip(id)?.note)
    }

    @Test fun lateReconnect_endsTheDriveAtTheDisconnect() {
        val m = RecordingStateMachine()
        m.onCarConnected(t0, autoRecord = true)
        val away = t0 + 600_000
        m.onCarDisconnected(away)
        // Back after the 25 s grace period, before its timer ran: two drives, not one.
        val back = away + 300_000
        assertEquals(listOf(Effect.CancelSchedule, Effect.Stop(away), Effect.Start(back, false)), m.onCarConnected(back, autoRecord = true))
        assertEquals(back, m.state.startedAt)
        // Back within the grace period: still the same drive.
        val n = RecordingStateMachine()
        n.onCarConnected(t0, autoRecord = true)
        n.onCarDisconnected(away)
        assertEquals(listOf(Effect.CancelSchedule), n.onCarConnected(away + 10_000, autoRecord = true))
        assertEquals(t0, n.state.startedAt)
    }

    // ------------------------------------------------------------ trip maths

    @Test fun repeatedFix_addsNoDistance() {
        val d = 10.0 / 111_320
        fun p(i: Int) = RawPoint(t0 + i * 5_000L, 13.0 + i * d, 77.0, speed = 2f, acc = 5f, fSpeed = 2f, fDist = if (i == 0) Float.NaN else 10f)
        fun dist(r: List<RawPoint>) = StatsCalculator.compute(listOf(TripProcessor.process(r, r.first().t, r.last().t)!!)).distanceM
        assertEquals(dist(listOf(p(0), p(1), p(2))), dist(listOf(p(0), p(1), p(1), p(2))), 0.01)
    }

    /** A drive east along latitude 13 from [lon0]: a fix every 5 s, about 50 m apart. */
    private fun drive(fromS: Int, toS: Int, lon0: Double = 77.0, lat: Double = 13.0) =
        (fromS..toS step 5).map { s -> RawPoint(t0 + s * 1000L, lat, Geo.round6(wrap(lon0 + (s - fromS) / 5 * 0.00045)), speed = 10f, acc = 5f) }

    private fun wrap(lon: Double) = if (lon > 180) lon - 360 else lon

    private fun seg(fromS: Int, toS: Int, lon0: Double = 77.0): Segment = drive(fromS, toS, lon0).let { TripProcessor.process(it, it.first().t, it.last().t)!! }

    @Test fun joining_backToBack_addsNoEmptyStop_andNestedKeepsTheLaterEnd() {
        val adjacent = StatsCalculator.compute(TripEditor.merge(listOf(seg(0, 60)), listOf(seg(60, 120, 77.0054))))
        assertTrue(adjacent.stops.none { it.parked && it.durationMs == 0L })
        val nested = StatsCalculator.compute(TripEditor.merge(listOf(seg(0, 120)), listOf(seg(30, 60, 77.1))))
        assertEquals(t0 + 120_000, nested.end)
    }

    @Test fun joining_overlappingTrips_isRefused() = runBlocking {
        val a = trips.insertTrip("a", listOf(seg(0, 60)), "", null, null, emptyList())
        val b = trips.insertTrip("b", listOf(seg(45, 105, 77.0045)), "", null, null, emptyList())
        assertNull(trips.merge(a, b))
        assertEquals(2, trips.all().size)
        // Not overlapping: joined, the time between them a stop.
        val c = trips.insertTrip("c", listOf(seg(400, 460, 77.05)), "", null, null, emptyList())
        assertNotNull(trips.merge(b, c))
        assertEquals(2, trips.all().size)
    }

    // ------------------------------------------------------------ 180° line

    @Test fun acrossThe180Line_distancesStayShort() {
        assertEquals(Geo.distance(-16.8, 179.999, -16.8, -179.999), Geo.x(-179.999, 179.999, -16.8), 1.0)
        assertEquals(-Geo.distance(-16.8, 179.999, -16.8, -179.999), Geo.x(179.999, -179.999, -16.8), 1.0)
    }

    @Test fun privacyZone_acrossThe180Line_hidesItsPoints() {
        for (shift in listOf(0.0, -10.0)) {
            val raw = drive(0, 55, lon0 = 179.9970 + shift, lat = 0.0)
            val zone = Zone(0.0, wrap(180.0001 + shift), 100.0)
            val s = TripProcessor.process(raw, raw.first().t, raw.last().t)!!
            val pts = Gpx.pointsOf(listOf(s), listOf(zone)).flatten()
            assertTrue(pts.isNotEmpty())
            assertTrue("shift $shift", pts.none { Geo.distance(it.lat, it.lon, zone.lat, zone.lon) < zone.radiusM })
        }
    }

    // ------------------------------------------------------------ GPX import

    private fun time(s: Long) = Instant.ofEpochMilli(t0 + s * 1000).toString()

    private fun gpx(points: List<Triple<Long, String, String>>, body: (String) -> String = { "<gpx><trk><trkseg>$it</trkseg></trk></gpx>" }) =
        body(points.joinToString("") { (s, lat, lon) -> "<trkpt lat=\"$lat\" lon=\"$lon\"><time>${time(s)}</time></trkpt>" })

    private fun drivePoints(fromS: Long, toS: Long, lon0: Double = 77.0) =
        (fromS..toS step 5).map { s -> Triple(s, "13.0", "%.6f".format(lon0 + (s - fromS) / 5 * 0.00045)) }

    private fun import(xml: String) = runBlocking { backup.read(ByteArrayInputStream(xml.toByteArray())) }

    @Test fun gpx_impossibleCoordinates_areNotSaved() = runBlocking {
        assertEquals(ImportResult(failed = 1), import(gpx((0L..60L step 5).map { Triple(it, "91.0", "77.0") })))
        // One bad fix among good ones: the trip is saved without it.
        val mixed = drivePoints(0, 120).toMutableList().apply {
            this[5] = Triple(25L, "Infinity", "77.0")
            this[9] = Triple(45L, "13.0", "200.0")
        }
        assertEquals(ImportResult(added = 1), import(gpx(mixed)))
        val route = trips.segments(trips.all().single().id).single().data.route
        assertTrue((0 until route.size).all { Geo.valid(route.lat[it], route.lon[it]) })
        // The map skips such a point instead of failing.
        assertNull(latLngOrNull(91.0, 77.0))
        assertNull(latLngOrNull(Double.NaN, 77.0))
        assertNotNull(latLngOrNull(13.0, 77.0))
    }

    @Test fun gpx_outOfOrder_keepsTheWholeDrive() = runBlocking {
        val points = drivePoints(0, 60)
        val shuffled = listOf(points[6]) + points.filterIndexed { i, _ -> i != 6 }
        assertEquals(ImportResult(added = 1), import(gpx(shuffled)))
        val trip = trips.all().single()
        assertEquals(t0, trip.startTime)
        assertEquals(t0 + 60_000, trip.endTime)
    }

    @Test fun gpx_longPause_splitsIntoTrips_shortPauseStaysOneTrip() = runBlocking {
        val year = 365L * 86_400
        assertEquals(ImportResult(added = 2), import(gpx(drivePoints(0, 120) + drivePoints(year, year + 120, 77.1))))
        assertTrue(trips.all().all { it.endTime - it.startTime <= 120_000 })
        db.clearAllTables()
        // Half an hour parked: still one trip, start to end.
        assertEquals(ImportResult(added = 1), import(gpx(drivePoints(0, 120) + drivePoints(1920, 2040, 77.05))))
        val trip = trips.all().single()
        assertEquals(2_040_000L, trip.endTime - trip.startTime)
    }

    @Test fun gpx_namespacePrefixAndComments() {
        val pts = drivePoints(0, 60)
        val prefixed = gpx(pts) { "<gpx:gpx xmlns:gpx=\"http://www.topografix.com/GPX/1/1\"><gpx:trk><gpx:trkseg>$it</gpx:trkseg></gpx:trk></gpx:gpx>" }
            .replace("<trkpt", "<gpx:trkpt").replace("</trkpt>", "</gpx:trkpt>").replace("<time>", "<gpx:time>").replace("</time>", "</gpx:time>")
        assertEquals(1, Gpx.parse(prefixed).size)
        assertEquals(ImportResult(added = 1), import(prefixed))
        val commented = gpx(pts) { "<gpx><!-- <trk><trkseg>$it</trkseg></trk> --></gpx>" }
        assertEquals(0, Gpx.parse(commented).size)
        assertEquals(ImportResult(failed = 1), import(commented))
    }
}
