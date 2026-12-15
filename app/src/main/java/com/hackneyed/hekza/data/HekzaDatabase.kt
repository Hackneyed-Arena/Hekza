package com.hackneyed.hekza.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [DownloadEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class HekzaDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao

    companion object {
        fun build(context: Context): HekzaDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                HekzaDatabase::class.java,
                "hekza.db",
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
