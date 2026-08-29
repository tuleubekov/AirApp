package com.berg.airapp.day15.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Day 15: [hasPlan] is now persisted — Pause & Resume is complete.
 *
 * In Day 14, hasPlan lived only in memory (TaskData). After an app restart
 * the field was reconstructed heuristically (plan.isNotEmpty && state==PLANNING),
 * which worked in practice but wasn't explicit.
 *
 * Day 15 stores it directly so the restore path is unambiguous:
 * load the entity, read hasPlan — no inference needed.
 */
@Entity(tableName = "tr_tasks")
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val state: String,
    val step: Int = 0,
    val total: Int = 0,
    val planJson: String = "[]",
    val doneJson: String = "[]",
    val current: String = "",
    val hasPlan: Boolean = false,
    /** Validation critique carried into a rework pass — empty in a normal forward run. */
    val reworkNote: String = "",
    /** Spent VALIDATION → EXECUTION rounds; bounds the rework loop across restarts too. */
    val reworkCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "tr_messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val role: String,
    val content: String,
    val phase: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    /** Serialised [MessageType] name — default "CHAT" for rows created before this column. */
    val type: String = "CHAT",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "tr_profile_facts", primaryKeys = ["taskId", "key"])
data class ProfileFactEntity(
    val taskId: String,
    val key: String,
    val value: String
)

@Entity(tableName = "tr_working_facts", primaryKeys = ["taskId", "key"])
data class WorkingFactEntity(
    val taskId: String,
    val key: String,
    val value: String
)

@Entity(tableName = "tr_invariants", primaryKeys = ["taskId", "key"])
data class InvariantEntity(
    val taskId: String,
    val key: String,
    val description: String,
    val forbidden: String = "",
    val required: String = "",
    val addedInPhase: String = ""
)
