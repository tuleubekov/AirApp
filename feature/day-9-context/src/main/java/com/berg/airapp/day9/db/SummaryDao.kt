package com.berg.airapp.day9.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SummaryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(summary: SummaryEntity)

    @Query("SELECT text FROM context_summary WHERE id = 1")
    suspend fun loadText(): String?

    @Query("DELETE FROM context_summary")
    suspend fun deleteAll()
}
