package com.berg.airapp.day15.domain

/**
 * The whole state machine: one pure function that answers "what governs this transition?".
 *
 * Before this, that answer required reading five disjoint places — the topology table here in
 * `domain`, a `hasPlan` check in the ViewModel, the Arbiter routing branch in `handleTags`, the
 * field-reset block in `executeTransition`, and the step arithmetic in `advanceStep`, which had
 * no guard at all. The guard order was load-bearing and invisible, and adding a state meant
 * editing five sites. Every rule now lives in [decide].
 *
 * Nothing here touches Room, the network, coroutines or the UI, so every rule below is a plain
 * JVM test — including the ones that were only ever reachable through a live LLM conversation.
 */
object TaskMachine {

    /** VALIDATION → EXECUTION rounds allowed before the loop is stopped. */
    const val MAX_REWORKS = 2

    fun decide(task: TaskData, request: TransitionRequest): TransitionDecision = when (request) {
        is TransitionRequest.PlanCaptured     -> capturePlan(task, request.task, request.plan)
        TransitionRequest.PlanSubmitted       -> submitPlan(task)
        is TransitionRequest.ArbiterVerdict   ->
            // A rejection changes nothing: the plan is still on the table, the user refines it.
            if (request.approved) advance(task, TaskState.EXECUTION) else TransitionDecision.Ignore
        TransitionRequest.ValidationSubmitted -> advance(task, TaskState.DONE)
        TransitionRequest.StepDone            -> stepDone(task)
        TransitionRequest.ReworkFinished      -> reworkFinished(task)
        is TransitionRequest.Advance          -> requestedAdvance(task, request.to, request.reason)
    }

    /**
     * What keeps a plan run going, or null when the task is not mid-plan.
     *
     * Exposed because a co-emitted transition tag may be refused *after* a step was advanced —
     * and then the run must resume rather than go idle with nothing scheduled.
     */
    fun continueTrigger(task: TaskData): String? =
        if (task.state == TaskState.EXECUTION && task.reworkNote.isBlank() && !task.allStepsDone) {
            "Продолжай. Выполни шаг ${task.step}/${task.total}: ${task.current}"
        } else null

    // ── Requests ──────────────────────────────────────────────────────

    private fun capturePlan(
        task: TaskData,
        statement: String,
        plan: List<String>
    ): TransitionDecision =
        if (plan.isEmpty() || task.state != TaskState.PLANNING) TransitionDecision.Ignore
        else TransitionDecision.Apply(
            task.copy(
                // A blank statement leaves the previous title standing. Revising the steps without
                // restating the task is a legitimate second `[PLAN:]`, and dropping the title there
                // would hand the Arbiter back the greeting the chat opened with.
                title   = statement.ifBlank { task.title },
                plan    = plan,
                total   = plan.size,
                hasPlan = true
            )
        )

    private fun submitPlan(task: TaskData): TransitionDecision = when {
        task.state != TaskState.PLANNING -> TransitionDecision.Ignore
        // Checked before the Arbiter is called, not after: an approval the code would then refuse
        // cost a real request and printed "план принят" next to "план ещё не сформирован".
        !task.hasPlan -> TransitionDecision.Rejected(
            task.state, TaskState.EXECUTION,
            "Арбитру нечего проверять: актуального плана нет. Попросите план и подтвердите снова."
        )
        else -> TransitionDecision.NeedsArbiter(task.plan)
    }

    private fun stepDone(task: TaskData): TransitionDecision {
        // A stray tag in another phase used to increment and persist the step counter, and a
        // rework pass has no steps left to walk.
        if (task.state != TaskState.EXECUTION || task.reworkNote.isNotBlank()) {
            return TransitionDecision.Ignore
        }
        val advanced = task.withStepAdvanced()
        return if (advanced.allStepsDone) {
            // The terminal condition belongs to code, not to the model remembering a tag.
            // Waiting for [NEXT: VALIDATION] stranded the task at "Шаг 6/5" with no way out.
            advance(advanced, TaskState.VALIDATION, reason = "все шаги выполнены")
        } else {
            TransitionDecision.Apply(advanced, trigger = continueTrigger(advanced))
        }
    }

