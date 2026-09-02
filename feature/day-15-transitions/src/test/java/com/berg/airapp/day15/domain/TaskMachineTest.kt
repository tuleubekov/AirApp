package com.berg.airapp.day15.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of day 15.
 *
 * Every case here was previously reachable only by talking to a live model through the UI, because
 * the rules were spread across four ViewModel methods and a topology table. They are now a pure
 * function, so each one is a two-line test.
 */
class TaskMachineTest {

    private val plan = listOf("шаг 1", "шаг 2", "шаг 3")

    private fun planning(hasPlan: Boolean = true) = TaskData(
        title = "задача", state = TaskState.PLANNING,
        plan = if (hasPlan) plan else emptyList(),
        total = if (hasPlan) plan.size else 0,
        hasPlan = hasPlan
    )

    private fun executing(step: Int, done: List<String> = plan.take(step - 1), rework: String = "") = TaskData(
        title = "задача", state = TaskState.EXECUTION,
        plan = plan, total = plan.size, step = step, current = plan[step - 1],
        done = done, reworkNote = rework
    )

    private fun validating(done: List<String> = plan, reworkCount: Int = 0) = TaskData(
        title = "задача", state = TaskState.VALIDATION,
        plan = plan, total = plan.size, step = plan.size, current = "",
        done = done, reworkCount = reworkCount
    )

    private fun decide(task: TaskData, request: TransitionRequest) = TaskMachine.decide(task, request)
    private fun applied(task: TaskData, request: TransitionRequest) =
        decide(task, request) as TransitionDecision.Apply
    private fun rejected(task: TaskData, request: TransitionRequest) =
        decide(task, request) as TransitionDecision.Rejected

    // ── The task the Arbiter will judge ───────────────────────────────

    /**
     * `title` used to be the user's first message and nothing ever replaced it, so a chat that
     * opened with a greeting carried the greeting as its task. The Arbiter sees the task and the
     * plan and never the conversation, so it had no way to recover from that.
     */
    @Test
    fun `a captured plan replaces the title with the planner's statement`() {
        val task = TaskData(title = "привет", state = TaskState.PLANNING)
        val applied = applied(task, TransitionRequest.PlanCaptured("парсер CSV", listOf("раз", "два")))
        assertEquals("парсер CSV", applied.task.title)
    }

    /** Revising the steps without restating the task must not throw the statement away. */
    @Test
    fun `a plan captured without a statement keeps the title it already had`() {
        val task = TaskData(title = "парсер CSV", state = TaskState.PLANNING)
        val applied = applied(task, TransitionRequest.PlanCaptured("", listOf("раз", "два", "три")))
        assertEquals("парсер CSV", applied.task.title)
        assertEquals(listOf("раз", "два", "три"), applied.task.plan)
    }

    // ── The Arbiter gate cannot be bypassed ───────────────────────────

    @Test
    fun `a raw NEXT EXECUTION from planning is refused - only the Arbiter may perform it`() {
        val r = rejected(planning(), TransitionRequest.Advance(TaskState.EXECUTION))
        assertTrue(r.reason.contains("только через арбитра"))
    }

    @Test
    fun `the Arbiter's approval performs the transition`() {
        val d = applied(planning(), TransitionRequest.ArbiterVerdict(approved = true))
        assertEquals(TaskState.EXECUTION, d.task.state)
        assertEquals(1, d.task.step)
        assertEquals("шаг 1", d.task.current)
    }

    @Test
    fun `the Arbiter's rejection changes nothing - the plan stays on the table`() {
        // Clearing hasPlan here produced an unrecoverable "план принят" / "план ещё не
        // сформирован" dead-end on the very next submission.
        assertEquals(TransitionDecision.Ignore, decide(planning(), TransitionRequest.ArbiterVerdict(approved = false)))
    }

    @Test
    fun `submitting a plan asks for the Arbiter`() {
        val d = decide(planning(), TransitionRequest.PlanSubmitted) as TransitionDecision.NeedsArbiter
        assertEquals(plan, d.plan)
    }

