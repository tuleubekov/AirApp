package com.berg.airapp.day9.agent

import com.berg.airapp.day9.api.ContextApi
import com.berg.airapp.day9.api.StreamChunk
import com.berg.airapp.day9.api.dto.ContextMessageDto
import com.berg.airapp.day9.db.ContextStorage
import com.berg.airapp.day9.db.MessageEntity
import kotlinx.coroutines.flow.Flow

class ContextAgent(
    private val api: ContextApi,
    private val storage: ContextStorage
) {
    companion object {
        const val COMPRESSION_THRESHOLD = 10
        const val KEEP_RECENT = 4

        private const val BASE_SYSTEM = """Ты — Aria, умный и дружелюбный ассистент.
Отвечай чётко и по делу. Используй простой язык."""
    }

    /**
     * Запрос со сжатым контекстом: summary в system + последние N сообщений.
     * recentMessages уже включает новое сообщение пользователя — не добавляем его дважды.
     */
    fun chatCompressed(
        recentMessages: List<MessageEntity>,
        summary: String
    ): Flow<StreamChunk> {
        val system = buildSystemPrompt(summary)
        val messages = recentMessages.map { ContextMessageDto(it.role, it.content) }
        return api.stream(system, messages)
    }

    /** Запрос с полной историей — без какого-либо сжатия */
    fun chatFull(fullHistory: List<ContextMessageDto>): Flow<StreamChunk> =
        api.stream(BASE_SYSTEM, fullHistory)

    /** Проверяет нужна ли суммаризация и выполняет её. */
    suspend fun compressIfNeeded(): Boolean {
        val recent = storage.loadRecentMessages()
        if (recent.size < COMPRESSION_THRESHOLD) return false

        val toCompress = recent.dropLast(KEEP_RECENT)
        val currentSummary = storage.loadSummary()
        val newSummary = buildSummary(currentSummary, toCompress)

        storage.saveSummary(newSummary)
        storage.deleteMessages(toCompress.map { it.id })
        return true
    }

    private suspend fun buildSummary(previousSummary: String, messages: List<MessageEntity>): String {
        val prompt = buildString {
            if (previousSummary.isNotEmpty()) {
                append("Предыдущее резюме:\n")
                append(previousSummary)
                append("\n\nНовые сообщения:\n")
            } else {
                append("Сообщения:\n")
            }
            messages.forEach { msg ->
                val role = if (msg.role == "user") "Пользователь" else "Ассистент"
                append("$role: ${msg.content}\n")
            }
            append("\nСоздай краткое резюме всего разговора (100-150 слов). ")
            append("Сохрани ключевые факты, темы и решения. Пиши от третьего лица.")
        }
        return api.summarize(prompt)
    }

    private fun buildSystemPrompt(summary: String): String = buildString {
        append(BASE_SYSTEM)
        if (summary.isNotEmpty()) {
            append("\n\n## Контекст предыдущего разговора:\n")
            append(summary)
        }
    }
}
