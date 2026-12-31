package com.canis.hejje.domain

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.cos

/**
 * The same view as a query on the tables of `AnalyseDb`: to read, change and learn from. It works the
 * figures out in the database, apart from [Analyse], so each checks the other in the tests.
 */
object AnalyseSql {
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /**
     * @param mixed some trips burn litres and others kilograms: these are then never added up
     * @param live "last month" is written as such, counted by the database from the day the query runs; else as its dates
     */
    fun of(view: AnalyseView, today: LocalDate, mixed: Boolean = false, live: Boolean = false): String {
        val spot = view.only.spot
        val key = key(view.split)
        val columns = listOfNotNull(key?.first) + (if (view.split == Split.TRIP) emptyList() else listOf("count(*) as trips")) +
            view.show.filter { it.measure != Measure.TRIPS || view.split == Split.TRIP }.map { column(it, view.split == Split.TRIP, spot, mixed) }
        return buildString {
            if (spot != null) append(here(spot)).append('\n')
            append("select ").append(columns.distinct().joinToString(",\n  ")).append("\nfrom trips t")
            if (spot != null) append("\njoin here h on h.trip_id = t.id")
            if (view.split == Split.TAG) append("\nleft join trip_tags g on g.trip_id = t.id")
            where(view, today, live).takeIf { it.isNotEmpty() }?.let { append("\nwhere ").append(it.joinToString("\n  and ")) }
            if (key != null && view.split != Split.TRIP) append("\ngroup by ").append(key.second)
            when {
                key == null -> {}
                view.split.inOrder -> append("\norder by ").append(key.second)
                else -> view.show.firstOrNull().let { first ->
                    append("\norder by ").append(if (first == null || first.measure == Measure.TRIPS) "2 desc" else if (first.way == Way.LOWEST) "3" else "3 desc")
                }
            }
        }
    }

    /** What to show for a group, and what to group by. */
    private fun key(s: Split): Pair<String, String>? = when (s) {
        Split.NONE -> null
        Split.TRIP -> "t.id, t.started, t.from_place, t.to_place" to "t.started, t.id"
        Split.DAY -> "t.date" to "t.date"
        Split.WEEK -> "t.week" to "t.week"
        Split.MONTH -> "t.month" to "t.month"
        Split.YEAR -> "t.year" to "t.year"
        Split.WEEKDAY -> "t.weekday" to "t.day_no"
        Split.HOUR -> "t.hour" to "t.hour"
        Split.VEHICLE -> "t.vehicle" to "t.vehicle_id"
        Split.PLACE -> "t.to_place" to "t.to_place"
        Split.TAG -> "g.tag" to "g.tag"
    }

    private fun column(p: Pick, single: Boolean, spot: Spot?, mixed: Boolean): String {
        val m = p.measure
        val h = if (spot != null) "h" else "t"
        val name = when (m) {
            Measure.TRIPS -> "trips"
            Measure.DISTANCE -> "km"
            Measure.TOTAL_TIME -> "total_min"
            Measure.MOVING -> "moving_min"
            Measure.STANDING -> "standing_min"
            Measure.CLIMB -> "climb_m"
            Measure.AVERAGE_SPEED -> "avg_kmh"
            Measure.TOP_SPEED -> "top_kmh"
            Measure.CRUISING -> "cruise_kmh"
            Measure.HARD_BRAKES -> "hard_brakes"
            Measure.HARD_ACCELS -> "hard_accels"
            Measure.FUEL -> "fuel_l"
            Measure.ECONOMY -> "kmpl"
            Measure.IDLE_FUEL -> "idle_fuel_l"
            Measure.COOLANT -> "peak_coolant_c"
            Measure.WARM_UP -> "warmup_min"
            Measure.RPM -> "avg_rpm"
            Measure.PEAK_RPM -> "peak_rpm"
            Measure.BATTERY -> "start_volts"
        }
        val one = when {
            m == Measure.TRIPS -> "1"
            spot != null && (m == Measure.HARD_BRAKES || m == Measure.HARD_ACCELS) ->
                "(select case when t.$name is not null then count(*) end from hard_events e where e.trip_id = t.id and e.kind = '${if (m == Measure.HARD_BRAKES) "brake" else "accelerate"}'\n    and ${circle(spot, "e.")})"
            else -> "$h.$name"
        }
        // Only the way on which one could have been seen.
        val hardKm = "case when t.$name is not null then $h.km end"
        if (single) return when {
            p.way == Way.PER_100_KM -> "case when t.km >= 10 then $one / t.km * 100 end as ${name}_per_100_km"
            m == Measure.ECONOMY && (p.way == Way.HIGHEST || p.way == Way.LOWEST) -> "case when $h.obd_km >= 2 then $one end as $name"
            else -> "$one as $name"
        }
        val sum = when (p.way) {
            Way.TOTAL -> "sum($one)"
            Way.HIGHEST, Way.LOWEST -> (if (p.way == Way.HIGHEST) "max" else "min") + if (m == Measure.ECONOMY) "(case when $h.obd_km >= 2 then $one end)" else "($one)"
            Way.PER_100_KM -> "case when sum($hardKm) >= 10 then sum($one) / sum($hardKm) * 100 end"
            Way.AVERAGE -> when (m) {
                Measure.AVERAGE_SPEED -> "sum(case when $h.moving_min > 0 then $h.km end) / sum($h.moving_min) * 60"
                Measure.RPM -> "sum($h.avg_rpm * $h.rpm_min) / sum($h.rpm_min)"
                Measure.ECONOMY -> "case when sum($h.obd_fuel_l) > 0.01 then sum($h.obd_km) / sum($h.obd_fuel_l) end"
                else -> "avg($one)"
            }
        }
        val label = when (p.way) {
            Way.TOTAL -> "total_$name"
            Way.HIGHEST -> "highest_$name"
            Way.LOWEST -> "lowest_$name"
            Way.PER_100_KM -> "${name}_per_100_km"
            Way.AVERAGE -> if (name.startsWith("avg_")) name else "avg_$name"
        }
        return (if (mixed && m.fuel) "case when count(distinct case when $h.fuel_l is not null then t.fuel_unit end) <= 1 then $sum end" else sum) + " as $label"
    }

