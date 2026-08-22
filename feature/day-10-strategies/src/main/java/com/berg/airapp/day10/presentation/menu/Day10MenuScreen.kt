package com.berg.airapp.day10.presentation.menu

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Day10MenuScreen(
    onSliding: () -> Unit,
    onFacts: () -> Unit,
    onBranching: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("День 10 — Стратегии контекста") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "Три подхода к управлению контекстом LLM",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 32.dp)
            )

            StrategyCard(
                emoji = "🪟",
                title = "Sliding Window",
                description = "Скользящее окно — только последние 6 сообщений отправляются в модель. Старые сообщения показываются блёкло.",
                onClick = onSliding
            )

            Spacer(Modifier.height(16.dp))

            StrategyCard(
                emoji = "📌",
                title = "Sticky Facts",
                description = "Ключевые факты извлекаются из диалога и добавляются в system prompt. Контекст остаётся небольшим, но важное не теряется.",
                onClick = onFacts
            )

            Spacer(Modifier.height(16.dp))

            StrategyCard(
                emoji = "🌿",
                title = "Branching",
                description = "Создавай ветки от любой точки разговора. Каждая ветка — самостоятельный контекст. Исследуй альтернативные варианты!",
                onClick = onBranching
            )

        }
    }
}

@Composable
private fun StrategyCard(
    emoji: String,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(emoji, style = MaterialTheme.typography.displaySmall)
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
