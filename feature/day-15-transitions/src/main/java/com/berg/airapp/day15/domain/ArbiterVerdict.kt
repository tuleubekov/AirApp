package com.berg.airapp.day15.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The Arbiter's answer.
 *
 * Absence of a verdict is deliberately not a value here: the caller treats it as "arbiter
 * unavailable", never as a rejection. Collapsing the two is what made a dropped connection read
 * as a plan-quality judgement.
 */
sealed interface Verdict {
    data object Ok : Verdict
    data class Rejected(val reason: String) : Verdict
}

/**
 * The Arbiter answers through a typed channel rather than in prose.
 *
 * Every other agent still signals with tags, because that is what day 15 is about — the model
 * proposes, the code disposes. The Arbiter is the exception that proves the rule: its whole
 * output *is* the decision, there is no prose to stream, so there is nothing to gain from
 * carrying it in text and one whole failure class to lose. "VERDICT: OK" written without the
 * brackets, a preamble before the line, a truncated answer — all of them used to land in the
 * same branch as a real rejection.
 */
object ArbiterProtocol {

    /**
     * JSON Schema the answer must match.
     *
     * `additionalProperties: false` and an explicit `required` list are mandatory for structured
     * outputs; numeric and length constraints are not supported and are not used here.
     */
    val SCHEMA: JsonObject = buildJsonObject {
        put("type", "object")
        put("additionalProperties", false)
        putJsonArray("required") { add("approved"); add("reason") }
        putJsonObject("properties") {
            putJsonObject("approved") {
                put("type", "boolean")
                put("description", "true если план готов к выполнению")
            }
            putJsonObject("reason") {
                put("type", "string")
                put("description", "если approved=false — что конкретно мешает, одним предложением; иначе пустая строка")
            }
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Payload(val approved: Boolean, val reason: String = "")

    /** Null when the answer could not be read — a transport or protocol failure, not a rejection. */
    fun decode(raw: String): Verdict? = runCatching {
        val payload = json.decodeFromString<Payload>(raw)
        if (payload.approved) Verdict.Ok else Verdict.Rejected(payload.reason.trim())
    }.getOrNull()
}
