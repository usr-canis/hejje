package com.canis.hejje.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TripEntity::class, SegmentEntity::class, TagEntity::class, TripTagEntity::class,
        ZoneEntity::class, PlaceEntity::class, RawPointEntity::class, LogEntity::class, StopAskEntity::class, ObdPointEntity::class, RoadSegmentEntity::class, SightingEntity::class,
        TripRawEntity::class, ChangeEntity::class, SavedViewEntity::class,
    ],
    version = 12,
    exportSchema = true,
)
abstract class HejjeDb : RoomDatabase() {
    abstract fun trips(): TripDao
    abstract fun zones(): ZoneDao
    abstract fun places(): PlaceDao
    abstract fun raw(): RawDao
    abstract fun log(): LogDao
    abstract fun stopAsks(): StopAskDao
    abstract fun obd(): ObdDao
    abstract fun roadSegments(): RoadSegmentDao
    abstract fun sightings(): SightingDao
    abstract fun tripRaw(): TripRawDao
    abstract fun changes(): ChangeDao
    abstract fun savedViews(): SavedViewDao

    companion object {
        val PRESET_TAGS = listOf("Work", "Commute", "Road trip", "Errand")

        fun insertPresetTags(db: SupportSQLiteDatabase) {
            PRESET_TAGS.forEach { db.execSQL("INSERT OR IGNORE INTO tags(name, preset) VALUES (?, 1)", arrayOf<Any>(it)) }
        }

        /** 1.2.0: places (icon, hide, tag), the diagnostics log, and phone-sensor columns for GPS fixes. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE zones ADD COLUMN icon TEXT NOT NULL DEFAULT 'pin'")
                db.execSQL("ALTER TABLE zones ADD COLUMN hide INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE zones ADD COLUMN tag TEXT")
                for (column in listOf("sLon", "sMin", "sMax", "sLat")) db.execSQL("ALTER TABLE raw_points ADD COLUMN $column REAL")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `t` INTEGER NOT NULL, " +
                        "`kind` TEXT NOT NULL, `detail` TEXT NOT NULL, `tripId` INTEGER)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_log_t` ON `log` (`t`)")
            }
        }

        /** 1.4.0: route shape (circuity and twistiness) per trip, filled in by the stats upgrade. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN circuity REAL")
                db.execSQL("ALTER TABLE trips ADD COLUMN twistiness REAL")
            }
        }

        /** 1.6.0: food and coffee stops (a rating on places, and the questions asked after parking). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE zones ADD COLUMN rating INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `stop_asks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, " +
                        "`parkedAt` INTEGER NOT NULL, `lat` REAL NOT NULL, `lon` REAL NOT NULL, `state` TEXT NOT NULL, `placeId` INTEGER, " +
                        "`feedback` INTEGER NOT NULL DEFAULT 0)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_stop_asks_at` ON `stop_asks` (`at`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE zones ADD COLUMN purpose TEXT")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE raw_points ADD COLUMN fSpeed REAL")
                db.execSQL("ALTER TABLE raw_points ADD COLUMN fDist REAL")
                db.execSQL("ALTER TABLE raw_points ADD COLUMN fState INTEGER")
            }
        }

        /** OBD adapter: its readings during a recording, and fuel and coverage per trip. Additive only. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN fuel REAL")
                db.execSQL("ALTER TABLE trips ADD COLUMN obdShare REAL")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `obd_points` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `session` TEXT NOT NULL, " +
                        "`t` INTEGER NOT NULL, `speed` REAL, `rpm` REAL, `coolant` REAL, `load` REAL, `throttle` REAL, `maf` REAL, " +
                        "`map` REAL, `iat` REAL, `fuelRate` REAL, `fuelLevel` REAL, `volts` REAL, `mil` INTEGER, `codes` TEXT)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_obd_points_session_t` ON `obd_points` (`session`, `t`)")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN cruising REAL")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `road_segments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`aLat` REAL NOT NULL, `aLon` REAL NOT NULL, `bLat` REAL NOT NULL, `bLon` REAL NOT NULL, `createdAt` INTEGER NOT NULL)",
                )
            }
        }

        /** 1.27.0: the garage. Each trip records its vehicle and whether you were a passenger. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN vehicleId INTEGER")
                db.execSQL("ALTER TABLE trips ADD COLUMN passenger INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 1.41.0: animals the user saw. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS sightings (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, kind TEXT NOT NULL, name TEXT, count INTEGER NOT NULL, " +
                        "lat REAL NOT NULL, lon REAL NOT NULL, time INTEGER NOT NULL, createdAt INTEGER NOT NULL)",
                )
            }
        }

        /** 1.45.0: when a trip was edited, all that was recorded, and the list of changes for GitHub. Additive only. */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN editedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `trip_raw` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tripId` INTEGER NOT NULL, `startTime` INTEGER NOT NULL, " +
                        "`data` BLOB NOT NULL, FOREIGN KEY(`tripId`) REFERENCES `trips`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_trip_raw_tripId` ON `trip_raw` (`tripId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `changes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uuid` TEXT NOT NULL, `deleted` INTEGER NOT NULL, `old` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_changes_uuid` ON `changes` (`uuid`)")
                // Whatever changed since the last backup is not known: each trip is compared once.
                db.execSQL("INSERT INTO changes(uuid, deleted, old) SELECT uuid, 0, 1 FROM trips")
            }
        }

