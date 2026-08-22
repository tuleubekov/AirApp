package com.berg.airapp.day10.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StrategyRequest(
    val model: String,
    @SerialName("max_tokens") val maxTokens: Int,
    val system: String,
    val messages: List<MessageDto>,
    val stream: Boolean
)

@Serializable
data class MessageDto(
    val role: String,
    val content: String
)

@Serializable
data class StreamEvent(
    val type: String,
    val message: MessageStartData? = null,
    val delta: StreamDelta? = null,
    val usage: UsageData? = null
)

@Serializable
data class MessageStartData(val usage: UsageData? = null)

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
