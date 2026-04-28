package com.berg.airapp.day8.presentation

import com.berg.airapp.day8.agent.AgentMessage

enum class MessageRole { USER, ASSISTANT }

data class ChatMessage(
    val id: String,
    val role: MessageRole,
    val content: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0
) {
    val totalTokens: Int get() = inputTokens + outputTokens
}

data class TokensUiState(
    val messages: List<ChatMessage> = emptyList(),
    val inputText: String = "",
    val isLoading: Boolean = false,
    val streamingMessage: String = "",
    val streamingInputTokens: Int = 0,
    val streamingOutputTokens: Int = 0,
    val error: String? = null
) {
    val totalInputTokens: Int get() = messages.sumOf { it.inputTokens }
    val totalOutputTokens: Int get() = messages.sumOf { it.outputTokens }
    val totalTokens: Int get() = totalInputTokens + totalOutputTokens

    fun toAgentMessages(): List<AgentMessage> = messages.map {
        AgentMessage(
            role = if (it.role == MessageRole.USER) "user" else "assistant",
            content = it.content
        )
    }
}
