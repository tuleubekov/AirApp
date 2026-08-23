package com.berg.airapp.day11.presentation

import androidx.lifecycle.viewModelScope
import com.berg.airapp.core.presentation.BaseViewModel
import com.berg.airapp.day11.api.MemoryApi
import com.berg.airapp.day11.api.StreamChunk
import com.berg.airapp.day11.api.dto.MessageDto
import com.berg.airapp.day11.db.ProfileFactDao
import com.berg.airapp.day11.db.WorkingFactDao
import com.berg.airapp.day11.memory.MemoryExtractor
import com.berg.airapp.day11.memory.MemoryFact
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.UUID

class MemoryViewModel(
    private val api: MemoryApi,
    private val extractor: MemoryExtractor,
    private val profileDao: ProfileFactDao,
    private val workingDao: WorkingFactDao
) : BaseViewModel<MemoryUiState>(MemoryUiState()) {

    companion object {
        private const val BASE_SYSTEM = "Ты — Aria, умный ассистент. Отвечай чётко и по делу."
    }

    init {
        viewModelScope.launch { loadMemory() }
    }

    fun onInputChanged(text: String) = updateState { it.copy(inputText = text) }

    fun sendMessage() {
        val text = uiState.value.inputText.trim()
        if (text.isBlank() || uiState.value.isLoading) return

        val userMsg = ChatMessage(id = UUID.randomUUID().toString(), role = "user", content = text)
        updateState { it.copy(messages = it.messages + userMsg, inputText = "", isLoading = true, error = null) }

        viewModelScope.launch {
            val allMessages = uiState.value.messages  // включает только что добавленное
            val systemPrompt = buildSystemPrompt(
                uiState.value.profileFacts,
                uiState.value.workingFacts
            )
            val dtos = allMessages.map { MessageDto(it.role, it.content) }

            var inputTokens = 0
            var outputTokens = 0
            var accumulated = ""

            api.stream(systemPrompt, dtos)
                .onEach { chunk ->
                    when (chunk) {
                        is StreamChunk.Text -> {
                            accumulated += chunk.value
                            updateState { it.copy(streamingText = it.streamingText + chunk.value, isLoading = false) }
                        }
                        is StreamChunk.Usage -> {
                            inputTokens = chunk.inputTokens
                            outputTokens = chunk.outputTokens
                        }
                    }
                }
                .onCompletion { cause ->
                    if (cause == null && accumulated.isNotEmpty()) {
                        val assistantMsg = ChatMessage(
                            id = UUID.randomUUID().toString(),
                            role = "assistant",
                            content = accumulated,
                            inputTokens = inputTokens,
                            outputTokens = outputTokens
                        )
                        updateState { it.copy(messages = it.messages + assistantMsg, streamingText = "", isLoading = false) }

                        // Экстракция памяти после ответа
                        extractMemory(uiState.value.messages)
                    } else {
                        updateState { it.copy(streamingText = "", isLoading = false) }
                    }
                }
                .catch { e -> updateState { it.copy(error = e.toMessage(), isLoading = false) } }
                .collect {}
        }
    }

    private fun extractMemory(messages: List<ChatMessage>) {
        viewModelScope.launch {
            updateState { it.copy(isExtractingProfile = true, isExtractingWorking = true) }

            val dtos = messages.map { MessageDto(it.role, it.content) }
            extractor.extract(dtos)

            loadMemory()
            updateState { it.copy(isExtractingProfile = false, isExtractingWorking = false) }
        }
    }

    private suspend fun loadMemory() {
        val profile = profileDao.loadAll().map { MemoryFact(it.key, it.value) }
        val working = workingDao.loadAll().map { MemoryFact(it.key, it.value) }
        updateState { it.copy(profileFacts = profile, workingFacts = working) }
    }

    fun clearShortTerm() = updateState { it.copy(messages = emptyList(), streamingText = "") }

    fun clearWorking() {
        viewModelScope.launch {
            workingDao.deleteAll()
            updateState { it.copy(workingFacts = emptyList()) }
        }
    }

    fun clearProfile() {
        viewModelScope.launch {
            profileDao.deleteAll()
            updateState { it.copy(profileFacts = emptyList()) }
        }
    }

    fun dismissError() = updateState { it.copy(error = null) }

    private fun buildSystemPrompt(
        profile: List<MemoryFact>,
        working: List<MemoryFact>
    ): String = buildString {
        append(BASE_SYSTEM)

        if (profile.isNotEmpty()) {
            append("\n\n## Профиль пользователя (долговременная память):\n")
            profile.forEach { append("• ${it.key}: ${it.value}\n") }
        }

        if (working.isNotEmpty()) {
            append("\n## Рабочий контекст (текущая задача):\n")
            working.forEach { append("• ${it.key}: ${it.value}\n") }
        }
    }
}
