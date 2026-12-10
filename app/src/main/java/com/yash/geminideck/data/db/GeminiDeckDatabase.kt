package com.yash.geminideck.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [DjEventEntity::class],
    version = 1,
    exportSchema = false
)
abstract class GeminiDeckDatabase : RoomDatabase() {
    abstract fun djEventDao(): DjEventDao

    companion object {
        @Volatile
        private var INSTANCE: GeminiDeckDatabase? = null

        fun getInstance(context: Context): GeminiDeckDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    GeminiDeckDatabase::class.java,
                    "geminideck_telemetry.db"
                ).build().also { INSTANCE = it }
            }
    }
}
