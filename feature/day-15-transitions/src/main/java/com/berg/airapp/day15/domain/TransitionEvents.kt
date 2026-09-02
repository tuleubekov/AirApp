package com.berg.airapp.day15.domain

import java.util.UUID

/**
 * Things the state machine refused to do, or could not finish, that the user must be able to see.
 *
 * The whole point of day 15 is that a refusal is never a silent no-op, so these are outcomes of
 * the domain, not decorations of the screen. A *successful* transition is deliberately not among
 * them: it already shows up in the chat as a phase divider and in the state panel, so announcing
 * it a third time in a banner told the user nothing new.
 */

/**
 * An attempted transition that was refused.
 *
 * Surfaces to the user so the refusal is visible — not a silent no-op.
 * Example: the model emits [NEXT: EXECUTION] before a plan exists →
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
