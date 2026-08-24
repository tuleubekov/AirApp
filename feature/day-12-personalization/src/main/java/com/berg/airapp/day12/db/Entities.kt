package com.berg.airapp.day12.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val summaryText: String = "",
    val summaryCoveredUpTo: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val role: String,
    val content: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "profile_facts", primaryKeys = ["sessionId", "key"])
data class ProfileFactEntity(
    val sessionId: String,
    val key: String,
    val value: String
)

@Entity(tableName = "working_facts", primaryKeys = ["sessionId", "key"])
data class WorkingFactEntity(
    val sessionId: String,
    val key: String,
    val value: String
)
