package com.berg.airapp.day12.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.berg.airapp.core.presentation.ErrorSnackbarEffect
import com.berg.airapp.core.presentation.ErrorSnackbarHost
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonaScreen(
    onBack: () -> Unit,
    onEditProfile: () -> Unit,
    viewModel: PersonaViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val session = state.activeSession
    var showClearDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val msgCount = session?.messages?.size ?: 0
    val hasStreaming = session?.streamingText?.isNotEmpty() == true
    LaunchedEffect(msgCount, hasStreaming) {
        val count = msgCount + if (hasStreaming) 1 else 0
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    ErrorSnackbarEffect(state.error, snackbarHostState, viewModel::dismissError)

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Очистить сессию?") },
            text = {
                Column {
                    Text("Выберите что удалить:")
                    Spacer(Modifier.height(4.dp))
                    Text("• История — удаляет переписку и рабочий контекст. Профиль остаётся.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text("• Всё — удаляет и профиль тоже. Агент забудет кто ты.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { viewModel.clearSession(); showClearDialog = false }) {
                        Text("Историю")
                    }
                    TextButton(onClick = { viewModel.resetAll(); showClearDialog = false }) {
                        Text("Всё", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Отмена") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Персонализация") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    IconButton(onClick = { showClearDialog = true }, enabled = (session?.messages?.isNotEmpty() == true)) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Очистить сессию")
                    }
                    IconButton(onClick = onEditProfile) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Редактировать профиль")
                    }
                }
            )
        },
        snackbarHost = { ErrorSnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            // ── Вкладки сессий ─────────────────────────────────────────
            SessionTabBar(
                sessions = state.sessions,
                activeId = state.activeSessionId,
                onSelect = viewModel::selectSession,
                onDelete = viewModel::deleteSession,
                onAdd = viewModel::createNewSession,
                isLoading = state.isLoading
            )
            HorizontalDivider()

            if (session == null) return@Column

            // ── Обновление памяти ──────────────────────────────────────
            if (state.isExtracting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    "🧠 Обновляю память...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            // ── Профиль (долгосрочная) ─────────────────────────────────
            MemoryCard(
                emoji = "👤",
                title = "Профиль",
                emptyHint = "Заполнится в процессе разговора",
                items = session.profileFields,
                expanded = state.profileExpanded,
                onToggle = viewModel::toggleProfile,
                onClear = null,
                clearLabel = "",
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                onContainerColor = MaterialTheme.colorScheme.onTertiaryContainer
            )

            // ── Рабочая память ─────────────────────────────────────────
            MemoryCard(
                emoji = "📋",
                title = "Рабочий контекст",
                emptyHint = "Появится когда начнём работать над задачей",
                items = session.workingFacts,
                expanded = state.workingExpanded,
                onToggle = viewModel::toggleWorking,
                onClear = viewModel::clearWorking,
                clearLabel = "очистить",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                onContainerColor = MaterialTheme.colorScheme.onSecondaryContainer
            )

            // ── Сообщения ──────────────────────────────────────────────
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(session.messages, key = { it.id }) { msg ->
                    MessageBubble(msg = msg)
                }
                if (session.streamingText.isNotEmpty()) {
                    item {
                        MessageBubble(
                            msg = ChatMessage("streaming", "assistant", session.streamingText),
                            isStreaming = true
                        )
                    }
                }
                if (state.isLoading && session.streamingText.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }

            // ── Поле ввода ─────────────────────────────────────────────
            InputBar(
                text = state.inputText,
                onTextChange = viewModel::onInputChanged,
                onSend = viewModel::sendMessage,
                enabled = !state.isLoading
            )
        }
    }
}

// ── Session tabs ──────────────────────────────────────────────────────

@Composable
private fun SessionTabBar(
    sessions: List<PersonaSession>,
    activeId: String,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onAdd: () -> Unit,
    isLoading: Boolean
) {
    val canDelete = sessions.size > 1
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        sessions.forEach { session ->
            FilterChip(
                selected = session.id == activeId,
                onClick = { onSelect(session.id) },
                label = { Text(session.name, style = MaterialTheme.typography.labelMedium) },
                trailingIcon = if (canDelete) ({
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = "Удалить сессию",
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onDelete(session.id) }
                    )
                }) else null,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
        IconButton(onClick = onAdd, enabled = !isLoading) {
            Icon(
                Icons.Outlined.Add,
                contentDescription = "Новая сессия",
                tint = if (isLoading) MaterialTheme.colorScheme.outline
                else MaterialTheme.colorScheme.primary
            )
        }
    }
}

// ── Memory card ───────────────────────────────────────────────────────

@Composable
private fun MemoryCard(
    emoji: String,
    title: String,
    emptyHint: String,
    items: Map<String, String>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onClear: (() -> Unit)?,
    clearLabel: String,
    containerColor: androidx.compose.ui.graphics.Color,
    onContainerColor: androidx.compose.ui.graphics.Color
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clickable(onClick = onToggle),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "$emoji $title (${items.size})",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = onContainerColor
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onClear != null && items.isNotEmpty()) {
                        Text(
                            clearLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = onContainerColor.copy(alpha = 0.6f),
                            modifier = Modifier.clickable(onClick = onClear).padding(end = 8.dp)
                        )
                    }
                    Text(
                        if (expanded) "▲" else "▼",
                        style = MaterialTheme.typography.labelSmall,
                        color = onContainerColor.copy(alpha = 0.7f)
                    )
                }
            }
            AnimatedVisibility(visible = expanded) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    if (items.isEmpty()) {
                        Text(
                            emptyHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = onContainerColor.copy(alpha = 0.6f)
                        )
                    } else {
                        items.forEach { (key, value) ->
                            Text(
                                "• $key: $value",
                                style = MaterialTheme.typography.bodySmall,
                                color = onContainerColor,
                                modifier = Modifier.padding(vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── Message bubble ────────────────────────────────────────────────────

@Composable
private fun MessageBubble(msg: ChatMessage, isStreaming: Boolean = false) {
    val isUser = msg.role == "user"
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Box(
            modifier = Modifier
                .background(
                    color = if (isUser) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(
                        topStart = 16.dp, topEnd = 16.dp,
                        bottomStart = if (isUser) 16.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 16.dp
                    )
                )
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(
                text = msg.content + if (isStreaming) "▍" else "",
                color = if (isUser) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (!isUser && (msg.inputTokens > 0 || msg.outputTokens > 0)) {
            Text(
                text = "📥 ${msg.inputTokens}  📤 ${msg.outputTokens}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

// ── Input bar ─────────────────────────────────────────────────────────

@Composable
private fun InputBar(
    text: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    enabled: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text("Введите сообщение...") },
            shape = RoundedCornerShape(24.dp),
            maxLines = 4
        )
        IconButton(onClick = onSend, enabled = enabled && text.isNotBlank()) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Отправить")
        }
    }
}
