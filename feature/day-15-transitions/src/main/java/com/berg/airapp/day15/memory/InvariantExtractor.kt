package com.berg.airapp.day15.memory

import com.berg.airapp.day15.api.LlmClient
import com.berg.airapp.day15.api.LlmResponse
import com.berg.airapp.day15.api.dto.MessageDto

/**
 * One extraction request, as it was actually sent and answered.
 *
 * Exists so the caller can record a call the call log never knew about — these two requests
 * bypassed `streamResponse`, so an exported log under-reported by two real API calls on every
 * user turn. Stage 0 of the token work: it makes the spend visible before stage 1 removes it.
 */
data class ExtractionCall(
    val systemPrompt: String,
    val userMessage: String,
    val response: LlmResponse
)

class InvariantExtractor(private val api: LlmClient) {

    companion object {
        /** Both extractions share one budget; the call log needs it to describe the call. */
        const val MAX_TOKENS = 256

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

    /**
     * [onCall] fires as each request comes back, before the next one is sent.
     *
     * Per-call rather than once at the end on purpose: the two requests run in sequence, and if
     * the second throws, the first was still sent and still billed. Reporting them together would
     * lose it — which is the exact class of under-reporting stage 0 exists to end.
     */
    suspend fun updateFromChat(
        messages: List<MessageDto>,
        currentProfile: Map<String, String>,
        currentWorking: Map<String, String>,
        onCall: (ExtractionCall) -> Unit = {}
    ): Pair<Map<String, String>, Map<String, String>> {
        val conversation = formatConversation(messages)

        val profilePrompt = "Текущий профиль: ${currentProfile.toJsonString()}\n\nДиалог:\n$conversation\n\nОбнови профиль."
        val profileAnswer = api.complete(PROFILE_EXTRACTOR, profilePrompt, MAX_TOKENS)
        onCall(ExtractionCall(PROFILE_EXTRACTOR, profilePrompt, profileAnswer))

        val workingPrompt = "Текущий контекст: ${currentWorking.toJsonString()}\n\nДиалог:\n$conversation\n\nОбнови контекст задачи."
        val workingAnswer = api.complete(WORKING_EXTRACTOR, workingPrompt, MAX_TOKENS)
        onCall(ExtractionCall(WORKING_EXTRACTOR, workingPrompt, workingAnswer))

        return parseJsonMap(profileAnswer.text) to parseJsonMap(workingAnswer.text)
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
