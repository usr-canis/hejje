package com.canis.hejje.data

import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.ZoneEntity
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.Gpx
import com.canis.hejje.domain.RawPoint
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.VehicleKind
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.flow.first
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

/** Storage tests against a real (in-memory) database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DataTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private lateinit var db: HejjeDb
    private lateinit var trips: TripRepository
    private val gap = 90 * 60_000L

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        db = HejjeDb.create(app, inMemory = true)
        trips = TripRepository(db)
        runBlocking { app.container.settings.reset() }
    }

    @After fun tearDown() = db.close()

    private fun sim(t: Long = DriveSim.T0) = DriveSim(t = t).drive(300, 15f).drive(8, 0f, accel = 4.5f).idle(40).drive(300, 20f)

    @Test fun recomputeAll_refreshesStats_andKeepsNotesAndPlaces() = runBlocking {
        val id = trips.addRecording(sim().segment(), gap, 0)!!
        trips.setNote(id, "keep me")
        trips.setPlaces(id, "Haralur", "Koramangala")
        val good = trips.trip(id)!!
        db.trips().update(good.copy(smoothness = 3, distanceM = 1.0))
        trips.recomputeAll()
        val again = trips.trip(id)!!
        assertEquals(good.smoothness, again.smoothness)
        assertEquals(good.distanceM, again.distanceM, 0.01)
        assertEquals("keep me", again.note)
        assertEquals("Haralur", again.startPlace)
        assertEquals("Koramangala", again.endPlace)
    }

    @Test fun presetTags_exist() = runBlocking {
        assertEquals(listOf("Commute", "Errand", "Road trip", "Work"), trips.tags.first().map { it.name })
        assertTrue(trips.tags.first().all { it.preset })
    }

    @Test fun recording_withinMergeGap_becomesSecondSegment_otherwiseNewTrip() = runBlocking {
        val first = sim()
        val id1 = trips.addRecording(first.segment(), gap, 0)!!
        // 30 minutes later: same trip, new segment, the pause recorded as a stop.
        val second = DriveSim(t = first.t + 30 * 60_000L, lat = first.lat, lon = first.lon).drive(200, 15f)
        assertEquals(id1, trips.addRecording(second.segment(), gap, 0))
        val merged = trips.trip(id1)!!
        assertEquals(2, merged.segmentCount)
        assertTrue(merged.stoppedMs in 29 * 60_000L..31 * 60_000L)
        // 3 hours later: a new trip.
        val third = DriveSim(t = second.t + 180 * 60_000L).drive(200, 15f)
        val id3 = trips.addRecording(third.segment(), gap, 0)!!
        assertTrue(id3 != id1)
        assertEquals(2, trips.all().size)
    }

    @Test fun neighbours_followStartTimeOrder_evenForTripsStartingTogether() = runBlocking {
        val day = 24 * 3_600_000L
        val first = trips.addRecording(sim(DriveSim.T0).segment(), gap, 0)!!
        val second = trips.addRecording(sim(DriveSim.T0 + day).segment(), gap, 0)!!
        // An imported copy starting at the same moment as the second: ordered by id after it.
        val twin = trips.insertTrip("twin", trips.segments(second), "", null, null, emptyList())
        val third = trips.addRecording(sim(DriveSim.T0 + 2 * day).segment(), gap, 0)!!

        val order = trips.all().map { it.id }
        assertEquals(listOf(first, second, twin, third), order)
        for ((i, id) in order.withIndex()) {
            val (before, after) = trips.neighbours(id)
            assertEquals(order.getOrNull(i - 1), before?.id)
            assertEquals(order.getOrNull(i + 1), after?.id)
        }
        assertEquals(null to null, trips.neighbours(-1))
    }

    @Test fun minimumTripLength_dropsShortTrips_onlyWhenSet() = runBlocking {
        val short = DriveSim().drive(20, 5f).segment()
        assertNull(trips.addRecording(short, 0, minTripM = 1000))
        assertNotNull(trips.addRecording(short, 0, minTripM = 0))
    }

    @Test fun split_merge_trim_delete_areAllUndoable() = runBlocking {
        val id = trips.addRecording(sim().segment(), gap, 0)!!
        trips.setTag(id, "Work", true)
        trips.setNote(id, "note")
        val original = trips.trip(id)!!

        val split = trips.split(id, original.startTime + 200_000)!!
        assertEquals(2, trips.all().size)
        val parts = trips.all()
        assertEquals(original.distanceM, parts.sumOf { it.distanceM }, 1.0)
        assertEquals(listOf("Work"), trips.tagNames(parts[1].id))

        val merge = trips.merge(parts[0].id, parts[1].id)!!
        assertEquals(1, trips.all().size)
        assertEquals(original.distanceM, trips.all()[0].distanceM, 1.0)
        trips.undo(merge)
        assertEquals(2, trips.all().size)
        trips.undo(split)
        assertEquals(1, trips.all().size)
        assertEquals(original.distanceM, trips.trip(id)!!.distanceM, 0.001)
        assertEquals("note", trips.trip(id)!!.note)
        assertEquals(listOf("Work"), trips.tagNames(id))

        val trim = trips.trim(id, original.startTime + 60_000, original.endTime - 60_000)!!
        assertTrue(trips.trip(id)!!.distanceM < original.distanceM - 1000)
        trips.undo(trim)
        assertEquals(original.distanceM, trips.trip(id)!!.distanceM, 0.001)

        val delete = trips.delete(id)!!
        assertTrue(trips.all().isEmpty())
        trips.undo(delete)
        assertEquals(1, trips.segments(id).size)
        assertEquals(listOf("Work"), trips.tagNames(id))
    }

    @Test fun joiningSeveral_makesOne_leavesNothingOut_andOneUndoBringsAllBack() = runBlocking {
        val trips = TripRepository(db, garage = { listOf(Vehicle(1, "Swift", VehicleKind.CAR), Vehicle(2, "Cycle", VehicleKind.BICYCLE)) })
        val h = 3_600_000L
        val ids = (0..3).map { trips.insertTrip("j$it", listOf(sim(DriveSim.T0 + it * 5 * h).segment()), "note $it", "from $it", "to $it", listOf("tag$it"), vehicleId = 1) }
        val other = trips.insertTrip("bike", listOf(sim(DriveSim.T0 + 6 * h + h / 2).segment()), "", null, null, emptyList(), vehicleId = 2)
        val before = ids.map { trips.trip(it)!! }
        assertNull("one alone", trips.join(setOf(ids[0])))
        assertNull("the second would be lost without a word", trips.join(setOf(ids[0], ids[2])))
        assertNull("another vehicle", trips.join(ids.toSet() + other))
        assertEquals(5, trips.all().size)
        val undo = trips.join(ids.reversed().toSet())!!
        assertEquals("the bicycle's drive in between stays its own", setOf(ids[0], other), trips.all().map { it.id }.toSet())
        val one = trips.trip(ids[0])!!
        assertEquals(before.sumOf { it.distanceM }, one.distanceM, 1.0)
        assertEquals(before.sumOf { it.driveMs }, one.driveMs)
        assertEquals(before[3].endTime, one.endTime)
        assertEquals("from 0" to "to 3", one.startPlace to one.endPlace)
        assertEquals("note 0\nnote 1\nnote 2\nnote 3", one.note)
        assertEquals(listOf("tag0", "tag1", "tag2", "tag3"), trips.tagNames(one.id).sorted())
        assertEquals(4, trips.segments(one.id).size)
        trips.undo(undo)
        assertEquals(5, trips.all().size)
        ids.forEachIndexed { i, id ->
            val t = trips.trip(id)!!
            assertEquals(before[i].copy(editedAt = 0).toString(), t.copy(editedAt = 0).toString())
            assertEquals(listOf("tag$i"), trips.tagNames(id))
            assertEquals(1, trips.segments(id).size)
        }
    }

    @Test fun backup_exportsEverything_andImportSkipsDuplicates() = runBlocking {
        val settings = app.container.settings
        val backup = BackupManager(app, db, trips, settings)
        val id = trips.addRecording(sim().segment(), gap, 0)!!
        trips.addRecording(sim(DriveSim.T0 + 5 * 3_600_000L).segment(), gap, 0)
        trips.setTag(id, "Weekend", true)
        trips.setNote(id, "to the hills")
        db.zones().upsert(ZoneEntity(0, "Home", 12.97, 77.59, 300.0))
        settings.update { it.copy(miles = true, mergeGapMin = 45) }
        db.sightings().upsert(com.canis.hejje.data.db.SightingEntity(0, "GAUR", "Old bull", 3, 11.6, 76.6, 5, 77))
        db.savedViews().upsert(com.canis.hejje.data.db.SavedViewEntity(0, "u1", com.canis.hejje.domain.SavedView.QUERY, "Mine", "select 1", 5, 6))
        val moment = com.canis.hejje.data.db.MomentEntity(0, "m1", "Temple", "Bhoga Nandeeshwara", "early", 13.38, null, 42, null, 2100.5f, 43, 44)
        db.moments().upsert(moment)
        val route = com.canis.hejje.data.db.RouteEntity(0, "r1", "Work", "CAR", 12.97, 77.59, 12.84, 77.66, null, null, true, false, 45, 46)
        db.routes().upsert(route)
        val before = trips.all()

        val bytes = ByteArrayOutputStream().also { backup.writeBackup(it) }.toByteArray()
        // Importing into the same data: everything is a duplicate.
        assertEquals(ImportResult(added = 0, duplicates = 2, failed = 0), backup.read(ByteArrayInputStream(bytes)))

        trips.deleteEverything()
        settings.reset()
        assertTrue(trips.all().isEmpty())
        assertTrue("a saved view can name a place", db.savedViews().all().isEmpty() && db.moments().all().isEmpty() && db.routes().all().isEmpty())
        assertEquals(ImportResult(added = 2, duplicates = 0, failed = 0), backup.read(ByteArrayInputStream(bytes)))
        val after = trips.all()
        assertEquals(before.map { it.uuid }, after.map { it.uuid })
        assertEquals(before.map { it.distanceM }, after.map { it.distanceM })
        val restored = after.first { it.note == "to the hills" }
        assertEquals(listOf("Weekend"), trips.tagNames(restored.id))
        assertEquals(1, db.zones().all().size)
        assertEquals(listOf("Old bull" to 3), db.sightings().all().map { it.name to it.count })
        assertEquals(listOf(moment), db.moments().all().map { it.copy(id = 0) })
        assertEquals(listOf(route), db.routes().all().map { it.copy(id = 0) })
        assertEquals(listOf("Mine" to "select 1"), db.savedViews().all().map { it.name to it.body })
        assertTrue(settings.current.miles)
        assertEquals(45, settings.current.mergeGapMin)
    }

    @Test fun gpx_importsAsTrip_andDetectsDuplicateOfExistingDrive() = runBlocking {
        val backup = BackupManager(app, db, trips, app.container.settings)
        val seg = sim().segment()
        val xml = Gpx.write("Morning", "test", Gpx.pointsOf(listOf(seg), emptyList()))
        assertEquals(ImportResult(added = 1), backup.read(ByteArrayInputStream(xml.toByteArray())))
        val trip = trips.all().single()
        assertEquals(StatsCalculator.compute(listOf(seg)).distanceM, trip.distanceM, trip.distanceM * 0.02)
        assertEquals("Morning", trip.note)
        assertEquals(ImportResult(duplicates = 1), backup.read(ByteArrayInputStream(xml.toByteArray())))
        assertEquals(ImportResult(failed = 1), backup.read(ByteArrayInputStream("not a track".toByteArray())))
    }

    @Test fun gpxExport_hidesPrivacyZones() = runBlocking {
        val backup = BackupManager(app, db, trips, app.container.settings)
        val id = trips.addRecording(sim().segment(), gap, 0)!!
        val t = trips.trip(id)!!
        db.zones().upsert(ZoneEntity(0, "Home", t.startLat, t.startLon, 400.0))
        val points = Gpx.parse(backup.gpx(id)).single().segments.flatten()
        assertTrue(points.isNotEmpty())
        assertTrue(points.all { com.canis.hejje.domain.Geo.distance(it.lat, it.lon, t.startLat, t.startLon) >= 399.0 })
    }

    @Test fun rawBuffer_survivesBeingKilled() = runBlocking {
        val dir = File(app.cacheDir, "raw-test").apply { deleteRecursively() }
        val points = DriveSim().drive(50, 10f).points
        val buffer = RawBuffer(dir, db.raw())
        points.take(20).forEach { buffer.append("s1", it) }
        buffer.flush()
        points.drop(20).forEach { buffer.append("s1", it) }
        assertEquals(20, db.raw().points("s1").size)
        // The app dies here: nothing was flushed. A new instance recovers the journal.
        File(dir, "s1.journal3").appendBytes(byteArrayOf(1, 2, 3)) // plus a half-written record
        RawBuffer(dir, db.raw()).recover()
        val stored = db.raw().points("s1").map(RawBuffer::toRaw)
        assertEquals(points.size, stored.size)
        assertEquals(points.map { it.t }, stored.map { it.t })
        assertEquals(points.last().lat, stored.last().lat, 0.0)
        assertTrue(stored.all { it.pressure.isNaN() })
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        // Recovering twice must not duplicate anything.
        RawBuffer(dir, db.raw()).recover()
        assertEquals(points.size, db.raw().points("s1").size)
    }

    @Test fun rawBuffer_keepsSensorValues_andReadsJournalsFromOlderVersions() = runBlocking {
        val dir = File(app.cacheDir, "raw-test-2").apply { deleteRecursively() }
        val p = RawPoint(10, 12.0, 77.0, speed = 5f, sLon = -2.5f, sMin = -3.1f, sMax = -1f, sLat = 0.8f, fSpeed = 4.9f, fDist = 7.5f, fState = 1)
        RawBuffer(dir, db.raw()).append("s2", p)
        // A journal written by 1.0.x (no sensor values), left behind by an update mid-drive.
        java.io.DataOutputStream(File(dir, "s3.journal").outputStream()).use { o ->
            o.writeLong(20); o.writeDouble(12.5); o.writeDouble(77.5)
            repeat(5) { o.writeFloat(1.5f) }
        }
        // A journal written by 1.2 to 1.7 (sensor values, no fused values).
        java.io.DataOutputStream(File(dir, "s4.journal2").outputStream()).use { o ->
            o.writeLong(30); o.writeDouble(13.0); o.writeDouble(78.0)
            repeat(5) { o.writeFloat(2f) }
            o.writeFloat(-1f); o.writeFloat(-2f); o.writeFloat(0f); o.writeFloat(0.5f)
        }
        RawBuffer(dir, db.raw()).recover()
        val recovered = RawBuffer.toRaw(db.raw().points("s2").single())
        assertEquals(-3.1f, recovered.sMin, 0f)
        assertEquals(0.8f, recovered.sLat, 0f)
        assertEquals(7.5f, recovered.fDist, 0f)
        assertEquals(1, recovered.fState)
        val v2 = RawBuffer.toRaw(db.raw().points("s4").single())
        assertEquals(-1f, v2.sLon, 0f)
        assertTrue(v2.fSpeed.isNaN() && v2.fDist.isNaN() && v2.fState == -1)
        val old = RawBuffer.toRaw(db.raw().points("s3").single())
        assertEquals(12.5, old.lat, 0.0)
        assertTrue(old.sLon.isNaN())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test fun rawPoint_missingValuesRoundTripThroughTheDatabase() = runBlocking {
        db.raw().insert(listOf(RawBuffer.toEntity("s", RawPoint(5, 1.0, 2.0))))
        val p = RawBuffer.toRaw(db.raw().points("s").single())
        assertTrue(p.alt.isNaN() && p.speed.isNaN() && p.acc.isNaN())
    }

    @Test fun placeNames_areBuiltFromNominatimAnswers() {
        val json = """{"display_name":"x","address":{"road":"12th Main","suburb":"Indiranagar","city":"Bengaluru","state":"Karnataka"}}"""
        assertEquals("Indiranagar, Bengaluru", PlaceRepository.parse(json))
        assertEquals("NH 44, Hosur", PlaceRepository.parse("""{"address":{"road":"NH 44","town":"Hosur"}}"""))
        assertEquals("", PlaceRepository.parse("""{"error":"Unable to geocode"}"""))
        assertEquals("", PlaceRepository.parse("garbage"))
    }

    @Test fun folderBackup_thatFails_keepsTheOneFromToday() = runBlocking {
        val dir = File(app.cacheDir, "backups").apply { deleteRecursively(); mkdirs() }
        val tree = androidx.documentfile.provider.DocumentFile.fromFile(dir)
        val open = { u: android.net.Uri -> File(u.path!!).outputStream() }
        listOf("hejje-backup-2026-01-01.hejje", "hejje-backup-2026-01-02.hejje").forEach { File(dir, it).writeText("old") }
        val failed = runCatching {
            BackupManager.writeInto(tree, "hejje-backup-2026-01-02.hejje", 1, open) { it.write(1); throw java.io.IOException("full") }
        }
        assertTrue(failed.isFailure)
        assertEquals(setOf("hejje-backup-2026-01-01.hejje", "hejje-backup-2026-01-02.hejje"), dir.list()!!.toSet())
        assertEquals("old", File(dir, "hejje-backup-2026-01-02.hejje").readText())

        assertTrue(BackupManager.writeInto(tree, "hejje-backup-2026-01-02.hejje", 1, open) { it.write("new".toByteArray()) })
        assertEquals(listOf("hejje-backup-2026-01-02.hejje"), dir.list()!!.toList())
        assertEquals("new", File(dir, "hejje-backup-2026-01-02.hejje").readText())
    }

    @Test fun everySettingWorthKeeping_isInTheBackup() = runBlocking {
        val settings = app.container.settings
        settings.update { it.copy(followRoads = false, live3d = false, liveTiger = true, obdEnabled = true, obdAuto = false, engineVoice = false) }
        val out = settings.export(settings.current)
        settings.reset()
        settings.import(out)
        val s = settings.current
        assertEquals(listOf(false, false, true, true, false, false), listOf(s.followRoads, s.live3d, s.liveTiger, s.obdEnabled, s.obdAuto, s.engineVoice))
    }

    @Test fun similarDrives_areAllOfThem_alsoWhenAnOlderOneIsOpened() = runBlocking {
        val day = 86_400_000L
        val ids = (0..5).map { trips.insertTrip("d$it", listOf(sim(DriveSim.T0 + it * day).segment()), "", null, null, emptyList()) }
        val found = SimilarDrives(trips, Ways(trips, java.io.File(app.cacheDir, "ways.bin"))).of(ids[1])!!
        assertEquals("those after it as well, latest first", listOf(ids[5], ids[4], ids[3], ids[2], ids[0]), found.drives.map { it.tripId })
        assertEquals("compared only with what was before it", listOf(ids[0]), found.usual!!.all.map { it.tripId })
        val first = SimilarDrives(trips, Ways(trips, java.io.File(app.cacheDir, "ways.bin"))).of(ids[0])!!
        assertNull(first.usual); assertEquals(5, first.drives.size)
    }

    @Test fun deletingEverything_leavesNoSavedSegments() = runBlocking {
        db.roadSegments().upsert(com.canis.hejje.data.db.RoadSegmentEntity(name = "Ring", aLat = 1.0, aLon = 1.0, bLat = 2.0, bLon = 2.0, createdAt = 1))
        db.obd().insert(listOf(com.canis.hejje.data.db.ObdPointEntity(session = "x", t = 1)))
        trips.deleteEverything()
        assertEquals(0, db.roadSegments().all().size)
        assertEquals(0, db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM obd_points").use { it.moveToFirst(); it.getInt(0) })
    }

    @Test fun oneUnreadableTrip_doesNotStopTheOthers_andMatchedOnesAreNotReadAgain() = runBlocking {
        val old = trips.addRecording(sim().segment(), gap, 0)!!
        val bad = trips.addRecording(sim(DriveSim.T0 + 5 * 3_600_000L).segment(), gap, 0)!!
        db.openHelper.writableDatabase.execSQL("UPDATE segments SET data = x'00' WHERE tripId = $bad")
        assertEquals(listOf(old), trips.needingRoads())
        assertEquals(listOf(old), trips.tracks().map { it.tripId })
        // Known to be matched: not asked for again.
        val ids = db.trips().segmentKeys().map { it.id }.toSet()
        assertEquals(emptyList<Long>(), trips.needingRoads(ids))
    }

    @Test fun tracks_followAnEdit() = runBlocking {
        val id = trips.addRecording(sim().segment(), gap, 0)!!
        val whole = trips.tracks().single().segments.single()
        trips.trim(id, whole.start + 60_000, whole.end)
        assertTrue(trips.tracks().single().segments.single().start > whole.start)
    }

    @Test fun privatePlaces_areNeverLookedUp_andDoNotKeepOlderTripsWaiting() = runBlocking {
        val asked = ArrayList<String>()
        val http = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            asked += chain.request().url.toString()
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("")
                .body(okhttp3.ResponseBody.create(null, """{"address":{"suburb":"Far","city":"Town"}}""")).build()
        }.build()
        val old = trips.addRecording(DriveSim(t = DriveSim.T0, lat = 14.0, lon = 76.0).drive(300, 15f).segment(), gap, 0)!!
        repeat(2) { trips.addRecording(sim(DriveSim.T0 + (it + 1) * 5 * 3_600_000L).segment(), gap, 0) }
        val home = trips.all().first { it.id != old }
        val places = PlaceRepository(db.places(), http, trips, app.container.settings, null) {
            listOf(com.canis.hejje.domain.Zone(home.startLat, home.startLon, 50_000.0))
        }
        assertNull(places.name(home.startLat, home.startLon))
        assertTrue(asked.isEmpty())
        places.fillMissing(limit = 1)
        assertEquals("Far, Town", trips.trip(old)!!.startPlace)
        assertTrue(asked.all { "lat=14." in it })
    }
}
