package com.hackneyed.hekza.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DownloadEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class HekzaDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao

    companion object {
        /** Adds the remote validator used to detect changed files on resume. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN remoteValidator TEXT")
            }
        }

        /** Session headers (JSON) replayed when downloading. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE downloads ADD COLUMN requestHeaders TEXT NOT NULL DEFAULT ''",
                )
            }
        }

        fun build(context: Context): HekzaDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                HekzaDatabase::class.java,
                "hekza.db",
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
