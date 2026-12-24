package com.canis.hejje.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.canis.hejje.HejjeApp
import com.canis.hejje.domain.BackupFile
import com.canis.hejje.domain.BackupTrip
import com.canis.hejje.domain.TripJoin
import com.canis.hejje.domain.ViewJoin
import com.canis.hejje.domain.ViewsFile
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.SyncMeta
import com.canis.hejje.data.db.TripWithTags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the GitHub token encrypted on the phone. */
interface TokenVault {
    fun seal(plain: String): String
    fun open(sealed: String): String?
}

/** Encrypts with a key that never leaves the phone's key store (it cannot be copied to another phone). */
class KeystoreVault : TokenVault {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
        }.generateKey()
    }

    override fun seal(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(sealed: String): String? = runCatching {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12)) }
        String(c.doFinal(bytes, 12, bytes.size - 12))
    }.getOrNull()

    private companion object {
        const val ALIAS = "hejje-github"
    }
}

/**
 * A GitHub reply that is not a success; [code] is the HTTP status. [rateLimited]: GitHub asks to
 * slow down (try again later, nothing is wrong with the token or the repository).
 */
class GithubError(val code: Int, message: String, val rateLimited: Boolean = false) : IOException(message)

/** Another device sent something at the same moment: read again, joined, and tried again. */
private class Raced : IOException("Another device was faster")

/** Something does not look right, so nothing is changed. */
class UnsafeError(val reason: GithubBackup.Reason) : IOException(reason.name)

/** The repository became public: nothing more is sent to it. */
class PublicRepoError : IOException("Repository is public")

/** How often the trips are sent to GitHub. Ordinals are stored: only add at the end. MANUAL: off. */
enum class BackupFrequency { AFTER_TRIP, DAILY, WEEKLY, MANUAL, MONTHLY }

/** How often changes made on other phones are brought from GitHub. Ordinals are stored. */
enum class PullFrequency { OFF, DAILY, WEEKLY, MONTHLY }

/**
 * Deletions made on another phone, waiting for the person to confirm them here: trips by uuid,
 * places and saved segments by their keys, with names to show.
 */
@kotlinx.serialization.Serializable
data class PendingDeletes(
    val trips: Map<String, String> = emptyMap(),
    val zones: Map<String, String> = emptyMap(),
    val roads: Map<String, String> = emptyMap(),
    val sightings: Map<String, String> = emptyMap(),
    /** Saved views and queries, by uuid. */
    val views: Map<String, String> = emptyMap(),
    /** Many trips deleted here at once: how many wait for a yes before they leave GitHub. */
    val out: Int = 0,
) {
    val count: Int get() = trips.size + zones.size + roads.size + sightings.size + views.size
}

/**
 * What was in sync after the last run, to tell which side changed something: each file's blob
 * sha, and the keys of the places and saved segments.
 */
@kotlinx.serialization.Serializable
data class SyncBase(
    val files: Map<String, String> = emptyMap(),
    val zones: Set<String> = emptySet(),
    val roads: Set<String> = emptySet(),
    val sightings: Set<String> = emptySet(),
    /** This device's garage and settings then (null: never synced, or by a version that did not keep them). */
    val settings: Map<String, String>? = null,
    /** This device's places, saved segments and sightings then, to see which side edited one. */
    val items: Map<String, String> = emptyMap(),
    /** 1: a trip deleted here is on the list of changes. 0: from before that list. */
    val v: Int = 0,
    /** Trips on GitHub (uuid to sha) that are the same drive as one here, or cannot be read. */
    val skipped: Map<String, String> = emptyMap(),
    /** The saved views both had then, as text by uuid. */
    val views: Map<String, String> = emptyMap(),
)

/** Something both devices edited: which one's was kept. [part]: null for a place, saved segment, sighting or vehicle. */
@kotlinx.serialization.Serializable
data class Kept(val name: String, val part: TripJoin.Part? = null, val mine: Boolean)

/** One backup in the repository's history. [here]: made by this device. */
@kotlinx.serialization.Serializable
data class Commit(val message: String, val at: Long, val here: Boolean, val device: String = "")

/** This device's places, vehicles and settings as last seen, and when each was changed. */
@kotlinx.serialization.Serializable
private data class Stamps(val seen: Map<String, String> = emptyMap(), val at: Map<String, Long> = emptyMap())

