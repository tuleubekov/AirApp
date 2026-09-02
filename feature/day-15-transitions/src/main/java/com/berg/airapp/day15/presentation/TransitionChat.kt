package com.berg.airapp.day15.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.berg.airapp.day15.domain.ChatMessage
import com.berg.airapp.day15.domain.MessageType
import com.berg.airapp.day15.domain.TaskState

/** The conversation itself: phase dividers, message bubbles, and the composer. */

// ── Phase divider ─────────────────────────────────────────────────────

@Composable
internal fun PhaseDivider(phase: String) {
    val label = when (phase) {
        TaskState.PLANNING.name   -> "📋 Планирование"
        TaskState.EXECUTION.name  -> "⚙️ Выполнение"
        TaskState.VALIDATION.name -> "🔍 Валидация"
        TaskState.DONE.name       -> "✅ Готово"
        else -> return
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
        Text(text = label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline, fontWeight = FontWeight.SemiBold)
        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

// ── Message bubble ────────────────────────────────────────────────────

@Composable
internal fun MessageBubble(msg: ChatMessage, isStreaming: Boolean = false) {
    // An app-authored notice, not a turn in the conversation: left tertiaryContainer bubble.
    // The rejection used to be told from the approval by the emoji its text starts with, which
    // made a copy edit silently change how the message renders.
    val isNotice = msg.type == MessageType.INVARIANT_VIOLATION ||
                   msg.type == MessageType.INVARIANT_FINAL ||
                   msg.type == MessageType.ARBITER_REJECTED ||
                   msg.type == MessageType.ARBITER_VERDICT      // legacy rows
    if (isNotice) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomEnd = 14.dp, bottomStart = 14.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer
            ) {
                Text(
                    text     = msg.content,
                    style    = MaterialTheme.typography.bodyMedium,
                    color    = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
        return
    }
    // ARBITER_APPROVED falls through and renders as an assistant bubble.

    val isUser = msg.role == "user" && msg.type == MessageType.CHAT
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
        Box(
            modifier = Modifier
                .background(
                    color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(
                        topStart = 16.dp, topEnd = 16.dp,
                        bottomStart = if (isUser) 16.dp else 4.dp,
                        bottomEnd   = if (isUser) 4.dp else 16.dp
                    )
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text  = msg.content + if (isStreaming) "▍" else "",
                color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (!isUser && (msg.inputTokens > 0 || msg.outputTokens > 0)) {
            Text(
                text  = "📥 ${msg.inputTokens}  📤 ${msg.outputTokens}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

// ── Input bar ─────────────────────────────────────────────────────────

@Composable
internal fun InputBar(
    text: String, onTextChange: (String) -> Unit,
    onSend: () -> Unit, onStop: () -> Unit,
    enabled: Boolean, isGenerating: Boolean,
    placeholder: String = "Введите сообщение..."
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = text, onValueChange = onTextChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text(placeholder) },
            shape = RoundedCornerShape(24.dp), maxLines = 4
        )
        if (isGenerating) {
            IconButton(onClick = onStop) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = "Остановить",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        } else {
            IconButton(onClick = onSend, enabled = enabled && text.isNotBlank()) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Отправить")
            }
        }
    }
}

