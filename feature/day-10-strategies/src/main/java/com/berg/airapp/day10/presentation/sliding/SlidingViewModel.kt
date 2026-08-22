package com.berg.airapp.day10.presentation.sliding

import androidx.lifecycle.viewModelScope
import com.berg.airapp.core.presentation.BaseViewModel
import com.berg.airapp.day10.api.StreamChunk
import com.berg.airapp.day10.strategy.SlidingWindowStrategy
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.UUID

class SlidingViewModel(
    private val strategy: SlidingWindowStrategy
) : BaseViewModel<SlidingUiState>(SlidingUiState()) {

    init {
        viewModelScope.launch {
            val messages = strategy.loadMessages().map { it.toUiMessage() }
            updateState { it.copy(allMessages = messages) }
        }
    }

    fun onInputChanged(text: String) = updateState { it.copy(inputText = text) }

    fun sendMessage() {
        val text = uiState.value.inputText.trim()
        if (text.isBlank() || uiState.value.isLoading) return

        val userMsg = SlidingMessage(id = UUID.randomUUID().toString(), role = "user", content = text)
        updateState { it.copy(allMessages = it.allMessages + userMsg, inputText = "", isLoading = true, error = null) }

        viewModelScope.launch {
            strategy.saveMessage("user", text)

            val allMessages = strategy.loadMessages()
            val window = strategy.applyWindow(allMessages)

            var inputTokens = 0
            var outputTokens = 0
            var accumulated = ""

            strategy.chat(window)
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
                        val assistantMsg = SlidingMessage(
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
            updateState { it.copy(allMessages = emptyList(), streamingText = "") }
        }
    }

    fun dismissError() = updateState { it.copy(error = null) }

    private fun com.berg.airapp.day10.db.MessageEntity.toUiMessage() =
        SlidingMessage(id = id, role = role, content = content)
}
