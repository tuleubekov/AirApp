package com.berg.airapp.day10.presentation.facts

import com.berg.airapp.day10.strategy.Fact

data class FactsMessage(
    val id: String,
    val role: String,
    val content: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0
)

data class FactsUiState(
    val allMessages: List<FactsMessage> = emptyList(),
    val facts: List<Fact> = emptyList(),
    val inputText: String = "",
    val isLoading: Boolean = false,
    val isExtractingFacts: Boolean = false,
    val streamingText: String = "",
    val error: String? = null
)
