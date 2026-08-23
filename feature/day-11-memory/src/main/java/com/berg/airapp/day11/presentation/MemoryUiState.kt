package com.berg.airapp.day11.presentation

import com.berg.airapp.day11.memory.MemoryFact

data class ChatMessage(
    val id: String,
    val role: String,   // "user" | "assistant"
    val content: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0
)

data class MemoryUiState(
    // Short-term: текущий диалог (только в памяти)
    val messages: List<ChatMessage> = emptyList(),
    val streamingText: String = "",

    // Long-term: профиль пользователя (из DB)
    val profileFacts: List<MemoryFact> = emptyList(),
    val isExtractingProfile: Boolean = false,

    // Working: контекст текущей задачи (из DB)
    val workingFacts: List<MemoryFact> = emptyList(),
    val isExtractingWorking: Boolean = false,

    val inputText: String = "",
    val isLoading: Boolean = false,
    val error: String? = null
) {
    val isExtracting: Boolean get() = isExtractingProfile || isExtractingWorking
}
