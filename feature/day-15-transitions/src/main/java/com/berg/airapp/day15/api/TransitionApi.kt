package com.berg.airapp.day15.api

import com.berg.airapp.day15.api.dto.MessageDto
import com.berg.airapp.day15.api.dto.OutputConfig
import com.berg.airapp.day15.api.dto.OutputFormat
import com.berg.airapp.day15.api.dto.ToolDto
import com.berg.airapp.day15.api.dto.TransitionRequest
import com.berg.airapp.day15.api.dto.StreamEvent
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

sealed class StreamChunk {
    data class Text(val value: String) : StreamChunk()

    /**
     * A completed tool call: the model's control signal for this turn.
     *
     * [input] is the raw JSON of the call's arguments, exactly as assembled from the stream —
     * decoding it is the domain's business, not the transport's. Emitted only once the block has
     * closed, because until then the accumulated fragments are not valid JSON.
     */
    data class ToolCall(val name: String, val input: String) : StreamChunk()

    data class Usage(val inputTokens: Int, val outputTokens: Int) : StreamChunk()
}

class TransitionApi(
    private val client: HttpClient,
    private val json: Json,
    private val apiKey: String
) : LlmClient {
    companion object {
        private const val BASE_URL = "https://api.anthropic.com/v1/messages"
        private const val ANTHROPIC_VERSION = "2023-06-01"
        const val MODEL = "claude-haiku-4-5"
    }

    override fun stream(
        systemPrompt: String,
        messages: List<MessageDto>,
        maxTokens: Int,
        tools: List<ToolDto>
    ): Flow<StreamChunk> = stream(systemPrompt, messages, maxTokens, tools, schema = null)

    /**
     * One SSE request. With a [schema] the model's answer is constrained to it and arrives as
     * JSON text — no separate transport is needed, the deltas simply carry JSON instead of prose.
     */
    private fun stream(
        systemPrompt: String,
        messages: List<MessageDto>,
        maxTokens: Int,
        tools: List<ToolDto>,
        schema: JsonObject?,
        temperature: Double? = null
    ): Flow<StreamChunk> = channelFlow {
        client.preparePost(BASE_URL) {
            contentType(ContentType.Application.Json)
            header("x-api-key", apiKey)
            header("anthropic-version", ANTHROPIC_VERSION)
            setBody(
                TransitionRequest(
                    model        = MODEL,
                    maxTokens    = maxTokens,
                    system       = systemPrompt,
                    messages     = messages,
                    stream       = true,
                    // An empty array is not "no tools" to the API — omit the field entirely.
                    tools        = tools.ifEmpty { null },
                    outputConfig = schema?.let { OutputConfig(OutputFormat(schema = it)) },
                    temperature  = temperature
                )
            )
        }.execute { response ->
            if (response.status.value !in 200..299)
                throw Exception("API error ${response.status.value}: ${response.body<String>()}")
            var inputTokens = 0
            // Keyed by block index: prose and several tool calls stream interleaved, and each
            // call's arguments arrive as JSON fragments that mean nothing until concatenated.
            val pendingCalls = mutableMapOf<Int, PendingToolCall>()
            val channel = response.body<ByteReadChannel>()
            while (!channel.isClosedForRead) {
                val line = channel.readUTF8Line() ?: break
                if (!line.startsWith("data: ")) continue
                val data = line.removePrefix("data: ")
                if (data == "[DONE]") break
                val event = runCatching { json.decodeFromString<StreamEvent>(data) }.getOrNull() ?: continue
                when (event.type) {
                    "message_start"       -> inputTokens = event.message?.usage?.inputTokens ?: 0
                    "content_block_start" -> {
                        val block = event.contentBlock
                        if (block?.type == "tool_use") {
                            pendingCalls[event.index] = PendingToolCall(block.name)
                        }
                    }
                    "content_block_delta" -> {
                        val delta = event.delta ?: continue
                        when (delta.type) {
                            "text_delta"       -> delta.text?.let { send(StreamChunk.Text(it)) }
                            "input_json_delta" ->
                                delta.partialJson?.let { pendingCalls[event.index]?.input?.append(it) }
                        }
                    }
                    "content_block_stop"  -> pendingCalls.remove(event.index)?.let { call ->
                        // A no-argument tool such as `report_step_done` may close without a
                        // single delta; its call is still a call, with an empty argument object.
                        val input = call.input.toString().ifBlank { "{}" }
                        send(StreamChunk.ToolCall(call.name, input))
                    }
                    "message_delta"       -> send(StreamChunk.Usage(inputTokens, event.usage?.outputTokens ?: 0))
                }
            }
        }
    }

    /** One tool call being assembled from the stream. */
    private class PendingToolCall(val name: String) {
        val input = StringBuilder()
    }

    override suspend fun complete(systemPrompt: String, userMessage: String, maxTokens: Int): LlmResponse =
        collectResponse(systemPrompt, userMessage, maxTokens, schema = null)

    override suspend fun structured(
        systemPrompt: String,
        userMessage: String,
        schema: JsonObject,
        maxTokens: Int,
        temperature: Double?
    ): LlmResponse = collectResponse(systemPrompt, userMessage, maxTokens, schema, temperature)

    /**
     * Collects a non-streamed answer — the prose **and** the usage.
     *
     * The `when` is exhaustive on purpose. Its previous form was `if (it is StreamChunk.Text)`,
     * which silently discarded [StreamChunk.Usage]: these calls are billed like any other and
     * were reported as free. Spelling every branch out means the next chunk type added to the
     * protocol has to be decided here rather than dropped by omission.
     */
    private suspend fun collectResponse(
        systemPrompt: String,
        userMessage: String,
        maxTokens: Int,
        schema: JsonObject?,
        temperature: Double? = null
    ): LlmResponse {
        val text = StringBuilder()
        var inputTokens = 0
        var outputTokens = 0
        stream(
            systemPrompt, listOf(MessageDto("user", userMessage)), maxTokens,
            tools = emptyList(), schema = schema, temperature = temperature
        )
            .onEach { chunk ->
                when (chunk) {
                    is StreamChunk.Text  -> text.append(chunk.value)
                    is StreamChunk.Usage -> {
                        inputTokens  = chunk.inputTokens
                        outputTokens = chunk.outputTokens
                    }
                    // No tools are offered on this path, so the API cannot send one back.
                    is StreamChunk.ToolCall -> Unit
                }
            }
            .collect()
        return LlmResponse(text.toString(), inputTokens, outputTokens)
    }
}
