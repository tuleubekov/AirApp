package com.berg.airapp.day11.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [ProfileFactEntity::class, WorkingFactEntity::class],
    version = 1
)
abstract class MemoryDatabase : RoomDatabase() {
    abstract fun profileFactDao(): ProfileFactDao
    abstract fun workingFactDao(): WorkingFactDao
}
