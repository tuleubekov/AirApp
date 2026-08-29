package com.berg.airapp.day15.agent

import com.berg.airapp.day15.api.LlmClient
import com.berg.airapp.day15.api.StreamChunk
import com.berg.airapp.day15.api.dto.MessageDto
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
 * A model that answers from a script.
 *
 * Every answer is delivered in two chunks with a delay between them, so that a second turn
 * starting while a first is still streaming would be observable — which is exactly what
 * [maxConcurrentStreams] records.
 */
class FakeLlmClient(private vararg val replies: String) : LlmClient {

    /** Every (system, messages) pair the agent sent, in order. */
    val calls = mutableListOf<Pair<String, List<MessageDto>>>()

    /** The highest number of streams that were open at the same moment. */
    var maxConcurrentStreams = 0
        private set

    private var open = 0
    private var next = 0

    /** Answers handed to `complete()` — the memory extractor's two calls per user turn. */
    var completion: String = "{}"

    /** The Arbiter's answer, as the schema-constrained JSON it now comes back as. */
    var verdict: String = """{"approved": true, "reason": ""}"""

    /** Every schema-constrained call, so a test can assert what the Arbiter was shown. */
    val structuredCalls = mutableListOf<String>()

    /** Temperature of the last schema-constrained call. */
    var structuredTemperature: Double? = null
        private set

    override fun stream(systemPrompt: String, messages: List<MessageDto>, maxTokens: Int): Flow<StreamChunk> {
        calls += systemPrompt to messages
        val reply = replies.getOrElse(next++) { "" }
        return flow {
            open++
            maxConcurrentStreams = maxOf(maxConcurrentStreams, open)
            try {
                val half = reply.length / 2
                emit(StreamChunk.Text(reply.take(half)))
                delay(10)                       // a window in which a second stream could start
                emit(StreamChunk.Text(reply.drop(half)))
                emit(StreamChunk.Usage(inputTokens = 10, outputTokens = 20))
            } finally {
                open--
            }
        }
    }

    override suspend fun complete(systemPrompt: String, userMessage: String, maxTokens: Int) = completion

    override suspend fun structured(
        systemPrompt: String,
        userMessage: String,
        schema: JsonObject,
        maxTokens: Int,
        temperature: Double?
    ): String {
        structuredCalls += systemPrompt
        structuredTemperature = temperature
        return verdict
    }
}

/** Remembers what was written, so assertions can be about persistence rather than about Room. */
class FakeTaskRepository : TaskRepository {
    var snapshot: TaskSnapshot? = null
    val saved = mutableListOf<TaskData>()
    val appended = mutableListOf<ChatMessage>()
    val invariantKeys = mutableSetOf<String>()
    var cleared: String? = null

    override suspend fun loadLatest() = snapshot
    override suspend fun createTask(task: TaskData) { saved += task }
    override suspend fun saveTask(task: TaskData) { saved += task }
    override suspend fun appendMessage(taskId: String, message: ChatMessage) { appended += message }
    override suspend fun addInvariantIfAbsent(taskId: String, parsed: ParsedInvariant, phase: String) =
        invariantKeys.add(parsed.key)
    override suspend fun deleteInvariant(taskId: String, key: String) { invariantKeys -= key }
    override suspend fun saveFacts(taskId: String, profile: Map<String, String>, working: Map<String, String>) = Unit
    override suspend fun clear(taskId: String) { cleared = taskId }
}
