package com.berg.airapp.day15.presentation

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.berg.airapp.core.presentation.ErrorSnackbarEffect
import com.berg.airapp.core.presentation.ErrorSnackbarHost
import com.berg.airapp.day15.domain.ChatMessage
import com.berg.airapp.day15.domain.MessageType
import kotlinx.coroutines.flow.filter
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

    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)

    // Anything that adds a row — a message, a banner, the spinner. Driven off the laid-out count
    // rather than read when the effect starts: `layoutInfo` describes the last completed layout
    // pass, so the previous version aimed at the row before the one just appended. Five separate
    // keys collapse into the one thing they all meant.
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.totalItemsCount }
            .filter { it > 0 }
            .collect { count -> listState.animateScrollToItem(count - 1) }
    }

    // Growth that adds no row: the streaming bubble getting taller, or the keyboard taking the
    // bottom of the viewport. Instant rather than animated — an animation restarted on every
    // token would never finish.
    LaunchedEffect(state.streamingText, imeBottom) {
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0 && (state.streamingText.isNotEmpty() || imeBottom > 0)) {
            listState.scrollToItem(count - 1)
        }
    }

    // Derived once per message-list change rather than on every recomposition — the screen
    // recomposes on each streamed token.
    val visibleMessages = remember(state.messages) {
        state.messages.filter { it.type != MessageType.AUTO_TRIGGER }
    }
    // From the call log, not from the bubbles: summing `messages` counted only the streamed
    // conversational turns and silently omitted the Arbiter and both memory extractions.
    val totalInput  = state.inputTokens
    val totalOutput = state.outputTokens

    ErrorSnackbarEffect(state.error, snackbarHostState, viewModel::dismissError)

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Сбросить задачу?") },
            text  = { Text("Удалит задачу, переписку, инварианты и все данные памяти.") },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.resetTask(); showResetDialog = false },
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
                        if (state.callCount > 0) {
                            IconButton(onClick = { viewModel.shareLog() }) {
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
            state.task?.let { task ->
                CompactStatePanel(
                    task           = task,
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
                // One row per message, keyed by its id. The divider is drawn inside the row it
                // introduces instead of being its own item keyed partly by list index — an index
                // in a key invalidates every row after any removal.
                itemsIndexed(visibleMessages, key = { _, msg -> msg.id }) { index, msg ->
                    val prevPhase = visibleMessages.getOrNull(index - 1)?.phase
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (index == 0 || (msg.phase.isNotEmpty() && msg.phase != prevPhase)) {
                            PhaseDivider(phase = msg.phase)
                        }
                        MessageBubble(msg = msg)
                    }
                }

                if (state.streamingText.isNotEmpty()) {
                    item(key = "streaming") {
                        MessageBubble(
                            msg = ChatMessage(id = "streaming", role = "assistant", content = state.streamingText),
                            isStreaming = true
                        )
                    }
                }

                if (state.isLoading && state.streamingText.isEmpty()) {
                    item(key = "loading") {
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
                // Successful transitions and rollbacks — the reason a phase gave when it asked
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
