package com.berg.airapp.day14.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface TaskDao {
    @Query("SELECT * FROM inv_tasks ORDER BY createdAt DESC LIMIT 1")
    suspend fun loadLatest(): TaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(task: TaskEntity)

    @Query("DELETE FROM inv_tasks WHERE id = :id")
    suspend fun delete(id: String)

    @Query("""
        UPDATE inv_tasks SET state = :state, step = :step, total = :total,
        planJson = :planJson, doneJson = :doneJson, current = :current
        WHERE id = :id
    """)
    suspend fun updateProgress(
        id: String, state: String, step: Int, total: Int,
        planJson: String, doneJson: String, current: String
    )
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM inv_messages WHERE taskId = :taskId ORDER BY createdAt ASC")
    suspend fun loadByTask(taskId: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Query("DELETE FROM inv_messages WHERE taskId = :taskId")
    suspend fun deleteByTask(taskId: String)
}

@Dao
interface ProfileFactDao {
    @Query("SELECT * FROM inv_profile_facts WHERE taskId = :taskId")
    suspend fun loadByTask(taskId: String): List<ProfileFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: ProfileFactEntity)

    @Query("DELETE FROM inv_profile_facts WHERE taskId = :taskId")
    suspend fun deleteAll(taskId: String)
}

@Dao
interface WorkingFactDao {
    @Query("SELECT * FROM inv_working_facts WHERE taskId = :taskId")
    suspend fun loadByTask(taskId: String): List<WorkingFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: WorkingFactEntity)

    @Query("DELETE FROM inv_working_facts WHERE taskId = :taskId")
    suspend fun deleteAll(taskId: String)
}

@Dao
interface InvariantDao {
    @Query("SELECT * FROM inv_invariants WHERE taskId = :taskId ORDER BY addedInPhase ASC")
    suspend fun loadByTask(taskId: String): List<InvariantEntity>

    // IGNORE — once an invariant is established it cannot be overwritten by a later LLM response.
    // This is the code-level enforcement of "invariants are permanent": even if the LLM tries
    // to redefine an existing key (e.g. replacing kotlin_only with python_only framing),
    // the original record wins. Use delete() + re-insert only via explicit user action.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun upsert(invariant: InvariantEntity)

    @Query("DELETE FROM inv_invariants WHERE taskId = :taskId AND `key` = :key")
    suspend fun delete(taskId: String, key: String)

    @Query("DELETE FROM inv_invariants WHERE taskId = :taskId")
    suspend fun deleteAll(taskId: String)
}
