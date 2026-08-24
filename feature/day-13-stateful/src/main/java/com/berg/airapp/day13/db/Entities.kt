package com.berg.airapp.day13.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sf_tasks")
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val state: String,           // TaskState.name
    val step: Int = 0,
    val total: Int = 0,
    val planJson: String = "[]", // JSON array ["step1","step2"]
    val doneJson: String = "[]",
    val current: String = "",
    val summaryText: String = "",
    val summaryCoveredUpTo: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "sf_messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val role: String,
    val content: String,
    val phase: String = "",   // TaskState.name — which agent produced/received this
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "sf_profile_facts", primaryKeys = ["taskId", "key"])
data class ProfileFactEntity(
    val taskId: String,
    val key: String,
    val value: String
)

@Entity(tableName = "sf_working_facts", primaryKeys = ["taskId", "key"])
data class WorkingFactEntity(
    val taskId: String,
    val key: String,
    val value: String
)
