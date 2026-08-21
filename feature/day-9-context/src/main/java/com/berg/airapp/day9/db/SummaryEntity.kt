package com.berg.airapp.day9.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "context_summary")
data class SummaryEntity(
    @PrimaryKey val id: Int = 1,  // всегда одна строка
    val text: String,
    val updatedAt: Long
)
