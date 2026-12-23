package com.canis.hejje.domain

import com.canis.hejje.data.db.ObdPointEntity
import kotlinx.serialization.Serializable

/**
 * Everything the phone and the adapter reported during about an hour of a drive, exactly as it came:
 * kept with the trip for the backups, never drawn. One list per kind of reading; an empty list means
 * there was none. Times are milliseconds after [start].
 */
@Serializable
class TripRaw(
    val start: Long,
    val end: Long,
    val t: LongArray = LongArray(0),
    val lat: DoubleArray = DoubleArray(0),
    val lon: DoubleArray = DoubleArray(0),
    /** By name, see [GPS]: one value per fix. */
    val gps: Map<String, FloatArray> = emptyMap(),
    val state: IntArray = IntArray(0),
    val obdT: LongArray = LongArray(0),
    /** By name, see [OBD]: one value per reading. */
    val obd: Map<String, FloatArray> = emptyMap(),
    /** Check engine light: 1 on, 0 off, -1 not asked. */
    val mil: IntArray = IntArray(0),
    val codes: List<String?> = emptyList(),
) {
    /** Tells one piece from another. */
    val key: String get() = "$start:$end:${t.size}:${obdT.size}"

    fun fixes(): List<RawPoint> = t.indices.map { i ->
        fun g(n: String) = gps[n]?.get(i) ?: Float.NaN
        RawPoint(
            start + t[i], lat[i], lon[i], g("alt"), g("speed"), g("acc"), g("pressure"), g("speedAcc"), g("sLon"), g("sMin"), g("sMax"), g("sLat"),
            fSpeed = g("fSpeed"), fDist = g("fDist"), fState = state.getOrElse(i) { -1 },
        )
    }

    fun readings(): List<ObdPointEntity> = obdT.indices.map { i ->
        fun o(n: String) = obd[n]?.get(i)?.takeUnless { it.isNaN() }
        ObdPointEntity(
            0, "", start + obdT[i], o("speed"), o("rpm"), o("coolant"), o("load"), o("throttle"), o("maf"), o("map"), o("iat"), o("fuelRate"), o("fuelLevel"), o("volts"),
            mil.getOrElse(i) { -1 }.let { if (it < 0) null else it == 1 }, codes.getOrNull(i),
        )
    }

    /** What was recorded before and from [at]. */
    fun cut(at: Long): Pair<TripRaw?, TripRaw?> {
        if (at >= end) return this to null
        if (at <= start) return null to this
        val f = fixes().partition { it.t < at }
        val o = readings().partition { it.t < at }
        return pieces(f.first, o.first).singleOrNull() to pieces(f.second, o.second).singleOrNull()
    }

    companion object {
        private val GPS: List<Pair<String, (RawPoint) -> Float>> = listOf(
            "alt" to { it.alt }, "speed" to { it.speed }, "acc" to { it.acc }, "pressure" to { it.pressure }, "speedAcc" to { it.speedAcc },
            "sLon" to { it.sLon }, "sMin" to { it.sMin }, "sMax" to { it.sMax }, "sLat" to { it.sLat }, "fSpeed" to { it.fSpeed }, "fDist" to { it.fDist },
        )
        private val OBD: List<Pair<String, (ObdPointEntity) -> Float?>> = listOf(
            "speed" to { it.speed }, "rpm" to { it.rpm }, "coolant" to { it.coolant }, "load" to { it.load }, "throttle" to { it.throttle }, "maf" to { it.maf },
            "map" to { it.map }, "iat" to { it.iat }, "fuelRate" to { it.fuelRate }, "fuelLevel" to { it.fuelLevel }, "volts" to { it.volts },
        )
        /** Long drives are kept in pieces, so that each can be read by itself. */
        const val PIECE_MS = 3_600_000L

        fun pieces(fixes: List<RawPoint>, readings: List<ObdPointEntity>, pieceMs: Long = PIECE_MS): List<TripRaw> {
            val from = listOfNotNull(fixes.minOfOrNull { it.t }, readings.minOfOrNull { it.t }).minOrNull() ?: return emptyList()
            val f = fixes.groupBy { (it.t - from) / pieceMs }
            val o = readings.groupBy { (it.t - from) / pieceMs }
            return (f.keys + o.keys).sorted().map { k -> piece(f[k].orEmpty(), o[k].orEmpty()) }
        }

        private fun piece(f: List<RawPoint>, o: List<ObdPointEntity>): TripRaw {
            val times = f.map { it.t } + o.map { it.t }
            val start = times.min()
            fun <T> columns(rows: List<T>, names: List<Pair<String, (T) -> Float?>>) = names.mapNotNull { (n, get) ->
                val a = FloatArray(rows.size) { get(rows[it]) ?: Float.NaN }
                if (a.all { it.isNaN() }) null else n to a
            }.toMap()
            return TripRaw(
                start, times.max(),
                LongArray(f.size) { f[it].t - start }, DoubleArray(f.size) { f[it].lat }, DoubleArray(f.size) { f[it].lon }, columns(f, GPS),
                if (f.all { it.fState < 0 }) IntArray(0) else IntArray(f.size) { f[it].fState },
                LongArray(o.size) { o[it].t - start }, columns(o, OBD),
                if (o.all { it.mil == null }) IntArray(0) else IntArray(o.size) { when (o[it].mil) { null -> -1; true -> 1; false -> 0 } },
                if (o.all { it.codes == null }) emptyList() else o.map { it.codes },
            )
        }
    }
}
