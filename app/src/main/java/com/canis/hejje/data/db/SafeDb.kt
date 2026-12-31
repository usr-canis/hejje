package com.canis.hejje.data.db

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.canis.hejje.domain.HejjeJson
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.serialization.Serializable

/** The trips' database could not be made ready for this version. The one from before is untouched. */
class UpgradeStop(val why: SafeDb.Problem) : IOException(why.name)

/**
 * Looks after the one file that holds every drive. Before a newer Hejje changes its tables, it is copied (with what
 * is still in its write-ahead log), the copy is opened and checked, and afterwards both are compared: with
 * anything missing, the copy goes back. The same care when a restored database takes its place.
 */
object SafeDb {
    enum class Problem { NO_SPACE, NO_COPY, DIFFERENT, DAMAGED, NEWER }

    const val COPY = ".before-upgrade"
    const val RESTORED = ".restored"
    const val REPLACED = ".before-restore"
    /** Left for whoever keeps something that belongs to the database: it was exchanged. */
    const val SWAPPED = ".swapped"
    /** The upgraded one that was found wanting: something may have been recorded in it. */
    const val WANTING = ".after-upgrade"
    private const val FAILED = ".upgrade-failed"
    /** It could not even be opened. Still there, as it is. */
    private const val DAMAGED = ".damaged"
    /** What was counted before; gone once it was compared. */
    const val COUNTED = ".before-upgrade.count"
    /** When it was last upgraded, and found whole after: for the Database health page. */
    private const val UPGRADED = ".upgraded"
    /** A restored database was not used: something had changed here, or it did not open. Until the next restore. */
    private const val DROPPED = ".restore-dropped"
    private const val SPARE = 50L * 1024 * 1024
    private val EXTRA = listOf("-wal", "-journal", "-shm")

    private fun with(f: File, end: String) = File(f.path + end)

    /** Rows of each table and the sums that would tell of a drive lost or changed. */
    @Serializable
    data class Count(val rows: Map<String, Long>, val sums: Map<String, Double>)

    /** The version in the file itself, without opening it; 0 for none. */
    fun version(file: File): Int = if (file.length() < 100) 0 else RandomAccessFile(file, "r").use { it.seek(60); it.readInt() }

    /** What keeps this version from opening the trips, before anything is opened. Quick: for the first screen. */
    fun problem(context: Context, name: String = HejjeDb.NAME, space: (File) -> Long = { it.usableSpace }): Problem? {
        val file = context.getDatabasePath(name)
        if (with(file, DAMAGED).exists()) return Problem.DAMAGED
        // An older Hejje was installed over a newer one: it does not know these tables.
        if (version(file) > HejjeDb.VERSION) return Problem.NEWER
        if (version(file) !in 1 until HejjeDb.VERSION) return null
        with(file, FAILED).let { f -> if (f.exists()) return if (runCatching { f.readText() }.getOrNull() == Problem.NO_COPY.name) Problem.NO_COPY else Problem.DIFFERENT }
        return if (space(file.parentFile!!) < needed(file)) Problem.NO_SPACE else null
    }

    /** When the last upgrade was compared and nothing was missing; null when none was. */
    fun upgradedAt(context: Context, name: String = HejjeDb.NAME): Long? = runCatching { with(context.getDatabasePath(name), UPGRADED).takeIf { it.exists() }?.readText()?.toLongOrNull() }.getOrNull()

    /** Whether the last restore could not take its place, for the GitHub page: it had promised the trips. */
    fun dropped(file: File): Boolean = with(file, DROPPED).exists()
    fun forgetDropped(file: File) { with(file, DROPPED).delete() }

    /** The person wants to try once more. */
    fun again(context: Context, name: String = HejjeDb.NAME) { context.getDatabasePath(name).let { with(it, FAILED).delete(); with(it, DAMAGED).delete() } }

    private fun needed(file: File) = 3 * (file.length() + with(file, "-wal").length()) + SPARE

