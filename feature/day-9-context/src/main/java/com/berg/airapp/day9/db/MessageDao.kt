package com.berg.airapp.day9.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Query("SELECT * FROM context_messages ORDER BY timestamp ASC")
    suspend fun loadAll(): List<MessageEntity>

    @Query("DELETE FROM context_messages WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM context_messages")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM context_messages")
    suspend fun count(): Int
}
