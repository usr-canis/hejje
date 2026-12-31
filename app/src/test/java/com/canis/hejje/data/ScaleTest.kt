package com.canis.hejje.data

import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.domain.StatsCalculator
import com.canis.hejje.domain.Synthetic
import com.canis.hejje.obd.ObdStats
import com.canis.hejje.sync.Limits
import com.canis.hejje.sync.Pack
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The phone's code with a lot of trips. Small in every run; `-Dhejje.scale=670` or `4400` for the figures in
 * `docs/architecture/sync.md`. The times are the computer's, not a phone's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScaleTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private inline fun <T> timed(what: String, work: () -> T): T { val t = System.nanoTime(); return work().also { println("SCALE %-34s %8.1f ms".format(what, (System.nanoTime() - t) / 1e6)) } }
    private fun heap(): Long { System.gc(); return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } / 1_048_576 }

    @Test fun manyTrips(): Unit = runBlocking {
        val count = System.getProperty("hejje.scale")?.toInt() ?: 40
        val dir = File(app.filesDir, "scale").apply { deleteRecursively(); mkdirs() }
        val context = object : ContextWrapper(app) {
            override fun getSharedPreferences(n: String, mode: Int) = app.getSharedPreferences("scale-$n", mode)
            override fun getFilesDir() = dir
            override fun getNoBackupFilesDir() = File(dir, "apart").apply { mkdirs() }
            override fun getExternalFilesDir(type: String?): File? = File(dir, "out").apply { mkdirs() }
        }
        val hub = FakeGithub(disk = File(dir, "hub")).apply { longList = true; archives = true }
        fun phone(name: String) = HejjeDb.create(context, name = "$name.db")
        val db = phone("scale-a")
        val trips = TripRepository(db)
        val s = Synthetic(seed = 2)
        val http = OkHttpClient.Builder().addInterceptor(hub).build()
        try {
            println("SCALE trips $count")
            timed("made and saved") { for (n in 0 until count) s.drive(n, n % 3).let { d -> if (d.segments.isNotEmpty()) trips.insertTrip("$n", d.segments, d.note, d.from, d.to, d.tags, d.vehicle, d.passenger, raw = d.raw) } }
            db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            // -Dhejje.keep=file: the made-up database, to look at in an emulator.
            System.getProperty("hejje.keep")?.let { app.getDatabasePath("scale-a.db").copyTo(File(it), overwrite = true) }
            println("SCALE database ${app.getDatabasePath("scale-a.db").length() / 1024} KB")
            repeat(2) { timed("list of all trips") { assertTrue(trips.trips.first().size > count * 0.9) } }
            val long = db.openHelper.readableDatabase.query("SELECT id FROM trips ORDER BY endTime - startTime DESC LIMIT 1").use { it.moveToFirst(); it.getLong(0) }
            for ((what, id) in listOf("opening the newest trip" to trips.all().first().id, "opening the longest trip" to long)) repeat(2) { timed(what) { val g = trips.segments(id); StatsCalculator.compute(g); ObdStats.compute(g) } }
            val sync = PhoneSync(context, db, trips, app.container.settings, BackupManager(context, db, trips, app.container.settings), "scale", Limits(spare = 0)) { Long.MAX_VALUE }
            val api = GithubApi(http, "t", "https://api.github.test")
            suspend fun all(x: PhoneSync, send: Boolean, take: Boolean) {
                var last = Int.MAX_VALUE
                while (true) {
                    val r = x.run(api, "me/backup", send, take, true, { emptyMap() }, {})
                    val left = (if (send) r.left else 0) + if (take) r.leftToTake else 0
                    if (left == 0) break
                    check(left < last) { "$left left, and no fewer than before" }
                    last = left
                }
            }
            for (q in listOf(
                "the list" to "SELECT * FROM trips ORDER BY startTime DESC", "one drive" to "SELECT * FROM segments WHERE tripId = 1", "what was recorded" to "SELECT * FROM trip_raw WHERE tripId = 1 ORDER BY startTime",
                "marks" to "SELECT t.id, (SELECT group_concat(s.id) FROM segments s WHERE s.tripId = t.id), (SELECT group_concat(r.id) FROM trip_raw r WHERE r.tripId = t.id) FROM trips t",
                "at that time" to "SELECT * FROM trips WHERE startTime < 5 AND endTime > 1",
            )) db.openHelper.readableDatabase.query("EXPLAIN QUERY PLAN " + q.second).use { c -> while (c.moveToNext()) println("SCALE plan, ${q.first}: ${c.getString(3)}") }
            var top = 0L
            val watch = Thread { try { while (true) { top = maxOf(top, Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } / 1_048_576); Thread.sleep(20) } } catch (_: InterruptedException) {} }.apply { isDaemon = true }
            println("SCALE heap before ${heap()} MB"); watch.start()
            timed("first look at every trip") { sync.notice() }
            timed("first backup") { all(sync, send = true, take = false) }
            val sent = hub.files().filterKeys { it.startsWith(Pack.ROOT) }
            println("SCALE backup ${sent.values.sumOf { hub.blobs.getValue(it).size.toLong() } / 1024} KB in ${sent.size} files, ${hub.messages().size} commits, largest ${sent.values.maxOf { hub.blobs.getValue(it).size } / 1024} KB")
            hub.calls = 0
            timed("looking for changes: none") { sync.notice() }
            trips.setNote(trips.all().first().id, "one change")
            val had = hub.blobs.size
            timed("backup of one changed note") { all(sync, send = true, take = true) }
            println("SCALE   ${hub.calls} calls, ${hub.blobs.size - had} new files"); assertTrue(hub.blobs.size - had <= 2)
            val b = phone("scale-b"); val bt = TripRepository(b)
            val to = object : ContextWrapper(context) { override fun getNoBackupFilesDir() = File(dir, "b").apply { mkdirs() } }
            val sb = PhoneSync(to, b, bt, app.container.settings, BackupManager(to, b, bt, app.container.settings), "scale b", Limits(spare = 0)) { Long.MAX_VALUE }
            timed("everything onto an empty phone") { all(sb, send = false, take = true) }
            watch.interrupt()
            println("SCALE heap highest $top MB, after ${heap()} MB")
            val here = db.openHelper.readableDatabase.query("SELECT count(*), sum(distanceM) FROM trips").use { it.moveToFirst(); it.getLong(0) to it.getDouble(1) }
            val there = b.openHelper.readableDatabase.query("SELECT count(*), sum(distanceM) FROM trips").use { it.moveToFirst(); it.getLong(0) to it.getDouble(1) }
            println("SCALE trips here ${here.first}, there ${there.first}, twins ${PhoneReplica.twins(sb.store)}")
            assertEquals(here.first, there.first + PhoneReplica.twins(sb.store))
            sync.store.db.close(); sb.store.db.close(); b.close()

            // Restored on a new phone, which opens it at the next start.
            val c = phone("scale-c"); val ct = TripRepository(c); c.openHelper.writableDatabase
            val onC = object : ContextWrapper(context) { override fun getNoBackupFilesDir() = File(dir, "c").apply { mkdirs() } }
            val sc = PhoneSync(onC, c, ct, app.container.settings, BackupManager(onC, c, ct, app.container.settings), "scale c", Limits(spare = 0)) { Long.MAX_VALUE }
            timed("restore") { assertEquals(here.first.toInt(), sc.restore(api, "me/backup")) }
            sc.store.db.close(); c.close()
            fun sums(x: HejjeDb) = x.openHelper.readableDatabase.query("SELECT count(*), sum(distanceM), (SELECT count(*) FROM segments), (SELECT count(*) FROM trip_raw) FROM trips").use { it.moveToFirst(); List(4) { i -> it.getDouble(i) } }
            phone("scale-c").let { x -> assertEquals(sums(db).map { "%.3f".format(it) }, sums(x).map { "%.3f".format(it) }); x.close() }

            // Upgraded from the version before.
            val want = sums(db); db.close()
            val file = app.getDatabasePath("scale-a.db")
            android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("DROP TABLE saved_views"); it.execSQL("ALTER TABLE trips DROP COLUMN hardSeen"); it.version = 11 }
            val up = phone("scale-a")
            timed("copy, check, upgrade, compare") { up.openHelper.writableDatabase }
            assertEquals(want, sums(up)); up.close()
            assertEquals(11, com.canis.hejje.data.db.SafeDb.version(File(file.path + com.canis.hejje.data.db.SafeDb.COPY)))
        } finally { db.close(); dir.deleteRecursively(); app.getDatabasePath("x").parentFile!!.listFiles()!!.filter { it.name.startsWith("scale-") }.forEach { it.delete() } }
    }

    /** Readings go on being written, none lost and none late, while a sync runs. */
    @Test fun aSync_neverHoldsUpARecording(): Unit = runBlocking {
        val db = HejjeDb.create(app, name = "rec.db")
        val trips = TripRepository(db)
        val hub = FakeGithub().apply { longList = true }
        val dir = File(app.filesDir, "rec").apply { mkdirs() }
        val context = object : ContextWrapper(app) { override fun getNoBackupFilesDir() = dir }
        val s = Synthetic(seed = 6)
        for (n in 0 until 30) s.drive(n).let { trips.insertTrip(it.uuid, it.segments, "", null, null, emptyList(), raw = it.raw) }
        val sync = PhoneSync(context, db, trips, app.container.settings, BackupManager(context, db, trips, app.container.settings), "r", Limits(spare = 0)) { Long.MAX_VALUE }
        var worst = 0L
        var done = false
        var n = 0
        val pen = async(kotlinx.coroutines.Dispatchers.IO) {
            while (!done || n < 50) {
                val t = System.nanoTime()
                db.openHelper.writableDatabase.execSQL("INSERT INTO raw_points(session, t, lat, lon) VALUES('s', $n, 0, 0)")
                worst = maxOf(worst, (System.nanoTime() - t) / 1_000_000); n++
                kotlinx.coroutines.delay(5)
            }
        }
        sync.run(GithubApi(OkHttpClient.Builder().addInterceptor(hub).build(), "t", "https://api.github.test"), "me/backup", true, true, true, { emptyMap() }, {})
        done = true; pen.await()
        val got = db.openHelper.readableDatabase.query("SELECT count(*) FROM raw_points WHERE session = 's'").use { it.moveToFirst(); it.getInt(0) }
        println("SCALE $n readings written during a sync, slowest $worst ms")
        assertEquals(n, got); assertTrue("$worst ms", worst < 1_000)
        sync.store.db.close(); db.close(); dir.deleteRecursively(); Unit
    }
}