/** The few GitHub REST calls the backup needs. */
class GithubApi(private val http: OkHttpClient, private val token: String, private val base: String = "https://api.github.com") {
    fun call(method: String, path: String, body: JsonElement? = null): JsonElement? {
        val request = Request.Builder().url(base + path)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .method(method, body?.toString()?.toRequestBody(JSON))
            .build()
        http.newCall(request).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = runCatching { Json.parseToJsonElement(text).jsonObject["message"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                // GitHub's primary and secondary rate limits: 429, or 403 with these signs.
                val limited = r.code == 429 || r.code == 403 && (
                    r.header("x-ratelimit-remaining") == "0" || r.header("retry-after") != null || msg?.contains("rate limit", ignoreCase = true) == true
                    )
                throw GithubError(r.code, msg ?: "HTTP ${r.code}", limited)
            }
            return if (text.isBlank()) null else Json.parseToJsonElement(text)
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}

/**
 * Backs up the trips to a private GitHub repository the person owns, where their devices meet: one
 * file per trip under hejje/trips/, one with the settings, tags and places (hejje/meta.json.gz) and one with
 * the saved views of Analyse (hejje/views.json.gz).
 * The device is the real copy. The database lists what changed; only that is packed and sent, and
 * crossed off once GitHub has it, so a run cut short goes on from there. GitHub keeps every earlier
 * version in the repository's history: nothing is ever forced over it.
 */
class GithubBackup(
    private val context: Context,
    http: OkHttpClient,
    private val backup: BackupManager,
    private val vault: TokenVault = KeystoreVault(),
    private val base: String = "https://api.github.com",
    private val chunk: Int = CHUNK,
    private val maxPerRun: Int = MAX_PER_RUN,
    private val paceMs: Long = PACE_MS,
    private val notifier: com.canis.hejje.notify.Notifier? = null,
) {
    data class Config(
        val repo: String = "",
        val wifiOnly: Boolean = true,
        val hasToken: Boolean = false,
        val frequency: BackupFrequency = BackupFrequency.AFTER_TRIP,
        val pull: PullFrequency = PullFrequency.OFF,
    ) {
        val on: Boolean get() = repo.isNotBlank() && hasToken
    }

    /** How the last backup (or test) went. */
    data class Status(
        val at: Long = 0, val ok: Boolean = true, val message: String = "", val trips: Int = 0,
        val pushed: Long = 0, val pulled: Long = 0,
        /** Trips new or changed on GitHub and not brought here yet, as last seen. */
        val toPull: Int = 0,
        val damaged: Int = 0,
        val kept: List<Kept> = emptyList(),
        val history: List<Commit> = emptyList(),
    )

    sealed interface Check {
        data class Ok(val repo: String, val private: Boolean) : Check
        data class Failed(val reason: Reason) : Check
    }

    enum class Reason { BAD_TOKEN, NOT_FOUND, NO_WRITE, PUBLIC, BAD_REPO, NETWORK, NO_VAULT, RATE_LIMIT, PARTIAL, NO_COPY, LIST, NEWER }

    private val prefs = context.getSharedPreferences("github-backup", Context.MODE_PRIVATE)
    // GitHub's answers must be fresh: the app's web cache would serve an old commit for a minute.
    private val http = http.newBuilder().cache(null).callTimeout(60, TimeUnit.SECONDS).build()
    private val lock = Mutex()

    private val _config = MutableStateFlow(readConfig())
    val config: StateFlow<Config> = _config
    private val _status = MutableStateFlow(readStatus())
    val status: StateFlow<Status> = _status
    private val _pending = MutableStateFlow(readPending())
    /** Deletions from another phone that wait to be confirmed here. */
    val pending: StateFlow<PendingDeletes> = _pending
    /** Trips changed or deleted here that GitHub does not have yet. */
    val toPush: Flow<Int> get() = backup.waiting
    private val baseFile = java.io.File(context.filesDir, "github-sync-base.json")
    private val stampFile = java.io.File(context.filesDir, "github-edits.json")
    private val stampLock = Mutex()

    private fun readPending(): PendingDeletes =
        prefs.getString(PENDING, null)?.let { runCatching { Json.decodeFromString(PendingDeletes.serializer(), it) }.getOrNull() } ?: PendingDeletes()

    private fun writePending(p: PendingDeletes) {
        prefs.edit { putString(PENDING, Json.encodeToString(PendingDeletes.serializer(), p)) }
        _pending.value = p
    }

    private fun readBase(): SyncBase =
        runCatching { Json.decodeFromString(SyncBase.serializer(), baseFile.readText()) }.getOrNull() ?: SyncBase()

    private fun writeBase(b: SyncBase) = writeWhole(baseFile, Json.encodeToString(SyncBase.serializer(), b))

    private fun writeWhole(file: java.io.File, text: String) {
        val tmp = java.io.File(file.path + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(file)
    }

    /** The places, vehicles and settings here, with when each was last changed: noted when they change, so also offline. */
    private suspend fun stamped(fresh: Boolean = false): BackupFile = stampLock.withLock {
        val meta = backup.meta()
        val now = SyncMeta.all(meta)
        val old = if (fresh) null else runCatching { Json.decodeFromString(Stamps.serializer(), stampFile.readText()) }.getOrNull()
        val t = System.currentTimeMillis()
        val at = if (old == null) emptyMap() else now.mapNotNull { (k, v) -> (if (old.seen[k] != null && old.seen[k] != v) t else old.at[k])?.let { k to it } }.toMap()
        if (old == null || old.seen != now) writeWhole(stampFile, Json.encodeToString(Stamps.serializer(), Stamps(now, at)))
        meta.copy(edits = at)
    }

    /** After taking over another device's edits: they were made when it says. */
    private suspend fun tookOver(from: BackupFile) = stampLock.withLock {
        val now = SyncMeta.all(backup.meta())
        val there = SyncMeta.all(from)
        val old = runCatching { Json.decodeFromString(Stamps.serializer(), stampFile.readText()) }.getOrNull() ?: Stamps()
        val at = now.mapNotNull { (k, v) -> (if (there[k] == v) from.edits[k] else old.at[k])?.let { k to it } }.toMap()
        writeWhole(stampFile, Json.encodeToString(Stamps.serializer(), Stamps(now, at)))
    }

    private fun readConfig() = Config(
        prefs.getString(REPO, "").orEmpty(), prefs.getBoolean(WIFI, true), prefs.contains(TOKEN),
        BackupFrequency.entries.getOrElse(prefs.getInt(FREQ, 0)) { BackupFrequency.AFTER_TRIP },
        PullFrequency.entries.getOrElse(prefs.getInt(PULL, 0)) { PullFrequency.OFF },
    )
    private fun readStatus() = Status(prefs.getLong(AT, 0), prefs.getBoolean(OK, true), prefs.getString(MSG, "").orEmpty(), prefs.getInt(COUNT, 0),
        prefs.getLong(PUSHED, 0), prefs.getLong(PULLED, 0), prefs.getInt(TO_PULL, 0), prefs.getInt(DAMAGED, 0), list(KEPT, Kept.serializer()), list(HISTORY, Commit.serializer()))

    private fun <T> list(key: String, s: kotlinx.serialization.KSerializer<T>): List<T> =
        prefs.getString(key, null)?.let { runCatching { Json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(s), it) }.getOrNull() }.orEmpty()

    /** The person has read what was kept. */
    fun seenKept() {
        prefs.edit { remove(KEPT) }
        _status.value = readStatus()
    }

    private fun token(): String? = prefs.getString(TOKEN, null)?.let(vault::open)

    /** Saves where to back up; a new [token] replaces the old one (null keeps it). */
    fun save(repo: String, wifiOnly: Boolean, token: String?): Reason? {
        val sealed = if (token.isNullOrBlank()) null else runCatching { vault.seal(token.trim()) }.getOrNull() ?: return Reason.NO_VAULT
        // Another repository: what was in step with the old one says nothing about it.
        if (_config.value.repo.isNotEmpty() && normalize(repo) != _config.value.repo) forget()
        prefs.edit {
            putString(REPO, normalize(repo)).putBoolean(WIFI, wifiOnly)
            if (sealed != null) putString(TOKEN, sealed)
        }
        _config.value = readConfig()
        schedulePeriodic()
        return null
    }

    /** How often to back up; the regular check follows it. */
    fun setFrequency(f: BackupFrequency) {
        prefs.edit { putInt(FREQ, f.ordinal) }
        _config.value = readConfig()
        schedulePeriodic()
    }

    /** Reads the saved settings again (screen tests set them directly). */
    internal fun reload() {
        _config.value = readConfig()
        _status.value = readStatus()
        _pending.value = readPending()
    }

    /** How often to bring changes from other phones. */
    fun setPull(f: PullFrequency) {
        prefs.edit { putInt(PULL, f.ordinal) }
        _config.value = readConfig()
        schedulePeriodic()
    }

    private fun forget() {
        prefs.edit { listOf(AT, OK, MSG, COUNT, PENDING, PUSHED, PULLED, TO_PULL, DAMAGED, KEPT, HISTORY, DELETE_OK).forEach { remove(it) } }
        baseFile.delete()
        _status.value = readStatus()
        _pending.value = readPending()
    }

    /** Turns the GitHub backup off and forgets the token (and what was in sync). */
    fun turnOff() {
        prefs.edit { remove(TOKEN).remove(REPO) }
        forget()
        _config.value = readConfig()
        _status.value = readStatus()
        _pending.value = PendingDeletes()
        runCatching {
            val wm = WorkManager.getInstance(context)
            listOf(WORK, PERIODIC, NEXT, PULL_PERIODIC).forEach { wm.cancelUniqueWork(it) }
        }
    }

    /** "https://github.com/me/hejje-backup" or "me/hejje-backup" become "me/hejje-backup". */
    fun normalize(repo: String): String = repo.trim().removePrefix("https://").removePrefix("http://").removePrefix("github.com/").removeSuffix(".git").trim('/')

    private fun api(): GithubApi? = token()?.let { GithubApi(http, it, base) }

    /** Checks that the token reaches the repository, may write to it, and that it is private. */
    suspend fun test(): Check = withContext(Dispatchers.IO) {
        val repo = _config.value.repo
        if (!repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) return@withContext Check.Failed(Reason.BAD_REPO)
        val api = api() ?: return@withContext Check.Failed(Reason.BAD_TOKEN)
        val result = try {
            val r = api.call("GET", "/repos/$repo")!!.jsonObject
            val private = r["private"]?.jsonPrimitive?.booleanOrNull == true
            val push = r["permissions"]?.jsonObject?.get("push")?.jsonPrimitive?.booleanOrNull == true
            when {
                !private -> Check.Failed(Reason.PUBLIC)
                !push -> Check.Failed(Reason.NO_WRITE)
                else -> Check.Ok(repo, true)
            }
        } catch (e: GithubError) {
            Check.Failed(if (e.code == 401) Reason.BAD_TOKEN else if (e.code == 404 || e.code == 403) Reason.NOT_FOUND else Reason.NETWORK)
        } catch (e: IOException) {
            Check.Failed(Reason.NETWORK)
        }
        record(result is Check.Ok, if (result is Check.Failed) result.reason.name else "connected", _status.value.trips, keepTime = true)
        result
    }

    /**
     * The outcome of one run: files added, changed and removed on GitHub (0, 0, 0: up to date).
     * [left]: files still to send or bring (a big first backup goes in parts, to stay within GitHub's
     * limits), of which [leftToPull] to bring. [pulled]: trips brought here from GitHub. [merged]:
     * trips edited on both sides and joined; [conflicts]: of those, with the same part edited on both.
     * [pending]: deletions from another device waiting to be confirmed. [damaged]: files that cannot be read.
     */
    data class Synced(
        val added: Int,
        val changed: Int,
        val removed: Int,
        val trips: Int,
        val left: Int = 0,
        val pulled: Int = 0,
        val pending: Int = 0,
        val conflicts: Int = 0,
        val merged: Int = 0,
        val damaged: Int = 0,
        val leftToPull: Int = 0,
        val kept: Int = 0,
        /** Trips among the files added, changed and removed. */
        val pushed: Int = 0,
    )

    /** Sends what changed here since the last run, in commits of up to [CHUNK] files. */
    suspend fun sync(): Synced = run(push = true, pull = false)

    /** Brings what changed on GitHub (other devices) since the last run. */
    suspend fun pull(): Synced = run(push = false, pull = true)

    /** Both ways: brings changes from GitHub first, then sends this device's. */
    suspend fun syncBoth(): Synced = run(push = true, pull = true)

    /** What a run did so far; kept when another device gets in between and it starts over. */
    private class Tally {
        var added = 0
        var changed = 0
        var removed = 0
        var pulled = 0
        var merged = 0
        var conflicts = 0
        var left = 0
        var leftToPull = 0
        var toPull = 0
        var damaged = 0
        var trips = 0
        var metaSent = 0
        var pushed = 0
        val kept = ArrayList<Kept>()
    }

    private suspend fun run(push: Boolean, pull: Boolean): Synced = lock.withLock {
        withContext(Dispatchers.IO) {
            val t = Tally()
            try {
                try {
                    makeSafe()
                    var tries = 0
                    while (true) {
                        try { runNow(push, pull, t); break } catch (e: Raced) { if (++tries == TRIES) throw e }
                    }
                } finally {
                    // Also of a run cut short: what was kept must be told.
                    if (t.kept.isNotEmpty()) {
                        val all = (t.kept + list(KEPT, Kept.serializer())).distinct().take(20)
                        prefs.edit { putString(KEPT, Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Kept.serializer()), all)) }
                    }
                }
                val now = System.currentTimeMillis()
                prefs.edit {
                    if (push) putLong(PUSHED, now)
                    if (pull) putLong(PULLED, now)
                    putInt(TO_PULL, t.toPull).putInt(DAMAGED, t.damaged)
                }
                record(true, if (t.left > 0) "${Reason.PARTIAL.name}:${t.left}" else "", t.trips)
                Synced(t.added, t.changed, t.removed, t.trips, t.left, t.pulled, _pending.value.count, t.conflicts, t.merged, t.damaged, t.leftToPull, t.kept.size, t.pushed)
            } catch (e: PublicRepoError) {
                record(false, Reason.PUBLIC.name, _status.value.trips)
                throw e
            } catch (e: UnsafeError) {
                record(false, e.reason.name, _status.value.trips)
                throw e
            } catch (e: GithubError) {
                record(false, reasonOf(e).name, _status.value.trips)
                throw e
            } catch (e: IOException) {
                record(false, Reason.NETWORK.name, _status.value.trips)
                throw e
            }
        }
    }

