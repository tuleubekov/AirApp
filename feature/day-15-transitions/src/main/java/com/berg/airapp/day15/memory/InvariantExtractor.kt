package com.berg.airapp.day15.memory

import com.berg.airapp.day15.api.TransitionApi
import com.berg.airapp.day15.api.dto.MessageDto

class InvariantExtractor(private val api: TransitionApi) {

    companion object {
        private const val PROFILE_EXTRACTOR = """Ты извлекаешь факты о ПОЛЬЗОВАТЕЛЕ из диалога.
Сохраняй только постоянные личные данные: стиль общения, язык, экспертиза, роль, общие предпочтения.
НЕ сохраняй: специфику конкретной задачи, временные данные.
Верни JSON: {"key1":"value1","key2":"value2"}
Только JSON, без пояснений."""

        private const val WORKING_EXTRACTOR = """Ты извлекаешь контекст ТЕКУЩЕЙ ЗАДАЧИ из диалога.
Сохраняй: технические решения, принятые архитектурные решения, важные артефакты текущей задачи.
НЕ сохраняй: общий стиль пользователя, его экспертизу.
Верни JSON: {"key1":"value1","key2":"value2"}
Только JSON, без пояснений."""
    }

    suspend fun updateFromChat(
        messages: List<MessageDto>,
        currentProfile: Map<String, String>,
        currentWorking: Map<String, String>
    ): Pair<Map<String, String>, Map<String, String>> {
        val conversation = formatConversation(messages)

        val profilePrompt = "Текущий профиль: ${currentProfile.toJsonString()}\n\nДиалог:\n$conversation\n\nОбнови профиль."
        val newProfile = parseJsonMap(api.complete(PROFILE_EXTRACTOR, profilePrompt, maxTokens = 256))

        val workingPrompt = "Текущий контекст: ${currentWorking.toJsonString()}\n\nДиалог:\n$conversation\n\nОбнови контекст задачи."
        val newWorking = parseJsonMap(api.complete(WORKING_EXTRACTOR, workingPrompt, maxTokens = 256))

        return newProfile to newWorking
    }

    private fun Map<String, String>.toJsonString(): String =
        entries.joinToString(",", "{", "}") { "\"${it.key}\":\"${it.value}\"" }

    private fun formatConversation(messages: List<MessageDto>): String =
        messages.joinToString("\n") { msg ->
            val role = if (msg.role == "user") "Пользователь" else "Ассистент"
            "$role: ${msg.content}"
        }

    fun parseJsonMap(raw: String): Map<String, String> = runCatching {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start == -1 || end <= start) return emptyMap()
        val json = raw.substring(start, end + 1)
        val result = mutableMapOf<String, String>()
        Regex(""""([^"]+)"\s*:\s*"([^"]+)"""").findAll(json).forEach { match ->
            result[match.groupValues[1]] = match.groupValues[2]
        }
        result
    }.getOrDefault(emptyMap())
}
