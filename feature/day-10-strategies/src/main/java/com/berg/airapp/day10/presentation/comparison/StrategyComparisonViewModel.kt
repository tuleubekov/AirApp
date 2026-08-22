package com.berg.airapp.day10.presentation.comparison

import androidx.lifecycle.viewModelScope
import com.berg.airapp.core.presentation.BaseViewModel
import com.berg.airapp.day10.api.StrategyApi
import com.berg.airapp.day10.api.StreamChunk
import com.berg.airapp.day10.api.dto.MessageDto
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class StrategyComparisonViewModel(
    private val api: StrategyApi
) : BaseViewModel<StrategyComparisonUiState>(StrategyComparisonUiState()) {

    companion object {
        private const val SYSTEM = "Ты — Aria, умный ассистент. Отвечай чётко и по делу."

        // Sliding: окно из 6 (моделируем 8 прошлых + текущее)
        private val SLIDING_HISTORY = listOf(
            "user" to "Привет!",
            "assistant" to "Привет! Чем могу помочь?",
            "user" to "Я изучаю физику.",
            "assistant" to "Отлично! Какой раздел тебя интересует?",
            "user" to "Квантовую механику.",
            "assistant" to "Хороший выбор! С чего начнём — волновая функция или принцип неопределённости?",
            "user" to "Начнём с основ.",
            "assistant" to "Квантовая механика описывает поведение частиц на атомном уровне. Ключевое понятие — волновая функция."
        )

        // Facts: факты в системном промпте + последние 4 сообщения
        private val FACTS_SYSTEM = """Ты — Aria, умный ассистент. Отвечай чётко и по делу.

## Ключевые факты о пользователе и задаче:
- Интерес: физика, квантовая механика
- Уровень: начинающий
- Цель: понять основы квантовых компьютеров"""

        private val FACTS_HISTORY = listOf(
            "user" to "Расскажи про волновую функцию.",
            "assistant" to "Волновая функция — математический объект, описывающий квантовое состояние системы.",
            "user" to "А суперпозиция?",
            "assistant" to "Суперпозиция — способность квантового объекта находиться в нескольких состояниях одновременно."
        )
    }

    fun onPromptChanged(text: String) = updateState { it.copy(prompt = text) }

    fun runComparison() {
        val prompt = uiState.value.prompt.trim()
        if (prompt.isBlank() || uiState.value.isRunning) return

        updateState {
            it.copy(
                isRunning = true,
                slidingState = StrategyState.Loading,
                slidingResult = null,
                factsState = StrategyState.Loading,
                factsResult = null,
                branchingState = StrategyState.Loading,
                branchingResult = null
            )
        }

        viewModelScope.launch {
            val slidingJob = async { runStrategy(prompt, StrategyType.Sliding) }
            val factsJob = async { runStrategy(prompt, StrategyType.Facts) }
            val branchingJob = async { runStrategy(prompt, StrategyType.Branching) }

            slidingJob.await()
            factsJob.await()
            branchingJob.await()

            updateState { it.copy(isRunning = false) }
        }
    }

    private suspend fun runStrategy(userMessage: String, type: StrategyType) {
        val (systemPrompt, history) = when (type) {
            StrategyType.Sliding -> {
                // Последние 6 из истории + новое сообщение
                val window = SLIDING_HISTORY.takeLast(5) + ("user" to userMessage)
                SYSTEM to window
            }
            StrategyType.Facts -> {
                // Факты в системе + последние 4 + новое
                val ctx = FACTS_HISTORY + ("user" to userMessage)
                FACTS_SYSTEM to ctx
            }
            StrategyType.Branching -> {
                // Полная история (ветка) + новое
                val full = SLIDING_HISTORY + FACTS_HISTORY + ("user" to userMessage)
                SYSTEM to full
            }
        }

        val messages = history.map { (role, content) -> MessageDto(role, content) }
        var inputTokens = 0
        var outputTokens = 0
        var accumulated = ""

        api.stream(systemPrompt, messages)
            .onEach { chunk ->
                when (chunk) {
                    is StreamChunk.Text -> {
                        accumulated += chunk.value
                        val preview = if (accumulated.length > 120) accumulated.take(120) + "…" else accumulated
                        updateState { state ->
                            when (type) {
                                StrategyType.Sliding -> state.copy(slidingResult = StrategyResult(responsePreview = preview))
                                StrategyType.Facts -> state.copy(factsResult = StrategyResult(responsePreview = preview))
                                StrategyType.Branching -> state.copy(branchingResult = StrategyResult(responsePreview = preview))
                            }
                        }
                    }
                    is StreamChunk.Usage -> {
                        inputTokens = chunk.inputTokens
                        outputTokens = chunk.outputTokens
                    }
                }
            }
            .catch { e ->
                updateState { state ->
                    when (type) {
                        StrategyType.Sliding -> state.copy(
                            slidingState = StrategyState.Error,
                            slidingResult = StrategyResult(errorMessage = e.message)
                        )
                        StrategyType.Facts -> state.copy(
                            factsState = StrategyState.Error,
                            factsResult = StrategyResult(errorMessage = e.message)
                        )
                        StrategyType.Branching -> state.copy(
                            branchingState = StrategyState.Error,
                            branchingResult = StrategyResult(errorMessage = e.message)
                        )
                    }
                }
            }
            .collect {}

        if (accumulated.isNotEmpty()) {
            val preview = if (accumulated.length > 120) accumulated.take(120) + "…" else accumulated
            updateState { state ->
                when (type) {
                    StrategyType.Sliding -> state.copy(
                        slidingState = StrategyState.Done,
                        slidingResult = StrategyResult(inputTokens, outputTokens, preview)
                    )
                    StrategyType.Facts -> state.copy(
                        factsState = StrategyState.Done,
                        factsResult = StrategyResult(inputTokens, outputTokens, preview)
                    )
                    StrategyType.Branching -> state.copy(
                        branchingState = StrategyState.Done,
                        branchingResult = StrategyResult(inputTokens, outputTokens, preview)
                    )
                }
            }
        }
    }
}

private enum class StrategyType { Sliding, Facts, Branching }
