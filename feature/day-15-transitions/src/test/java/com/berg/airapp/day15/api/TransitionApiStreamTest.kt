package com.berg.airapp.day15.api

import com.berg.airapp.day15.api.dto.MessageDto
import com.berg.airapp.day15.api.dto.ToolDto
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The SSE reader, driven by a canned response body.
 *
 * Stage 8-A shipped a bug that only a live call with an API key would have shown — a schema sent
 * without its discriminator — and it was a test of the *request* that caught it. This is the same
 * move for the *response*: the tool-call event shapes below are the ones the streaming
 * documentation specifies, so the reader is pinned against the protocol rather than against a
 * recollection of it.
 *
 * The interleaving matters most. A response may open prose and several tool calls at once, their
 * deltas arrive mixed together, and no single `input_json_delta` is valid JSON on its own — only
 * the block index keeps the accumulating buffers apart.
 */
class TransitionApiStreamTest {

    private val json = Json { ignoreUnknownKeys = true }

    private var lastRequestBody: String = ""

    private fun apiReturning(sse: String): TransitionApi {
        val engine = MockEngine { request ->
            lastRequestBody = request.body.toByteArray().decodeToString()
            respond(
                content = ByteReadChannel(sse),
                headers = headersOf(HttpHeaders.ContentType, "text/event-stream")
            )
        }
        val client = HttpClient(engine) { install(ContentNegotiation) { json(json) } }
        return TransitionApi(client, json, apiKey = "test-key")
    }

    private fun sse(vararg events: String) = events.joinToString("\n\n") { "data: $it" } + "\n\n"

    private val someTool = ToolDto(
        name = "report_step_done",
        description = "шаг выполнен",
        inputSchema = buildJsonObject { put("type", "object") }
    )

    private suspend fun TransitionApi.collect(tools: List<ToolDto> = emptyList()) =
        stream("система", listOf(MessageDto("user", "привет")), maxTokens = 64, tools = tools).toList()

    // ── Prose and control in one response ─────────────────────────────

    @Test
    fun `a tool call is assembled from its fragments and emitted when the block closes`() = runTest {
        val api = apiReturning(sse(
            """{"type":"message_start","message":{"usage":{"input_tokens":11}}}""",
            """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Шаг сделан."}}""",
            """{"type":"content_block_stop","index":0}""",
            """{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"propose_plan","input":{}}}""",
            """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":""}}""",
            """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"steps\":"}}""",
            """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":" [\"раз\"]}"}}""",
            """{"type":"content_block_stop","index":1}""",
            """{"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":89}}""",
            """{"type":"message_stop"}"""
        ))

        val chunks = api.collect()

        assertEquals(listOf("Шаг сделан."), chunks.filterIsInstance<StreamChunk.Text>().map { it.value })
        val call = chunks.filterIsInstance<StreamChunk.ToolCall>().single()
        assertEquals("propose_plan", call.name)
        assertEquals("""{"steps": ["раз"]}""", call.input)
        assertEquals(StreamChunk.Usage(inputTokens = 11, outputTokens = 89), chunks.last())
    }

    @Test
    fun `two calls streaming at once do not bleed into each other`() = runTest {
        // Exactly what `record_invariant` twice in one planning answer looks like on the wire.
        val api = apiReturning(sse(
            """{"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"t1","name":"record_invariant","input":{}}}""",
            """{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"t2","name":"record_invariant","input":{}}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"{\"key\":\"a"}}""",
            """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"key\":\"b"}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"\"}"}}""",
            """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"\"}"}}""",
            """{"type":"content_block_stop","index":1}""",
            """{"type":"content_block_stop","index":0}"""
        ))

        val calls = api.collect().filterIsInstance<StreamChunk.ToolCall>()

        assertEquals(2, calls.size)
        assertEquals("""{"key":"b"}""", calls[0].input)   // block 1 closed first
        assertEquals("""{"key":"a"}""", calls[1].input)
    }

    @Test
    fun `a call with no arguments still arrives as a call`() = runTest {
        // A parameterless tool can close without a single input delta.
        val api = apiReturning(sse(
            """{"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"t1","name":"report_step_done","input":{}}}""",
            """{"type":"content_block_stop","index":0}"""
        ))

        val call = api.collect().filterIsInstance<StreamChunk.ToolCall>().single()

        assertEquals("report_step_done", call.name)
        assertEquals("an empty buffer must read as an empty object, not as a failure", "{}", call.input)
    }

    @Test
    fun `closing a text block is not mistaken for a tool call`() = runTest {
        val api = apiReturning(sse(
            """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"просто текст"}}""",
            """{"type":"content_block_stop","index":0}"""
        ))

        val chunks = api.collect()

        assertTrue(chunks.filterIsInstance<StreamChunk.ToolCall>().isEmpty())
        assertEquals(listOf("просто текст"), chunks.filterIsInstance<StreamChunk.Text>().map { it.value })
    }

    // ── The request side of the same call ─────────────────────────────

    @Test
    fun `tools travel with the request, and an empty list is left off entirely`() = runTest {
        apiReturning(sse("""{"type":"message_stop"}""")).collect(tools = listOf(someTool))
        assertTrue(lastRequestBody.contains(""""tools""""))
        assertTrue(lastRequestBody.contains("report_step_done"))

        apiReturning(sse("""{"type":"message_stop"}""")).collect()
        assertTrue("an empty array is not the same as no tools", !lastRequestBody.contains(""""tools""""))
    }
}