    /** Before the first sync of the version that joins edits: everything in one file on the phone, read back to check it. */
    private suspend fun makeSafe() {
        if (prefs.getBoolean(SAFE, false)) return
        if (backup.uuids().isNotEmpty()) {
            val dir = runCatching { context.getExternalFilesDir(null) }.getOrNull() ?: context.filesDir
            val ok = try { backup.safetyCopy(java.io.File(dir, SAFETY)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { false }
            if (!ok) throw UnsafeError(Reason.NO_COPY)
        }
        prefs.edit { putBoolean(SAFE, true) }
    }

    /** The safety copy goes with everything else (Delete all data). */
    fun deleteCopy() {
        listOfNotNull(runCatching { context.getExternalFilesDir(null) }.getOrNull(), context.filesDir).forEach { java.io.File(it, SAFETY).delete() }
    }

    /** The repository at one commit; [files] follows what this run sends. */
    private inner class Hub(val api: GithubApi, val repo: String, val branch: String, var head: String, var tree: String, val files: MutableMap<String, String>) {
        private var next = head

        fun blob(bytes: ByteArray): String {
            val sha = blobSha(bytes)
            val got = api.call("POST", "/repos/$repo/git/blobs", buildJsonObject { put("content", Base64.encodeToString(bytes, Base64.NO_WRAP)); put("encoding", "base64") })
            if (got?.jsonObject?.get("sha")?.jsonPrimitive?.contentOrNull != sha) throw IOException("The file did not arrive whole")
            return sha
        }

        /** A commit with [changes] (null: removed) on top of the last one; nobody sees it before [publish]. */
        fun commit(changes: Map<String, String?>, message: String) {
            tree = api.call("POST", "/repos/$repo/git/trees", buildJsonObject {
                put("base_tree", tree)
                put("tree", JsonArray(changes.map { (path, sha) ->
                    buildJsonObject { put("path", path); put("mode", "100644"); put("type", "blob"); put("sha", sha?.let(::JsonPrimitive) ?: JsonNull) }
                }))
            })!!.jsonObject["sha"]!!.jsonPrimitive.content
            next = api.call("POST", "/repos/$repo/git/commits", buildJsonObject {
                put("message", "$message\n\n$DEVICE${device()}")
                put("tree", tree)
                put("parents", buildJsonArray { add(JsonPrimitive(next)) })
            })!!.jsonObject["sha"]!!.jsonPrimitive.content
            for ((path, sha) in changes) if (sha == null) files.remove(path) else files[path] = sha
        }

        /** Never forced: when another device sent something meanwhile, GitHub refuses. */
        fun publish() {
            try {
                api.call("PATCH", "/repos/$repo/git/refs/heads/$branch", buildJsonObject { put("sha", next); put("force", false) })
            } catch (e: GithubError) {
                if (e.code == 409 || e.code == 422) throw Raced() else throw e
            }
            head = next
        }
    }

    private fun open(api: GithubApi, needPrivate: Boolean): Hub {
        val repo = _config.value.repo
        // Checked each time: a repository made public later gets nothing more.
        val branch = branchOf(api, repo, needPrivate)
        val head = headOf(api, repo, branch)
        val tree = api.call("GET", "/repos/$repo/git/commits/$head")!!.jsonObject["tree"]!!.jsonObject["sha"]!!.jsonPrimitive.content
        return Hub(api, repo, branch, head, tree, LinkedHashMap(treeOf(api, repo, tree)))
    }

    private fun download(hub: Hub, sha: String): ByteArray {
        val b = hub.api.call("GET", "/repos/${hub.repo}/git/blobs/$sha")!!.jsonObject
        val bytes = Base64.decode(b["content"]!!.jsonPrimitive.content.replace("\n", ""), Base64.DEFAULT)
        if (blobSha(bytes) != sha) throw IOException("The file did not arrive whole")
        return bytes
    }

    /** Null: damaged. */
    private fun readTrip(hub: Hub, uuid: String, sha: String): BackupTrip? =
        download(hub, sha).let { runCatching { backup.decodeTrip(it) }.getOrNull() }?.takeIf { it.uuid == uuid && it.segments.isNotEmpty() }

    private fun readMeta(hub: Hub, sha: String): BackupFile? {
        val m = download(hub, sha).let { runCatching { backup.decodeMeta(it) }.getOrNull() } ?: return null
        if (m.version > BackupFile.VERSION) throw UnsafeError(Reason.NEWER)
        return m
    }

    /** The version both had; null when GitHub no longer finds it. */
    private fun readBefore(hub: Hub, uuid: String, sha: String?): BackupTrip? = try {
        sha?.let { readTrip(hub, uuid, it) }
    } catch (e: GithubError) {
        if (e.code != 404 && e.code != 422) throw e
        null
    }

    private fun path(uuid: String) = DIR + BackupManager.TRIPS_DIR + uuid + EXT

    private fun tripsOf(files: Map<String, String>): Map<String, String> {
        val dir = DIR + BackupManager.TRIPS_DIR
        return files.filterKeys { it.startsWith(dir) && it.endsWith(EXT) }.mapKeys { it.key.removePrefix(dir).removeSuffix(EXT) }
    }

    private fun device() = android.os.Build.MODEL.orEmpty().ifBlank { "Android" }

    private fun zoneKeys(m: BackupFile) = m.zones.associate { SyncMeta.zoneKey(it) to it.name }
    private fun roadKeys(m: BackupFile) = m.roadSegments.associate { SyncMeta.roadKey(it) to it.name }
    private fun sightingKeys(m: BackupFile) = m.sightings.associate { SyncMeta.sightingKey(it) to (it.name ?: it.kind.lowercase().replace('_', ' ')) }

    private suspend fun runNow(push: Boolean, pullAsked: Boolean, t: Tally) {
        val api = api() ?: throw GithubError(401, "No token")
        val hub = open(api, needPrivate = true)
        val remote = tripsOf(hub.files)
        t.left = 0
        t.leftToPull = 0
        t.toPull = 0
        t.damaged = 0
        var base = readBase()
        // A device that was never in step with this repository gets what is there, whatever was asked:
        // connecting a new phone or a tablet shows the trips. One without trips takes the garage too.
        val first = base.files.isEmpty() && base.settings == null
        if (first) backup.startOver()
        val here = backup.uuids()
        val joining = first && here.isEmpty()
        val pull = pullAsked || first && remote.isNotEmpty()
        val known = LinkedHashMap(tripsOf(base.files))
        val skipped = HashMap(base.skipped)
        val listed = base.v > 0 || first // deletions are on the list of changes
        fun save() {
            val others = base.files.filterKeys { !it.startsWith(DIR + BackupManager.TRIPS_DIR) }
            base = base.copy(files = others + known.mapKeys { path(it.key) }, skipped = skipped, v = if (listed) 1 else 0)
            writeBase(base)
        }

        // The garage before the trips, so each trip finds its vehicle.
        val metaGone = joinMeta(hub, push, pull, joining, first, base, t) { b -> base = b; save() }
        val viewsGone = joinViews(hub, push, pull, base, t) { b -> base = b; save() }

        val changes = backup.changes().associateBy { it.uuid }
        val hereSet = here.toHashSet()
        val send = ArrayList<String>()
        val removed = ArrayList<String>()
        val waiting = LinkedHashMap<String, String>()

        // Trips that are here, newest first.
        for (uuid in here) {
            val r = remote[uuid]
            val b = known[uuid]
            var ch = changes[uuid]
            if (ch == null && b != null && b == r) continue
            if (r == null && b == null) { send += uuid; continue }
            if (ch == null && b != null && r != null && !pull) { t.toPull++; continue }
            if (ch != null && !ch.old && b == r && b != null) { send += uuid; continue }
            // Looked at: perhaps nothing changed after all.
            val mine = backup.trip(uuid)
            if (mine == null) { t.damaged++; continue }
            val l = blobSha(backup.encodeTrip(mine))
            if (l == r) {
                known[uuid] = l
                ch?.let { backup.crossOff(it) }
                continue
            }
            if (l == b && ch != null) {
                backup.crossOff(ch)
                ch = null
            }
            if (r == null) {
                // Deleted on another device: an edit made here stays, everything else is asked.
                val before = if (ch == null) null else readBefore(hub, uuid, b)
                if (before != null && TripJoin.edited(before, mine)) { known.remove(uuid); send += uuid }
                else waiting[uuid] = backup.tripTitle(uuid).orEmpty()
                continue
            }
            if (b == r) { send += uuid; continue }
            if (ch == null && b != null && !pull) { t.toPull++; continue }
            // Changed there, and perhaps here too.
            val theirs = readTrip(hub, uuid, r)
            if (theirs == null) {
                // Damaged there: the good copy goes over it, never the other way round.
                t.damaged++
                send += uuid
                continue
            }
            val alone = ch == null && b != null
            val j = TripJoin.join(mine, theirs, if (alone) mine else readBefore(hub, uuid, b))
            var now = r
            if (j.mineLost) {
                // What was edited here goes into GitHub's history before it is replaced.
                val older = hub.blob(backup.encodeTrip(mine))
                val newer = hub.blob(backup.encodeTrip(j.trip))
                hub.commit(mapOf(path(uuid) to older), "Keep the older version of 1 trip")
                hub.commit(mapOf(path(uuid) to newer), "Merge 1 trip")
                hub.publish()
                now = newer
            }
            if (!j.asMine || j.mineLost) when (backup.applyTrip(j.trip, ch ?: changes[uuid]?.takeIf { backup.change(uuid) != null })) {
                BackupManager.Applied.DONE -> {}
                else -> { t.leftToPull++; t.left++; continue } // edited this very moment: next time
            }
            known[uuid] = now
            skipped.clear()
            if (j.asTheirs || j.mineLost) backup.forgetChange(uuid) else { backup.markChanged(uuid); send += uuid }
            if (alone) t.pulled++ else t.merged++
            if (j.lost.isNotEmpty()) {
                t.conflicts++
                val name = backup.tripTitle(uuid).orEmpty()
                j.lost.forEach { t.kept += Kept(name, it, !j.mineLost) }
            }
            save()
        }

        // Trips that only GitHub has. Edited ones came first: a trip cut in two there no longer covers its second half.
        if (changes.values.any { it.deleted }) skipped.clear()
        var brought = 0
        for ((uuid, r) in remote) {
            if (uuid in hereSet) continue
            val b = known[uuid]
            val ch = changes[uuid]
            if (ch?.deleted == true || !listed && b != null) {
                if (ch == null) backup.markDeleted(uuid)
                if (b != null && r != b) {
                    if (!pull) { t.toPull++; continue }
                    val theirs = readTrip(hub, uuid, r)
                    val before = readBefore(hub, uuid, b)
                    // Edited on another device after it was deleted here: the edit stays.
                    if (theirs != null && (before == null || TripJoin.edited(before, theirs))) {
                        if (backup.applyTrip(theirs, ch) == BackupManager.Applied.DONE) { known[uuid] = r; t.pulled++; save() }
                        continue
                    }
                }
                removed += uuid
                continue
            }
            if (skipped[uuid] == r) continue
            if (!pull) { t.toPull++; continue }
            if (brought == MAX_PULL) { t.left++; t.leftToPull++; t.toPull++; continue }
            val theirs = readTrip(hub, uuid, r)
            if (theirs == null) { t.damaged++; continue }
            when (backup.applyTrip(theirs, ch)) {
                BackupManager.Applied.DONE -> { known[uuid] = r; t.pulled++ }
                BackupManager.Applied.BUSY -> {}
                else -> skipped[uuid] = r
            }
            if (++brought % 20 == 0) save()
        }
        // Gone on both sides.
        for (uuid in known.keys.filter { it !in hereSet && it !in remote }) { known.remove(uuid); backup.forgetChange(uuid) }
        for (c in changes.values) if (c.deleted && c.uuid !in remote) backup.crossOff(c)
        save()

        t.trips = backup.uuids().size
        var out = 0
        if (removed.size >= MANY || removed.size >= 3 && removed.size * 2 >= remote.size) {
            // Perhaps a mistake, or lost data: nothing leaves GitHub without a yes.
            if (!prefs.getBoolean(DELETE_OK, false)) { out = removed.size; removed.clear() }
        }
        if (push) sendTrips(hub, send, removed, known, t) { save() }
        val before = _pending.value
        val pending = metaGone.copy(trips = waiting, views = viewsGone, out = out)
        writePending(pending)
        if (pending.count > 0 && pending.copy(out = 0) != before.copy(out = 0)) notifier?.syncDeletes(pending.count)
        if (out > 0 && before.out == 0) notifier?.syncDeletesHere(out)
        if (push) prefs.edit { remove(DELETE_OK) }
        // Trips of another device came in: keep them coming, unless you chose how often.
        if (first && t.pulled > 0 && !prefs.contains(PULL)) setPull(PullFrequency.DAILY)
        history(hub)
    }

    /** Sends [send] and removes [removed], part by part. Each part is crossed off only once GitHub has it. */
    private suspend fun sendTrips(
        hub: Hub, send: List<String>, removed: List<String>, known: MutableMap<String, String>, t: Tally, save: () -> Unit,
    ) {
        val room = (maxPerRun - t.metaSent).coerceAtLeast(1)
        val now = send.take(room)
        t.left += send.size - now.size
        val pace = if (send.size > chunk) paceMs else 0L
        for ((index, part) in now.chunked(chunk).ifEmpty { listOf(emptyList()) }.withIndex()) {
            val files = LinkedHashMap<String, String?>()
            val done = ArrayList<Triple<String, String, com.canis.hejje.data.db.ChangeEntity?>>()
            var a = 0
            var c = 0
            for (uuid in part) {
                val change = backup.change(uuid) // read before the trip: an edit after this is sent next time
                val trip = backup.trip(uuid)
                if (trip == null) { if (change?.deleted != true) t.damaged++; continue }
                val bytes = backup.encodeTrip(trip)
                val sha = blobSha(bytes)
                val there = hub.files[path(uuid)]
                if (sha != there) {
                    hub.blob(bytes)
                    files[path(uuid)] = sha
                    if (there == null) a++ else c++
                    if (pace > 0) delay(pace)
                }
                done += Triple(uuid, sha, change)
            }
            val gone = if (index == 0) removed else emptyList()
            gone.forEach { files[path(it)] = null }
            if (files.isNotEmpty()) {
                fun trips(n: Int, first: Boolean) = if (first) (if (n == 1) "1 trip" else "$n trips") else "$n"
                val parts = listOf("add" to a, "edit" to c, "delete" to gone.size).filter { it.second > 0 }
                hub.commit(files, parts.withIndex().joinToString(", ") { (i, p) -> "${p.first} ${trips(p.second, i == 0)}" }.replaceFirstChar { it.uppercase() })
                hub.publish()
            }
            for ((uuid, sha, change) in done) {
                known[uuid] = sha
                change?.let { backup.crossOff(it) }
            }
            // Brought back here meanwhile (undo), it is on the list again and gets sent.
            for (uuid in gone) { known.remove(uuid); backup.change(uuid)?.takeIf { it.deleted }?.let { backup.crossOff(it) } }
            t.added += a
            t.changed += c
            t.removed += gone.size
            t.pushed += a + c + gone.size
            save()
        }
    }

    /**
     * Joins the places, saved segments, sightings, garage and settings, and sends them when that is
     * asked. What another device deleted is returned, to be confirmed.
     */
    private suspend fun joinMeta(
        hub: Hub, push: Boolean, pull: Boolean, joining: Boolean, first: Boolean, start: SyncBase, t: Tally, keep: (SyncBase) -> Unit,
    ): PendingDeletes {
        var base = start
        val metaPath = DIR + BackupManager.META_FILE
        var mine = stamped(first)
        val rsha = hub.files[metaPath]
        var rm: BackupFile? = null
        if (rsha != null && rsha != blobSha(backup.encodeMeta(mine))) {
            rm = readMeta(hub, rsha)
            // Damaged there: left alone, and nothing of it is taken over.
            if (rm == null) { t.damaged++; return PendingDeletes() }
        }
        var goneZones = emptyMap<String, String>()
        var goneRoads = emptyMap<String, String>()
        var goneSightings = emptyMap<String, String>()
        var out = mine
        if (rm != null) {
            val mi = SyncMeta.items(mine)
            val ri = SyncMeta.items(rm)
            // Deleted on one side and edited on the other: the edit stays.
            fun news(kind: String, k: String, had: Set<String>) = "$kind$k" !in mi && (k !in had || base.items["$kind$k"].let { it != null && it != ri["$kind$k"] })
            fun gone(kind: String, keys: Map<String, String>, there: Set<String>, had: Set<String>) =
                keys.filterKeys { it in had && it !in there && base.items["$kind$it"].let { b -> b == null || b == mi["$kind$it"] } }
            goneZones = gone("z:", zoneKeys(mine), zoneKeys(rm).keys, base.zones)
            goneRoads = gone("r:", roadKeys(mine), roadKeys(rm).keys, base.roads)
            goneSightings = gone("s:", sightingKeys(mine), sightingKeys(rm).keys, base.sightings)
            val newZones = rm.zones.filter { news("z:", SyncMeta.zoneKey(it), base.zones) }
            val newRoads = rm.roadSegments.filter { news("r:", SyncMeta.roadKey(it), base.roads) }
            val newSightings = rm.sightings.filter { news("s:", SyncMeta.sightingKey(it), base.sightings) }
            val edited = SyncMeta.edits(mine, rm, base.items, base.settings, joining)
            val lost = if (joining) emptyList() else SyncMeta.lost(mine, rm, edited, base.items, base.settings)
            // Waiting deletions are not sent back meanwhile.
            out = edited.copy(
                zones = edited.zones.filter { SyncMeta.zoneKey(it) !in goneZones } + newZones,
                roadSegments = edited.roadSegments.filter { SyncMeta.roadKey(it) !in goneRoads } + newRoads,
                sightings = edited.sightings.filter { SyncMeta.sightingKey(it) !in goneSightings } + newSightings,
                tags = (mine.tags + rm.tags).distinct(),
            ).let { it.copy(edits = SyncMeta.times(it, mine, rm)) }
            if (lost.any { !it.second }) {
                val older = hub.blob(backup.encodeMeta(mine))
                val newer = hub.blob(backup.encodeMeta(out))
                hub.commit(mapOf(metaPath to older), "Keep the older places and settings")
                hub.commit(mapOf(metaPath to newer), "Merge places and settings")
                hub.publish()
                t.metaSent = 1
            }
            lost.forEach { (name, kept) -> t.kept += Kept(name, null, kept) }
            if (pull) {
                val a = backup.applyEdits(mine, edited)
                if (newZones.isNotEmpty() || newRoads.isNotEmpty() || newSightings.isNotEmpty() || (rm.tags - mine.tags.toSet()).isNotEmpty()) {
                    backup.addMeta(newZones, newRoads, rm.tags, newSightings)
                }
                if (a || newZones.isNotEmpty() || newRoads.isNotEmpty() || newSightings.isNotEmpty()) tookOver(out)
                mine = stamped()
            }
        }
        var sent = false
        if (push) {
            val bytes = backup.encodeMeta(out)
            if (rm == null && rsha == null || rm != null && !SyncMeta.same(out, rm) && blobSha(bytes) != hub.files[metaPath]) {
                hub.commit(mapOf(metaPath to hub.blob(bytes)), if (rsha == null) "Add places and settings" else "Edit places and settings")
                hub.publish()
                if (rsha == null) t.added++ else t.changed++
                t.metaSent = 1
            }
            sent = true
        }
        // What both sides now have is remembered; what still differs keeps its old state, so the next
        // run still knows which side changed it.
        val theirs = if (sent) out else rm ?: if (rsha == null) null else mine
        fun merge(had: Set<String>, a: Set<String>, b: Set<String>?): Set<String> {
            if (b == null) return had
            return (had + a + b).filter { k -> (k in a && k in b) || (k in had && (k in a) != (k in b)) }.toSet()
        }
        val old = base.settings
        val settings = when {
            sent -> mine.settings
            joining -> backup.exportSettings()
            old == null -> null
            else -> SyncMeta.remember(mine.settings, theirs?.settings, old, sent = false).let { kept ->
                val garage = SyncMeta.rememberVehicles(
                    Garage.decode(mine.settings[SyncMeta.VEHICLES]).orEmpty(), Garage.decode(theirs?.settings?.get(SyncMeta.VEHICLES)), Garage.decode(old[SyncMeta.VEHICLES]).orEmpty(),
                )
                if (garage.isEmpty()) kept else kept + (SyncMeta.VEHICLES to Garage.encode(garage))
            }
        }
        base = base.copy(
            files = base.files + listOfNotNull(hub.files[metaPath]?.let { metaPath to it }),
            zones = merge(base.zones, zoneKeys(mine).keys, theirs?.let { zoneKeys(it).keys }),
            roads = merge(base.roads, roadKeys(mine).keys, theirs?.let { roadKeys(it).keys }),
            sightings = merge(base.sightings, sightingKeys(mine).keys, theirs?.let { sightingKeys(it).keys }),
            settings = settings,
            items = SyncMeta.remember(SyncMeta.items(mine), theirs?.let(SyncMeta::items), base.items, sent = sent),
        )
        keep(base)
        return PendingDeletes(zones = goneZones, roads = goneRoads, sightings = goneSightings)
    }

    /** Null: damaged, or from a newer Hejje. */
    private fun readViews(hub: Hub, sha: String): ViewsFile? =
        download(hub, sha).let { runCatching { backup.decodeViews(it) }.getOrNull() }?.takeIf { it.version <= ViewsFile.VERSION }

    /** Joins the saved views, and sends them when that is asked. What another device deleted is returned, to be confirmed. */
    private suspend fun joinViews(hub: Hub, push: Boolean, pull: Boolean, base: SyncBase, t: Tally, keep: (SyncBase) -> Unit): Map<String, String> {
        val path = DIR + BackupManager.VIEWS_FILE
        val mine = backup.views()
        val sha = hub.files[path]
        if (sha == null && mine.isEmpty()) {
            if (base.views.isNotEmpty()) keep(base.copy(views = emptyMap()))
            return emptyMap()
        }
        // Not readable: left alone. The file gone altogether is no list of deletions: what is here is sent again.
        val theirs = if (sha == null) null else (readViews(hub, sha) ?: run { t.damaged++; return emptyMap() }).views
        val j = ViewJoin(mine, theirs.orEmpty(), if (theirs == null) emptyMap() else base.views)
        var there = theirs.orEmpty()
        if (j.lost.any { !it.second }) {
            // What was edited here goes into GitHub's history before it is replaced.
            val older = hub.blob(backup.encodeViews(mine))
            val newer = hub.blob(backup.encodeViews(j.out))
            hub.commit(mapOf(path to older), "Keep the older saved views")
            hub.commit(mapOf(path to newer), "Merge saved views")
            hub.publish()
            there = j.out
            t.metaSent++
        }
        j.lost.forEach { (name, kept) -> t.kept += Kept(name, null, kept) }
        val both = j.lost.filter { !it.second }.map { it.first }.toSet()
        // Edited on both: decided now, or every run would keep the older one again.
        backup.putViews(if (pull) j.bring else j.bring.filter { v -> v.name in both && mine.any { it.uuid == v.uuid } }, mine)
        if (push && j.out.toSet() != there.toSet()) {
            hub.commit(mapOf(path to hub.blob(backup.encodeViews(j.out))), if (sha == null) "Add saved views" else "Edit saved views")
            hub.publish()
            there = j.out
            if (sha == null) t.added++ else t.changed++
            t.metaSent++
        }
        keep(base.copy(views = ViewJoin.remember(backup.views(), there, base.views)))
        return j.gone
    }

    /** The newest commits, for the page. Not worth failing for. */
    private fun history(hub: Hub) {
        val list = try {
            hub.api.call("GET", "/repos/${hub.repo}/commits?per_page=$HISTORY_ROWS")!!.jsonArray.map { it.jsonObject["commit"]!!.jsonObject }.map { c ->
                val text = c["message"]!!.jsonPrimitive.content
                val device = text.substringAfter(DEVICE, "").lineSequence().first().trim()
                Commit(text.lineSequence().first(), java.time.Instant.parse(c["committer"]!!.jsonObject["date"]!!.jsonPrimitive.content).toEpochMilli(), device == device(), device)
            }
        } catch (_: Exception) {
            return
        }
        prefs.edit { putString(HISTORY, Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Commit.serializer()), list)) }
        _status.value = readStatus()
    }

