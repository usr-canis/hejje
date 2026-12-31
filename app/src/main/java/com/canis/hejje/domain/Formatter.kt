package com.canis.hejje.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Unit words and phrases. The app fills these from string resources; the defaults serve tests. */
data class Labels(
    val km: String = "km",
    val mi: String = "mi",
    val kmh: String = "km/h",
    val mph: String = "mph",
    val metres: String = "m",
    val feet: String = "ft",
    val hours: String = "h",
    val minutes: String = "min",
    val seconds: String = "s",
    val justNow: String = "Just now",
    val minutesAgo: String = "%d min ago",
    val hoursAgo: String = "%d h ago",
    val today: String = "Today",
    val yesterday: String = "Yesterday",
    /** Trip titles when only one end, or neither, has a name yet. */
    val tripFrom: String = "From %s",
    val tripTo: String = "To %s",
    val tripUntitled: String = "Drive",
)

/** Friendly numbers: "42.6 km", "1 h 24 min", "2 h ago". */
class Formatter(val miles: Boolean = false, val labels: Labels = Labels(), private val locale: Locale = Locale.getDefault()) {
    val distanceUnit: String get() = if (miles) labels.mi else labels.km
    val speedUnit: String get() = if (miles) labels.mph else labels.kmh
    val heightUnit: String get() = if (miles) labels.feet else labels.metres

    fun distanceValue(metres: Double): String {
        val v = metres / if (miles) 1609.344 else 1000.0
        return if (v >= 100) String.format(locale, "%,d", v.roundToLong()) else String.format(locale, "%.1f", v)
    }

    /** Whole kilometres or miles, without the unit: for the ends of a stretch. */
    fun whole(metres: Double): String = String.format(locale, "%,d", (metres / if (miles) 1609.344 else 1000.0).roundToLong())

    fun distance(metres: Double): String = "${distanceValue(metres)} $distanceUnit"

    /** Short distance for the status-bar chip, which shows text only up to about 7 characters: "7.4 km", "12 km". */
    fun chipDistance(metres: Double): String {
        val v = metres / if (miles) 1609.344 else 1000.0
        val value = if (v < 10) String.format(locale, "%.1f", v) else String.format(locale, "%d", v.roundToLong())
        return "$value $distanceUnit"
    }

    fun speedValue(ms: Float): String = (ms * if (miles) 2.236936f else 3.6f).roundToInt().toString()

    fun speed(ms: Float): String = "${speedValue(ms)} $speedUnit"

    fun heightValue(metres: Float): String = String.format(locale, "%,d", (if (miles) metres * 3.28084f else metres).roundToInt())

    fun height(metres: Float): String = "${heightValue(metres)} $heightUnit"

    fun duration(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        return when {
            h > 0 -> "$h ${labels.hours} $m ${labels.minutes}"
            m > 0 -> "$m ${labels.minutes}"
            else -> "$totalSec ${labels.seconds}"
        }
    }

    /** A duration with its seconds under an hour ("12 min 25 s"), for comparing times that are close. */
    fun exact(ms: Long): String {
        val sec = (ms / 1000).coerceAtLeast(0)
        return if (sec in 60 until 3600) "${duration(ms)} ${sec % 60} ${labels.seconds}" else duration(ms)
    }

    /** Speed-band label such as "30-60" in the current unit. */
    fun band(index: Int, kind: VehicleKind = VehicleKind.CAR): String {
        val limits = kind.bandsKmh.map { if (miles) (it / 1.609344).roundToInt() else it }
        return when (index) {
            0 -> "0–${limits[0]}"
            limits.size -> "${limits.last()}+"
            else -> "${limits[index - 1]}–${limits[index]}"
        }
    }

    fun relative(epochMs: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val diff = now - epochMs
        val minutes = diff / 60_000
        return when {
            diff < 60_000 -> labels.justNow
            minutes < 60 -> String.format(locale, labels.minutesAgo, minutes)
            minutes < 12 * 60 -> String.format(locale, labels.hoursAgo, minutes / 60)
            else -> dayLabel(Insights.dayOf(epochMs, zone), Insights.dayOf(now, zone)) + ", " + time(epochMs, zone)
        }
    }

    /** "Today", "Yesterday" or "Mon, 10 Nov" (with the year when it differs). */
    fun dayLabel(day: LocalDate, today: LocalDate): String = when {
        day == today -> labels.today
        day == today.minusDays(1) -> labels.yesterday
        day.year == today.year -> day.format(DateTimeFormatter.ofPattern("EEE, d MMM", locale))
        else -> day.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", locale))
    }

    fun time(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMs).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm", locale))

    /** "06:00 – 20:00". Where it ended on another day that is said: "18:00 – Sun, 27 Dec 14:05". */
    fun span(from: Long, to: Long, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): String =
        time(from, zone) + " – " + (if (TripDays.several(from, to, zone)) dayLabel(Insights.dayOf(to, zone), Insights.dayOf(now, zone)) + " " else "") + time(to, zone)

    /** With the day it began: "Fri, 25 Dec  ·  06:00 – 20:00", or "Fri, 25 Dec 18:00 – Sun, 27 Dec 14:05". */
    fun daySpan(from: Long, to: Long, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): String =
        dayLabel(Insights.dayOf(from, zone), Insights.dayOf(now, zone)) + (if (TripDays.several(from, to, zone)) " " else "  ·  ") + span(from, to, zone, now)

    /** The same with full dates, for paper: "Fri, 25 Dec 2026 18:00 – Sun, 27 Dec 2026 14:05". */
    fun dateSpan(from: Long, to: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        fun day(t: Long) = Insights.dayOf(t, zone).format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", locale))
        return if (TripDays.several(from, to, zone)) day(from) + " " + time(from, zone) + " – " + day(to) + " " + time(to, zone) else day(from) + "  ·  " + time(from, zone) + " – " + time(to, zone)
    }

    /** A moment of a trip from [from] to [to]: "14:05", and on a trip over several days which one: "Sat 14:05", or "26 Dec 14:05" where a weekday comes twice. */
    fun timeIn(t: Long, from: Long, to: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val a = Insights.dayOf(from, zone); val b = Insights.dayOf(to, zone)
        if (a == b) return time(t, zone)
        return Insights.dayOf(t, zone).format(DateTimeFormatter.ofPattern(if (b < a.plusDays(7)) "EEE" else "d MMM", locale)) + " " + time(t, zone)
    }

    fun coordinates(lat: Double, lon: Double): String = String.format(Locale.US, "%.4f, %.4f", lat, lon)
}
