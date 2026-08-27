package com.berg.airapp.day15.domain

/**
 * Day 15 (carried from Day 14): Invariant — a constraint enforced deterministically in code.
 */
data class Invariant(
    val key: String,
    val description: String,
    val forbidden: List<String> = emptyList(),
    val required: List<String> = emptyList()
) {
    fun check(response: String): Boolean {
        val lower = response.lowercase()
        if (forbidden.any { it.lowercase() in lower }) return false
        if (required.isNotEmpty() && required.none { it.lowercase() in lower }) return false
        return true
    }

    val hasCodeCheck: Boolean
        get() = forbidden.isNotEmpty() || required.isNotEmpty()
}

data class InvariantViolation(
    val invariant: Invariant,
    val reason: String
)

object InvariantChecker {

    fun validate(
        response: String,
        invariants: List<Invariant>,
        phase: String = "EXECUTION"
    ): List<InvariantViolation> {
        val isPlanning = phase.equals("PLANNING", ignoreCase = true)

        return invariants
            .filter { it.hasCodeCheck }
            .mapNotNull { inv ->
                val lower = response.lowercase()
                val forbiddenHit = inv.forbidden.firstOrNull { it.lowercase() in lower }
                if (forbiddenHit != null) {
                    return@mapNotNull InvariantViolation(inv, "Содержит запрещённое: «$forbiddenHit»")
                }
                if (!isPlanning && inv.required.isNotEmpty() &&
                    inv.required.none { it.lowercase() in lower }
                ) {
                    return@mapNotNull InvariantViolation(
                        inv, "Отсутствует обязательное: ${inv.required.joinToString(", ")}"
                    )
                }
                null
            }
    }
}
