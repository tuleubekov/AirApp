package com.berg.airapp.day15.presentation

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.berg.airapp.core.presentation.ErrorSnackbarEffect
import com.berg.airapp.core.presentation.ErrorSnackbarHost
import com.berg.airapp.day15.domain.ArbiterUnavailable
import com.berg.airapp.day15.domain.ChatMessage
import com.berg.airapp.day15.domain.InvariantConflict
import com.berg.airapp.day15.domain.MessageType
import com.berg.airapp.day15.domain.RejectedTransitionEvent
import com.berg.airapp.day15.domain.TaskData
import com.berg.airapp.day15.domain.TaskState
import com.berg.airapp.day15.domain.TransitionEvent
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransitionScreen(
    onBack: () -> Unit,
    viewModel: TransitionViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showResetDialog by remember { mutableStateOf(false) }
    var showContextSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    LaunchedEffect(
        state.messages.size,
        state.conflictBanners.size,
        state.rejectedTransitions.size,
        state.transitionEvents.size,
        state.arbiterUnavailable
    ) {
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0) listState.animateScrollToItem(count - 1)
    }
    LaunchedEffect(state.streamingText) {
        if (state.streamingText.isNotEmpty()) {
            val count = listState.layoutInfo.totalItemsCount
            if (count > 0) listState.scrollToItem(count - 1)
        }
    }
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
            text  = { Text("Удалит задачу, переписку, инварианты и все данные памяти.") },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.resetTask(context); showResetDialog = false },
                    colors  = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Сбросить") }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (showContextSheet) {
        ModalBottomSheet(
            onDismissRequest = { showContextSheet = false },
            sheetState       = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Контекст задачи",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                SheetSection(
                    emoji     = "⛔",
                    title     = "Инварианты",
                    count     = state.invariants.size,
                    emptyHint = "Появятся в процессе планирования",
                    containerColor   = MaterialTheme.colorScheme.errorContainer,
                    onContainerColor = MaterialTheme.colorScheme.onErrorContainer
                ) {
                    state.invariants.forEach { inv ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "• [${inv.key}] ${inv.description}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontWeight = FontWeight.Medium
                                )
                                if (inv.forbidden.isNotEmpty()) {
                                    Text(
                                        "  🚫 ${inv.forbidden.joinToString(", ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.75f)
                                    )
                                }
                                if (inv.required.isNotEmpty()) {
                                    Text(
                                        "  ✅ ${inv.required.joinToString(", ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.75f)
                                    )
                                }
                            }
                            IconButton(
                                onClick  = { viewModel.removeInvariant(inv.key) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "Удалить",
                                    tint     = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.6f),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }

                SheetSection(
                    emoji     = "👤",
                    title     = "Профиль",
                    count     = state.profileFields.size,
                    emptyHint = "Заполнится в процессе",
                    containerColor   = MaterialTheme.colorScheme.tertiaryContainer,
                    onContainerColor = MaterialTheme.colorScheme.onTertiaryContainer
                ) {
                    state.profileFields.forEach { (k, v) ->
                        Text("• $k: $v", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(vertical = 1.dp))
                    }
                }

                SheetSection(
                    emoji     = "📋",
                    title     = "Рабочий контекст",
                    count     = state.workingFacts.size,
                    emptyHint = "Появится в процессе работы",
                    containerColor   = MaterialTheme.colorScheme.secondaryContainer,
                    onContainerColor = MaterialTheme.colorScheme.onSecondaryContainer
                ) {
                    state.workingFacts.forEach { (k, v) ->
                        Text("• $k: $v", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(vertical = 1.dp))
                    }
                }

                Spacer(Modifier.height(8.dp))
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Transition Agent")
                        if (totalInput > 0 || totalOutput > 0) {
                            Text(
                                text  = "📥 $totalInput  📤 $totalOutput",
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
                        if (state.callLogs.isNotEmpty()) {
                            IconButton(onClick = { viewModel.shareLog(context) }) {
                                Icon(Icons.Outlined.Share, contentDescription = "Экспорт логов")
                            }
                        }
                        IconButton(onClick = { showContextSheet = true }) {
                            Icon(Icons.Outlined.Info, contentDescription = "Контекст")
                        }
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
            if (state.task != null) {
                CompactStatePanel(
                    task           = state.task!!,
                    isExtracting   = state.isExtracting,
                    profileCount   = state.profileFields.size,
                    workingCount   = state.workingFacts.size,
                    invariantCount = state.invariants.size,
                    onContextTap   = { showContextSheet = true }
                )
                HorizontalDivider()
            }

            LazyColumn(
                state          = listState,
                modifier       = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val visibleMessages = state.messages.filter { it.type != MessageType.AUTO_TRIGGER }
                visibleMessages.forEachIndexed { index, msg ->
                    val prevPhase = visibleMessages.getOrNull(index - 1)?.phase
                    if (index == 0 || (msg.phase.isNotEmpty() && msg.phase != prevPhase)) {
                        item(key = "phase_${msg.phase}_$index") { PhaseDivider(phase = msg.phase) }
                    }
                    item(key = msg.id) { MessageBubble(msg = msg) }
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

                // Banners live at the bottom, where the list is pinned by the auto-scroll effect.
                // Rendered above the conversation they sat hundreds of dp off-screen, which made
                // "a refusal is never silent" untrue in practice.
                items(state.rejectedTransitions, key = { it.id }) { rejected ->
                    RejectedTransitionBanner(rejected, onDismiss = { viewModel.dismissRejectedTransition(rejected.id) })
                }
                // Successful transitions and rollbacks — the reason string from [NEXT: X reason=...]
                // reaches the user only here.
                items(state.transitionEvents, key = { it.id }) { event ->
                    TransitionEventBanner(event, onDismiss = { viewModel.dismissTransitionEvent(event.id) })
                }
                items(state.conflictBanners, key = { it.id }) { conflict ->
                    InvariantConflictBanner(conflict, onDismiss = { viewModel.dismissConflict(conflict.id) })
                }

                if (state.isArbiterChecking) {
                    item(key = "arbiter_checking") {
                        ArbiterCheckingBanner()
                    }
                }

                state.arbiterUnavailable?.let { unavailable ->
                    item(key = unavailable.id) {
                        ArbiterUnavailableBanner(
                            unavailable = unavailable,
                            onRetry     = viewModel::retryArbiter,
                            onDismiss   = viewModel::dismissArbiterUnavailable,
                            // The banner is sticky: without this the retry could be tapped in
                            // the middle of a later chat turn.
                            retryEnabled = !state.isLoading && !state.isArbiterChecking &&
                                           !state.isSettling && state.streamingText.isEmpty()
                        )
                    }
                }

                // Not while the Arbiter is deciding, and not while its rejection stands —
                // "✅ План готов" directly under "❌ Арбитр: ..." would send the user back for
                // another paid approval of the same unchanged plan.
                if (state.task?.hasPlan == true && !state.isArbiterChecking &&
                    !state.planRejected && state.arbiterUnavailable == null
                ) {
                    item(key = "plan_ready") { PlanReadyHint() }
                }
            }

            InputBar(
                text         = state.inputText,
                onTextChange = viewModel::onInputChanged,
                onSend       = viewModel::sendMessage,
                onStop       = viewModel::stopGeneration,
                enabled      = !state.isLoading && !state.isArbiterChecking && !state.isSettling,
                isGenerating = state.isLoading || state.streamingText.isNotEmpty() ||
                               state.isArbiterChecking || state.isSettling,
                placeholder  = if (state.task == null) "Опишите задачу..." else "Введите сообщение..."
            )
        }
    }
}

