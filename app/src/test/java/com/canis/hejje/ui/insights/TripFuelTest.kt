package com.canis.hejje.ui.insights

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripFuelTest {
    @Test fun fuelIsAddedForEachUnit_andEconomyIsAllByAll() {
        val sum = TripFuel.sum(listOf(TripFuel("L", 2.0, 0.2, 20_000.0, 1.0), TripFuel("L", 6.0, null, 90_000.0, 5.0), TripFuel("kg", 1.0, 0.1, 25_000.0, 1.0)))
        assertEquals("litres and kilograms stay apart", listOf("L" to 8.0, "kg" to 1.0), sum.map { it.unit to it.fuel })
        // 110 km by 6 L, not the average of 20 and 18.
        assertEquals(110 / 6.0, sum[0].economy!!, 1e-9)
        assertEquals(0.2, sum[0].idle!!, 1e-9)
        assertNull(TripFuel.sum(listOf(TripFuel("L", 1.0, null, 0.0, 0.0))).single().let { it.economy ?: it.idle })
    }
}
