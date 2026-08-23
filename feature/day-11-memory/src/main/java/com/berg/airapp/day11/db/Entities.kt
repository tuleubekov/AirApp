package com.berg.airapp.day11.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Long-term: профиль пользователя — стиль, предпочтения, экспертиза */
@Entity(tableName = "profile_facts")
data class ProfileFactEntity(
    @PrimaryKey val key: String,
    val value: String,
    val updatedAt: Long = System.currentTimeMillis()
)

/** Working memory: контекст текущей задачи — что делаем, стек, решения */
@Entity(tableName = "working_facts")
data class WorkingFactEntity(
    @PrimaryKey val key: String,
    val value: String,
    val updatedAt: Long = System.currentTimeMillis()
)
