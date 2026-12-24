package com.canis.hejje.ui.analyse

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.canis.hejje.R
import com.canis.hejje.domain.AnalyseGroup
import com.canis.hejje.domain.AnalyseView
import com.canis.hejje.domain.Cell
import com.canis.hejje.domain.DriveFacts
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Garage
import com.canis.hejje.domain.Measure
import com.canis.hejje.domain.Only
import com.canis.hejje.domain.Pick
import com.canis.hejje.domain.Spot
import com.canis.hejje.domain.Split
import com.canis.hejje.domain.TimePick
import com.canis.hejje.domain.Vehicle
import com.canis.hejje.domain.Way
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.components.LocalGarage
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.rememberFormatter
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** The words and rounded figures of Analyse. Rounding happens here, once, and nowhere before. */
class AnalyseText(private val context: Context, val f: Formatter, private val vehicles: List<Vehicle>, private val locale: Locale) {
    private fun s(id: Int, vararg a: Any) = context.getString(id, *a)
    private fun date(pattern: String, d: java.time.temporal.TemporalAccessor) = DateTimeFormatter.ofPattern(pattern, locale).format(d)

    fun measure(m: Measure): String = s(
        when (m) {
            Measure.TRIPS -> R.string.insights_trips
            Measure.DISTANCE -> R.string.stat_distance
            Measure.TOTAL_TIME -> R.string.stat_total_time
            Measure.MOVING -> R.string.stat_moving
            Measure.STANDING -> R.string.stat_idle
            Measure.CLIMB -> R.string.stat_gain
            Measure.AVERAGE_SPEED -> R.string.stat_avg_speed
            Measure.TOP_SPEED -> R.string.stat_max_speed
            Measure.CRUISING -> R.string.analyse_cruising
            Measure.HARD_BRAKES -> R.string.analyse_hard_brakes
            Measure.HARD_ACCELS -> R.string.analyse_hard_accels
            Measure.FUEL -> R.string.analyse_fuel
            Measure.ECONOMY -> R.string.obd_economy
            Measure.IDLE_FUEL -> R.string.analyse_idle_fuel
            Measure.COOLANT -> R.string.obd_coolant_peak
            Measure.WARM_UP -> R.string.obd_warm_up
            Measure.RPM -> R.string.analyse_rpm
            Measure.PEAK_RPM -> R.string.analyse_peak_rpm
            Measure.BATTERY -> R.string.analyse_battery
        },
    )

    fun way(w: Way): String = s(
        when (w) {
            Way.TOTAL -> R.string.analyse_total
            Way.AVERAGE -> R.string.analyse_average
            Way.HIGHEST -> R.string.analyse_highest
            Way.LOWEST -> R.string.analyse_lowest
            Way.PER_100_KM -> R.string.analyse_per_100
        },
    )

    /** "Distance" for the way it is usually shown, else "Distance, average". */
    fun pick(p: Pick): String = if (p.way == p.measure.ways[0]) measure(p.measure) else s(R.string.analyse_pick, measure(p.measure), way(p.way).lowercase(locale))

    fun split(x: Split): String = s(
        when (x) {
            Split.NONE -> R.string.analyse_split_none
            Split.TRIP -> R.string.analyse_split_trip
            Split.DAY -> R.string.analyse_split_day
            Split.WEEK -> R.string.period_week
            Split.MONTH -> R.string.period_month
            Split.YEAR -> R.string.period_year
            Split.WEEKDAY -> R.string.analyse_split_weekday
            Split.HOUR -> R.string.analyse_split_hour
            Split.VEHICLE -> R.string.analyse_split_vehicle
            Split.PLACE -> R.string.analyse_split_place
            Split.TAG -> R.string.analyse_split_tag
        },
    )

    fun value(p: Pick, c: Cell): String {
        if (c.mixed) return s(R.string.analyse_mixed)
        return value(p, c.value ?: return NONE, c.unit)
    }

