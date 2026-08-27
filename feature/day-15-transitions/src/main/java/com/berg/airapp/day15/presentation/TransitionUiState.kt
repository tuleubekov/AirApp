package com.berg.airapp.day15.presentation

import com.berg.airapp.day15.domain.Invariant
import com.berg.airapp.day15.domain.InvariantViolation
import com.berg.airapp.day15.domain.LlmCallLog
import java.util.UUID

// ── Task state machine ──────────────────────────────────────────────────

enum class TaskState { IDLE, PLANNING, EXECUTION, VALIDATION, DONE }

// Note: transition topology moved to TransitionGuard (domain layer).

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
     * Code guard: true when [PLAN:] tag was parsed in PLANNING phase.
     * PLANNING → EXECUTION is only allowed if hasPlan == true.
     *
     * Day 15: this flag is now persisted in TaskEntity — app restart no longer loses it.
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

/** A successful (or rollback) transition that the user sees as a banner. */
data class TransitionEvent(
    val id: String = UUID.randomUUID().toString(),
    val from: TaskState,
    val to: TaskState,
    val reason: String = ""
) {
    val isRollback: Boolean
        get() = from == TaskState.VALIDATION && to == TaskState.EXECUTION ||
                from == TaskState.EXECUTION  && to == TaskState.PLANNING
}

/**
 * Day 15: An attempted transition that was rejected by [TransitionGuard].
 *
 * Surfaces to the user so the refusal is visible — not a silent no-op.
 * Example: LLM emits [NEXT: EXECUTION] before a plan exists →
 *   "⛔ Переход PLANNING → EXECUTION запрещён — план ещё не сформирован"
 */
data class RejectedTransitionEvent(
    val id: String = UUID.randomUUID().toString(),
    val from: TaskState,
    val attempted: TaskState,
    val reason: String
)

data class InvariantConflict(
    val id: String = UUID.randomUUID().toString(),
    val violations: List<InvariantViolation>,
    val isFinal: Boolean = false
)

// ── UI state ────────────────────────────────────────────────────────────

data class TransitionUiState(
    val task: TaskData? = null,
    val messages: List<ChatMessage> = emptyList(),
    val streamingText: String = "",
    val profileFields: Map<String, String> = emptyMap(),
    val workingFacts: Map<String, String> = emptyMap(),
    val invariants: List<Invariant> = emptyList(),
    val inputText: String = "",
    val isLoading: Boolean = false,
    val isExtracting: Boolean = false,
    val transitionEvents: List<TransitionEvent> = emptyList(),
    /** Day 15: rejected transitions shown as banners — rejection is never silent. */
    val rejectedTransitions: List<RejectedTransitionEvent> = emptyList(),
    val conflictBanners: List<InvariantConflict> = emptyList(),
    val callLogs: List<LlmCallLog> = emptyList(),
    val error: String? = null
)
