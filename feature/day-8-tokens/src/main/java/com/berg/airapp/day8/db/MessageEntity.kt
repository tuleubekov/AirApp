package com.berg.airapp.day8.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val role: String,
    val content: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val timestamp: Long
)
