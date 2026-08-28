package com.berg.airapp.day15.presentation

import com.berg.airapp.day15.domain.Invariant
import com.berg.airapp.day15.domain.InvariantViolation
import com.berg.airapp.day15.domain.LlmCallLog
import java.util.UUID

// ── Task state machine ──────────────────────────────────────────────────

enum class TaskState { IDLE, PLANNING, EXECUTION, VALIDATION, DONE }

// Note: transition topology moved to TransitionGuard (domain layer).

// ── Message type ────────────────────────────────────────────────────────

/**
 * Controls how a [ChatMessage] is rendered in the UI.
 * Decoupled from [ChatMessage.role], which is the API role ("user" / "assistant").
 */
enum class MessageType {
    /** Regular user or assistant chat bubble. */
    CHAT,
    /** Arbiter verdict — left-aligned tertiaryContainer bubble. */
    ARBITER_VERDICT,
    /** Invariant violation retry prompt — same visual as ARBITER_VERDICT. */
    INVARIANT_VIOLATION,
    /**
     * Auto-generated orchestration trigger ("Начни шаг 1", "Продолжай", etc.).
     * Stored in DB and sent to the LLM — but never shown in the UI.
     */
    AUTO_TRIGGER
}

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
    /** API role: "user" or "assistant". Never use custom values — see [type] for UI rendering. */
    val role: String,
    val content: String,
    val phase: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    /** UI rendering hint — decoupled from [role]. Defaults to [MessageType.CHAT]. */
    val type: MessageType = MessageType.CHAT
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
    /** Day 15 Arbiter: true while the Arbiter LLM is evaluating the plan. */
    val isArbiterChecking: Boolean = false,
    val transitionEvents: List<TransitionEvent> = emptyList(),
    /** Day 15: rejected transitions shown as banners — rejection is never silent. */
    val rejectedTransitions: List<RejectedTransitionEvent> = emptyList(),
    val conflictBanners: List<InvariantConflict> = emptyList(),
    val callLogs: List<LlmCallLog> = emptyList(),
    val error: String? = null
)
