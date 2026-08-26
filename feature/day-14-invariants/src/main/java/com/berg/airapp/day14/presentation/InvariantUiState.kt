package com.berg.airapp.day14.presentation

import com.berg.airapp.day14.domain.Invariant
import com.berg.airapp.day14.domain.InvariantViolation
import com.berg.airapp.day14.domain.LlmCallLog
import java.util.UUID

// ── Task state machine ──────────────────────────────────────────────────

enum class TaskState { IDLE, PLANNING, EXECUTION, VALIDATION, DONE }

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
    /**
     * Day 14 code guard: true когда [PLAN:] тег был распарсен в PLANNING фазе.
     * Переход PLANNING → EXECUTION разрешён только при hasPlan == true.
     * Это детерминированная проверка на уровне кода, не «просьба» в промпте.
     */
    val hasPlan: Boolean = false
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String,
    val content: String,
    val phase: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0
)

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

/**
 * Day 14: Detected invariant conflict.
 * Shown as a banner in the chat — the user sees exactly which invariant
 * was violated and why the agent refused or was retried.
 */
data class InvariantConflict(
    val id: String = UUID.randomUUID().toString(),
    val violations: List<InvariantViolation>,
    /** true = this was the second attempt (retry exhausted), false = first detection */
    val isFinal: Boolean = false
)

// ── UI state ────────────────────────────────────────────────────────────

data class InvariantUiState(
    val task: TaskData? = null,
    val messages: List<ChatMessage> = emptyList(),
    val streamingText: String = "",
    val profileFields: Map<String, String> = emptyMap(),
    val workingFacts: Map<String, String> = emptyMap(),
    /** Day 14: active invariants for this task */
    val invariants: List<Invariant> = emptyList(),
    val inputText: String = "",
    val isLoading: Boolean = false,
    val isExtracting: Boolean = false,
    val transitionEvents: List<TransitionEvent> = emptyList(),
    /** Day 14: banners shown when code-level check detected a violation */
    val conflictBanners: List<InvariantConflict> = emptyList(),
    val profileExpanded: Boolean = false,
    val workingExpanded: Boolean = false,
    val invariantsExpanded: Boolean = true,
    /** LLM call logs — captured in memory, exported to file on demand */
    val callLogs: List<LlmCallLog> = emptyList(),
    val error: String? = null
)
