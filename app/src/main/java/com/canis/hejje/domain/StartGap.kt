package com.canis.hejje.domain

import kotlinx.serialization.Serializable

/**
 * A drive whose recording began after it set off: where it probably began, when that is known.
 * Shown as "not recorded", never added to the recorded figures. Only on older trips, from when
 * drives could start by motion.
 *
 * @param from [PARKED] (where the vehicle was parked), [HOME], or [UNKNOWN] (lat/lon null).
 */
@Serializable
data class StartGap(val lat: Double? = null, val lon: Double? = null, val from: Int = UNKNOWN) {
    val known: Boolean get() = lat != null && lon != null

    /** Straight line from the probable start to the first GPS position, times [ROAD_FACTOR]: roads are rarely straight. */
    fun estimatedM(firstLat: Double, firstLon: Double): Double? =
        if (lat == null || lon == null) null else Geo.distance(lat, lon, firstLat, firstLon) * ROAD_FACTOR

    companion object {
        const val UNKNOWN = 0
        const val PARKED = 1
        const val HOME = 2
        /** Usual ratio of road distance to the straight line over short town distances. */
        const val ROAD_FACTOR = 1.3
    }
}
