package com.berg.airapp.day14.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "inv_tasks")
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val state: String,
    val step: Int = 0,
    val total: Int = 0,
    val planJson: String = "[]",
    val doneJson: String = "[]",
    val current: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "inv_messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val role: String,
    val content: String,
    val phase: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "inv_profile_facts", primaryKeys = ["taskId", "key"])
data class ProfileFactEntity(
    val taskId: String,
    val key: String,
    val value: String
)

@Entity(tableName = "inv_working_facts", primaryKeys = ["taskId", "key"])
data class WorkingFactEntity(
    val taskId: String,
    val key: String,
    val value: String
)

/**
 * Day 14: Invariant — a constraint the agent must never violate.
 *
 * [key]         — unique identifier (e.g. "no_rxjava", "stack")
 * [description] — human-readable rule (e.g. "Не использовать RxJava")
 * [forbidden]   — comma-separated keywords that MUST NOT appear in LLM response
 * [required]    — comma-separated keywords where at least ONE MUST appear
 * [addedInPhase]— which phase this invariant was declared in
 *
 * Code-level check: forbidden/required are checked deterministically in Kotlin,
 * independent of the LLM — this is the "закон", not a "просьба".
 */
@Entity(tableName = "inv_invariants", primaryKeys = ["taskId", "key"])
data class InvariantEntity(
    val taskId: String,
    val key: String,
    val description: String,
    val forbidden: String = "",     // "RxJava,ReactiveX"
    val required: String = "",      // "Kotlin,Compose"
    val addedInPhase: String = ""
)