    /** What waits on GitHub, for the page: only looks, changes nothing. */
    suspend fun look() = withContext(Dispatchers.IO) {
        if (!_config.value.on || lock.isLocked) return@withContext
        try {
            val hub = open(api() ?: return@withContext, needPrivate = true)
            val base = readBase()
            val known = tripsOf(base.files)
            val deleted = backup.changes().filter { it.deleted }.map { it.uuid }.toSet()
            val n = tripsOf(hub.files).count { (uuid, sha) -> known[uuid] != sha && base.skipped[uuid] != sha && !(uuid in deleted && known[uuid] == null) }
            prefs.edit { putInt(TO_PULL, n) }
            history(hub)
            _status.value = readStatus()
        } catch (_: IOException) {
            // Offline: the page shows what was last seen.
        }
    }

    /** Deletes here what another phone deleted (after the person confirmed it). */
    suspend fun confirmDeletes() = lock.withLock {
        withContext(Dispatchers.IO) {
            val p = _pending.value
            p.trips.keys.forEach { backup.deleteTripByUuid(it); backup.forgetChange(it) }
            backup.deleteMeta(p.zones.keys, p.roads.keys, p.sightings.keys)
            backup.deleteViews(p.views.keys)
            // Gone on both sides now: out of the base too.
            val b = readBase()
            val tripsDir = DIR + BackupManager.TRIPS_DIR
            writeBase(b.copy(files = b.files - p.trips.keys.map { tripsDir + it + ".json.gz" }.toSet(), zones = b.zones - p.zones.keys, roads = b.roads - p.roads.keys, sightings = b.sightings - p.sightings.keys, views = b.views - p.views.keys))
            writePending(PendingDeletes(out = p.out))
        }
    }