        /** 1.47.0: saved views and queries of Analyse. A new table only. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `saved_views` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uuid` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, `body` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `editedAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_saved_views_uuid` ON `saved_views` (`uuid`)")
            }
        }

        /** Whatever part of the app changes a trip, the database notes it for the next backup. */
        private fun noteChanges(db: SupportSQLiteDatabase) {
            // Taken off and put back: "or replace" does not work inside a trigger, the outer statement's rule counts.
            fun trigger(name: String, on: String, uuid: String, deleted: Int = 0, only: String = "") = db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS change_$name AFTER $on $only BEGIN DELETE FROM changes WHERE uuid = $uuid; " +
                    "INSERT INTO changes(uuid, deleted, old) SELECT $uuid, $deleted, 0 WHERE $uuid IS NOT NULL; END",
            )
            trigger("trip_new", "INSERT ON trips", "NEW.uuid")
            trigger("trip_gone", "DELETE ON trips", "OLD.uuid", deleted = 1)
            // Only what the backup holds: stats worked out again are no change.
            trigger(
                "trip_edit", "UPDATE ON trips", "NEW.uuid",
                only = "WHEN OLD.note IS NOT NEW.note OR OLD.startPlace IS NOT NEW.startPlace OR OLD.endPlace IS NOT NEW.endPlace OR " +
                    "OLD.vehicleId IS NOT NEW.vehicleId OR OLD.passenger IS NOT NEW.passenger OR OLD.editedAt IS NOT NEW.editedAt",
            )
            trigger("drive", "INSERT ON segments", "(SELECT uuid FROM trips WHERE id = NEW.tripId)")
            trigger("raw", "INSERT ON trip_raw", "(SELECT uuid FROM trips WHERE id = NEW.tripId)")
            trigger("tag_on", "INSERT ON trip_tags", "(SELECT uuid FROM trips WHERE id = NEW.tripId)")
            trigger("tag_off", "DELETE ON trip_tags", "(SELECT uuid FROM trips WHERE id = OLD.tripId)")
        }

        fun create(context: Context, inMemory: Boolean = false): HejjeDb {
            val builder = if (inMemory) {
                Room.inMemoryDatabaseBuilder(context, HejjeDb::class.java).allowMainThreadQueries()
            } else {
                Room.databaseBuilder(context, HejjeDb::class.java, "hejje.db")
            }
            return builder.addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12).addCallback(object : Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) = insertPresetTags(db)
                override fun onOpen(db: SupportSQLiteDatabase) = noteChanges(db)
            }).build()
        }
    }
}
