package com.berg.airapp.day15.api.dto

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class TransitionRequest(
    val model: String,
    @SerialName("max_tokens") val maxTokens: Int,
    val system: String,
    val messages: List<MessageDto>,
    val stream: Boolean = false,
    /**
     * Constrains the answer to a JSON schema.
     *
     * Null for conversational turns — they are prose. Set for the Arbiter, whose whole answer is
     * a verdict: a typed field cannot be malformed the way "[VERDICT: OK]" written without the
     * brackets could, and that failure used to be reported to the user as a plan-quality
     * rejection. kotlinx omits a property equal to its default, so a null is simply absent.
     */
    @SerialName("output_config") val outputConfig: OutputConfig? = null,
    /**
     * Sampling temperature, 0.0–1.0.
     *
     * Null for conversational turns, which legitimately want the model's default. Set to 0 for
     * the Arbiter: a gate whose value is an independent, low-variance judgement was running at
     * the API default of 1.0 — maximum entropy — against five subjective criteria, so the same
     * plan could be approved once and refused the next time. Not a determinism guarantee, but it
     * collapses most of the spread. `claude-haiku-4-5` accepts it (the parameter is only removed
     * on Opus 4.7 and later).
     */
    val temperature: Double? = null
)

@Serializable
data class OutputConfig(val format: OutputFormat)

@Serializable
data class OutputFormat(
    /**
     * Must reach the wire even though it never varies.
     *
     * kotlinx omits any property equal to its default, so without [EncodeDefault] this discriminator
     * would be dropped and the request would arrive with a schema and no `type` to interpret it by.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val type: String = "json_schema",
    val schema: JsonObject
)

@Serializable
data class MessageDto(val role: String, val content: String)

@Serializable
data class StreamEvent(
    val type: String,
    val delta: DeltaDto? = null,
    val message: MessageStartDto? = null,
    val usage: UsageDto? = null
)

@Serializable
data class DeltaDto(val type: String = "", val text: String? = null)

@Serializable
data class MessageStartDto(val usage: UsageDto? = null)

@Serializable
data class UsageDto(
    @SerialName("input_tokens") val inputTokens: Int = 0,
    @SerialName("output_tokens") val outputTokens: Int = 0
)
