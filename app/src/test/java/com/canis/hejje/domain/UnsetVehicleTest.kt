package com.canis.hejje.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "Not set" vehicle, and picking the vehicle from the devices connected. */
class UnsetVehicleTest {
    private val car = Vehicle(1, "Swift", VehicleKind.CAR, listOf(BtDevice("AA:01", "Swift")))
    private val bike = Vehicle(2, "Pulsar", VehicleKind.MOTORBIKE, listOf(BtDevice("HH:01", "Helmet")))
    private val scooter = Vehicle(3, "Activa", VehicleKind.SCOOTER, listOf(BtDevice("HH:01", "Helmet")))

    // ---- Not set vehicle ----

    @Test fun unsetVehicle_isItsOwnThing() {
        val garage = listOf(car, bike)
        assertTrue(Garage.of(garage, Vehicle.UNSET_ID).unset)
        assertFalse(Garage.of(garage, 1).unset)
        // A trip from before vehicles (null) is still the first vehicle, not "Not set".
        assertEquals(car.id, Garage.of(garage, null).id)
        assertFalse(Vehicle.UNSET.obd)
    }

    @Test fun connectedDevice_picksTheVehicleOnlyWhenItIsClear() {
        val garage = listOf(car, bike, scooter)
        assertEquals(car.id, Garage.forConnected(garage, setOf("AA:01"))?.id)
        // The helmet is shared by the motorbike and the scooter: not clear, so not set.
        assertNull(Garage.forConnected(garage, setOf("HH:01")))
        // Two vehicles connected at once: not clear either.
        assertNull(Garage.forConnected(listOf(car, bike), setOf("AA:01", "HH:01")))
        assertNull(Garage.forConnected(garage, emptySet()))
    }
}
