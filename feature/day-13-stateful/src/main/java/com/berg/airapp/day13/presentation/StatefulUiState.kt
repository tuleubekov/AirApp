package com.berg.airapp.day13.presentation

import java.util.UUID

// ── Task state machine ──────────────────────────────────────────────────

enum class TaskState { IDLE, PLANNING, EXECUTION, VALIDATION, DONE }

/** Allowed transitions: key → list of allowed targets */
val TRANSITIONS = mapOf(
    TaskState.IDLE       to listOf(TaskState.PLANNING),
    TaskState.PLANNING   to listOf(TaskState.EXECUTION),
    TaskState.EXECUTION  to listOf(TaskState.VALIDATION, TaskState.PLANNING),
    TaskState.VALIDATION to listOf(TaskState.DONE, TaskState.EXECUTION),
    TaskState.DONE       to emptyList()
)

// ── Domain models ───────────────────────────────────────────────────────

data class TaskData(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val state: TaskState = TaskState.IDLE,
    val step: Int = 0,
    val total: Int = 0,
    val plan: List<String> = emptyList(),
    val done: List<String> = emptyList(),
    val current: String = "",
    val summary: String = "",
    val summaryCoveredUpTo: Int = 0
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String,
    val content: String,
    val phase: String = "",   // TaskState.name — which agent produced/received this
    val inputTokens: Int = 0,
    val outputTokens: Int = 0
)

/**
 * Pending transition waiting for user confirmation.
 * Set when agent response contains [NEXT: X].
 */
data class PendingTransition(
    val to: TaskState,
    val reason: String = "",
    val parsedPlan: List<String> = emptyList()  // pre-parsed from raw text (before tag stripping)
)

/**
 * Recorded state change event — shown as a banner in UI.
 * isRollback = true when we go back (VALIDATION → EXECUTION).
 */
data class TransitionEvent(
    val id: String = UUID.randomUUID().toString(),
    val from: TaskState,
    val to: TaskState,
    val reason: String = ""
) {
    val isRollback: Boolean
        get() = from == TaskState.VALIDATION && to == TaskState.EXECUTION ||
                from == TaskState.EXECUTION && to == TaskState.PLANNING
}

// ── UI state ────────────────────────────────────────────────────────────

data class StatefulUiState(
    val task: TaskData? = null,
    val messages: List<ChatMessage> = emptyList(),
    val streamingText: String = "",
    val profileFields: Map<String, String> = emptyMap(),
    val workingFacts: Map<String, String> = emptyMap(),
    val inputText: String = "",
    val isLoading: Boolean = false,
    val isExtracting: Boolean = false,
    val pendingTransition: PendingTransition? = null,
    val transitionEvents: List<TransitionEvent> = emptyList(),
    val profileExpanded: Boolean = false,
    val workingExpanded: Boolean = false,
    val error: String? = null
)
