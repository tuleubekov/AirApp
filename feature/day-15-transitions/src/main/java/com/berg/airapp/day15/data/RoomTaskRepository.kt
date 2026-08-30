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

class RoomTaskRepository(
    private val db: TransitionDatabase,
    private val taskDao: TaskDao,
    private val messageDao: MessageDao,
    private val profileFactDao: ProfileFactDao,
    private val workingFactDao: WorkingFactDao,
    private val invariantDao: InvariantDao
) : TaskRepository {

    override suspend fun loadLatest(): TaskSnapshot? {
        val entity = taskDao.loadLatest() ?: return null
        return TaskSnapshot(
            task       = entity.toTaskData(),
            messages   = messageDao.loadByTask(entity.id).map { it.toChatMessage() },
            profile    = profileFactDao.loadByTask(entity.id).associate { it.key to it.value },
            working    = workingFactDao.loadByTask(entity.id).associate { it.key to it.value },
            invariants = invariantDao.loadByTask(entity.id).map { it.toInvariant() }
        )
    }

    override suspend fun createTask(task: TaskData) = taskDao.save(task.toEntity())

    override suspend fun saveTask(task: TaskData) = taskDao.updateProgress(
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

    override suspend fun appendMessage(taskId: String, message: ChatMessage) =
        messageDao.insert(message.toEntity(taskId))

    override suspend fun addInvariantIfAbsent(taskId: String, parsed: ParsedInvariant, phase: String): Boolean =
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

    override suspend fun deleteInvariant(taskId: String, key: String) = invariantDao.delete(taskId, key)

    override suspend fun saveFacts(
        taskId: String,
        profile: Map<String, String>,
        working: Map<String, String>
    ) = db.withTransaction {
        // Clear-then-write, in one transaction: the caller passes the whole set, and an eviction
        // has to be a deletion on disk too. An interrupted pair of statements must not be able to
        // leave the table holding neither the old set nor the new one.
        profileFactDao.deleteAll(taskId)
        profile.forEach { (k, v) -> profileFactDao.upsert(ProfileFactEntity(taskId, k, v)) }
        workingFactDao.deleteAll(taskId)
        working.forEach { (k, v) -> workingFactDao.upsert(WorkingFactEntity(taskId, k, v)) }
    }

    override suspend fun clear(taskId: String) = db.withTransaction {
        messageDao.deleteByTask(taskId)
        workingFactDao.deleteAll(taskId)
        profileFactDao.deleteAll(taskId)
        invariantDao.deleteAll(taskId)
        taskDao.delete(taskId)
    }
}
