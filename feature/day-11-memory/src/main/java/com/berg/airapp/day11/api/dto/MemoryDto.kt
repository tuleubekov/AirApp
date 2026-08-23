package com.berg.airapp.day11.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MemoryRequest(
    val model: String,
    @SerialName("max_tokens") val maxTokens: Int,
    val system: String,
    val messages: List<MessageDto>,
    val stream: Boolean = false
)

@Serializable
data class MessageDto(
    val role: String,
    val content: String
)

@Serializable
data class StreamEvent(
    val type: String,
    val delta: DeltaDto? = null,
    val message: MessageStartDto? = null,
    val usage: UsageDto? = null
)

@Serializable
data class DeltaDto(
    val type: String = "",
    val text: String? = null
)

@Serializable
data class MessageStartDto(
    val usage: UsageDto? = null
)

@Serializable
data class UsageDto(
    @SerialName("input_tokens") val inputTokens: Int = 0,
    @SerialName("output_tokens") val outputTokens: Int = 0
)
