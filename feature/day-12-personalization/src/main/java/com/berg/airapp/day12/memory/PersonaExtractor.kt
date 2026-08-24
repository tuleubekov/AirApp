package com.berg.airapp.day12.memory

import com.berg.airapp.day12.api.PersonaApi
import com.berg.airapp.day12.api.dto.MessageDto

class PersonaExtractor(private val api: PersonaApi) {

    companion object {
        private const val PROFILE_EXTRACTOR = """Ты извлекаешь факты о ПОЛЬЗОВАТЕЛЕ из диалога.
Сохраняй только постоянные личные данные применимые в любом разговоре:
стиль общения, язык, экспертиза, роль, общие предпочтения по стеку/архитектуре.
НЕ сохраняй: специфику конкретной задачи, временные данные.
Верни JSON: {"key1":"value1","key2":"value2"}
Только JSON, без пояснений."""

        private const val WORKING_EXTRACTOR = """Ты извлекаешь контекст ТЕКУЩЕЙ ЗАДАЧИ из диалога.
Сохраняй только специфику текущей работы:
что делаем, стек именно этой задачи, правила проекта, принятые решения, важные артефакты.
НЕ сохраняй: общий стиль пользователя, его экспертизу.
Верни JSON: {"key1":"value1","key2":"value2"}
Только JSON, без пояснений."""

        private const val INTERVIEW_EXTRACTOR = """Ты создаёшь профиль пользователя на основе интервью.
Извлеки все факты о пользователе: роль, стек, стиль ответов, язык, предпочтения.
Верни JSON: {"key1":"value1","key2":"value2"}
Только JSON, без пояснений."""

        private const val SUMMARY_SYSTEM = """Ты сжимаешь историю диалога в краткое резюме.
Сохраняй ключевые факты, решения, важные детали.
Пиши сжато, без воды. Максимум 200 слов."""
    }

    /** Создать профиль из интервью */
    suspend fun extractProfileFromInterview(messages: List<MessageDto>): Map<String, String> {
        val conversation = formatConversation(messages)
        val raw = api.complete(INTERVIEW_EXTRACTOR, "Интервью:\n$conversation")
        return parseJsonMap(raw)
    }

    /**
     * Обновить профиль и рабочую память из чата.
     * Возвращает (новыеФактыПрофиля, новыеФактыРаботы).
     */
    suspend fun updateFromChat(
        messages: List<MessageDto>,
        currentProfile: Map<String, String>,
        currentWorking: Map<String, String>
    ): Pair<Map<String, String>, Map<String, String>> {
        val conversation = formatConversation(messages)

        val profilePrompt = "Текущий профиль: ${currentProfile.toJsonString()}\n\nДиалог:\n$conversation\n\nОбнови профиль."
        val newProfile = parseJsonMap(api.complete(PROFILE_EXTRACTOR, profilePrompt))

        val workingPrompt = "Текущий контекст: ${currentWorking.toJsonString()}\n\nДиалог:\n$conversation\n\nОбнови контекст задачи."
        val newWorking = parseJsonMap(api.complete(WORKING_EXTRACTOR, workingPrompt))

        return newProfile to newWorking
    }

    /**
     * Обновить summary: сжать [existingSummary] + [newMessages] в новый summary.
     */
    suspend fun summarize(existingSummary: String, newMessages: List<MessageDto>): String {
        val conversation = formatConversation(newMessages)
        val prompt = if (existingSummary.isBlank()) {
            "Сожми этот диалог в краткое резюме:\n$conversation"
        } else {
            "Текущее резюме:\n$existingSummary\n\nНовые сообщения:\n$conversation\n\nОбнови резюме, включив новую информацию."
        }
        return api.complete(SUMMARY_SYSTEM, prompt)
    }

    private fun Map<String, String>.toJsonString(): String =
        entries.joinToString(",", "{", "}") { "\"${it.key}\":\"${it.value}\"" }

    private fun formatConversation(messages: List<MessageDto>): String =
        messages.joinToString("\n") { msg ->
            val role = if (msg.role == "user") "Пользователь" else "Ассистент"
            "$role: ${msg.content}"
        }

    private fun parseJsonMap(raw: String): Map<String, String> = runCatching {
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
