package com.canis.hejje.data

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.ObdPointEntity
import com.canis.hejje.data.db.ZoneEntity
import com.canis.hejje.domain.BackupTrip
import com.canis.hejje.domain.BackupView
import com.canis.hejje.domain.HejjeJson
import com.canis.hejje.domain.RawPoint
import com.canis.hejje.domain.TripRaw
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.random.Random

/** Two devices with their own trips and files, meeting at one pretend GitHub: whatever happens, nothing is lost. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyncDevicesTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private val devices = ArrayList<Device>()
    private val hub = FakeGithub()

    private inner class Device(val name: String, val chunk: Int = GithubBackup.CHUNK, val perRun: Int = GithubBackup.MAX_PER_RUN) {
        val context = object : ContextWrapper(app) {
            override fun getSharedPreferences(n: String, mode: Int) = app.getSharedPreferences("$name-$n", mode)
            override fun getFilesDir() = File(app.filesDir, name).apply { mkdirs() }
            override fun getExternalFilesDir(type: String?): File? = File(filesDir, "out").apply { mkdirs() }
        }
        val db = HejjeDb.create(context, inMemory = true)
        val trips = TripRepository(db)
        val backup = BackupManager(context, db, trips, app.container.settings)
        /** Made anew for every run, as after the app was closed. */
        val gh get() = GithubBackup(context, OkHttpClient.Builder().addInterceptor(hub).build(), backup, PlainVault, "https://api.github.test", chunk, perRun, 0)

        init {
            devices += this
            gh.save("me/backup", wifiOnly = true, token = "t")
        }

        suspend fun drive(uuid: String, hoursAgo: Long, raw: List<TripRaw> = emptyList()): Long {
            val sim = DriveSim(t = NOW - hoursAgo * 3_600_000).apply { heading = 30.0 }
            sim.drive(200, 15f).drive(10, 0f, accel = 1.5f)
            return trips.insertTrip(uuid, listOf(sim.segment()), "", null, null, emptyList(), raw = raw)
        }

        suspend fun id(uuid: String) = trips.byUuid(uuid)!!.id
        suspend fun note(uuid: String, text: String) { trips.setNote(id(uuid), text); Thread.sleep(3) }
        suspend fun note(uuid: String) = trips.byUuid(uuid)?.note
        suspend fun list() = db.changes().all().associate { it.uuid to it.deleted }
    }

    private fun there(uuid: String): BackupTrip = devices.first().backup.decodeTrip(hub.bytes(path(uuid)))
    private fun path(uuid: String) = "hejje/trips/$uuid.json.gz"

    @After fun close() = devices.forEach { it.db.close(); it.context.getSharedPreferences("github-backup", Context.MODE_PRIVATE).edit().clear().commit(); it.context.filesDir.deleteRecursively() }

    /** Two devices that both have the trips "a" and "b". */
    private suspend fun pair(): Pair<Device, Device> {
        val a = Device("phone")
        a.drive("a", 9); a.drive("b", 6)
        a.gh.sync()
        val b = Device("tablet")
        b.gh.syncBoth()
        assertEquals(setOf("a", "b"), b.trips.all().map { it.uuid }.toSet())
        return a to b
    }

    private suspend fun settled(vararg d: Device) {
        d.forEach { it.gh.syncBoth() }; d.forEach { it.gh.syncBoth() }
        val head = hub.head
        d.forEach { it.gh.syncBoth() }
        assertEquals("nothing goes back and forth", head, hub.head)
        d.forEach { assertEquals(it.name, emptyMap<String, Boolean>(), it.list()) }
    }

    private suspend fun Device.keep(uuid: String, name: String, at: Long, body: String = "{}") =
        backup.putViews(listOf(BackupView(uuid, "view", name, body, 5, at)))
    private suspend fun Device.views() = backup.views().associate { it.uuid to it.name }
    private val viewsPath = "hejje/views.json.gz"

    @Test fun savedViews_travel_joinAndAreAskedAboutBeforeTheyGo() = runBlocking {
        val (a, b) = pair()
        assertFalse("nothing saved, no file", viewsPath in hub.files())
        a.keep("v1", "Fuel at the junction", 10); a.keep("v2", "Speed by hour", 10)
        b.keep("v3", "Where I go", 11)
        settled(a, b)
        val all = mapOf("v1" to "Fuel at the junction", "v2" to "Speed by hour", "v3" to "Where I go")
        assertEquals(all, a.views()); assertEquals(all, b.views())
        // Edited on one; on both, the newest stays and the older one is in the history.
        a.keep("v1", "Renamed", 20)
        a.keep("v2", "newer", 40); b.keep("v2", "older", 30)
        a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals("Renamed", b.views()["v1"]); assertEquals("newer", b.views()["v2"])
        assertTrue("older" in hub.history(viewsPath).flatMap { a.backup.decodeViews(it).views }.map { it.name })
        assertFalse(b.gh.status.value.kept.single().mine)
        settled(a, b)
        // Deleted on one: the other one is asked, and nothing comes back by itself.
        a.backup.deleteViews(setOf("v1", "v3")); a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals(setOf("v1", "v3"), b.gh.pending.value.views.keys)
        assertEquals(3, b.views().size)
        b.gh.confirmDeletes()
        assertEquals(mapOf("v2" to "newer"), b.views())
        settled(a, b)
        assertEquals(mapOf("v2" to "newer"), a.views())
        // Deleted on one, kept on the other: it comes back.
        a.backup.deleteViews(setOf("v2")); a.gh.syncBoth(); b.gh.syncBoth(); b.gh.keepDeleted()
        settled(a, b)
        assertEquals(mapOf("v2" to "newer"), a.views())
    }

    @Test fun savedViews_onlySending_neverLosesTheOtherDevices() = runBlocking {
        val (a, b) = pair()
        a.keep("v1", "from the phone", 10); a.gh.sync()
        b.keep("v2", "from the tablet", 11); b.gh.sync()
        assertEquals(setOf("v1", "v2"), a.backup.decodeViews(hub.bytes(viewsPath)).views.map { it.uuid }.toSet())
        assertEquals("only sent, nothing taken over", setOf("v2"), b.views().keys)
        b.keep("v2", "changed", 12); b.gh.sync()
        assertEquals(setOf("v1", "v2"), a.backup.decodeViews(hub.bytes(viewsPath)).views.map { it.uuid }.toSet())
        settled(a, b)
        assertEquals(mapOf("v1" to "from the phone", "v2" to "changed"), a.views()); assertEquals(a.views(), b.views())
        assertTrue("an older Hejje rewrites this file: no views in it", a.backup.decodeMeta(hub.bytes("hejje/meta.json.gz")).views.isEmpty())
    }

    @Test fun savedViews_areInTheOneFileBackup_onceAndAsTheyWere() = runBlocking {
        val a = Device("phone")
        a.drive("a", 9)
        a.keep("v1", "Later \"trips\":[]", 10, body = """{"trips":[],"fromTheFuture":true}""")
        val file = ByteArrayOutputStream().also { a.backup.writeBackup(it) }.toByteArray()
        val b = Device("tablet")
        repeat(2) { b.backup.read(ByteArrayInputStream(file)) }
        assertEquals(a.backup.views(), b.backup.views())
        assertEquals(1, b.trips.all().size)
        // A new phone: from GitHub.
        a.gh.sync()
        val c = Device("new")
        c.gh.restore()
        assertEquals(a.backup.views(), c.backup.views())
    }

    @Test fun differentTrips_andDifferentPartsOfOneTrip_areJoined() = runBlocking {
        val (a, b) = pair()
        a.drive("new-a", 3); b.drive("new-b", 1)
        a.note("a", "hills")
        b.trips.setTag(b.id("a"), "Work", true)
        a.gh.syncBoth()
        val s = b.gh.syncBoth()
        assertEquals(1, s.merged); assertEquals(0, s.conflicts)
        settled(a, b)
        for (d in listOf(a, b)) {
            assertEquals(setOf("a", "b", "new-a", "new-b"), d.trips.all().map { it.uuid }.toSet())
            assertEquals("hills", d.note("a"))
            assertEquals(listOf("Work"), d.trips.tagNames(d.id("a")))
        }
    }

    @Test fun samePartEditedOnBoth_newestStays_olderIsInTheHistory() = runBlocking {
        val (a, b) = pair()
        // The one that syncs last has the older edit: it was never on GitHub before.
        b.note("a", "older, on the tablet")
        a.note("a", "newer, on the phone")
        a.gh.syncBoth()
        assertEquals(1, b.gh.syncBoth().conflicts)
        assertEquals("newer, on the phone", b.note("a"))
        assertTrue("older, on the tablet" in hub.history(path("a")).map { b.backup.decodeTrip(it).note })
        assertFalse(b.gh.status.value.kept.single().mine)
        // And the other way round.
        a.note("b", "older"); b.note("b", "newer")
        a.gh.syncBoth(); b.gh.syncBoth()
        assertTrue(b.gh.status.value.kept.first().mine)
        settled(a, b)
        assertEquals(listOf("newer", "newer"), listOf(a, b).map { it.note("b") })
        assertTrue("older" in hub.history(path("b")).map { b.backup.decodeTrip(it).note })
    }

    @Test fun deletedOnOne_editedOnTheOther_theEditStays() = runBlocking {
        val (a, b) = pair()
        a.trips.delete(a.id("a")); a.gh.syncBoth()
        b.note("a", "kept"); b.gh.syncBoth()
        assertEquals("kept", b.note("a"))
        assertEquals("kept", there("a").note)
        // The other order: the edit is on GitHub before the deletion gets there.
        b.note("b", "edited"); b.gh.syncBoth()
        a.trips.delete(a.id("b")); a.gh.syncBoth()
        settled(a, b)
        assertEquals("edited", a.note("b")); assertEquals("kept", a.note("a"))
    }

    @Test fun aDeletion_isNeverDoneElsewhereWithoutAsking_evenAfterRoadMatching() = runBlocking {
        val (a, b) = pair()
        a.trips.delete(a.id("a")); a.gh.syncBoth()
        assertTrue(path("a") !in hub.files())
        // The tablet only found the names of its places: that is no edit.
        b.trips.setPlaces(b.id("a"), "Home", "Hills")
        b.gh.syncBoth()
        assertEquals(setOf("a"), b.gh.pending.value.trips.keys)
        assertTrue(b.trips.byUuid("a") != null && path("a") !in hub.files())
        b.gh.confirmDeletes()
        assertEquals(null, b.trips.byUuid("a"))
        settled(a, b)
    }

    @Test fun bothAtOnce_theSecondJoinsAndTriesAgain() = runBlocking {
        val (a, b) = pair()
        a.drive("x", 2); a.note("a", "from the phone")
        b.drive("y", 1); b.trips.setTag(b.id("a"), "Work", true)
        hub.beforeMove = { runBlocking { b.gh.syncBoth() } }
        a.gh.sync()
        settled(a, b)
        assertEquals(setOf("a", "b", "x", "y"), a.trips.all().map { it.uuid }.toSet())
        assertEquals("from the phone", b.note("a")); assertEquals(listOf("Work"), a.trips.tagNames(a.id("a")))
    }

    @Test fun droppedAnywhere_andTheAppClosed_itGoesOnFromThere() = runBlocking {
        val a = Device("phone", chunk = 2)
        for (i in 1..5) a.drive("t$i", i * 2L)
        var tries = 0
        var n = 1
        while (true) {
            hub.dropAfter = n++
            val done = runCatching { a.gh.sync() }
            hub.dropAfter = -1
            // Whatever is crossed off is really there.
            val there = if (hub.head == null) emptySet() else hub.files().keys
            for (i in 1..5) if ("t$i" !in a.list()) assertTrue("t$i", path("t$i") in there)
            assertEquals(5, a.trips.all().size)
            if (done.isSuccess) break
            assertTrue(done.exceptionOrNull() is IOException)
            if (tries++ > 80) error("never finishes")
        }
        assertTrue(tries > 5)
        assertEquals(emptyMap<String, Boolean>(), a.list())
        // The same while pulling.
        val b = Device("tablet")
        n = 1
        while (true) {
            hub.dropAfter = n++
            val done = runCatching { b.gh.syncBoth() }
            hub.dropAfter = -1
            if (done.isSuccess) break
        }
        assertEquals(5, b.trips.all().size)
        settled(a, b)
        assertEquals(1 + 1 + 5, hub.files().size)
    }

    @Test fun anExpiredToken_changesNothing_andEverythingWaits() = runBlocking {
        val (a, _) = pair()
        a.note("a", "waiting")
        hub.expired = true
        assertTrue(runCatching { a.gh.syncBoth() }.exceptionOrNull() is GithubError)
        assertEquals("BAD_TOKEN", a.gh.status.value.message)
        assertEquals(mapOf("a" to false), a.list())
        hub.expired = false
        a.gh.sync()
        assertEquals("waiting", there("a").note)
    }

    @Test fun thousandsOfTrips_onlyWhatChangedIsReadAndSent() = runBlocking {
        val a = Device("phone", perRun = 5000)
        a.drive("t0", 1)
        val one = a.backup.trip("t0")!!
        for (i in 1 until COUNT) {
            val s = one.segments.single()
            val d = i * 3_600_000L
            a.backup.applyTrip(one.copy(uuid = "t$i", segments = listOf(com.canis.hejje.domain.BackupSegment(s.start - d, s.end - d, s.data))))
        }
        a.gh.sync()
        assertEquals(COUNT + 2, hub.files().size)
        hub.longList = true
        // Nothing changed: a few questions, and nothing is taken for missing although the list is cut short.
        hub.asked.clear()
        val still = a.gh.syncBoth()
        assertEquals(0, still.added + still.changed + still.removed + still.pulled + still.pending)
        assertTrue(hub.asked.toString(), hub.asked.size < 12 && hub.asked.none { it.contains("blobs") })
        a.note("t7", "one")
        hub.asked.clear()
        assertEquals(1, a.gh.sync().changed)
        assertEquals(1, hub.asked.count { it.contains("blobs") })
        val b = Device("tablet")
        b.gh.syncBoth()
        while (b.gh.status.value.toPull > 0) b.gh.pull()
        assertEquals(COUNT, b.trips.all().size)
    }

    private fun recorded(hours: Int): List<TripRaw> {
        val r = Random(4)
        val t0 = NOW - 9 * 3_600_000L
        val fixes = (0 until hours * 3600).map { i ->
            RawPoint(
                t0 + i * 1000 + r.nextInt(300), 12.97 + i * 1e-5 + r.nextDouble() * 1e-6, 77.59 + i * 1e-5, 900f + r.nextFloat(), r.nextFloat() * 30, if (i % 50 == 0) Float.NaN else r.nextFloat() * 20,
                912.3f + r.nextFloat(), r.nextFloat(), r.nextFloat(), -r.nextFloat(), r.nextFloat(), Float.NaN, fSpeed = r.nextFloat() * 30, fDist = r.nextFloat() * 30, fState = i % 3,
            )
        }
        val obd = (0 until hours * 3600).map { i ->
            ObdPointEntity(0, "", t0 + i * 1000 + 17, r.nextInt(90).toFloat(), 800f + r.nextInt(3000), 88f, r.nextInt(100) / 2.55f, null, 12.34f, null, 41f, null, 55f, if (i % 9 == 0) 13.9f else null, if (i == 5) true else null, if (i == 5) "P0420" else null)
        }
        return TripRaw.pieces(fixes, obd).also { p -> assertEquals(fixes, p.flatMap { it.fixes() }); assertEquals(obd, p.flatMap { it.readings() }) }
    }

    @Test fun aTripComesBack_exactlyAsRecorded_gpsAndObdIncluded() = runBlocking {
        val a = Device("phone")
        val raw = recorded(hours = 2)
        a.drive("a", 9, raw)
        a.gh.sync()
        println("raw per hour, KB: " + hub.bytes(path("a")).size / 2048)
        val b = Device("tablet")
        b.gh.syncBoth()
        fun all(d: Device) = runBlocking { d.trips.raw(d.id("a")) }
        assertEquals(raw.flatMap { it.fixes() }, all(b).flatMap { it.fixes() })
        assertEquals(raw.flatMap { it.readings() }, all(b).flatMap { it.readings() })
        assertArrayEquals(a.backup.encodeTrip(a.backup.trip("a")!!), b.backup.encodeTrip(b.backup.trip("a")!!))
        // The same through a backup file, and cutting the trip keeps every reading in one of the halves.
        val file = ByteArrayOutputStream().also { a.backup.writeBackup(it) }.toByteArray()
        val c = Device("third")
        assertEquals(ImportResult(added = 1), c.backup.read(ByteArrayInputStream(file)))
        assertArrayEquals(a.backup.encodeTrip(a.backup.trip("a")!!), c.backup.encodeTrip(c.backup.trip("a")!!))
        val t = c.trips.byUuid("a")!!
        c.trips.split(t.id, t.startTime + 100_000)
        val halves = c.trips.all().flatMap { c.trips.raw(it.id) }.sortedBy { it.start }
        assertEquals(raw.flatMap { it.fixes() }, halves.flatMap { it.fixes() })
    }

    @Test fun splitElsewhere_bothHalvesArrive() = runBlocking {
        val (a, b) = pair()
        val t = a.trips.byUuid("a")!!
        a.trips.split(t.id, t.startTime + 60_000)
        a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals(3, b.trips.all().size)
        settled(a, b)
    }

    @Test fun olderHejje_neverOverwritesNewerData() = runBlocking {
        val a = Device("phone")
        a.drive("a", 9, recorded(1))
        a.db.zones().upsert(ZoneEntity(0, "Home", 12.97, 77.59, 200.0))
        a.gh.sync()
        val old = there("a")
        val oldMeta = a.backup.decodeMeta(hub.bytes("hejje/meta.json.gz"))
        a.note("a", "newer")
        a.db.zones().all().single().let { a.db.zones().upsert(it.copy(name = "House")) }
        a.gh.sync()
        // An older version knows no edit times and no raw readings, and puts its own copy back.
        hub.change(mapOf(path("a") to a.backup.encodeTrip(old.copy(raw = emptyList(), editedAt = 0, tags = listOf("Work"))), "hejje/meta.json.gz" to a.backup.encodeMeta(oldMeta.copy(edits = emptyMap()))))
        a.gh.syncBoth()
        assertEquals("newer", a.note("a"))
        assertEquals("House", a.db.zones().all().single().name)
        assertEquals("newer", there("a").note)
        assertEquals("House", a.backup.decodeMeta(hub.bytes("hejje/meta.json.gz")).zones.single().name)
        assertEquals(old.raw.map { it.key }, there("a").raw.map { it.key })
        settled(a)
    }

    @Test fun aDamagedFile_isSkippedAndTold_andNeverGoesOverAGoodOne() = runBlocking {
        val (a, b) = pair()
        hub.change(mapOf(path("a") to "broken".toByteArray(), path("z") to "broken".toByteArray()))
        val s = b.gh.pull()
        assertEquals(2, s.damaged)
        assertEquals(2, b.trips.all().size)
        b.gh.syncBoth()
        assertEquals("the good copy goes back", "a", there("a").uuid)
        assertEquals(1, b.gh.syncBoth().damaged)
        a.gh.syncBoth()
        assertEquals(2, a.trips.all().size)
        // The places file: left alone, nothing taken over, nothing sent over it.
        hub.change(mapOf("hejje/meta.json.gz" to "broken".toByteArray()))
        a.gh.syncBoth()
        assertEquals("broken", String(hub.bytes("hejje/meta.json.gz")))
    }

    @Test fun manyTripsGone_areAskedAbout_inBothDirections() = runBlocking {
        val a = Device("phone")
        for (i in 1..12) a.drive("t$i", i * 2L)
        a.gh.sync()
        a.trips.all().forEach { a.trips.delete(it.id) }
        a.gh.syncBoth()
        assertEquals(12, a.gh.pending.value.out)
        assertEquals("nothing left GitHub", 14, hub.files().size)
        // A mistake: they come back.
        a.gh.bringBack(); a.gh.syncBoth()
        assertEquals(12, a.trips.all().size)
        a.trips.all().forEach { a.trips.delete(it.id) }
        a.gh.syncBoth(); a.gh.deleteThere(); a.gh.pull(); a.gh.sync()
        assertEquals(2, hub.files().size)
        assertEquals(0, a.gh.pending.value.out)
    }

    @Test fun lostTrips_withoutADeletion_comeBackFromGithub() = runBlocking {
        val (a, _) = pair()
        a.trips.delete(a.id("a"))
        a.db.changes().forget("a") // gone, and nobody deleted it
        a.gh.sync()
        assertTrue(path("a") in hub.files())
        a.gh.pull()
        assertTrue(a.trips.byUuid("a") != null)
    }

    @Test fun aFullBackupIsMadeAndOpened_beforeTheFirstSync() = runBlocking {
        val a = Device("phone")
        a.drive("a", 3); a.drive("b", 1)
        // Where it goes cannot be written: nothing is sent.
        val out = a.context.getExternalFilesDir(null)!!
        out.deleteRecursively()
        val copy = File(out, GithubBackup.SAFETY)
        File(copy.path + ".tmp").mkdirs()
        assertEquals(GithubBackup.Reason.NO_COPY, (runCatching { a.gh.sync() }.exceptionOrNull() as UnsafeError).reason)
        assertEquals(null, hub.head)
        out.deleteRecursively()
        a.gh.sync()
        val b = Device("tablet")
        assertEquals(ImportResult(added = 2), b.backup.read(copy.inputStream()))
        val made = copy.lastModified()
        a.gh.sync()
        assertEquals("only once", made, copy.lastModified())
    }

    @Test fun aNewTripGoesAtOnce_andAgainWithItsRoadsAndPlaces_withoutBackAndForth() = runBlocking {
        val (a, b) = pair()
        a.drive("n", 1)
        a.gh.sync()
        assertEquals(null, there("n").startPlace)
        a.trips.setPlaces(a.id("n"), "Home", "Hills")
        fun fitted(d: Device, share: Float) = runBlocking {
            val s = d.trips.segments(d.id("n")).single()
            d.trips.replaceSegments(d.id("n"), listOf(com.canis.hejje.domain.Segment(s.start, s.end, s.data.copy(roads = com.canis.hejje.domain.RoadFit(9, share)))))
        }
        fitted(a, 0.9f)
        assertEquals(1, a.gh.sync().changed)
        assertEquals("Home", there("n").startPlace)
        assertTrue(there("n").segments.single().data.roads != null)
        // The tablet matches it too, a little differently: that is no edit on either side.
        b.gh.syncBoth(); fitted(b, 0.8f); fitted(a, 0.7f)
        a.gh.sync(); assertEquals(0, b.gh.syncBoth().conflicts)
        settled(a, b)
    }

    @Test fun filesWithoutTheNewFields_areAsBefore() = runBlocking {
        val a = Device("phone")
        a.drive("a", 3)
        val json = HejjeJson.encodeToString(BackupTrip.serializer(), a.backup.trip("a")!!)
        assertFalse(json.contains("\"raw\"") || json.contains("editedAt"))
        val file = Codec.gunzip(ByteArrayOutputStream().also { a.backup.writeBackup(it) }.toByteArray())
        assertFalse(file.contains("\"edits\""))
        assertEquals("a", HejjeJson.decodeFromString(com.canis.hejje.domain.BackupFile.serializer(), file).trips.single().uuid)
    }

    @Test fun updatingFrom1_44_sendsNothingAgain_andStillKnowsWhatWasDeleted() = runBlocking {
        val a = Device("phone")
        for (i in 1..5) a.drive("t$i", i * 2L)
        a.gh.sync()
        // As 1.44.2 leaves it: no list of changes yet, one trip deleted and one edited but not sent.
        a.trips.delete(a.id("t1")); a.note("t2", "edited before the update")
        a.db.openHelper.writableDatabase.apply { execSQL("DELETE FROM changes"); execSQL("INSERT INTO changes(uuid, deleted, old) SELECT uuid, 0, 1 FROM trips") }
        val file = File(a.context.filesDir, "github-sync-base.json")
        val old = file.readText()
        file.writeText(old.replace(",\"v\":1", "").also { check(it != old) })
        File(a.context.filesDir, "github-edits.json").delete()
        assertEquals("not shown as waiting", 0, a.db.changes().all().count { !it.old })
        val s = a.gh.syncBoth()
        assertEquals(listOf(0, 1, 1, 0), listOf(s.added, s.changed, s.removed, s.pulled))
        assertEquals(4, a.trips.all().size)
        assertEquals("edited before the update", there("t2").note)
        settled(a)
    }

    @Test fun twoPlacesEdited_theNewestNameStays() = runBlocking {
        val a = Device("phone")
        a.db.zones().upsert(ZoneEntity(0, "Home", 12.97, 77.59, 200.0))
        a.drive("a", 9)
        a.gh.sync()
        val b = Device("tablet")
        b.gh.syncBoth()
        suspend fun name(d: Device, n: String) { d.db.zones().all().single().let { d.db.zones().upsert(it.copy(name = n)) } }
        name(a, "Older"); a.gh.syncBoth(); Thread.sleep(5)
        name(b, "Newer"); b.gh.syncBoth()
        a.gh.syncBoth()
        assertEquals(listOf("Newer", "Newer"), listOf(a, b).map { it.db.zones().all().single().name })
        settled(a, b)
    }

    private companion object {
        val NOW = System.currentTimeMillis()
        const val COUNT = 2000
    }
}
