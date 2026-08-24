package com.berg.airapp.day12.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY createdAt ASC")
    suspend fun loadAll(): List<SessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(session: SessionEntity)

    @Query("UPDATE sessions SET summaryText = :text, summaryCoveredUpTo = :coveredUpTo WHERE id = :id")
    suspend fun updateSummary(id: String, text: String, coveredUpTo: Int)

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    suspend fun loadBySession(sessionId: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Query("DELETE FROM messages WHERE sessionId = :sessionId")
    suspend fun deleteBySession(sessionId: String)
}

@Dao
interface ProfileFactDao {
    @Query("SELECT * FROM profile_facts WHERE sessionId = :sessionId")
    suspend fun loadBySession(sessionId: String): List<ProfileFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: ProfileFactEntity)

    @Query("DELETE FROM profile_facts WHERE sessionId = :sessionId AND `key` = :key")
    suspend fun delete(sessionId: String, key: String)

    @Query("DELETE FROM profile_facts WHERE sessionId = :sessionId")
    suspend fun deleteAll(sessionId: String)
}

@Dao
interface WorkingFactDao {
    @Query("SELECT * FROM working_facts WHERE sessionId = :sessionId")
    suspend fun loadBySession(sessionId: String): List<WorkingFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: WorkingFactEntity)

    @Query("DELETE FROM working_facts WHERE sessionId = :sessionId")
    suspend fun deleteAll(sessionId: String)
}
