package com.berg.airapp.day10.presentation.sliding

data class SlidingMessage(
    val id: String,
    val role: String,
    val content: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0
)

data class SlidingUiState(
    val allMessages: List<SlidingMessage> = emptyList(),  // все для отображения
    val inputText: String = "",
    val isLoading: Boolean = false,
    val streamingText: String = "",
    val windowSize: Int = 6,
    val error: String? = null
) {
    val windowStart: Int get() = maxOf(0, allMessages.size - windowSize)
    val messagesInWindow: Int get() = minOf(allMessages.size, windowSize)
}
