package com.berg.airapp.day15.domain

import com.berg.airapp.day15.presentation.TaskState

/**
 * Day 15: Controlled state transitions — the state machine topology lives here,
 * in the domain layer, not scattered across the ViewModel.
 *
 * From the lecture:
 *   val transitions = mapOf(
 *       PLANNING   to listOf(EXECUTION),
 *       EXECUTION  to listOf(VALIDATION, PLANNING),  // PLANNING = rollback
 *       VALIDATION to listOf(DONE, EXECUTION),       // EXECUTION = rework
 *       DONE       to emptyList()
 *   )
 *   fun transition(ctx, target): TaskContext {
 *       val allowed = transitions[ctx.state]
 *       require(target in allowed!!) { "${ctx.state} → $target запрещён" }
 *       return ctx.copy(state = target)
 *   }
 *
 * Key principle: the transition logic is deterministic code, not a "request" to the LLM.
 * The ViewModel calls [validate] before every transition — an invalid attempt is always
 * rejected, regardless of what the LLM says.
 */
object TransitionGuard {

    /**
     * Canonical allowed transitions.
     * Source of truth — shared by ViewModel and unit tests.
     */
    val TRANSITIONS: Map<TaskState, List<TaskState>> = mapOf(
        TaskState.IDLE       to listOf(TaskState.PLANNING),
        TaskState.PLANNING   to listOf(TaskState.EXECUTION),
        TaskState.EXECUTION  to listOf(TaskState.VALIDATION, TaskState.PLANNING),
        TaskState.VALIDATION to listOf(TaskState.DONE, TaskState.EXECUTION),
        TaskState.DONE       to emptyList()
    )

    /** Returns the states reachable from [state]. */
    fun allowedFrom(state: TaskState): List<TaskState> =
        TRANSITIONS[state] ?: emptyList()

    /**
     * Validates a requested transition.
     * Returns [TransitionResult.Allowed] or [TransitionResult.Rejected] with a human-readable reason.
     *
     * Callers check the result and surface [TransitionResult.Rejected] to the user —
     * the UI shows a [RejectedTransitionEvent] banner so the rejection is visible.
     */
    fun validate(from: TaskState, to: TaskState): TransitionResult {
        val allowed = allowedFrom(from)
        return if (to in allowed) {
            TransitionResult.Allowed
        } else {
            val allowedStr = if (allowed.isEmpty()) "нет (финальное состояние)"
                             else allowed.joinToString(", ") { it.name }
            TransitionResult.Rejected(
                reason = "Переход ${from.name} → ${to.name} запрещён. " +
                         "Разрешено из ${from.name}: $allowedStr"
            )
        }
    }

    /** True for rollback transitions (agent requests rework). */
    fun isRollback(from: TaskState, to: TaskState): Boolean =
        from == TaskState.VALIDATION && to == TaskState.EXECUTION ||
        from == TaskState.EXECUTION  && to == TaskState.PLANNING
}

sealed class TransitionResult {
    /** Transition is allowed — proceed. */
    data object Allowed : TransitionResult()

    /** Transition is not in the allowed map — reject with [reason]. */
    data class Rejected(val reason: String) : TransitionResult()
}