// ── Compact state panel ───────────────────────────────────────────────

@Composable
private fun CompactStatePanel(
    task: TaskData,
    isExtracting: Boolean,
    profileCount: Int,
    workingCount: Int,
    invariantCount: Int,
    onContextTap: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // State breadcrumb
            TaskState.entries
                .filter { it != TaskState.IDLE }
                .forEach { s ->
                    StateBadge(
                        label    = stateLabel(s),
                        isActive = s == task.state,
                        isPast   = s.ordinal < task.state.ordinal
                    )
                    if (s != TaskState.DONE) {
                        Text("›", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                }

            // Separator
            Text("·", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline)

            // Context indicators
            Surface(
                shape    = RoundedCornerShape(20.dp),
                color    = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clickable(onClick = onContextTap)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (invariantCount > 0) {
                        Text(
                            "⛔$invariantCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        "👤$profileCount  📋$workingCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (task.state == TaskState.EXECUTION && task.total > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    // On a rework pass every step is already done and `current` is empty, so the
                    // step counter would read "Шаг 5/5: " next to a full progress bar while the
                    // work is being redone.
                    if (task.reworkNote.isNotBlank()) "Доработка по замечаниям валидации"
                    else "Шаг ${task.step}/${task.total}: ${task.current}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
                if (isExtracting) {
                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
                }
            }
            if (task.reworkNote.isNotBlank()) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(
                    progress = { task.step.toFloat() / task.total },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else if (isExtracting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

// ── Sheet section ─────────────────────────────────────────────────────

@Composable
private fun SheetSection(
    emoji: String,
    title: String,
    count: Int,
    emptyHint: String,
    containerColor: androidx.compose.ui.graphics.Color,
    onContainerColor: androidx.compose.ui.graphics.Color,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors   = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                "$emoji $title ($count)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = onContainerColor
            )
            if (count == 0) {
                Spacer(Modifier.height(4.dp))
                Text(emptyHint, style = MaterialTheme.typography.bodySmall,
                    color = onContainerColor.copy(alpha = 0.6f))
            } else {
                Spacer(Modifier.height(6.dp))
                content()
            }
        }
    }
}

// ── Rejected transition banner (Day 15) ──────────────────────────────
//
// Day 14: invalid transitions were silently ignored.
// Day 15: every rejected attempt surfaces here so the user can see
//         exactly which transition was blocked and why.

// ── Arbiter checking banner ───────────────────────────────────────────

@Composable
private fun ArbiterCheckingBanner() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CircularProgressIndicator(
            modifier    = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color       = MaterialTheme.colorScheme.onSecondaryContainer
        )
        Text(
            text  = "🤖 Арбитр проверяет план...",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

// ── Arbiter unavailable banner ────────────────────────────────────────
//
// A transport failure is not a plan-quality rejection: the plan is untouched and the
// user gets a retry instead of being told to "уточнить детали" for a plan nobody read.

@Composable
private fun ArbiterUnavailableBanner(
    unavailable: ArbiterUnavailable,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    retryEnabled: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "⚠️ Арбитр недоступен",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text  = "${unavailable.cause}. План сохранён — можно повторить проверку.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
            )
        }
        TextButton(
            onClick = onRetry,
            enabled = retryEnabled,
            colors  = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)
        ) { Text("Повторить") }
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Закрыть",
                tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(16.dp))
        }
    }
}

