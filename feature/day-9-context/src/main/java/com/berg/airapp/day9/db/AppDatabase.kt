package com.berg.airapp.day9.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [MessageEntity::class, SummaryEntity::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun summaryDao(): SummaryDao
}
