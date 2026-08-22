package com.berg.airapp.day10.presentation.branching

import androidx.lifecycle.viewModelScope
import com.berg.airapp.core.presentation.BaseViewModel
import com.berg.airapp.day10.api.StreamChunk
import com.berg.airapp.day10.strategy.BranchingStrategy
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.UUID

class BranchingViewModel(
    private val strategy: BranchingStrategy
) : BaseViewModel<BranchingUiState>(BranchingUiState()) {

    init {
        viewModelScope.launch {
            val mainBranch = strategy.ensureMainBranch()
            val branches = strategy.loadBranches()
            val msgs = strategy.loadMessages(mainBranch.id).map { it.toUiMessage() }
            updateState {
                it.copy(
                    branches = branches,
                    activeBranchId = mainBranch.id,
                    messagesByBranch = mapOf(mainBranch.id to msgs)
                )
            }
        }
    }

    fun onInputChanged(text: String) = updateState { it.copy(inputText = text) }

    fun sendMessage() {
        val text = uiState.value.inputText.trim()
        val branchId = uiState.value.activeBranchId
        if (text.isBlank() || uiState.value.isLoading || branchId.isEmpty()) return

        val userMsg = BranchMessage(id = UUID.randomUUID().toString(), role = "user", content = text)
        updateState { state ->
            val updated = (state.messagesByBranch[branchId] ?: emptyList()) + userMsg
            state.copy(
                messagesByBranch = state.messagesByBranch + (branchId to updated),
                inputText = "",
                isLoading = true,
                error = null
            )
        }

        viewModelScope.launch {
            strategy.saveMessage(branchId, "user", text)

            val allMessages = strategy.loadMessages(branchId)

            var inputTokens = 0
            var outputTokens = 0
            var accumulated = ""

            strategy.chat(allMessages)
                .onEach { chunk ->
                    when (chunk) {
                        is StreamChunk.Text -> {
                            accumulated += chunk.value
                            updateState { it.copy(streamingText = it.streamingText + chunk.value, isLoading = false) }
                        }
                        is StreamChunk.Usage -> { inputTokens = chunk.inputTokens; outputTokens = chunk.outputTokens }
                    }
                }
                .onCompletion { cause ->
                    if (cause == null && accumulated.isNotEmpty()) {
                        strategy.saveMessage(branchId, "assistant", accumulated)
                        val assistantMsg = BranchMessage(
                            id = UUID.randomUUID().toString(),
                            role = "assistant",
                            content = accumulated,
                            inputTokens = inputTokens,
                            outputTokens = outputTokens
                        )
                        updateState { state ->
                            val updated = (state.messagesByBranch[branchId] ?: emptyList()) + assistantMsg
                            state.copy(
                                messagesByBranch = state.messagesByBranch + (branchId to updated),
                                streamingText = "",
                                isLoading = false
                            )
                        }
                    } else {
                        updateState { it.copy(streamingText = "", isLoading = false) }
                    }
                }
                .catch { e -> updateState { it.copy(error = e.toMessage(), isLoading = false) } }
                .collect {}
        }
    }

    fun switchBranch(branchId: String) {
        viewModelScope.launch {
            // Загружаем сообщения если ещё не загружены
            if (uiState.value.messagesByBranch[branchId] == null) {
                val msgs = strategy.loadMessages(branchId).map { it.toUiMessage() }
                updateState { state ->
                    state.copy(
                        activeBranchId = branchId,
                        messagesByBranch = state.messagesByBranch + (branchId to msgs)
                    )
                }
            } else {
                updateState { it.copy(activeBranchId = branchId) }
            }
        }
    }

    fun createBranch(name: String) {
        val sourceBranchId = uiState.value.activeBranchId
        if (sourceBranchId.isEmpty()) return

        viewModelScope.launch {
            val newBranch = strategy.createBranch(sourceBranchId, name)
            val msgs = strategy.loadMessages(newBranch.id).map { it.toUiMessage() }
            val allBranches = strategy.loadBranches()
            updateState { state ->
                state.copy(
                    branches = allBranches,
                    activeBranchId = newBranch.id,
                    messagesByBranch = state.messagesByBranch + (newBranch.id to msgs)
                )
            }
        }
    }

    fun clear() {
        viewModelScope.launch {
            strategy.clear()
            val mainBranch = strategy.ensureMainBranch()
            updateState {
                BranchingUiState(
                    branches = listOf(mainBranch),
                    activeBranchId = mainBranch.id
                )
            }
        }
    }

    fun dismissError() = updateState { it.copy(error = null) }

    private fun com.berg.airapp.day10.db.BranchMessageEntity.toUiMessage() =
        BranchMessage(id = id, role = role, content = content)
}