// ── Rejected transition banner ────────────────────────────────────────

@Composable
private fun RejectedTransitionBanner(rejected: RejectedTransitionEvent, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "⛔ Переход заблокирован: ${stateLabel(rejected.from)} → ${stateLabel(rejected.attempted)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text  = rejected.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
            )
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Закрыть",
                tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(16.dp))
        }
    }
}

// ── Invariant conflict banner ─────────────────────────────────────────

@Composable
private fun InvariantConflictBanner(conflict: InvariantConflict, onDismiss: () -> Unit) {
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
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (conflict.isFinal)
                            "⛔ Инвариант нарушен (повторная попытка не помогла)"
                        else
                            "⚠️ Нарушен инвариант — агент переспрошен",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    conflict.violations.forEach { v ->
                        Text(
                            text  = "• [${v.invariant.key}] ${v.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Закрыть",
                        tint = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

// ── Plan ready hint ───────────────────────────────────────────────────

@Composable
private fun PlanReadyHint() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("✅", style = MaterialTheme.typography.bodyMedium)
        Column {
            Text(
                "План готов",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                "Напишите «продолжаем» для перехода к выполнению",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
            )
        }
    }
}

// ── Transition event banner ───────────────────────────────────────────

@Composable
private fun TransitionEventBanner(event: TransitionEvent, onDismiss: () -> Unit) {
    val bgColor = if (event.isRollback) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer
    val fgColor = if (event.isRollback) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer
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
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = fgColor
            )
            if (event.reason.isNotBlank()) {
                Text(text = event.reason, style = MaterialTheme.typography.bodySmall, color = fgColor.copy(alpha = 0.7f))
            }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Закрыть", tint = fgColor, modifier = Modifier.size(16.dp))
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
private fun MessageBubble(msg: ChatMessage, isStreaming: Boolean = false) {
    // INVARIANT_VIOLATION and ARBITER_VERDICT (rejected) — left tertiaryContainer bubble
    val isRejectedArbiter = msg.type == MessageType.ARBITER_VERDICT && msg.content.startsWith("❌")
    if (msg.type == MessageType.INVARIANT_VIOLATION || isRejectedArbiter) {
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
    // ARBITER_VERDICT approved (✅) — fall through to render as assistant bubble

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

// ── State badge ───────────────────────────────────────────────────────

@Composable
private fun StateBadge(label: String, isActive: Boolean, isPast: Boolean) {
    val bg = when { isActive -> MaterialTheme.colorScheme.primary; isPast -> MaterialTheme.colorScheme.primaryContainer; else -> MaterialTheme.colorScheme.surfaceVariant }
    val fg = when { isActive -> MaterialTheme.colorScheme.onPrimary; isPast -> MaterialTheme.colorScheme.onPrimaryContainer; else -> MaterialTheme.colorScheme.onSurfaceVariant }
    Surface(shape = RoundedCornerShape(10.dp), color = bg) {
        Text(
            text = label, style = MaterialTheme.typography.labelSmall,
            color = fg, fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

private fun stateLabel(state: TaskState) = when (state) {
    TaskState.PLANNING   -> "Планирование"
    TaskState.EXECUTION  -> "Выполнение"
    TaskState.VALIDATION -> "Валидация"
    TaskState.DONE       -> "Готово"
    TaskState.IDLE       -> ""
}

// ── Input bar ─────────────────────────────────────────────────────────

@Composable
private fun InputBar(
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
