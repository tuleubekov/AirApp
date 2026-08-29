package com.berg.airapp.day15.data

import com.berg.airapp.day15.db.InvariantEntity
import com.berg.airapp.day15.db.MessageEntity
import com.berg.airapp.day15.db.TaskEntity
import com.berg.airapp.day15.domain.ChatMessage
import com.berg.airapp.day15.domain.Invariant
import com.berg.airapp.day15.domain.MessageType
import com.berg.airapp.day15.domain.TaskData
import com.berg.airapp.day15.domain.TaskState
import com.berg.airapp.day15.domain.toKeywordList
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Entity ↔ domain conversion, lifted out of the ViewModel where it lived as private extensions.
 *
 * Decoding stays defensive: a bad row degrades one field instead of taking the whole restore path
 * down with it. That includes `state`, which used to be the one unguarded `valueOf` on the path.
 */

private val json = Json

fun encodeList(list: List<String>): String = json.encodeToString(list)

fun decodeList(raw: String): List<String> =
    runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())

fun TaskData.toEntity() = TaskEntity(
    id          = id,
    title       = title,
    state       = state.name,
    step        = step,
    total       = total,
    planJson    = encodeList(plan),
    doneJson    = encodeList(done),
    current     = current,
    hasPlan     = hasPlan,
    reworkNote  = reworkNote,
    reworkCount = reworkCount
)

fun TaskEntity.toTaskData() = TaskData(
    id          = id,
    title       = title,
    state       = runCatching { TaskState.valueOf(state) }.getOrDefault(TaskState.PLANNING),
    step        = step,
    total       = total,
    plan        = decodeList(planJson),
    done        = decodeList(doneJson),
    current     = current,
    hasPlan     = hasPlan,
    reworkNote  = reworkNote,
    reworkCount = reworkCount
)

fun ChatMessage.toEntity(taskId: String) = MessageEntity(
    id           = id,
    taskId       = taskId,
    role         = role,
    content      = content,
    phase        = phase,
    inputTokens  = inputTokens,
    outputTokens = outputTokens,
    type         = type.name
)

fun MessageEntity.toChatMessage() = ChatMessage(
    id           = id,
    role         = role,
    content      = content,
    phase        = phase,
    inputTokens  = inputTokens,
    outputTokens = outputTokens,
    type         = runCatching { MessageType.valueOf(type) }.getOrDefault(MessageType.CHAT)
)

fun InvariantEntity.toInvariant() = Invariant(
    key         = key,
    description = description,
    forbidden   = forbidden.toKeywordList(),
    required    = required.toKeywordList()
)