    @Test
    fun `submitting without a plan is refused before any Arbiter call is spent`() {
        val r = rejected(planning(hasPlan = false), TransitionRequest.PlanSubmitted)
        assertTrue(r.reason.contains("актуального плана нет"))
    }

    // ── Entering execution ────────────────────────────────────────────

    @Test
    fun `entering execution clears hasPlan, done and the rework budget`() {
        val d = applied(planning(), TransitionRequest.ArbiterVerdict(approved = true))
        assertEquals(false, d.task.hasPlan)
        assertEquals(emptyList<String>(), d.task.done)
        assertEquals(0, d.task.reworkCount)
        assertEquals("", d.task.reworkNote)
    }

    @Test
    fun `entering execution announces the first step`() {
        val d = applied(planning(), TransitionRequest.ArbiterVerdict(approved = true))
        assertEquals("Начни выполнение шага 1: шаг 1", d.trigger)
        assertEquals(TaskState.EXECUTION, d.task.state)
    }

    // ── Walking the plan ──────────────────────────────────────────────

    @Test
    fun `a completed step moves to the next one and keeps the run going`() {
        val d = applied(executing(step = 1), TransitionRequest.StepDone)
        assertEquals(2, d.task.step)
        assertEquals("шаг 2", d.task.current)
        assertEquals("Продолжай. Выполни шаг 2/3: шаг 2", d.trigger)
        assertEquals("a step advance is not a phase transition", TaskState.EXECUTION, d.task.state)
    }

    @Test
    fun `the last completed step transitions to validation in code, not by a tag`() {
        val d = applied(executing(step = 3), TransitionRequest.StepDone)
        assertEquals(TaskState.VALIDATION, d.task.state)
        assertEquals("Проверь выполненные шаги.", d.trigger)
    }

    @Test
    fun `step never exceeds total, so "Шаг 6 из 5" is not representable`() {
        val d = applied(executing(step = 3), TransitionRequest.StepDone)
        assertEquals(3, d.task.step)
        assertEquals("", d.task.current)
        assertTrue(d.task.allStepsDone)
    }

    @Test
    fun `a stray STEP DONE outside execution is ignored, not counted`() {
        assertEquals(TransitionDecision.Ignore, decide(planning(), TransitionRequest.StepDone))
        assertEquals(TransitionDecision.Ignore, decide(validating(), TransitionRequest.StepDone))
    }

    @Test
    fun `validation cannot start while steps remain`() {
        val r = rejected(executing(step = 2), TransitionRequest.Advance(TaskState.VALIDATION))
        assertTrue(r.reason.contains("выполнено 1 из 3"))
    }

    // ── Rework ────────────────────────────────────────────────────────

    @Test
    fun `rework keeps what was done and carries the critique to the executor`() {
        val d = applied(validating(), TransitionRequest.Advance(TaskState.EXECUTION, "шаг 2 без тестов"))
        assertEquals(TaskState.EXECUTION, d.task.state)
        assertEquals(plan, d.task.done)          // не сброшено на шаг 1
        assertEquals("шаг 2 без тестов", d.task.reworkNote)
        assertEquals(1, d.task.reworkCount)
        assertEquals("Доработай результат по замечаниям валидации.", d.trigger)
    }

    @Test
    fun `a rework without a stated reason still gets a usable note`() {
        // A blank note would fall back to the step-walking prompt, which at this point asks for
        // step N of N with an empty step name.
        val d = applied(validating(), TransitionRequest.Advance(TaskState.EXECUTION))
        assertTrue(d.task.reworkNote.isNotBlank())
    }

    @Test
    fun `a rework turn closes itself, and guard 3 does not block its return`() {
        val inRework = applied(validating(), TransitionRequest.Advance(TaskState.EXECUTION)).task
        val d = applied(inRework, TransitionRequest.ReworkFinished)
        assertEquals(TaskState.VALIDATION, d.task.state)
        assertEquals("", d.task.reworkNote)
    }

