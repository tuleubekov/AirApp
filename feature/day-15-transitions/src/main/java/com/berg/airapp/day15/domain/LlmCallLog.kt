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
    /** The tools this turn was allowed to call — the phase's control surface, in full. */
    val offeredTools: List<LoggedTool> = emptyList(),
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
) {
    /** Characters of the conversation this call carried. */
    val messageChars: Int get() = messages.sumOf { it.content.length }

    /** Characters of the `tools` field, in the compact form the request actually sends. */
    val toolChars: Int get() = offeredTools.sumOf { it.chars }

    /**
     * Everything the export shows of this request, in characters.
     *
     * Compared against [inputTokens] it is the one number that would have caught the module's
     * biggest measurement error: the parts of a request the log did not print were paid for all
     * the same, and nothing in the file said so.
     */
    val visibleChars: Int get() = systemPrompt.length + messageChars + toolChars
}

/** What was actually sent, kept independent of the transport DTO. */
data class LoggedMessage(val role: String, val content: String)

/**
 * One tool declaration, as it went into the request body's `tools` field.
 *
 * The log used to keep only the name. That looked complete — the export had a TOOLS section and
 * it listed four of them — while omitting the largest thing in the request: measured against a
 * live key, four tool declarations were 4 323 of a 4 952-token call, seven times the system
 * prompt they sat next to. Three optimisation stages were planned on an estimate of that number
 * because the instrument showed the cheap half of the request in full and the expensive half as
 * four words.
 *
 * [json] is pretty-printed for reading; [chars] is the length of the compact form the request
 * actually carries, which is the number that costs money.
 */
data class LoggedTool(val name: String, val json: String, val chars: Int)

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

    /**
     * The tool declarations, printed once for the whole file.
     *
     * Once rather than per call on purpose: a phase offers the same set on every turn, and
     * repeating two thousand characters twenty times would bury the log in the very text it is
     * meant to expose. Each call below names its set and gives its size; the text lives here.
     */
    private fun StringBuilder.appendCatalogue(logs: List<LlmCallLog>) {
        val catalogue = logs.flatMap { it.offeredTools }.distinctBy { it.name }
        if (catalogue.isEmpty()) return
        appendLine("════════════════════════════════════════")
        appendLine("КАТАЛОГ ИНСТРУМЕНТОВ [${catalogue.size}]  |  ${catalogue.sumOf { it.chars }} симв.")
        appendLine("════════════════════════════════════════")
        appendLine("Уходит в поле \"tools\" тела запроса целиком, в каждом вызове, где набор не пуст.")
        appendLine("API не хранит состояние между запросами, поэтому определения отправляются")
        appendLine("заново каждый раз. По токенам это самая дорогая часть запроса.")
        appendLine()
        catalogue.forEach { tool ->
            appendLine("── ${tool.name} · ${tool.chars} симв. ${"─".repeat(28)}")
            appendLine(tool.json)
            appendLine()
        }
    }

    fun format(logs: List<LlmCallLog>): String = buildString {
        appendLine("# LLM CALL LOG")
        appendLine("# Вызовов: ${logs.size}  |  Сгенерировано: ${timeFmt.format(Date())}")
        // The totals are the point of the export now, not a footnote: this file is what a
        // before/after measurement is read from, and a number the reader has to add up by hand
        // is a number they will get wrong.
        appendLine("# Токенов: 📥${logs.sumOf { it.inputTokens }}  📤${logs.sumOf { it.outputTokens }}")
        appendLine()

        appendCatalogue(logs)

        logs.forEach { log ->
            appendLine("════════════════════════════════════════")
            // Usage lives in the header, not next to the response: a call that failed or came
            // back empty was still billed, and printing it only alongside a non-empty response
            // hid exactly the calls worth post-morteming.
            appendLine(
                "ВЫЗОВ #${log.index}  |  ${log.phase}  |  ${timeFmt.format(Date(log.timestampMs))}  |  " +
                "max_tokens=${log.maxTokens}  |  📥${log.inputTokens} 📤${log.outputTokens}"
            )
            // The reconciliation line. Every section the file prints is counted here, so a ratio
            // far below the ~2.4 characters-per-token that Russian prose runs at means part of
            // the request costs more per character than its text does — which is precisely what
            // this export hid for as long as tool declarations were four names.
            if (log.inputTokens > 0) {
                appendLine(
                    "  сверка: ${log.visibleChars} симв. видимого входа → " +
                    "%.2f симв./токен".format(log.visibleChars.toDouble() / log.inputTokens) +
                    "   (русская проза ≈ 2.4)"
                )
            }
            appendLine("════════════════════════════════════════")
            appendLine()

            appendLine("→ IN: SYSTEM · ${log.systemPrompt.length} симв.")
            appendLine("─".repeat(40))
            appendLine(log.systemPrompt)
            appendLine()

            appendLine(
                "→ IN: MESSAGES [${log.messages.size}] · ${log.messageChars} симв." +
                    if (log.droppedMessages > 0) "  ⚠️ бюджет окна срезал ещё ${log.droppedMessages}" else ""
            )
            appendLine("─".repeat(40))
            if (log.messages.isEmpty()) appendLine("(пусто)")
            else log.messages.forEach { msg -> appendLine("[${msg.role}] ${msg.content}") }
            appendLine()

            if (log.offeredTools.isNotEmpty()) {
                appendLine("→ IN: TOOLS [${log.offeredTools.size}] · ${log.toolChars} симв. — определения в КАТАЛОГЕ выше")
                appendLine("─".repeat(40))
                appendLine(log.offeredTools.joinToString(", ") { it.name })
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
