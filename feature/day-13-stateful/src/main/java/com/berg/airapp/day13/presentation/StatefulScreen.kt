package com.berg.airapp.day13.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.berg.airapp.core.presentation.ErrorSnackbarEffect
import com.berg.airapp.core.presentation.ErrorSnackbarHost
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatefulScreen(
    onBack: () -> Unit,
    viewModel: StatefulViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showResetDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    // Scroll to bottom when a new message or transition card arrives (animated)
    LaunchedEffect(state.messages.size, state.pendingTransition) {
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    // Keep bottom visible during streaming — instant (no animation jitter while text grows)
    LaunchedEffect(state.streamingText) {
        if (state.streamingText.isNotEmpty()) {
            val count = listState.layoutInfo.totalItemsCount
            if (count > 0) listState.scrollToItem(count - 1)
        }
    }

    // Scroll when keyboard opens so the last message stays visible
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(imeBottom) {
        if (imeBottom > 0) {
            val count = listState.layoutInfo.totalItemsCount
            if (count > 0) listState.animateScrollToItem(count - 1)
        }
    }

    val totalInput  = state.messages.sumOf { it.inputTokens }
    val totalOutput = state.messages.sumOf { it.outputTokens }

    ErrorSnackbarEffect(state.error, snackbarHostState, viewModel::dismissError)

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Сбросить задачу?") },
            text = { Text("Удалит задачу, переписку и все данные памяти. Начнёте заново.") },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.resetTask(); showResetDialog = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Сбросить") }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Отмена") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                Column {
                    Text("Stateful Agent")
                    if (totalInput > 0 || totalOutput > 0) {
                        Text(
                            text = "📥 $totalInput  📤 $totalOutput",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    if (state.task != null) {
                        IconButton(onClick = { showResetDialog = true }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Сбросить задачу")
                        }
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
            // ── State machine panel ────────────────────────────────────
            if (state.task != null) {
                StatePanel(task = state.task!!)
                HorizontalDivider()
            }

            // ── Memory extraction progress ─────────────────────────────
            if (state.isExtracting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    "🧠 Обновляю память...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            // ── Memory cards ───────────────────────────────────────────
            if (state.task != null) {
                MemoryCard(
                    emoji = "👤",
                    title = "Профиль",
                    emptyHint = "Заполнится в процессе",
                    items = state.profileFields,
                    expanded = state.profileExpanded,
                    onToggle = viewModel::toggleProfile,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    onContainerColor = MaterialTheme.colorScheme.onTertiaryContainer
                )
                MemoryCard(
                    emoji = "📋",
                    title = "Рабочий контекст",
                    emptyHint = "Появится в процессе работы",
                    items = state.workingFacts,
                    expanded = state.workingExpanded,
                    onToggle = viewModel::toggleWorking,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    onContainerColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }

            // ── Chat messages ──────────────────────────────────────────
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Transition event banners (rollbacks etc.)
                items(state.transitionEvents, key = { it.id }) { event ->
                    TransitionEventBanner(event = event, onDismiss = { viewModel.dismissTransitionEvent(event.id) })
                }

                // Messages grouped by phase — show divider when phase changes
                state.messages.forEachIndexed { index, msg ->
                    val prevPhase = state.messages.getOrNull(index - 1)?.phase
                    if (index == 0 || (msg.phase.isNotEmpty() && msg.phase != prevPhase)) {
                        item(key = "phase_${msg.phase}_$index") {
                            PhaseDivider(phase = msg.phase)
                        }
                    }
                    item(key = msg.id) {
                        MessageBubble(msg = msg)
                    }
                }

                if (state.streamingText.isNotEmpty()) {
                    item {
                        MessageBubble(
                            msg = ChatMessage("streaming", "assistant", state.streamingText),
                            isStreaming = true
                        )
                    }
                }

                if (state.isLoading && state.streamingText.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    }
                }

                // Pending transition — confirm button
                if (state.pendingTransition != null) {
                    item {
                        TransitionConfirmCard(
                            from = state.task?.state ?: TaskState.IDLE,
                            pending = state.pendingTransition!!,
                            onConfirm = viewModel::confirmTransition
                        )
                    }
                }
            }

            // ── Input ──────────────────────────────────────────────────
            InputBar(
                text = state.inputText,
                onTextChange = viewModel::onInputChanged,
                onSend = viewModel::sendMessage,
                enabled = !state.isLoading,
                placeholder = if (state.task == null) "Опишите задачу..." else "Введите сообщение..."
            )
        }
    }
}

// ── State panel ───────────────────────────────────────────────────────

@Composable
private fun StatePanel(task: TaskData) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // State badges row
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TaskState.values()
                .filter { it != TaskState.IDLE }
                .forEach { s ->
                    StateBadge(
                        label = stateLabel(s),
                        isActive = s == task.state,
                        isPast = s.ordinal < task.state.ordinal
                    )
                    if (s != TaskState.DONE) {
                        Text("→", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                }
        }

        // Task title
        Text(
            text = "📌 ${task.title}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2
        )

        // Step progress in EXECUTION
        if (task.state == TaskState.EXECUTION && task.total > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Шаг ${task.step}/${task.total}: ${task.current}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
                LinearProgressIndicator(
                    progress = { task.step.toFloat() / task.total },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Plan list (show in EXECUTION / VALIDATION / DONE)
        if (task.plan.isNotEmpty() && task.state in listOf(TaskState.EXECUTION, TaskState.VALIDATION, TaskState.DONE)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                task.plan.forEachIndexed { i, step ->
                    val stepNumber = i + 1
                    val isDone = stepNumber < task.step || task.state == TaskState.DONE
                    val isCurrent = stepNumber == task.step && task.state == TaskState.EXECUTION
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = when {
                                isDone -> "✅"
                                isCurrent -> "▶️"
                                else -> "⬜"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            text = step,
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                isDone -> MaterialTheme.colorScheme.outline
                                isCurrent -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StateBadge(label: String, isActive: Boolean, isPast: Boolean) {
    val bg = when {
        isActive -> MaterialTheme.colorScheme.primary
        isPast -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        isActive -> MaterialTheme.colorScheme.onPrimary
        isPast -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private fun stateLabel(state: TaskState) = when (state) {
    TaskState.PLANNING -> "Планирование"
    TaskState.EXECUTION -> "Выполнение"
    TaskState.VALIDATION -> "Валидация"
    TaskState.DONE -> "Готово"
    TaskState.IDLE -> ""
}

// ── Transition confirm card ───────────────────────────────────────────

@Composable
private fun TransitionConfirmCard(
    from: TaskState,
    pending: PendingTransition,
    onConfirm: () -> Unit
) {
    val isRollback = from == TaskState.VALIDATION && pending.to == TaskState.EXECUTION ||
            from == TaskState.EXECUTION && pending.to == TaskState.PLANNING

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isRollback) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.primaryContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isRollback) "↩️ Агент предлагает откат" else "→ Агент готов к следующему этапу",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isRollback) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = "${stateLabel(from)} → ${stateLabel(pending.to)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isRollback) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onPrimaryContainer
                )
                if (pending.reason.isNotBlank()) {
                    Text(
                        text = pending.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = (if (isRollback) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onPrimaryContainer).copy(alpha = 0.7f)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRollback) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Подтвердить")
            }
        }
    }
}

// ── Transition event banner ───────────────────────────────────────────

@Composable
private fun TransitionEventBanner(event: TransitionEvent, onDismiss: () -> Unit) {
    val bgColor = if (event.isRollback) MaterialTheme.colorScheme.errorContainer
    else MaterialTheme.colorScheme.tertiaryContainer
    val fgColor = if (event.isRollback) MaterialTheme.colorScheme.onErrorContainer
    else MaterialTheme.colorScheme.onTertiaryContainer

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (event.isRollback) "↩️ Откат: ${stateLabel(event.from)} → ${stateLabel(event.to)}"
                else "✅ Переход: ${stateLabel(event.from)} → ${stateLabel(event.to)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = fgColor
            )
            if (event.reason.isNotBlank()) {
                Text(
                    text = event.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = fgColor.copy(alpha = 0.7f)
                )
            }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Закрыть", tint = fgColor, modifier = Modifier.size(16.dp))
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
    containerColor: Color,
    onContainerColor: Color
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clickable(onClick = onToggle)
            .animateContentSize(),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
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
                Text(
                    if (expanded) "▲" else "▼",
                    style = MaterialTheme.typography.labelSmall,
                    color = onContainerColor.copy(alpha = 0.7f)
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column {
                    Spacer(Modifier.height(6.dp))
                    if (items.isEmpty()) {
                        Text(emptyHint, style = MaterialTheme.typography.bodySmall,
                            color = onContainerColor.copy(alpha = 0.6f))
                    } else {
                        items.forEach { (k, v) ->
                            Text("• $k: $v", style = MaterialTheme.typography.bodySmall,
                                color = onContainerColor, modifier = Modifier.padding(vertical = 1.dp))
                        }
                    }
                }
            }
        }
    }
}

// ── Phase divider ─────────────────────────────────────────────────────

@Composable
private fun PhaseDivider(phase: String) {
    val label = when (phase) {
        TaskState.PLANNING.name   -> "📋 Планирование"
        TaskState.EXECUTION.name  -> "⚙️ Выполнение"
        TaskState.VALIDATION.name -> "🔍 Валидация"
        TaskState.DONE.name       -> "✅ Готово"
        else -> return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            fontWeight = FontWeight.SemiBold
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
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
    enabled: Boolean,
    placeholder: String = "Введите сообщение..."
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
            placeholder = { Text(placeholder) },
            shape = RoundedCornerShape(24.dp),
            maxLines = 4
        )
        IconButton(onClick = onSend, enabled = enabled && text.isNotBlank()) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Отправить")
        }
    }
}
