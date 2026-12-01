package com.canis.hejje.auto

import java.util.Locale
import kotlin.math.floor

/** What the trip card in the host panel shows: six tiles, laid out and centred by Android Auto. */
internal data class CarCard(
    /** Driving time as on a stopwatch ("18:42"), or "–" when not recording. */
    val elapsed: String,
    /** Trip distance in the user's unit; shown as completed tenths, like an odometer. */
    val odometer: Float,
    val distanceUnit: String,
    val elevation: String,
    /** Average speed of the drive so far ("42 km/h"), or "–". */
    val average: String,
    /** Speed now, and the drive's top speed ("78 km/h"), or "–". */
    val speed: String,
    val top: String,
    val timeLabel: String,
    val tripLabel: String,
    val elevationLabel: String,
    val averageLabel: String,
    val speedLabel: String,
    val topLabel: String,
) {
    /** "012.4 km": three whole digits (four from 1000 up) and the tenth, as the odometer reads. */
    val trip: String get() {
        val tenths = floor(odometer * 10f + 0.001f).toLong().coerceAtLeast(0L)
        val whole = (tenths / 10).toString().padStart(3, '0')
        return "$whole.${tenths % 10} ${distanceUnit.lowercase(Locale.ROOT)}"
    }
}
