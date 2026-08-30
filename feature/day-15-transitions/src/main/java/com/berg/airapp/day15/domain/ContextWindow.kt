package com.berg.airapp.day15.domain

/**
 * What the model is shown of the conversation.
 *
 * A rule, so it lives here rather than in the agent loop: which turns a phase gets to see is as
 * much a property of the design as which tools it is offered, and until now it was three lines
 * inside a private method that no test could reach.
 *
 * **Why a count was not enough.** The window was `takeLast(10)` and nothing else. But a message is
 * not a unit of size: one is "продолжаем" and the next is an executor's answer against a budget of
 * 8192. The same ten messages are somewhere between 200 and 80 000 tokens, so the limit limited
 * nothing predictable — in a run whose executor writes code, VALIDATION was spending upwards of
 * 40 000 input tokens to produce 900.
 *
 * **This is a ceiling, not a saving.** On a normal run it never fires, and it is not supposed to:
 * the count already keeps the window at a plateau. It exists for the tail, where the same ten
 * messages are eight times larger, and its job is to make the worst case a number somebody chose
 * rather than a number that happens to fall out of how verbose the model felt.
 */
object ContextWindow {

    /** How many messages a phase sees at most. The ceiling below applies on top of this. */
    const val SIZE = 10

    /**
     * Cyrillic runs about 2.6 characters per token. Two is the generous side of that, on purpose:
     * over-counting an unmeasured message costs a little context, under-counting is the thing the
     * ceiling exists to prevent.
     */
    private const val CHARS_PER_TOKEN = 2

    /**
     * The input ceiling per phase, in tokens.
     *
     * Chosen to sit above a normal run and below the tail: with an executor writing ~1500 tokens a
     * step, EXECUTION's window comes to ~7 650 and VALIDATION's to ~8 750, so neither is touched.
     * With an executor filling its 8192-token budget they would be 41 110 and 42 210, and both are
     * cut to roughly a third.
     *
     * The output budget is [com.berg.airapp.day15.domain.prompt.TransitionPrompts.maxTokensFor];
     * this is its input counterpart, and the two are worth reading together.
     */
    fun budgetFor(state: TaskState): Int = when (state) {
        TaskState.PLANNING   -> 4_000
        TaskState.EXECUTION  -> 12_000
        // Двойное окно: валидация видит и работу, и собственную переписку.
        TaskState.VALIDATION -> 16_000
        TaskState.DONE       -> 2_000
        TaskState.IDLE       -> 2_000
    }

    /** The window, and how much of it the ceiling had to remove — a trim is never silent. */
    data class Selection(val messages: List<ChatMessage>, val dropped: Int)

    /**
     * Picks the turns [state] is allowed to see: by phase, then by count, then by budget.
     *
     * VALIDATION reviews work it did not do, so it gets both its own turns and the executor's.
     */
    fun select(all: List<ChatMessage>, state: TaskState): Selection {
        val byPhase = when (state) {
            TaskState.VALIDATION ->
                all.phase(TaskState.EXECUTION) + all.phase(TaskState.VALIDATION)
            else -> all.phase(state)
        }
        val kept = byPhase.withinBudget(budgetFor(state))
        return Selection(kept, dropped = byPhase.size - kept.size)
    }

    private fun List<ChatMessage>.phase(state: TaskState) =
        filter { it.phase == state.name }.takeLast(SIZE)

    /**
     * Drops from the front until the rest fits.
     *
     * The newest message is always kept, even when it alone is over budget: the API rejects an
     * empty message list, and a step whose own output is too large to resend is still the step the
     * model has to continue from. Trimming the oldest first is the same direction [SIZE] already
     * trims in — newest content wins, and for VALIDATION that means the freshest work survives.
     */
    private fun List<ChatMessage>.withinBudget(budget: Int): List<ChatMessage> {
        if (isEmpty()) return this
        var used = 0
        val kept = ArrayDeque<ChatMessage>()
        for (message in asReversed()) {
            val size = message.approxTokens
            if (kept.isNotEmpty() && used + size > budget) break
            kept.addFirst(message)
            used += size
        }
        return kept
    }

    /**
     * This message's size in tokens.
     *
     * Exact for an assistant turn — the API reported it and [ChatMessage.outputTokens] stored it,
     * which is why no `count_tokens` round-trip is needed here. Estimated for everything else: the
     * user's own messages and the ones the app writes were never measured, and they are short
     * enough that the estimate cannot move a four-figure budget.
     */
    private val ChatMessage.approxTokens: Int
        get() = outputTokens.takeIf { it > 0 } ?: (content.length / CHARS_PER_TOKEN + 1)
}
