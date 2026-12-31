package com.canis.hejje.domain

import com.canis.hejje.data.db.TripEntity

/** Several trips chosen to become one: may they, and if not, why. Joining never leaves anything out without a word. */
object Joining {
    enum class No { ONE, OTHER_VEHICLE, SKIPPED, OVERLAP }

    /** [between]: the drives of the same vehicle that lie between the chosen ones and were not chosen. */
    class Check(val no: No?, val between: List<Long> = emptyList())

    /** @param vehicle the vehicle a trip belongs to; trips from before the garage have none of their own. */
    fun check(chosen: Set<Long>, all: List<TripEntity>, vehicle: (Long?) -> Long): Check {
        val mine = all.filter { it.id in chosen }.sortedBy { it.startTime }
        if (mine.size < 2) return Check(No.ONE)
        if (mine.distinctBy { vehicle(it.vehicleId) to it.passenger }.size > 1) return Check(No.OTHER_VEHICLE)
        if (mine.zipWithNext().any { (a, b) -> b.startTime < a.endTime }) return Check(No.OVERLAP)
        val from = mine.first().startTime
        val to = mine.last().startTime
        val between = all.filter { it.id !in chosen && it.startTime in from..to && vehicle(it.vehicleId) == vehicle(mine[0].vehicleId) && it.passenger == mine[0].passenger }
        return if (between.isEmpty()) Check(null) else Check(No.SKIPPED, between.map { it.id })
    }
}
