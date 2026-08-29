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
import com.berg.airapp.day15.domain.InvariantConflict
import com.berg.airapp.day15.domain.RejectedTransitionEvent
import com.berg.airapp.day15.domain.TransitionEvent

/**
 * Everything the agent has to tell the user out-of-band: a transition, a refusal, a broken
 * invariant, an unreachable Arbiter.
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

// ── Invariant conflict banner ─────────────────────────────────────────

@Composable
internal fun InvariantConflictBanner(conflict: InvariantConflict, onDismiss: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomEnd = 14.dp, bottomStart = 14.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (conflict.isFinal)
                            "⛔ Инвариант нарушен (повторная попытка не помогла)"
                        else
                            "⚠️ Нарушен инвариант — агент переспрошен",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    conflict.violations.forEach { v ->
                        Text(
                            text  = "• [${v.invariant.key}] ${v.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Закрыть",
                        tint = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.size(14.dp))
                }
            }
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

// ── Transition event banner ───────────────────────────────────────────

@Composable
internal fun TransitionEventBanner(event: TransitionEvent, onDismiss: () -> Unit) {
    val bgColor = if (event.isRollback) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer
    val fgColor = if (event.isRollback) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (event.isRollback) "↩️ Откат: ${stateLabel(event.from)} → ${stateLabel(event.to)}"
                       else "✅ Переход: ${stateLabel(event.from)} → ${stateLabel(event.to)}",
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = fgColor
            )
            if (event.reason.isNotBlank()) {
                Text(text = event.reason, style = MaterialTheme.typography.bodySmall, color = fgColor.copy(alpha = 0.7f))
            }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Закрыть", tint = fgColor, modifier = Modifier.size(16.dp))
        }
    }
}

