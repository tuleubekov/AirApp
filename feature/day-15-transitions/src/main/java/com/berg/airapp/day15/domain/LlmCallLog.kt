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
    /** Names of the tools this turn was allowed to call — the phase's control surface. */
    val offeredTools: List<String> = emptyList(),
    val rawResponse: String = "",
    /**
     * The control signals this response carried.
     *
     * Recorded separately because they no longer appear in [rawResponse]: a tool call arrives in
     * its own content block, so an export that showed only the prose would not say why the task
     * moved. Under the tag protocol the signal was inside the text and came along for free.
     */
    val toolCalls: List<LoggedToolCall> = emptyList(),
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    /**
     * Turns the phase's window budget removed before sending.
     *
     * Zero on a normal run — the ceiling is not meant to fire. When it is not zero, the model
     * answered without seeing part of its own phase, and that is precisely the kind of thing this
     * module refuses to do quietly.
     */
    val droppedMessages: Int = 0,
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

/**
 * One control signal, as it came off the wire.
 *
 * [input] is kept raw rather than decoded so the export shows what the model actually sent —
 * including a call the protocol could not read, which is the case most worth post-morteming.
 */
data class LoggedToolCall(val name: String, val input: String)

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
        // The totals are the point of the export now, not a footnote: this file is what a
        // before/after measurement is read from, and a number the reader has to add up by hand
        // is a number they will get wrong.
        appendLine("# Токенов: 📥${logs.sumOf { it.inputTokens }}  📤${logs.sumOf { it.outputTokens }}")
        appendLine()

        logs.forEach { log ->
            appendLine("════════════════════════════════════════")
            // Usage lives in the header, not next to the response: a call that failed or came
            // back empty was still billed, and printing it only alongside a non-empty response
            // hid exactly the calls worth post-morteming.
            appendLine(
                "ВЫЗОВ #${log.index}  |  ${log.phase}  |  ${timeFmt.format(Date(log.timestampMs))}  |  " +
                "max_tokens=${log.maxTokens}  |  📥${log.inputTokens} 📤${log.outputTokens}"
            )
            appendLine("════════════════════════════════════════")
            appendLine()

            appendLine("→ IN: SYSTEM")
            appendLine("─".repeat(40))
            appendLine(log.systemPrompt)
            appendLine()

            appendLine(
                "→ IN: MESSAGES [${log.messages.size}]" +
                    if (log.droppedMessages > 0) "  ⚠️ бюджет окна срезал ещё ${log.droppedMessages}" else ""
            )
            appendLine("─".repeat(40))
            if (log.messages.isEmpty()) appendLine("(пусто)")
            else log.messages.forEach { msg -> appendLine("[${msg.role}] ${msg.content}") }
            appendLine()

            if (log.offeredTools.isNotEmpty()) {
                appendLine("→ IN: TOOLS [${log.offeredTools.size}]")
                appendLine("─".repeat(40))
                appendLine(log.offeredTools.joinToString(", "))
                appendLine()
            }

            if (log.rawResponse.isNotEmpty()) {
                appendLine("← OUT: RESPONSE (raw)")
                appendLine("─".repeat(40))
                appendLine(log.rawResponse)
                appendLine()
            }

            if (log.toolCalls.isNotEmpty()) {
                appendLine("← OUT: TOOL CALLS [${log.toolCalls.size}]")
                appendLine("─".repeat(40))
                log.toolCalls.forEach { call -> appendLine("🔧 ${call.name} ${call.input}") }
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
