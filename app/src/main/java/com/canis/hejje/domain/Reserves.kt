package com.canis.hejje.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A tiger reserve: its name, and its borders as rings of lon, lat... (a ring within another is a hole). */
@Serializable
class Reserve(val name: String, val rings: List<DoubleArray>) {
    private val west = rings.minOf { r -> r.filterIndexed { i, _ -> i % 2 == 0 }.min() }
    private val east = rings.maxOf { r -> r.filterIndexed { i, _ -> i % 2 == 0 }.max() }
    private val south = rings.minOf { r -> r.filterIndexed { i, _ -> i % 2 == 1 }.min() }
    private val north = rings.maxOf { r -> r.filterIndexed { i, _ -> i % 2 == 1 }.max() }

    val bounds get() = DriveLight.Box(south, west, north, east)

    fun contains(lat: Double, lon: Double): Boolean =
        lon in west..east && lat in south..north && rings.count { DriveLight.contains(it, lon, lat) } % 2 == 1
}

/** The tiger reserves of Karnataka, Kerala and Tamil Nadu, from OpenStreetMap; they come with the app, so no lookup is needed. */
object Reserves {
    const val FILE = "reserves.json"

    @Volatile private var known: List<Reserve>? = null

    fun load(read: () -> String): List<Reserve> = known ?: Json.decodeFromString<List<Reserve>>(read()).also { known = it }

    fun at(lat: Double, lon: Double, all: List<Reserve>): Reserve? = all.firstOrNull { it.contains(lat, lon) }
}
