package com.canis.hejje.domain

import kotlinx.serialization.KSerializer

/**
 * Joins the garage, settings, places, saved segments and sightings of two devices that sync through
 * one repository. Each value is compared with what this device had at the last sync: whoever changed
 * it is right, and the newest edit when both did. A device joining with nothing of its
 * own takes what is there, so its empty garage never replaces the real one.
 */
object SyncMeta {
    const val VEHICLES = "vehicles"

    /**
     * Changed on both sides, the newest edit ([mineAt], [theirsAt]) stays. An edit time here and none
     * there: an older Hejje put its own old copy back, so what is here stays.
     */
    fun <T : Any> pick(mine: T?, theirs: T?, base: T?, joining: Boolean = false, mineAt: Long = 0, theirsAt: Long = 0): T? = when {
        theirs == null || mine == theirs -> mine
        mine == null -> theirs
        base == null -> if (joining || theirsAt > mineAt) theirs else mine
        mine == base -> if (theirsAt == 0L && mineAt > 0L) mine else theirs
        theirs == base -> mine
        else -> if (theirsAt > mineAt) theirs else mine
    }

    /** When something was last changed, by key: v: vehicle, o: another setting, and the keys of [items]. */
    class Times(val mine: Map<String, Long> = emptyMap(), val theirs: Map<String, Long> = emptyMap())

    fun vehicles(mine: List<Vehicle>, theirs: List<Vehicle>, base: List<Vehicle>?, joining: Boolean, at: Times = Times()): List<Vehicle> {
        val m = mine.associateBy { it.id }
        val t = theirs.associateBy { it.id }
        val b = base.orEmpty().associateBy { it.id }
        return (m.keys + t.keys).mapNotNull { id ->
            when {
                // Removed here since the last sync.
                id !in m && id in b -> t[id]?.takeIf { it != b[id] } // changed there meanwhile: it stays
                // A garage nobody filled in says nothing about the first vehicle.
                joining && t[id] == Vehicle.DEFAULT && m[id] != null -> m[id]
                else -> pick(m[id], t[id], b[id], joining, at.mine["v:$id"] ?: 0, at.theirs["v:$id"] ?: 0)
            }
        }.ifEmpty { mine }
    }

