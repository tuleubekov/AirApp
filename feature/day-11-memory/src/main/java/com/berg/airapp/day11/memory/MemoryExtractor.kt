package com.berg.airapp.day11.memory

import com.berg.airapp.day11.api.MemoryApi
import com.berg.airapp.day11.api.dto.MessageDto
import com.berg.airapp.day11.db.ProfileFactDao
import com.berg.airapp.day11.db.ProfileFactEntity
import com.berg.airapp.day11.db.WorkingFactDao
import com.berg.airapp.day11.db.WorkingFactEntity

data class MemoryFact(val key: String, val value: String)

class MemoryExtractor(
    private val api: MemoryApi,
    private val profileDao: ProfileFactDao,
    private val workingDao: WorkingFactDao
) {
    companion object {
        private const val PROFILE_SYSTEM = """Ты извлекаешь факты о ПОЛЬЗОВАТЕЛЕ из диалога.
Сохраняй только то, что применимо к ЛЮБЫМ будущим разговорам:
- стиль общения (краткие/развёрнутые ответы, язык, формальность)
- экспертиза и роль (Senior Android Dev, студент и т.д.)
- общие предпочтения (стек, архитектура)
Не сохраняй: специфику конкретной задачи, временные данные.
Верни JSON-массив: [{"key":"...","value":"..."}]
Верни ТОЛЬКО JSON, без пояснений."""

        private const val WORKING_SYSTEM = """Ты извлекаешь контекст ТЕКУЩЕЙ ЗАДАЧИ из диалога.
Сохраняй только специфику текущей работы:
- что делаем (название задачи, цель)
- стек и технологии именно этой задачи
- правила и ограничения проекта
- принятые решения (выбрали JWT, используем Room)
- ключевые артефакты (важные фрагменты кода, структуры)
Не сохраняй: общий стиль пользователя, его экспертизу.
Верни JSON-массив: [{"key":"...","value":"..."}]
Верни ТОЛЬКО JSON, без пояснений."""
    }

    suspend fun extract(messages: List<MessageDto>) {
        val conversation = messages.joinToString("\n") { msg ->
            val role = if (msg.role == "user") "Пользователь" else "Ассистент"
            "$role: ${msg.content}"
        }

        // Параллельно не можем (suspend), запускаем последовательно —
        // достаточно быстро, оба вызова в фоне после ответа агента
        extractProfile(conversation)
        extractWorking(conversation)
    }

    private suspend fun extractProfile(conversation: String) {
        val existing = profileDao.loadAll()
        val existingJson = factsToJson(existing.map { MemoryFact(it.key, it.value) })
        val prompt = """Текущий профиль пользователя: $existingJson

Диалог:
$conversation

Обнови профиль — добавь новые факты, уточни существующие."""

        val raw = api.complete(PROFILE_SYSTEM, prompt)
        parseJson(raw).forEach { fact ->
            profileDao.upsert(ProfileFactEntity(key = fact.key, value = fact.value))
        }
    }

    private suspend fun extractWorking(conversation: String) {
        val existing = workingDao.loadAll()
        val existingJson = factsToJson(existing.map { MemoryFact(it.key, it.value) })
        val prompt = """Текущий контекст задачи: $existingJson

Диалог:
$conversation

Обнови контекст задачи — добавь новые факты, уточни существующие."""

        val raw = api.complete(WORKING_SYSTEM, prompt)
        parseJson(raw).forEach { fact ->
            workingDao.upsert(WorkingFactEntity(key = fact.key, value = fact.value))
        }
    }

    private fun parseJson(raw: String): List<MemoryFact> = runCatching {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start == -1 || end <= start) return emptyList()
        val json = raw.substring(start, end + 1)
        val items = mutableListOf<MemoryFact>()
        val pattern = Regex(""""key"\s*:\s*"([^"]+)"\s*,\s*"value"\s*:\s*"([^"]+)"""")
        pattern.findAll(json).forEach { match ->
            items.add(MemoryFact(match.groupValues[1], match.groupValues[2]))
        }
        items
    }.getOrDefault(emptyList())

    private fun factsToJson(facts: List<MemoryFact>): String =
        "[${facts.joinToString(",") { """{"key":"${it.key}","value":"${it.value}"}""" }}]"
}
