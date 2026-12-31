package com.canis.hejje.domain

import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.serialization.Serializable

/** What Analyse can show of the trips. The names are stored in saved views: never rename one, only add. */
enum class Measure(val group: Group, vararg val ways: Way) {
    TRIPS(Group.TRIP, Way.TOTAL),
    DISTANCE(Group.TRIP, Way.TOTAL, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    TOTAL_TIME(Group.TRIP, Way.TOTAL, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    MOVING(Group.TRIP, Way.TOTAL, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    STANDING(Group.TRIP, Way.TOTAL, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    CLIMB(Group.TRIP, Way.TOTAL, Way.AVERAGE, Way.HIGHEST),
    AVERAGE_SPEED(Group.SPEED, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    TOP_SPEED(Group.SPEED, Way.HIGHEST, Way.AVERAGE, Way.LOWEST),
    CRUISING(Group.SPEED, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    HARD_BRAKES(Group.SPEED, Way.TOTAL, Way.PER_100_KM),
    HARD_ACCELS(Group.SPEED, Way.TOTAL, Way.PER_100_KM),
    FUEL(Group.ENGINE, Way.TOTAL, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    ECONOMY(Group.ENGINE, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    IDLE_FUEL(Group.ENGINE, Way.TOTAL, Way.AVERAGE, Way.HIGHEST),
    COOLANT(Group.ENGINE, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    WARM_UP(Group.ENGINE, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    RPM(Group.ENGINE, Way.AVERAGE, Way.HIGHEST, Way.LOWEST),
    PEAK_RPM(Group.ENGINE, Way.HIGHEST, Way.AVERAGE, Way.LOWEST),
    BATTERY(Group.ENGINE, Way.AVERAGE, Way.HIGHEST, Way.LOWEST);

    enum class Group { TRIP, SPEED, ENGINE }

    /** Has a meaning for the few hundred metres around a spot. The others belong to a whole trip. */
    val atSpot: Boolean get() = this != CLIMB && this != CRUISING && this != WARM_UP && this != BATTERY && this != TOTAL_TIME

    /** Fuel amounts: litres and kilograms are never added. */
    val fuel: Boolean get() = this == FUEL || this == ECONOMY || this == IDLE_FUEL

    /** Zero means nothing special here (°C, volts): drawn as a point on its own scale, not as a bar from zero. */
    val offZero: Boolean get() = this == COOLANT || this == BATTERY

    fun waysAt(spot: Boolean): List<Way> = when {
        !spot -> ways.toList()
        !atSpot -> emptyList()
        this == HARD_BRAKES || this == HARD_ACCELS -> listOf(Way.TOTAL)
        // A pass is a few seconds long: only all of them together say something about the economy there.
        this == ECONOMY -> listOf(Way.AVERAGE)
        else -> ways.toList()
    }
}

enum class Way { TOTAL, AVERAGE, HIGHEST, LOWEST, PER_100_KM }

enum class Split {
    NONE, TRIP, DAY, WEEK, MONTH, YEAR, WEEKDAY, HOUR, VEHICLE, PLACE, TAG;

    /** Groups that follow each other in time: gaps between them are shown. */
    val inOrder: Boolean get() = this in DAY..HOUR || this == TRIP
}

/** One thing to show: a measure and how its trips are put together. */
@Serializable
data class Pick(val measure: Measure, val way: Way)

/** Which trips by when they set off. Counted back from today, so "last month" stays last month in a saved view. */
@Serializable
data class TimePick(
    val kind: Kind = Kind.ALL,
    /** Weeks, months or years before this one; or for [Kind.LAST_DAYS], how many days. */
    val n: Int = 0,
    /** [Kind.RANGE]: "2026-11-03T18:00", from this moment and before the other; null: open. */
    val from: String? = null,
    val until: String? = null,
) {
    enum class Kind { WEEK, MONTH, YEAR, ALL, LAST_DAYS, RANGE }

    /** From (included) and until (not included); null: no limit. */
    fun range(today: LocalDate): Pair<LocalDateTime?, LocalDateTime?> = when (kind) {
        Kind.ALL -> null to null
        Kind.WEEK -> Insights.weekStart(today).minusWeeks(n.toLong()).let { it.atStartOfDay() to it.plusWeeks(1).atStartOfDay() }
        Kind.MONTH -> today.withDayOfMonth(1).minusMonths(n.toLong()).let { it.atStartOfDay() to it.plusMonths(1).atStartOfDay() }
        Kind.YEAR -> today.withDayOfYear(1).minusYears(n.toLong()).let { it.atStartOfDay() to it.plusYears(1).atStartOfDay() }
        Kind.LAST_DAYS -> today.plusDays(1).let { it.minusDays(n.coerceAtLeast(1).toLong()).atStartOfDay() to it.atStartOfDay() }
        Kind.RANGE -> from?.let(LocalDateTime::parse) to until?.let(LocalDateTime::parse)
    }

    companion object {
        fun of(kind: PeriodKind, back: Int) = TimePick(Kind.valueOf(kind.name), if (kind == PeriodKind.ALL) 0 else back)
    }
}

/** A circle on the map: only what happened inside it counts. */
@Serializable
data class Spot(val lat: Double, val lon: Double, val radiusM: Int = 200, val name: String = "") {
    fun contains(la: Double, lo: Double): Boolean {
        val x = Geo.x(lo, lon, lat)
        val y = Geo.y(la, lat)
        return x * x + y * y <= radiusM.toDouble() * radiusM
    }

    companion object {
        val RADII = listOf(100, 200, 300, 500)
    }
}

@Serializable
data class Only(
    /** As in Insights: "mine", "passenger" or "v3" for one vehicle. */
    val who: String = MINE,
    /** 1 Monday to 7 Sunday; empty: every day. */
    val days: List<Int> = emptyList(),
    /** Set off from this minute of the day, and before the other; past midnight when that is the earlier one. */
    val fromMin: Int? = null,
    val untilMin: Int? = null,
    /** Began or ended there. */
    val place: String? = null,
    val tag: String? = null,
    val minM: Double? = null,
    val maxM: Double? = null,
    val spot: Spot? = null,
) {
    companion object {
        const val MINE = "mine"
        const val PASSENGER = "passenger"
    }
}

/** What Analyse shows: kept in saved views as it is, so fields are only ever added, with a default. */
@Serializable
data class AnalyseView(
    val show: List<Pick> = listOf(Pick(Measure.DISTANCE, Way.TOTAL), Pick(Measure.MOVING, Way.TOTAL)),
    val time: TimePick = TimePick(),
    val split: Split = Split.MONTH,
    val only: Only = Only(),
    val table: Boolean = false,
) {
    /** Without what makes no sense near a spot; the same view when all of it does. */
    fun fitting(): AnalyseView {
        if (only.spot == null) return this
        val fit = show.filter { it.way in it.measure.waysAt(true) }
        return if (fit.size == show.size) this else copy(show = fit.ifEmpty { listOf(Pick(Measure.STANDING, Way.TOTAL)) })
    }

    companion object {
        const val MOST = 6
    }
}

/**
 * What is known of one trip, or of its passes near a spot, unrounded. Null: not known, which is never
 * the same as zero.
 */
data class DriveFacts(
    val id: Long,
    val start: LocalDateTime,
    val vehicleId: Long,
    val passenger: Boolean,
    val from: String?,
    val to: String?,
    val tags: List<String>,
    val distanceM: Double,
    val totalMs: Long,
    val movingMs: Long,
    val standingMs: Long,
    val topSpeed: Double,
    val cruising: Double?,
    /** Null where nobody could have seen one. */
    val hardBrakes: Int?,
    val hardAccels: Int?,
    val climbM: Double?,
    val fuel: Double?,
    /** L or kg. */
    val fuelUnit: String?,
    val economyM: Double,
    val economyFuel: Double,
    val idleFuel: Double?,
    val coolant: Double?,
    val warmUpMs: Long?,
    val rpmMs: Double,
    val rpmMovingMs: Long,
    val peakRpm: Double?,
    val startVolts: Double?,
    /** Time the adapter was reading, and the recorded time it is part of. */
    val obdMs: Long,
    val recordedMs: Long,
)
