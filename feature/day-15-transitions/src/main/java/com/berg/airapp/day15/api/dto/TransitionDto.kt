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
     * The control surface offered to this turn — and only to this turn.
     *
     * Null for calls that have nothing to control (the Arbiter, memory extraction). For the three
     * conversational phases it carries their own tools, which is where the guarantee comes from:
     * a planner is not given a tool that opens EXECUTION, so requesting that transition is not
     * something it can express. Under the tag protocol every tag matched in every phase and the
     * refusal had to be written as a rule in [com.berg.airapp.day15.domain.TaskMachine].
     */
    val tools: List<ToolDto>? = null,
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

/**
 * One tool, as declared to the model.
 *
 * There is no `tool_result` counterpart anywhere in this module, and that is deliberate rather
 * than unfinished: these tools do not compute anything the model needs back. They are the
 * protocol by which it *signals*, so the turn ends when one is called. The API's rule that a
 * `tool_use` block must be answered by a matching `tool_result` binds only within the history
 * that gets resent, and this module rebuilds history from stored plain text — no `tool_use`
 * block ever travels back, so no dangling call can exist.
 */
@Serializable
data class ToolDto(
    val name: String,
    val description: String,
    @SerialName("input_schema") val inputSchema: JsonObject,
    /**
     * Schema-guarantees the arguments. Null — absent from the wire — for a tool that takes none.
     *
     * The default is null rather than true precisely so that omission is the encoded outcome:
     * kotlinx drops a property equal to its default, so `strict = true` is always serialised and
     * an argument-less tool never claims a guarantee over an empty schema.
     */
    val strict: Boolean? = null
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
    /**
     * Which content block the event belongs to.
     *
     * Load-bearing for tool calls: a response may open several blocks at once — prose plus two
     * `record_invariant` calls — and their deltas arrive interleaved. The index is what keeps
     * each accumulating buffer separate.
     */
    val index: Int = -1,
    @SerialName("content_block") val contentBlock: ContentBlockDto? = null,
    val delta: DeltaDto? = null,
    val message: MessageStartDto? = null,
    val usage: UsageDto? = null
)

/** The header of a content block. `name` is populated only for `tool_use`. */
@Serializable
data class ContentBlockDto(
    val type: String = "",
    val name: String = ""
)

@Serializable
data class DeltaDto(
    val type: String = "",
    val text: String? = null,
    /**
     * A fragment of a tool call's arguments.
     *
     * The API streams tool input as *partial JSON strings* — no single delta is parseable on its
     * own, and the fragments must be concatenated in arrival order until the block closes.
     */
    @SerialName("partial_json") val partialJson: String? = null
)

@Serializable
data class MessageStartDto(val usage: UsageDto? = null)

@Serializable
data class UsageDto(
    @SerialName("input_tokens") val inputTokens: Int = 0,
    @SerialName("output_tokens") val outputTokens: Int = 0
)
