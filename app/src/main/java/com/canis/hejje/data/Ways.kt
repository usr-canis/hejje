package com.canis.hejje.data

import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.Course
import com.canis.hejje.domain.Coverage
import com.canis.hejje.domain.Went
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Writes a file that is there in full or not at all. What is kept so can be worked out again: a full phone is no reason to stop. */
internal fun File.replaceWith(bytes: ByteArray) {
    val tmp = File(parentFile, "$name.tmp")
    try {
        parentFile?.mkdirs()
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(this)) { delete(); tmp.renameTo(this) }
    } catch (_: IOException) { tmp.delete() }
}

/**
 * The way each trip went, and whether a good part of it is missing. That takes reading all that was recorded, so it is done once for a trip and
 * kept in [file] while the trip stays as it is. Only a copy: made again whenever it is missing, damaged or from another version.
 */
class Ways(private val trips: TripRepository, private val file: File) {
    private class Known(val key: LongArray, val went: Went)

    private val lock = Mutex()
    private var read = false
    private val known = ConcurrentHashMap<Long, Known>()
    @Volatile private var news = false
    /** Another number once everything was deleted: what is still being read then is not kept. */
    @Volatile private var round = 0

    /** The ways as the trips are at this moment. */
    suspend fun now(): Look {
        lock.withLock { if (!read) { withContext(Dispatchers.IO) { load() }; read = true } }
        return Look(trips.pieces())
    }

    inner class Look internal constructor(private val pieces: Map<Long, Long>) {
        private val broken = ConcurrentHashMap.newKeySet<Long>()
        private val since = round

        /** Trips whose recording cannot be read: nobody knows which way they went. */
        val unreadable: Set<Long> get() = broken

        /** Another cut, another piece of recording or an edit makes it another trip. */
        fun key(t: TripEntity) = longArrayOf(t.startTime, t.endTime, t.distanceM.toRawBits(), t.editedAt, pieces[t.id] ?: 0)

        private fun has(t: TripEntity) = known[t.id]?.key?.contentEquals(key(t)) == true

        suspend fun of(t: TripEntity): Went {
            known[t.id]?.let { if (it.key.contentEquals(key(t))) return it.went }
            val went = try {
                val segments = trips.segments(t.id)
                withContext(Dispatchers.Default) {
                    val raw = try { trips.raw(t.id) } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                    Went(Course.of(segments), segments.isNotEmpty() && Coverage.of(segments, raw).patchy)
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { broken += t.id; return Went(Course.of(emptyList()), patchy = true) }
            if (since == round) { known[t.id] = Known(key(t), went); news = true }
            return went
        }

        /**
         * Reads those of [all] that are not known yet, a few at once; long ones one by one, for each takes much memory.
         * The first time it is all of them: it keeps them on the way, so that closing the app costs little.
         */
        suspend fun ahead(all: Collection<TripEntity>) {
            val (short, long) = all.filterNot(::has).partition { it.driveMs < LONG_MS }
            for (some in short.chunked(KEEP_EVERY)) {
                coroutineScope { val few = Dispatchers.Default.limitedParallelism(AT_ONCE); some.forEach { launch(few) { of(it) } } }
                if (some.size == KEEP_EVERY) lock.withLock { write() }
            }
            long.forEach { of(it) }
        }

        /** Keeps what was read, for the next time the app is started; of trips that are gone nothing stays. */
        suspend fun keep(there: Set<Long>) = lock.withLock {
            if (since == round && known.keys.retainAll(there)) news = true
            write()
        }

        private suspend fun write() { if (since == round && news) { news = false; withContext(Dispatchers.IO) { save() } } }
    }

    suspend fun delete() = lock.withLock { round++; known.clear(); news = false; withContext(Dispatchers.IO) { file.delete() }; Unit }

    private fun load() {
        try {
            if (!file.exists()) return
            val b = ByteBuffer.wrap(file.readBytes())
            val end = b.capacity() - Long.SIZE_BYTES
            if (end < 0 || CRC32().apply { update(b.array(), 0, end) }.value != b.getLong(end) || b.getInt() != VERSION) { file.delete(); return }
            repeat(b.getInt()) {
                val id = b.getLong()
                val key = LongArray(KEYS) { b.getLong() }
                val patchy = b.get() == 1.toByte()
                known[id] = Known(key, Went(Course.read(b), patchy))
            }
        } catch (_: IOException) {
        } catch (_: RuntimeException) { known.clear(); file.delete() }
    }

    private fun save() {
        val all = known.toMap()
        val b = ByteBuffer.allocate(2 * Int.SIZE_BYTES + Long.SIZE_BYTES + all.values.sumOf { (KEYS + 1) * Long.SIZE_BYTES + 1 + it.went.course.bytes })
        b.putInt(VERSION).putInt(all.size)
        for ((id, k) in all) {
            b.putLong(id)
            k.key.forEach(b::putLong)
            b.put(if (k.went.patchy) 1 else 0)
            k.went.course.write(b)
        }
        b.putLong(CRC32().apply { update(b.array(), 0, b.position()) }.value)
        file.replaceWith(b.array())
    }

    private companion object {
        /** To be raised when [Course.of] or [Coverage.patchy] come to another result. */
        const val VERSION = 1
        const val KEYS = 5
        const val AT_ONCE = 3
        const val KEEP_EVERY = 150
        const val LONG_MS = 2 * 3_600_000L
    }
}
