package com.berg.airapp.day14.domain

import com.berg.airapp.day14.api.dto.MessageDto
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One captured LLM API call — exactly what went IN and what came OUT.
 *
 * Stored in memory (UiState.callLogs), never in DB.
 * Exported to a .txt file via LogExporter on demand.
 */
data class LlmCallLog(
    val index: Int,
    val timestampMs: Long = System.currentTimeMillis(),
    val phase: String,
    val maxTokens: Int,
    // → IN
    val systemPrompt: String,
    val messages: List<MessageDto>,
    // ← OUT (populated after response completes)
    val rawResponse: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val invariantResults: List<InvariantCheckResult> = emptyList()
)

data class InvariantCheckResult(
    val key: String,
    val pass: Boolean,
    val reason: String = ""   // populated only on FAIL
)

// ── Formatter ─────────────────────────────────────────────────────────

object LogExporter {

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val fileFmt = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.getDefault())

    fun format(logs: List<LlmCallLog>): String = buildString {
        appendLine("# LLM CALL LOG")
        appendLine("# Вызовов: ${logs.size}  |  Сгенерировано: ${timeFmt.format(Date())}")
        appendLine()

        logs.forEach { log ->
            appendLine("════════════════════════════════════════")
            appendLine("ВЫЗОВ #${log.index}  |  ${log.phase}  |  ${timeFmt.format(Date(log.timestampMs))}  |  max_tokens=${log.maxTokens}")
            appendLine("════════════════════════════════════════")
            appendLine()

            // ── IN: SYSTEM ──────────────────────────────────────────
            appendLine("→ IN: SYSTEM")
            appendLine("─".repeat(40))
            appendLine(log.systemPrompt)
            appendLine()

            // ── IN: MESSAGES ────────────────────────────────────────
            appendLine("→ IN: MESSAGES [${log.messages.size}]")
            appendLine("─".repeat(40))
            if (log.messages.isEmpty()) {
                appendLine("(пусто)")
            } else {
                log.messages.forEach { msg ->
                    appendLine("[${msg.role}] ${msg.content}")
                }
            }
            appendLine()

            // ── OUT: RESPONSE ────────────────────────────────────────
            if (log.rawResponse.isNotEmpty()) {
                appendLine("← OUT: RESPONSE (raw, с тегами)  📥${log.inputTokens} 📤${log.outputTokens}")
                appendLine("─".repeat(40))
                appendLine(log.rawResponse)
                appendLine()
            }

            // ── OUT: INVARIANT CHECK ─────────────────────────────────
            if (log.invariantResults.isNotEmpty()) {
                appendLine("← OUT: INVARIANT CHECK")
                appendLine("─".repeat(40))
                log.invariantResults.forEach { result ->
                    if (result.pass) {
                        appendLine("✅ ${result.key} — PASS")
                    } else {
                        appendLine("❌ ${result.key} — FAIL: ${result.reason}")
                    }
                }
                appendLine()
            }
        }
    }

    fun fileName(): String = "llm_log_${fileFmt.format(Date())}.txt"
}
