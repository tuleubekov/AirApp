package com.berg.airapp.day10.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [MessageEntity::class, FactsEntity::class, BranchEntity::class, BranchMessageEntity::class],
    version = 1
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun factsDao(): FactsDao
    abstract fun branchDao(): BranchDao
}
