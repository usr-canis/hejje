package com.canis.hejje.domain

import java.time.DayOfWeek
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
    val hardBrakes: Int,
    val hardAccels: Int,
    val climbM: Double,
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

/** A figure, unrounded, in the base unit of its measure (m, ms, m/s, L or kg, km per unit, °C, rpm, V). */
data class Cell(
    /** Null: nothing is known ([known] is 0), or it cannot be put together ([mixed]). */
    val value: Double?,
    /** How many trips it comes from. */
    val known: Int,
    /** An average of fewer than [Analyse.FEW] trips: shown, but never judged against the others. */
    val few: Boolean = false,
    /** The trip that has the highest or lowest value. */
    val trip: Long? = null,
    /** Litres and kilograms together. */
    val mixed: Boolean = false,
    val unit: String? = null,
)

class AnalyseGroup(val key: Any, val trips: List<DriveFacts>, val cells: List<Cell>)

class AnalyseResult(val view: AnalyseView, val trips: List<DriveFacts>, val all: List<Cell>, val groups: List<AnalyseGroup>) {
    /** The adapter's share of the recorded time on the trips it was on; null without any. */
    val obdShare: Double? get() = trips.filter { it.obdMs > 0 }.let { l -> l.sumOf { it.recordedMs }.takeIf { it > 0 }?.let { l.sumOf { t -> t.obdMs }.toDouble() / it } }
}

/**
 * Puts the figures of many trips together. Everything is added up unrounded and rounded once, when
 * shown. An average of a ratio is all of one ÷ all of the other. `AnalyseSql` works out the same
 * figures on its own, and the tests hold the two together.
 */
object Analyse {
    const val FEW = 5
    /** Under this distance a trip's own economy says little: left out of the highest and lowest. */
    const val ECONOMY_FROM_M = 2_000.0
    /** Under this distance "per 100 km" would blow up a single event. */
    const val PER_100_FROM_M = 10_000.0

    fun picks(view: AnalyseView, trips: List<DriveFacts>, today: LocalDate): List<DriveFacts> {
        val (from, until) = view.time.range(today)
        val o = view.only
        return trips.filter { t ->
            (from == null || t.start >= from) && (until == null || t.start < until) && who(o.who, t) &&
                (o.days.isEmpty() || t.start.dayOfWeek.value in o.days) && inHours(t.start.hour * 60 + t.start.minute, o.fromMin, o.untilMin) &&
                (o.place == null || t.from == o.place || t.to == o.place) && (o.tag == null || o.tag in t.tags) &&
                (o.minM == null || t.distanceM >= o.minM) && (o.maxM == null || t.distanceM <= o.maxM)
        }
    }

    private fun who(who: String, t: DriveFacts) = when {
        who == Only.PASSENGER -> t.passenger
        who.startsWith("v") -> !t.passenger && t.vehicleId == who.drop(1).toLongOrNull()
        else -> !t.passenger
    }

    /** From [from] and before [until], in minutes of the day; past midnight when [until] is the earlier one. The same: all day. */
    fun inHours(minute: Int, from: Int?, until: Int?): Boolean {
        val a = from ?: 0
        val b = until ?: DAY_MIN
        return when {
            a == b -> true
            a < b -> minute in a until b
            else -> minute >= a || minute < b
        }
    }

    /**
     * @param trips all trips, whole: [AnalyseView.only] is decided on the whole trip
     * @param near the same trips cut down to the spot (those that passed it), when the view has one
     */
    fun compute(view: AnalyseView, trips: List<DriveFacts>, near: Map<Long, DriveFacts>?, today: LocalDate): AnalyseResult {
        val whole = picks(view, trips, today)
        val used = if (view.only.spot == null) whole else whole.mapNotNull { near.orEmpty()[it.id] }
        val single = view.split == Split.TRIP || view.split == Split.DAY
        val groups = grouped(view, used).map { (key, l) ->
            AnalyseGroup(key, l, view.show.map { p -> cell(p, l).let { if (single) it.copy(few = false) else it } })
        }
        val sorted = if (view.split.inOrder || view.split == Split.NONE) groups else {
            // Places, tags and vehicles by the first figure: judged ones first, unknown ones last.
            val down = view.show.firstOrNull()?.way != Way.LOWEST
            groups.sortedWith(
                compareBy<AnalyseGroup> { g -> g.cells.firstOrNull().let { if (it?.value == null) 2 else if (it.few) 1 else 0 } }
                    .thenBy { g -> (g.cells.firstOrNull()?.value ?: 0.0).let { if (down) -it else it } }.thenBy { it.key.toString() },
            )
        }
        return AnalyseResult(view, used, view.show.map { cell(it, used) }, sorted)
    }

