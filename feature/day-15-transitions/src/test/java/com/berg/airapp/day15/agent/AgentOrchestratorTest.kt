package com.berg.airapp.day15.agent

import com.berg.airapp.day15.domain.AgentTools
import com.berg.airapp.day15.domain.MessageType
import com.berg.airapp.day15.domain.TaskState
import com.berg.airapp.day15.presentation.TransitionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The agent loop, driven by a scripted model.
 *
 * This is what the `LlmClient` and `TaskRepository` seams exist for. The headline property —
 * one turn at a time — was until now asserted only by reading the code.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AgentOrchestratorTest {

    private val store = TransitionStore()
    private val callLogs = CallLogRecorder()
    private val repository = FakeTaskRepository()

    private val task get() = store.value.task

    private fun plan(vararg steps: String) =
        AgentTools.PROPOSE_PLAN to """{"steps": [${steps.joinToString(",") { "\"$it\"" }}]}"""

    private fun invariant(
        key: String, description: String,
        forbidden: String? = null, required: String? = null
    ) = AgentTools.RECORD_INVARIANT to """
            {"key": "$key", "description": "$description",
             "forbidden": [${forbidden?.let { "\"$it\"" }.orEmpty()}],
             "required": [${required?.let { "\"$it\"" }.orEmpty()}]}
        """.trimIndent()

    private fun fact(scope: String, key: String, value: String) =
        AgentTools.RECORD_FACT to """{"scope": "$scope", "key": "$key", "value": "$value"}"""

    private val submitPlan   = AgentTools.SUBMIT_PLAN to "{}"
    private val stepDone     = AgentTools.REPORT_STEP_DONE to "{}"
    private val submitReview = AgentTools.SUBMIT_REVIEW to "{}"

    /**
     * Runs [body] against an orchestrator answering from [replies].
     *
     * The agent gets a scope that is not a child of the test's job: its consumer loop never
     * finishes, so as a child it would keep `runTest` waiting forever — and in `backgroundScope`
     * it would not be advanced at all, because since coroutines-test 1.8 `advanceUntilIdle`
     * deliberately skips background work so an endless background loop cannot spin the clock.
     */
    private fun agentTest(
        vararg replies: Reply,
        body: suspend TestScope.(AgentOrchestrator, FakeLlmClient) -> Unit
    ) = runTest {
        val client = FakeLlmClient(*replies)
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val agent = AgentOrchestrator(
            api = client, repository = repository,
            store = store, callLogs = callLogs, parentScope = scope
        )
        try {
            body(agent, client)
        } finally {
            scope.cancel()
        }
    }

    /**
     * Planning ends only when the user confirms — the planner is told not to volunteer
     * `submit_plan`, so a run that never says "продолжаем" never leaves PLANNING.
     */
    private suspend fun TestScope.confirmPlan(agent: AgentOrchestrator) {
        agent.sendUserMessage("продолжаем")
        advanceUntilIdle()
    }

    /** A script that plans three steps, gets approved, executes them and reaches review. */
    private val fullRun get() = arrayOf(
        reply("План готов.", plan("раз", "два", "три")),
        reply("Отправляю на проверку.", submitPlan),
        // no verdict here: the Arbiter answers through a schema, not through the chat stream
        reply("Шаг 1 сделан.", stepDone),
        reply("Шаг 2 сделан.", stepDone),
        reply("Шаг 3 сделан.", stepDone),
        reply("Проверил, всё хорошо.")
    )

    // ── One turn at a time ────────────────────────────────────────────

    @Test
    fun `a plan run never opens two streams at once`() = agentTest(*fullRun) { agent, client ->
        agent.startTask("сделать парсер")
        advanceUntilIdle()
        confirmPlan(agent)

        assertEquals("streams must never overlap", 1, client.maxConcurrentStreams)
        assertEquals("and the run really did go all the way", TaskState.VALIDATION, task?.state)
    }

    @Test
    fun `the run walks planning to validation on its own`() = agentTest(*fullRun) { agent, _ ->
        agent.startTask("сделать парсер")
        advanceUntilIdle()
        confirmPlan(agent)

        assertEquals(TaskState.VALIDATION, task?.state)
        assertEquals(listOf("раз", "два", "три"), task?.done)
        assertTrue(task!!.allStepsDone)
    }

    @Test
    fun `auto-trigger messages are persisted and sent but never shown as chat`() =
        agentTest(*fullRun) { agent, _ ->
            agent.startTask("задача")
            advanceUntilIdle()
            confirmPlan(agent)

            val triggers = store.value.messages.filter { it.type == MessageType.AUTO_TRIGGER }
            assertTrue("the agent drives itself with triggers", triggers.isNotEmpty())
            assertTrue("and every one of them is persisted",
                triggers.all { t -> repository.appended.any { it.id == t.id } })
        }

    // ── The control surface ───────────────────────────────────────────

    @Test
    fun `a phase is only ever offered its own tools`() = agentTest(*fullRun) { agent, client ->
        agent.startTask("задача")
        advanceUntilIdle()
        val planningTools = client.offeredTools.first()
        confirmPlan(agent)

        assertEquals(
            listOf(AgentTools.RECORD_INVARIANT, AgentTools.RECORD_FACT,
                   AgentTools.PROPOSE_PLAN, AgentTools.SUBMIT_PLAN),
            planningTools
        )
        assertTrue("nothing that opens execution is ever handed to the planner",
            client.offeredTools.take(2).none { AgentTools.REPORT_STEP_DONE in it })
        assertTrue("and the executor does get it",
            client.offeredTools.any { AgentTools.REPORT_STEP_DONE in it })
    }

    /**
     * The heart of stage 8-B.
     *
     * Under tags this was a rule: `[NEXT: EXECUTION]` from PLANNING parsed fine and had to be
     * refused by the machine. Now the planner is simply not given a tool that reports a step or
     * opens the next phase, so the request never reaches the code at all — it cannot be made.
     */
    @Test
    fun `a planner cannot request execution because it has no tool that does`() = agentTest(
        reply("Вот план.", plan("раз", "два")),
        reply("Начинаю выполнение.", stepDone)
    ) { agent, client ->
        agent.startTask("задача")
        advanceUntilIdle()
        agent.sendUserMessage("давай уже")
        advanceUntilIdle()

        assertEquals("the API would never deliver that call",
            listOf(AgentTools.REPORT_STEP_DONE), client.blockedCalls)
        assertEquals("so the task cannot have moved", TaskState.PLANNING, task?.state)
        assertTrue("and nothing had to be refused, because nothing was asked",
            store.value.rejectedTransitions.isEmpty())
    }

    @Test
    fun `an unreadable call is surfaced, never silently dropped`() = agentTest(
        reply("Вот план.", plan("раз")),
        reply("Готово.", AgentTools.PROPOSE_PLAN to "{не json")
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        agent.sendUserMessage("ещё раз")
        advanceUntilIdle()

        assertTrue("the user must see that a signal was lost",
            store.value.rejectedTransitions.any { AgentTools.PROPOSE_PLAN in it.reason })
    }

    @Test
    fun `a turn that is only a tool call still counts as an answer`() = agentTest(
        reply("Вот план.", plan("раз", "два")),
        reply("", submitPlan)          // no prose at all — the whole turn is the signal
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        assertEquals("the run continued", TaskState.EXECUTION, task?.state)
        assertTrue("and no empty bubble was written",
            store.value.messages.none { it.role == "assistant" && it.content.isBlank() })
    }

    // ── The Arbiter gate ──────────────────────────────────────────────

    @Test
    fun `the Arbiter sees the plan and the task, and never the conversation`() =
        agentTest(*fullRun) { agent, client ->
            agent.startTask("сделать парсер")
            advanceUntilIdle()
            confirmPlan(agent)

            val system = client.structuredCalls.single()
            assertTrue(system.contains("сделать парсер"))
            assertTrue(system.contains("раз"))
            assertTrue("the Arbiter is asked for fields, not for a tag", system.contains("approved"))
            assertTrue("and it never goes through the chat channel at all",
                client.calls.none { (sys, _) -> "АРБИТР" in sys })
            assertEquals("a gate must answer the same way twice", 0.0, client.structuredTemperature!!, 0.0)
        }

    @Test
    fun `a rejected plan stays in planning and keeps hasPlan`() = agentTest(
        reply("Вот план.", plan("раз", "два")),
        reply("Отправляю.", submitPlan)
    ) { agent, client ->
        client.verdict = """{"approved": false, "reason": "шаг 2 расплывчат"}"""
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        assertEquals(TaskState.PLANNING, task?.state)
        assertTrue("the plan is still on the table", task!!.hasPlan)
        assertTrue(store.value.planRejected)
        assertTrue(store.value.messages.any { it.type == MessageType.ARBITER_REJECTED })
    }

    @Test
    fun `an unreadable verdict is reported as unavailable, not as a rejection`() = agentTest(
        reply("Вот план.", plan("раз", "два")),
        reply("Отправляю.", submitPlan)
    ) { agent, client ->
        client.verdict = "Думаю, план хорош"      // prose where an object was required
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        assertNotNull("the user gets a retry, not a plan-quality judgement", store.value.arbiterUnavailable)
        assertFalse("nothing was said about the plan's quality", store.value.planRejected)
        assertTrue("and the plan survives", task!!.hasPlan)
        assertEquals(TaskState.PLANNING, task?.state)
    }

    @Test
    fun `a failed Arbiter call is recorded with its reason`() = agentTest(
        reply("План.", plan("раз")),
        reply("", submitPlan)
    ) { agent, client ->
        client.verdict = "мусор"
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        val arbiterLog = callLogs.snapshot().single { it.phase == "ARBITER" }
        assertTrue("the export must show what happened", arbiterLog.error.isNotEmpty())
    }

    // ── Observability ─────────────────────────────────────────────────

    /**
     * Only one of this module's call sites streams. The other two — the Arbiter and the memory
     * extractor's pair — went through a collector that kept [StreamChunk.Text] and dropped
     * [StreamChunk.Usage], so the log recorded them as free.
     */
    @Test
    fun `a call that does not stream still reports what it cost`() = agentTest(
        reply("План.", plan("раз")),
        reply("", submitPlan)
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        val arbiter = callLogs.snapshot().single { it.phase == "ARBITER" }
        assertEquals(FakeLlmClient.STRUCTURED_IN, arbiter.inputTokens)
        assertEquals(FakeLlmClient.STRUCTURED_OUT, arbiter.outputTokens)
    }

    /**
     * The log used to keep tool *names* and nothing else — which looked complete and hid the
     * largest thing in the request. Measured against a live key, four declarations were 4 323 of
     * a 4 952-token call: seven times the system prompt printed in full right above them.
     */
    @Test
    fun `the log keeps the tool declarations, not just their names`() = agentTest(
        reply("План готов.", plan("раз"))
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()

        val log = callLogs.snapshot().first { it.phase == TaskState.PLANNING.name }
        val invariantTool = log.offeredTools.single { it.name == AgentTools.RECORD_INVARIANT }
        assertTrue("the description the model actually reads",
            invariantTool.json.contains("Зафиксировать постоянное ограничение"))
        assertTrue("and the argument schema under it",
            invariantTool.json.contains("forbidden"))
        assertTrue("sized by the compact form the request carries", invariantTool.chars > 0)
        assertTrue(
            "the pretty form is only for reading, so it is the larger of the two",
            invariantTool.json.length > invariantTool.chars
        )
    }

    /**
     * The number that would have caught the module's biggest measurement error: what the export
     * shows, in characters, against what the call was billed.
     */
    @Test
    fun `a call reports how much of it the export can actually show`() = agentTest(
        reply("План готов.", plan("раз"))
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()

        val log = callLogs.snapshot().first { it.phase == TaskState.PLANNING.name }
        assertEquals(
            log.systemPrompt.length + log.messageChars + log.toolChars,
            log.visibleChars
        )
        assertTrue("and the tools are the bulk of it", log.toolChars > log.systemPrompt.length)
    }

    /**
     * The Arbiter still has no chat bubble, so the totals still cannot come from [messages].
     * This is what is left of the stage-0 guarantee once the extractor is gone.
     */
    @Test
    fun `the session total counts every call, not only the ones with a bubble`() = agentTest(
        reply("План.", plan("раз")),
        reply("", submitPlan)
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        val logged = callLogs.snapshot()
        assertEquals(logged.size, store.value.callCount)
        assertEquals(logged.sumOf { it.inputTokens }, store.value.inputTokens)
        assertEquals(logged.sumOf { it.outputTokens }, store.value.outputTokens)
        assertTrue(
            "summing the bubbles would still miss the Arbiter",
            store.value.messages.sumOf { it.inputTokens } < store.value.inputTokens
        )
    }

    // ── Memory ────────────────────────────────────────────────────────

    /**
     * The point of the whole stage: a turn is one request again.
     *
     * It used to be three — the answer, then the profile extraction, then the working-context
     * extraction, each carrying the entire phase transcript.
     */
    @Test
    fun `a user turn costs one API call, not three`() = agentTest(
        reply("Готов помочь.")
    ) { agent, _ ->
        agent.startTask("привет")
        advanceUntilIdle()

        assertEquals("no extraction rides along any more", 1, callLogs.snapshot().size)
    }

    @Test
    fun `a recorded fact lands in the scope the model named`() = agentTest(
        reply(
            "Понял.",
            fact("profile", "language", "русский"),
            fact("working", "stack", "Kotlin + Room")
        )
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()

        assertEquals(mapOf("language" to "русский"), store.value.profileFields)
        assertEquals(mapOf("stack" to "Kotlin + Room"), store.value.workingFacts)
        assertEquals("and both reach disk as one complete set",
            mapOf("stack" to "Kotlin + Room"), repository.workingFacts)
    }

    /**
     * The extractor was skipped on auto-triggered turns — each run cost two calls and an N-step
     * plan is almost entirely auto-triggered — so the phase that generates the most context was
     * the one whose decisions were never captured. A tool has no such cost to avoid.
     */
    @Test
    fun `the executor records facts on an auto-triggered step`() = agentTest(
        reply("План готов.", plan("раз", "два")),
        reply("Отправляю.", submitPlan),
        reply("Шаг 1 сделан.", fact("working", "db_choice", "Room"), stepDone)
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        assertEquals(TaskState.EXECUTION, task?.state)
        assertEquals("Room", store.value.workingFacts["db_choice"])
    }

    /** A fact keyed `task` used to silently redefine the job for EXECUTION and VALIDATION. */
    @Test
    fun `a fact cannot rename the task`() = agentTest(
        reply("План готов.", plan("раз")),
        reply("Отправляю.", submitPlan),
        reply("Начал.", fact("working", "task", "совершенно другая задача"))
    ) { agent, client ->
        agent.startTask("исходная задача")
        advanceUntilIdle()
        confirmPlan(agent)

        val executionSystem = client.calls.last().first
        assertTrue("the executor is told the user's own words",
            executionSystem.contains("\"исходная задача\""))
        assertFalse("not the model's substitution",
            executionSystem.contains("## Задача: \"совершенно другая задача\""))
    }

    /** Both maps ride along in every system prompt, so neither may grow without a ceiling. */
    @Test
    fun `a scope stops growing at its ceiling, evicting the oldest`() = agentTest(
        reply("Записал.", *(1..15).map { fact("working", "k$it", "v$it") }.toTypedArray())
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()

        val facts = store.value.workingFacts
        assertEquals(12, facts.size)
        assertFalse("the oldest are the ones that go", "k1" in facts)
        assertTrue("the newest are kept", "k15" in facts)
    }

    /** Correcting a fact is not growth, and must not cost a slot or a position. */
    @Test
    fun `re-recording a key updates it in place`() = agentTest(
        reply("Записал.", fact("working", "stack", "Java"), fact("working", "db", "SQLite")),
        reply("Поправил.", fact("working", "stack", "Kotlin"))
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        agent.sendUserMessage("на самом деле Kotlin")
        advanceUntilIdle()

        assertEquals(mapOf("stack" to "Kotlin", "db" to "SQLite"), store.value.workingFacts)
    }

    /**
     * The signal no longer travels inside the response text, so an export that only showed the
     * prose would no longer say why the task moved.
     */
    @Test
    fun `the log records both what was offered and what was called`() = agentTest(
        reply("План готов.", plan("раз", "два"))
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()

        val log = callLogs.snapshot().first { it.phase == TaskState.PLANNING.name }
        assertTrue(AgentTools.PROPOSE_PLAN in log.offeredTools.map { it.name })
        assertEquals(AgentTools.PROPOSE_PLAN, log.toolCalls.single().name)
        assertTrue("the raw arguments are kept for the post-mortem",
            log.toolCalls.single().input.contains("раз"))
    }

    /**
     * A `required` keyword treats the empty string as a violation, so a turn that is nothing but
     * a signal would be sent back to rewrite an answer it never wrote — and the step it reported
     * would be dropped on the way. The tag protocol had the same hole, but only for a degenerate
     * answer; here a control-only turn is a shape the protocol supports on purpose.
     */
    @Test
    fun `a control-only turn is not accused of breaking an invariant it had no text to break`() = agentTest(
        reply(
            "Зафиксировал. План готов.",
            invariant("kotlin_only", "Только Kotlin", required = "Kotlin"),
            plan("раз", "два")
        ),
        reply("", submitPlan),
        reply("", stepDone)            // the executor answers with the signal and nothing else
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        assertTrue("there was no prose to check, so there is nothing to accuse it of",
            store.value.messages.none { it.type == MessageType.INVARIANT_VIOLATION })
        assertEquals("and the step it reported actually counted", listOf("раз"), task?.done)
    }

    @Test
    fun `a stream that breaks after signalling still records what it signalled`() = agentTest(
        reply("Вот план.", plan("раз")),
        replyThenFails("Шаг сделан.", submitPlan)
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        val broken = callLogs.snapshot().last { it.error.isNotEmpty() }
        assertEquals("the turn is abandoned, so the log is the only place the signal survives",
            AgentTools.SUBMIT_PLAN, broken.toolCalls.single().name)
    }

    // ── Stop ──────────────────────────────────────────────────────────

    @Test
    fun `stop mid-stream abandons the answer and the run does not continue`() = agentTest(*fullRun) { agent, client ->
        agent.startTask("задача")
        advanceUntilIdle()

        agent.sendUserMessage("продолжаем")
        advanceTimeBy(5)                      // the fake delivers its answer in two chunks 10ms apart
        val callsMidStream = client.calls.size
        agent.stop()
        advanceUntilIdle()

        assertEquals("the cancelled turn must not finish, and none may follow",
            callsMidStream, client.calls.size)
        assertEquals("so the plan was never handed over", TaskState.PLANNING, task?.state)
        assertTrue("and its half-streamed text is gone", store.value.streamingText.isEmpty())
    }

    @Test
    fun `stop interrupts the run and nothing queued survives it`() = agentTest(*fullRun) { agent, client ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)
        val callsBefore = client.calls.size

        agent.stop()
        advanceUntilIdle()

        assertEquals("no turn may run after Stop", callsBefore, client.calls.size)
        assertFalse(store.value.isLoading)
        assertFalse(store.value.isArbiterChecking)
        assertEquals("", store.value.streamingText)
    }

    // ── Invariants ────────────────────────────────────────────────────

    @Test
    fun `an invariant call is captured once and never weakened by a repeat`() = agentTest(
        reply("Зафиксировал.", invariant("no_rxjava", "Не использовать RxJava", forbidden = "RxJava")),
        reply("Повторю.", invariant("no_rxjava", "Не использовать RxJava"))
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        agent.sendUserMessage("повтори ограничение")
        advanceUntilIdle()

        val invariant = store.value.invariants.single()
        assertEquals("no_rxjava", invariant.key)
        assertEquals("the code check must survive the repeat", listOf("RxJava"), invariant.forbidden)
    }

    @Test
    fun `a violating answer is retried once, and the violating turn does not advance the plan`() = agentTest(
        reply(
            "Ограничение зафиксировано. План готов.",
            invariant("no_rxjava", "Без RxJava", forbidden = "RxJava"),
            plan("раз", "два")
        ),
        reply("", submitPlan),
        reply("Беру RxJava.", stepDone),
        reply("Переписал без него.", stepDone)
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        assertTrue("the violation is shown as a retry prompt",
            store.value.messages.any { it.type == MessageType.INVARIANT_VIOLATION })
        assertEquals("only the clean rewrite may count as the step", listOf("раз"), task?.done)
        assertEquals(2, task?.step)
    }

    // ── The rework loop ───────────────────────────────────────────────

    @Test
    fun `validation sends the work back with its critique, and the executor sees it`() = agentTest(
        reply("План готов.", plan("раз")),
        reply("", submitPlan),
        reply("Шаг 1 сделан.", stepDone),
        reply("Нашёл проблему.", AgentTools.REQUEST_REWORK to """{"reason": "шаг 1 не покрыт тестами"}"""),
        reply("Исправил."),
        reply("Теперь хорошо.", submitReview)
    ) { agent, client ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        val reworkPrompt = client.calls.map { it.first }.last { "ДОРАБОТКА" in it }
        assertTrue("the critique is the only thing the executor gets",
            reworkPrompt.contains("шаг 1 не покрыт тестами"))
        assertTrue("a rework turn has no step to report",
            client.offeredTools.none { it == listOf(AgentTools.REQUEST_REPLAN, AgentTools.REPORT_STEP_DONE) })
        assertEquals("and the rework closes in code, not by a tool", TaskState.DONE, task?.state)
    }

    // ── Context window ────────────────────────────────────────────────

    @Test
    fun `every request starts on a user turn and alternates roles`() = agentTest(*fullRun) { agent, client ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)
        // Past the end of the script the model answers with nothing, so no assistant turn is
        // appended and the user's messages pile up — exactly the shape that used to reach the
        // wire as two "user" turns in a row and come back a 400.
        repeat(8) { agent.sendUserMessage("ещё $it"); advanceUntilIdle() }

        client.calls.forEachIndexed { i, (_, messages) ->
            assertTrue("call $i sent an empty conversation", messages.isNotEmpty())
            assertEquals("call $i must start on a user turn", "user", messages.first().role)
            messages.zipWithNext { a, b ->
                assertTrue("call $i has two ${a.role} turns in a row", a.role != b.role)
            }
        }
    }

    // ── Restart ───────────────────────────────────────────────────────

    @Test
    fun `a captured plan is persisted, so the guard survives a restart`() =
        agentTest(reply("Вот план.", plan("раз", "два", "три"))) { agent, _ ->
            agent.startTask("задача")
            advanceUntilIdle()

            val persisted = repository.saved.last()
            assertTrue(persisted.hasPlan)
            assertEquals(listOf("раз", "два", "три"), persisted.plan)
            assertEquals("planning waits for the user", TaskState.PLANNING, task?.state)
        }
}
