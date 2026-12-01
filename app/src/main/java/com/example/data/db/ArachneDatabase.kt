package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [GameContainerEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ArachneDatabase : RoomDatabase() {
    abstract fun gameContainerDao(): GameContainerDao

    companion object {
        @Volatile
        private var INSTANCE: ArachneDatabase? = null

        fun getInstance(context: Context): ArachneDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ArachneDatabase::class.java,
                    "arachne_containers.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
