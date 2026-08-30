package com.berg.airapp.day15.api

import com.berg.airapp.day15.api.dto.MessageDto
import com.berg.airapp.day15.api.dto.ToolDto
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject

/**
 * A non-streaming answer, and what it cost.
 *
 * The usage travels with the text because it used to travel nowhere: the collector behind
 * [LlmClient.complete] and [LlmClient.structured] kept only [StreamChunk.Text] and dropped
 * [StreamChunk.Usage] on the floor. Every call that does not stream — the Arbiter, and the two
 * memory extractions per user turn — therefore reported zero tokens to the call log, and the
 * screen's token badge, which sums the chat bubbles, could not see them at all. Roughly half of
 * what a session actually spent was invisible to the app that spent it.
 */
data class LlmResponse(
    val text: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0
)

/**
 * The model, as the agent sees it.
 *
 * An interface only so the agent loop can be exercised without a network: [TransitionApi] is a
 * final class, which is why `AgentOrchestrator` — the piece that owns the hardest invariant in the
 * module ("one turn at a time") — had no tests at all. The seam costs nothing at runtime and the
 * implementation is unchanged.
 */
interface LlmClient {
    /**
     * A conversational turn.
     *
     * [tools] is the phase's control surface. Prose comes back as [StreamChunk.Text] and each
     * completed tool call as a [StreamChunk.ToolCall] — two channels in one response, which is
     * the whole point: the typing effect keeps streaming while control stops being text that has
     * to be recognised inside it.
     */
    fun stream(
        systemPrompt: String,
        messages: List<MessageDto>,
        maxTokens: Int = 1024,
        tools: List<ToolDto> = emptyList()
    ): Flow<StreamChunk>

    suspend fun complete(
        systemPrompt: String,
        userMessage: String,
        maxTokens: Int = 512
    ): LlmResponse

    /**
     * A single call whose answer is constrained to [schema], returned as raw JSON.
     *
     * For answers that are a decision rather than prose: the model cannot reply in a shape the
     * caller has to guess at, so "unparseable" stops being confusable with "negative".
     */
    suspend fun structured(
        systemPrompt: String,
        userMessage: String,
        schema: JsonObject,
        maxTokens: Int = 512,
        temperature: Double? = null
    ): LlmResponse
}
