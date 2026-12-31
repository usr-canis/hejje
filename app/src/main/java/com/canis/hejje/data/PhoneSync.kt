package com.canis.hejje.data

import android.content.Context
import com.canis.hejje.BuildConfig
import com.canis.hejje.data.db.HejjeDb
import com.canis.hejje.data.db.SafeDb
import com.canis.hejje.domain.TripJoin
import com.canis.hejje.sync.Content
import com.canis.hejje.sync.Engine
import com.canis.hejje.sync.GithubRemote
import com.canis.hejje.sync.Limits
import com.canis.hejje.sync.OldFormat
import com.canis.hejje.sync.Remote
import com.canis.hejje.sync.Report
import com.canis.hejje.sync.Store
import com.canis.hejje.sync.SyncStop
import com.canis.hejje.sync.Things
import com.canis.hejje.sync.TripFields
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What is on GitHub could not be restored completely. Nothing here was changed. */
class NotWhole : java.io.IOException("Not whole")

/**
 * The phone's side of `hejje-v2/` in the repository ([Engine]): its own database beside the trips', in the folder that
 * Android never backs up or moves to another phone, so that no two phones are ever one device.
 */
class PhoneSync(
    private val context: Context,
    private val db: HejjeDb,
    trips: TripRepository,
    private val settings: SettingsStore,
    private val backup: BackupManager,
    private val name: String = android.os.Build.MODEL.orEmpty().ifBlank { "Android" },
    private val limits: Limits = Limits(paceMs = 300),
    private val now: () -> Long = System::currentTimeMillis,
    /** False while a drive is recorded: it goes on afterwards. */
    private val goOn: () -> Boolean = { true },
    private val space: (File) -> Long = { it.usableSpace },
) {
    private val dir = File(context.noBackupFilesDir, "sync")
    private var many = false
    val store by lazy { adopt(); Store(AndroidSql(File(dir, "sync.db")), now) }
    private val replica = PhoneReplica(db, trips, settings, name, BuildConfig.VERSION_NAME, ::editTimes) { many }

    /** What the page shows, besides how the last run went. */
    data class State(val waiting: Int = 0, /** When GitHub was last seen to have everything. */ val verified: Long = 0, /** Drives also recorded by another device. */ val twins: Int = 0, /** Trips that cannot be read here, and so are not in the backup. */ val unreadable: Int = 0)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** The repository chosen now. What was seen in another one says nothing about it. */
    @Volatile var chosen: String = ""

    private fun verified(): Long = if (chosen.isNotEmpty() && store.get(Store.REPO)?.equals(chosen, ignoreCase = true) == false) 0 else store.get(Store.VERIFIED)?.toLongOrNull() ?: 0

    fun refresh() { _state.value = State(store.unsent, verified(), PhoneReplica.twins(store), PhoneReplica.unreadable(store)) }

    /** When things were edited, as the format before kept it. */
    private fun editTimes(): Map<String, Long> = runCatching { GithubBackup.editTimes(File(context.filesDir, GithubBackup.STAMPS)) }.getOrDefault(emptyMap())

    /** Whether the drive of this trip is on GitHub, as far as is known here: it was sent, and not only packed. */
    fun onGithub(uuid: String): Boolean = _state.value.verified > 0 && store.field(Engine.TRIP, uuid, TripFields.DRIVE)?.value?.let(com.canis.hejje.sync.DriveRef::of)?.let { store.pathOf(it.body) }?.let { p -> store.staged().none { s -> s.files.any { it.path == p } } } == true

    /** Notes what was edited: soon after, so that its time is right also when it is sent much later. */
    suspend fun notice() { replica.notice(store); refresh() }

    /** [known]: files of the format before that are here already (path to git name). */
    suspend fun run(api: GithubApi, repo: String, send: Boolean, take: Boolean, manyAllowed: Boolean, known: () -> Map<String, String>, renamed: (String) -> Unit): Report {
        bind(repo)
        many = manyAllowed
        val remote = GithubRemote(api, repo) { store.set(Store.REPO, it); renamed(it) }
        return try {
            Engine(store, replica, remote, dir, name, BuildConfig.VERSION_NAME, limits, now, goOn, old(remote, known), space).run(send, take)
        } finally {
            many = false
            refresh()
        }
    }

    suspend fun look(api: GithubApi, repo: String): Int {
        bind(repo)
        return Engine(store, replica, GithubRemote(api, repo), dir, name, limits = limits, now = now, goOn = goOn, space = space).look()
    }

    /** Another repository has nothing of this yet: everything goes there. */
    private fun bind(repo: String) {
        val was = store.get(Store.REPO)
        if (was != null && !was.equals(repo, ignoreCase = true)) store.startOver(keepBlobs = false)
        store.set(Store.REPO, repo)
    }

    private fun old(remote: Remote, known: () -> Map<String, String>, store: Store = this.store): suspend (com.canis.hejje.sync.Tree, Report) -> Unit = { tree, report ->
        val old = OldFormat(store, remote, send = true)
        if (store.get(OLD_KNOWN) == null) { old.known(known()); store.set(OLD_KNOWN, "1") }
        old.read(tree, report, goOn)
    }

    private val restored = File(context.noBackupFilesDir, "sync-restored")
    private val live: File? get() = db.openHelper.databaseName?.let(context::getDatabasePath)

    /** After a restore the database here is another one, and what is known of it comes with it. */
    private fun adopt() {
        if (!restored.exists()) return
        db.openHelper.writableDatabase // it is exchanged when it is first opened
        val swapped = live?.let { File(it.path + SafeDb.SWAPPED) }
        if (swapped?.exists() == true && File(restored, "sync.db").exists()) { dir.deleteRecursively(); restored.renameTo(dir) }
        restored.deleteRecursively()
        swapped?.delete()
    }

    /** See [GithubBackup.restoreApart]. The trips here are only read. */
    suspend fun restore(api: GithubApi, repo: String): Int {
        if (!goOn()) throw SyncStop(SyncStop.Why.PAUSED)
        val file = live ?: throw NotWhole()
        val copy = File(file.path + SafeDb.RESTORED)
        fun clear() { listOf(".ready", "", "-wal", "-shm", "-journal").forEach { File(copy.path + it).delete() }; restored.deleteRecursively() }
        if (space(file.parentFile!!) < 3 * file.length() + limits.spare) throw SyncStop(SyncStop.Why.NO_SPACE)
        clear()
        SafeDb.forgetDropped(file)
        bind(repo)
        notice()
        // Both as they are at one moment: nothing is written while they are copied.
        db.openHelper.writableDatabase.let { d -> d.beginTransactionNonExclusive(); try { SafeDb.copyOpen(file, copy) } finally { d.endTransaction() } }
        store.db.tx { SafeDb.copyOpen(File(dir, "sync.db"), File(restored.apply { mkdirs() }, "sync.db")) }
        // What is packed and waits to be sent belongs to it.
        File(dir, "out").takeIf { it.exists() }?.copyRecursively(File(restored, "out"), overwrite = true)
        val was = SafeDb.fingerprint(copy)
        var good = false
        val into = HejjeDb.create(context, name = copy.name)
        val sql = AndroidSql(File(restored, "sync.db"))
        try {
            val had = into.trips().uuids().toSet()
            val to = Store(sql, now)
            val remote = GithubRemote(api, repo) { to.set(Store.REPO, it) }
            // Worked out for the vehicle each trip was made in: those come before the trips.
            val restoredTrips = TripRepository(into, { id, at -> settings.current.car(id, at) }) { settings.current.vehicles }
            val target = PhoneReplica(into, restoredTrips, settings, name, BuildConfig.VERSION_NAME, ::editTimes)
            val others = others(into)
            var left = Int.MAX_VALUE
            val engine = Engine(to, target, remote, restored, name, BuildConfig.VERSION_NAME, limits, now, goOn, old(remote, { emptyMap() }, to), space)
            while (true) {
                val r = engine.run(send = false, take = true)
                r.clashes.forEach(to::clashed) // told by the first sync after it
                if (r.damaged > 0) throw NotWhole()
                if (r.leftToTake == 0) break
                if (r.leftToTake >= left) throw NotWhole()
                left = r.leftToTake
            }
            val back = putBack(into, restoredTrips, to, engine)
            val now = into.trips().uuids().toSet()
            if (!now.containsAll(had)) throw NotWhole()
            into.openHelper.writableDatabase.query("PRAGMA integrity_check(1)").use { if (!it.moveToFirst() || it.getString(0) != "ok") throw NotWhole() }
            into.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { if (it.moveToFirst()) throw NotWhole() }
            // Every trip that came in has its drive.
            for (id in now - had) if (into.trips().byUuid(id)?.let { restoredTrips.segments(it.id).isNotEmpty() } != true) throw NotWhole()
            val n = (now - had).size + back
            val more = others(into) > others
            into.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            into.close()
            sql.close()
            listOf("-wal", "-shm").forEach { end -> File(copy.path + end).let { if (it.length() > 0) throw NotWhole() else it.delete() } }
            if (n > 0 || more) { SafeDb.ready(file, was); good = true }
            return n
        } finally {
            runCatching { into.close() }
            runCatching { sql.close() }
            if (!good) clear()
        }
    }

    /** Trips that are here but cannot be read are put back from what GitHub has of them. How many. */
    private suspend fun putBack(into: HejjeDb, trips: TripRepository, store: Store, engine: Engine): Int {
        val bad = into.trips().all().filter { !trips.whole(it.id) }
        if (bad.isEmpty()) return 0
        fun ids(uuid: String, field: String) = store.field(Engine.TRIP, uuid, field)?.let { Engine.blobs(com.canis.hejje.sync.Change(Engine.TRIP, uuid, field, it.value, "", null)) }.orEmpty()
        var n = 0
        engine.bodies(bad.map { (ids(it.uuid, TripFields.DRIVE) + ids(it.uuid, TripFields.RAW)).toSet() }) { i, found ->
            val uuid = bad[i].uuid
            // Only what is what it says it is.
            val drive = ids(uuid, TripFields.DRIVE).firstNotNullOfOrNull { id -> found[id]?.let { json -> runCatching { Content.decode(json) }.getOrNull()?.takeIf { Content.drive(it) == id } } }
            val raw = ids(uuid, TripFields.RAW).mapNotNull { id -> found[id]?.let { json -> runCatching { Content.decodeRaw(json) }.getOrNull()?.takeIf { Content.raw(it) == id } } }
            if (trips.repair(bad[i].id, drive.orEmpty(), raw, File(context.filesDir, BackupManager.DAMAGED))) n++
        }
        return n
    }

    /** What a restore brings besides trips. */
    private suspend fun others(db: HejjeDb) = db.zones().all().size + db.roadSegments().all().size + db.sightings().all().size + db.savedViews().all().size + db.moments().all().size + db.routes().all().size + db.trips().tags().size

    /** A restored copy waits for Hejje to be opened anew. */
    val restoreWaits: Boolean get() = live?.let { File(it.path + SafeDb.RESTORED + ".ready").exists() } == true
    /** The one before did not take its place: something had changed here meanwhile. */
    val restoreDropped: Boolean get() = live?.let(SafeDb::dropped) == true

    /** After Delete all data, with no backup on. What is on GitHub stays there. */
    fun forget() { store.forget(); File(dir, "out").listFiles()?.forEach { it.delete() }; refresh() }

    suspend fun asked(): PendingDeletes = replica.asked(store) { backup.tripTitle(it).orEmpty() }
    suspend fun confirm(p: PendingDeletes) { replica.confirm(store, p); refresh() }
    fun keep(p: PendingDeletes) { replica.keep(store, p); refresh() }
    suspend fun bringBack() { replica.bringBack(store); refresh() }

    /** What to tell of edits made on two devices, by name. */
    suspend fun kept(r: Report): List<Kept> = r.clashes.mapNotNull { c ->
        if (c.kind == Engine.TRIP) {
            val part = when (c.field) { TripFields.DRIVE -> TripJoin.Part.DRIVE; TripFields.NOTE -> TripJoin.Part.NOTE; TripFields.VEHICLE -> TripJoin.Part.VEHICLE; else -> return@mapNotNull null }
            Kept(backup.tripTitle(c.id).orEmpty(), part, c.mine)
        } else if (c.kind in NAMED) {
            val name = store.field(c.kind, c.id, "name")?.value?.takeIf { it != "null" }?.trim('"') ?: return@mapNotNull null
            Kept(name, null, c.mine)
        } else null
    }.distinct()

    companion object {
        private const val OLD_KNOWN = "oldKnown"
        private val NAMED = setOf(Things.ZONE, Things.ROAD, Things.SIGHTING, Things.VIEW, Things.MOMENT, Things.ROUTE, Things.VEHICLE)
    }
}
