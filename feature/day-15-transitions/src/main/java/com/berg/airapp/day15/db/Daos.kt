package com.berg.airapp.day15.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface TaskDao {
    @Query("SELECT * FROM tr_tasks ORDER BY createdAt DESC LIMIT 1")
    suspend fun loadLatest(): TaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(task: TaskEntity)

    @Query("DELETE FROM tr_tasks WHERE id = :id")
    suspend fun delete(id: String)

    /**
     * Day 15: hasPlan is now part of the persisted update — the field survives app restart.
     * The rework fields are persisted too, so the rework budget cannot be reset by a restart.
     */
    @Query("""
        UPDATE tr_tasks SET title = :title, state = :state, step = :step, total = :total,
        planJson = :planJson, doneJson = :doneJson, current = :current, hasPlan = :hasPlan,
        reworkNote = :reworkNote, reworkCount = :reworkCount
        WHERE id = :id
    """)
    suspend fun updateProgress(
        id: String, title: String, state: String, step: Int, total: Int,
        planJson: String, doneJson: String, current: String, hasPlan: Boolean,
        reworkNote: String, reworkCount: Int
    )
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM tr_messages WHERE taskId = :taskId ORDER BY createdAt ASC")
    suspend fun loadByTask(taskId: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: MessageEntity)

    @Query("DELETE FROM tr_messages WHERE taskId = :taskId")
    suspend fun deleteByTask(taskId: String)
}

@Dao
interface ProfileFactDao {
    @Query("SELECT * FROM tr_profile_facts WHERE taskId = :taskId")
    suspend fun loadByTask(taskId: String): List<ProfileFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: ProfileFactEntity)

    @Query("DELETE FROM tr_profile_facts WHERE taskId = :taskId")
    suspend fun deleteAll(taskId: String)
}

@Dao
interface WorkingFactDao {
    @Query("SELECT * FROM tr_working_facts WHERE taskId = :taskId")
    suspend fun loadByTask(taskId: String): List<WorkingFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(fact: WorkingFactEntity)

    @Query("DELETE FROM tr_working_facts WHERE taskId = :taskId")
    suspend fun deleteAll(taskId: String)
}

@Dao
interface InvariantDao {
    @Query("SELECT * FROM tr_invariants WHERE taskId = :taskId ORDER BY addedInPhase ASC")
    suspend fun loadByTask(taskId: String): List<InvariantEntity>

    /**
     * IGNORE, not REPLACE: an invariant is immutable once recorded — the model may not weaken a
     * constraint by re-emitting the tag. Returns the new rowId, or -1 when the row already
     * existed, so callers can keep the in-memory copy in step with what was actually stored.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(invariant: InvariantEntity): Long

    @Query("DELETE FROM tr_invariants WHERE taskId = :taskId AND `key` = :key")
    suspend fun delete(taskId: String, key: String)

    @Query("DELETE FROM tr_invariants WHERE taskId = :taskId")
    suspend fun deleteAll(taskId: String)
}
