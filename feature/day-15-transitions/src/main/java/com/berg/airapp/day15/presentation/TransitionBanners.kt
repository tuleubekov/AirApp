package com.berg.airapp.day15.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.berg.airapp.day15.domain.ArbiterUnavailable
import com.berg.airapp.day15.domain.RejectedTransitionEvent

/**
 * Everything the agent has to tell the user out-of-band: a refusal, an unreachable Arbiter.
 *
 * A broken invariant is deliberately not here — it is a message in the chat, under the answer
 * that broke the rule, because that is where the user is looking.
 *
 * They all render at the bottom of the list, where the viewport is pinned — rendered above the
 * conversation they sat off-screen, which made "a refusal is never silent" untrue in practice.
 */

// ── Arbiter checking banner ───────────────────────────────────────────

@Composable
internal fun ArbiterCheckingBanner() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CircularProgressIndicator(
            modifier    = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color       = MaterialTheme.colorScheme.onSecondaryContainer
        )
        Text(
            text  = "🤖 Арбитр проверяет план...",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

// ── Arbiter unavailable banner ────────────────────────────────────────
//
// A transport failure is not a plan-quality rejection: the plan is untouched and the
// user gets a retry instead of being told to "уточнить детали" for a plan nobody read.

@Composable
internal fun ArbiterUnavailableBanner(
    unavailable: ArbiterUnavailable,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    retryEnabled: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "⚠️ Арбитр недоступен",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text  = "${unavailable.cause}. План сохранён — можно повторить проверку.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
            )
        }
        TextButton(
            onClick = onRetry,
            enabled = retryEnabled,
            colors  = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)
        ) { Text("Повторить") }
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Закрыть",
                tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(16.dp))
        }
    }
}

// ── Rejected transition banner ────────────────────────────────────────

@Composable
internal fun RejectedTransitionBanner(rejected: RejectedTransitionEvent, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "⛔ Переход заблокирован: ${stateLabel(rejected.from)} → ${stateLabel(rejected.attempted)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text  = rejected.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
            )
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Закрыть",
                tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(16.dp))
        }
    }
}

// ── Plan ready hint ───────────────────────────────────────────────────

@Composable
internal fun PlanReadyHint() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("✅", style = MaterialTheme.typography.bodyMedium)
        Column {
            Text(
                "План готов",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                "Напишите «продолжаем» для перехода к выполнению",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
            )
        }
    }
}