    /** Keeps what another phone deleted: it is sent to GitHub again on the next backup. */
    suspend fun keepDeleted() = lock.withLock {
        withContext(Dispatchers.IO) {
            val p = _pending.value
            val b = readBase()
            val tripsDir = DIR + BackupManager.TRIPS_DIR
            // Out of the base, they count as new here and are sent again.
            writeBase(b.copy(files = b.files - p.trips.keys.map { tripsDir + it + ".json.gz" }.toSet(), zones = b.zones - p.zones.keys, roads = b.roads - p.roads.keys, sightings = b.sightings - p.sightings.keys, views = b.views - p.views.keys))
            writePending(PendingDeletes(out = p.out))
        }
        schedule()
    }

    /** Many trips deleted here at once: yes, they leave GitHub too (its history keeps them). */
    fun deleteThere() {
        prefs.edit { putBoolean(DELETE_OK, true) }
        writePending(_pending.value.copy(out = 0))
        schedule(0)
    }

    /** No: they stay on GitHub, and come back here with the next pull. */
    suspend fun bringBack() = lock.withLock {
        withContext(Dispatchers.IO) {
            backup.changes().filter { it.deleted }.forEach { backup.crossOff(it) }
            writePending(_pending.value.copy(out = 0))
        }
        scheduleNext(both = true, minutes = 0)
    }

