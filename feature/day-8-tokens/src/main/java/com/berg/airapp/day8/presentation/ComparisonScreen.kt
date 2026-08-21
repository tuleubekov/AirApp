package com.berg.airapp.day8.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.koin.androidx.compose.koinViewModel
import java.util.Locale

@Composable
fun TokensComparisonScreen(
    onBack: () -> Unit,
    viewModel: ComparisonViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    ComparisonScreenContent(
        uiState = uiState,
        onRunShort = viewModel::runShort,
        onRunLong = viewModel::runLong,
        onRunOverflow = viewModel::runOverflow,
        onBack = onBack
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComparisonScreenContent(
    uiState: ComparisonUiState,
    onRunShort: () -> Unit,
    onRunLong: () -> Unit,
    onRunOverflow: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Сравнение сценариев") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(4.dp))

            ScenarioCard(
                emoji = "📝",
                title = "Короткий диалог",
                description = "1 сообщение. Минимальный контекст — платим только за текущий запрос.",
                buttonText = "Запустить",
                state = uiState.shortState,
                result = uiState.shortResult,
                onRun = onRunShort
            )

            ScenarioCard(
                emoji = "📚",
                title = "Длинный диалог",
                description = "19 накопленных сообщений. При каждом запросе отправляется вся история — входящие токены растут.",
                buttonText = "Запустить",
                state = uiState.longState,
                result = uiState.longResult,
                onRun = onRunLong
            )

            ScenarioCard(
                emoji = "💥",
                title = "Превышение лимита",
                description = "Контекст намеренно раздут до ~1M токенов. Лимит Claude Haiku — 200k. Ожидаем ошибку API.",
                buttonText = "Запустить",
                state = uiState.overflowState,
                result = uiState.overflowResult,
                isOverflow = true,
                onRun = onRunOverflow
            )

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ScenarioCard(
    emoji: String,
    title: String,
    description: String,
    buttonText: String,
    state: ScenarioState,
    result: ScenarioResult?,
    onRun: () -> Unit,
    isOverflow: Boolean = false
) {
    val isError = state == ScenarioState.Error
    val containerColor = when {
        isError -> MaterialTheme.colorScheme.errorContainer
        state == ScenarioState.Success && isOverflow -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = emoji, style = MaterialTheme.typography.headlineMedium)
                Text(text = title, style = MaterialTheme.typography.titleMedium)
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onRun,
                enabled = state != ScenarioState.Loading,
                modifier = Modifier.fillMaxWidth(),
                colors = if (isOverflow) ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                ) else ButtonDefaults.buttonColors()
            ) {
                if (state == ScenarioState.Loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text(buttonText)
                }
            }

            // Результат
            if (state == ScenarioState.Success && result != null) {
                Spacer(modifier = Modifier.height(12.dp))
                if (result.errorMessage != null) {
                    ResultError(error = result.errorMessage)
                } else {
                    ResultSuccess(result = result)
                }
            }

            if (state == ScenarioState.Error && result?.errorMessage != null) {
                Spacer(modifier = Modifier.height(12.dp))
                ResultError(error = result.errorMessage)
            }
        }
    }
}

@Composable
private fun ResultSuccess(result: ScenarioResult) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TokenStat(label = "📥 Вход", value = "${result.inputTokens}")
            TokenStat(label = "📤 Выход", value = "${result.outputTokens}")
            TokenStat(label = "∑ Всего", value = "${result.totalTokens}")
        }
        Text(
            text = "💰 ${formatComparisonCost(result.inputTokens, result.outputTokens)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        if (result.responsePreview.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "«${result.responsePreview}»",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Default,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun ResultError(error: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp)
    ) {
        Column {
            Text(
                text = "❌ Ошибка API",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = error.take(200),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

@Composable
private fun TokenStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// Haiku: $0.80 / $4.00 per 1M tokens
private fun formatComparisonCost(inputTokens: Int, outputTokens: Int): String {
    val cost = (inputTokens * 0.80 + outputTokens * 4.00) / 1_000_000.0
    return when {
        cost < 0.000001 -> "< \$0.000001"
        cost < 0.01 -> String.format(Locale.US, "\$%.6f", cost)
        else -> String.format(Locale.US, "\$%.4f", cost)
    }
}
