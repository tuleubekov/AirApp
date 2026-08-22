package com.berg.airapp.day10.presentation.branching

import com.berg.airapp.day10.strategy.Branch

data class BranchMessage(
    val id: String,
    val role: String,
    val content: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0
)

data class BranchingUiState(
    val branches: List<Branch> = emptyList(),
    val activeBranchId: String = "",
    val messagesByBranch: Map<String, List<BranchMessage>> = emptyMap(),
    val inputText: String = "",
    val isLoading: Boolean = false,
    val streamingText: String = "",
    val error: String? = null
) {
    val activeMessages: List<BranchMessage>
        get() = messagesByBranch[activeBranchId] ?: emptyList()

    val activeBranch: Branch?
        get() = branches.find { it.id == activeBranchId }
}
