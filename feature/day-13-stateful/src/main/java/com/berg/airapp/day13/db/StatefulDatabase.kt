package com.berg.airapp.day13.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [TaskEntity::class, MessageEntity::class, ProfileFactEntity::class, WorkingFactEntity::class],
    version = 2
)
abstract class StatefulDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun messageDao(): MessageDao
    abstract fun profileFactDao(): ProfileFactDao
    abstract fun workingFactDao(): WorkingFactDao
}
