package com.berg.airapp.day15.domain

import java.util.UUID

/**
 * How a [ChatMessage] came to exist, and therefore how it is rendered and routed.
 *
 * Deliberately separate from [ChatMessage.role], which is the wire role the Claude API accepts
 * ("user" / "assistant"). A weaker design would have invented `role = "arbiter"` and had the API
 * reject it; here orchestration messages stay valid on the wire and differ only in `type`.
 */
enum class MessageType {
    /** Regular user or assistant chat bubble. */
    CHAT,
    /** The Arbiter approved the plan. */
    ARBITER_APPROVED,
    /** The Arbiter refused the plan, with its reason. */
    ARBITER_REJECTED,
    /**
     * Legacy: rows written before approval and rejection became separate kinds, when the two
     * were told apart by the emoji the message text happened to start with. Never produced any
     * more; kept so old rows still render as an app message rather than as the user's own.
     */
    ARBITER_VERDICT,
    /** Invariant violation retry prompt — same visual as a rejected verdict. */
    INVARIANT_VIOLATION,
    /**
     * The retry did not help and no further one is coming.
     *
     * Shown in the chat where the violation happened, and deliberately withheld from the model's
     * window by [com.berg.airapp.day15.agent.AgentOrchestrator]: it reports an outcome and asks
     * for nothing, so in the context it would be a complaint with no task attached.
     */
    INVARIANT_FINAL,
    /**
     * Auto-generated orchestration trigger ("Начни шаг 1", "Продолжай", etc.).
     * Stored in DB and sent to the LLM — but never shown in the UI.
     */
    AUTO_TRIGGER
}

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
     * Code guard: true when a [PLAN:] tag was parsed in the PLANNING phase.
     * PLANNING → EXECUTION is only allowed if hasPlan == true.
     *
     * Day 15: persisted in TaskEntity — app restart no longer loses it.
     *
     * Lifecycle: set by a [PLAN:] tag, cleared on entering EXECUTION, and cleared again on an
     * EXECUTION → PLANNING rollback (the executor declared the plan unworkable, so a fresh one
     * is required). An Arbiter rejection does NOT clear it — the plan still exists, the user
     * refines and resubmits it. Clearing it there produced an unrecoverable
     * "план принят" / "план ещё не сформирован" dead-end.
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
    /** API role: "user" or "assistant". Never use custom values — see [type] instead. */
    val role: String,
    val content: String,
    val phase: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    /** Origin and rendering hint — decoupled from [role]. Defaults to [MessageType.CHAT]. */
    val type: MessageType = MessageType.CHAT
)
