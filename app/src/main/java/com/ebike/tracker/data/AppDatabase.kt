package com.ebike.tracker.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Ride::class, Sample::class, Corner::class, CornerGroup::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun rideDao(): RideDao
    abstract fun sampleDao(): SampleDao
    abstract fun cornerDao(): CornerDao
    abstract fun cornerGroupDao(): CornerGroupDao

    companion object {
        /** Adds moving/stopped time; existing rides are backfilled from samples on startup. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE rides ADD COLUMN movingS INTEGER NOT NULL DEFAULT 0"
                )
                database.execSQL(
                    "ALTER TABLE rides ADD COLUMN stoppedS INTEGER NOT NULL DEFAULT 0"
                )
            }
        }
    }
}
