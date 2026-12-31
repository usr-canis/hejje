package com.canis.hejje.data

import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.HejjeJson
import com.canis.hejje.domain.SegmentFinder
import com.canis.hejje.domain.StretchSummary
import com.canis.hejje.domain.Stretches
import java.io.File
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** A segment between two points and what the drives through it say. */
@Serializable
class SegmentFigures(val aLat: Double, val aLon: Double, val bLat: Double, val bLon: Double, val drives: Int, val typicalMs: Long? = null, val bestMs: Long? = null, val distanceM: Double? = null) {
    val points get() = doubleArrayOf(aLat, aLon, bLat, bLon)
    fun between(p: DoubleArray) = points.contentEquals(p)
    /** Where the other one is, more or less. */
    fun near(p: DoubleArray) = Geo.distance(aLat, aLon, p[0], p[1]) <= SegmentFinder.SAME_END_M && Geo.distance(bLat, bLon, p[2], p[3]) <= SegmentFinder.SAME_END_M
}

/**
 * The figures of the saved segments and those found in the drives. All drives are read for them, which takes long: they are kept in [file] and
 * worked out again only when a drive came, went or changed. Only a copy, made again whenever it is missing, damaged or from another version.
 */
class SegmentBook(private val trips: TripRepository, private val file: File) {
    /** For one choice of drives ([who]): what was worked out, and [of] what. */
    @Serializable
    private class Page(val who: String, val savedOf: Long = 0, val saved: List<SegmentFigures> = emptyList(), val foundOf: Long = 0, val found: List<SegmentFigures> = emptyList())
    @Serializable
    private class Kept(val version: Int, val pages: List<Page> = emptyList())

    /** [now]: whether they are of the drives as they are, or of those there were the last time. */
    class Seen(val rows: List<SegmentFigures>, val now: Boolean)

    private val lock = Mutex()
    private var kept: Kept? = null
    /** Another number once everything was deleted: what is still being worked out then is not kept. */
    @Volatile private var round = 0

    private suspend fun kept(): Kept = kept ?: withContext(Dispatchers.IO) {
        try {
            if (file.exists()) HejjeJson.decodeFromString(Kept.serializer(), file.readText()).takeIf { it.version == VERSION } else null
        } catch (_: IOException) { null } catch (_: RuntimeException) { file.delete(); null }
    }.let { it ?: Kept(VERSION) }.also { kept = it }

    private suspend fun page(who: String) = lock.withLock { kept().pages.firstOrNull { it.who == who } ?: Page(who) }

    private suspend fun change(who: String, since: Int, how: (Page) -> Page) = lock.withLock {
        if (since != round) return@withLock
        val (mine, others) = kept().pages.partition { it.who == who }
        val new = Kept(VERSION, (listOf(how(mine.firstOrNull() ?: Page(who))) + others).take(PAGES))
        kept = new
        withContext(Dispatchers.IO) { file.replaceWith(HejjeJson.encodeToString(Kept.serializer(), new).toByteArray()) }
    }

    /** Another number once any of the drives in [ids], a segment in [saved] or the time zone is another. */
    private suspend fun state(ids: Set<Long>, saved: List<DoubleArray>): Long {
        val pieces = trips.pieces()
        return ids.sumOf { (it * 1_000_003 + (pieces[it] ?: 0)) * -7046029254386353131L } + 31 * saved.map { it.asList() }.hashCode() + ZoneId.systemDefault().id.hashCode()
    }

    /** The figures of [saved] from the drives in [ids]; first those of the last time, where all of them are known. */
    suspend fun saved(who: String, ids: Set<Long>, saved: List<DoubleArray>, show: suspend (Seen) -> Unit) {
        val since = round
        val of = state(ids, saved)
        val was = page(who)
        val rows = saved.mapNotNull { p -> was.saved.firstOrNull { it.between(p) } }
        val now = was.savedOf == of && rows.size == saved.size
        if (rows.size == saved.size) show(Seen(rows, now))
        if (now) return
        val tracks = trips.tracks().filter { it.tripId in ids }
        val new = saved.map { p -> figures(p, Stretches.summarize(Stretches.find(p[0], p[1], p[2], p[3], tracks))) }
        change(who, since) { Page(who, of, new, it.foundOf, it.found) }
        show(Seen(new, true))
    }

    /** The segments driven most by the drives in [ids], but for those near one in [saved]; first those of the last time. */
    suspend fun found(who: String, ids: Set<Long>, saved: List<DoubleArray>, show: suspend (Seen) -> Unit) {
        val since = round
        val of = state(ids, saved)
        val was = page(who)
        val now = was.foundOf == of
        if (now || was.found.isNotEmpty()) show(Seen(was.found.filter { f -> saved.none(f::near) }, now))
        if (now) return
        val tracks = trips.tracks().filter { it.tripId in ids }
        val new = SegmentFinder.find(tracks, saved).map { figures(doubleArrayOf(it.aLat, it.aLon, it.bLat, it.bLon), it.summary) }
        change(who, since) { Page(who, it.savedOf, it.saved, of, new) }
        show(Seen(new, true))
    }

    private fun figures(p: DoubleArray, s: StretchSummary?) = SegmentFigures(p[0], p[1], p[2], p[3], s?.passes?.size ?: 0, s?.typicalMs, s?.fastest?.durationMs, s?.distanceM)

    suspend fun delete() = lock.withLock { round++; kept = null; withContext(Dispatchers.IO) { file.delete() }; Unit }

    private companion object {
        /** To be raised when [SegmentFinder] or [Stretches] come to another result. */
        const val VERSION = 1
        /** Your vehicles together, each alone and as a passenger: more than anybody looks at. */
        const val PAGES = 12
    }
}
