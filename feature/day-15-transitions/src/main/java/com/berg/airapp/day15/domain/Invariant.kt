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

/**
 * An invariant as the model reported it, before it becomes an [Invariant] or a persisted row.
 *
 * Keywords stay comma-joined here because that is the invariant table's column format: this type
 * is the shape that crosses into `data` unchanged.
 */
data class ParsedInvariant(
    val key: String,
    val description: String,
    /** Comma-joined, as stored. */
    val forbiddenRaw: String,
    /** Comma-joined, as stored. */
    val requiredRaw: String
) {
    fun toInvariant() = Invariant(
        key         = key,
        description = description,
        forbidden   = forbiddenRaw.toKeywordList(),
        required    = requiredRaw.toKeywordList()
    )
}

/** Splits the comma-joined form used by the invariant table. */
fun String.toKeywordList(): List<String> =
    split(",").map { it.trim() }.filter { it.isNotEmpty() }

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
