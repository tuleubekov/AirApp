package com.berg.airapp.day10.presentation.comparison

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StrategyComparisonScreen(
    onBack: () -> Unit,
    viewModel: StrategyComparisonViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Сравнение стратегий") },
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "Одинаковый промпт — три стратегии управления контекстом. Смотри разницу в токенах.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = state.prompt,
                onValueChange = viewModel::onPromptChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Промпт") },
                maxLines = 3
            )

            Button(
                onClick = viewModel::runComparison,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isRunning && state.prompt.isNotBlank()
            ) {
                if (state.isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("▶ Запустить все три")
                }
            }

            StrategyCard(
                emoji = "🪟",
                title = "Sliding Window",
                subtitle = "Контекст: последние 6 сообщений",
                state = state.slidingState,
                result = state.slidingResult,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                onColor = MaterialTheme.colorScheme.onPrimaryContainer
            )

            StrategyCard(
                emoji = "📌",
                title = "Sticky Facts",
                subtitle = "Контекст: факты в системе + последние 4",
                state = state.factsState,
                result = state.factsResult,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                onColor = MaterialTheme.colorScheme.onSecondaryContainer
            )

            StrategyCard(
                emoji = "🌿",
                title = "Branching",
                subtitle = "Контекст: полная история ветки",
                state = state.branchingState,
                result = state.branchingResult,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                onColor = MaterialTheme.colorScheme.onTertiaryContainer
            )

            if (state.allDone) {
                TokenSummary(state)
            }
        }
    }
}

@Composable
private fun StrategyCard(
    emoji: String,
    title: String,
    subtitle: String,
    state: StrategyState,
    result: StrategyResult?,
    containerColor: androidx.compose.ui.graphics.Color,
    onColor: androidx.compose.ui.graphics.Color
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("$emoji $title", style = MaterialTheme.typography.titleSmall, color = onColor)
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = onColor.copy(alpha = 0.7f))
                }
                when (state) {
                    StrategyState.Loading -> CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = onColor
                    )
                    StrategyState.Done -> Text("✓", color = onColor, fontWeight = FontWeight.Bold)
                    StrategyState.Error -> Text("✗", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                    StrategyState.Idle -> {}
                }
            }

            if (result != null) {
                Spacer(Modifier.height(8.dp))

                if (result.errorMessage != null) {
                    Text(
                        result.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    if (result.responsePreview.isNotEmpty()) {
                        Text(
                            result.responsePreview,
                            style = MaterialTheme.typography.bodySmall,
                            color = onColor.copy(alpha = 0.85f)
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    if (state == StrategyState.Done) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(
                                "📥 ${result.inputTokens}",
                                style = MaterialTheme.typography.labelMedium,
                                color = onColor,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "📤 ${result.outputTokens}",
                                style = MaterialTheme.typography.labelMedium,
                                color = onColor,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "∑ ${result.inputTokens + result.outputTokens}",
                                style = MaterialTheme.typography.labelMedium,
                                color = onColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TokenSummary(state: StrategyComparisonUiState) {
    val sliding = state.slidingResult?.inputTokens ?: 0
    val facts = state.factsResult?.inputTokens ?: 0
    val branching = state.branchingResult?.inputTokens ?: 0
    val min = minOf(sliding, facts, branching)
    val max = maxOf(sliding, facts, branching)
    val savings = if (max > 0) ((max - min) * 100 / max) else 0

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                "📊 Итог: разница в input-токенах",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Наиболее экономный: ${savings}% меньше токенов чем самый затратный",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "🪟 Sliding: $sliding  📌 Facts: $facts  🌿 Branch: $branching",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
