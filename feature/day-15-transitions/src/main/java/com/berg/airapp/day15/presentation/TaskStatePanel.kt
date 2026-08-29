package com.berg.airapp.day15.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.berg.airapp.day15.domain.TaskData
import com.berg.airapp.day15.domain.TaskState
import kotlinx.coroutines.flow.filter

/**
 * The phase breadcrumb, the step counter and the context sheet's sections.
 *
 * Split out of TransitionScreen: one 900-line file made the screen's own structure — what it
 * renders, in what order, under which condition — hard to see past the widgets it renders with.
 */

// ── Compact state panel ───────────────────────────────────────────────

@Composable
internal fun CompactStatePanel(
    task: TaskData,
    isExtracting: Boolean,
    profileCount: Int,
    workingCount: Int,
    invariantCount: Int,
    onContextTap: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // State breadcrumb
            TaskState.entries
                .filter { it != TaskState.IDLE }
                .forEach { s ->
                    StateBadge(
                        label    = stateLabel(s),
                        isActive = s == task.state,
                        isPast   = s.ordinal < task.state.ordinal
                    )
                    if (s != TaskState.DONE) {
                        Text("›", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline)
                    }
                }

            // Separator
            Text("·", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline)

            // Context indicators
            Surface(
                shape    = RoundedCornerShape(20.dp),
                color    = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clickable(onClick = onContextTap)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (invariantCount > 0) {
                        Text(
                            "⛔$invariantCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        "👤$profileCount  📋$workingCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (task.state == TaskState.EXECUTION && task.total > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    // On a rework pass every step is already done and `current` is empty, so the
                    // step counter would read "Шаг 5/5: " next to a full progress bar while the
                    // work is being redone.
                    if (task.reworkNote.isNotBlank()) "Доработка по замечаниям валидации"
                    else "Шаг ${task.step}/${task.total}: ${task.current}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
                if (isExtracting) {
                    CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
                }
            }
            if (task.reworkNote.isNotBlank()) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(
                    progress = { task.step.toFloat() / task.total },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else if (isExtracting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

// ── Sheet section ─────────────────────────────────────────────────────

@Composable
internal fun SheetSection(
    emoji: String,
    title: String,
    count: Int,
    emptyHint: String,
    containerColor: androidx.compose.ui.graphics.Color,
    onContainerColor: androidx.compose.ui.graphics.Color,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors   = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                "$emoji $title ($count)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = onContainerColor
            )
            if (count == 0) {
                Spacer(Modifier.height(4.dp))
                Text(emptyHint, style = MaterialTheme.typography.bodySmall,
                    color = onContainerColor.copy(alpha = 0.6f))
            } else {
                Spacer(Modifier.height(6.dp))
                content()
            }
        }
    }
}

// ── State badge ───────────────────────────────────────────────────────

@Composable
internal fun StateBadge(label: String, isActive: Boolean, isPast: Boolean) {
    val bg = when { isActive -> MaterialTheme.colorScheme.primary; isPast -> MaterialTheme.colorScheme.primaryContainer; else -> MaterialTheme.colorScheme.surfaceVariant }
    val fg = when { isActive -> MaterialTheme.colorScheme.onPrimary; isPast -> MaterialTheme.colorScheme.onPrimaryContainer; else -> MaterialTheme.colorScheme.onSurfaceVariant }
    Surface(shape = RoundedCornerShape(10.dp), color = bg) {
        Text(
            text = label, style = MaterialTheme.typography.labelSmall,
            color = fg, fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

internal fun stateLabel(state: TaskState) = when (state) {
    TaskState.PLANNING   -> "Планирование"
    TaskState.EXECUTION  -> "Выполнение"
    TaskState.VALIDATION -> "Валидация"
    TaskState.DONE       -> "Готово"
    TaskState.IDLE       -> ""
}