    private fun reasonOf(e: GithubError): Reason = when {
        e.rateLimited -> Reason.RATE_LIMIT
        e.code == 401 -> Reason.BAD_TOKEN
        e.code == 404 || e.code == 403 -> Reason.NOT_FOUND
        else -> Reason.NETWORK
    }

    /** Brings back the trips (and places, tags, settings) from the backup; trips already here are skipped. */
    suspend fun restore(): ImportResult = lock.withLock {
        withContext(Dispatchers.IO) {
            val api = api() ?: throw GithubError(401, "No token")
            val hub = open(api, needPrivate = false)
            hub.files[DIR + BackupManager.META_FILE]?.let { sha -> readMeta(hub, sha)?.let { backup.restoreMeta(it) } }
            hub.files[DIR + BackupManager.VIEWS_FILE]?.let { sha -> readViews(hub, sha)?.let { backup.addViews(it.views) } }
            val here = backup.uuids().toHashSet()
            var sum = ImportResult()
            for ((uuid, sha) in tripsOf(hub.files)) {
                sum += if (uuid in here) ImportResult(duplicates = 1) else readTrip(hub, uuid, sha)?.let { backup.restoreTrip(it) } ?: ImportResult(failed = 1)
            }
            sum
        }
    }

    private fun branchOf(api: GithubApi, repo: String, needPrivate: Boolean = false): String {
        val r = api.call("GET", "/repos/$repo")!!.jsonObject
        if (needPrivate && r["private"]?.jsonPrimitive?.booleanOrNull != true) throw PublicRepoError()
        return r["default_branch"]?.jsonPrimitive?.contentOrNull ?: "main"
    }

