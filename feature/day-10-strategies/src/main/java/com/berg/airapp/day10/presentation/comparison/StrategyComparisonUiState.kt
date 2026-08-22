package com.berg.airapp.day10.presentation.comparison

enum class StrategyState { Idle, Loading, Done, Error }

data class StrategyResult(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val responsePreview: String = "",
    val errorMessage: String? = null
)

data class StrategyComparisonUiState(
    val prompt: String = "Расскажи кратко про квантовые компьютеры",
    val slidingState: StrategyState = StrategyState.Idle,
    val slidingResult: StrategyResult? = null,
    val factsState: StrategyState = StrategyState.Idle,
    val factsResult: StrategyResult? = null,
    val branchingState: StrategyState = StrategyState.Idle,
    val branchingResult: StrategyResult? = null,
    val isRunning: Boolean = false
) {
    val allDone: Boolean get() =
        slidingState == StrategyState.Done &&
        factsState == StrategyState.Done &&
        branchingState == StrategyState.Done
}
