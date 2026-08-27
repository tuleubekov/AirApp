package com.berg.airapp.day15.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        TaskEntity::class,
        MessageEntity::class,
        ProfileFactEntity::class,
        WorkingFactEntity::class,
        InvariantEntity::class
    ],
    version = 1
)
abstract class TransitionDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun messageDao(): MessageDao
    abstract fun profileFactDao(): ProfileFactDao
    abstract fun workingFactDao(): WorkingFactDao
    abstract fun invariantDao(): InvariantDao
}
