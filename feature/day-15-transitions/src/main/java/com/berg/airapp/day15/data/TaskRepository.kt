package com.berg.airapp.day15.data

import com.berg.airapp.day15.domain.ChatMessage
import com.berg.airapp.day15.domain.Invariant
import com.berg.airapp.day15.domain.ParsedInvariant
import com.berg.airapp.day15.domain.TaskData

/** Everything one task consists of, loaded in one go. */
data class TaskSnapshot(
    val task: TaskData,
    val messages: List<ChatMessage>,
    val profile: Map<String, String>,
    val working: Map<String, String>,
    val invariants: List<Invariant>
)

/**
 * The only thing that knows how a task is stored.
 *
 * The ViewModel used to hold all five DAOs, own the JSON encoding of plan/done, own every
 * entity↔domain mapping, and open-code "save the whole task" at four separate call sites — so a
 * newly persisted field (as `hasPlan` was) meant four edits that diverged silently if one was
 * missed. There is now exactly one implementation of each write.
 *
 * An interface so the agent loop can be tested without Room; [RoomTaskRepository] is the only
 * production implementation.
 */
interface TaskRepository {

    suspend fun loadLatest(): TaskSnapshot?

    suspend fun createTask(task: TaskData)

    /** The single implementation of "persist the whole task". */
    suspend fun saveTask(task: TaskData)

    suspend fun appendMessage(taskId: String, message: ChatMessage)

    /**
     * Stores an invariant, or reports that one under this key already exists.
     *
     * Returning the outcome is what keeps memory and disk from disagreeing: the caller used to
     * replace its in-memory copy unconditionally while the row was silently kept, so a re-emitted
     * repeat call without `forbidden` disabled a keyword check for the session and the original definition
     * came back on the next restart.
     */
    suspend fun addInvariantIfAbsent(taskId: String, parsed: ParsedInvariant, phase: String): Boolean

    suspend fun deleteInvariant(taskId: String, key: String)

    /**
     * Replaces the stored facts with [profile] and [working] — the complete sets, not a delta.
     *
     * Upserting a delta was enough while facts only ever accumulated. Now that a scope has a
     * ceiling, a key evicted from the map has to leave the table with it; otherwise a restart
     * reloads it and the map comes back over its own limit.
     */
    suspend fun saveFacts(taskId: String, profile: Map<String, String>, working: Map<String, String>)

    /**
     * Deletes a task and everything hanging off it, atomically.
     *
     * Five sequential deletes with the task row last meant an interruption could leave a task
     * that still loads but has no conversation and no invariants.
     */
    suspend fun clear(taskId: String)
}
