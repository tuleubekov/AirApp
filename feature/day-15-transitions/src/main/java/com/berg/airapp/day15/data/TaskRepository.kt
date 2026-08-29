package com.berg.airapp.day15.data

import androidx.room.withTransaction
import com.berg.airapp.day15.db.InvariantDao
import com.berg.airapp.day15.db.InvariantEntity
import com.berg.airapp.day15.db.MessageDao
import com.berg.airapp.day15.db.ProfileFactDao
import com.berg.airapp.day15.db.ProfileFactEntity
import com.berg.airapp.day15.db.TaskDao
import com.berg.airapp.day15.db.TransitionDatabase
import com.berg.airapp.day15.db.WorkingFactDao
import com.berg.airapp.day15.db.WorkingFactEntity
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
 */
class TaskRepository(
    private val db: TransitionDatabase,
    private val taskDao: TaskDao,
    private val messageDao: MessageDao,
    private val profileFactDao: ProfileFactDao,
    private val workingFactDao: WorkingFactDao,
    private val invariantDao: InvariantDao
) {

    suspend fun loadLatest(): TaskSnapshot? {
        val entity = taskDao.loadLatest() ?: return null
        return TaskSnapshot(
            task       = entity.toTaskData(),
            messages   = messageDao.loadByTask(entity.id).map { it.toChatMessage() },
            profile    = profileFactDao.loadByTask(entity.id).associate { it.key to it.value },
            working    = workingFactDao.loadByTask(entity.id).associate { it.key to it.value },
            invariants = invariantDao.loadByTask(entity.id).map { it.toInvariant() }
        )
    }

    suspend fun createTask(task: TaskData) = taskDao.save(task.toEntity())

    /** The single implementation of "persist the whole task". */
    suspend fun saveTask(task: TaskData) = taskDao.updateProgress(
        id          = task.id,
        state       = task.state.name,
        step        = task.step,
        total       = task.total,
        planJson    = encodeList(task.plan),
        doneJson    = encodeList(task.done),
        current     = task.current,
        hasPlan     = task.hasPlan,
        reworkNote  = task.reworkNote,
        reworkCount = task.reworkCount
    )

    suspend fun appendMessage(taskId: String, message: ChatMessage) =
        messageDao.insert(message.toEntity(taskId))

    /**
     * Stores an invariant, or reports that one under this key already exists.
     *
     * Returning the outcome is what keeps memory and disk from disagreeing: the caller used to
     * replace its in-memory copy unconditionally while the row was silently kept, so a re-emitted
     * tag without FORBIDDEN= disabled a keyword check for the session and the original definition
     * came back on the next restart.
     */
    suspend fun addInvariantIfAbsent(taskId: String, parsed: ParsedInvariant, phase: String): Boolean =
        invariantDao.insertIfAbsent(
            InvariantEntity(
                taskId       = taskId,
                key          = parsed.key,
                description  = parsed.description,
                forbidden    = parsed.forbiddenRaw,
                required     = parsed.requiredRaw,
                addedInPhase = phase
            )
        ) != -1L

    suspend fun deleteInvariant(taskId: String, key: String) = invariantDao.delete(taskId, key)

    suspend fun saveFacts(taskId: String, profile: Map<String, String>, working: Map<String, String>) {
        profile.forEach { (k, v) -> profileFactDao.upsert(ProfileFactEntity(taskId, k, v)) }
        working.forEach { (k, v) -> workingFactDao.upsert(WorkingFactEntity(taskId, k, v)) }
    }

    /**
     * Deletes a task and everything hanging off it, atomically.
     *
     * Five sequential deletes with the task row last meant an interruption could leave a task
     * that still loads but has no conversation and no invariants.
     */
    suspend fun clear(taskId: String) = db.withTransaction {
        messageDao.deleteByTask(taskId)
        workingFactDao.deleteAll(taskId)
        profileFactDao.deleteAll(taskId)
        invariantDao.deleteAll(taskId)
        taskDao.delete(taskId)
    }
}
