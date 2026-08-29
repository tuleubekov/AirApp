package com.berg.airapp.day15.api

import com.berg.airapp.day15.api.dto.MessageDto
import kotlinx.coroutines.flow.Flow

/**
 * The model, as the agent sees it.
 *
 * An interface only so the agent loop can be exercised without a network: [TransitionApi] is a
 * final class, which is why `AgentOrchestrator` — the piece that owns the hardest invariant in the
 * module ("one turn at a time") — had no tests at all. The seam costs nothing at runtime and the
 * implementation is unchanged.
 */
interface LlmClient {
    fun stream(
        systemPrompt: String,
        messages: List<MessageDto>,
        maxTokens: Int = 1024
    ): Flow<StreamChunk>

    suspend fun complete(
        systemPrompt: String,
        userMessage: String,
        maxTokens: Int = 512
    ): String
}
