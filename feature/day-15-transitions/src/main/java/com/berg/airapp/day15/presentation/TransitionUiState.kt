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
     *
     * Lifecycle: set by a [PLAN:] tag, cleared on entering EXECUTION, restored on an
     * EXECUTION → PLANNING rollback (the plan survives the rollback, so the guard must too).
     * An Arbiter rejection does NOT clear it — the plan still exists, the user refines and
     * resubmits it. Clearing it there produced an unrecoverable "план принят" / "план ещё
     * не сформирован" dead-end.
     */
    val hasPlan: Boolean = false,
    /**
     * What VALIDATION asked to fix, carried into the EXECUTION system prompt.
     * Blank in a normal forward run; non-blank means "this is a rework pass, do not walk
     * the plan from step 1 again". Previously the reason was captured and thrown away.
     */
    val reworkNote: String = "",
    /** How many VALIDATION → EXECUTION rounds have been spent. Bounds the rework loop. */
    val reworkCount: Int = 0
) {
    /**
     * True once every plan step has been reported done.
     *
     * [step] is clamped to [total], so completion is never signalled by an out-of-range step —
     * "Шаг 6/5" is no longer representable, and the EXECUTION → VALIDATION transition is driven
     * by this flag in code rather than by the model remembering to emit [NEXT: VALIDATION].
     */
    val allStepsDone: Boolean
        get() = total > 0 && done.size >= total
}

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

/**
 * The Arbiter could not be reached — a transport failure, not a plan-quality judgement.
 *
 * Previously both collapsed into the same "REJECTED" branch, so a dropped connection was
 * reported to the user as "уточните детали" and destructively cleared hasPlan. Now the plan
 * is left untouched and the user gets a retry.
 */
data class ArbiterUnavailable(
    val id: String = UUID.randomUUID().toString(),
    val cause: String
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
    /**
     * A response has been committed and its follow-up action is still being decided.
     *
     * The decision suspends on Room writes, and `isLoading` is already false by then, so without
     * this the composer briefly re-opened between a finished turn and the turn it starts —
     * and a message sent in that window cancelled the pending follow-up.
     */
    val isSettling: Boolean = false,
    val isExtracting: Boolean = false,
    /** Day 15 Arbiter: true while the Arbiter LLM is evaluating the plan. */
    val isArbiterChecking: Boolean = false,
    /** Set when the Arbiter call failed to reach the API — offers a retry, keeps the plan. */
    val arbiterUnavailable: ArbiterUnavailable? = null,
    /**
     * The Arbiter rejected the current plan on its merits.
     *
     * [TaskData.hasPlan] deliberately stays true through a rejection (the plan still exists),
     * so this is what stops the "План готов — напишите «продолжаем»" hint from rendering
     * directly under "❌ Арбитр: ...". Cleared when a new [PLAN:] is captured.
     */
    val planRejected: Boolean = false,
    val transitionEvents: List<TransitionEvent> = emptyList(),
    /** Day 15: rejected transitions shown as banners — rejection is never silent. */
    val rejectedTransitions: List<RejectedTransitionEvent> = emptyList(),
    val conflictBanners: List<InvariantConflict> = emptyList(),
    val callLogs: List<LlmCallLog> = emptyList(),
    val error: String? = null
)
