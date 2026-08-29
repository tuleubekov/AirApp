package com.berg.airapp.day15.domain.prompt

import com.berg.airapp.day15.domain.Invariant
import com.berg.airapp.day15.domain.TaskState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The prompts are the behavioural spec of the five agents. While they were private members of the
 * ViewModel's companion object, none of these properties could be asserted from anywhere.
 */
class TransitionPromptsTest {

    private val invariants = listOf(
        Invariant("no_rxjava", "Не использовать RxJava", forbidden = listOf("RxJava")),
        Invariant("kotlin_only", "Только Kotlin", required = listOf("Kotlin"))
    )

    // ── The Arbiter's isolation ───────────────────────────────────────

    @Test
    fun `arbiter prompt contains the task, the plan and the invariants`() {
        val prompt = TransitionPrompts.arbiter("Сделать парсер", listOf("шаг один", "шаг два"), invariants)
        assertTrue(prompt.contains("Сделать парсер"))
        assertTrue(prompt.contains("шаг один"))
        assertTrue(prompt.contains("шаг два"))
        assertTrue(prompt.contains("no_rxjava"))
    }

    @Test
    fun `arbiter prompt cannot contain conversation - it has no parameter for one`() {
        // The isolation that makes "просто сделай уже" unable to reach the approver is enforced
        // by this signature, not by prompt wording. If someone adds a messages parameter here,
        // this test stops compiling — which is the point.
        val prompt: (String, List<String>, List<Invariant>) -> String = TransitionPrompts::arbiter
        val text = prompt("задача", listOf("шаг"), emptyList())
        assertFalse(text.contains("Пользователь:"))
        assertFalse(text.contains("Ассистент:"))
    }

    @Test
    fun `arbiter is asked for typed fields, not for a tag`() {
        // The verdict travels through a JSON schema now, so the prompt describes the fields and
        // must not teach a tag that nothing parses any more.
        val prompt = TransitionPrompts.arbiter("задача", listOf("шаг"), emptyList())
        assertTrue(prompt.contains("approved"))
        assertTrue(prompt.contains("reason"))
        assertFalse(prompt.contains("[VERDICT:"))
    }

    // ── Invariants reach every phase that must respect them ───────────

    @Test
    fun `planning, execution and validation all carry the invariant block`() {
        val planning   = TransitionPrompts.planning(emptyMap(), "задача", invariants)
        val execution  = TransitionPrompts.execution(
            emptyMap(), "задача", 1, 3, "шаг", listOf("шаг"), emptyList(), emptyMap(), invariants, ""
        )
        val validation = TransitionPrompts.validation("задача", listOf("шаг"), emptyList(), invariants)

        listOf(planning, execution, validation).forEach { prompt ->
            assertTrue(prompt.contains("ИНВАРИАНТЫ"))
            assertTrue(prompt.contains("Не использовать RxJava"))
            assertTrue(prompt.contains("ЗАПРЕЩЕНО: RxJava"))
            assertTrue(prompt.contains("ОБЯЗАТЕЛЬНО: Kotlin"))
        }
    }

    @Test
    fun `no invariants means no invariant section at all`() {
        val prompt = TransitionPrompts.planning(emptyMap(), "задача", emptyList())
        assertFalse(prompt.contains("ИНВАРИАНТЫ"))
    }

    // ── Rework mode ───────────────────────────────────────────────────

    @Test
    fun `rework prompt carries the critique and suppresses the step header`() {
        val prompt = TransitionPrompts.execution(
            profile = emptyMap(), task = "задача",
            step = 3, total = 3, current = "",
            plan = listOf("a", "b", "c"), done = listOf("a", "b", "c"),
            working = emptyMap(), invariants = emptyList(),
            reworkNote = "шаг 2 не покрыт тестами"
        )
        assertTrue(prompt.contains("шаг 2 не покрыт тестами"))
        assertTrue(prompt.contains("ДОРАБОТКА"))
        // "Текущий шаг 3/3: " with an empty step name is exactly what must not be sent.
        assertFalse(prompt.contains("Текущий шаг"))
        assertFalse(prompt.contains("[STEP DONE]"))
    }

    @Test
    fun `forward execution prompt names the current step and does not ask for a transition`() {
        val prompt = TransitionPrompts.execution(
            profile = emptyMap(), task = "задача",
            step = 2, total = 3, current = "написать парсер",
            plan = listOf("a", "написать парсер", "c"), done = listOf("a"),
            working = emptyMap(), invariants = emptyList(),
            reworkNote = ""
        )
        assertTrue(prompt.contains("Текущий шаг 2/3: написать парсер"))
        assertTrue(prompt.contains("[STEP DONE]"))
        // The terminal condition belongs to code — the executor must not request VALIDATION.
        assertFalse(prompt.contains("[NEXT: VALIDATION]"))
    }

    // ── Tag rules ─────────────────────────────────────────────────────

    @Test
    fun `every prompt that shows a tag example also explains that fenced samples are inert`() {
        val withExamples = listOf(
            TransitionPrompts.planning(emptyMap(), "t", emptyList()),
            TransitionPrompts.execution(emptyMap(), "t", 1, 1, "s", listOf("s"), emptyList(), emptyMap(), emptyList(), ""),
            TransitionPrompts.validation("t", listOf("s"), emptyList(), emptyList())
        )
        withExamples.forEach { prompt ->
            assertTrue(prompt.contains("ОБРАЗЦЫ ФОРМАТА"))
            assertTrue(prompt.contains("БЕЗ блока кода"))
        }
    }

    // ── Token budget ──────────────────────────────────────────────────

    @Test
    fun `execution gets the largest budget and validation a smaller one`() {
        assertEquals(8192, TransitionPrompts.maxTokensFor(TaskState.EXECUTION))
        assertEquals(4096, TransitionPrompts.maxTokensFor(TaskState.PLANNING))
        assertEquals(2048, TransitionPrompts.maxTokensFor(TaskState.VALIDATION))
        assertEquals(1024, TransitionPrompts.maxTokensFor(TaskState.DONE))
    }
}
