package com.berg.airapp.day8.presentation

import androidx.lifecycle.viewModelScope
import com.berg.airapp.core.presentation.BaseViewModel
import com.berg.airapp.day8.api.StreamChunk
import com.berg.airapp.day8.api.TokensApi
import com.berg.airapp.day8.api.dto.TokensMessageDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ComparisonViewModel(private val api: TokensApi) : BaseViewModel<ComparisonUiState>(ComparisonUiState()) {

    companion object {
        private const val MODEL = "claude-haiku-4-5"
        private const val MAX_TOKENS = 256
        private const val SYSTEM = "Ты краткий ассистент. Отвечай 1-2 предложениями."
    }

    // Сценарий 1: 1 сообщение пользователя → минимум токенов
    fun runShort() {
        val messages = listOf(
            TokensMessageDto("user", "Привет! Как дела?")
        )
        runScenario(
            messages = messages,
            onLoading = { it.copy(shortState = ScenarioState.Loading, shortResult = null) },
            onSuccess = { state, result -> state.copy(shortState = ScenarioState.Success, shortResult = result) },
            onError = { state, err -> state.copy(shortState = ScenarioState.Error, shortResult = ScenarioResult(errorMessage = err)) }
        )
    }

    // Сценарий 2: 19 накопленных сообщений → входящие токены сильно выросли
    fun runLong() {
        val messages = buildList {
            repeat(9) { i ->
                add(TokensMessageDto("user", "Расскажи факт номер ${i + 1} о Солнечной системе."))
                add(
                    TokensMessageDto(
                        "assistant",
                        "Факт ${i + 1}: В Солнечной системе 8 планет. Юпитер — самая большая из них, " +
                                "а Земля — третья по расстоянию от Солнца. Меркурий — самая маленькая планета."
                    )
                )
            }
            add(TokensMessageDto("user", "Кратко подведи итог всех фактов."))
        }
        runScenario(
            messages = messages,
            onLoading = { it.copy(longState = ScenarioState.Loading, longResult = null) },
            onSuccess = { state, result -> state.copy(longState = ScenarioState.Success, longResult = result) },
            onError = { state, err -> state.copy(longState = ScenarioState.Error, longResult = ScenarioResult(errorMessage = err)) }
        )
    }

    // Сценарий 3: контекст намеренно раздут > 200k токенов → ожидаем 400 ошибку
    fun runOverflow() {
        updateState { it.copy(overflowState = ScenarioState.Loading, overflowResult = null) }
        viewModelScope.launch {
            // Генерируем огромный системный промпт на IO потоке
            // ~8 chars × 500_000 = 4M chars ≈ 1M tokens (намного > лимита 200k)
            val hugeSystem = withContext(Dispatchers.Default) {
                "context ".repeat(500_000)
            }
            val messages = listOf(TokensMessageDto("user", "Привет!"))

            var accText = ""
            var inputTokens = 0
            var outputTokens = 0

            api.stream(
                systemPrompt = hugeSystem,
                messages = messages,
                model = MODEL,
                maxTokens = MAX_TOKENS
            )
                .onEach { chunk ->
                    when (chunk) {
                        is StreamChunk.Text -> accText += chunk.value
                        is StreamChunk.Usage -> {
                            inputTokens = chunk.inputTokens
                            outputTokens = chunk.outputTokens
                        }
                    }
                }
                .onCompletion { cause ->
                    if (cause == null) {
                        val result = ScenarioResult(
                            inputTokens = inputTokens,
                            outputTokens = outputTokens,
                            totalTokens = inputTokens + outputTokens,
                            responsePreview = accText.take(120)
                        )
                        updateState { it.copy(overflowState = ScenarioState.Success, overflowResult = result) }
                    }
                }
                .catch { error ->
                    val errorMsg = error.message ?: "Неизвестная ошибка"
                    updateState {
                        it.copy(
                            overflowState = ScenarioState.Error,
                            overflowResult = ScenarioResult(errorMessage = errorMsg)
                        )
                    }
                }
                .collect {}
        }
    }

    private fun runScenario(
        messages: List<TokensMessageDto>,
        system: String = SYSTEM,
        onLoading: (ComparisonUiState) -> ComparisonUiState,
        onSuccess: (ComparisonUiState, ScenarioResult) -> ComparisonUiState,
        onError: (ComparisonUiState, String) -> ComparisonUiState
    ) {
        updateState(onLoading)

        var accText = ""
        var inputTokens = 0
        var outputTokens = 0

        viewModelScope.launch {
            api.stream(
                systemPrompt = system,
                messages = messages,
                model = MODEL,
                maxTokens = MAX_TOKENS
            )
                .onEach { chunk ->
                    when (chunk) {
                        is StreamChunk.Text -> accText += chunk.value
                        is StreamChunk.Usage -> {
                            inputTokens = chunk.inputTokens
                            outputTokens = chunk.outputTokens
                        }
                    }
                }
                .onCompletion { cause ->
                    if (cause == null) {
                        val result = ScenarioResult(
                            inputTokens = inputTokens,
                            outputTokens = outputTokens,
                            totalTokens = inputTokens + outputTokens,
                            responsePreview = accText.take(120)
                        )
                        updateState { state -> onSuccess(state, result) }
                    }
                }
                .catch { error ->
                    val errorMsg = error.message ?: "Неизвестная ошибка"
                    updateState { state -> onError(state, errorMsg) }
                }
                .collect {}
        }
    }
}
