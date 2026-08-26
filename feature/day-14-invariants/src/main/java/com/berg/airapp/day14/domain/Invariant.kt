package com.berg.airapp.day14.domain

/**
 * Day 14: Invariant — a constraint enforced deterministically in code.
 *
 * From the lecture:
 *   abstract class Invariant {
 *       abstract val description: String
 *       abstract fun check(response: String): Boolean
 *   }
 *
 * Since invariants are defined at runtime (by the LLM during planning),
 * we implement check() using explicit [forbidden] / [required] keyword lists
 * stored in the DB — a deterministic Kotlin check, not a "request" to the LLM.
 *
 * Antipattern: invariants only in the system prompt → the LLM may ignore them.
 * Correct:     invariants in the prompt (for reasoning) + check() in code (for enforcement).
 */
data class Invariant(
    val key: String,
    val description: String,
    /** Keywords that MUST NOT appear in the LLM response (any match → violation). */
    val forbidden: List<String> = emptyList(),
    /** Keywords where at LEAST ONE must appear (all absent → violation). */
    val required: List<String> = emptyList()
) {
    /**
     * Returns true if the response satisfies this invariant.
     * Deterministic — no LLM involved.
     */
    fun check(response: String): Boolean {
        val lower = response.lowercase()
        if (forbidden.any { it.lowercase() in lower }) return false
        if (required.isNotEmpty() && required.none { it.lowercase() in lower }) return false
        return true
    }

    /** True only if this invariant can be verified by keyword matching. */
    val hasCodeCheck: Boolean
        get() = forbidden.isNotEmpty() || required.isNotEmpty()
}

/** A detected violation: which invariant failed and why. */
data class InvariantViolation(
    val invariant: Invariant,
    val reason: String
)

/**
 * Runs all invariants against an LLM response.
 * Matches the lecture's validateResponse() pattern.
 */
object InvariantChecker {

    fun validate(response: String, invariants: List<Invariant>): List<InvariantViolation> {
        return invariants
            .filter { it.hasCodeCheck }          // only invariants with explicit keywords
            .mapNotNull { inv ->
                if (inv.check(response)) return@mapNotNull null
                val lower = response.lowercase()
                val reason = when {
                    inv.forbidden.isNotEmpty() -> {
                        val hit = inv.forbidden.firstOrNull { it.lowercase() in lower }
                        if (hit != null) "Содержит запрещённое: «$hit»"
                        else "Нарушены обязательные условия"
                    }
                    inv.required.isNotEmpty() ->
                        "Отсутствует обязательное: ${inv.required.joinToString(", ")}"
                    else -> "Нарушен инвариант"
                }
                InvariantViolation(inv, reason)
            }
    }
}
