package com.berg.airapp.day15.api

import com.berg.airapp.day15.api.dto.MessageDto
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

sealed class StreamChunk {
    data class Text(val value: String) : StreamChunk()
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
        maxTokens: Int
    ): Flow<StreamChunk> = channelFlow {
        client.preparePost(BASE_URL) {
            contentType(ContentType.Application.Json)
            header("x-api-key", apiKey)
            header("anthropic-version", ANTHROPIC_VERSION)
            setBody(TransitionRequest(MODEL, maxTokens, systemPrompt, messages, stream = true))
        }.execute { response ->
            if (response.status.value !in 200..299)
                throw Exception("API error ${response.status.value}: ${response.body<String>()}")
            var inputTokens = 0
            val channel = response.body<ByteReadChannel>()
            while (!channel.isClosedForRead) {
                val line = channel.readUTF8Line() ?: break
                if (!line.startsWith("data: ")) continue
                val data = line.removePrefix("data: ")
                if (data == "[DONE]") break
                val event = runCatching { json.decodeFromString<StreamEvent>(data) }.getOrNull() ?: continue
                when (event.type) {
                    "message_start"       -> inputTokens = event.message?.usage?.inputTokens ?: 0
                    "content_block_delta" -> {
                        val text = event.delta?.takeIf { it.type == "text_delta" }?.text
                        if (text != null) send(StreamChunk.Text(text))
                    }
                    "message_delta"       -> send(StreamChunk.Usage(inputTokens, event.usage?.outputTokens ?: 0))
                }
            }
        }
    }

    override suspend fun complete(systemPrompt: String, userMessage: String, maxTokens: Int): String {
        val result = StringBuilder()
        stream(systemPrompt, listOf(MessageDto("user", userMessage)), maxTokens)
            .onEach { if (it is StreamChunk.Text) result.append(it.value) }
            .collect()
        return result.toString()
    }
}
