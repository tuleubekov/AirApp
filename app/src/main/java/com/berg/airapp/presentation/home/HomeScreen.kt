package com.berg.airapp.presentation.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
    onOpenStrategies: () -> Unit
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("AirApp") }) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Привет!",
                style = MaterialTheme.typography.headlineMedium
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Выбери режим работы",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(40.dp))
            Button(
                onClick = onOpenChat,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Чат")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenComparison,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 2: Формат ответа")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenReasoning,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 3: Способы рассуждения")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenTemperature,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 4: Температура")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenModels,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 5: Версии моделей")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenAgent,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 6: Первый агент")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenMemory,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 7: Агент с памятью")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenTokens,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 8: Работа с токенами")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenContext,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 9: Сжатие контекста")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenStrategies,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("День 10: Стратегии контекста")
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
            onOpenStrategies = {}
        )
    }
}