    /** The clock of the phone, as in the tables; SQLite's own now is in UTC. */
    private fun day(vararg step: String) = "date('now', 'localtime'" + step.joinToString("") { ", '$it'" } + ")"

    private fun live(t: TimePick): Pair<String, String>? = when (t.kind) {
        TimePick.Kind.WEEK -> day("-6 days", "weekday 1", "-${7L * t.n} days") to day("-6 days", "weekday 1", "${7 - 7L * t.n} days")
        TimePick.Kind.MONTH -> day("start of month", "-${t.n} months") to day("start of month", "${1L - t.n} months")
        TimePick.Kind.YEAR -> day("start of year", "-${t.n} years") to day("start of year", "${1L - t.n} years")
        TimePick.Kind.LAST_DAYS -> day("${1L - t.n.coerceAtLeast(1)} days") to day("1 days")
        else -> null
    }

    private fun where(view: AnalyseView, today: LocalDate, live: Boolean): List<String> = buildList {
        val o = view.only
        val (from, until) = view.time.range(today)
        fun at(t: LocalDateTime) = "'" + stamp.format(t) + "'"
        add(
            when {
                o.who == Only.PASSENGER -> "t.passenger = 1"
                o.who.startsWith("v") -> "t.passenger = 0 and t.vehicle_id = ${o.who.drop(1).toLongOrNull() ?: -1}"
                else -> "t.passenger = 0"
            },
        )
        val counted = if (live) live(view.time) else null
        if (counted != null) {
            add("t.started >= ${counted.first}")
            add("t.started < ${counted.second}")
        } else {
            from?.let { add("t.started >= ${at(it)}") }
            until?.let { add("t.started < ${at(it)}") }
        }
        if (o.days.isNotEmpty()) add("t.day_no in (" + o.days.sorted().joinToString { (it - 1).toString() } + ")")
        val a = o.fromMin ?: 0
        val b = o.untilMin ?: 1440
        if (a < b) {
            if (a > 0) add("t.start >= '${clock(a)}'")
            if (b < 1440) add("t.start < '${clock(b)}'")
        } else if (a > b) add("(t.start >= '${clock(a)}' or t.start < '${clock(b)}')")
        o.place?.let { add("(t.from_place = ${quote(it)} or t.to_place = ${quote(it)})") }
        o.tag?.let { add("t.id in (select trip_id from trip_tags where tag = ${quote(it)})") }
        o.minM?.let { add("t.km >= ${num(it / 1000)}") }
        o.maxM?.let { add("t.km <= ${num(it / 1000)}") }
    }

    /** What happened in the circle, for each trip that passed through. */
    private fun here(s: Spot) = """
        |with here as (
        |  -- only what happened within ${s.radiusM} m
        |  select trip_id,
        |    sum(metres) / 1000 as km,
        |    sum(moving_sec) / 60 as moving_min,
        |    sum(standing_sec) / 60 as standing_min,
        |    case when sum(moving_sec) > 0 then sum(metres) / sum(moving_sec) * 3.6 end as avg_kmh,
        |    max(max_kmh) as top_kmh,
        |    sum(fuel_ml) / 1000 as fuel_l,
        |    sum(idle_fuel_ml) / 1000 as idle_fuel_l,
        |    sum(case when fuel_sec >= 4 then metres end) / 1000 as obd_km,
        |    sum(case when fuel_sec >= 4 then fuel_ml end) / 1000 as obd_fuel_l,
        |    case when sum(case when fuel_sec >= 4 then fuel_ml end) > 10
        |      then sum(case when fuel_sec >= 4 then metres end) / sum(case when fuel_sec >= 4 then fuel_ml end) end as kmpl,
        |    max(coolant_c) as peak_coolant_c,
        |    max(peak_rpm) as peak_rpm,
        |    case when sum(rpm_sec) > 0 then sum(rpm_moving * rpm_sec) / sum(rpm_sec) end as avg_rpm,
        |    case when sum(rpm_sec) > 0 then sum(rpm_sec) / 60 end as rpm_min
        |  from readings
        |  where ${circle(s, "")}
        |  group by trip_id
        |)
    """.trimMargin()

    /** Metres north and east of the spot, squared and added: a circle. */
    fun circle(s: Spot, of: String): String {
        val y = "(${of}lat - ${num(s.lat)}) * 110540"
        val x = "(${of}lon - ${num(s.lon)}) * ${num(111_320.0 * cos(Math.toRadians(s.lat)))}"
        return "$y * $y + $x * $x <= ${s.radiusM} * ${s.radiusM}"
    }

    private fun clock(min: Int) = "%02d:%02d".format(java.util.Locale.ROOT, min / 60, min % 60)
    private fun quote(s: String) = "'" + s.replace("'", "''") + "'"
    private fun num(v: Double) = BigDecimal(v.toString()).stripTrailingZeros().toPlainString().let { if (v < 0) "($it)" else it }
}
