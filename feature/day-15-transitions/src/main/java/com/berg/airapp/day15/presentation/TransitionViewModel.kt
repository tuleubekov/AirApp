package com.berg.airapp.day15.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.berg.airapp.day15.agent.AgentOrchestrator
import com.berg.airapp.day15.agent.CallLogRecorder
import com.berg.airapp.day15.api.TransitionApi
import com.berg.airapp.day15.data.TaskRepository
import com.berg.airapp.day15.domain.LogSharer
import com.berg.airapp.day15.memory.InvariantExtractor
import com.berg.airapp.day15.domain.MessageType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The screen's API. It holds no agent logic and no transition rule.
 *
 * Everything the agent does on its own lives in [AgentOrchestrator]; the rules it follows live in
 * `TaskMachine`; persistence lives in [TaskRepository]. What is left here is what a ViewModel is
 * for: exposing state, taking user intent, and dismissing banners.
 */
class TransitionViewModel(
    api: TransitionApi,
    extractor: InvariantExtractor,
    private val repository: TaskRepository,
    private val logSharer: LogSharer
) : ViewModel() {

    // Built here rather than injected: all three live exactly as long as this ViewModel does.
    // The orchestrator runs in viewModelScope, so leaving the screen stops the agent — the same
    // lifetime the agent had before it was extracted.
    private val store = TransitionStore()
    private val callLogs = CallLogRecorder()
    private val orchestrator = AgentOrchestrator(
        api = api, repository = repository, extractor = extractor,
        store = store, callLogs = callLogs, parentScope = viewModelScope
    )

    val uiState = store.state

    init {
        launchSafely { restore() }
    }

    private suspend fun restore() {
        val snapshot = repository.loadLatest() ?: return
        // planRejected is not a column — derive it, so a restart does not resurrect the
        // "План готов" hint underneath a rejection that is still the last word in the chat.
        val rejected = snapshot.messages
            .lastOrNull { it.type == MessageType.ARBITER_APPROVED || it.type == MessageType.ARBITER_REJECTED }
            ?.type == MessageType.ARBITER_REJECTED
        store.update {
            it.copy(
                task          = snapshot.task,
                messages      = snapshot.messages,
                profileFields = snapshot.profile,
                workingFacts  = snapshot.working,
                invariants    = snapshot.invariants,
                planRejected  = rejected
            )
        }
    }

    // ── User intent ───────────────────────────────────────────────────

    fun onInputChanged(text: String) = store.update { it.copy(inputText = text) }

    fun sendMessage() {
        val s = store.value
        val text = s.inputText.trim()
        // Mirrors `isGenerating` in the UI: never start a turn while one is in flight, including
        // the window where a finished turn is still deciding its follow-up. Sending during
        // arbitration would also race a transition the user cannot see.
        if (text.isBlank() || s.isLoading || s.isArbiterChecking || s.isSettling ||
            s.streamingText.isNotEmpty()
        ) return
        // A stale "Арбитр недоступен" banner must not stay armed once the conversation moved on.
        store.update { it.copy(inputText = "", arbiterUnavailable = null) }

        if (s.task == null) orchestrator.startTask(text) else orchestrator.sendUserMessage(text)
    }

    fun stopGeneration() = orchestrator.stop()

    /** Retries a plan approval that failed for transport reasons. */
    fun retryArbiter() {
        val s = store.value
        // Same gate as sendMessage: the banner is sticky and stays on screen while the user keeps
        // chatting, so without this a tap could run the Arbiter alongside a live planning turn and
        // transition the task out from under it.
        if (s.isLoading || s.isArbiterChecking || s.isSettling || s.streamingText.isNotEmpty()) return
        orchestrator.retryArbiter()
    }

    fun resetTask() {
        val taskId = store.value.task?.id ?: return
        orchestrator.stop()
        callLogs.clear()
        // Clear observable state first: every "is this task still alive?" guard reads the store,
        // and a coroutine resuming during the delete would otherwise still see the old task and
        // write rows into the tables being emptied.
        store.update { TransitionUiState() }
        launchSafely {
            repository.clear(taskId)
            logSharer.clearExports()
        }
    }

    fun shareLog() {
        val logs = callLogs.snapshot()
        if (logs.isEmpty()) {
            store.update { it.copy(error = "Нет вызовов для экспорта") }
            return
        }
        launchSafely {
            try {
                logSharer.share(logs)
            } catch (e: Exception) {
                store.update { it.copy(error = "Ошибка экспорта: ${e.message}") }
            }
        }
    }

    fun removeInvariant(key: String) {
        val taskId = store.value.task?.id ?: return
        launchSafely {
            repository.deleteInvariant(taskId, key)
            store.update { it.copy(invariants = it.invariants.filter { inv -> inv.key != key }) }
        }
    }

    // ── Banners ───────────────────────────────────────────────────────

    fun dismissTransitionEvent(id: String) =
        store.update { it.copy(transitionEvents = it.transitionEvents.filter { e -> e.id != id }) }

    fun dismissRejectedTransition(id: String) =
        store.update { it.copy(rejectedTransitions = it.rejectedTransitions.filter { e -> e.id != id }) }

    fun dismissConflict(id: String) =
        store.update { it.copy(conflictBanners = it.conflictBanners.filter { b -> b.id != id }) }

    fun dismissArbiterUnavailable() = store.update { it.copy(arbiterUnavailable = null) }

    fun dismissError() = store.update { it.copy(error = null) }

    // ── Helpers ───────────────────────────────────────────────────────

    /** A Room failure must surface in the snackbar, never as an uncaught exception. */
    private fun launchSafely(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.update { s -> s.copy(error = s.error ?: (e.message ?: "Неизвестная ошибка")) }
        }
    }
}
