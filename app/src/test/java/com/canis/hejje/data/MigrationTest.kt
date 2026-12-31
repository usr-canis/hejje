package com.canis.hejje.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.canis.hejje.HejjeApp
import com.canis.hejje.data.db.HejjeDb
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Upgrading a real version-1 database (what 1.0.x phones have) must keep every trip and place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MigrationTest {
    private val name = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), HejjeDb::class.java)

    @Test fun version1To6_keepsTripsZonesAndUnsavedPoints() {
        helper.createDatabase(name, 1).apply {
            execSQL(
                "INSERT INTO trips (id, uuid, startTime, endTime, distanceM, movingMs, idleMs, stoppedMs, maxSpeed, stopCount, stopMs, " +
                    "elevGain, elevLoss, altMin, altMax, hardBrakes, hardAccels, smoothness, bands, nightShare, startLat, startLon, endLat, " +
                    "endLon, startPlace, endPlace, note, thumb, segmentCount, baro) VALUES (7, 'u-7', 1000, 2000, 12400.0, 900000, 0, 0, " +
                    "20.0, 0, 0, 0, 0, NULL, NULL, 0, 0, 90, '0,0,0,0,0', 0, 12.9, 77.6, 12.95, 77.65, 'Haralur', NULL, 'kept', X'', 1, 0)",
            )
            execSQL("INSERT INTO zones (id, name, lat, lon, radiusM) VALUES (3, 'Home', 12.9, 77.6, 300.0)")
            execSQL("INSERT INTO raw_points (session, t, lat, lon, alt, speed, acc, pressure, speedAcc) VALUES ('s1', 5, 12.9, 77.6, NULL, 3.0, 5.0, NULL, NULL)")
            close()
        }
        // Room checks that the upgraded tables exactly match what version 2 expects.
        helper.runMigrationsAndValidate(name, 2, true, HejjeDb.MIGRATION_1_2).close()

        val app = ApplicationProvider.getApplicationContext<HejjeApp>()
        helper.runMigrationsAndValidate(name, 3, true, HejjeDb.MIGRATION_2_3).close()
        helper.runMigrationsAndValidate(name, 4, true, HejjeDb.MIGRATION_3_4).close()
        helper.runMigrationsAndValidate(name, 5, true, HejjeDb.MIGRATION_4_5).close()
        helper.runMigrationsAndValidate(name, 6, true, HejjeDb.MIGRATION_5_6).close()
        helper.runMigrationsAndValidate(name, 7, true, HejjeDb.MIGRATION_6_7).close()
        helper.runMigrationsAndValidate(name, 8, true, HejjeDb.MIGRATION_7_8).close()
        helper.runMigrationsAndValidate(name, 9, true, HejjeDb.MIGRATION_8_9).close()
        helper.runMigrationsAndValidate(name, 10, true, HejjeDb.MIGRATION_9_10).close()
        helper.runMigrationsAndValidate(name, 11, true, HejjeDb.MIGRATION_10_11).close()
        helper.runMigrationsAndValidate(name, 12, true, HejjeDb.MIGRATION_11_12).close()
        helper.runMigrationsAndValidate(name, 13, true, HejjeDb.MIGRATION_12_13).close()
        helper.runMigrationsAndValidate(name, 14, true, HejjeDb.MIGRATION_13_14).close()
        helper.runMigrationsAndValidate(name, 15, true, HejjeDb.MIGRATION_14_15).close()
        val db = Room.databaseBuilder(app, HejjeDb::class.java, name)
            .addMigrations(HejjeDb.MIGRATION_1_2, HejjeDb.MIGRATION_2_3, HejjeDb.MIGRATION_3_4, HejjeDb.MIGRATION_4_5, HejjeDb.MIGRATION_5_6, HejjeDb.MIGRATION_6_7, HejjeDb.MIGRATION_7_8, HejjeDb.MIGRATION_8_9, HejjeDb.MIGRATION_9_10, HejjeDb.MIGRATION_10_11, HejjeDb.MIGRATION_11_12, HejjeDb.MIGRATION_12_13, HejjeDb.MIGRATION_13_14, HejjeDb.MIGRATION_14_15).allowMainThreadQueries().build()
        runBlocking {
            val trip = db.trips().trip(7)!!
            assertEquals("kept", trip.note)
            assertEquals(12400.0, trip.distanceM, 0.0)
            assertNull("route shape is filled in later by the stats upgrade", trip.circuity)
            assertNull("trips recorded before OBD have no fuel", trip.fuel)
            assertNull(trip.obdShare)
            assertNull("trips from before the garage belong to the first vehicle", trip.vehicleId)
            assertFalse(trip.passenger)
            assertTrue("no OBD readings carried over", db.obd().sessions().isEmpty())
            val zone = db.zones().all().single()
            assertEquals("Home", zone.name)
            assertEquals("pin", zone.icon)
            assertTrue("old privacy zones stay hidden on shared maps", zone.hide)
            assertNull(zone.tag)
            assertEquals(0, zone.rating)
            assertTrue(db.stopAsks().since(0).isEmpty())
            assertNull("old fixes have no fused values", db.raw().points("s1").single().fSpeed)
            val point = db.raw().points("s1").single()
            assertNull(point.sLon)
            assertEquals(3.0f, point.speed!!, 0f)
            assertTrue(db.log().recent(0).isEmpty())
        }
        db.close()
    }

    /** A phone may skip any number of updates: every version the app ever had opens, with its trip. */
    @Test fun everyEarlierVersion_opensInThisOne() {
        val all = arrayOf(
            HejjeDb.MIGRATION_1_2, HejjeDb.MIGRATION_2_3, HejjeDb.MIGRATION_3_4, HejjeDb.MIGRATION_4_5, HejjeDb.MIGRATION_5_6, HejjeDb.MIGRATION_6_7,
            HejjeDb.MIGRATION_7_8, HejjeDb.MIGRATION_8_9, HejjeDb.MIGRATION_9_10, HejjeDb.MIGRATION_10_11, HejjeDb.MIGRATION_11_12, HejjeDb.MIGRATION_12_13, HejjeDb.MIGRATION_13_14, HejjeDb.MIGRATION_14_15,
        )
        for (version in 1 until HejjeDb.VERSION) {
            val file = "from-$version.db"
            helper.createDatabase(file, version).apply {
                // Every column that must have a value gets one, whatever this version calls them.
                val columns = query("PRAGMA table_info(trips)").use { c ->
                    buildList { while (c.moveToNext()) if (c.getInt(3) == 1 && c.getString(1) !in setOf("id", "uuid", "distanceM")) add(c.getString(1) to if (c.getString(2) == "TEXT") "'x'" else "0") }
                }
                execSQL("INSERT INTO trips (id, uuid, distanceM${columns.joinToString("") { ", " + it.first }}) VALUES (7, 'u-7', 12400.5${columns.joinToString("") { ", " + it.second }})")
                close()
            }
            helper.runMigrationsAndValidate(file, HejjeDb.VERSION, true, *all).use { db ->
                db.query("SELECT uuid, distanceM FROM trips").use { c -> assertTrue(c.moveToFirst()); assertEquals("u-7", c.getString(0)); assertEquals(12400.5, c.getDouble(1), 0.0) }
                for (new in listOf("saved_views", "moments", "routes")) db.query("SELECT count(*) FROM $new").use { c -> c.moveToFirst(); assertEquals("from $version", 0, c.getInt(0)) }
            }
        }
    }
}
