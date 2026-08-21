package com.berg.airapp.day8.presentation

enum class ScenarioState { Idle, Loading, Success, Error }

data class ScenarioResult(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val totalTokens: Int = 0,
    val responsePreview: String = "",
    val errorMessage: String? = null
)

data class ComparisonUiState(
    val shortState: ScenarioState = ScenarioState.Idle,
    val shortResult: ScenarioResult? = null,
    val longState: ScenarioState = ScenarioState.Idle,
    val longResult: ScenarioResult? = null,
    val overflowState: ScenarioState = ScenarioState.Idle,
    val overflowResult: ScenarioResult? = null
)
