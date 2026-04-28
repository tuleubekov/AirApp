package com.berg.airapp.day8.presentation

import androidx.lifecycle.viewModelScope
import com.berg.airapp.core.presentation.BaseViewModel
import com.berg.airapp.day8.agent.TokenAgent
import com.berg.airapp.day8.api.StreamChunk
import com.berg.airapp.day8.db.MessageStorage
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.UUID

class TokensViewModel(
    private val agent: TokenAgent,
    private val storage: MessageStorage
) : BaseViewModel<TokensUiState>(TokensUiState()) {

    init {
        loadHistory()
    }

    private fun loadHistory() {
        viewModelScope.launch {
            val history = storage.loadAll()
            updateState { it.copy(messages = history) }
        }
    }

    fun onInputChanged(text: String) = updateState { it.copy(inputText = text) }

    fun sendMessage() {
        val text = uiState.value.inputText.trim()
        if (text.isBlank() || uiState.value.isLoading) return

        val userMessage = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = MessageRole.USER,
            content = text
        )

        updateState {
            it.copy(
                messages = it.messages + userMessage,
                inputText = "",
                isLoading = true,
                streamingMessage = "",
                streamingInputTokens = 0,
                streamingOutputTokens = 0,
                error = null
            )
        }

        viewModelScope.launch {
            storage.save(userMessage)

            val history = uiState.value.toAgentMessages()

            agent.run(history)
                .onEach { chunk ->
                    when (chunk) {
                        is StreamChunk.Text -> updateState {
                            it.copy(
                                streamingMessage = it.streamingMessage + chunk.value,
                                isLoading = false
                            )
                        }
                        // Usage приходит один раз в конце (message_delta)
                        // содержит и input и output tokens
                        is StreamChunk.Usage -> updateState {
                            it.copy(
                                streamingInputTokens = chunk.inputTokens,
                                streamingOutputTokens = chunk.outputTokens
                            )
                        }
                    }
                }
                .onCompletion { cause ->
                    val finalText = uiState.value.streamingMessage
                    val inputTokens = uiState.value.streamingInputTokens
                    val outputTokens = uiState.value.streamingOutputTokens

                    if (cause == null && finalText.isNotEmpty()) {
                        val assistantMessage = ChatMessage(
                            id = UUID.randomUUID().toString(),
                            role = MessageRole.ASSISTANT,
                            content = finalText,
                            inputTokens = inputTokens,
                            outputTokens = outputTokens
                        )
                        storage.save(assistantMessage)
                        updateState {
                            it.copy(
                                messages = it.messages + assistantMessage,
                                streamingMessage = "",
                                streamingInputTokens = 0,
                                streamingOutputTokens = 0,
                                isLoading = false
                            )
                        }
                    } else {
                        updateState {
                            it.copy(
                                streamingMessage = "",
                                streamingInputTokens = 0,
                                streamingOutputTokens = 0,
                                isLoading = false
                            )
                        }
                    }
                }
                .catch { error ->
                    updateState { it.copy(error = error.toMessage(), isLoading = false) }
                }
                .collect {}
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            storage.clearAll()
            updateState { it.copy(messages = emptyList()) }
        }
    }

    fun dismissError() = updateState { it.copy(error = null) }
}