    private fun value(p: Pick, v: Double, unit: String?): String = when (p.measure) {
        Measure.TRIPS -> whole(v)
        Measure.HARD_BRAKES, Measure.HARD_ACCELS -> if (p.way == Way.PER_100_KM) decimal(if (f.miles) v * MILE_KM else v, 1) else whole(v)
        Measure.DISTANCE -> f.distance(v)
        Measure.TOTAL_TIME, Measure.MOVING, Measure.STANDING, Measure.WARM_UP -> f.duration(v.roundToLong())
        Measure.CLIMB -> f.height(v.toFloat())
        Measure.AVERAGE_SPEED, Measure.TOP_SPEED, Measure.CRUISING -> f.speed(v.toFloat())
        Measure.FUEL, Measure.IDLE_FUEL -> decimal(v, if (v < 10) 2 else 1) + " " + (unit ?: "L")
        Measure.ECONOMY -> ObdFormat.economy(v.toFloat(), unit ?: "L", f.miles)
        Measure.COOLANT -> "${v.roundToInt()} °C"
        Measure.RPM, Measure.PEAK_RPM -> whole(v) + " rpm"
        Measure.BATTERY -> decimal(v, 1) + " V"
    }

    fun whole(v: Double): String = String.format(locale, "%,d", v.roundToLong())
    fun decimal(v: Double, n: Int): String = String.format(locale, "%,.${n}f", v)

    /** A group's full name: "November 2026", "Friday", "18:00 to 19:00". */
    fun group(split: Split, g: AnalyseGroup, today: LocalDate): String = when (val k = g.key) {
        is LocalDate -> when (split) {
            Split.DAY -> f.dayLabel(k, today)
            Split.WEEK -> s(R.string.analyse_week_of, date(if (k.year == today.year) "d MMM" else "d MMM yyyy", k))
            Split.MONTH -> date("LLLL yyyy", k)
            else -> k.year.toString()
        }
        is DayOfWeek -> k.getDisplayName(TextStyle.FULL_STANDALONE, locale)
        is Int -> s(R.string.analyse_hour, "%02d:00".format(k), "%02d:00".format((k + 1) % 24))
        is Long -> if (split == Split.VEHICLE) vehicle(k) else g.trips.firstOrNull()?.let { trip(it, today) } ?: NONE
        else -> k.toString().ifEmpty { s(if (split == Split.TAG) R.string.analyse_no_tag else R.string.analyse_no_place) }
    }

    /** Under a column, where there is little room. */
    fun short(split: Split, g: AnalyseGroup, before: AnalyseGroup?): String = when (val k = g.key) {
        is LocalDate -> when (split) {
            Split.DAY -> if (before == null || (before.key as LocalDate).month != k.month) date("d MMM", k) else k.dayOfMonth.toString()
            Split.WEEK -> date("d MMM", k)
            Split.MONTH -> if (before != null && (before.key as LocalDate).year != k.year) date("LLL ''yy", k) else date("LLL", k)
            else -> k.year.toString()
        }
        is DayOfWeek -> k.getDisplayName(TextStyle.SHORT_STANDALONE, locale)
        is Int -> k.toString()
        else -> g.trips.firstOrNull()?.let { date("d MMM", it.start) }.orEmpty()
    }

    fun vehicle(id: Long): String = Garage.of(vehicles, id).label(context)

    fun trip(t: DriveFacts, today: LocalDate): String = f.dayLabel(t.start.toLocalDate(), today) + ", " + date("HH:mm", t.start)

    fun time(t: TimePick, today: LocalDate): String = when (t.kind) {
        TimePick.Kind.ALL -> s(R.string.analyse_all_time)
        TimePick.Kind.WEEK -> when (t.n) {
            0 -> s(R.string.this_week)
            1 -> s(R.string.period_last_week)
            else -> t.range(today).let { (a, b) -> day(a!!.toLocalDate(), today) + " – " + day(b!!.toLocalDate().minusDays(1), today) }
        }
        TimePick.Kind.MONTH -> when (t.n) {
            0 -> s(R.string.analyse_this_month)
            1 -> s(R.string.analyse_last_month)
            else -> date("LLLL yyyy", t.range(today).first!!)
        }
        TimePick.Kind.YEAR -> when (t.n) {
            0 -> s(R.string.analyse_this_year)
            1 -> s(R.string.analyse_last_year)
            else -> t.range(today).first!!.year.toString()
        }
        TimePick.Kind.LAST_DAYS -> s(R.string.analyse_last_days, t.n)
        TimePick.Kind.RANGE -> t.range(today).let { (a, b) ->
            when {
                a != null && b != null -> moment(a, today, false) + " – " + moment(b, today, true)
                a != null -> s(R.string.analyse_from, moment(a, today, false))
                b != null -> s(R.string.analyse_until, moment(b, today, true))
                else -> s(R.string.analyse_all_time)
            }
        }
    }

