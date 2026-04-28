package com.berg.airapp.day8.db

import com.berg.airapp.day8.presentation.ChatMessage
import com.berg.airapp.day8.presentation.MessageRole
import java.util.UUID

interface MessageStorage {
    suspend fun loadAll(): List<ChatMessage>
    suspend fun save(message: ChatMessage)
    suspend fun clearAll()
}

class MessageStorageImpl(
    private val dao: MessageDao
) : MessageStorage {

    override suspend fun loadAll(): List<ChatMessage> =
        dao.getAll().map {
            ChatMessage(
                id = it.id,
                role = if (it.role == "user") MessageRole.USER else MessageRole.ASSISTANT,
                content = it.content,
                inputTokens = it.inputTokens,
                outputTokens = it.outputTokens
            )
        }

    override suspend fun save(message: ChatMessage) {
        dao.insert(
            MessageEntity(
                id = message.id,
                role = if (message.role == MessageRole.USER) "user" else "assistant",
                content = message.content,
                inputTokens = message.inputTokens,
                outputTokens = message.outputTokens,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    override suspend fun clearAll() = dao.clearAll()
}
