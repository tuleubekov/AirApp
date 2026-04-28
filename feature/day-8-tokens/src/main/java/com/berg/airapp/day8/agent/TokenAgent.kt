package com.berg.airapp.day8.agent

import com.berg.airapp.day8.api.StreamChunk
import com.berg.airapp.day8.api.TokensApi
import com.berg.airapp.day8.api.dto.TokensMessageDto
import kotlinx.coroutines.flow.Flow

data class AgentMessage(
    val role: String,
    val content: String
)

class TokenAgent(private val api: TokensApi) {

    private val systemPrompt = """
        Ты — Aria, умный и дружелюбный ассистент.
        Отвечай чётко и по делу. Используй простой язык.
        Если не знаешь ответа — честно скажи об этом.
    """.trimIndent()

    private val model = "claude-haiku-4-5"
    private val maxTokens = 1024

    fun run(messages: List<AgentMessage>): Flow<StreamChunk> = api.stream(
        systemPrompt = systemPrompt,
        messages = messages.map { TokensMessageDto(role = it.role, content = it.content) },
        model = model,
        maxTokens = maxTokens
    )
}