    /** The newest commit of [branch]; a new, empty repository first gets a README so there is one. */
    private fun headOf(api: GithubApi, repo: String, branch: String): String = try {
        api.call("GET", "/repos/$repo/git/ref/heads/$branch")!!.jsonObject["object"]!!.jsonObject["sha"]!!.jsonPrimitive.content
    } catch (e: GithubError) {
        if (e.code != 404 && e.code != 409) throw e
        api.call("PUT", "/repos/$repo/contents/README.md", buildJsonObject {
            put("message", "Hejje backup")
            put("content", Base64.encodeToString(README.toByteArray(), Base64.NO_WRAP))
            put("branch", branch)
        })!!.jsonObject["commit"]!!.jsonObject["sha"]!!.jsonPrimitive.content
    }

    /** Every file in the tree: path to blob sha. GitHub cuts a very long list short: then folder by folder. */
    private fun treeOf(api: GithubApi, repo: String, tree: String): Map<String, String> {
        fun read(sha: String, all: Boolean) = api.call("GET", "/repos/$repo/git/trees/$sha" + if (all) "?recursive=1" else "")!!.jsonObject
        fun cut(o: JsonObject) = o["truncated"]?.jsonPrimitive?.booleanOrNull == true
        val out = LinkedHashMap<String, String>()
        fun take(o: JsonObject, at: String): List<Pair<String, String>> = o["tree"]!!.jsonArray.map { it.jsonObject }.mapNotNull {
            val path = at + it["path"]!!.jsonPrimitive.content
            val sha = it["sha"]!!.jsonPrimitive.content
            when (it["type"]?.jsonPrimitive?.content) { "blob" -> { out[path] = sha; null } "tree" -> path to sha; else -> null }
        }
        val whole = read(tree, true)
        if (!cut(whole)) { take(whole, ""); return out }
        val folders = ArrayDeque(listOf("" to tree))
        while (folders.isNotEmpty()) {
            val (path, sha) = folders.removeFirst()
            val part = read(sha, false)
            // Never taken for a list of what is missing.
            if (cut(part)) throw UnsafeError(Reason.LIST)
            folders += take(part, if (path.isEmpty()) "" else "$path/").filter { (p, _) -> DIR.startsWith("$p/") || p.startsWith(DIR) }
        }
        return out
    }

    private fun record(ok: Boolean, message: String, trips: Int, keepTime: Boolean = false) {
        val at = if (keepTime) prefs.getLong(AT, 0) else System.currentTimeMillis()
        prefs.edit { putLong(AT, at).putBoolean(OK, ok).putString(MSG, message).putInt(COUNT, trips) }
        _status.value = readStatus()
    }

