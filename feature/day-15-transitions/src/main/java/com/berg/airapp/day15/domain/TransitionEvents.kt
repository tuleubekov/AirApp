package com.berg.airapp.day15.domain

import java.util.UUID

/**
 * Things the state machine did — or refused to do — that the user must be able to see.
 *
 * The whole point of day 15 is that neither a transition nor a refusal is silent, so these are
 * outcomes of the domain, not decorations of the screen.
 */

/** A successful (or rollback) transition that the user sees as a banner. */
data class TransitionEvent(
    val id: String = UUID.randomUUID().toString(),
    val from: TaskState,
    val to: TaskState,
    val reason: String = ""
) {
    /** Delegates to [TransitionGuard] — the rollback rule has exactly one definition. */
    val isRollback: Boolean
        get() = TransitionGuard.isRollback(from, to)
}

/**
 * An attempted transition that was refused.
 *
 * Surfaces to the user so the refusal is visible — not a silent no-op.
 * Example: the executor asks to go back to planning while a guard forbids it →
 *   "⛔ Переход PLANNING → EXECUTION запрещён — план ещё не сформирован"
 */
data class RejectedTransitionEvent(
    val id: String = UUID.randomUUID().toString(),
    val from: TaskState,
    val attempted: TaskState,
    val reason: String
)

/** One or more invariants the model's answer broke. [isFinal] means the retry did not help. */
data class InvariantConflict(
    val id: String = UUID.randomUUID().toString(),
    val violations: List<InvariantViolation>,
    val isFinal: Boolean = false
)

/**
 * The Arbiter could not be reached — a transport failure, not a plan-quality judgement.
 *
 * Both used to collapse into the same "REJECTED" branch, so a dropped connection was reported
 * to the user as "уточните детали" and destructively cleared hasPlan. Now the plan is left
 * untouched and the user gets a retry.
 */
data class ArbiterUnavailable(
    val id: String = UUID.randomUUID().toString(),
    val cause: String
)