    fun day(d: LocalDate, today: LocalDate): String = date(if (d.year == today.year) "d MMM" else "d MMM yyyy", d)

    /** A whole day without its hours; [end]: midnight belongs to the day before. */
    private fun moment(t: LocalDateTime, today: LocalDate, end: Boolean): String =
        if (t.toLocalTime() == LocalTime.MIDNIGHT) day(if (end) t.toLocalDate().minusDays(1) else t.toLocalDate(), today) else day(t.toLocalDate(), today) + " " + date("HH:mm", t)

    fun days(l: List<Int>): String = when (l.sorted()) {
        listOf(1, 2, 3, 4, 5) -> s(R.string.analyse_workdays)
        listOf(6, 7) -> s(R.string.analyse_weekend)
        else -> l.sorted().joinToString(", ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT_STANDALONE, locale) }
    }

    fun clock(min: Int): String = "%02d:%02d".format(Locale.ROOT, min / 60 % 24, min % 60)

    fun hours(from: Int?, until: Int?): String? = when {
        from == null && until == null || from == until -> null
        from == null -> s(R.string.analyse_before, clock(until!!))
        until == null -> s(R.string.analyse_after, clock(from))
        else -> clock(from) + " – " + clock(until)
    }

    fun distance(min: Double?, max: Double?): String? = when {
        min != null && max != null -> f.distance(min) + " – " + f.distance(max)
        min != null -> s(R.string.analyse_at_least, f.distance(min))
        max != null -> s(R.string.analyse_at_most, f.distance(max))
        else -> null
    }

    fun spot(p: Spot): String = s(R.string.analyse_within, p.radiusM, p.name.ifBlank { s(R.string.analyse_a_spot) })

    fun only(o: Only): String = listOfNotNull(
        when { o.who == Only.PASSENGER -> s(R.string.passenger); o.who.startsWith("v") -> vehicle(o.who.drop(1).toLongOrNull() ?: -1); else -> null },
        o.spot?.let(::spot), o.place, o.tag, o.days.takeIf { it.isNotEmpty() }?.let(::days), hours(o.fromMin, o.untilMin), distance(o.minM, o.maxM),
    ).joinToString("  ·  ").ifEmpty { s(R.string.analyse_all_trips) }

    fun show(l: List<Pick>): String = l.joinToString(", ") { pick(it) }

    /** What a saved view shows, in one line. */
    fun about(v: AnalyseView, today: LocalDate): String = listOfNotNull(
        show(v.show), s(R.string.analyse_by, split(v.split).lowercase(locale)).takeIf { v.split != Split.NONE }, time(v.time, today).takeIf { v.time.kind != TimePick.Kind.ALL },
        only(v.only).takeIf { v.only != Only() },
    ).joinToString("  ·  ")

    fun standsOut(w: Way, name: String): String = s(if (w == Way.LOWEST) R.string.analyse_lowest_is else if (w == Way.TOTAL) R.string.analyse_most_is else R.string.analyse_highest_is, name)
    fun known(n: Int, of: Int): String = s(R.string.analyse_known, n, of)
    fun unknown(): String = s(R.string.analyse_unknown)

    companion object {
        /** Not known. */
        const val NONE = "–"
        const val MILE_KM = 1.609344
    }
}

@Composable
fun rememberAnalyseText(miles: Boolean): AnalyseText {
    val context = LocalContext.current
    val f = rememberFormatter(miles)
    val garage = LocalGarage.current
    val locale = LocalConfiguration.current.locales[0]
    return remember(f, garage, locale) { AnalyseText(context, f, garage, locale) }
}
