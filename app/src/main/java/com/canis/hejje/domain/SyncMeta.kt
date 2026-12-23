package com.canis.hejje.domain

import kotlinx.serialization.KSerializer

/**
 * Joins the garage, settings, places, saved segments and sightings of two devices that sync through
 * one repository. Each value is compared with what this device had at the last sync: whoever changed
 * it is right, and this device when both did. A device joining with nothing of its
 * own takes what is there, so its empty garage never replaces the real one.
 */
object SyncMeta {
    const val VEHICLES = "vehicles"

    fun <T : Any> pick(mine: T?, theirs: T?, base: T?, joining: Boolean = false): T? = when {
        theirs == null || mine == theirs -> mine
        mine == null -> theirs
        base == null -> if (joining) theirs else mine
        mine == base -> theirs
        else -> mine
    }

    fun vehicles(mine: List<Vehicle>, theirs: List<Vehicle>, base: List<Vehicle>?, joining: Boolean): List<Vehicle> {
        val m = mine.associateBy { it.id }
        val t = theirs.associateBy { it.id }
        val b = base.orEmpty().associateBy { it.id }
        return (m.keys + t.keys).mapNotNull { id ->
            when {
                // Removed here since the last sync.
                id !in m && id in b -> null
                // A garage nobody filled in says nothing about the first vehicle.
                joining && t[id] == Vehicle.DEFAULT && m[id] != null -> m[id]
                else -> pick(m[id], t[id], b[id], joining)
            }
        }.ifEmpty { mine }
    }

    fun settings(mine: Map<String, String>, theirs: Map<String, String>, base: Map<String, String>?, joining: Boolean): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (k in mine.keys + theirs.keys) pick(mine[k], theirs[k], base?.get(k), joining)?.let { out[k] = it }
        val a = Garage.decode(mine[VEHICLES])
        val b = Garage.decode(theirs[VEHICLES])
        if (a != null && b != null) out[VEHICLES] = Garage.encode(vehicles(a, b, Garage.decode(base?.get(VEHICLES)), joining))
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
        fun <T> join(s: KSerializer<T>, key: String, v: T): T = pick(m[key], t[key], baseItems[key], joining)?.takeIf { it != m[key] }?.let { HejjeJson.decodeFromString(s, it) } ?: v
        return mine.copy(
            zones = mine.zones.map { join(BackupZone.serializer(), "z:" + zoneKey(it), it) },
            roadSegments = mine.roadSegments.map { join(BackupRoadSegment.serializer(), "r:" + roadKey(it), it) },
            sightings = mine.sightings.map { join(BackupSighting.serializer(), "s:" + sightingKey(it), it) },
            settings = settings(mine.settings, theirs.settings, baseSettings, joining),
        )
    }
}