    private fun reworkFinished(task: TaskData): TransitionDecision =
        if (task.state == TaskState.EXECUTION && task.reworkNote.isNotBlank()) {
            advance(task, TaskState.VALIDATION, reason = "доработка выполнена")
        } else TransitionDecision.Ignore

    /** A raw `[NEXT: X]` from the model. */
    private fun requestedAdvance(task: TaskData, to: TaskState, reason: String): TransitionDecision =
        // PLANNING → EXECUTION is the Arbiter's transition and only its verdict may perform it.
        // A raw tag used to reach it through the topology check alone, bypassing the gate this
        // whole day exists to install.
        if (task.state == TaskState.PLANNING && to == TaskState.EXECUTION) {
            TransitionDecision.Rejected(
                task.state, to,
                "Переход PLANNING → EXECUTION возможен только через арбитра. Подтвердите план в чате."
            )
        } else advance(task, to, reason)

    // ── The transition itself ─────────────────────────────────────────

    private fun advance(task: TaskData, to: TaskState, reason: String = ""): TransitionDecision {
        // Guard 1 — canonical topology.
        when (val result = TransitionGuard.validate(task.state, to)) {
            is TransitionResult.Rejected -> return TransitionDecision.Rejected(task.state, to, result.reason)
            is TransitionResult.Allowed  -> {}
        }

        // Guard 2 — a plan must exist before anyone executes it.
        if (task.state == TaskState.PLANNING && to == TaskState.EXECUTION && !task.hasPlan) {
            return TransitionDecision.Rejected(
                task.state, to,
                "Переход PLANNING → EXECUTION заблокирован: план ещё не сформирован. " +
                "Дождитесь плана и подтвердите переход."
            )
        }

        // Guard 3 — every step must be done first. Without it a [NEXT: VALIDATION] emitted at
        // step 2 of 5 skipped the rest of the plan. A rework is exempt: it never re-walks the
        // plan, so `done` cannot grow while it runs and the guard would be unsatisfiable —
        // an EXECUTION with no exit at all.
        if (task.state == TaskState.EXECUTION && to == TaskState.VALIDATION &&
            task.reworkNote.isBlank() && !task.allStepsDone
        ) {
            return TransitionDecision.Rejected(
                task.state, to,
                "Переход EXECUTION → VALIDATION заблокирован: выполнено ${task.done.size} из ${task.total} шагов."
            )
        }

        // Guard 4 — both sides of the rework loop are automatic, so without a ceiling a
        // disagreeing validator burns API calls forever.
        if (task.state == TaskState.VALIDATION && to == TaskState.EXECUTION &&
            task.reworkCount >= MAX_REWORKS
        ) {
            return TransitionDecision.Rejected(
                task.state, to,
                "Лимит доработок исчерпан ($MAX_REWORKS). Проверьте результат вручную, " +
                "уточните замечания в чате или сбросьте задачу."
            )
        }

        val next = task.transitioned(to, reason)
        return TransitionDecision.Apply(
            task    = next,
            trigger = triggerFor(next)
        )
    }

