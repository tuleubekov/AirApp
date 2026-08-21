package com.berg.airapp.day9.presentation

import androidx.lifecycle.viewModelScope
import com.berg.airapp.core.presentation.BaseViewModel
import com.berg.airapp.day9.agent.ContextAgent
import com.berg.airapp.day9.api.StreamChunk
import com.berg.airapp.day9.api.dto.ContextMessageDto
import com.berg.airapp.day9.db.ContextStorage
import com.berg.airapp.day9.db.MessageEntity
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.UUID

class ContextViewModel(
    private val agent: ContextAgent,
    private val storage: ContextStorage
) : BaseViewModel<ContextUiState>(ContextUiState()) {

    // Полная история в памяти — используется для uncompressed вызова
    private val fullHistory = mutableListOf<ContextMessageDto>()

    init {
        loadState()
    }

    private fun loadState() {
        viewModelScope.launch {
            val recentMessages = storage.loadRecentMessages()
            val summary = storage.loadSummary()

            // Восстанавливаем историю из БД в память
            recentMessages.forEach { fullHistory.add(ContextMessageDto(it.role, it.content)) }

            val turns = recentMessages
                .chunked(2)
                .filter { it.size == 2 && it[0].role == "user" }
                .map { (user, assistant) ->
                    ConversationTurn(
                        id = user.id,
                        userMessage = user.content,
                        compressedText = assistant.content,
                        compressedDone = true,
                        uncompressedDone = true
                    )
                }

            updateState { it.copy(turns = turns, currentSummary = summary) }
        }
    }

    fun onInputChanged(text: String) = updateState { it.copy(inputText = text) }

    fun sendMessage() {
        val text = uiState.value.inputText.trim()
        if (text.isBlank() || uiState.value.isLoading) return

        val turnId = UUID.randomUUID().toString()

        updateState {
            it.copy(
                turns = it.turns + ConversationTurn(id = turnId, userMessage = text),
                inputText = "",
                isLoading = true,
                error = null
            )
        }

        viewModelScope.launch {
            // Сохраняем в БД
            val userEntity = MessageEntity(
                id = UUID.randomUUID().toString(),
                role = "user",
                content = text,
                timestamp = System.currentTimeMillis()
            )
            storage.saveMessage(userEntity)

            // Снапшот полной истории ДО добавления нового сообщения
            val fullHistorySnapshot = fullHistory.toList()
            // Добавляем в память
            fullHistory.add(ContextMessageDto("user", text))

            // Суммаризация если нужна
            val didCompress = tryCompress()
            val recent = storage.loadRecentMessages()
            val summary = storage.loadSummary()

            if (didCompress) {
                updateState { it.copy(currentSummary = summary) }
            }

            // Полный контекст для uncompressed = вся история + новый вопрос
            val fullContext = fullHistorySnapshot + ContextMessageDto("user", text)

            var compressedFinalText = ""

            // Два стрима параллельно
            val compressedJob = launch {
                streamCompressed(turnId, recent, summary) { finalText ->
                    compressedFinalText = finalText
                }
            }
            val uncompressedJob = launch {
                streamUncompressed(turnId, fullContext)
            }

            compressedJob.join()
            uncompressedJob.join()

            // Добавляем compressed-ответ в полную историю (он — "канонический")
            if (compressedFinalText.isNotEmpty()) {
                fullHistory.add(ContextMessageDto("assistant", compressedFinalText))

                val assistantEntity = MessageEntity(
                    id = UUID.randomUUID().toString(),
                    role = "assistant",
                    content = compressedFinalText,
                    timestamp = System.currentTimeMillis()
                )
                storage.saveMessage(assistantEntity)
            }

            updateState { it.copy(isLoading = false) }
        }
    }

    private suspend fun streamCompressed(
        turnId: String,
        recent: List<MessageEntity>,
        summary: String,
        onFinalText: (String) -> Unit
    ) {
        var accumulated = ""
        agent.chatCompressed(recent, summary)
            .onEach { chunk ->
                when (chunk) {
                    is StreamChunk.Text -> {
                        accumulated += chunk.value
                        updateTurn(turnId) { it.copy(compressedText = it.compressedText + chunk.value) }
                    }
                    is StreamChunk.Usage -> updateTurn(turnId) {
                        it.copy(
                            compressedInputTokens = chunk.inputTokens,
                            compressedOutputTokens = chunk.outputTokens
                        )
                    }
                }
            }
            .onCompletion { cause ->
                updateTurn(turnId) { it.copy(compressedDone = cause == null) }
                if (cause == null) onFinalText(accumulated)
            }
            .catch { error ->
                updateState { it.copy(error = error.toMessage()) }
                updateTurn(turnId) { it.copy(compressedDone = true) }
            }
            .collect {}
    }

    private suspend fun streamUncompressed(
        turnId: String,
        fullContext: List<ContextMessageDto>
    ) {
        agent.chatFull(fullContext)
            .onEach { chunk ->
                when (chunk) {
                    is StreamChunk.Text -> updateTurn(turnId) {
                        it.copy(uncompressedText = it.uncompressedText + chunk.value)
                    }
                    is StreamChunk.Usage -> updateTurn(turnId) {
                        it.copy(
                            uncompressedInputTokens = chunk.inputTokens,
                            uncompressedOutputTokens = chunk.outputTokens
                        )
                    }
                }
            }
            .onCompletion { cause ->
                updateTurn(turnId) { it.copy(uncompressedDone = cause == null) }
            }
            .catch { error ->
                updateState { it.copy(error = error.toMessage()) }
                updateTurn(turnId) { it.copy(uncompressedDone = true) }
            }
            .collect {}
    }

    private suspend fun tryCompress(): Boolean {
        updateState { it.copy(isSummarizing = true) }
        val didCompress = agent.compressIfNeeded()
        updateState { it.copy(isSummarizing = false) }
        return didCompress
    }

    fun clearHistory() {
        viewModelScope.launch {
            storage.clearAll()
            fullHistory.clear()
            updateState {
                it.copy(
                    turns = emptyList(),
                    currentSummary = "",
                    isSummarizing = false
                )
            }
        }
    }

    fun dismissError() = updateState { it.copy(error = null) }

    private fun updateTurn(turnId: String, update: (ConversationTurn) -> ConversationTurn) {
        updateState { state ->
            state.copy(turns = state.turns.map { if (it.id == turnId) update(it) else it })
        }
    }
}
