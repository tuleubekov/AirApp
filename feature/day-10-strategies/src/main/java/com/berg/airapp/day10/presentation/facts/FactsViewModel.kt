package com.berg.airapp.day10.presentation.facts

import androidx.lifecycle.viewModelScope
import com.berg.airapp.core.presentation.BaseViewModel
import com.berg.airapp.day10.api.StreamChunk
import com.berg.airapp.day10.strategy.StickyFactsStrategy
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.UUID

class FactsViewModel(
    private val strategy: StickyFactsStrategy
) : BaseViewModel<FactsUiState>(FactsUiState()) {

    init {
        viewModelScope.launch {
            val messages = strategy.loadMessages().map { it.toUiMessage() }
            val facts = strategy.loadFacts()
            updateState { it.copy(allMessages = messages, facts = facts) }
        }
    }

    fun onInputChanged(text: String) = updateState { it.copy(inputText = text) }

    fun sendMessage() {
        val text = uiState.value.inputText.trim()
        if (text.isBlank() || uiState.value.isLoading) return

        val userMsg = FactsMessage(id = UUID.randomUUID().toString(), role = "user", content = text)
        updateState { it.copy(allMessages = it.allMessages + userMsg, inputText = "", isLoading = true, error = null) }

        viewModelScope.launch {
            strategy.saveMessage("user", text)

            // Извлекаем факты в фоне
            updateState { it.copy(isExtractingFacts = true) }
            val allMessages = strategy.loadMessages()
            val currentFacts = uiState.value.facts
            strategy.updateFacts(allMessages, currentFacts)
            val updatedFacts = strategy.loadFacts()
            updateState { it.copy(facts = updatedFacts, isExtractingFacts = false) }

            val window = strategy.applyWindow(allMessages)

            var inputTokens = 0
            var outputTokens = 0
            var accumulated = ""

            strategy.chat(updatedFacts, window)
                .onEach { chunk ->
                    when (chunk) {
                        is StreamChunk.Text -> {
                            accumulated += chunk.value
                            updateState { it.copy(streamingText = it.streamingText + chunk.value, isLoading = false) }
                        }
                        is StreamChunk.Usage -> { inputTokens = chunk.inputTokens; outputTokens = chunk.outputTokens }
                    }
                }
                .onCompletion { cause ->
                    if (cause == null && accumulated.isNotEmpty()) {
                        strategy.saveMessage("assistant", accumulated)
                        val assistantMsg = FactsMessage(
                            id = UUID.randomUUID().toString(),
                            role = "assistant",
                            content = accumulated,
                            inputTokens = inputTokens,
                            outputTokens = outputTokens
                        )
                        updateState { it.copy(allMessages = it.allMessages + assistantMsg, streamingText = "", isLoading = false) }
                    } else {
                        updateState { it.copy(streamingText = "", isLoading = false) }
                    }
                }
                .catch { e -> updateState { it.copy(error = e.toMessage(), isLoading = false) } }
                .collect {}
        }
    }

    fun clear() {
        viewModelScope.launch {
            strategy.clear()
            updateState { it.copy(allMessages = emptyList(), facts = emptyList(), streamingText = "") }
        }
    }

    fun dismissError() = updateState { it.copy(error = null) }

    private fun com.berg.airapp.day10.db.MessageEntity.toUiMessage() =
        FactsMessage(id = id, role = role, content = content)
}
