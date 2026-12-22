package com.canis.hejje.ui.trips

import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.data.db.TripWithTags
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class MonthsTest {
    private fun day(date: String, vararg metres: Double) = DayGroup(LocalDate.parse(date), metres.map { trip(it) })

    private fun trip(m: Double) = TripWithTags(
        TripEntity(
            uuid = "u", startTime = 0, endTime = 1, distanceM = m, movingMs = 1, idleMs = 0, stoppedMs = 0, maxSpeed = 0f, stopCount = 0, stopMs = 0,
            elevGain = 0f, elevLoss = 0f, altMin = null, altMax = null, hardBrakes = 0, hardAccels = 0, smoothness = 0, bands = "", nightShare = 0f,
            startLat = 0.0, startLon = 0.0, endLat = 0.0, endLon = 0.0, thumb = ByteArray(0), segmentCount = 1, baro = false,
        ),
        emptyList(),
    )

    @Test fun eachMonth_addsUp_andPointsAtItsNewestDay() {
        val m = tripMonths(listOf(day("2026-12-20", 5.0, 6.0), day("2026-12-02", 7.0), day("2026-11-30", 1.0), day("2025-11-03", 2.0)))
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11), YearMonth.of(2025, 11)), m.map { it.month })
        assertEquals(listOf(18.0, 1.0, 2.0), m.map { it.distanceM })
        // Rows: day, 2 trips, day, 1 trip, then November.
        assertEquals(listOf(0, 5, 7), m.map { it.index })
    }
}
