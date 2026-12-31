package com.canis.hejje.domain

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/** The one-file backup. Stats are not stored: they are recomputed from the segments on import. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val exportedAt: Long = 0,
    val appVersion: String = "",
    val settings: Map<String, String> = emptyMap(),
    val tags: List<String> = emptyList(),
    val zones: List<BackupZone> = emptyList(),
    @Serializable(with = TripsOneByOne::class) val trips: List<BackupTrip> = emptyList(),
    /** Saved road segments (two points on a road), followed in Insights. */
    val roadSegments: List<BackupRoadSegment> = emptyList(),
    val sightings: List<BackupSighting> = emptyList(),
    /** When each place, saved segment, sighting, vehicle and setting was last changed (see [SyncMeta]); only in a GitHub backup. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val edits: Map<String, Long> = emptyMap(),
    /** Saved views and queries of Analyse (since 1.47.0); on GitHub they are in a file of their own, see [ViewsFile]. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val views: List<BackupView> = emptyList(),
    /** What the user marked (since 1.53.0). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val moments: List<BackupMoment> = emptyList(),
    /** What the user said about their routes (since 1.54.0). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val routes: List<BackupRoute> = emptyList(),
) {
    companion object {
        const val FORMAT = "hejje-backup"
        const val VERSION = 1
    }
}

@Serializable
data class BackupZone(
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Double,
    val icon: String = "pin",
    val hide: Boolean = true,
    val tag: String? = null,
    val rating: Int = 0,
    val purpose: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class BackupTrip(
    val uuid: String,
    val note: String = "",
    val startPlace: String? = null,
    val endPlace: String? = null,
    val tags: List<String> = emptyList(),
    val segments: List<BackupSegment> = emptyList(),
    /** The Garage vehicle (null in backups made before vehicles: the first car). */
    val vehicleId: Long? = null,
    val passenger: Boolean = false,
    /** When you last edited it, on whichever device; 0: not known (before 1.45.0). Left out then, so old files stay the same. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val editedAt: Long = 0,
    /** Everything the phone and the adapter reported (since 1.45.0). */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val raw: List<TripRaw> = emptyList(),
    /** What was worked out or fetched for it (since 1.52.0), see [Extras]. An older Hejje passes over it. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val extras: List<Saved> = emptyList(),
)

/** Reads a backup's trips as a list or, with [each] set, hands them over one at a time: years of drives do not fit in memory at once. */
object TripsOneByOne : KSerializer<List<BackupTrip>> {
    private val list = ListSerializer(BackupTrip.serializer())
    val each = ThreadLocal<((BackupTrip) -> Unit)?>()
    override val descriptor: SerialDescriptor = list.descriptor
    override fun serialize(encoder: Encoder, value: List<BackupTrip>) = list.serialize(encoder, value)
    override fun deserialize(decoder: Decoder): List<BackupTrip> {
        val take = each.get() ?: return list.deserialize(decoder)
        val c = decoder.beginStructure(descriptor)
        while (true) {
            val i = c.decodeElementIndex(descriptor)
            if (i == CompositeDecoder.DECODE_DONE) break
            take(c.decodeSerializableElement(descriptor, i, BackupTrip.serializer()))
        }
        c.endStructure(descriptor)
        return emptyList()
    }
}

/** A saved view or query. [body] is passed on as it is, also when a newer Hejje wrote it. */
@Serializable
data class BackupView(val uuid: String, val kind: String, val name: String, val body: String, val createdAt: Long, val editedAt: Long)

/**
 * The saved views on GitHub. Not in the file with the places: an older Hejje would leave out what it does
 * not know when it writes that one, and the views would seem deleted.
 */
@Serializable
class ViewsFile(val version: Int = VERSION, val views: List<BackupView> = emptyList()) {
    companion object {
        const val VERSION = 1
    }
}

@Serializable
class BackupSegment(val start: Long, val end: Long, val data: SegmentData)

val HejjeJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    allowSpecialFloatingPointValues = true
}

@Serializable
data class BackupRoadSegment(val name: String, val aLat: Double, val aLon: Double, val bLat: Double, val bLon: Double)

/** An animal the user saw. [createdAt] tells it apart, also after it was changed. */
@Serializable
data class BackupSighting(val kind: String, val name: String? = null, val count: Int = 1, val lat: Double, val lon: Double, val time: Long, val createdAt: Long)

/** A route the user marked, named or hid; see [RouteMark]. */
@Serializable
data class BackupRoute(
    val uuid: String, val name: String = "", val kind: String, val aLat: Double, val aLon: Double, val bLat: Double, val bLon: Double,
    val viaLat: Double? = null, val viaLon: Double? = null, val marked: Boolean = false, val hidden: Boolean = false, val createdAt: Long, val editedAt: Long,
)

/** A moment the user marked. [uuid] tells it apart; see [Moment]. */
@Serializable
data class BackupMoment(
    val uuid: String, val kind: String, val name: String = "", val note: String = "", val lat: Double? = null, val lon: Double? = null, val time: Long,
    val speed: Float? = null, val rpm: Float? = null, val createdAt: Long, val editedAt: Long,
)
