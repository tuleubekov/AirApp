package com.berg.airapp.day10.strategy

import com.berg.airapp.day10.api.StrategyApi
import com.berg.airapp.day10.api.StreamChunk
import com.berg.airapp.day10.api.dto.MessageDto
import com.berg.airapp.day10.db.MessageDao
import com.berg.airapp.day10.db.MessageEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class SlidingWindowStrategy(
    private val api: StrategyApi,
    private val dao: MessageDao
) {
    companion object {
        const val STRATEGY_KEY = "sliding"
        const val WINDOW_SIZE = 6  // последние 6 сообщений (3 пары)
        private const val SYSTEM = "Ты — Aria, умный ассистент. Отвечай чётко и по делу."
    }

    suspend fun loadMessages(): List<MessageEntity> = dao.loadAll(STRATEGY_KEY)

    fun chat(windowMessages: List<MessageEntity>): Flow<StreamChunk> {
        val messages = windowMessages.map { MessageDto(it.role, it.content) }
        return api.stream(SYSTEM, messages)
    }

    suspend fun saveMessage(role: String, content: String) {
        dao.insert(
            MessageEntity(
                id = UUID.randomUUID().toString(),
                strategyKey = STRATEGY_KEY,
                role = role,
                content = content,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    /** Возвращает последние WINDOW_SIZE сообщений (для отправки в API) */
    fun applyWindow(messages: List<MessageEntity>): List<MessageEntity> =
        if (messages.size > WINDOW_SIZE) messages.takeLast(WINDOW_SIZE) else messages

    suspend fun clear() = dao.deleteAll(STRATEGY_KEY)
}
