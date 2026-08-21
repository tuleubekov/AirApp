package com.berg.airapp.day9.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "context_messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val role: String,
    val content: String,
    val timestamp: Long
)
