package com.berg.airapp.day15.presentation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The single mutable copy of the screen's state.
 *
 * Extracted so the agent loop and the ViewModel can both write to it without one of them owning
 * the other. It replaces `BaseViewModel`'s state holder for this module only: that base class
 * exists to give a ViewModel a state flow, and here the state outlives the ViewModel's role as
 * the UI-facing surface — the orchestrator needs it too.
 */
class TransitionStore {
    private val _state = MutableStateFlow(TransitionUiState())
    val state: StateFlow<TransitionUiState> = _state.asStateFlow()

    val value: TransitionUiState get() = _state.value

    fun update(block: (TransitionUiState) -> TransitionUiState) = _state.update(block)
}
