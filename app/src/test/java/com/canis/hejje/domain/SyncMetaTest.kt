package com.canis.hejje.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class SyncMetaTest {
    private val base = mapOf("obdAdapters" to "old", "theme" to "0")

    @Test fun whoeverChangedAValueIsRight_andThisDeviceWhenBothDid() {
        val mine = mapOf("obdAdapters" to "added here", "theme" to "0")
        val theirs = mapOf("obdAdapters" to "old", "theme" to "2")
        assertEquals(mapOf("obdAdapters" to "added here", "theme" to "2"), SyncMeta.settings(mine, theirs, base, joining = false))
        assertEquals("a", SyncMeta.pick("a", "b", "c"))
        // A phone that updated and never kept a base is not overwritten; an empty new device takes what is there.
        assertEquals("a", SyncMeta.pick("a", "b", null))
        assertEquals("b", SyncMeta.pick("a", "b", null, joining = true))
    }

    @Test fun noVehicleIsLost_exceptOneRemovedHere() {
        fun v(id: Long, name: String) = Vehicle(id, name, VehicleKind.CAR)
        val out = SyncMeta.vehicles(listOf(v(1, "A"), v(3, "C")), listOf(v(1, "A"), v(2, "B"), v(4, "D")), listOf(v(1, "A"), v(2, "B")), joining = false)
        assertEquals(setOf("A", "C", "D"), out.map { it.name }.toSet())
    }
}
