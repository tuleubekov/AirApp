package com.berg.airapp.day15.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The window rule, tested directly.
 *
 * It used to be three lines inside a private method of the agent loop, reachable only by driving
 * a whole scripted run — which is why the property that mattered, "ten messages is not a size",
 * had no test at all and the tail case was found by reading the code.
 */
class ContextWindowTest {

    private fun assistant(tokens: Int, phase: TaskState, text: String = "ответ") =
        ChatMessage(role = "assistant", content = text, phase = phase.name, outputTokens = tokens)

    private fun user(text: String, phase: TaskState) =
        ChatMessage(role = "user", content = text, phase = phase.name)

    // ── The count ─────────────────────────────────────────────────────

    @Test
    fun `a phase sees only its own turns`() {
        val all = listOf(
            assistant(10, TaskState.PLANNING, "план"),
            assistant(10, TaskState.EXECUTION, "работа")
        )
        val planning = ContextWindow.select(all, TaskState.PLANNING).messages
        assertEquals(listOf("план"), planning.map { it.content })
    }

    @Test
    fun `validation reviews work it did not do, so it sees the executor too`() {
        val all = listOf(
            assistant(10, TaskState.PLANNING, "план"),
            assistant(10, TaskState.EXECUTION, "работа"),
            assistant(10, TaskState.VALIDATION, "разбор")
        )
        val validation = ContextWindow.select(all, TaskState.VALIDATION).messages
        assertEquals(listOf("работа", "разбор"), validation.map { it.content })
    }

    @Test
    fun `the count keeps the last ten of a phase`() {
        val all = (1..25).map { assistant(1, TaskState.PLANNING, "m$it") }
        val kept = ContextWindow.select(all, TaskState.PLANNING).messages
        assertEquals(ContextWindow.SIZE, kept.size)
        assertEquals("m25", kept.last().content)
    }

    // ── The ceiling ───────────────────────────────────────────────────

    /**
     * The whole reason this exists: the count is identical in both runs below and the size is not.
     */
    @Test
    fun `the same ten messages are trimmed or not depending on how big they are`() {
        val small = (1..10).map { assistant(200, TaskState.EXECUTION, "m$it") }
        val large = (1..10).map { assistant(8_192, TaskState.EXECUTION, "m$it") }

        val untouched = ContextWindow.select(small, TaskState.EXECUTION)
        assertEquals("a normal run must not be trimmed at all", 0, untouched.dropped)
        assertEquals(10, untouched.messages.size)

        val capped = ContextWindow.select(large, TaskState.EXECUTION)
        assertTrue("an executor filling its budget must be", capped.dropped > 0)
        assertTrue(
            "and what is left fits the ceiling",
            capped.messages.sumOf { it.outputTokens } <= ContextWindow.budgetFor(TaskState.EXECUTION)
        )
    }

    @Test
    fun `the ceiling drops the oldest and keeps the freshest work`() {
        val all = (1..10).map { assistant(5_000, TaskState.EXECUTION, "m$it") }
        val kept = ContextWindow.select(all, TaskState.EXECUTION).messages
        assertEquals("m10", kept.last().content)
        assertTrue("the oldest is what goes", kept.none { it.content == "m1" })
    }

    /**
     * A step whose own answer is too large to resend is still the step the model must continue
     * from — and the API rejects an empty message list outright.
     */
    @Test
    fun `the newest message survives even when it alone exceeds the budget`() {
        val all = listOf(
            assistant(1_000, TaskState.EXECUTION, "старое"),
            assistant(50_000, TaskState.EXECUTION, "огромное")
        )
        val selection = ContextWindow.select(all, TaskState.EXECUTION)
        assertEquals(listOf("огромное"), selection.messages.map { it.content })
        assertEquals(1, selection.dropped)
    }

    /**
     * Only assistant turns were ever measured. The rest are estimated from their length — the
     * estimate has to be generous, because under-counting is what the ceiling exists to prevent.
     */
    @Test
    fun `an unmeasured message is estimated, not counted as free`() {
        val short = user("да", TaskState.PLANNING)
        val long  = user("я".repeat(20_000), TaskState.PLANNING)

        assertEquals(0, ContextWindow.select(listOf(short, short, short), TaskState.PLANNING).dropped)
        val selection = ContextWindow.select(listOf(long, long), TaskState.PLANNING)
        assertEquals("a user message with no recorded size is not free", 1, selection.dropped)
    }

    @Test
    fun `an empty history stays empty rather than inventing a turn`() {
        val selection = ContextWindow.select(emptyList(), TaskState.PLANNING)
        assertTrue(selection.messages.isEmpty())
        assertEquals(0, selection.dropped)
    }
}
