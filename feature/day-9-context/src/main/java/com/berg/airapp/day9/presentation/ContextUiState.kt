package com.berg.airapp.day9.presentation

data class ConversationTurn(
    val id: String,
    val userMessage: String,

    // Ответ со сжатием (summary + recent)
    val compressedText: String = "",
    val compressedInputTokens: Int = 0,
    val compressedOutputTokens: Int = 0,
    val compressedDone: Boolean = false,

    // Ответ без сжатия (полная история)
    val uncompressedText: String = "",
    val uncompressedInputTokens: Int = 0,
    val uncompressedOutputTokens: Int = 0,
    val uncompressedDone: Boolean = false
) {
    val savingsPercent: Int
        get() {
            if (uncompressedInputTokens == 0) return 0
            return ((uncompressedInputTokens - compressedInputTokens) * 100.0 / uncompressedInputTokens).toInt()
        }

    val bothDone: Boolean get() = compressedDone && uncompressedDone
}

data class ContextUiState(
    val turns: List<ConversationTurn> = emptyList(),
    val inputText: String = "",
    val isLoading: Boolean = false,
    val isSummarizing: Boolean = false,
    val currentSummary: String = "",
    val error: String? = null
)
