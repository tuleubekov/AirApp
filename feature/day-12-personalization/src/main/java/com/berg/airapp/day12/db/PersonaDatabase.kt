package com.berg.airapp.day12.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [SessionEntity::class, MessageEntity::class, ProfileFactEntity::class, WorkingFactEntity::class],
    version = 3
)
abstract class PersonaDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao
    abstract fun messageDao(): MessageDao
    abstract fun profileFactDao(): ProfileFactDao
    abstract fun workingFactDao(): WorkingFactDao
}
