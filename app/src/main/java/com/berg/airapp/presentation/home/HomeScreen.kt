package com.berg.airapp.presentation.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.berg.airapp.core.ui.theme.AirAppTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenChat: () -> Unit,
    onOpenComparison: () -> Unit,
    onOpenReasoning: () -> Unit,
    onOpenTemperature: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenAgent: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenTokens: () -> Unit,
    onOpenContext: () -> Unit,
    onOpenStrategies: () -> Unit,
    onOpenMemory11: () -> Unit,
    onOpenPersona: () -> Unit,
    onOpenStateful: () -> Unit,
    onOpenInvariants: () -> Unit,
    onOpenTransitions: () -> Unit
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("AirApp") }) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Привет!",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = "Выбери режим работы",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onOpenChat,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Чат")
            }
            OutlinedButton(
                onClick = onOpenComparison,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 2: Формат ответа")
            }
            OutlinedButton(
                onClick = onOpenReasoning,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 3: Способы рассуждения")
            }
            OutlinedButton(
                onClick = onOpenTemperature,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 4: Температура")
            }
            OutlinedButton(
                onClick = onOpenModels,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 5: Версии моделей")
            }
            OutlinedButton(
                onClick = onOpenAgent,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 6: Первый агент")
            }
            OutlinedButton(
                onClick = onOpenMemory,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 7: Агент с памятью")
            }
            OutlinedButton(
                onClick = onOpenTokens,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 8: Работа с токенами")
            }
            OutlinedButton(
                onClick = onOpenContext,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 9: Сжатие контекста")
            }
            OutlinedButton(
                onClick = onOpenStrategies,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 10: Стратегии контекста")
            }
            OutlinedButton(
                onClick = onOpenMemory11,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 11: Модель памяти")
            }
            OutlinedButton(
                onClick = onOpenPersona,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 12: Персонализация")
            }
            OutlinedButton(
                onClick = onOpenStateful,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 13: Stateful Agent")
            }
            OutlinedButton(
                onClick = onOpenInvariants,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 14: Инварианты")
            }
            OutlinedButton(
                onClick = onOpenTransitions,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 15: Переходы состояний")
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    AirAppTheme {
        HomeScreen(
            onOpenChat = {},
            onOpenComparison = {},
            onOpenReasoning = {},
            onOpenTemperature = {},
            onOpenModels = {},
            onOpenAgent = {},
            onOpenMemory = {},
            onOpenTokens = {},
            onOpenContext = {},
            onOpenStrategies = {},
            onOpenMemory11 = {},
            onOpenPersona = {},
            onOpenStateful = {},
            onOpenInvariants = {},
            onOpenTransitions = {}
        )
    }
}
