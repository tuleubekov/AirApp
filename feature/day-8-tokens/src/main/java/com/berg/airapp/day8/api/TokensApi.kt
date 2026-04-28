package com.berg.airapp.day8.api

import com.berg.airapp.day8.api.dto.StreamEvent
import com.berg.airapp.day8.api.dto.TokensMessageDto
import com.berg.airapp.day8.api.dto.TokensRequest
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
import kotlinx.serialization.json.Json

sealed class StreamChunk {
    data class Text(val value: String) : StreamChunk()
    data class Usage(val inputTokens: Int, val outputTokens: Int) : StreamChunk()
}

class TokensApi(
    private val client: HttpClient,
    private val json: Json,
    private val apiKey: String
) {
    companion object {
        private const val BASE_URL = "https://api.anthropic.com/v1/messages"
        private const val ANTHROPIC_VERSION = "2023-06-01"
    }

    fun stream(
        systemPrompt: String,
        messages: List<TokensMessageDto>,
        model: String,
        maxTokens: Int
    ): Flow<StreamChunk> = channelFlow {
        client.preparePost(BASE_URL) {
            contentType(ContentType.Application.Json)
            header("x-api-key", apiKey)
            header("anthropic-version", ANTHROPIC_VERSION)
            setBody(
                TokensRequest(
                    model = model,
                    maxTokens = maxTokens,
                    system = systemPrompt,
                    messages = messages,
                    stream = true
                )
            )
        }.execute { response ->
            if (response.status.value !in 200..299) {
                val errorBody = response.body<String>()
                throw Exception("API error ${response.status.value}: $errorBody")
            }

            var inputTokens = 0
            val channel = response.body<ByteReadChannel>()

            while (!channel.isClosedForRead) {
                val line = channel.readUTF8Line() ?: break
                if (!line.startsWith("data: ")) continue
                val data = line.removePrefix("data: ")
                if (data == "[DONE]") break

                val event = runCatching {
                    json.decodeFromString<StreamEvent>(data)
                }.getOrNull() ?: continue

                when (event.type) {
                    "message_start" -> {
                        inputTokens = event.message?.usage?.inputTokens ?: 0
                    }
                    "content_block_delta" -> {
                        val text = event.delta
                            ?.takeIf { it.type == "text_delta" }
                            ?.text
                        if (text != null) send(StreamChunk.Text(text))
                    }
                    "message_delta" -> {
                        val outputTokens = event.usage?.outputTokens ?: 0
                        send(StreamChunk.Usage(inputTokens, outputTokens))
                    }
                }
            }
        }
    }
}
