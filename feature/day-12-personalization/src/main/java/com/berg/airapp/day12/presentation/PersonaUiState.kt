package com.berg.airapp.day12.presentation

import java.util.UUID

data class ChatMessage(
    val id: String,
    val role: String,
    val content: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0
)

data class PersonaSession(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Сессия",
    val messages: List<ChatMessage> = emptyList(),
    val streamingText: String = "",
    val profileFields: Map<String, String> = emptyMap(),
    val workingFacts: Map<String, String> = emptyMap(),
    val summary: String = "",
    val summaryCoveredUpTo: Int = 0
)

data class PersonaUiState(
    val sessions: List<PersonaSession> = emptyList(),
    val activeSessionId: String = "",
    val inputText: String = "",
    val isLoading: Boolean = false,
    val isExtracting: Boolean = false,
    val profileExpanded: Boolean = true,
    val workingExpanded: Boolean = false,
    val error: String? = null
) {
    val activeSession: PersonaSession? get() = sessions.find { it.id == activeSessionId }
}
