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
 *
 * Phase-aware enforcement:
 *   PLANNING   — only FORBIDDEN checked. REQUIRED is skipped: the agent is having
 *                a conversation (clarifying, refusing, asking questions) so "fun" or
 *                "IntArray" naturally won't appear in every message.
 *   EXECUTION  — both FORBIDDEN and REQUIRED enforced: actual code must be produced.
 *   VALIDATION — both enforced: the reviewer examines the implementation.
 *
 * This prevents false-positive retries when the agent correctly refuses a bad request
 * during PLANNING but its refusal message doesn't contain code keywords.
 */
object InvariantChecker {

    fun validate(
        response: String,
        invariants: List<Invariant>,
        phase: String = "EXECUTION"   // default: strict (both FORBIDDEN + REQUIRED)
    ): List<InvariantViolation> {
        val isPlanning = phase.equals("PLANNING", ignoreCase = true)

        return invariants
            .filter { it.hasCodeCheck }
            .mapNotNull { inv ->
                val lower = response.lowercase()

                // FORBIDDEN: always enforced — even in PLANNING the agent must not
                // recommend/suggest a forbidden technology.
                val forbiddenHit = inv.forbidden.firstOrNull { it.lowercase() in lower }
                if (forbiddenHit != null) {
                    return@mapNotNull InvariantViolation(inv, "Содержит запрещённое: «$forbiddenHit»")
                }

                // REQUIRED: only enforced outside PLANNING.
                // In PLANNING the agent converses — it's not writing the final artifact yet.
                if (!isPlanning && inv.required.isNotEmpty() &&
                    inv.required.none { it.lowercase() in lower }
                ) {
                    return@mapNotNull InvariantViolation(
                        inv, "Отсутствует обязательное: ${inv.required.joinToString(", ")}"
                    )
                }

                null  // invariant satisfied
            }
    }
}
