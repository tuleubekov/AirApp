package com.berg.airapp.day15.agent

import com.berg.airapp.day15.domain.MessageType
import com.berg.airapp.day15.domain.TaskState
import com.berg.airapp.day15.memory.InvariantExtractor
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

    /**
     * Runs [body] against an orchestrator answering from [replies].
     *
     * The agent gets a scope that is not a child of the test's job: its consumer loop never
     * finishes, so as a child it would keep `runTest` waiting forever — and in `backgroundScope`
     * it would not be advanced at all, because since coroutines-test 1.8 `advanceUntilIdle`
     * deliberately skips background work so an endless background loop cannot spin the clock.
     */
    private fun agentTest(
        vararg replies: String,
        body: suspend TestScope.(AgentOrchestrator, FakeLlmClient) -> Unit
    ) = runTest {
        val client = FakeLlmClient(*replies)
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val agent = AgentOrchestrator(
            api = client, repository = repository, extractor = InvariantExtractor(client),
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
     * the submission tag, so a run that never says "продолжаем" never leaves PLANNING.
     */
    private suspend fun TestScope.confirmPlan(agent: AgentOrchestrator) {
        agent.sendUserMessage("продолжаем")
        advanceUntilIdle()
    }

    /** A script that plans three steps, gets approved, executes them and reaches review. */
    private val fullRun = arrayOf(
        "План готов. [PLAN: раз|два|три]",
        "Отправляю на проверку. [PLAN_SUBMITTED]",
        "[VERDICT: OK]",
        "Шаг 1 сделан. [STEP DONE]",
        "Шаг 2 сделан. [STEP DONE]",
        "Шаг 3 сделан. [STEP DONE]",
        "Проверил, всё хорошо."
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

    // ── The Arbiter gate ──────────────────────────────────────────────

    @Test
    fun `the Arbiter sees the plan and the task, and never the conversation`() =
        agentTest(*fullRun) { agent, client ->
            agent.startTask("сделать парсер")
            advanceUntilIdle()
            confirmPlan(agent)

            val (system, messages) = client.calls.first { "АРБИТР" in it.first }
            assertTrue(system.contains("сделать парсер"))
            assertTrue(system.contains("раз"))
            assertEquals("the Arbiter gets a stub, never the chat", 1, messages.size)
            assertEquals("Оцени.", messages.single().content)
        }

    /**
     * The task the Arbiter judges is [TaskData.title], and the title is whatever the user typed
     * first — `startTask` sets it once and nothing updates it afterwards. A chat that opens with
     * "привет" therefore carried "привет" as its task for the whole run.
     *
     * Every other phase already read the refined description the memory extractor writes into
     * `workingFacts["task"]`. The Arbiter did not, and it is the one caller with no way around a
     * bad title: it sees the task and the plan and never the conversation, so it was rejecting
     * real plans for not matching a greeting — correctly, on what it was given.
     */
    @Test
    fun `the Arbiter judges the refined task, not the greeting the chat opened with`() =
        agentTest(*fullRun) { agent, client ->
            client.completion = """{"task": "написать парсер CSV"}"""
            agent.startTask("привет")
            advanceUntilIdle()
            confirmPlan(agent)

            val system = client.calls.first { "АРБИТР" in it.first }.first
            assertTrue("арбитру уходит уточнённая формулировка", system.contains("написать парсер CSV"))
            assertFalse("а не приветствие, с которого начался чат", system.contains("привет"))
        }

    /**
     * The protocol version of the same guarantee: `[TASK:]` states the task explicitly, so the
     * Arbiter no longer depends on the memory extractor happening to store a key called "task".
     */
    @Test
    fun `a TASK tag decides what the Arbiter judges`() = agentTest(
        "План готов. [TASK: написать парсер CSV] [PLAN: раз|два]",
        "Отправляю. [PLAN_SUBMITTED]",
        "[VERDICT: OK]"
    ) { agent, client ->
        agent.startTask("привет")
        advanceUntilIdle()
        confirmPlan(agent)

        assertEquals("формулировка стала заголовком задачи", "написать парсер CSV", task?.title)
        val system = client.calls.first { "АРБИТР" in it.first }.first
        assertTrue(system.contains("написать парсер CSV"))
    }

    @Test
    fun `a rejected plan stays in planning and keeps hasPlan`() = agentTest(
        "Вот план. [PLAN: раз|два]",
        "Отправляю. [PLAN_SUBMITTED]",
        "[VERDICT: REJECTED | шаг 2 расплывчат]"
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        assertEquals(TaskState.PLANNING, task?.state)
        assertTrue("the plan is still on the table", task!!.hasPlan)
        assertTrue(store.value.planRejected)
        assertTrue(store.value.messages.any { it.type == MessageType.ARBITER_REJECTED })
    }

    @Test
    fun `an unparseable verdict is reported as unavailable, not as a rejection`() = agentTest(
        "Вот план. [PLAN: раз|два]",
        "Отправляю. [PLAN_SUBMITTED]",
        "Что-то пошло не так"
    ) { agent, _ ->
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
        "План. [PLAN: раз]", "[PLAN_SUBMITTED]", "мусор"
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        val arbiterLog = callLogs.snapshot().single { it.phase == "ARBITER" }
        assertTrue("the export must show what happened", arbiterLog.error.isNotEmpty())
    }

    @Test
    fun `a raw NEXT EXECUTION never reaches execution`() = agentTest(
        "План. [PLAN: раз|два]",
        "Начинаю. [NEXT: EXECUTION]"
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        agent.sendUserMessage("давай уже")
        advanceUntilIdle()

        assertEquals("only the Arbiter may open EXECUTION", TaskState.PLANNING, task?.state)
        assertTrue(store.value.rejectedTransitions.any { "арбитра" in it.reason })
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
    fun `an invariant tag is captured once and never weakened by a repeat`() = agentTest(
        "Зафиксировал. [INV: no_rxjava | Не использовать RxJava | FORBIDDEN=RxJava]",
        "Повторю. [INV: no_rxjava | Не использовать RxJava]"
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
        "Ограничение. [INV: no_rxjava | Без RxJava | FORBIDDEN=RxJava]\nПлан. [PLAN: раз|два]",
        "[PLAN_SUBMITTED]",
        "[VERDICT: OK]",
        "Беру RxJava. [STEP DONE]",
        "Переписал без него. [STEP DONE]"
    ) { agent, _ ->
        agent.startTask("задача")
        advanceUntilIdle()
        confirmPlan(agent)

        assertTrue("the violation is shown as a retry prompt",
            store.value.messages.any { it.type == MessageType.INVARIANT_VIOLATION })
        assertEquals("only the clean rewrite may count as the step", listOf("раз"), task?.done)
        assertEquals(2, task?.step)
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
        agentTest("Вот план. [PLAN: раз|два|три]") { agent, _ ->
            agent.startTask("задача")
            advanceUntilIdle()

            val persisted = repository.saved.last()
            assertTrue(persisted.hasPlan)
            assertEquals(listOf("раз", "два", "три"), persisted.plan)
            assertEquals("planning waits for the user", TaskState.PLANNING, task?.state)
        }
}
