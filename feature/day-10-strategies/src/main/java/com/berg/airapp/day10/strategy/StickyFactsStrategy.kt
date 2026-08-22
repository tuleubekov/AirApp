package com.berg.airapp.day10.strategy

import com.berg.airapp.day10.api.StrategyApi
import com.berg.airapp.day10.api.StreamChunk
import com.berg.airapp.day10.api.dto.MessageDto
import com.berg.airapp.day10.db.FactsDao
import com.berg.airapp.day10.db.FactsEntity
import com.berg.airapp.day10.db.MessageDao
import com.berg.airapp.day10.db.MessageEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

data class Fact(val key: String, val value: String)

class StickyFactsStrategy(
    private val api: StrategyApi,
    private val messageDao: MessageDao,
    private val factsDao: FactsDao
) {
    companion object {
        const val STRATEGY_KEY = "facts"
        const val RECENT_COUNT = 4  // последние 4 сообщения + facts
        private const val BASE_SYSTEM = "Ты — Aria, умный ассистент. Отвечай чётко и по делу."
        private const val FACTS_EXTRACTOR_SYSTEM = """Ты извлекаешь ключевые факты из диалога.
Верни JSON-массив: [{"key":"...","value":"..."}]
Включай: цель, требования, ограничения, предпочтения, решения, договорённости.
Верни ТОЛЬКО JSON, без лишних слов."""
    }

    suspend fun loadMessages(): List<MessageEntity> = messageDao.loadAll(STRATEGY_KEY)

    suspend fun loadFacts(): List<Fact> {
        val entity = factsDao.load() ?: return emptyList()
        return parseFacts(entity.factsJson)
    }

    fun chat(facts: List<Fact>, recentMessages: List<MessageEntity>): Flow<StreamChunk> {
        val system = buildSystem(facts)
        val messages = recentMessages.map { MessageDto(it.role, it.content) }
        return api.stream(system, messages)
    }

    /** Вызывается после каждого сообщения пользователя */
    suspend fun updateFacts(allMessages: List<MessageEntity>, currentFacts: List<Fact>) {
        val conversation = allMessages.joinToString("\n") { msg ->
            val role = if (msg.role == "user") "Пользователь" else "Ассистент"
            "$role: ${msg.content}"
        }
        val currentJson = factsToJson(currentFacts)
        val prompt = """Текущие факты: $currentJson

Диалог:
$conversation

Обнови факты на основе всего диалога."""

        val newJson = api.complete(FACTS_EXTRACTOR_SYSTEM, prompt)
        val cleaned = extractJson(newJson)
        if (cleaned.isNotEmpty()) {
            factsDao.upsert(FactsEntity(factsJson = cleaned, updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun saveMessage(role: String, content: String) {
        messageDao.insert(
            MessageEntity(
                id = UUID.randomUUID().toString(),
                strategyKey = STRATEGY_KEY,
                role = role,
                content = content,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    fun applyWindow(messages: List<MessageEntity>): List<MessageEntity> =
        if (messages.size > RECENT_COUNT) messages.takeLast(RECENT_COUNT) else messages

    suspend fun clear() {
        messageDao.deleteAll(STRATEGY_KEY)
        factsDao.deleteAll()
    }

    private fun buildSystem(facts: List<Fact>): String = buildString {
        append(BASE_SYSTEM)
        if (facts.isNotEmpty()) {
            append("\n\n## Ключевые факты о пользователе и задаче:\n")
            facts.forEach { append("- ${it.key}: ${it.value}\n") }
        }
    }

    private fun parseFacts(json: String): List<Fact> = runCatching {
        // Простой парсинг без kotlinx.serialization для гибкости
        val items = mutableListOf<Fact>()
        val pattern = Regex(""""key"\s*:\s*"([^"]+)"\s*,\s*"value"\s*:\s*"([^"]+)"""")
        pattern.findAll(json).forEach { match ->
            items.add(Fact(match.groupValues[1], match.groupValues[2]))
        }
        items
    }.getOrDefault(emptyList())

    private fun factsToJson(facts: List<Fact>): String =
        "[${facts.joinToString(",") { """{"key":"${it.key}","value":"${it.value}"}""" }}]"

    private fun extractJson(raw: String): String {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        return if (start != -1 && end > start) raw.substring(start, end + 1) else ""
    }
}
