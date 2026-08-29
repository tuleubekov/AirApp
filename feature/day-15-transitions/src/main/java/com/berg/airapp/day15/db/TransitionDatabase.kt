package com.berg.airapp.day15.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TaskEntity::class,
        MessageEntity::class,
        ProfileFactEntity::class,
        WorkingFactEntity::class,
        InvariantEntity::class
    ],
    version = 3
)
abstract class TransitionDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun messageDao(): MessageDao
    abstract fun profileFactDao(): ProfileFactDao
    abstract fun workingFactDao(): WorkingFactDao
    abstract fun invariantDao(): InvariantDao
}

/**
 * Backfills the message-type column that arrived with version 2 without a migration of its own.
 *
 * Needed so Room can chain 1 → 2 → 3: without it `findMigrationPath(1, 3)` finds nothing and the
 * destructive fallback wipes an install that never saw version 2.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tr_messages ADD COLUMN type TEXT NOT NULL DEFAULT 'CHAT'")
    }
}

/**
 * Adds the rework columns without destroying the task in progress.
 *
 * The module keeps `fallbackToDestructiveMigration` as a backstop, so without this migration the
 * version bump would silently wipe the very in-flight task the new columns exist to preserve.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tr_tasks ADD COLUMN reworkNote TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE tr_tasks ADD COLUMN reworkCount INTEGER NOT NULL DEFAULT 0")
    }
}
