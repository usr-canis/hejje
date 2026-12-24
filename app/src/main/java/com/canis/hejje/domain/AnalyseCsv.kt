package com.canis.hejje.domain

import java.time.format.DateTimeFormatter

/** What Analyse shows, for a spreadsheet: unrounded, one unit for each column, named in its title. */
object AnalyseCsv {
    private const val MILE = 1609.344

    /** One row for each group, as on the page, or a single one without a split. */
    fun table(r: AnalyseResult, miles: Boolean, name: (AnalyseGroup) -> String): String {
        val picks = r.view.show.withIndex().filter { it.value.measure != Measure.TRIPS }
        val fuels = r.trips.mapNotNull { it.fuelUnit }.distinct()
        // Litres for one row and kilograms for another: each row then says which.
        val differs = fuels.size > 1 && picks.any { it.value.measure.fuel }
        val kg = if (differs) null else fuels == listOf("kg")
        val split = r.view.split
        val columns = listOfNotNull(split.name.lowercase().takeIf { split != Split.NONE }) + "trips" + picks.flatMap { (_, p) -> title(p, miles, kg).let { listOf(it, "$it, trips known") } } + listOfNotNull("fuel unit".takeIf { differs })
        fun row(trips: Int, cells: List<Cell>) = listOf<Any?>(trips) + picks.flatMap { (i, p) -> listOf(cells[i].value?.let { it * unit(p, miles) }, cells[i].known) } +
            if (differs) listOf(cells.firstNotNullOfOrNull { it.unit }) else emptyList()
        val rows = if (split == Split.NONE) listOf(row(r.trips.size, r.all)) else r.groups.map { g ->
            // Days, weeks and months as dates, which sort.
            listOf<Any?>(if (g.key is java.time.LocalDate || g.key is Int) g.key.toString() else if (split == Split.TRIP) STAMP.format(g.trips[0].start) else name(g)) + row(g.trips.size, g.cells)
        }
        return Csv.text(columns, rows.asSequence())
    }

    /** One row for each trip shown, with all that is known of it; near a spot, of what happened there. */
    fun trips(r: AnalyseResult, miles: Boolean, vehicle: (Long) -> String): String {
        val measures = Measure.entries.filter { it != Measure.TRIPS && (r.view.only.spot == null || it.atSpot) }
        val columns = listOf("started", "from", "to", "vehicle", "passenger", "tags") + measures.map { title(Pick(it, it.ways[0]), miles, null, plain = true) } + "fuel unit"
        val rows = r.trips.sortedBy { it.start }.asSequence().map { t ->
            listOf<Any?>(STAMP.format(t.start), t.from, t.to, vehicle(t.vehicleId), if (t.passenger) 1 else 0, t.tags.joinToString("; ").ifEmpty { null }) +
                measures.map { m -> Analyse.of(m, t)?.let { it * unit(Pick(m, m.ways[0]), miles) } } + t.fuelUnit
        }
        return Csv.text(columns, rows)
    }

    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /** What a figure's base unit is multiplied with. */
    internal fun unit(p: Pick, miles: Boolean): Double = when (p.measure) {
        Measure.DISTANCE -> 1 / if (miles) MILE else 1000.0
        Measure.TOTAL_TIME, Measure.MOVING, Measure.STANDING, Measure.WARM_UP -> 1 / 60_000.0
        Measure.CLIMB -> if (miles) 1 / 0.3048 else 1.0
        Measure.AVERAGE_SPEED, Measure.TOP_SPEED, Measure.CRUISING -> if (miles) 3600 / MILE else 3.6
        Measure.HARD_BRAKES, Measure.HARD_ACCELS -> if (p.way == Way.PER_100_KM && miles) MILE / 1000 else 1.0
        Measure.ECONOMY -> if (miles) 1000 / MILE else 1.0
        else -> 1.0
    }

    /** @param kg the fuel is weighed; null: it differs by row, and the row says which */
    private fun title(p: Pick, miles: Boolean, kg: Boolean?, plain: Boolean = false): String {
        val d = if (miles) "mi" else "km"
        val fuel = when (kg) { null -> "unit"; true -> "kg"; false -> "L" }
        val name = when (p.measure) {
            Measure.TRIPS -> "trips"
            Measure.DISTANCE -> "distance ($d)"
            Measure.TOTAL_TIME -> "total time (min)"
            Measure.MOVING -> "moving (min)"
            Measure.STANDING -> "standing still (min)"
            Measure.CLIMB -> if (miles) "climbed (ft)" else "climbed (m)"
            Measure.AVERAGE_SPEED -> "average speed ($d/h)"
            Measure.TOP_SPEED -> "top speed ($d/h)"
            Measure.CRUISING -> "cruising ($d/h)"
            Measure.HARD_BRAKES -> "hard braking"
            Measure.HARD_ACCELS -> "hard acceleration"
            Measure.FUEL -> "fuel used ($fuel)"
            Measure.ECONOMY -> "economy ($d/$fuel)"
            Measure.IDLE_FUEL -> "fuel while idling ($fuel)"
            Measure.COOLANT -> "coolant peak (°C)"
            Measure.WARM_UP -> "warm-up (min)"
            Measure.RPM -> "average RPM"
            Measure.PEAK_RPM -> "top RPM"
            Measure.BATTERY -> "battery at start (V)"
        }
        return if (plain) name else name + ", " + when (p.way) { Way.TOTAL -> "total"; Way.AVERAGE -> "average"; Way.HIGHEST -> "highest"; Way.LOWEST -> "lowest"; Way.PER_100_KM -> "per 100 $d" }
    }
}
