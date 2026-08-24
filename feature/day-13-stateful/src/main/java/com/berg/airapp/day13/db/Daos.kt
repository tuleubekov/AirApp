package com.berg.airapp.day13.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface TaskDao {
    @Query("SELECT * FROM sf_tasks ORDER BY createdAt DESC LIMIT 1")
    suspend fun loadLatest(): TaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(task: TaskEntity)

    @Query("DELETE FROM sf_tasks WHERE id = :id")
    suspend fun delete(id: String)

    @Query("""
        UPDATE sf_tasks SET state = :state, step = :step, total = :total,
        planJson = :planJson, doneJson = :doneJson, current = :current
        WHERE id = :id
    """)
    suspend fun updateProgress(
        id: String, state: String, step: Int, total: Int,
        planJson: String, doneJson: String, current: String
    )

    @Query("UPDATE sf_tasks SET summaryText = :text, summaryCoveredUpTo = :coveredUpTo WHERE id = :id")
    suspend fun updateSummary(id: String, text: String, coveredUpTo: Int)
}

@Dao
interface MessageDao {
    /** All messages for the task — for display in UI */
    @Query("SELECT * FROM sf_messages WHERE taskId = :taskId ORDER BY createdAt ASC")
    suspend fun loadByTask(taskId: String): List<MessageEntity>

    /** Only messages from a specific phase — sent as LLM context */
    @Query("SELECT * FROM sf_messages WHERE taskId = :taskId AND phase = :phase ORDER BY createdAt ASC")
    suspend fun loadByTaskAndPhase(taskId: String, phase: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Query("DELETE FROM sf_messages WHERE taskId = :taskId")
    suspend fun deleteByTask(taskId: String)
}

@Dao
interface ProfileFactDao {
    @Query("SELECT * FROM sf_profile_facts WHERE taskId = :taskId")
    suspend fun loadByTask(taskId: String): List<ProfileFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: ProfileFactEntity)

    @Query("DELETE FROM sf_profile_facts WHERE taskId = :taskId AND `key` = :key")
    suspend fun delete(taskId: String, key: String)

    @Query("DELETE FROM sf_profile_facts WHERE taskId = :taskId")
    suspend fun deleteAll(taskId: String)
}

@Dao
interface WorkingFactDao {
    @Query("SELECT * FROM sf_working_facts WHERE taskId = :taskId")
    suspend fun loadByTask(taskId: String): List<WorkingFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: WorkingFactEntity)

    @Query("DELETE FROM sf_working_facts WHERE taskId = :taskId")
    suspend fun deleteAll(taskId: String)
}
