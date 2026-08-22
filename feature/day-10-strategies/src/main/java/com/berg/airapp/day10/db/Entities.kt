package com.berg.airapp.day10.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Сообщения для Sliding Window и Sticky Facts */
@Entity(tableName = "strategy_messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val strategyKey: String,  // "sliding" | "facts"
    val role: String,
    val content: String,
    val timestamp: Long
)

/** Факты для Sticky Facts стратегии */
@Entity(tableName = "strategy_facts")
data class FactsEntity(
    @PrimaryKey val id: Int = 1,
    val factsJson: String,  // JSON-массив [{key, value}]
    val updatedAt: Long
)

/** Ветки для Branching стратегии */
@Entity(tableName = "strategy_branches")
data class BranchEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long
)

/** Сообщения веток (Branching) */
@Entity(tableName = "branch_messages")
data class BranchMessageEntity(
    @PrimaryKey val id: String,
    val branchId: String,
    val role: String,
    val content: String,
    val timestamp: Long
)
