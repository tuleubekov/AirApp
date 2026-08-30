package com.berg.airapp.day15.agent

import com.berg.airapp.day15.domain.InvariantCheckResult
import com.berg.airapp.day15.domain.LlmCallLog

/**
 * Keeps the transcript of every LLM call made this session.
 *
 * It used to live in the UI state, where it existed only to be formatted on demand and to carry
 * pass/fail badges — while every state update copied a list holding the full text of every prompt
 * and response. The screen only ever needed the count, which is all that stays in the state now.
 */
class CallLogRecorder {
    private val logs = mutableListOf<LlmCallLog>()

    /** Next call's 1-based index. The recorder owns the numbering. */
    fun nextIndex(): Int = logs.size + 1

    fun record(log: LlmCallLog) { logs += log }

    /** Attaches the code-check outcome to an already recorded call. */
    fun attachInvariantResults(index: Int, results: List<InvariantCheckResult>) {
        val at = logs.indexOfFirst { it.index == index }
        if (at >= 0) logs[at] = logs[at].copy(invariantResults = results)
    }

    fun snapshot(): List<LlmCallLog> = logs.toList()

    fun clear() = logs.clear()

    val count: Int get() = logs.size

    /**
     * What this session has cost, over **every** recorded call.
     *
     * Lives here rather than being summed from the chat messages, which is where the screen used
     * to get it: the Arbiter and the memory extractor produce no message, so a total taken from
     * the bubbles was structurally incapable of seeing them.
     */
    val inputTokens: Int get() = logs.sumOf { it.inputTokens }

    val outputTokens: Int get() = logs.sumOf { it.outputTokens }
}