    fun settings(mine: Map<String, String>, theirs: Map<String, String>, base: Map<String, String>?, joining: Boolean, at: Times = Times()): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (k in mine.keys + theirs.keys) {
            // Each device's own look: an older Hejje without edit times is right about its own changes too.
            val there = at.theirs["o:$k"] ?: 0
            pick(mine[k], theirs[k], base?.get(k), joining, if (there == 0L) 0 else at.mine["o:$k"] ?: 0, there)?.let { out[k] = it }
        }
        val a = Garage.decode(mine[VEHICLES])
        val b = Garage.decode(theirs[VEHICLES])
        if (a != null && b != null) out[VEHICLES] = Garage.encode(vehicles(a, b, Garage.decode(base?.get(VEHICLES)), joining, at))
        return out
    }

    /** What to remember of [mine] after a run: all of it once [sent]; else only what is not waiting to be sent. */
    fun remember(mine: Map<String, String>, theirs: Map<String, String>?, base: Map<String, String>, sent: Boolean): Map<String, String> =
        if (sent) mine
        else (mine.keys + base.keys).mapNotNull { k -> (if (mine[k] != null && mine[k] == theirs?.get(k)) mine[k] else base[k])?.let { k to it } }.toMap()

    fun rememberVehicles(mine: List<Vehicle>, theirs: List<Vehicle>?, base: List<Vehicle>): List<Vehicle> {
        val m = mine.associateBy { it.id }
        val t = theirs.orEmpty().associateBy { it.id }
        val b = base.associateBy { it.id }
        return (m.keys + b.keys).mapNotNull { id -> if (m[id] != null && m[id] == t[id]) m[id] else b[id] }
    }

    fun zoneKey(z: BackupZone) = "${z.lat},${z.lon},${z.radiusM}"
    fun roadKey(r: BackupRoadSegment) = "${r.aLat},${r.aLon},${r.bLat},${r.bLon}"
    fun sightingKey(s: BackupSighting) = s.createdAt.toString()

    private fun <T> text(s: KSerializer<T>, v: T) = HejjeJson.encodeToString(s, v)

    /** Every place, saved segment and sighting by its key, with all that can be edited in it. */
    fun items(f: BackupFile): Map<String, String> =
        f.zones.associate { "z:" + zoneKey(it) to text(BackupZone.serializer(), it) } +
            f.roadSegments.associate { "r:" + roadKey(it) to text(BackupRoadSegment.serializer(), it) } +
            f.sightings.associate { "s:" + sightingKey(it) to text(BackupSighting.serializer(), it) }

    /** [mine], with the edits the other device made to the places, segments and sightings both have, and to the garage and settings. */
    fun edits(mine: BackupFile, theirs: BackupFile, baseItems: Map<String, String>, baseSettings: Map<String, String>?, joining: Boolean): BackupFile {
        val m = items(mine)
        val t = items(theirs)
        val at = Times(mine.edits, theirs.edits)
        fun <T> join(s: KSerializer<T>, key: String, v: T): T = pick(m[key], t[key], baseItems[key], joining, at.mine[key] ?: 0, at.theirs[key] ?: 0)?.takeIf { it != m[key] }?.let { HejjeJson.decodeFromString(s, it) } ?: v
        return mine.copy(
            zones = mine.zones.map { join(BackupZone.serializer(), "z:" + zoneKey(it), it) },
            roadSegments = mine.roadSegments.map { join(BackupRoadSegment.serializer(), "r:" + roadKey(it), it) },
            sightings = mine.sightings.map { join(BackupSighting.serializer(), "s:" + sightingKey(it), it) },
            settings = settings(mine.settings, theirs.settings, baseSettings, joining, at),
        ).let { it.copy(edits = times(it, mine, theirs)) }
    }

    /** Everything that can be edited, by key: places, saved segments, sightings, vehicles and settings. */
    fun all(f: BackupFile): Map<String, String> =
        items(f) + Garage.decode(f.settings[VEHICLES]).orEmpty().associate { "v:${it.id}" to Garage.encode(listOf(it)) } +
            f.settings.filterKeys { it != VEHICLES }.mapKeys { "o:" + it.key }

    /** When each thing in [f] was last changed, taken from the side it came from. */
    fun times(f: BackupFile, mine: BackupFile, theirs: BackupFile): Map<String, Long> {
        val m = all(mine)
        val t = all(theirs)
        return all(f).mapNotNull { (k, v) ->
            maxOf(if (m[k] == v) mine.edits[k] ?: 0 else 0, if (t[k] == v) theirs.edits[k] ?: 0 else 0).takeIf { it > 0 }?.let { k to it }
        }.toMap()
    }

    /** What was edited on both sides, by name, and whether mine stayed. The look and units of each device are left out. */
    fun lost(mine: BackupFile, theirs: BackupFile, joined: BackupFile, baseItems: Map<String, String>, baseSettings: Map<String, String>?): List<Pair<String, Boolean>> {
        val m = all(mine)
        val t = all(theirs)
        val j = all(joined)
        val b = baseItems + Garage.decode(baseSettings?.get(VEHICLES)).orEmpty().associate { "v:${it.id}" to Garage.encode(listOf(it)) }
        val names = joined.zones.associate { "z:" + zoneKey(it) to it.name } + joined.roadSegments.associate { "r:" + roadKey(it) to it.name } +
            joined.sightings.associate { "s:" + sightingKey(it) to (it.name ?: it.kind.lowercase().replace('_', ' ')) } +
            Garage.decode(joined.settings[VEHICLES]).orEmpty().associate { "v:${it.id}" to it.name }
        return names.mapNotNull { (k, name) ->
            val a = m[k]
            val c = t[k]
            val base = b[k]
            when {
                a == null || c == null || base == null || a == c || c == base -> null
                a == base && j[k] != a -> null
                else -> name to (j[k] == a)
            }
        }
    }

    /** Whether both say the same, in whatever order. */
    fun same(a: BackupFile, b: BackupFile): Boolean = all(a) == all(b) && a.tags.toSet() == b.tags.toSet() && a.edits == b.edits
}