    @Test
    fun `a rework returns even from a task whose done list is short`() {
        // Reachable on a task restored from a schema version that predates guard 3: it can sit
        // in VALIDATION with 2 of 5 steps recorded. Without the rework exemption the return is
        // refused, STEP DONE is inert, and `done` can never grow — an EXECUTION with no exit.
        val stale = validating(done = plan.take(1))
        val inRework = applied(stale, TransitionRequest.Advance(TaskState.EXECUTION, "исправь")).task
        val d = applied(inRework, TransitionRequest.ReworkFinished)
        assertEquals(TaskState.VALIDATION, d.task.state)
    }

    @Test
    fun `STEP DONE is inert during a rework`() {
        val inRework = applied(validating(), TransitionRequest.Advance(TaskState.EXECUTION)).task
        assertEquals(TransitionDecision.Ignore, decide(inRework, TransitionRequest.StepDone))
    }

    @Test
    fun `the rework budget is spent and then refuses`() {
        var task = validating()
        repeat(TaskMachine.MAX_REWORKS) {
            task = applied(task, TransitionRequest.Advance(TaskState.EXECUTION, "ещё раз")).task
            task = applied(task, TransitionRequest.ReworkFinished).task
        }
        val r = rejected(task, TransitionRequest.Advance(TaskState.EXECUTION, "и ещё"))
        assertTrue(r.reason.contains("Лимит доработок исчерпан"))
    }

    @Test
    fun `a spent rework budget still leaves the way forward open`() {
        var task = validating(reworkCount = TaskMachine.MAX_REWORKS)
        val d = applied(task, TransitionRequest.ValidationSubmitted)
        assertEquals(TaskState.DONE, d.task.state)
    }

    // ── Rollback to planning ──────────────────────────────────────────

    @Test
    fun `rolling back to planning invalidates the plan so it cannot be resubmitted unchanged`() {
        val d = applied(executing(step = 2), TransitionRequest.Advance(TaskState.PLANNING, "план не годится"))
        assertEquals(TaskState.PLANNING, d.task.state)
        assertEquals(false, d.task.hasPlan)
        assertEquals(plan, d.task.plan)          // текст плана остаётся, чтобы его уточнить
        assertNull("planning is driven by the user, not by an auto-trigger", d.trigger)
    }

    @Test
    fun `after a rollback the plan must be re-submitted only once a fresh one is captured`() {
        val rolledBack = applied(executing(step = 2), TransitionRequest.Advance(TaskState.PLANNING)).task
        rejected(rolledBack, TransitionRequest.PlanSubmitted)

        val recaptured = applied(rolledBack, TransitionRequest.PlanCaptured("новая задача", listOf("новый шаг"))).task
        assertTrue(recaptured.hasPlan)
        assertTrue(decide(recaptured, TransitionRequest.PlanSubmitted) is TransitionDecision.NeedsArbiter)
    }

    // ── Plan capture ──────────────────────────────────────────────────

    @Test
    fun `capturing a plan arms the guard and sizes the run`() {
        val d = applied(planning(hasPlan = false), TransitionRequest.PlanCaptured("задача", plan))
        assertTrue(d.task.hasPlan)
        assertEquals(3, d.task.total)
        assertEquals("capturing a plan is not a phase transition", TaskState.PLANNING, d.task.state)
    }

    @Test
    fun `an empty plan capture changes nothing`() {
        assertEquals(TransitionDecision.Ignore,
            decide(planning(hasPlan = false), TransitionRequest.PlanCaptured("задача", emptyList())))
    }

    // ── Topology ──────────────────────────────────────────────────────

    @Test
    fun `skipping a phase is refused`() {
        rejected(planning(), TransitionRequest.Advance(TaskState.DONE))
        rejected(executing(step = 1), TransitionRequest.Advance(TaskState.DONE))
    }

    @Test
    fun `DONE is terminal`() {
        val done = applied(validating(), TransitionRequest.ValidationSubmitted).task
        rejected(done, TransitionRequest.Advance(TaskState.EXECUTION))
    }

    @Test
    fun `continueTrigger only fires mid-plan`() {
        assertEquals("Продолжай. Выполни шаг 2/3: шаг 2", TaskMachine.continueTrigger(executing(step = 2)))
        assertNull(TaskMachine.continueTrigger(validating()))
        assertNull(TaskMachine.continueTrigger(executing(step = 3, done = plan)))
    }
}
