package com.berg.airapp.day8.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TokensRequest(
    val model: String,
    @SerialName("max_tokens") val maxTokens: Int,
    val system: String,
    val messages: List<TokensMessageDto>,
    val stream: Boolean
)

@Serializable
data class TokensMessageDto(
    val role: String,
    val content: String
)

// Входящие SSE-события

@Serializable
data class StreamEvent(
    val type: String,
    // message_start
    val message: MessageStartData? = null,
    // content_block_delta
    val delta: StreamDelta? = null,
    // message_delta
    val usage: UsageData? = null
)

@Serializable
data class MessageStartData(
    val usage: UsageData? = null
)

@Serializable
data class UsageData(
    @SerialName("input_tokens") val inputTokens: Int = 0,
    @SerialName("output_tokens") val outputTokens: Int = 0
)

@Serializable
data class StreamDelta(
    val type: String = "",
    val text: String? = null
)