    private fun grouped(view: AnalyseView, l: List<DriveFacts>): List<Pair<Any, List<DriveFacts>>> {
        val out = HashMap<Any, ArrayList<DriveFacts>>()
        if (view.split == Split.NONE) return emptyList()
        for (t in l) for (k in keys(view.split, t)) out.getOrPut(k) { ArrayList() } += t
        if (out.isEmpty()) return emptyList()
        // Weeks without a trip are part of the picture.
        fun fill(step: (LocalDate) -> LocalDate) {
            var d = out.keys.minOf { it as LocalDate }
            val end = out.keys.maxOf { it as LocalDate }
            while (d < end) { d = step(d); out.getOrPut(d) { ArrayList() } }
        }
        when (view.split) {
            Split.DAY -> fill { it.plusDays(1) }
            Split.WEEK -> fill { it.plusWeeks(1) }
            Split.MONTH -> fill { it.plusMonths(1) }
            Split.YEAR -> fill { it.plusYears(1) }
            Split.WEEKDAY -> DayOfWeek.entries.filter { view.only.days.isEmpty() || it.value in view.only.days }.forEach { out.getOrPut(it) { ArrayList() } }
            Split.HOUR -> (out.keys.minOf { it as Int }..out.keys.maxOf { it as Int }).forEach { out.getOrPut(it) { ArrayList() } }
            else -> {}
        }
        if (!view.split.inOrder) return out.map { it.key to it.value }
        if (view.split == Split.TRIP) return l.sortedWith(compareBy({ it.start }, { it.id })).map { it.id to listOf(it) }
        @Suppress("UNCHECKED_CAST")
        return out.map { it.key to it.value }.sortedWith { a, b -> (a.first as Comparable<Any>).compareTo(b.first) }
    }

    /** A trip with several tags counts for each; one without a place or tag under "". */
    private fun keys(split: Split, t: DriveFacts): List<Any> = when (split) {
        Split.NONE -> emptyList()
        Split.TRIP -> listOf(t.id)
        Split.DAY -> listOf(t.start.toLocalDate())
        Split.WEEK -> listOf(Insights.weekStart(t.start.toLocalDate()))
        Split.MONTH -> listOf(t.start.toLocalDate().withDayOfMonth(1))
        Split.YEAR -> listOf(t.start.toLocalDate().withDayOfYear(1))
        Split.WEEKDAY -> listOf(t.start.dayOfWeek)
        Split.HOUR -> listOf(t.start.hour)
        Split.VEHICLE -> listOf(t.vehicleId)
        Split.PLACE -> listOf(t.to.orEmpty())
        Split.TAG -> t.tags.distinct().ifEmpty { listOf("") }
    }

    /** One trip's own value; null: not known. */
    fun of(m: Measure, t: DriveFacts): Double? = when (m) {
        Measure.TRIPS -> 1.0
        Measure.DISTANCE -> t.distanceM
        Measure.TOTAL_TIME -> t.totalMs.toDouble()
        Measure.MOVING -> t.movingMs.toDouble()
        Measure.STANDING -> t.standingMs.toDouble()
        Measure.CLIMB -> t.climbM
        Measure.AVERAGE_SPEED -> if (t.movingMs > 0) t.distanceM / (t.movingMs / 1000.0) else null
        Measure.TOP_SPEED -> t.topSpeed
        Measure.CRUISING -> t.cruising
        Measure.HARD_BRAKES -> t.hardBrakes.toDouble()
        Measure.HARD_ACCELS -> t.hardAccels.toDouble()
        Measure.FUEL -> t.fuel
        Measure.ECONOMY -> if (t.economyFuel > MIN_FUEL) t.economyM / 1000.0 / t.economyFuel else null
        Measure.IDLE_FUEL -> t.idleFuel
        Measure.COOLANT -> t.coolant
        Measure.WARM_UP -> t.warmUpMs?.toDouble()
        Measure.RPM -> if (t.rpmMovingMs > 0) t.rpmMs / t.rpmMovingMs else null
        Measure.PEAK_RPM -> t.peakRpm
        Measure.BATTERY -> t.startVolts
    }

