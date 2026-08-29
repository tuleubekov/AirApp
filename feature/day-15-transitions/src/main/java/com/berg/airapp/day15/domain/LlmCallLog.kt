package com.berg.airapp.day15.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LlmCallLog(
    val index: Int,
    val timestampMs: Long = System.currentTimeMillis(),
    val phase: String,
    val maxTokens: Int,
    val systemPrompt: String,
    val messages: List<LoggedMessage>,
    val rawResponse: String = "",
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val invariantResults: List<InvariantCheckResult> = emptyList(),
    /**
     * Transport/parse failure for this call, if any.
     *
     * Without it a failed Arbiter call was indistinguishable from a silent one in the export:
     * an empty rawResponse, no error, nothing to post-mortem.
     */
    val error: String = ""
)

/** What was actually sent, kept independent of the transport DTO. */
data class LoggedMessage(val role: String, val content: String)

data class InvariantCheckResult(
    val key: String,
    val pass: Boolean,
    val reason: String = ""
)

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

            appendLine("→ IN: SYSTEM")
            appendLine("─".repeat(40))
            appendLine(log.systemPrompt)
            appendLine()

            appendLine("→ IN: MESSAGES [${log.messages.size}]")
            appendLine("─".repeat(40))
            if (log.messages.isEmpty()) appendLine("(пусто)")
            else log.messages.forEach { msg -> appendLine("[${msg.role}] ${msg.content}") }
            appendLine()

            if (log.rawResponse.isNotEmpty()) {
                appendLine("← OUT: RESPONSE (raw)  📥${log.inputTokens} 📤${log.outputTokens}")
                appendLine("─".repeat(40))
                appendLine(log.rawResponse)
                appendLine()
            }

            if (log.error.isNotEmpty()) {
                appendLine("← OUT: ERROR")
                appendLine("─".repeat(40))
                appendLine("❌ ${log.error}")
                appendLine()
            }

            if (log.invariantResults.isNotEmpty()) {
                appendLine("← OUT: INVARIANT CHECK")
                appendLine("─".repeat(40))
                log.invariantResults.forEach { result ->
                    if (result.pass) appendLine("✅ ${result.key} — PASS")
                    else appendLine("❌ ${result.key} — FAIL: ${result.reason}")
                }
                appendLine()
            }
        }
    }

    fun fileName(): String = "llm_log_${fileFmt.format(Date())}.txt"
}
