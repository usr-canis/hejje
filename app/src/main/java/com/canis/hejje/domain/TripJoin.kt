package com.canis.hejje.domain

import com.canis.hejje.domain.roads.RoadSnap

/**
 * Joins two versions of one trip, edited on two devices since the version both had. Different parts
 * edited: both stay. The same part edited on both: the newest edit stays.
 */
object TripJoin {
    enum class Part { DRIVE, NOTE, VEHICLE }

    /** [lost]: parts edited on both sides. [mineLost]: for one of them the other device's was kept. */
    class Joined(val trip: BackupTrip, val lost: List<Part>, val mineLost: Boolean, val asMine: Boolean, val asTheirs: Boolean)

    private fun rest(t: BackupTrip) = listOf(t.note, t.startPlace, t.endPlace, t.tags.toSet(), t.vehicleId, t.passenger, t.editedAt, t.raw.map { it.key })

    private fun drive(t: BackupTrip): String = t.segments.joinToString("|") { s ->
        val gps = RoadSnap.gps(Segment(s.start, s.end, s.data))
        "${s.start}-${s.end}:" + HejjeJson.encodeToString(SegmentData.serializer(), gps.data)
    }

    /** Whether you edited it between [before] and [now]: road matching and place names are no edits. */
    fun edited(before: BackupTrip, now: BackupTrip): Boolean =
        before.editedAt != now.editedAt || before.note != now.note || before.tags.toSet() != now.tags.toSet() ||
            before.vehicleId != now.vehicleId || before.passenger != now.passenger || drive(before) != drive(now)

    fun join(mine: BackupTrip, theirs: BackupTrip, base: BackupTrip?): Joined {
        val lost = ArrayList<Part>()
        var mineLost = false
        // An older Hejje does not know when an edit was made, and may have put its own old copy over a
        // newer one: what differs there is not taken over what is known to be newer here.
        val fromOlder = theirs.editedAt == 0L && mine.editedAt > 0L
        val theirsNewer = theirs.editedAt > mine.editedAt
        fun <T> pick(part: Part, get: (BackupTrip) -> T, blank: (T) -> Boolean = { false }): T {
            val m = get(mine)
            val t = get(theirs)
            if (m == t) return m
            if (base != null) {
                val b = get(base)
                if (t == b) return m
                if (m == b && !fromOlder) return t
            } else if (blank(t)) return m else if (blank(m)) return t
            lost += part
            if (theirsNewer) mineLost = true
            return if (theirsNewer) t else m
        }
        // The same drive may be matched to the roads differently on two devices: that is no edit.
        // Matched equally well, GitHub's stays: two devices never send their own back and forth.
        val m = drive(mine)
        val t = drive(theirs)
        val b = base?.let { if (it === mine) m else drive(it) }
        val same = m == t
        val segments = if (same) {
            if (fit(mine) > fit(theirs)) mine.segments else theirs.segments
        } else if (pick(Part.DRIVE, { if (it === mine) m else if (it === theirs) t else b }) == m) mine.segments else theirs.segments
        val vehicle = pick(Part.VEHICLE, { it.vehicleId to it.passenger })
        fun place(get: (BackupTrip) -> String?): String? {
            val m = get(mine)
            val t = get(theirs)
            return if (m == null || t != null && base != null && m == get(base)) t else m
        }
        val had = base?.tags.orEmpty().toSet()
        val tags = (mine.tags.filter { it in theirs.tags || it !in had || fromOlder } + theirs.tags.filter { it !in mine.tags && (it !in had) }).distinct()
        val trip = BackupTrip(
            mine.uuid, pick(Part.NOTE, { it.note }) { it.isBlank() }, place { it.startPlace }, place { it.endPlace }, tags, segments, vehicle.first, vehicle.second,
            maxOf(mine.editedAt, theirs.editedAt), raw(mine, theirs, base),
        )
        return Joined(
            trip, lost, mineLost,
            asMine = segments === mine.segments && rest(trip) == rest(mine),
            asTheirs = (same && fit(mine) <= fit(theirs) || segments === theirs.segments) && rest(trip) == rest(theirs),
        )
    }

    private fun fit(t: BackupTrip) = t.segments.minOfOrNull { it.data.roads?.ver ?: 0 } ?: 0

    /** What was recorded is never given up: a side without it lost it, or never had it. */
    private fun raw(mine: BackupTrip, theirs: BackupTrip, base: BackupTrip?): List<TripRaw> {
        fun keys(t: BackupTrip?) = t?.raw.orEmpty().map { it.key }.toSet()
        val m = keys(mine)
        val t = keys(theirs)
        val b = keys(base)
        return when {
            m == t || t.isEmpty() || base != null && t == b -> mine.raw
            m.isEmpty() || base != null && m == b -> theirs.raw
            else -> (mine.raw + theirs.raw.filter { it.key !in m }).sortedBy { it.start }
        }
    }
}