    private fun TaskData.transitioned(to: TaskState, reason: String): TaskData = when {
        // A fresh plan handed to the executor: start at step 1 with a clean slate.
        state == TaskState.PLANNING && to == TaskState.EXECUTION -> copy(
            state = to, total = plan.size.coerceAtLeast(1),
            step = 1, current = plan.firstOrNull().orEmpty(),
            done = emptyList(), hasPlan = false,
            reworkNote = "", reworkCount = 0
        )

        // Rework: keep what was already done and carry the critique into the prompt. Resetting to
        // step 1 with an empty `done` made the executor redo everything with strictly less
        // information than the run that had just been rejected. The note must never be blank —
        // a blank one falls back to the step-walking prompt, which at this point would ask for
        // step N/N with an empty step name.
        state == TaskState.VALIDATION && to == TaskState.EXECUTION -> copy(
            state       = to,
            reworkNote  = reason.ifBlank {
                "Валидация вернула работу на доработку без конкретных замечаний. " +
                "Перепроверь соответствие плану и инвариантам и исправь найденное."
            },
            reworkCount = reworkCount + 1
        )

        // Rollback to planning: the executor declared the plan unworkable, so it stops being the
        // current plan. hasPlan stays false until a fresh [PLAN:] arrives — otherwise the
        // identical rejected plan could be resubmitted and re-approved unchanged. (Contrast an
        // Arbiter rejection, which leaves hasPlan alone: the plan there is still the one on the
        // table, the user just has to refine it.)
        state == TaskState.EXECUTION && to == TaskState.PLANNING ->
            copy(state = to, hasPlan = false, reworkNote = "")

        // Leaving EXECUTION for review: the critique has been acted on, drop it.
        state == TaskState.EXECUTION && to == TaskState.VALIDATION ->
            copy(state = to, reworkNote = "")

        else -> copy(state = to)
    }

    private fun TaskData.withStepAdvanced(): TaskData {
        val newDone = done + current
        val allDone = newDone.size >= total
        val newStep = if (allDone) total else step + 1
        return copy(
            step    = newStep,
            done    = newDone,
            // step is clamped to total: "Шаг 6/5" is not representable, and completion is
            // signalled by allStepsDone instead of by an out-of-range counter.
            current = if (allDone) "" else plan.getOrElse(newStep - 1) { "" }
        )
    }

    private fun triggerFor(task: TaskData): String? = when (task.state) {
        TaskState.EXECUTION  ->
            if (task.reworkNote.isNotBlank()) "Доработай результат по замечаниям валидации."
            else "Начни выполнение шага 1: ${task.current}"
        TaskState.VALIDATION -> "Проверь выполненные шаги."
        TaskState.DONE       -> "Подведи итог."
        else -> null
    }
}

// ── Vocabulary ────────────────────────────────────────────────────────

/** Something that happened and might move the task. The machine decides whether it does. */
sealed interface TransitionRequest {
    /** A `[PLAN:]` tag was parsed. */
    data class PlanCaptured(val task: String, val plan: List<String>) : TransitionRequest
    /** The user confirmed the plan. Routing to the Arbiter is the machine's answer. */
    data object PlanSubmitted : TransitionRequest
    /** The Arbiter answered. Only its approval can perform PLANNING → EXECUTION. */
    data class ArbiterVerdict(val approved: Boolean) : TransitionRequest
    /** The user confirmed the review. */
    data object ValidationSubmitted : TransitionRequest
    /** The model reported a plan step complete. */
    data object StepDone : TransitionRequest
    /** A rework turn produced its answer. */
    data object ReworkFinished : TransitionRequest
    /** A raw `[NEXT: X]` from the model. */
    data class Advance(val to: TaskState, val reason: String = "") : TransitionRequest
}

sealed interface TransitionDecision {
    /** Refused, with a reason the user will see. A refusal is never a silent no-op. */
    data class Rejected(val from: TaskState, val attempted: TaskState, val reason: String) : TransitionDecision

    /** PLANNING → EXECUTION needs an independent approval before it may happen. */
    data class NeedsArbiter(val plan: List<String>) : TransitionDecision

    /**
     * The task moved. [trigger] is the message that starts the next turn, if any.
     *
     * Not every Apply is a phase change — a plan capture and a step advance leave the state as it
     * was. A caller that has to tell the two apart compares [task].state with the state it passed
     * into [TaskMachine.decide]; there is no separate flag to keep in sync.
     */
    data class Apply(
        val task: TaskData,
        val trigger: String? = null
    ) : TransitionDecision

    /** The request does not apply in this state. */
    data object Ignore : TransitionDecision
}
