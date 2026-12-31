package com.canis.hejje.data

import com.canis.hejje.R
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.domain.FaultCodes
import com.canis.hejje.domain.NewFault

/** Finds what the car's own check said on a drive and had not said on the one before. */
class NewFaults(private val trips: TripRepository) {
    /** Null when there is nothing new, and when nothing was read. */
    suspend fun of(trip: TripEntity): NewFault? {
        if (trip.passenger) return null
        val now = read(trip.id)?.takeIf { it.lamp || it.codes.isNotEmpty() } ?: return null
        val vehicle = trips.vehicleOf(trip.vehicleId).id
        val earlier = trips.all().filter { it.startTime < trip.startTime && !it.passenger && trips.vehicleOf(it.vehicleId).id == vehicle }.sortedByDescending { it.startTime }
        // The last drive on which it was read: one without the adapter says nothing about it.
        for (t in earlier.take(LOOK_BACK)) read(t.id)?.let { return NewFault.of(now, it) }
        return NewFault.of(now, null)
    }

    /** Null: not read on this drive. */
    private suspend fun read(id: Long): NewFault.Read? {
        val all = trips.segments(id).mapNotNull { it.data.obd }
        val lamp = all.any { it.mil }
        val codes = all.flatMap { it.codes }.distinct()
        return if (lamp || codes.isNotEmpty() || trips.raw(id).any { r -> r.codes.any { it != null } }) NewFault.Read(lamp, codes) else null
    }

    companion object {
        private const val LOOK_BACK = 30

        /** "Check engine light on: P0301, Cylinder 1 misfires". [say] gives a string of the app. */
        fun text(f: NewFault, known: FaultCodes?, say: (Int, Array<Any>) -> String): String {
            val first = f.codes.firstOrNull() ?: return say(R.string.fault_lamp, emptyArray())
            val what = listOfNotNull(first, FaultCodes.misfireOf(first)?.let { say(R.string.fault_misfire, arrayOf(it)) } ?: known?.of(first)?.short).joinToString(", ") + if (f.codes.size > 1) " " + say(R.string.wild_and_more, arrayOf(f.codes.size - 1)) else ""
            return say(if (f.lamp) R.string.fault_lamp_code else R.string.fault_code, arrayOf(what))
        }
    }
}