    private fun open(file: File) = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS, KEEP)

    /** Android deletes a database in which it meets a damaged page, all of it. Most trips can still be read from such a file: it stays. */
    private val KEEP = DatabaseErrorHandler { Log.e("SafeDb", "Damaged: ${it.path}") }

    private class Keeping(private val of: SupportSQLiteOpenHelper.Callback) : SupportSQLiteOpenHelper.Callback(of.version) {
        override fun onConfigure(db: SupportSQLiteDatabase) = of.onConfigure(db)
        override fun onCreate(db: SupportSQLiteDatabase) = of.onCreate(db)
        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = of.onUpgrade(db, oldVersion, newVersion)
        override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = of.onDowngrade(db, oldVersion, newVersion)
        override fun onOpen(db: SupportSQLiteDatabase) = of.onOpen(db)
        override fun onCorruption(db: SupportSQLiteDatabase) { Log.e("SafeDb", "Damaged: ${db.path}") }
    }

    private fun SQLiteDatabase.sound(): Boolean = rawQuery("PRAGMA quick_check(1)", null).use { it.moveToFirst() && it.getString(0) == "ok" }

    fun count(db: SQLiteDatabase): Count = count { sql -> db.rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getDouble(if (c.columnCount > 1) 1 else 0)) } } }
    private fun count(db: SupportSQLiteDatabase): Count = count { sql -> db.query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getDouble(if (c.columnCount > 1) 1 else 0)) } } }

    private fun count(ask: (String) -> List<Pair<String?, Double>>): Count {
        val tables = ask("SELECT name, 0 FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata', 'room_master_table')").mapNotNull { it.first }
        val rows = tables.associateWith { t -> ask("SELECT '', count(*) FROM `$t`").single().second.toLong() }
        val sums = SUMS.filterKeys { it.substringBefore(' ') in tables }.mapValues { (t, sum) -> ask("SELECT '', coalesce($sum, 0) FROM ${t.substringBefore(' ')}").single().second }
        return Count(rows, sums)
    }

    /** Emptied in daily use. */
    private val PASSING = setOf("raw_points", "obd_points", "log", "changes", "places", "stop_asks")
    private val SUMS = mapOf(
        "trips distance" to "sum(distanceM)", "trips time" to "sum(endTime - startTime)", "trips notes" to "sum(length(note))",
        "segments bytes" to "sum(length(data))", "raw_points time" to "sum(t)", "zones radius" to "sum(radiusM)",
    )

    /** Nothing that was there is missing. New tables, and rows in them, are fine. [more]: compared later, when an older Hejje may have added to it. */
    fun holds(before: Count, after: Count, more: Boolean = false): Boolean =
        if (more) before.rows.all { (t, n) -> t in PASSING || (after.rows[t] ?: 0) >= n }
        else before.rows.all { (t, n) -> after.rows[t] == n } && before.sums.all { (t, x) -> after.sums[t]?.let { kotlin.math.abs(it - x) <= 1e-6 * maxOf(1.0, kotlin.math.abs(x)) } == true }

    private fun copy(from: File, to: File) {
        val tmp = with(to, ".part")
        from.inputStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o, 256 * 1024); o.fd.sync() } }
        if (tmp.length() != from.length() || !tmp.renameTo(to)) throw IOException("Copy failed")
    }

    /** A database that is open, with its log. The caller keeps others from writing meanwhile. */
    fun copyOpen(from: File, to: File) {
        copy(from, to)
        with(from, "-wal").let { if (it.length() > 0) copy(it, with(to, "-wal")) }
    }

    private fun remove(f: File) { (EXTRA + "").forEach { with(f, it).delete() } }

    /** Copies and checks before an upgrade; null when there is none to make. Nobody has the file open. */
    private fun before(file: File, target: Int): Count? {
        if (version(file) !in 1 until target) return null
        if (file.parentFile!!.usableSpace < needed(file)) throw UpgradeStop(Problem.NO_SPACE)
        val copy = with(file, COPY)
        try {
            remove(copy)
            copy(file, copy)
            // What was not yet written into the main file, or was cut off while it was, belongs to it.
            for (end in listOf("-wal", "-journal")) if (with(file, end).length() > 0) copy(with(file, end), with(copy, end))
            val count = open(copy).use { db ->
                if (!db.sound()) throw IOException("The copy cannot be read")
                count(db)
            }
            if (with(copy, "-wal").length() > 0) throw IOException("The copy is not whole")
            val tmp = with(file, "$COUNTED.part")
            tmp.outputStream().use { it.write(HejjeJson.encodeToString(Count.serializer(), count).toByteArray()); it.fd.sync() }
            if (!tmp.renameTo(with(file, COUNTED))) throw IOException("Cannot write")
            return count
        } catch (e: Exception) {
            remove(copy)
            // Said on the first screen from now on, instead of stopping again at every start.
            runCatching { with(file, FAILED).writeText(Problem.NO_COPY.name) }
            throw UpgradeStop(Problem.NO_COPY)
        }
    }

    /** Upgraded by a start that was cut off before it compared. Nothing was written since: this comes first. */
    private fun notCompared(file: File, target: Int): Count? {
        val counted = with(file, COUNTED)
        if (!counted.exists()) return null
        // Cut off before the log was folded into the file: that still says the old version. Opened and closed, it says what it is.
        if (version(file) in 1 until target && with(file, "-wal").length() > 0 && with(file, COPY).exists()) runCatching { open(file).close() }
        if (version(file) == target && with(file, COPY).exists()) runCatching { HejjeJson.decodeFromString(Count.serializer(), counted.readText()) }.getOrNull()?.let { return it }
        counted.delete()
        return null
    }

    /** Cut off anywhere, there is always a whole database, and the next start compares again. */
    private fun putBack(file: File) {
        EXTRA.forEach { with(file, it).delete() } // empty: closed just now
        copy(file, with(file, WANTING))
        copy(with(file, COPY), file)
        with(file, FAILED).writeText("")
        with(file, COUNTED).delete()
    }

    /** Puts a restored database in place of the one here, which is kept beside it; back again when it does not open. */
    private fun swap(file: File) {
        val new = with(file, RESTORED)
        val ready = with(file, "$RESTORED.ready")
        val old = with(file, REPLACED)
        if (!ready.exists()) {
            // Cut off between the two renames.
            if (!file.exists() && old.exists()) old.renameTo(file)
            return
        }
        val was = runCatching { HejjeJson.decodeFromString(Fingerprint.serializer(), ready.readText()) }.getOrNull()
        val same = !file.exists() && old.exists() || file.exists() && was != null && runCatching { open(file).use { fingerprint(it) } }.getOrNull() == was
        // Cut off after it took its place, before it was looked at.
        if (!new.exists() && !same && old.exists()) { settle(file, old); ready.delete(); return }
        // Something was recorded or edited since the copy was made: what is here stays.
        if (!new.exists() || !same) { if (new.exists()) note(file); ready.delete(); remove(new); return }
        if (file.exists()) {
            remove(old)
            if (!file.renameTo(old)) { ready.delete(); return }
            old.setLastModified(System.currentTimeMillis()) // when it was put aside, for [tidy]
            EXTRA.forEach { with(file, it).delete() } // empty: opened and closed just now
        }
        new.renameTo(file)
        settle(file, old)
        ready.delete()
    }

    private fun note(file: File) { runCatching { with(file, DROPPED).writeText("") } }

    /** The restored one is in its place: is it whole? */
    private fun settle(file: File, old: File) {
        val fine = file.exists() && runCatching { open(file).use { it.sound() && it.version == HejjeDb.VERSION } }.getOrDefault(false)
        if (!fine) { remove(file); old.renameTo(file); note(file) } else with(file, SWAPPED).writeText("")
    }

    /** Whether anything a person would miss was written between two looks. The diagnostics log is not. */
    @Serializable
    data class Fingerprint(val count: Count, val text: String)

    fun fingerprint(file: File): Fingerprint = open(file).use { fingerprint(it) }

    fun fingerprint(db: SQLiteDatabase): Fingerprint {
        val c = count(db)
        fun one(sql: String) = db.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0).orEmpty() else "" }
        val text = listOf(
            "SELECT max(id) || ',' || sum(editedAt) FROM trips", "SELECT max(id) FROM segments", "SELECT max(id) FROM trip_raw", "SELECT max(id) FROM raw_points", "SELECT max(id) FROM obd_points",
            "SELECT group_concat(id || name || lat || lon || radiusM || icon || hide || coalesce(tag, '') || rating || coalesce(purpose, '')) FROM zones",
            "SELECT group_concat(id || name) FROM road_segments", "SELECT group_concat(id || kind || coalesce(name, '') || count) FROM sightings", "SELECT group_concat(uuid || name || body) FROM saved_views",
        ).joinToString("|") { one(it) }
        // Not there yet in a database from before 1.53.
        val moments = if ("moments" in c.rows) "|" + one("SELECT group_concat(uuid || kind || name || note || editedAt || coalesce(lat, '')) FROM moments") else ""
        // From 1.54.
        val routes = if ("routes" in c.rows) "|" + one("SELECT group_concat(uuid || name || marked || hidden || editedAt) FROM routes") else ""
        return Fingerprint(c.copy(rows = c.rows - setOf("log", "places", "changes", "stop_asks")), text + moments + routes)
    }

    /** The restored database is whole and checked: it takes its place when Hejje next starts. */
    fun ready(file: File, was: Fingerprint) {
        val tmp = with(file, "$RESTORED.ready.part")
        tmp.writeText(HejjeJson.encodeToString(Fingerprint.serializer(), was))
        if (!tmp.renameTo(with(file, "$RESTORED.ready"))) throw IOException("Cannot write")
    }

    /** The copies go only once the new database was opened by an earlier start and all of it is on GitHub. */
    fun tidy(context: Context, verifiedAt: Long, startedAt: Long, name: String = HejjeDb.NAME) {
        val file = context.getDatabasePath(name)
        for (end in listOf(COPY, REPLACED, WANTING)) with(file, end).let { if (it.exists() && it.lastModified() < startedAt && verifiedAt > startedAt) remove(it) }
    }

    /** Delete all data: the copies too, and a restore that waits. */
    fun forget(context: Context, name: String = HejjeDb.NAME) {
        val file = context.getDatabasePath(name)
        with(file, "$RESTORED.ready").delete(); forgetDropped(file)
        for (end in listOf(COPY, REPLACED, RESTORED, WANTING)) remove(with(file, end))
        with(file, COUNTED).delete()
    }

    /** Does all of it when the database is first opened, on whatever thread that is (never the main one). */
    class Factory(private val from: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory()) : SupportSQLiteOpenHelper.Factory {
        override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
            val name = configuration.name ?: return from.create(configuration)
            val keeping = SupportSQLiteOpenHelper.Configuration(configuration.context, name, Keeping(configuration.callback), configuration.useNoBackupDirectory, configuration.allowDataLossOnRecovery)
            return Guarded(from.create(keeping), configuration.context.getDatabasePath(name), configuration.callback.version)
        }
    }

    private class Guarded(private val helper: SupportSQLiteOpenHelper, private val file: File, private val target: Int) : SupportSQLiteOpenHelper by helper {
        private var checked = false

        @Synchronized private fun check() {
            if (checked) return
            swap(file)
            // First the one that was cut off: a new copy would take the place of the one from before.
            val before = notCompared(file, target) ?: before(file, target)
            if (before != null) {
                // All steps in one transaction of Android's helper: cut off, the file is as it was.
                val now = version(file) == target
                val after = helper.writableDatabase.let { count(it) }
                if (!holds(before, after, more = now)) {
                    helper.close()
                    putBack(file)
                    throw UpgradeStop(Problem.DIFFERENT)
                }
                with(file, COUNTED).delete()
                runCatching { with(file, UPGRADED).writeText(System.currentTimeMillis().toString()) }
            }
            // Found now, it is said at the next start; found later, only what lies on the damaged pages is missing.
            try { helper.writableDatabase } catch (e: SQLiteDatabaseCorruptException) {
                runCatching { with(file, DAMAGED).writeText("") }
                throw UpgradeStop(Problem.DAMAGED)
            }
            checked = true
        }

        override val writableDatabase: SupportSQLiteDatabase get() { check(); return helper.writableDatabase }
        override val readableDatabase: SupportSQLiteDatabase get() { check(); return helper.readableDatabase }
    }
}
