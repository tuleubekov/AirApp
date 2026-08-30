package com.berg.airapp.day15.agent

import com.berg.airapp.day15.api.LlmClient
import com.berg.airapp.day15.api.LlmResponse
import com.berg.airapp.day15.api.StreamChunk
import com.berg.airapp.day15.api.dto.MessageDto
import com.berg.airapp.day15.api.dto.ToolDto
import com.berg.airapp.day15.data.TaskRepository
import com.berg.airapp.day15.data.TaskSnapshot
import com.berg.airapp.day15.domain.ChatMessage
import com.berg.airapp.day15.domain.ParsedInvariant
import com.berg.airapp.day15.domain.TaskData
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject

/**
 * One scripted answer: the prose, and the control signals that arrive beside it.
 *
 * Two separate fields rather than tags embedded in the text — which is the point of stage 8-B.
 * These tests no longer exercise a parser on their way to exercising the orchestration.
 */
class Reply(
    val text: String,
    vararg calls: Pair<String, String>,
    /** When set, the stream throws with this message after delivering the text and the calls. */
    val failsWith: String? = null
) {
    val calls: List<Pair<String, String>> = calls.toList()
}

fun reply(text: String, vararg calls: Pair<String, String>) = Reply(text, *calls)

/** A stream that breaks after the model had already signalled — the log's hardest case. */
fun replyThenFails(text: String, vararg calls: Pair<String, String>) =
    Reply(text, *calls, failsWith = "соединение оборвалось")

/**
 * A model that answers from a script.
 *
 * Every answer is delivered in two chunks with a delay between them, so that a second turn
 * starting while a first is still streaming would be observable — which is exactly what
 * [maxConcurrentStreams] records.
 *
 * The fake also enforces the rule the real API enforces: **a call the turn was not offered never
 * happens.** A scripted call for a tool absent from `tools` is dropped into [blockedCalls] instead
 * of being emitted, so a test can script a planner reaching for EXECUTION and watch the protocol —
 * not a guard in [com.berg.airapp.day15.domain.TaskMachine] — be what stops it.
 */
class FakeLlmClient(private vararg val replies: Reply) : LlmClient {

    /**
     * Usage the fake reports, distinct per call kind.
     *
     * Distinct on purpose: the bug stage 0 fixes was that two of these three paths reported
     * nothing, and identical numbers would let a total that counted the wrong calls still pass.
     */
    companion object {
        const val STREAM_IN = 10
        const val STREAM_OUT = 20
        const val STRUCTURED_IN = 5
        const val STRUCTURED_OUT = 2
    }

    /** Every (system, messages) pair the agent sent, in order. */
    val calls = mutableListOf<Pair<String, List<MessageDto>>>()

    /** The tool names offered on each streaming call, in order — the phase's control surface. */
    val offeredTools = mutableListOf<List<String>>()

    /** Scripted calls the turn was not allowed to make. The API would never deliver these. */
    val blockedCalls = mutableListOf<String>()

    /** The highest number of streams that were open at the same moment. */
    var maxConcurrentStreams = 0
        private set

    private var open = 0
    private var next = 0

    /** The Arbiter's answer, as the schema-constrained JSON it now comes back as. */
    var verdict: String = """{"approved": true, "reason": ""}"""

    /** Every schema-constrained call, so a test can assert what the Arbiter was shown. */
    val structuredCalls = mutableListOf<String>()

    /** Temperature of the last schema-constrained call. */
    var structuredTemperature: Double? = null
        private set

    override fun stream(
        systemPrompt: String,
        messages: List<MessageDto>,
        maxTokens: Int,
        tools: List<ToolDto>
    ): Flow<StreamChunk> {
        calls += systemPrompt to messages
        val offered = tools.map { it.name }
        offeredTools += offered
        val reply = replies.getOrElse(next++) { Reply("") }
        return flow {
            open++
            maxConcurrentStreams = maxOf(maxConcurrentStreams, open)
            try {
                val half = reply.text.length / 2
                emit(StreamChunk.Text(reply.text.take(half)))
                delay(10)                       // a window in which a second stream could start
                emit(StreamChunk.Text(reply.text.drop(half)))
                reply.calls.forEach { (name, input) ->
                    if (name in offered) emit(StreamChunk.ToolCall(name, input))
                    else blockedCalls += name
                }
                reply.failsWith?.let { throw java.io.IOException(it) }
                emit(StreamChunk.Usage(inputTokens = STREAM_IN, outputTokens = STREAM_OUT))
            } finally {
                open--
            }
        }
    }

    override suspend fun structured(
        systemPrompt: String,
        userMessage: String,
        schema: JsonObject,
        maxTokens: Int,
        temperature: Double?
    ): LlmResponse {
        structuredCalls += systemPrompt
        structuredTemperature = temperature
        return LlmResponse(verdict, STRUCTURED_IN, STRUCTURED_OUT)
    }
}

/** Remembers what was written, so assertions can be about persistence rather than about Room. */
class FakeTaskRepository : TaskRepository {
    var snapshot: TaskSnapshot? = null
    val saved = mutableListOf<TaskData>()
    val appended = mutableListOf<ChatMessage>()
    val invariantKeys = mutableSetOf<String>()
    var profileFacts: Map<String, String> = emptyMap(); private set
    var workingFacts: Map<String, String> = emptyMap(); private set
    var cleared: String? = null

    override suspend fun loadLatest() = snapshot
    override suspend fun createTask(task: TaskData) { saved += task }
    override suspend fun saveTask(task: TaskData) { saved += task }
    override suspend fun appendMessage(taskId: String, message: ChatMessage) { appended += message }
    override suspend fun addInvariantIfAbsent(taskId: String, parsed: ParsedInvariant, phase: String) =
        invariantKeys.add(parsed.key)
    override suspend fun deleteInvariant(taskId: String, key: String) { invariantKeys -= key }
    /**
     * Overwritten, not merged: [TaskRepository.saveFacts] takes the complete set, so a fake that
     * accumulated would hide the eviction it exists to verify.
     */
    override suspend fun saveFacts(taskId: String, profile: Map<String, String>, working: Map<String, String>) {
        profileFacts = profile
        workingFacts = working
    }
    override suspend fun clear(taskId: String) { cleared = taskId }
}
