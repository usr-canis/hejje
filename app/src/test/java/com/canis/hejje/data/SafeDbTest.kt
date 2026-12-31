package com.canis.hejje.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.SafeDb
import com.canis.hejje.data.db.UpgradeStop
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The one file with every drive: an upgrade that goes wrong, or is cut off, must leave it as it was. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SafeDbTest {
    private val app: HejjeApp get() = ApplicationProvider.getApplicationContext()
    private val name = "safe.db"
    private val file: File get() = app.getDatabasePath(name)

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), HejjeDb::class.java)

    @After fun clean() { file.parentFile!!.listFiles()!!.filter { it.name.startsWith("safe") }.forEach { it.delete() } }

    /** A phone with 30 trips, as version [v] kept them. */
    private fun old(v: Int, trips: Int = 30) {
        clean()
        helper.createDatabase(name, v).apply {
            val columns = query("PRAGMA table_info(trips)").use { c ->
                buildList { while (c.moveToNext()) if (c.getInt(3) == 1 && c.getString(1) !in setOf("id", "uuid", "distanceM", "note", "endTime")) add(c.getString(1) to if (c.getString(2) == "TEXT") "'x'" else "0") }
            }
            for (i in 1..trips) {
                execSQL("INSERT INTO trips (id, uuid, distanceM, note, endTime${columns.joinToString("") { ", " + it.first }}) VALUES ($i, 'u-$i', ${i * 100.25}, 'note $i', ${i * 1000}${columns.joinToString("") { ", " + it.second }})")
                execSQL("INSERT INTO segments (tripId, startTime, endTime, data) VALUES ($i, 0, 1, zeroblob(${i * 1000}))")
            }
            execSQL("INSERT INTO zones (name, lat, lon, radiusM) VALUES ('Home', 1.9, 2.6, 300.0)")
            close()
        }
    }

    private fun open() = HejjeDb.create(app, name = name)
    private fun <T> read(f: File, work: (SQLiteDatabase) -> T): T = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use(work)
    private fun trips(f: File) = read(f) { db -> db.rawQuery("SELECT group_concat(uuid || distanceM || note) FROM trips", null).use { it.moveToFirst(); it.getString(0) } }

    @Test fun everyVersion_isCopiedChecked_andOpens() {
        for (v in 1 until HejjeDb.VERSION) {
            old(v)
            val before = trips(file)
            open().run { assertEquals("from $v", 30L, openHelper.writableDatabase.query("SELECT count(*) FROM trips").use { it.moveToFirst(); it.getLong(0) }); close() }
            assertEquals(HejjeDb.VERSION, SafeDb.version(file)); assertEquals(before, trips(file))
            val copy = File(file.path + SafeDb.COPY)
            assertEquals("the copy is the old one", v, SafeDb.version(copy)); assertEquals(before, trips(copy))
            // Kept until a later start, and a backup after it.
            SafeDb.tidy(app, verifiedAt = 0, startedAt = System.currentTimeMillis() + 5_000, name = name); assertTrue(copy.exists())
            SafeDb.tidy(app, verifiedAt = Long.MAX_VALUE, startedAt = System.currentTimeMillis() - 60_000, name = name); assertTrue("the same start", copy.exists())
            SafeDb.tidy(app, verifiedAt = Long.MAX_VALUE, startedAt = System.currentTimeMillis() + 5_000, name = name); assertFalse(copy.exists())
        }
    }

    @Test fun whatIsStillInTheLog_isCopiedToo() {
        old(11)
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING)
        db.execSQL("UPDATE trips SET note = 'only in the log' WHERE id = 1")
        // The app dies here: the files stay as they are.
        val dead = file.parentFile!!.listFiles()!!.filter { it.name.startsWith("safe.db") }.associate { it.name to it.readBytes() }
        db.close()
        dead.forEach { (n, b) -> File(file.parentFile, n).writeBytes(b) }
        assertTrue(File(file.path + "-wal").length() > 0)
        open().run { openHelper.writableDatabase; close() }
        assertTrue("only in the log" in trips(File(file.path + SafeDb.COPY))); assertTrue("only in the log" in trips(file))
    }

    @Test fun cutOffAtAnyStep_itStartsAgainFromTheSame() {
        for (v in 1 until HejjeDb.VERSION) for (cut in v until HejjeDb.VERSION) {
            old(v, trips = 5)
            val before = trips(file)
            // Killed inside the upgrade: some steps are done and nothing was committed.
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).let { db ->
                db.beginTransaction()
                db.execSQL("ALTER TABLE trips ADD COLUMN half$cut TEXT"); db.execSQL("DELETE FROM segments"); db.version = cut + 1
                db.endTransaction(); db.close()
            }
            // And while the copy was being written.
            File(file.path + SafeDb.COPY + ".part").writeBytes(ByteArray(100)); File(file.path + SafeDb.COPY).writeBytes(ByteArray(50))
            open().run { openHelper.writableDatabase; close() }
            assertEquals("$v cut at $cut", before, trips(file)); assertEquals(5L, read(file) { SafeDb.count(it) }.rows["segments"])
        }
    }

    @Test fun lostRows_putTheOldOneBack() {
        old(12)
        val before = trips(file)
        // A step that loses something.
        val bad = object : androidx.room.migration.Migration(12, HejjeDb.VERSION) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) { HejjeDb.MIGRATION_12_13.migrate(db); HejjeDb.MIGRATION_13_14.migrate(db); HejjeDb.MIGRATION_14_15.migrate(db); db.execSQL("DELETE FROM trips WHERE id = 3") }
        }
        val db = androidx.room.Room.databaseBuilder(app, HejjeDb::class.java, name).openHelperFactory(SafeDb.Factory()).addMigrations(bad).allowMainThreadQueries().build()
        val stop = runCatching { db.openHelper.writableDatabase }.exceptionOrNull()
        assertEquals(SafeDb.Problem.DIFFERENT, (stop as UpgradeStop).why)
        runCatching { db.close() }
        assertEquals(12, SafeDb.version(file)); assertEquals(before, trips(file))
        assertEquals("told on the first screen", SafeDb.Problem.DIFFERENT, SafeDb.problem(app, name))
        SafeDb.again(app, name); assertNull(SafeDb.problem(app, name))
        open().run { openHelper.writableDatabase; close() }
        assertEquals(before, trips(file))
    }

    @Test fun cutOffBeforeItCompared_theNextStartDoes() {
        for ((lost, more) in listOf(false to false, true to false, false to true)) {
            old(12)
            val before = trips(file)
            open().run { openHelper.writableDatabase; close() }
            val counted = File(file.path + SafeDb.COUNTED)
            assertFalse(counted.exists())
            // As the start that was cut off left it.
            counted.writeText(com.canis.hejje.domain.HejjeJson.encodeToString(SafeDb.Count.serializer(), read(File(file.path + SafeDb.COPY)) { SafeDb.count(it) }))
            if (lost) SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("DELETE FROM trips WHERE id = 7") }
            // Or the version before was put back for a while, and recorded something.
            if (more) SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("INSERT INTO zones (name, lat, lon, radiusM) SELECT 'New', 3, 3, 100 FROM zones") }
            val db = open()
            val stop = runCatching { db.openHelper.writableDatabase }.exceptionOrNull()
            runCatching { db.close() }
            assertEquals("kept, whatever it is", lost, File(file.path + SafeDb.WANTING).exists())
            assertEquals(lost, stop is UpgradeStop); assertFalse(counted.exists())
            assertEquals(if (lost) 12 else HejjeDb.VERSION, SafeDb.version(file)); assertEquals(before, trips(file))
        }
    }

    @Test fun anOlderHejje_saysThatTheTripsNeedANewerOne() {
        old(9)
        java.io.RandomAccessFile(file, "rw").use { it.seek(60); it.writeInt(HejjeDb.VERSION + 1) }
        assertEquals(SafeDb.Problem.NEWER, SafeDb.problem(app, name))
    }

    @Test fun withoutSpace_nothingIsTouched() {
        old(9)
        val bytes = file.readBytes()
        assertEquals(SafeDb.Problem.NO_SPACE, SafeDb.problem(app, name) { 1000 })
        assertNull(SafeDb.problem(app, name))
        assertTrue(bytes.contentEquals(file.readBytes()))
        clean(); assertNull("a new phone", SafeDb.problem(app, name))
    }

    private fun fingerprint(f: File) = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use { SafeDb.fingerprint(it) }

    @Test fun aRestoredOne_takesItsPlace_unlessSomethingChangedHere() {
        old(12); open().run { openHelper.writableDatabase; close() }
        val restored = File(file.path + SafeDb.RESTORED)
        fun prepare() { file.copyTo(restored, overwrite = true); SQLiteDatabase.openDatabase(restored.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("UPDATE trips SET note = 'restored'") }; SafeDb.ready(file, fingerprint(file)) }
        val before = trips(file)

        prepare()
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("UPDATE trips SET editedAt = 99 WHERE id = 2") }
        open().run { openHelper.writableDatabase; close() }
        assertEquals("edited since: what is here stays", before, trips(file)); assertFalse(restored.exists())

        prepare()
        open().run { openHelper.writableDatabase; close() }
        assertTrue("restored" in trips(file)); assertEquals(before, trips(File(file.path + SafeDb.REPLACED)))

        // A broken one never does.
        val now = trips(file)
        prepare(); restored.writeBytes(ByteArray(5000) { 7 })
        open().run { openHelper.writableDatabase; close() }
        assertEquals(now, trips(file))

        // Cut off between the two renames.
        prepare(); File(file.path + SafeDb.REPLACED).delete(); file.renameTo(File(file.path + SafeDb.REPLACED))
        open().run { openHelper.writableDatabase; close() }
        assertTrue("restored" in trips(file))
        assertNotNull(restored)
    }

    /** Killed between the last step of an upgrade and folding the log into the file: the file itself still says it is the old version. */
    @Test fun killedBeforeItCompared_withTheUpgradeOnlyInTheLog_theNextStartCompares() {
        for (lost in listOf(true, false)) {
            old(12)
            val before = trips(file)
            val copy = File(file.path + SafeDb.COPY)
            file.copyTo(copy, overwrite = true)
            File(file.path + SafeDb.COUNTED).writeText(com.canis.hejje.domain.HejjeJson.encodeToString(SafeDb.Count.serializer(), read(file) { SafeDb.count(it) }))
            // The same file as a whole upgrade leaves it, put in by way of the log.
            val steps = HejjeDb.create(app, name = "safe-steps.db").run {
                fun ask(sql: String) = openHelper.writableDatabase.query(sql).use { buildList { while (it.moveToNext()) add(it.getString(0)) } }
                (ask("SELECT sql FROM sqlite_master WHERE tbl_name IN ('trip_extras', 'moments') AND type <> 'trigger' ORDER BY type DESC") +
                    ask("SELECT identity_hash FROM room_master_table").map { "UPDATE room_master_table SET identity_hash = '$it'" }).also { close() }
            }
            val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING)
            db.beginTransactionNonExclusive()
            steps.forEach(db::execSQL); if (lost) db.execSQL("DELETE FROM trips WHERE id = 3"); db.version = HejjeDb.VERSION
            db.setTransactionSuccessful(); db.endTransaction()
            val dead = file.parentFile!!.listFiles()!!.filter { it.name.startsWith("safe.db") }.associate { it.name to it.readBytes() }
            db.close()
            dead.forEach { (n, b) -> File(file.parentFile, n).writeBytes(b) }
            assertEquals("only in the log", 12, SafeDb.version(file)); assertTrue(File(file.path + "-wal").length() > 0)

            val next = open()
            val stop = runCatching { next.openHelper.writableDatabase }.exceptionOrNull()
            runCatching { next.close() }
            assertEquals(if (lost) SafeDb.Problem.DIFFERENT else null, (stop as? UpgradeStop)?.why)
            assertEquals(before, trips(file)); assertEquals(if (lost) 12 else HejjeDb.VERSION, SafeDb.version(file))
            assertEquals("the copy is still the one from before", 12, SafeDb.version(copy)); assertEquals(before, trips(copy))
        }
    }

    /** It must not close again and again without a word. */
    @Test fun aDatabaseThatCannotBeCopied_isSaidOnTheFirstScreen() {
        old(11)
        val bytes = file.readBytes().also { b -> for (i in b.size / 2 until b.size) b[i] = 0x55 }
        file.writeBytes(bytes)
        val db = open()
        assertEquals(SafeDb.Problem.NO_COPY, (runCatching { db.openHelper.writableDatabase }.exceptionOrNull() as? UpgradeStop)?.why)
        runCatching { db.close() }
        assertTrue("untouched", bytes.contentEquals(file.readBytes()))
        assertEquals(SafeDb.Problem.NO_COPY, SafeDb.problem(app, name))
        SafeDb.again(app, name); assertNull(SafeDb.problem(app, name))
    }

    @Test fun aRestore_cutOffAfterItTookItsPlace_isStillCheckedAndTold() {
        old(11); open().run { openHelper.writableDatabase; close() }
        val before = trips(file)
        val restored = File(file.path + SafeDb.RESTORED)
        val swapped = File(file.path + SafeDb.SWAPPED)
        fun cut(broken: Boolean) {
            SafeDb.ready(file, fingerprint(file))
            file.copyTo(restored, overwrite = true)
            if (broken) restored.writeBytes(ByteArray(5000) { 7 }) else SQLiteDatabase.openDatabase(restored.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("UPDATE trips SET note = 'restored'") }
            File(file.path + SafeDb.REPLACED).delete(); file.renameTo(File(file.path + SafeDb.REPLACED)); restored.renameTo(file)
        }
        cut(broken = true)
        open().run { runCatching { openHelper.writableDatabase }; close() }
        assertEquals("the one from before is back", before, trips(file)); assertFalse(swapped.exists())
        cut(broken = false)
        open().run { openHelper.writableDatabase; close() }
        assertTrue("restored" in trips(file)); assertTrue("sync is told", swapped.exists())
    }

    /** All that is in [f] but what the upgrade adds, column by column as version [columns] knew them. */
    private fun everything(f: File, columns: Map<String, List<String>>): Map<String, List<List<Any?>>> = read(f) { db ->
        columns.mapValues { (t, c) ->
            db.rawQuery("SELECT ${c.joinToString { "`$it`" }} FROM `$t` ORDER BY rowid", null).use { r ->
                buildList { while (r.moveToNext()) add(c.indices.map { i -> when (r.getType(i)) { android.database.Cursor.FIELD_TYPE_BLOB -> r.getBlob(i).toList(); android.database.Cursor.FIELD_TYPE_NULL -> null; android.database.Cursor.FIELD_TYPE_INTEGER -> r.getLong(i); android.database.Cursor.FIELD_TYPE_FLOAT -> r.getDouble(i); else -> r.getString(i) } }) }
            }
        }
    }
    private fun columns(f: File): Map<String, List<String>> = read(f) { db ->
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata', 'room_master_table')", null).use { buildList { while (it.moveToNext()) add(it.getString(0)) } }
            .associateWith { t -> db.rawQuery("PRAGMA table_info(`$t`)", null).use { buildList { while (it.moveToNext()) add(it.getString(1)) } } }
    }

    /** Rows with real values in every table and every column, blobs included. */
    private fun fill(v: Int) {
        old(v, trips = 8)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("DELETE FROM segments"); db.execSQL("DELETE FROM trips")
            val r = kotlin.random.Random(v)
            fun fill(table: String, rows: Int, fixed: Map<String, (Int) -> Any?> = emptyMap()) {
                val c = db.rawQuery("PRAGMA table_info(`$table`)", null).use { q -> buildList { while (q.moveToNext()) add(Triple(q.getString(1), q.getString(2), q.getInt(5) > 0)) } }
                for (n in 1..rows) {
                    val values = c.map { (name, type, key) -> fixed[name]?.invoke(n) ?: if (key && type == "INTEGER") n else when (type) { "INTEGER" -> r.nextInt(2); "REAL" -> r.nextDouble() * 1e4; "BLOB" -> r.nextBytes(r.nextInt(1, 4000)); else -> "$name $n ಹೆಜ್ಜೆ" } }
                    db.execSQL("INSERT INTO `$table` (${c.joinToString { "`${it.first}`" }}) VALUES (${c.joinToString { "?" }})", values.toTypedArray())
                }
            }
            fill("trips", 40, mapOf("startTime" to { n -> n * 1_000_000L }, "endTime" to { n -> n * 1_000_000L + 900_000 }))
            fill("segments", 55, mapOf("tripId" to { n -> (n - 1) % 40 + 1 }))
            for (t in columns(file).keys - setOf("trips", "segments", "sqlite_sequence")) runCatching {
                fill(t, 12, mapOf("tripId" to { n -> n }, "tagId" to { n -> n }, "startTime" to { n -> n * 1_000_000L }))
            }
        }
    }

    /** What the person asked for: every trip and every recording is the same afterwards, to the byte, from every version there ever was. */
    @Test fun everyRowOfEveryVersion_isTheSameAfterwards_toTheByte() {
        for (v in 1 until HejjeDb.VERSION) {
            fill(v)
            val columns = columns(file) - "changes" // the list of what to send, which grows by the upgrade's own bookkeeping
            val before = everything(file, columns)
            assertTrue("version $v has trips and drives", before.getValue("trips").size == 40 && before.getValue("segments").size == 55)
            open().run {
                val opened = openHelper.writableDatabase
                for ((t, since) in mapOf("moments" to 14, "routes" to 15)) if (v < since) assertEquals("from $v: no $t made up", 0L, opened.query("SELECT count(*) FROM $t").use { it.moveToFirst(); it.getLong(0) })
                // From 13 on they wait already, and those rows are compared below.
                if (v < 13) assertEquals("from $v: every trip waits for each kind", 40L * com.canis.hejje.domain.Extras.KINDS.size, opened.query("SELECT count(*) FROM trip_extras WHERE state = 0 AND body IS NULL").use { it.moveToFirst(); it.getLong(0) })
                close()
            }
            val after = everything(file, columns)
            for (t in columns.keys) assertEquals("from $v: $t", before[t], after[t])
            assertNotNull(SafeDb.upgradedAt(app, name))
        }
    }
}
