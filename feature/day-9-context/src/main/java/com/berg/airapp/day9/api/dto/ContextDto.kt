package com.berg.airapp.day9.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ContextRequest(
    val model: String,
    @SerialName("max_tokens") val maxTokens: Int,
    val system: String,
    val messages: List<ContextMessageDto>,
    val stream: Boolean
)

@Serializable
data class ContextMessageDto(
    val role: String,
    val content: String
)

// SSE events

@Serializable
data class StreamEvent(
    val type: String,
    val message: MessageStartData? = null,
    val delta: StreamDelta? = null,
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
