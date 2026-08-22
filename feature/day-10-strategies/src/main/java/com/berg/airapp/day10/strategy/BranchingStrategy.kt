package com.berg.airapp.day10.strategy

import com.berg.airapp.day10.api.StrategyApi
import com.berg.airapp.day10.api.StreamChunk
import com.berg.airapp.day10.api.dto.MessageDto
import com.berg.airapp.day10.db.BranchDao
import com.berg.airapp.day10.db.BranchEntity
import com.berg.airapp.day10.db.BranchMessageEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

data class Branch(val id: String, val name: String)

class BranchingStrategy(
    private val api: StrategyApi,
    private val dao: BranchDao
) {
    companion object {
        const val MAIN_BRANCH_NAME = "main"
        private const val SYSTEM = "Ты — Aria, умный ассистент. Отвечай чётко и по делу."
    }

    suspend fun ensureMainBranch(): Branch {
        val branches = dao.loadAllBranches()
        if (branches.isEmpty()) {
            val main = BranchEntity(
                id = UUID.randomUUID().toString(),
                name = MAIN_BRANCH_NAME,
                createdAt = System.currentTimeMillis()
            )
            dao.insertBranch(main)
            return Branch(main.id, main.name)
        }
        return branches.first().toBranch()
    }

    suspend fun loadBranches(): List<Branch> =
        dao.loadAllBranches().map { it.toBranch() }

    suspend fun loadMessages(branchId: String): List<BranchMessageEntity> =
        dao.loadMessages(branchId)

    fun chat(messages: List<BranchMessageEntity>): Flow<StreamChunk> {
        val dtos = messages.map { MessageDto(it.role, it.content) }
        return api.stream(SYSTEM, dtos)
    }

    suspend fun saveMessage(branchId: String, role: String, content: String): String {
        val id = UUID.randomUUID().toString()
        dao.insertMessage(
            BranchMessageEntity(
                id = id,
                branchId = branchId,
                role = role,
                content = content,
                timestamp = System.currentTimeMillis()
            )
        )
        return id
    }

    /**
     * Создаёт новую ветку от checkpoint (последнего сообщения текущей ветки).
     * Копирует все сообщения текущей ветки в новую — каждая ветка самодостаточна.
     */
    suspend fun createBranch(sourceBranchId: String, name: String): Branch {
        val newId = UUID.randomUUID().toString()
        dao.insertBranch(
            BranchEntity(id = newId, name = name, createdAt = System.currentTimeMillis())
        )
        // Копируем все сообщения источника в новую ветку
        val sourceMessages = dao.loadMessages(sourceBranchId)
        sourceMessages.forEach { msg ->
            dao.insertMessage(
                msg.copy(id = UUID.randomUUID().toString(), branchId = newId)
            )
        }
        return Branch(newId, name)
    }

    suspend fun clear() {
        dao.deleteAllBranches()
        dao.deleteAllMessages()
    }

    private fun BranchEntity.toBranch() = Branch(id, name)
}
