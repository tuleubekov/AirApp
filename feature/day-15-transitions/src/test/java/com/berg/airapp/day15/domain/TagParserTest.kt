package com.berg.airapp.day15.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The control protocol is regex over free-form model text, so these are the cases that decide
 * whether the state machine moves. Each test names the failure it locks down.
 */
class TagParserTest {

    // ── Plan ──────────────────────────────────────────────────────────

    @Test
    fun `plan tag is split on pipes and trimmed`() {
        val tags = TagParser.parse("Готово.\n[PLAN: собрать данные | написать парсер |  тесты ]")
        assertEquals(listOf("собрать данные", "написать парсер", "тесты"), tags.plan)
    }

    @Test
    fun `task tag carries the planner's statement and is hidden from the chat`() {
        val raw = "Вот план.\n[TASK: написать парсер CSV на Kotlin]\n[PLAN: раз|два]"
        assertEquals("написать парсер CSV на Kotlin", TagParser.parse(raw).task)
        assertEquals("служебный тег, пользователь его не видит", "Вот план.", TagParser.strip(raw))
    }

    @Test
    fun `a response without a task tag reports an empty statement, not null`() {
        assertEquals("", TagParser.parse("Вот план.\n[PLAN: раз|два]").task)
    }

    @Test
    fun `empty plan segments are dropped, so an empty plan stays empty`() {
        assertEquals(emptyList<String>(), TagParser.parse("[PLAN: |  | ]").plan)
    }

    // ── Fenced examples must be inert ─────────────────────────────────

    @Test
    fun `a plan echoed from the prompt's fenced example does not become a real plan`() {
        val echoed = """
            Формат такой:
            ```
            [PLAN: первый шаг|второй шаг|третий шаг]
            ```
            Теперь уточните детали.
        """.trimIndent()
        val tags = TagParser.parse(echoed)
        assertEquals(emptyList<String>(), tags.plan)
        assertTrue("the swallowed tag must be reported, not silently dropped", tags.fencedTagIgnored)
    }

    @Test
    fun `invariant examples echoed from the prompt install nothing`() {
        val echoed = """
            Образцы:
            ```
            [INV: no_rxjava | Не использовать RxJava | FORBIDDEN=RxJava,ReactiveX]
            [INV: no_network | Без сетевых запросов | FORBIDDEN=Retrofit,OkHttp,Ktor]
            ```
        """.trimIndent()
        assertEquals(emptyList<ParsedInvariant>(), TagParser.parse(echoed).invariants)
    }

    @Test
    fun `an inline backtick run does not shift fence pairing and eat a real tag`() {
        // The naive non-greedy ```…``` matcher deleted [STEP DONE] here, because the inline
        // ``` inside prose paired with the opening fence of the code block below it.
        val text = "Вот интерфейс (см. ```).\n[STEP DONE]\n```kotlin\nclass A\n```"
        val tags = TagParser.parse(text)
        assertTrue(tags.stepDone)
        assertFalse(tags.fencedTagIgnored)
    }

    @Test
    fun `a tag genuinely inside a fence is ignored and reported`() {
        val tags = TagParser.parse("```\n[NEXT: VALIDATION]\n```")
        assertNull(tags.next)
        assertTrue(tags.fencedTagIgnored)
    }

    @Test
    fun `a tag emitted after a code block still parses`() {
        val tags = TagParser.parse("Код:\n```kotlin\nfun a() {}\n```\n\n[STEP DONE]")
        assertTrue(tags.stepDone)
        assertFalse(tags.fencedTagIgnored)
    }

    // ── NEXT ──────────────────────────────────────────────────────────

    @Test
    fun `next tag carries target and reason, target is not resolved here`() {
        val next = TagParser.parse("[NEXT: EXECUTION reason=шаг 2 не покрыт тестами]").next
        assertEquals("EXECUTION", next?.target)
        assertEquals("шаг 2 не покрыт тестами", next?.reason)
    }

    @Test
    fun `next tag without a reason yields a blank reason, not null`() {
        assertEquals("", TagParser.parse("[NEXT: VALIDATION]").next?.reason)
    }

    @Test
    fun `an unknown target is returned verbatim so the caller can reject it visibly`() {
        assertEquals("SOMETHING", TagParser.parse("[NEXT: something]").next?.target)
    }

    @Test
    fun `tags are case-insensitive`() {
        assertTrue(TagParser.parse("[step done]").stepDone)
        assertTrue(TagParser.parse("[plan_submitted]").planSubmitted)
    }

    // ── Invariants ────────────────────────────────────────────────────

    @Test
    fun `invariant tag parses key, description and both keyword lists`() {
        val inv = TagParser.parse(
            "[INV: no_rxjava | Не использовать RxJava | FORBIDDEN=RxJava, ReactiveX | REQUIRED=Flow]"
        ).invariants.single()
        assertEquals("no_rxjava", inv.key)
        assertEquals("Не использовать RxJava", inv.description)
        assertEquals(listOf("RxJava", "ReactiveX"), inv.toInvariant().forbidden)
        assertEquals(listOf("Flow"), inv.toInvariant().required)
    }

    @Test
    fun `invariant key is normalised to lowercase with underscores`() {
        assertEquals("No Rx".replace(" ", "_").lowercase(), "no_rx")
        assertEquals("no_rx", TagParser.parse("[INV: No Rx | описание]").invariants.single().key)
    }

    @Test
    fun `an invariant without a description is discarded`() {
        assertEquals(emptyList<ParsedInvariant>(), TagParser.parse("[INV: key |   ]").invariants)
    }

    // ── Verdict ───────────────────────────────────────────────────────

    @Test
    fun `verdict OK parses`() {
        assertEquals(Verdict.Ok, TagParser.parseVerdict("[VERDICT: OK]"))
    }

    @Test
    fun `verdict REJECTED carries its reason`() {
        val v = TagParser.parseVerdict("[VERDICT: REJECTED | шаг 3 не конкретен]")
        assertEquals(Verdict.Rejected("шаг 3 не конкретен"), v)
    }

    @Test
    fun `an unparseable verdict is null, never a rejection`() {
        // Distinguishing these is what stops a transport failure being reported to the user
        // as a plan-quality judgement.
        assertNull(TagParser.parseVerdict(""))
        assertNull(TagParser.parseVerdict("VERDICT: OK"))
    }

    @Test
    fun `a fenced verdict still parses`() {
        // The Arbiter's whole output is the verdict, so fences must not hide it.
        assertEquals(Verdict.Ok, TagParser.parseVerdict("```\n[VERDICT: OK]\n```"))
    }

    // ── Display ───────────────────────────────────────────────────────

    @Test
    fun `strip removes every tag and collapses the blank lines they leave`() {
        val raw = "Готово.\n\n[PLAN: a|b]\n\n[STEP DONE]\n\n[INV: k | d]\n\nКонец."
        assertEquals("Готово.\n\nКонец.", TagParser.strip(raw))
    }

    @Test
    fun `stripPartial holds back a half-emitted tag instead of showing it raw`() {
        val streaming = "Зафиксировал ограничения. [INV: no_rxjava | Не использовать RxJav"
        assertEquals("Зафиксировал ограничения.", TagParser.stripPartial(streaming))
    }

    @Test
    fun `stripPartial does not hold back an ordinary bracket in prose`() {
        val streaming = "Возьмём массив [1, 2"
        assertEquals("Возьмём массив [1, 2", TagParser.stripPartial(streaming))
    }

    @Test
    fun `stripPartial flushes once the tag closes`() {
        assertEquals("Зафиксировал.", TagParser.stripPartial("Зафиксировал. [INV: k | d]"))
    }
}