    fun cell(p: Pick, trips: List<DriveFacts>): Cell {
        val m = p.measure
        // One short trip, or one pass of a spot, says little on its own but belongs in the sum: also rolling with no fuel at all.
        val known = if (m == Measure.ECONOMY) trips.filter { it.fuel != null && (it.economyM > 0 || it.economyFuel > 0) } else trips.filter { of(m, it) != null }
        // No trips: nothing was driven, which is known. Trips without the reading: not known.
        if (trips.isEmpty()) return if (p.way == Way.TOTAL) Cell(0.0, 0) else Cell(null, 0)
        val units = if (m.fuel) known.mapNotNull { it.fuelUnit }.distinct() else emptyList()
        if (units.size > 1) return Cell(null, known.size, mixed = true)
        val unit = units.firstOrNull()
        if (known.isEmpty()) return Cell(null, 0)
        val n = known.size
        val few = n < FEW
        return when (p.way) {
            Way.TOTAL -> Cell(known.sumOf { of(m, it)!! }, n, unit = unit)
            Way.HIGHEST, Way.LOWEST -> {
                val fit = if (m == Measure.ECONOMY) known.filter { it.economyM >= ECONOMY_FROM_M && of(m, it) != null } else known
                val best = if (p.way == Way.HIGHEST) fit.maxByOrNull { of(m, it)!! } else fit.minByOrNull { of(m, it)!! }
                if (best == null) Cell(null, 0) else Cell(of(m, best), fit.size, trip = best.id, unit = unit)
            }
            Way.PER_100_KM -> {
                val metres = trips.sumOf { it.distanceM }
                if (metres < PER_100_FROM_M) Cell(null, 0) else Cell(known.sumOf { of(m, it)!! } / (metres / 100_000.0), n, few)
            }
            Way.AVERAGE -> when (m) {
                Measure.AVERAGE_SPEED -> Cell(known.sumOf { it.distanceM } / (known.sumOf { it.movingMs } / 1000.0), n, few)
                Measure.RPM -> Cell(known.sumOf { it.rpmMs } / known.sumOf { it.rpmMovingMs }, n, few)
                Measure.ECONOMY -> known.sumOf { it.economyFuel }.let { f -> if (f > MIN_FUEL) Cell(known.sumOf { it.economyM } / 1000.0 / f, n, few, unit = unit) else Cell(null, 0) }
                else -> Cell(known.sumOf { of(m, it)!! } / n, n, few, unit = unit)
            }
        }
    }

    /**
     * Which group stands out in column [i]: the highest (or for [Way.LOWEST] the lowest), when at least two
     * can be judged and [text] shows a real difference. A tie, also after rounding, has no winner.
     */
    fun standsOut(r: AnalyseResult, i: Int, text: (Cell) -> String): AnalyseGroup? {
        val fit = r.groups.filter { it.trips.isNotEmpty() && it.cells[i].value != null && !it.cells[i].few }
        if (fit.size < 2) return null
        val low = r.view.show[i].way == Way.LOWEST
        val sorted = fit.sortedBy { if (low) it.cells[i].value!! else -it.cells[i].value!! }
        return sorted[0].takeIf { text(it.cells[i]) != text(sorted[1].cells[i]) }
    }

    private const val DAY_MIN = 24 * 60
    /** Less fuel than this is no basis for an economy figure (as on the trip page). */
    const val MIN_FUEL = 0.01
}
