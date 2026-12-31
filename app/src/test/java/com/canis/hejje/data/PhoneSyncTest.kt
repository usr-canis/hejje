package com.canis.hejje.data

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.MomentEntity
import com.canis.hejje.data.db.RouteEntity
import com.canis.hejje.data.db.ZoneEntity
import com.canis.hejje.domain.BackupView
import com.canis.hejje.domain.DriveSim
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Saved
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.TripRaw
import com.canis.hejje.sync.Content
import com.canis.hejje.sync.Engine
import com.canis.hejje.sync.Limits
import com.canis.hejje.sync.Manifest
import com.canis.hejje.sync.Pack
import com.canis.hejje.sync.list
import java.io.File
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Phones that each write in their own folder of one pretend GitHub: whatever happens, nothing is lost and all end the same. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneSyncTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private val devices = ArrayList<Device>()
    private val hub = FakeGithub().apply { longList = true }
    /** A second, empty repository. */
    private val fresh = FakeGithub(name = "me/fresh").apply { longList = true }
    private val hubs = okhttp3.Interceptor { c -> (if (c.request().url.encodedPath.startsWith("/repos/me/fresh")) fresh else hub).intercept(c) }
    private var real = T0

    /** A phone. [wrong]: how far its clock is off. */
    private inner class Device(val name: String, var wrong: Long = 0, val limits: Limits = Limits(spare = 0)) {
        val context = object : ContextWrapper(app) {
            override fun getSharedPreferences(n: String, mode: Int) = app.getSharedPreferences("$name-$n", mode)
            override fun getFilesDir() = File(app.filesDir, name).apply { mkdirs() }
            override fun getNoBackupFilesDir() = File(filesDir, "apart").apply { mkdirs() }
            override fun getExternalFilesDir(type: String?): File? = File(filesDir, "out").apply { mkdirs() }
        }
        val db = HejjeDb.create(context, inMemory = true)
        val trips = TripRepository(db)
        val backup = BackupManager(context, db, trips, app.container.settings)
        var recording = false
        var free = Long.MAX_VALUE
        var sync = open()
        private fun open() = PhoneSync(context, db, trips, app.container.settings, backup, name, limits, { real + wrong }, { !recording }) { free }
        val gh get() = GithubBackup(context, OkHttpClient.Builder().addInterceptor(hubs).build(), backup, PlainVault, "https://api.github.test", sync = sync)

        init { devices += this; gh.save("me/backup", wifiOnly = true, token = "t") }

        /** The app is closed and opened again. */
        fun restart() { sync.store.db.close(); sync = open() }

        suspend fun drive(uuid: String, minutesAgo: Long, raw: Boolean = false, heading: Double = 30.0, seed: Int = 1, obd: Boolean = false): Long {
            val sim = DriveSim(t = T0 - minutesAgo * 60_000, seed = seed, positionNoiseM = 3.0).apply { this.heading = heading }
            sim.drive(120, 15f).drive(10, 0f, accel = 1.5f)
            return trips.insertTrip(uuid, listOf(sim.segment()), "", null, null, emptyList(), raw = if (raw) TripRaw.pieces(sim.points, emptyList()) else emptyList())
        }
        suspend fun id(uuid: String) = trips.byUuid(uuid)!!.id
        suspend fun has(uuid: String) = trips.byUuid(uuid) != null
        suspend fun note(uuid: String, text: String) { real += 1000; trips.setNote(id(uuid), text); sync.notice() }
        suspend fun note(uuid: String) = trips.byUuid(uuid)?.note
        val folder get() = Pack.folder(sync.store.device)

        /** All a person can see, and all that was recorded. */
        suspend fun all(): Map<String, Any> = trips.all().associate { t ->
            t.uuid to listOf(t.note, t.startPlace, t.endPlace, t.vehicleId, t.passenger, trips.tagNames(t.id).sorted(), Content.drive(trips.segments(t.id)), trips.raw(t.id).map(Content::raw))
        } + db.zones().all().associate { "z" + it.lat to it.copy(id = 0) } + db.savedViews().all().associate { it.uuid to it.copy(id = 0) } + db.moments().all().associate { "m" + it.uuid to it.copy(id = 0) } + db.routes().all().associate { "r" + it.uuid to it.copy(id = 0) }
    }

    @After fun close() = devices.forEach { it.sync.store.db.close(); it.db.close(); it.context.getSharedPreferences("github-backup", Context.MODE_PRIVATE).edit().clear().commit(); it.context.filesDir.deleteRecursively() }

    private suspend fun pair(): Pair<Device, Device> {
        val a = Device("one"); val b = Device("two")
        a.drive("a", 900, raw = true); a.drive("b", 600)
        a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals(a.all(), b.all())
        return a to b
    }

    private suspend fun settled(vararg d: Device) {
        repeat(2) { d.forEach { it.gh.syncBoth() } }
        val head = hub.head
        d.forEach { it.gh.syncBoth() }
        assertEquals("nothing goes back and forth", head, hub.head)
        d.forEach { assertEquals(it.name, 0, it.sync.store.unsent) }
        d.forEach { assertEquals("${d[0].name} and ${it.name}", d[0].all(), it.all()) }
    }

    @Test fun drivesAndEdits_reachEveryPhone_eachInItsOwnFolder() = runBlocking {
        val (a, b) = pair()
        b.drive("c", 100, raw = true)
        a.note("a", "hills"); b.trips.setTag(b.id("a"), "Work", true)
        a.trips.setVehicle(a.id("b"), 1, passenger = true)
        a.db.zones().upsert(ZoneEntity(0, "Home", 1.9, 2.6, 200.0)); b.db.zones().upsert(ZoneEntity(0, "Work", 1.8, 2.5, 150.0))
        b.backup.putViews(listOf(BackupView("v", "sql", "Mine", "SELECT 1", 5, 5)))
        settled(a, b)
        assertEquals("hills", b.note("a")); assertEquals(listOf("Work"), a.trips.tagNames(a.id("a"))); assertTrue(b.trips.byUuid("b")!!.passenger)
        assertEquals(setOf("Home", "Work"), a.db.zones().all().map { it.name }.toSet())
        val folders = hub.files().keys.filter { it.startsWith(Pack.ROOT) }.map { it.split('/')[2] }.toSet()
        assertEquals(setOf(a.sync.store.device, b.sync.store.device), folders)
        assertTrue("the format before is never written", hub.files().keys.none { it.startsWith("hejje/") })
        assertTrue(a.sync.state.value.verified > 0)
    }

    @Test fun theLaterEditWins_howeverWrongTheClock() = runBlocking {
        val (a, b) = pair()
        b.wrong = -400L * 24 * 3600 * 1000
        a.note("a", "first"); a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals("first", b.note("a"))
        b.note("a", "seen the first, then changed"); b.gh.syncBoth(); a.gh.syncBoth()
        assertEquals("seen the first, then changed", a.note("a"))
        settled(a, b)
    }

    @Test fun editedOnBoth_oneStays_theOtherIsKept_andThePersonIsTold() = runBlocking {
        val (a, b) = pair()
        a.note("a", "older"); b.note("a", "newer")
        b.gh.syncBoth(); a.gh.syncBoth()
        assertEquals("newer", a.note("a"))
        assertEquals(TripPart, a.gh.status.value.kept.single().let { it.part.toString() to it.mine })
        settled(a, b)
        assertTrue("the older one is in the repository", changes(a).any { it.value == "older" })
    }

    private fun changes(of: Device) = hub.files().filterKeys { it.startsWith(of.folder + "/log") }.values.flatMap { sha ->
        val f = File.createTempFile("log", null).apply { writeBytes(hub.blobs.getValue(sha)) }
        buildList { Pack.readLog(f, {}, {}, { add(it) }) }.also { f.delete() }
    }

    @Test fun aDeletion_isAskedAbout_andNotUndoneByAnOldPhone() = runBlocking {
        val (a, b) = pair()
        val old = Device("old"); old.gh.syncBoth()
        a.trips.delete(a.id("a")); a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals(setOf("a"), b.gh.pending.value.trips.keys); assertTrue(b.has("a"))
        b.gh.confirmDeletes(); assertFalse(b.has("a"))
        // A phone that was off all the while edited it: the edit does not bring it back anywhere.
        old.note("a", "still here"); old.gh.syncBoth()
        a.gh.syncBoth(); b.gh.syncBoth()
        assertFalse(a.has("a")); assertFalse(b.has("a"))
        assertEquals("asked there too", setOf("a"), old.gh.pending.value.trips.keys)
        // Kept there: now it is back, with its edit, everywhere.
        old.gh.keepDeleted()
        settled(old, a, b)
        assertEquals("still here", a.note("a"))
        assertEquals(1, a.trips.raw(a.id("a")).size)
    }

    @Test fun undoingADeletionThatWasSent_bringsItBack() = runBlocking {
        val (a, b) = pair()
        val undo = a.trips.delete(a.id("b"))!!
        a.gh.syncBoth(); b.gh.syncBoth()
        a.trips.undo(undo)
        settled(a, b)
        assertTrue(b.has("b")); assertEquals(0, b.gh.pending.value.count)
    }

    @Test fun manyDeleted_areAskedAbout_andComeBack() = runBlocking {
        val a = Device("one"); val b = Device("two")
        for (i in 1..6) a.drive("t$i", i * 100L)
        a.gh.syncBoth(); b.gh.syncBoth()
        a.trips.all().forEach { a.trips.delete(it.id) }
        a.gh.syncBoth(); a.gh.syncBoth()
        assertEquals(6, a.gh.pending.value.out); assertEquals("not by themselves", 0, a.trips.all().size)
        b.gh.syncBoth(); assertEquals(0, b.gh.pending.value.count)
        a.gh.bringBack(); a.gh.syncBoth()
        assertEquals(6, a.trips.all().size)
        a.trips.all().forEach { a.trips.delete(it.id) }
        a.gh.syncBoth(); a.gh.deleteThere(); a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals(6, b.gh.pending.value.trips.size)
    }

    @Test fun lostWithoutADeletion_comesBack() = runBlocking {
        val (a, b) = pair()
        val before = a.all()
        a.trips.delete(a.id("a")); a.db.changes().forget("a")
        a.gh.syncBoth()
        assertEquals(before, a.all())
        settled(a, b)
    }

    @Test fun twoPhonesInOneCar_bothKept_countedOnce_twoCarsAreTwoDrives() = runBlocking {
        val a = Device("one"); val b = Device("two")
        a.drive("a", 300, raw = true, seed = 1); b.drive("b", 300, raw = true, seed = 2)
        b.drive("other-car", 200, heading = 200.0); a.drive("mine", 200, heading = 30.0)
        repeat(3) { a.gh.syncBoth(); b.gh.syncBoth() }
        assertEquals(setOf("a", "mine", "other-car"), a.trips.all().map { it.uuid }.toSet())
        assertEquals(setOf("b", "mine", "other-car"), b.trips.all().map { it.uuid }.toSet())
        assertEquals(1, a.sync.state.value.twins)
        // Its own deleted: the other phone's recording comes in.
        a.trips.delete(a.id("a")); a.gh.syncBoth(); a.gh.syncBoth()
        assertTrue(a.has("b")); assertEquals(1, a.trips.raw(a.id("b")).size)
    }

    @Test fun cutOffAnywhere_andTheAppClosed_nothingIsLostOrTwice() = runBlocking {
        val a = Device("one", limits = Limits(files = 1, cap = 2_000, spare = 0))
        for (i in 1..4) a.drive("t$i", i * 100L, raw = true)
        fun until(d: Device) = runBlocking {
            var n = 1
            while (true) {
                hub.dropAfter = n++
                val done = runCatching { d.gh.syncBoth() }
                hub.dropAfter = -1
                d.restart()
                // Whatever is on GitHub is whole.
                if (hub.head != null) hub.files().filterKeys { it.endsWith(Manifest.NAME) }.values.forEach { m -> val x = Manifest.decode(hub.blobs.getValue(m))!!; assertEquals(x.log, hub.files().keys.count { "/${x.device}/log/" in it }) }
                if (done.isSuccess && d.sync.store.unsent == 0) break
                if (done.isFailure) assertTrue("" + done.exceptionOrNull(), done.exceptionOrNull() is IOException)
                check(n < 200)
            }
        }
        until(a)
        val ids = hub.files().filterKeys { "/data/" in it }.values.flatMap { sha -> val f = File.createTempFile("data", null).apply { writeBytes(hub.blobs.getValue(sha)) }; buildList { Pack.blobs(f) { id, _ -> add(id) } } }
        assertEquals("each drive once", ids.toSet().size, ids.size)
        val b = Device("two"); until(b)
        settled(a, b)
        assertEquals(4, b.trips.all().size)
    }

    @Test fun refusals_changeNothing() = runBlocking {
        val (a, b) = pair()
        a.note("a", "waiting")
        val head = hub.head
        suspend fun fails(reason: String) { assertTrue(runCatching { a.gh.syncBoth() }.exceptionOrNull() is IOException); assertEquals(reason, a.gh.status.value.message); assertEquals(head, hub.head); assertTrue(a.sync.store.unsent > 0) }
        hub.private = false; fails("PUBLIC"); hub.private = true
        hub.expired = true; fails("BAD_TOKEN"); hub.expired = false
        a.free = 10; fails("NO_SPACE"); a.free = Long.MAX_VALUE
        a.recording = true; assertTrue(runCatching { a.gh.syncBoth() }.isFailure); assertEquals(head, hub.head); a.recording = false
        // A newer Hejje writes there: this one stops, and drops nothing.
        val path = Pack.manifestPath(b.sync.store.device)
        val good = hub.bytes(path)
        hub.change(mapOf(path to String(good).replace("\"format\":2", "\"format\":3,\"new\":{\"x\":1}").toByteArray()))
        val moved = hub.head
        assertTrue(runCatching { a.gh.syncBoth() }.isFailure); assertEquals("NEWER", a.gh.status.value.message); assertEquals(moved, hub.head)
        hub.change(mapOf(path to good))
        settled(a, b)
        assertEquals("waiting", b.note("a"))
    }

    @Test fun anotherDeviceFaster_goesOnTop() = runBlocking {
        val (a, b) = pair()
        a.note("a", "from one"); b.drive("x", 50)
        hub.beforeMove = { runBlocking { b.gh.syncBoth() } }
        a.gh.syncBoth()
        settled(a, b)
        assertTrue(a.has("x")); assertEquals("from one", b.note("a"))
    }

    @Test fun aCopiedPhone_becomesAnotherDevice() = runBlocking {
        val a = Device("one"); a.drive("a", 300); a.gh.syncBoth()
        // The whole phone is copied, sync's own data too.
        val b = Device("two")
        a.sync.store.db.close()
        File(a.context.noBackupFilesDir, "sync").copyRecursively(File(b.context.noBackupFilesDir, "sync").apply { b.sync.store.db.close(); deleteRecursively() })
        a.restart(); b.restart()
        a.trips.byUuid("a")!!.let { t -> b.trips.insertTrip("a", a.trips.segments(t.id), "", null, null, emptyList()) }
        assertEquals(a.sync.store.device, b.sync.store.device)
        a.drive("from-a", 200); a.gh.syncBoth()
        b.drive("from-b", 100); b.gh.syncBoth()
        assertNotEquals(a.sync.store.device, b.sync.store.device)
        settled(a, b)
        assertEquals(setOf("a", "from-a", "from-b"), a.trips.all().map { it.uuid }.toSet())
    }

    @Test fun anEmptiedRepository_isFilledAgain() = runBlocking {
        val (a, b) = pair()
        val before = a.all()
        hub.change(hub.files().keys.filter { it.startsWith(Pack.ROOT) }.associateWith { null })
        a.gh.syncBoth()
        val c = Device("three"); c.gh.syncBoth()
        assertEquals(before, c.all())
        settled(a, b, c)
    }

    @Test fun aDamagedFile_isToldAndTakesNothingAway() = runBlocking {
        val (a, b) = pair()
        a.drive("c", 50, raw = true); a.gh.syncBoth()
        val data = hub.files().keys.filter { it.startsWith(a.folder + "/data") }.max()
        val good = hub.bytes(data)
        hub.change(mapOf(data to good.copyOf(good.size / 2)))
        b.gh.syncBoth()
        assertTrue(b.gh.status.value.damaged > 0); assertFalse(b.has("c")); assertTrue(b.has("a"))
        hub.change(mapOf(data to good))
        settled(a, b)
        assertTrue(b.has("c"))
    }

    /** What an older Hejje left on GitHub, and still writes there, comes in; and it is never written to. */
    @Test fun fromTheFormatBefore_everythingComesAlong_andItIsLeftAlone() = runBlocking {
        val a = Device("one"); val b = Device("two")
        fun before(d: Device) = GithubBackup(d.context, OkHttpClient.Builder().addInterceptor(hub).build(), d.backup, PlainVault, "https://api.github.test", paceMs = 0)
        a.drive("a", 900, raw = true); a.drive("b", 600); a.trips.setTag(a.id("a"), "Work", true)
        a.db.zones().upsert(ZoneEntity(0, "Home", 1.9, 2.6, 200.0))
        before(a).sync(); before(b).syncBoth()
        b.trips.setNote(b.id("b"), "note"); before(b).syncBoth(); before(a).syncBoth()
        val old = hub.files().filterKeys { it.startsWith("hejje/") }
        // Both updated, in turn. The same trip and place, so nothing is there twice.
        a.gh.syncBoth(); b.gh.syncBoth()
        settled(a, b)
        assertEquals(2, b.trips.all().size); assertEquals(1, a.db.zones().all().size)
        assertEquals(old, hub.files().filterKeys { it.startsWith("hejje/") })
        // A third phone is not updated yet, and writes as before.
        val c = Device("late"); before(c).syncBoth(); c.drive("late", 30); c.trips.setNote(c.id("a"), "from the old one"); before(c).syncBoth()
        settled(a, b)
        assertTrue(b.has("late")); assertEquals("from the old one", a.note("a")); assertEquals(listOf("Work"), a.trips.tagNames(a.id("a")))
        // A new phone without anything gets all of it.
        val d = Device("new"); d.gh.syncBoth()
        settled(a, b, d)
        assertEquals(3, d.trips.all().size)
    }

    @Test fun roadsAreShared_butAreNoEdit() = runBlocking {
        val (a, b) = pair()
        suspend fun fit(d: Device, share: Float) = d.trips.segments(d.id("a")).single().let { s ->
            d.trips.replaceSegments(d.id("a"), listOf(Segment(s.start, s.end, s.data.copy(roads = com.canis.hejje.domain.RoadFit(4, share, s.data.route)))))
        }
        fit(a, 0.9f); a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals(4, b.trips.segments(b.id("a")).single().data.roads?.ver)
        // Cut while the other one only matched it: the cut counts, and nobody is told of a clash.
        b.trips.byUuid("a")!!.let { b.trips.trim(it.id, it.startTime + 20_000, it.endTime) }
        fit(a, 0.8f)
        settled(a, b)
        assertTrue(a.gh.status.value.kept.isEmpty() && b.gh.status.value.kept.isEmpty())
        assertEquals("all that was recorded stays", 1, a.trips.raw(a.id("a")).size)
    }

    @Test fun splitAndJoin_arriveWhole() = runBlocking {
        val (a, b) = pair()
        val t = a.trips.byUuid("a")!!
        a.trips.split(t.id, t.startTime + 60_000); settled(a, b)
        assertEquals(3, b.trips.all().size)
        val parts = b.trips.all().filter { it.uuid != "b" }.sortedBy { it.startTime }
        b.trips.merge(parts[0].id, parts[1].id)
        b.gh.syncBoth(); a.gh.syncBoth(); a.gh.confirmDeletes()
        settled(a, b)
        assertEquals(2, a.trips.all().size)
    }

    /** The new half may come first there, while the trip it was cut from is still whole. */
    @Test fun splitWithAnyId_arrives_whicheverComesFirst() = runBlocking {
        val (a, b) = pair()
        val whole = a.trips.byUuid("a")!!
        val raw = a.trips.raw(whole.id)
        val (first, second) = com.canis.hejje.domain.TripEditor.split(a.trips.segments(whole.id), whole.startTime + 60_000)
        // "0" sorts before "a", so it is taken over before it.
        a.trips.insertTrip("0", second, "", null, null, emptyList(), raw = raw.mapNotNull { it.cut(whole.startTime + 60_000).second })
        a.trips.applyFromBackup("a", first, "", null, null, emptyList(), null, false, 5, raw.mapNotNull { it.cut(whole.startTime + 60_000).first })
        a.gh.syncBoth(); b.gh.syncBoth()
        assertTrue(b.has("0")); assertEquals(a.all(), b.all()); assertEquals(0, b.sync.state.value.twins)
        settled(a, b)
    }

    /** What was edited before the first sync has the time it was made; the phone's clock was put right since. */
    @Test fun anEditAfterTheFirstSync_winsOverTheOneBefore_alsoWithTheClockSetBack() = runBlocking {
        val a = Device("one"); val b = Device("two")
        a.drive("a", 900); a.trips.setNote(a.id("a"), "before") // with the time of today, long after T0
        assertTrue(a.trips.byUuid("a")!!.editedAt > real + a.wrong)
        a.gh.syncBoth(); b.gh.syncBoth(); assertEquals("before", b.note("a"))
        a.note("a", "after"); a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals("after", b.note("a")); settled(a, b)
    }

    /** Said, not passed over; the others go on, edits to it too, and what is there is not written over. */
    @Test fun aTripThatCannotBeRead_isSaid_andHoldsNothingUp() = runBlocking {
        val (a, b) = pair()
        a.drive("c", 200, raw = true); a.drive("d", 100, raw = true)
        fun spoil(table: String, column: String, id: Long) = a.db.openHelper.writableDatabase.execSQL("UPDATE $table SET $column = x'00' WHERE tripId = $id")
        val (seg, raw) = listOf("segments", "trip_raw").map { t -> t to a.db.openHelper.readableDatabase.query("SELECT * FROM $t LIMIT 1").use { c -> (0 until c.columnCount).first { c.moveToFirst() && c.getType(it) == android.database.Cursor.FIELD_TYPE_BLOB }.let(c::getColumnName) } }
        spoil(seg.first, seg.second, a.id("c")); spoil(raw.first, raw.second, a.id("d"))
        a.note("c", "still noted"); a.gh.syncBoth()
        assertEquals(2, a.sync.state.value.unreadable)
        b.gh.syncBoth()
        assertEquals(0, b.gh.status.value.toPull); assertFalse(b.has("c")); assertTrue(b.has("d"))
        b.note("d", "from two"); b.note("a", "and this"); b.gh.syncBoth(); a.gh.syncBoth()
        assertEquals("from two", a.note("d")); assertEquals("and this", a.note("a"))
        a.restart(); a.gh.syncBoth()
        assertEquals("said for as long as it is so", 2, a.sync.state.value.unreadable)
    }

    private fun Device.spoil(id: Long) = db.openHelper.writableDatabase.execSQL("UPDATE segments SET data = x'00' WHERE tripId = $id")

    /** Damaged only after it was in step: what others did to it is looked at, and does not stop the rest. */
    @Test fun aTripDamagedLater_keepsNothingFromComingIn() = runBlocking {
        val (a, b) = pair()
        a.trips.segments(a.id("a")).single().let { s -> a.trips.replaceSegments(a.id("a"), listOf(Segment(s.start, s.end, s.data.copy(roads = com.canis.hejje.domain.RoadFit(4, .9f, s.data.route))))) }
        a.drive("c", 200, raw = true); a.gh.syncBoth()
        b.spoil(b.id("a"))
        // The same drive as one from the other phone, and it cannot be read here.
        b.drive("twin", 200); b.spoil(b.id("twin"))
        b.gh.pull()
        assertTrue(b.gh.status.value.ok); assertTrue(b.has("c"))
    }

    @Test fun aDriveThatNeverReachedTheNewRepository_isCounted_andNothingIsSaidToBeSafe() = runBlocking {
        val (a, _) = pair()
        assertTrue(a.sync.state.value.verified > 0)
        a.spoil(a.id("a")); a.restart()
        a.gh.save("me/fresh", wifiOnly = true, token = null); a.gh.syncBoth(); a.gh.syncBoth()
        assertEquals(0L, a.sync.state.value.verified); assertEquals(1, a.sync.state.value.unreadable)
    }

    @Test fun anotherDevicesFolder_withoutAReadableList_isCountedAsDamaged() = runBlocking {
        val (a, b) = pair()
        hub.change(mapOf(Pack.manifestPath(a.sync.store.device) to "nonsense".toByteArray()))
        assertEquals(1, b.gh.syncBoth().damaged)
    }

    /** Not the network: said as what it is, to the page and to the worker, which know only an IOException. */
    @Test fun aFaultOnThePhone_isRecorded_andAfterAWeekToldOnce() = runBlocking {
        val a = Device("one"); a.drive("a", 100); a.gh.syncBoth(); a.note("a", "waits"); val gh = a.gh
        a.sync.store.db.run("ALTER TABLE marks RENAME TO gone")
        assertEquals(GithubBackup.Reason.BROKEN, (runCatching { gh.syncBoth() }.exceptionOrNull() as? UnsafeError)?.reason)
        assertFalse(gh.status.value.ok); assertEquals("BROKEN", gh.status.value.message)
        val day = 24 * 3600_000L; val now = System.currentTimeMillis()
        assertEquals(null, gh.failingLong(now + 6 * day)); assertEquals(GithubBackup.Reason.BROKEN, gh.failingLong(now + 8 * day)); assertEquals("once", null, gh.failingLong(now + 9 * day))
        a.sync.store.db.run("ALTER TABLE gone RENAME TO marks"); gh.syncBoth(); a.note("a", "again")
        assertEquals("it worked since", null, gh.failingLong(now + 20 * day))
    }

    @Test fun deleteAll_forgetsTheSyncToo_unlessTheBackupIsOn() = runBlocking {
        val (a, _) = pair()
        a.note("a", "to the doctor")
        a.trips.deleteEverything(); a.gh.deleteCopy()
        assertTrue("others are still to be told", a.sync.store.ids(Engine.TRIP).isNotEmpty())
        a.gh.turnOff(); a.gh.deleteCopy()
        assertTrue(a.sync.store.ids(Engine.TRIP).isEmpty()); assertEquals(0, a.sync.store.unsent)
        a.restart(); assertTrue(a.sync.store.device.isNotEmpty())
    }

    @Test fun aBackupInParts_isNotCalledComplete_beforeItIs() = runBlocking {
        val a = Device("one", limits = Limits(commits = 1, changes = 3, spare = 0))
        for (i in 1..4) a.drive("t$i", i * 100L, raw = true)
        a.gh.syncBoth()
        assertTrue(a.sync.store.unsent > 0); assertEquals("not everything is there", 0, a.sync.state.value.verified)
        repeat(60) { if (a.sync.store.unsent > 0) a.gh.syncBoth() }
        a.gh.syncBoth()
        assertEquals(0, a.sync.store.unsent); assertTrue(a.sync.state.value.verified > 0)
    }

    /** The page looks what waits, or the network drops: the person is still told whose edit stayed. */
    @Test fun aClash_isTold_alsoWhenTheRunThatFoundItWasCutOff() = runBlocking {
        val (a, b) = pair()
        a.note("a", "older"); b.note("a", "newer"); b.gh.syncBoth()
        a.gh.look()
        a.gh.syncBoth()
        assertEquals("found by a look", TripPart, a.gh.status.value.kept.singleOrNull()?.let { it.part.toString() to it.mine })
        a.gh.seenKept(); a.gh.syncBoth(); assertTrue("told once", a.gh.status.value.kept.isEmpty())
        settled(a, b)

        a.note("b", "older"); b.note("b", "newer"); b.gh.syncBoth()
        var n = 1
        while (true) { hub.dropAfter = n++; val done = runCatching { a.gh.syncBoth() }.isSuccess; hub.dropAfter = -1; a.restart(); if (done) break }
        assertEquals("found by a run cut off", TripPart, a.gh.status.value.kept.singleOrNull()?.let { it.part.toString() to it.mine })
    }

    /** Someone tidies up on GitHub and removes the folder of an old phone: what only it had sent goes there again. */
    @Test fun anotherDevicesFolderRemoved_whatIsHereGoesThereAgain() = runBlocking {
        val (a, b) = pair()
        val before = b.all()
        hub.change(hub.files().keys.filter { it.startsWith(a.folder) }.associateWith { null })
        real += 8L * 24 * 3600 * 1000 // looked for once a week
        b.gh.syncBoth(); b.gh.syncBoth()
        val c = Device("three"); c.gh.syncBoth()
        assertEquals(before, c.all()); assertEquals(0, c.gh.status.value.damaged)
        settled(b, c)
    }

    /** The file it was in is gone, and the same drive was sent again in another one. */
    @Test fun aDriveSentAgain_isFoundWhereItIsNow() = runBlocking {
        val a = Device("one"); val b = Device("two")
        a.drive("a", 900, raw = true); a.gh.syncBoth(); b.gh.look()
        hub.change(hub.files().keys.filter { it.startsWith(a.folder + "/data") }.associateWith { null })
        real += 8L * 24 * 3600 * 1000
        runCatching { a.gh.syncBoth() }; a.gh.syncBoth()
        b.gh.syncBoth(); b.gh.syncBoth()
        assertTrue(b.has("a")); assertEquals(0, b.gh.status.value.damaged)
        settled(a, b)
    }

    /** From a newer Hejje, or a mistake in one: that trip waits, the others come in. */
    @Test fun aDriveThisVersionCannotRead_holdsNothingUp() = runBlocking {
        val a = Device("one"); val b = Device("two")
        a.drive("a", 900); a.gh.syncBoth(); a.drive("b", 600); a.gh.syncBoth()
        val data = hub.files().keys.filter { it.startsWith(a.folder + "/data") }.min()
        val good = hub.bytes(data)
        val f = File.createTempFile("data", null).apply { writeBytes(good) }
        val ids = buildList { Pack.blobs(f) { id, _ -> add(id) } }
        Pack.Writer(f).use { w -> ids.forEach { w.line("$it\t{\"new\":1}") } }
        hub.change(mapOf(data to f.readBytes())); f.delete()
        b.gh.syncBoth()
        assertTrue(b.has("b")); assertFalse(b.has("a")); assertTrue(b.gh.status.value.damaged > 0)
        b.note("b", "goes on"); b.gh.syncBoth(); a.gh.syncBoth(); assertEquals("goes on", a.note("b"))
        hub.change(mapOf(data to good)); b.gh.syncBoth()
        assertTrue(b.has("a"))
    }

    private suspend fun look(d: Device, uuid: String, mark: String = "m") {
        val t = d.trips.byUuid(uuid)!!; val x = ExtrasStore(d.db)
        for (k in Extras.KINDS) {
            val body = when (k) {
                Extras.WEATHER -> ExtraForm.hoursJson(listOf(com.canis.hejje.data.Weather.Hour(t.startTime / 1000, 1.0, 2.0, 3.0, 4)))
                Extras.GROUND -> ExtraForm.cutsJson(emptyList())
                Extras.WILD -> ExtraForm.wildJson(com.canis.hejje.domain.SavedWild(5, emptyList()))
                else -> ExtraForm.spansJson(listOf(Extras.Span(t.startTime, t.endTime, mark, 5.0)))
            }
            x.put(t.id, t.startTime, t.endTime, if (k == Extras.WILD) Saved(k, Extras.NOTHING, "s", real, Extras.VERSION, t.startTime, t.endTime) else Saved(k, Extras.DONE, "source of $mark", real, Extras.VERSION, t.startTime, t.endTime, 0, body))
        }
    }
    private suspend fun looked(d: Device) = d.trips.all().associate { it.uuid to ExtrasStore(d.db).of(it.id).sortedBy { x -> x.kind } }

    @Test fun whatOnePhoneLookedUp_theOthersNeedNotAskFor() = runBlocking {
        val (a, b) = pair()
        look(a, "a")
        settled(a, b)
        assertEquals(Extras.KINDS.size, looked(b).getValue("a").size); assertEquals(looked(a), looked(b))
        assertEquals("only the other trip waits", listOf("b"), ExtrasStore(b.db).due(Extras.KINDS).map { b.trips.trip(it.tripId)!!.uuid }.distinct())
        // Both looked the same up at the same time: no edit of anyone's, no message, no to and fro.
        look(a, "b", "one"); look(b, "b", "two")
        settled(a, b)
        assertTrue(a.gh.status.value.kept.isEmpty() && b.gh.status.value.kept.isEmpty())
        assertEquals(Extras.KINDS.size, looked(a).getValue("b").size); assertEquals(Extras.KINDS.size, looked(b).getValue("b").size)
        // A new phone has it all at once, without asking any service.
        val c = Device("new"); c.gh.syncBoth(); c.gh.syncBoth()
        assertTrue(ExtrasStore(c.db).due(Extras.KINDS).isEmpty())
        // Deleted with its trip.
        a.trips.delete(a.id("a")); a.gh.syncBoth(); b.gh.syncBoth(); b.gh.confirmDeletes()
        assertEquals(setOf("b"), looked(b).keys)
    }

    /** What another phone looked up did not fit the trip while it was joined with another; put back, it does. */
    @Test fun joinedAndPutBack_whatWasPassedOverIsTakenAfterAll() = runBlocking {
        val (a, b) = pair()
        look(a, "a"); a.gh.syncBoth()
        val undo = b.trips.merge(b.id("a"), b.id("b"))!!
        b.gh.syncBoth()
        real += 60_000; b.trips.undo(undo)
        settled(a, b)
        assertEquals(looked(a).getValue("a"), looked(b).getValue("a")); assertEquals(Extras.KINDS.size, looked(b).getValue("a").size)
    }

    /** Put on the roads, and cut before that was ever sent: nobody has that line, and nobody may wait for it. */
    @Test fun aRoadLineNeverSent_isNotWaitedFor() = runBlocking {
        val (a, b) = pair()
        val whole = b.trips.segments(b.id("a"))
        b.trips.replaceSegments(b.id("a"), whole.map { s -> Segment(s.start, s.end, s.data.copy(roads = com.canis.hejje.domain.RoadFit(4, .9f, s.data.route))) })
        b.sync.notice()
        real += 60_000; b.trips.byUuid("a")!!.let { b.trips.trim(it.id, it.startTime + 15_000, it.endTime - 15_000) }
        settled(a, b)
        // The whole drive again, from the other phone.
        real += 60_000; val t = a.trips.byUuid("a")!!
        a.trips.applyFromBackup("a", whole, "", null, null, emptyList(), t.vehicleId, true, real, a.trips.raw(t.id))
        settled(a, b)
        assertEquals(whole.first().start, b.trips.byUuid("a")!!.startTime); assertTrue(b.trips.byUuid("a")!!.passenger)
    }

    /** One phone puts a half on the roads while the other has the whole drive back, and on them: the half's line is no use to it. */
    @Test fun aRoadLineForTheDriveAsItWas_doesNotHideTheOneThatFits() = runBlocking {
        val (a, b) = pair()
        suspend fun roads(d: Device) = d.trips.replaceSegments(d.id("a"), d.trips.segments(d.id("a")).map { s -> Segment(s.start, s.end, s.data.copy(roads = com.canis.hejje.domain.RoadFit(4, .9f, s.data.route))) })
        val t = b.trips.byUuid("a")!!
        val undo = b.trips.trim(t.id, t.startTime + 15_000, t.endTime - 15_000)!!
        settled(a, b)
        real += 60_000; b.trips.undo(undo); b.sync.notice()
        real += 60_000; roads(b); b.sync.notice()
        // Told last, and of the drive as it was cut.
        real += 60_000; repeat(3) { a.note("a", "n$it"); a.sync.notice() }; roads(a); a.gh.syncBoth()
        b.gh.syncBoth(); settled(a, b)
        assertTrue("put on the roads on both", listOf(a, b).all { d -> d.trips.segments(d.id("a")).all { it.data.roads != null } })
        assertEquals(t.startTime, a.trips.byUuid("a")!!.startTime)
    }

    /** The whole drive comes on the roads from another phone while it is cut here; put back, the line fits after all. */
    @Test fun aRoadLinePassedOverWhileCut_isTakenOnceItFits() = runBlocking {
        val (a, b) = pair()
        val undo = b.trips.byUuid("a")!!.let { b.trips.trim(it.id, it.startTime + 15_000, it.endTime - 15_000) }!!
        b.sync.notice()
        a.trips.replaceSegments(a.id("a"), a.trips.segments(a.id("a")).map { s -> Segment(s.start, s.end, s.data.copy(roads = com.canis.hejje.domain.RoadFit(4, .9f, s.data.route))) })
        a.gh.syncBoth(); b.gh.syncBoth()
        real += 60_000; b.trips.undo(undo)
        settled(a, b)
        assertTrue(listOf(a, b).all { d -> d.trips.segments(d.id("a")).all { it.data.roads != null } })
    }

    /** Mobile data is enough for older trips' details, and for a first backup too, unless the person chose Wi-Fi only. */
    @Test fun mobileDataIsEnough_unlessWifiOnlyWasChosen() = runBlocking {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
        val wm = androidx.work.WorkManager.getInstance(app)
        fun asks(name: String) = wm.getWorkInfosForUniqueWork(name).get().single { !it.state.isFinished }.constraints.requiredNetworkType
        com.canis.hejje.work.ExtrasWorker.enqueue(app)
        for (n in listOf("extras-new", "extras-old")) assertEquals(n, androidx.work.NetworkType.CONNECTED, asks(n))
        val a = Device("a")
        a.gh.save("me/backup", wifiOnly = false, token = null); a.gh.scheduleNext()
        assertEquals("first backup", androidx.work.NetworkType.CONNECTED, asks(GithubBackup.NEXT))
        a.gh.save("me/backup", wifiOnly = true, token = null); wm.cancelUniqueWork(GithubBackup.NEXT).result.get(); a.gh.scheduleNext()
        assertEquals("only on Wi-Fi", androidx.work.NetworkType.UNMETERED, asks(GithubBackup.NEXT))
    }

    /** Both cut the drive the same way, one put it on the roads, and the other also changed its vehicle: the line is not forgotten. */
    @Test fun aRoadLine_isToldAgain_alsoWhenTheVehicleChanged() = runBlocking {
        val (a, b) = pair()
        for (d in listOf(a, b)) d.trips.byUuid("a")!!.let { d.trips.trim(it.id, it.startTime + 15_000, it.endTime - 15_000) }
        b.trips.replaceSegments(b.id("a"), b.trips.segments(b.id("a")).map { s -> Segment(s.start, s.end, s.data.copy(roads = com.canis.hejje.domain.RoadFit(4, .9f, s.data.route))) })
        b.sync.notice()
        real += 60_000; a.trips.setVehicle(a.id("a"), 1, true); a.gh.syncBoth()
        settled(a, b)
        assertTrue(listOf(a, b).all { d -> d.trips.segments(d.id("a")).all { it.data.roads != null } && d.trips.byUuid("a")!!.passenger })
    }

    /** Both looked it up, and one result stands for both. The phone with the other one moves to a new repository: it tells its own there. */
    @Test fun whatBothLookedUp_reachesANewRepository_fromEitherPhone() = runBlocking {
        for (mover in 0..1) {
            close(); devices.clear(); hub.clear(); fresh.clear()
            val (a, b) = pair()
            a.gh.syncBoth(); look(a, "b", "one"); look(b, "b", "two")
            settled(a, b)
            val x = listOf(a, b)[mover]
            x.gh.save("me/fresh", wifiOnly = true, token = null); x.gh.syncBoth(); x.gh.syncBoth()
            val c = Device("new"); c.gh.save("me/fresh", wifiOnly = true, token = "t"); c.gh.syncBoth(); c.gh.syncBoth()
            // The source may be either phone's where both found the very same.
            assertEquals("phone $mover", looked(x).getValue("b").map { it.kind to it.body }, looked(c)["b"]?.map { it.kind to it.body })
        }
    }

    /** Joined, moved to a new repository, and only then taken apart again: the one that was gone meanwhile gets there too. */
    @Test fun aTripBroughtBack_afterMovingToANewRepository_isSentThere() = runBlocking {
        val (a, _) = pair()
        val undo = a.trips.merge(a.id("a"), a.id("b"))!!
        a.gh.syncBoth()
        a.gh.save("me/fresh", wifiOnly = true, token = null); a.gh.syncBoth()
        real += 60_000; a.trips.undo(undo); a.gh.syncBoth(); a.gh.syncBoth()
        val c = Device("new"); c.gh.save("me/fresh", wifiOnly = true, token = "t"); c.gh.syncBoth(); c.gh.syncBoth()
        assertEquals(a.all(), c.all()); assertTrue(c.has("a") && c.has("b"))
    }

    /** Two phones in one car; one then joins its recording with another drive. That one is not left out with it on the other phone. */
    @Test fun aDriveJoinedToOneRecordedTwice_isNotHidden() = runBlocking {
        val a = Device("one"); val b = Device("two")
        a.drive("mine", 900, raw = true); b.drive("theirs", 900, raw = true); b.drive("more", 600, raw = true)
        b.trips.merge(b.id("theirs"), b.id("more"))
        a.gh.syncBoth(); b.gh.syncBoth(); a.gh.syncBoth()
        val more = b.trips.all().first { it.segmentCount > 1 }.uuid
        assertTrue("both parts are to be seen", a.has(more)); assertEquals(b.all()[more], a.all()[more])
    }

    /** Deleted while its line on the roads came from the other phone, and brought back by Undo. */
    @Test fun aRoadLineThatCameWhileItWasDeleted_isTakenAfterUndo() = runBlocking {
        val (a, b) = pair()
        val undo = b.trips.merge(b.id("b"), b.id("a"))!!
        val gone = if (b.has("a")) "b" else "a"
        a.trips.replaceSegments(a.id(gone), a.trips.segments(a.id(gone)).map { s -> Segment(s.start, s.end, s.data.copy(roads = com.canis.hejje.domain.RoadFit(4, .9f, s.data.route))) })
        a.gh.syncBoth(); b.gh.syncBoth()
        real += 60_000; b.trips.undo(undo)
        settled(a, b)
        assertTrue(listOf(a, b).all { d -> d.trips.segments(d.id(gone)).all { it.data.roads != null } })
    }

    @Test fun lookedUpDetails_cutOffAnywhere_arriveWhole() = runBlocking {
        val (a, b) = pair()
        look(a, "a"); look(a, "b")
        for (d in listOf(a, b)) { var n = 1; while (true) { hub.dropAfter = n++; val done = runCatching { d.gh.syncBoth() }.isSuccess; hub.dropAfter = -1; d.restart(); if (done) break; check(n < 100) } }
        settled(a, b)
        assertEquals(looked(a), looked(b)); assertEquals(5, looked(b).getValue("b").size)
    }

    /** 1.51.1 knows the format but not these details: it keeps what it does not know, and goes on. */
    @Test fun aPhoneThatKnowsNothingOfThem_goesOn_andPassesNothingWrongOn() = runBlocking {
        val (a, b) = pair()
        look(a, "a"); a.gh.syncBoth()
        val full = PhoneReplica(b.db, b.trips, app.container.settings, "old", "1.51.1")
        val old = object : com.canis.hejje.sync.Replica by full { override val kinds = full.kinds - Engine.EXTRA }
        val api = GithubApi(OkHttpClient.Builder().addInterceptor(hub).build(), "t", "https://api.github.test")
        b.note("a", "from the older one")
        suspend fun older() = Engine(b.sync.store, old, com.canis.hejje.sync.GithubRemote(api, "me/backup") {}, File(b.context.noBackupFilesDir, "old").apply { mkdirs() }, "old", limits = b.limits, now = { real }, goOn = { true }, space = { Long.MAX_VALUE }).run(send = true, take = true)
        older(); older()
        assertTrue(looked(b).getValue("a").isEmpty()); a.gh.syncBoth()
        assertEquals("from the older one", a.note("a")); assertEquals(5, looked(a).getValue("a").size)
        // Then it is updated: what was passed over comes in.
        b.gh.syncBoth(); settled(a, b)
        assertEquals(looked(a), looked(b))
    }

    @Test fun movedToANewRepository_everythingGoesThere_andTheOldOneStaysAsItWas() = runBlocking {
        val (a, b) = pair()
        look(a, "a"); a.trips.setTag(a.id("a"), "Work", true); a.db.zones().upsert(ZoneEntity(0, "Home", 1.9, 2.6, 200.0))
        settled(a, b)
        a.trips.delete(a.id("b")); a.gh.syncBoth(); b.gh.syncBoth(); b.gh.confirmDeletes()
        settled(a, b)
        val before = a.all(); val old = hub.files()
        a.gh.save("me/fresh", wifiOnly = true, token = null)
        assertEquals("nothing is said to be safe there yet", 0L, a.sync.state.value.verified)
        // The connection drops again and again on the way.
        var n = 1
        while (true) { fresh.dropAfter = n; n += 2; val done = runCatching { a.gh.syncBoth() }.isSuccess; fresh.dropAfter = -1; a.restart(); if (done && a.sync.store.unsent == 0) break; check(n < 200) }
        a.gh.syncBoth(); assertTrue(a.sync.state.value.verified > 0)
        assertEquals("the old one is not touched", old, hub.files()); assertEquals(before, a.all())
        // The second phone moves too, with something of its own.
        b.drive("late", 30, raw = true)
        b.gh.save("me/fresh", wifiOnly = true, token = null); b.gh.syncBoth(); a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals(a.all(), b.all()); assertTrue(a.has("late")); assertFalse("deleted stays deleted", a.has("b")); assertEquals(old, hub.files())
        // All of it is there: a new phone that only knows the new one.
        val c = Device("new"); c.gh.save("me/fresh", wifiOnly = true, token = "t"); c.gh.syncBoth(); c.gh.syncBoth()
        assertEquals(a.all(), c.all()); assertEquals(5, looked(c).getValue("a").size)
        // And back, by mistake.
        a.gh.save("me/backup", wifiOnly = true, token = null); a.gh.syncBoth()
        assertTrue(a.has("late") && a.has("a")); assertFalse(a.has("b"))
    }

    /** Another repository is chosen while the last trips are still on their way to the one before. */
    @Test fun anotherRepository_chosenWhileItSyncs_getsEverythingToo_andNothingIsSaidOfItBefore() = runBlocking {
        val a = Device("a"); a.drive("one", 100, raw = true); a.gh.save("me/backup", wifiOnly = true, token = "t"); a.gh.syncBoth()
        a.drive("two", 50, raw = true)
        val gh = a.gh
        hub.beforeMove = { runBlocking { gh.save("me/fresh", wifiOnly = true, token = null) } }
        runCatching { gh.syncBoth() }
        assertEquals("me/fresh", gh.config.value.repo)
        assertEquals("what the other one has is not said of this one", 0L, a.sync.state.value.verified)
        a.restart(); a.gh.syncBoth(); a.gh.syncBoth()
        val c = Device("new"); c.gh.save("me/fresh", wifiOnly = true, token = "t"); c.gh.syncBoth(); c.gh.syncBoth()
        assertEquals(a.all(), c.all()); assertTrue(c.has("one") && c.has("two"))
    }

    /** Three phones with wrong clocks, edits, deletions, and no network now and then, in any order. */
    @Test fun anyOrder_endsTheSameEverywhere() {
        val only = System.getProperty("hejje.seed")?.toInt()
        for (seed in only?.let { listOf(it) } ?: (1..SEEDS)) try { runBlocking { anyOrder(seed) } } catch (e: Throwable) { throw AssertionError("seed $seed", e) }
    }

    private suspend fun anyOrder(seed: Int) {
        val r = Random(seed)
        close(); devices.clear()
        hub.clear()
        val d = listOf(Device("p1", 0), Device("p2", -50_000_000_000), Device("p3", 7_000_000_000))
        var n = 0
        val made = HashSet<String>()
        val recorded = HashSet<String>()
        val deleted = HashSet<String>()
        repeat(40) {
            val x = d[r.nextInt(3)]
            real += r.nextLong(1, 100_000)
            val trip = x.trips.all().randomOrNull(r)
            when (r.nextInt(12)) {
                0, 1 -> { val id = "s$seed-${n++}"; x.drive(id, 20L * n, raw = r.nextBoolean(), heading = n * 37.0, seed = n); made += id; recorded += x.trips.raw(x.id(id)).map(Content::raw) }
                2, 3 -> trip?.let { x.trips.setNote(it.id, "note ${r.nextInt(100)}") }
                4 -> trip?.let { x.trips.setTag(it.id, listOf("Work", "Errand", "Trek").random(r), r.nextBoolean()) }
                5 -> trip?.let { x.trips.setVehicle(it.id, r.nextLong(0, 2), r.nextBoolean()) }
                6 -> if (r.nextInt(3) == 0) trip?.let { x.trips.delete(it.id); deleted += it.uuid }
                7 -> x.db.zones().all().randomOrNull(r)?.let { x.db.zones().upsert(it.copy(name = "place ${r.nextInt(100)}")) } ?: x.db.zones().upsert(ZoneEntity(0, "new", 1.0 + r.nextInt(5), 2.0, 100.0))
                8 -> when (r.nextInt(4)) { 0 -> x.restart(); 1 -> x.sync.notice(); else -> moment(x, r) }
                else -> { if (r.nextInt(3) == 0) hub.dropAfter = r.nextInt(1, 25); val e = runCatching { if (r.nextInt(4) == 0) x.gh.sync() else x.gh.syncBoth() }.exceptionOrNull(); hub.dropAfter = -1; if (e != null && e !is IOException) throw e }
            }
        }
        // Everyone is asked what to do with what was deleted, and online again.
        repeat(4) { d.forEach { x -> x.gh.syncBoth(); if (x.gh.pending.value.out > 0) { x.gh.deleteThere(); x.gh.syncBoth() }; if (r.nextBoolean()) x.gh.confirmDeletes() else x.gh.keepDeleted() } }
        repeat(2) { d.forEach { it.gh.syncBoth(); it.gh.confirmDeletes() } }
        settled(*d.toTypedArray())
        // Every trip is there or was deleted, and nothing recorded is gone from the repository.
        val s = d[0].sync.store
        for (id in made) if (!d[0].has(id)) {
            assertTrue("$id is gone and nobody deleted it", id in deleted)
            // Deleted before it was ever noted, no one else heard of it.
            assertTrue(s.field(Engine.TRIP, id, "deleted").let { it?.value == "1" || it == null && s.fields(Engine.TRIP, id).isEmpty() })
        }
        val there = d.flatMap { x -> x.sync.store.db.list("SELECT id FROM blobs") { it.text(0)!! } }.toSet()
        for (id in d.flatMap { x -> x.trips.all().flatMap { x.trips.raw(it.id) } }.map(Content::raw)) { assertTrue(id in there); assertTrue(id in recorded) }
    }

    @Test fun moments_travel_joinPartByPart_andAreAskedAboutBeforeTheyGo() = runBlocking {
        val a = Device("a", 0); val b = Device("b", 0)
        val m = MomentEntity(0, "one", "", "", "", null, null, 5_000, 12.5f, null, 6_000, 6_000)
        a.db.moments().upsert(m)
        a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals("nothing made up for what is not known", m, b.db.moments().all().single().copy(id = 0))
        // Its kind said on one, its note on the other.
        real += 1000; a.db.moments().upsert(a.db.moments().byUuid("one")!!.copy(kind = "Temple"))
        real += 1000; b.db.moments().upsert(b.db.moments().byUuid("one")!!.copy(note = "early"))
        a.gh.syncBoth(); b.gh.syncBoth(); a.gh.syncBoth()
        for (x in listOf(a, b)) x.db.moments().all().single().let { assertEquals("Temple" to "early", it.kind to it.note) }
        a.db.moments().delete("one")
        a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals("asked first", 1, b.db.moments().all().size); assertEquals(mapOf("one" to "Temple"), b.gh.pending.value.moments)
        b.gh.confirmDeletes(); assertTrue(b.db.moments().all().isEmpty())
        a.gh.syncBoth(); assertTrue(a.db.moments().all().isEmpty())
    }

    /**
     * As above, and all else a person or the app does: trips cut, split, joined and undone, put on the roads, details
     * looked up, queries pinned, two phones at the same moment, edits while it syncs, and a move to a new repository.
     */
    @Test fun anyOrder_withEverythingAtOnce_endsTheSameEverywhere() {
        val only = System.getProperty("hejje.seed")?.toInt()
        val bad = ArrayList<String>()
        val from = System.getProperty("hejje.from")?.toInt() ?: 1
        for (seed in only?.let { listOf(it) } ?: (from until from + SEEDS)) try { runBlocking { everything(seed) } } catch (e: Throwable) { if (only != null) throw e; bad += "seed $seed: ${e.javaClass.simpleName} ${e.message?.take(300)} ${e.stackTrace.firstOrNull { "PhoneSyncTest" in it.className }}" }
        assertEquals("${bad.size} of $SEEDS:\n" + bad.take(12).joinToString("\n"), 0, bad.size)
    }

    @Test fun routes_travel_joinPartByPart_andNoneIsLost() = runBlocking {
        val a = Device("a", 0); val b = Device("b", 0)
        val loop = RouteEntity(0, "one", "", "CAR", 12.9, 77.5, 12.9, 77.5, 13.4, 77.7, true, false, 6_000, 6_000)
        val way = RouteEntity(0, "two", "Work", "MOTORBIKE", 12.9, 77.5, 13.0, 77.6, null, null, true, false, 7_000, 7_000)
        a.db.routes().upsert(loop); a.db.routes().upsert(way)
        a.gh.syncBoth(); b.gh.syncBoth()
        assertEquals("nothing made up for what is not known", listOf(loop, way), b.db.routes().all().map { it.copy(id = 0) })
        // Named on one, hidden on the other.
        real += 1000; a.db.routes().upsert(a.db.routes().all()[0].copy(name = "Nandi", editedAt = 8_000))
        real += 1000; b.db.routes().upsert(b.db.routes().all()[0].copy(hidden = true, editedAt = 9_000))
        a.gh.syncBoth(); b.gh.syncBoth(); a.gh.syncBoth()
        for (x in listOf(a, b)) x.db.routes().all()[0].let { assertEquals("Nandi" to true, it.name to it.hidden) }
        assertEquals(a.all(), b.all())
    }

    /** Marks a route, or says something else about one. */
    private suspend fun route(x: Device, r: Random) {
        val m = x.db.routes().all().randomOrNull(r)
        when {
            m == null || r.nextInt(3) == 0 -> x.db.routes().upsert(RouteEntity(0, "r-${r.nextLong()}", "", "CAR", 12.5, 77.5, 13.0, 77.0, if (r.nextBoolean()) 13.2 else null, null, true, false, 6_000, 6_000))
            r.nextBoolean() -> x.db.routes().upsert(m.copy(name = "n ${r.nextInt(50)}"))
            r.nextBoolean() -> x.db.routes().upsert(m.copy(hidden = !m.hidden))
            else -> x.db.routes().upsert(m.copy(marked = !m.marked))
        }
    }

    /** Marks, says more about, or removes a moment. */
    private suspend fun moment(x: Device, r: Random) {
        val m = x.db.moments().all().randomOrNull(r)
        when {
            m == null || r.nextInt(3) == 0 -> x.db.moments().upsert(MomentEntity(0, "m-${r.nextLong()}", "", "", "", if (r.nextBoolean()) 12.5 else null, 77.5, 5_000, null, 1800f, 6_000, 6_000))
            r.nextInt(5) == 0 -> x.db.moments().delete(m.uuid)
            r.nextBoolean() -> x.db.moments().upsert(m.copy(kind = listOf("food", "Temple", "view").random(r)))
            else -> x.db.moments().upsert(m.copy(note = "n ${r.nextInt(50)}"))
        }
    }

    private suspend fun everything(seed: Int) {
        val r = Random(seed); val say = System.getProperty("hejje.seed") != null
        close(); devices.clear(); hub.clear(); fresh.clear()
        val d = listOf(Device("p1", 0), Device("p2", -50_000_000_000), Device("p3", 7_000_000_000))
        var n = 0
        val all = HashMap<Long, String>()       // every moment recorded, and the drive it came from
        val away = HashSet<Long>()              // those of trips a person deleted
        val undo = HashMap<Device, Undo?>()
        val moves = r.nextBoolean()
        fun log(t: String) { if (say) println(t) }
        suspend fun edit(x: Device, sync: Boolean = true) {
            real += r.nextLong(1, 100_000)
            val trip = x.trips.all().randomOrNull(r)
            suspend fun <T> did(what: String, work: suspend () -> T): T { log("${x.name} $what ${trip?.uuid}"); return work() }
            when (r.nextInt(if (sync) 22 else 14)) {
                0, 1, 2 -> { val id = "s$seed-${n++}"; x.drive(id, 40L * n, raw = true, heading = n * 37.0, seed = n); log("${x.name} drives $id"); x.trips.raw(x.id(id)).forEach { p -> p.t.forEach { all[it] = id } } }
                3 -> trip?.let { did("note") { x.trips.setNote(it.id, "note ${r.nextInt(100)}") } }
                4 -> trip?.let { did("tag") { x.trips.setTag(it.id, listOf("Work", "Errand", "Trek").random(r), r.nextBoolean()) } }
                5 -> trip?.let { did("vehicle") { x.trips.setVehicle(it.id, r.nextLong(0, 2), r.nextBoolean()) } }
                6 -> if (r.nextInt(3) == 0) trip?.let { did("delete") { x.trips.raw(it.id).forEach { p -> away += p.t.toList() }; undo[x] = null; x.trips.delete(it.id) } }
                7 -> trip?.let { did("trim") { undo[x] = x.trips.trim(it.id, it.startTime + 15_000, it.endTime - 15_000) } }
                8 -> trip?.let { did("split") { undo[x] = x.trips.split(it.id, (it.startTime + it.endTime) / 2) } }
                9 -> { val o = x.trips.all().filter { it.uuid != trip?.uuid }.randomOrNull(r); if (trip != null && o != null) did("join with ${o.uuid}") { undo[x] = x.trips.merge(trip.id, o.id) } }
                10 -> undo.remove(x)?.let { did("undo") { x.trips.undo(it) } }
                11 -> trip?.let { did("roads") { x.trips.replaceSegments(it.id, x.trips.segments(it.id).map { s -> Segment(s.start, s.end, s.data.copy(roads = com.canis.hejje.domain.RoadFit(4, .9f, s.data.route))) }) } }
                12 -> trip?.let { did("looks up") { look(x, it.uuid, "m$n") } }
                13 -> if (r.nextBoolean()) x.backup.putViews(listOf(BackupView("v${r.nextInt(2)}", "sql", "Q", "SELECT ${r.nextInt(9)}", 5, 5))) else x.db.zones().all().randomOrNull(r)?.let { x.db.zones().upsert(it.copy(name = "place ${r.nextInt(100)}")) } ?: x.db.zones().upsert(ZoneEntity(0, "new", 1.0 + r.nextInt(5), 2.0, 100.0))
                14 -> when (r.nextInt(5)) { 0 -> x.restart(); 1 -> x.sync.notice(); 2 -> route(x, r); else -> moment(x, r) }
                else -> {
                    val at = if (x.gh.config.value.repo == "me/fresh") fresh else hub
                    val other = d.filter { it !== x }.random(r)
                    when (r.nextInt(4)) {
                        0 -> at.dropAfter = r.nextInt(1, 25)
                        1 -> at.beforeMove = { runBlocking { log("  ${other.name} at the same moment"); runCatching { other.gh.syncBoth() }.exceptionOrNull()?.let { if (it !is IOException) throw it } } }
                        2 -> at.beforeMove = { runBlocking { log("  edited meanwhile"); edit(x, false) } }
                    }
                    log("${x.name} syncs")
                    val e = runCatching { if (r.nextInt(4) == 0) x.gh.sync() else x.gh.syncBoth() }.exceptionOrNull()
                    at.dropAfter = -1; at.beforeMove = null
                    if (e != null && e !is IOException) throw e
                }
            }
        }
        repeat(60) { step ->
            edit(d[r.nextInt(3)])
            if (moves && step > 30 && r.nextInt(8) == 0) d.random(r).let { log("${it.name} moves"); it.gh.save("me/fresh", wifiOnly = true, token = null) }
        }
        if (moves) d.forEach { it.gh.save("me/fresh", wifiOnly = true, token = null) }
        repeat(4) { d.forEach { x -> x.gh.syncBoth(); if (x.gh.pending.value.out > 0) { x.gh.deleteThere(); x.gh.syncBoth() }; x.gh.confirmDeletes() } }
        repeat(2) { d.forEach { it.gh.syncBoth(); it.gh.confirmDeletes() } }
        val at = if (moves) fresh else hub
        repeat(2) { d.forEach { it.gh.syncBoth() } }
        val head = at.head
        d.forEach { it.gh.syncBoth() }
        assertEquals("nothing goes back and forth", head, at.head)
        // One drive found twice is shown once, and each phone may show another one of the two: `SameDrive`.
        val twins = d.flatMap { y -> y.sync.store.db.list("SELECT id, other FROM aside") { listOf(it.text(0)!!, it.text(1)!!) } }.flatten().toSet()
        for (x in d) {
            assertEquals(x.name, 0, x.sync.store.unsent)
            val u = d[0].all(); val v = x.all(); val not = (u.keys + v.keys).filter { u[it] != v[it] && it !in twins }
            fun why(id: String) = "$id: ${u[id]} / ${v[id]}\n" + d.flatMap { y -> y.sync.store.fields(Engine.TRIP, id).filterKeys { it in setOf("drive", "fit", "vehicle", "raw", "deleted") }.map { (k, f) -> "${y.name} $k ${f.value} at ${f.clock} seen ${f.seen} applied ${f.applied} prev ${f.prev}" } }.joinToString("\n")
            assertTrue("${d[0].name} and ${x.name} differ in " + not.joinToString("\n") { why(it) }, not.isEmpty())
        }
        // What was recorded is in a trip that is there, unless a person deleted it.
        val there = d.map { x -> x.trips.all().flatMap { x.trips.raw(it.id) }.flatMap { it.t.toList() }.toSet() }.reduce { a, b -> a intersect b }
        val lost = all.filterKeys { it !in there && it !in away }.values.toSet()
        assertTrue("recorded, deleted by nobody, and in no trip: $lost", lost.isEmpty())
        // What one phone knows of a trip as it is now, all know.
        val due = d.map { x -> ExtrasStore(x.db).due(Extras.KINDS, now = real).map { x.trips.trip(it.tripId)!!.uuid to it.kind }.filter { it.first !in twins }.toSet() }
        val some = due.flatten().toSet() - due.reduce { a, b -> a intersect b }
        suspend fun has(x: Device, u: String, k: String): String {
            val t = x.trips.byUuid(u); val row = t?.let { x.db.extras().one(it.id, k) }; val f = x.sync.store.field(Engine.EXTRA, "$u/$k", "v")
            return "  ${x.name} has ${row?.state} ${row?.fromTime?.minus(t.startTime)} ${row?.toTime?.minus(t.endTime)}; knows ${f?.value} at ${f?.clock} seen ${f?.seen} applied ${f?.applied}"
        }
        val text = ArrayList<String>()
        for ((u, k) in some.take(2)) { text += "$u/$k"; for (x in d) text += has(x, u, k) }
        assertTrue("known on one phone only:\n" + text.joinToString("\n"), some.isEmpty())
    }

    private companion object {
        const val T0 = 1_790_000_000_000L
        val SEEDS = System.getProperty("hejje.seeds")?.toInt() ?: 12
        val TripPart = "NOTE" to false
    }
}
