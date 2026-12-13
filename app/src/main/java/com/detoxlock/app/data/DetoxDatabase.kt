package com.detoxlock.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ScheduleEntity::class],
    version = 1,
    exportSchema = true
)
abstract class DetoxDatabase : RoomDatabase() {
    abstract fun scheduleDao(): ScheduleDao

    companion object {
        @Volatile
        private var INSTANCE: DetoxDatabase? = null

        fun getInstance(context: Context): DetoxDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DetoxDatabase::class.java,
                    "detoxlock_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