    private fun network(c: Config) = Constraints.Builder().setRequiredNetworkType(if (c.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build()

    /**
     * The regular runs: sending daily, weekly or monthly as chosen (daily after each trip too, a
     * safety net for a backup missed while offline), and bringing changes as chosen.
     */
    fun schedulePeriodic() = runCatching {
        val c = _config.value
        val wm = WorkManager.getInstance(context)
        if (!c.on || c.frequency == BackupFrequency.MANUAL) {
            wm.cancelUniqueWork(PERIODIC)
        } else {
            val days = when (c.frequency) { BackupFrequency.WEEKLY -> 7L; BackupFrequency.MONTHLY -> 30L; else -> 1L }
            wm.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<GithubBackupWorker>(days, TimeUnit.DAYS).setConstraints(network(c))
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES).build(),
            )
        }
        if (!c.on || c.pull == PullFrequency.OFF) {
            wm.cancelUniqueWork(PULL_PERIODIC)
        } else {
            val days = when (c.pull) { PullFrequency.WEEKLY -> 7L; PullFrequency.MONTHLY -> 30L; else -> 1L }
            wm.enqueueUniquePeriodicWork(
                PULL_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<GithubBackupWorker>(days, TimeUnit.DAYS).setConstraints(network(c))
                    .setInputData(androidx.work.workDataOf(MODE to MODE_PULL))
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES).build(),
            )
        }
    }

    /** Backs up after a change, when backing up after each trip (repeated changes make one backup). */
    fun onChange() {
        if (_config.value.frequency == BackupFrequency.AFTER_TRIP) schedule()
    }

    /**
     * The next part of a big backup, in an hour (GitHub's hourly limit). Queued after the one
     * running now, so a run may call it for the part after its own.
     */
    fun scheduleNext(both: Boolean = false, minutes: Long = NEXT_PART_MIN) = runCatching {
        val c = _config.value
        if (!c.on) return@runCatching
        val request = OneTimeWorkRequestBuilder<GithubBackupWorker>().setConstraints(network(c))
            .setInitialDelay(minutes, TimeUnit.MINUTES)
            .setInputData(androidx.work.workDataOf(MODE to if (both) MODE_BOTH else ""))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniqueWork(NEXT, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    @Volatile private var dueAt = 0L

    /**
     * Backs up a minute from now (on Wi-Fi only, if so chosen); repeated calls make one backup, and
     * never push it further away. A run that is going on finishes first.
     */
    fun schedule(delayMinutes: Long = 1) = runCatching {
        val c = _config.value
        if (!c.on) return@runCatching
        val now = System.currentTimeMillis()
        val running = lock.isLocked
        if (delayMinutes > 0 && !running && dueAt in now..now + delayMinutes * 60_000) return@runCatching
        dueAt = now + delayMinutes * 60_000
        val request = OneTimeWorkRequestBuilder<GithubBackupWorker>()
            .setConstraints(network(c))
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, if (running) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE, request)
    }

    /**
     * Backs up whenever a trip is saved, edited (its vehicle too) or deleted, or the segments,
     * places or other backed-up settings ([others]) change, when backing up after each trip.
     */
    fun watch(
        scope: CoroutineScope,
        trips: Flow<List<TripWithTags>>,
        roadSegments: Flow<List<Any>> = kotlinx.coroutines.flow.emptyFlow(),
        others: List<Flow<Any?>> = emptyList(),
    ) {
        scope.launch { roadSegments.distinctUntilChanged().drop(1).collect { changedMeta() } }
        for (flow in others) scope.launch { flow.distinctUntilChanged().drop(1).collect { changedMeta() } }
        scope.launch {
            trips.map { list ->
                list.map {
                    val t = it.trip
                    listOf(t.uuid, t.startTime, t.endTime, t.distanceM, t.note, t.startPlace, t.endPlace, t.vehicleId, t.passenger, it.tags.map { g -> g.name })
                }
            }.distinctUntilChanged().drop(1).collect { onChange() }
        }
    }

    private suspend fun changedMeta() {
        // When it was changed is noted at once: also while offline, and with only a weekly backup.
        if (_config.value.on) runCatching { withContext(Dispatchers.IO) { stamped() } }
        onChange()
    }

    companion object {
        const val WORK = "github-backup"
        const val PERIODIC = "github-backup-periodic"
        const val NEXT = "github-backup-next"
        const val PULL_PERIODIC = "github-pull-periodic"
        /** The worker's input: what to do. */
        const val MODE = "mode"
        const val MODE_PULL = "pull"
        const val MODE_BOTH = "both"
        const val NEXT_PART_MIN = 60L
        /** Files per commit, files per run, and the pause between files of a big backup. */
        const val CHUNK = 40
        const val MAX_PER_RUN = 200
        const val PACE_MS = 800L
        /** Trips brought in one run, and how often to try when another device sends at the same time. */
        const val MAX_PULL = 1000
        const val TRIES = 4
        /** So many trips deleted at once are asked about before they leave GitHub. */
        const val MANY = 10
        /** The backup made before the first sync of the version that joins edits. */
        const val SAFETY = "hejje-before-sync-1.45.hejje"
        /** Everything Hejje writes sits in this folder of the repository. */
        const val DIR = "hejje/"
        private const val REPO = "repo"
        private const val WIFI = "wifi"
        private const val TOKEN = "token"
        private const val AT = "at"
        private const val OK = "ok"
        private const val MSG = "msg"
        private const val COUNT = "count"
        private const val FREQ = "freq"
        private const val PULL = "pull"
        private const val PENDING = "pending"
        private const val PUSHED = "pushed"
        private const val PULLED = "pulled"
        private const val TO_PULL = "toPull"
        private const val DAMAGED = "damaged"
        private const val KEPT = "kept"
        private const val HISTORY = "history"
        private const val DELETE_OK = "deleteOk"
        private const val SAFE = "safe"
        private const val EXT = ".json.gz"
        /** The last line of a commit's message. */
        private const val DEVICE = "Device: "
        private const val HISTORY_ROWS = 3
        private val README = """
            # Hejje backup

            Trips backed up by the Hejje Guruthu app: one file per trip in `hejje/trips/`, and the
            settings, tags and places in `hejje/meta.json.gz`, and the pinned queries of Ask Engine in
            `hejje/views.json.gz`. To bring them back, use Settings → GitHub backup → Restore from
            GitHub in the app.

            These files contain where and when you drove. Keep this repository private.
        """.trimIndent() + "\n"

        /** The id GitHub gives a file with these bytes (git's blob hash), to tell which files changed. */
        fun blobSha(bytes: ByteArray): String {
            val md = MessageDigest.getInstance("SHA-1")
            md.update("blob ${bytes.size}\u0000".toByteArray())
            md.update(bytes)
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * Runs a GitHub backup; tries again later when the network or GitHub fails, and tells the person
 * when it cannot go on by itself (the token expired, the repository is gone or became public).
 */
class GithubBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val github = (applicationContext as HejjeApp).container.github
        if (!github.config.value.on) return Result.success()
        val notifier = (applicationContext as HejjeApp).container.notifier
        return try {
            val mode = inputData.getString(GithubBackup.MODE)
            val done = if (mode == GithubBackup.MODE_PULL) github.pull() else if (mode == GithubBackup.MODE_BOTH) github.syncBoth() else github.sync()
            // The rest of a big first backup, after GitHub's hourly limit has room again.
            if (done.left > 0) github.scheduleNext(both = done.leftToPull > 0)
            if (done.kept > 0) notifier.syncMerged(done.kept)
            notifier.cancel(com.canis.hejje.notify.Notifier.ID_BACKUP)
            Result.success()
        } catch (e: PublicRepoError) {
            notifier.backupFailed(GithubBackup.Reason.PUBLIC)
            Result.failure()
        } catch (e: GithubError) {
            when {
                // Not a fault: carry on in an hour.
                e.rateLimited -> { github.scheduleNext(both = inputData.getString(GithubBackup.MODE).orEmpty().isNotEmpty()); Result.success() }
                e.code == 401 || e.code == 403 || e.code == 404 -> {
                    notifier.backupFailed(if (e.code == 401) GithubBackup.Reason.BAD_TOKEN else GithubBackup.Reason.NOT_FOUND)
                    Result.failure()
                }
                else -> Result.retry()
            }
        } catch (e: IOException) {
            Result.retry()
        }
    }
}
