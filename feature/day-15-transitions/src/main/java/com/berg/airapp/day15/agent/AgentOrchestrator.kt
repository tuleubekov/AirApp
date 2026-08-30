package com.berg.airapp.day15.agent

import com.berg.airapp.day15.api.StreamChunk
import com.berg.airapp.day15.api.LlmClient
import com.berg.airapp.day15.api.LlmResponse
import com.berg.airapp.day15.api.dto.MessageDto
import com.berg.airapp.day15.api.dto.ToolDto
import com.berg.airapp.day15.data.TaskRepository
import com.berg.airapp.day15.domain.AgentTool
import com.berg.airapp.day15.domain.AgentTools
import com.berg.airapp.day15.domain.ArbiterProtocol
import com.berg.airapp.day15.domain.ArbiterUnavailable
import com.berg.airapp.day15.domain.ChatMessage
import com.berg.airapp.day15.domain.ContextWindow
import com.berg.airapp.day15.domain.FactScope
import com.berg.airapp.day15.domain.InvariantCheckResult
import com.berg.airapp.day15.domain.InvariantChecker
import com.berg.airapp.day15.domain.InvariantConflict
import com.berg.airapp.day15.domain.InvariantViolation
import com.berg.airapp.day15.domain.LlmCallLog
import com.berg.airapp.day15.domain.LoggedMessage
import com.berg.airapp.day15.domain.LoggedTool
import com.berg.airapp.day15.domain.LoggedToolCall
import com.berg.airapp.day15.domain.MessageType
import com.berg.airapp.day15.domain.ParsedInvariant
import com.berg.airapp.day15.domain.RejectedTransitionEvent
import com.berg.airapp.day15.domain.TaskData
import com.berg.airapp.day15.domain.TaskMachine
import com.berg.airapp.day15.domain.TaskState
import com.berg.airapp.day15.domain.ToolInvocation
import com.berg.airapp.day15.domain.TransitionDecision
import com.berg.airapp.day15.domain.TransitionRequest
import com.berg.airapp.day15.domain.Verdict
import com.berg.airapp.day15.domain.prompt.TransitionPrompts
import com.berg.airapp.day15.presentation.TransitionStore
import com.berg.airapp.day15.presentation.TransitionUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * The agent loop: everything that talks to the model and reacts to what it says.
 *
 * **One turn at a time, structurally.** Turns go through a channel with a single consumer, so
 * "a turn is in flight" is a property of the queue rather than of a nullable Job that three call
 * sites were free to overwrite. A follow-up — the next plan step, an invariant retry, the
 * post-Arbiter auto-trigger — is *enqueued* from the completion of the turn before it and starts
 * only once that turn has finished. Two streams writing the same bubble is no longer a thing the
 * code can express.
 *
 * The transition rules live in [TaskMachine]; this class turns its decisions into persistence,
 * banners and the next turn.
 */
class AgentOrchestrator(
    private val api: LlmClient,
    private val repository: TaskRepository,
    private val store: TransitionStore,
    private val callLogs: CallLogRecorder,
    parentScope: CoroutineScope
) {

    private companion object {
        /**
         * Ceiling per memory scope.
         *
         * Both maps ride along in every system prompt for the rest of the task, and nothing ever
         * removed a key: under the extractor they grew on their own, one model-invented key per
         * turn. A tool grows them far more slowly — the model has to mean it — but "slower" is
         * not a bound, and an unbounded thing in every prompt is what this stage is about.
         */
        const val MAX_FACTS_PER_SCOPE = 12

        /**
         * The Arbiter needs at least one message — the Claude API rejects an empty list — but
         * must never see the conversation. That this is a constant is the isolation guarantee.
         */
        val ARBITER_STUB = listOf(MessageDto(role = "user", content = "Оцени."))
    }

    private val scope = CoroutineScope(
        parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext.job)
    )

    /** The request's own encoder shape: no pretty-printing, defaults omitted. */
    private val compactJson = Json
    private val prettyJson = Json { prettyPrint = true }

    private val turns = Channel<Turn>(Channel.UNLIMITED)

    /** The turn currently being served, so [stop] can interrupt it without killing the consumer. */
    private var running: Job? = null

    /** Guards against a cancelled Arbiter call clearing the flag of the one that replaced it. */
    private var arbiterGeneration = 0

    init {
        scope.launch {
            for (turn in turns) {
                running = launch { guarded { serve(turn) } }
                running?.join()
            }
        }
    }

    private sealed interface Turn {
        val taskId: String
        /** The user's own message is already in the state; this turn answers it. */
        data class Chat(override val taskId: String, val isRetry: Boolean, val autoTriggered: Boolean) : Turn
        /** An orchestration prompt the app writes itself ("Продолжай…", "Проверь…"). */
        data class Auto(override val taskId: String, val trigger: String) : Turn
        /** The plan-approval call. Not a chat turn: nothing is streamed or shown. */
        data class Arbitrate(override val taskId: String) : Turn
    }

    // ── Entry points ──────────────────────────────────────────────────

    fun startTask(title: String) {
        val task = TaskData(title = title, state = TaskState.PLANNING)
        val first = ChatMessage(role = "user", content = title, phase = TaskState.PLANNING.name)
        store.update { it.copy(task = task, messages = listOf(first), isLoading = true, error = null) }
        scope.launch {
            guarded {
                repository.createTask(task)
                repository.appendMessage(task.id, first)
            }
            enqueue(Turn.Chat(task.id, isRetry = false, autoTriggered = false))
        }
    }

    fun sendUserMessage(text: String) {
        val task = store.value.task ?: return
        val message = ChatMessage(role = "user", content = text, phase = task.state.name)
        // A new user turn supersedes whatever the agent was doing on its own.
        stop()
        store.update {
            it.copy(
                messages      = it.messages + message,
                isLoading     = true,
                streamingText = "",   // drop the bubble of the turn just cancelled
                error         = null
            )
        }
        scope.launch {
            guarded { repository.appendMessage(task.id, message) }
            enqueue(Turn.Chat(task.id, isRetry = false, autoTriggered = false))
        }
    }

    /** Re-runs a plan approval that failed for transport reasons. */
    fun retryArbiter() {
        val taskId = store.value.task?.id ?: return
        store.update { it.copy(arbiterUnavailable = null) }
        enqueue(Turn.Arbitrate(taskId))
    }

    /** Interrupts the whole pipeline: the running turn and everything queued behind it. */
    fun stop() {
        while (turns.tryReceive().isSuccess) { /* drop queued work */ }
        running?.cancel()
        store.update { it.copy(streamingText = "", isLoading = false, isSettling = false, isArbiterChecking = false) }
    }

    private fun enqueue(turn: Turn) {
        // Raised here rather than when the turn starts: the queue hands over on a dispatch, and
        // an idle-looking composer in that gap is what let a user message supersede a follow-up.
        store.update { it.copy(isLoading = true) }
        turns.trySend(turn)
    }

    // ── The turn ──────────────────────────────────────────────────────

    private suspend fun serve(turn: Turn) {
        when (turn) {
            is Turn.Chat -> streamTurn(turn.taskId, turn.isRetry, turn.autoTriggered)
            is Turn.Auto -> {
                val task = store.value.task ?: return
                if (task.id != turn.taskId) return
                val message = ChatMessage(
                    role = "user", content = turn.trigger,
                    phase = task.state.name, type = MessageType.AUTO_TRIGGER
                )
                repository.appendMessage(turn.taskId, message)
                store.update { it.copy(messages = it.messages + message) }
                streamTurn(turn.taskId, isRetry = false, autoTriggered = true)
            }
            is Turn.Arbitrate -> arbitrate(turn.taskId)
        }
    }

    private suspend fun streamTurn(taskId: String, isRetry: Boolean, autoTriggered: Boolean) {
        val task = store.value.task ?: return
        if (task.id != taskId) return
        val phase = task.state.name

        val context  = buildContextMessages(task)
        val messages = context.messages
        val system   = buildSystem(task)
        val tools    = AgentTools.forTask(task)
        val log = LlmCallLog(
            index           = callLogs.nextIndex(),
            phase           = phase,
            maxTokens       = TransitionPrompts.maxTokensFor(task.state),
            systemPrompt    = system,
            messages        = messages.toLogged(),
            offeredTools    = tools.toDto().toLoggedTools(),
            droppedMessages = context.dropped
        )

        var inputTokens  = 0
        var outputTokens = 0
        var accumulated  = ""
        var failure: Throwable? = null
        // Control arrives beside the prose, not inside it. Kept raw for the log, decoded for the
        // machine — a call the protocol cannot read must still be visible, in both places.
        val rawCalls = mutableListOf<LoggedToolCall>()
        val calls = mutableListOf<ToolInvocation>()
        val unreadableCalls = mutableListOf<String>()

        // No cancellation handler here on purpose: cancellation is delivered on resume, i.e.
        // after the caller that cancelled has already set up the next turn's display state.
        // Clearing streamingText/isLoading here would wipe the newer turn's spinner. Every
        // cancel site resets the display itself.
        api.stream(system, messages, log.maxTokens, tools.toDto())
            .onEach { chunk ->
                when (chunk) {
                    is StreamChunk.Text -> {
                        accumulated += chunk.value
                        // Nothing to hold back any more: the prose is only prose, so a partial
                        // tag can no longer crawl across the bubble. Trimmed for the same reason
                        // the finished message is — a response opening on a blank line otherwise
                        // renders with leading gaps that vanish the moment it completes.
                        store.update { it.copy(streamingText = accumulated.trim(), isLoading = false) }
                    }
                    is StreamChunk.ToolCall -> {
                        rawCalls += LoggedToolCall(chunk.name, chunk.input)
                        val invocation = AgentTools.decode(chunk.name, chunk.input)
                        if (invocation != null) calls += invocation else unreadableCalls += chunk.name
                    }
                    is StreamChunk.Usage -> {
                        inputTokens  = chunk.inputTokens
                        outputTokens = chunk.outputTokens
                    }
                }
            }
            .catch { e ->
                failure = e
                store.update { it.copy(error = e.errorMessage()) }
            }
            .collect {}

        val cause = failure
        // A response made entirely of control is still a response: an answer that only calls
        // `report_step_done` carries the whole turn, and treating it as empty would stop the run.
        if (cause != null || (accumulated.isEmpty() && rawCalls.isEmpty())) {
            // A failed call is still a call: record it so the export shows what happened. An
            // empty-but-successful stream gets a reason too — it stops the orchestration just as
            // hard, and used to leave a log entry with neither response nor error.
            val reason = cause?.errorMessage() ?: "Пустой ответ модели — ни текста, ни вызова инструмента"
            // The calls go in even here: a stream that emitted a signal and then broke is the
            // single most useful thing this log can show, and it is the only place the signal
            // survives — the turn is abandoned, so nothing acts on it.
            callLogs.record(log.copy(rawResponse = accumulated, toolCalls = rawCalls, error = reason))
            store.update {
                it.copy(
                    streamingText = "",
                    isLoading     = false,
                    error         = it.error ?: reason
                ).withCallStats()
            }
            return
        }

        val text = accumulated.trim()
        // Only a real message gets a bubble; a pure control turn has nothing to show and an empty
        // one would also enter the context window as a blank assistant turn.
        val answer = text.takeIf { it.isNotEmpty() }?.let {
            ChatMessage(
                role         = "assistant",
                content      = it,
                phase        = phase,
                inputTokens  = inputTokens,
                outputTokens = outputTokens
            )
        }
        answer?.let { repository.appendMessage(taskId, it) }
        callLogs.record(log.copy(
            rawResponse  = accumulated,
            toolCalls    = rawCalls,
            inputTokens  = inputTokens,
            outputTokens = outputTokens
        ))
        // One atomic update: the streaming bubble is cleared in the same frame the finished
        // message appears. Clearing earlier left a window where the answer was in neither
        // streamingText nor messages, and the composer briefly re-opened mid-turn.
        store.update {
            it.copy(
                messages      = answer?.let { msg -> it.messages + msg } ?: it.messages,
                streamingText = "",
                isLoading     = false,
                isSettling    = true
            ).withCallStats()
        }

        try {
            onResponseComplete(taskId, text, calls, unreadableCalls, phase, isRetry, log.index, autoTriggered)
        } finally {
            store.update { it.copy(isSettling = false) }
        }
    }

    /**
     * Decides the single follow-up action for a completed response.
     *
     * Order matters: data capture is not orchestration, so it always runs; then a violation retry
     * takes priority over advancing, because a response that broke a constraint must not count as
     * a completed step.
     */
    private suspend fun onResponseComplete(
        taskId: String,
        text: String,
        calls: List<ToolInvocation>,
        unreadableCalls: List<String>,
        phase: String,
        isRetry: Boolean,
        logIndex: Int,
        autoTriggered: Boolean
    ) {
        // Everything the response *carries* is saved before anything the response *asks for* is
        // considered: gating this behind the retry decision meant a planning answer that both
        // stated the plan and tripped a keyword check lost the plan entirely.
        //
        // Facts, unlike invariants and plans, are not a planning-only affair — the executor
        // records the decisions it makes while working, which is precisely what the extractor
        // could never see, because it was skipped on auto-triggered turns.
        saveFacts(taskId, calls.filterIsInstance<ToolInvocation.RecordFact>())

        if (phase == TaskState.PLANNING.name) {
            saveInvariants(
                taskId,
                calls.filterIsInstance<ToolInvocation.RecordInvariant>().map { it.invariant },
                phase
            )
            // Last wins: re-proposing is how the planner revises, and the tool says so.
            calls.filterIsInstance<ToolInvocation.ProposePlan>().lastOrNull()
                ?.let { dispatch(TransitionRequest.PlanCaptured(it.steps)) }
        }

        val retryScheduled = enforceInvariants(taskId, text, isRetry, phase, logIndex, autoTriggered)
        if (!retryScheduled) handleCalls(taskId, calls, unreadableCalls)
    }

    // ── Transitions ───────────────────────────────────────────────────

    private suspend fun dispatch(
        request: TransitionRequest,
        onApplied: (suspend () -> Unit)? = null
    ): Boolean {
        val task = store.value.task ?: return false
        return when (val decision = TaskMachine.decide(task, request)) {
            is TransitionDecision.Rejected -> {
                reject(decision.from, decision.attempted, decision.reason)
                false
            }
            is TransitionDecision.NeedsArbiter -> { enqueue(Turn.Arbitrate(task.id)); false }
            is TransitionDecision.Apply -> { apply(decision, onApplied); true }
            TransitionDecision.Ignore -> false
        }
    }

    /**
     * Commits a decision.
     *
     * Observable state first: saving is a suspending Room write and therefore a cancellation
     * point, and a cancel landing on its resume would otherwise leave the row transitioned while
     * the screen still showed the old phase.
     *
     * [onApplied] runs after the commit and before the phase's auto-trigger, so an announcement
     * (the Arbiter's "план принят") lands in the right place — and only for a transition that
     * actually happened.
     */
    private suspend fun apply(
        decision: TransitionDecision.Apply,
        onApplied: (suspend () -> Unit)? = null
    ) {
        store.update { current ->
            current.copy(
                task             = decision.task,
                transitionEvents = decision.event
                    ?.let { current.transitionEvents + it } ?: current.transitionEvents,
                planRejected     = false
            )
        }
        repository.saveTask(decision.task)
        onApplied?.invoke()
        decision.trigger?.let { enqueue(Turn.Auto(decision.task.id, it)) }
    }

    /** Every refusal becomes a visible banner — a rejected transition is never a silent no-op. */
    private fun reject(from: TaskState, attempted: TaskState, reason: String) {
        store.update {
            it.copy(
                rejectedTransitions = it.rejectedTransitions +
                    RejectedTransitionEvent(from = from, attempted = attempted, reason = reason)
            )
        }
    }

    /**
     * Turns this response's control signals into at most one transition.
     *
     * The shape is the same as it was under tags — the machine still decides, refusals are still
     * visible — but two whole branches are gone. A phase can no longer name a state, so there is
     * no unknown target to reject; and a signal can no longer hide inside a code fence, so there
     * is no silently-swallowed tag to report. What is left is the ordering that always mattered.
     */
    private suspend fun handleCalls(
        taskId: String,
        calls: List<ToolInvocation>,
        unreadableCalls: List<String>
    ) {
        val task = store.value.task ?: return

        // The model did try to signal. Dropping that quietly is exactly what this day exists to
        // prevent, so an unreadable call is surfaced rather than skipped.
        unreadableCalls.forEach { name ->
            reject(
                task.state, task.state,
                "Вызов «$name» пришёл в нечитаемом виде и был проигнорирован. " +
                "Попросите агента повторить действие."
            )
        }

        // The only transition a phase can request directly. Which state it leads to is fixed by
        // the tool, not named by the model — that is the whole point of the phase-scoped surface.
        val transition = calls.firstOrNull {
            it is ToolInvocation.RequestReplan || it is ToolInvocation.RequestRework
        }

        // report_step_done → advance the plan.
        var resumeTrigger: String? = null
        if (calls.any { it is ToolInvocation.ReportStepDone }) {
            when (val decision = TaskMachine.decide(task, TransitionRequest.StepDone)) {
                is TransitionDecision.Apply -> {
                    val steppedWithinPlan = decision.event == null
                    if (!steppedWithinPlan || transition == null) {
                        apply(decision)
                        return
                    }
                    // A co-emitted transition call must not be swallowed — it gets its turn below
                    // and is either performed or visibly refused. This turn's trigger is held back
                    // so the two do not both queue a turn, and replayed if the call is refused:
                    // otherwise the run went idle mid-plan with the step already advanced.
                    resumeTrigger = decision.trigger
                    apply(decision.copy(trigger = null))
                }
                is TransitionDecision.Rejected -> {
                    reject(decision.from, decision.attempted, decision.reason)
                    return
                }
                else -> {}
            }
        }

        val current = store.value.task ?: return

        // submit_plan → the user confirmed → the machine routes it to the Arbiter.
        if (current.state == TaskState.PLANNING && calls.any { it is ToolInvocation.SubmitPlan }) {
            dispatch(TransitionRequest.PlanSubmitted)
            return
        }

        // submit_review → the user confirmed the review.
        // The validation agent knows nothing about DONE — routing is code's job.
        if (current.state == TaskState.VALIDATION && calls.any { it is ToolInvocation.SubmitReview }) {
            dispatch(TransitionRequest.ValidationSubmitted)
            return
        }

        if (transition != null) {
            val applied = when (transition) {
                is ToolInvocation.RequestReplan ->
                    dispatch(TransitionRequest.Advance(TaskState.PLANNING, transition.reason))
                is ToolInvocation.RequestRework ->
                    dispatch(TransitionRequest.Advance(TaskState.EXECUTION, transition.reason))
                else -> false
            }
            if (!applied) resumeTrigger?.let { enqueue(Turn.Auto(taskId, it)) }
            return
        }

        // A rework turn closes in code — the executor is given no tool to close it, because it has
        // nothing to decide. Last, so an explicit request_replan above wins and the
        // EXECUTION → PLANNING rollback stays reachable mid-rework.
        dispatch(TransitionRequest.ReworkFinished)
    }

    // ── Invariants ────────────────────────────────────────────────────

    private suspend fun saveInvariants(taskId: String, parsed: List<ParsedInvariant>, phase: String) {
        parsed.forEach { inv ->
            // The in-memory copy follows what was actually stored. Replacing it unconditionally
            // let a re-emitted tag without FORBIDDEN= silently disable an existing keyword check
            // for the session, while the row that survives a restart kept the original.
            if (repository.addInvariantIfAbsent(taskId, inv, phase)) {
                store.update { it.copy(invariants = it.invariants + inv.toInvariant()) }
            }
        }
    }

    /** Returns true when a retry turn was queued — the caller must not also advance. */
    private suspend fun enforceInvariants(
        taskId: String,
        text: String,
        alreadyRetried: Boolean,
        phase: String,
        logIndex: Int,
        autoTriggered: Boolean
    ): Boolean {
        // Prose phases: VALIDATION and DONE write reviews/summaries — keyword matching on that
        // text causes false positives. The LLM still sees invariants in the system prompt.
        if (phase == TaskState.VALIDATION.name || phase == TaskState.DONE.name) return false

        val invariants = store.value.invariants
        if (invariants.isEmpty()) return false

        // No prose means nothing was produced to check, and an invariant with a `required` keyword
        // treats the empty string as a violation — so a control-only turn would be sent back to
        // rewrite an answer it never wrote. The tag protocol had the same hole (a response that
        // was nothing but [STEP DONE] stripped down to ""), but there it took a degenerate answer;
        // here a turn that is only a tool call is a shape the protocol deliberately supports.
        if (text.isBlank()) return false

        // The text is already clean prose — control travels in its own channel now, so there is
        // nothing to strip before a keyword check.
        val violations = InvariantChecker.validate(text, invariants, phase)
        val checkResults = invariants.filter { it.hasCodeCheck }.map { inv ->
            val violation = violations.find { it.invariant.key == inv.key }
            InvariantCheckResult(key = inv.key, pass = violation == null, reason = violation?.reason ?: "")
        }
        if (checkResults.isNotEmpty()) callLogs.attachInvariantResults(logIndex, checkResults)

        if (violations.isEmpty()) return false

        if (alreadyRetried) {
            store.update { it.copy(conflictBanners = it.conflictBanners + InvariantConflict(violations = violations, isFinal = true)) }
            return false
        }

        val retryMsg = ChatMessage(
            role    = "user",
            content = buildRetryPrompt(violations),
            phase   = store.value.task?.state?.name.orEmpty(),
            type    = MessageType.INVARIANT_VIOLATION
        )
        repository.appendMessage(taskId, retryMsg)
        store.update { it.copy(messages = it.messages + retryMsg) }
        // The retry inherits the origin of the turn it replaces, so a rework turn that had to be
        // rewritten still closes the rework in code.
        enqueue(Turn.Chat(taskId, isRetry = true, autoTriggered = autoTriggered))
        return true
    }

    private fun buildRetryPrompt(violations: List<InvariantViolation>): String = buildString {
        append("⚠️ Ответ нарушает установленные инварианты:\n\n")
        violations.forEach { v ->
            append("• [${v.invariant.key}] ${v.invariant.description}: ${v.reason}\n")
        }
        append("\nПерепиши ответ, строго соблюдая все инварианты.")
    }

    // ── Arbiter ───────────────────────────────────────────────────────

    /**
     * Routes PLANNING → EXECUTION through the Arbiter LLM.
     *
     * The Arbiter receives only the task, plan and invariants — no conversation history — so
     * "just do it" cannot reach it. Three outcomes, deliberately distinct:
     * - approved  → [TaskMachine] performs the transition, and only then is it announced
     * - rejected  → reason written to chat, stay in PLANNING, plan and hasPlan untouched
     * - unavailable (transport failure or unparseable verdict) → retry banner, nothing persisted
     *
     * Collapsing the third into the second is what made a dropped connection read as a
     * plan-quality judgement and destroy the plan-ready state.
     */
    private suspend fun arbitrate(taskId: String) {
        val task = store.value.task ?: return
        if (task.id != taskId || task.state != TaskState.PLANNING) return
        val generation = ++arbiterGeneration
        store.update { it.copy(isArbiterChecking = true, isLoading = false, arbiterUnavailable = null) }
        try {
            val system = TransitionPrompts.arbiter(task.title, task.plan, store.value.invariants)
            val log = LlmCallLog(
                index        = callLogs.nextIndex(),
                phase        = "ARBITER",
                maxTokens    = TransitionPrompts.ARBITER_MAX_TOKENS,
                systemPrompt = system,
                messages     = ARBITER_STUB.toLogged()
            )

            val result   = askArbiter(system)
            val answer   = result.getOrNull()
            val verdict  = result.fold(
                onSuccess = { readVerdict(it.text) },
                onFailure = { ArbiterVerdict.Unavailable(it.errorMessage()) }
            )

            // The tokens go in even on a failure: a call that broke was still sent and billed,
            // and a log entry claiming it was free is the kind of zero that hides a whole phase.
            callLogs.record(log.copy(
                rawResponse  = answer?.text.orEmpty(),
                inputTokens  = answer?.inputTokens ?: 0,
                outputTokens = answer?.outputTokens ?: 0,
                error        = (verdict as? ArbiterVerdict.Unavailable)?.cause.orEmpty()
            ))
            store.update { it.withCallStats() }

            // Re-read: the plan may have been refined while the Arbiter was thinking, and the
            // task may have been reset. Never write back the pre-call snapshot.
            val fresh = store.value.task
            if (fresh == null || fresh.id != taskId || fresh.state != TaskState.PLANNING) return

            when (verdict) {
                is ArbiterVerdict.Approved ->
                    // Announce only from inside a transition that actually applied.
                    dispatch(TransitionRequest.ArbiterVerdict(approved = true)) {
                        appendAppMessage(
                            taskId, "✅ Арбитр: план принят. Передаю на выполнение.",
                            TaskState.PLANNING, MessageType.ARBITER_APPROVED
                        )
                    }

                is ArbiterVerdict.Rejected -> {
                    // hasPlan is deliberately NOT cleared: the plan still exists, the user refines
                    // it and resubmits. Clearing it made the next submission produce "план принят"
                    // and "план ещё не сформирован" in the same frame, forever.
                    val description = verdict.reason.ifBlank { "План не готов к выполнению — уточните детали." }
                    appendAppMessage(taskId, "❌ Арбитр: $description", TaskState.PLANNING, MessageType.ARBITER_REJECTED)
                    store.update { it.copy(planRejected = true) }
                }

                is ArbiterVerdict.Unavailable ->
                    // Fail closed — an unreviewed plan must not reach EXECUTION — but say so
                    // distinctly and leave the plan intact so the user can just retry.
                    store.update { it.copy(arbiterUnavailable = ArbiterUnavailable(cause = verdict.cause)) }
            }
        } finally {
            // A cancelled call unwinds later than the call that replaced it starts, so only the
            // newest generation is allowed to clear the flag.
            if (generation == arbiterGeneration) {
                store.update { it.copy(isArbiterChecking = false) }
            }
        }
    }

    /**
     * Silent, schema-constrained call — no UI messages, no streaming display.
     *
     * Returns a [Result] rather than a bare String: a swallowed error used to read back as an
     * empty response, which parsed as "no verdict" and was reported as a plan-quality rejection.
     */
    private suspend fun askArbiter(system: String): Result<LlmResponse> = try {
        Result.success(
            api.structured(
                systemPrompt = system,
                userMessage  = ARBITER_STUB.single().content,
                schema       = ArbiterProtocol.SCHEMA,
                maxTokens    = TransitionPrompts.ARBITER_MAX_TOKENS,
                temperature  = TransitionPrompts.ARBITER_TEMPERATURE
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** An unreadable answer is [ArbiterVerdict.Unavailable], never a rejection. */
    private fun readVerdict(raw: String): ArbiterVerdict =
        when (val verdict = ArbiterProtocol.decode(raw)) {
            is Verdict.Ok       -> ArbiterVerdict.Approved
            is Verdict.Rejected -> ArbiterVerdict.Rejected(verdict.reason)
            null                -> ArbiterVerdict.Unavailable("арбитр вернул ответ, который не удалось прочитать")
        }

    private sealed interface ArbiterVerdict {
        data object Approved : ArbiterVerdict
        data class Rejected(val reason: String) : ArbiterVerdict
        data class Unavailable(val cause: String) : ArbiterVerdict
    }

    // ── Memory ────────────────────────────────────────────────────────

    /**
     * Applies the facts this response recorded.
     *
     * Where two LLM calls used to be. The extractor re-read the phase transcript twice after every
     * user message to infer what the model had just been told; the model now says so directly, in
     * the turn it was already taking.
     */
    private suspend fun saveFacts(taskId: String, facts: List<ToolInvocation.RecordFact>) {
        if (facts.isEmpty()) return
        val current = store.value
        val profile = current.profileFields.withFacts(facts, FactScope.PROFILE)
        val working = current.workingFacts.withFacts(facts, FactScope.WORKING)
        if (profile == current.profileFields && working == current.workingFacts) return

        // The complete sets, not a delta: an evicted key has to leave the table too, or a restart
        // would bring it back and the map would climb past its own ceiling.
        repository.saveFacts(taskId, profile, working)
        store.update { it.copy(profileFields = profile, workingFacts = working) }
    }

    /**
     * Merges this turn's facts for one scope and keeps the result bounded.
     *
     * Re-recording an existing key is always allowed and never counts against the ceiling — that
     * is how a fact is corrected, and `Map.plus` leaves an existing key where it was, so a
     * frequently-updated fact cannot outlive newer ones by being refreshed. Only genuinely new
     * keys can push the map over, and then the oldest go.
     */
    private fun Map<String, String>.withFacts(
        facts: List<ToolInvocation.RecordFact>,
        scope: FactScope
    ): Map<String, String> {
        val update = facts.filter { it.scope == scope }.associate { it.key to it.value }
        if (update.isEmpty()) return this
        val merged = this + update
        return if (merged.size <= MAX_FACTS_PER_SCOPE) merged
        else merged.entries.drop(merged.size - MAX_FACTS_PER_SCOPE).associate { it.key to it.value }
    }

    // ── Prompt and context ────────────────────────────────────────────

    private fun buildSystem(task: TaskData): String {
        val s          = store.value
        val invariants = s.invariants
        // Always the user's own words. This used to read `workingFacts["task"] ?: task.title`,
        // which was harmless while only the extractor wrote there by accident — but `record_fact`
        // is a tool the model can aim, and a key named "task" would have silently redefined the
        // job for EXECUTION and VALIDATION. The Arbiter was never exposed (it takes `task.title`
        // by signature); now nothing is. A refined description still reaches the executor — as a
        // working fact under "### Рабочий контекст", where it is visible rather than substituted.
        return when (task.state) {
            TaskState.PLANNING   -> TransitionPrompts.planning(s.profileFields, task.title, invariants)
            TaskState.EXECUTION  -> TransitionPrompts.execution(
                s.profileFields, task.title,
                task.step, task.total, task.current,
                task.plan, task.done, s.workingFacts,
                invariants, task.reworkNote
            )
            TaskState.VALIDATION -> TransitionPrompts.validation(task.title, task.plan, task.done, invariants)
            TaskState.DONE       -> TransitionPrompts.done(task.title, invariants)
            TaskState.IDLE       -> ""
        }
    }

    /** The window as it goes on the wire, plus what the budget had to leave behind. */
    private data class Context(val messages: List<MessageDto>, val dropped: Int)

    private fun buildContextMessages(task: TaskData): Context {
        val selection = ContextWindow.select(store.value.messages, task.state)
        val conversation = selection.messages.map { it.toApiDto() }.asValidConversation()
        // The API rejects an empty messages array; fall back to the task itself.
        return Context(
            messages = conversation.ifEmpty { listOf(MessageDto(role = "user", content = task.title)) },
            dropped  = selection.dropped
        )
    }

    /**
     * Makes a message window acceptable to the Messages API.
     *
     * The API requires the first message to be "user" and roles to alternate; either violation is
     * a hard 400. A plain `takeLast(N)` slice can start on an assistant turn, and the messages this
     * app authors itself — auto-triggers, invariant retries, Arbiter verdicts — all carry role
     * "user", so two user turns in a row are routine. Both used to reach the wire untouched: a long
     * planning conversation started failing on roughly the sixth user turn and never recovered,
     * because the window shape was recomputed identically on every send.
     *
     * Consecutive same-role turns are merged rather than dropped, so no content is lost.
     */
    private fun List<MessageDto>.asValidConversation(): List<MessageDto> {
        val merged = mutableListOf<MessageDto>()
        dropWhile { it.role != "user" }.forEach { msg ->
            val last = merged.lastOrNull()
            if (last != null && last.role == msg.role) {
                merged[merged.lastIndex] = last.copy(content = last.content + "\n\n" + msg.content)
            } else {
                merged += msg
            }
        }
        return merged
    }

    // ── Helpers ───────────────────────────────────────────────────────

    /** Appends a message the app authored itself (Arbiter verdict, invariant retry). */
    private suspend fun appendAppMessage(taskId: String, content: String, phase: TaskState, type: MessageType) {
        val msg = ChatMessage(role = "user", content = content, phase = phase.name, type = type)
        repository.appendMessage(taskId, msg)
        store.update { it.copy(messages = it.messages + msg) }
    }

    /**
     * Publishes the recorder's running totals into the state.
     *
     * One helper rather than three `callCount = callLogs.count` lines, because the count was
     * never the whole story: the screen also shows what the session cost, and it used to compute
     * that by summing the chat bubbles — which structurally cannot see the Arbiter or the
     * extractor. Recording a call and publishing its cost now happen in the same breath.
     */
    private fun TransitionUiState.withCallStats() = copy(
        callCount    = callLogs.count,
        inputTokens  = callLogs.inputTokens,
        outputTokens = callLogs.outputTokens
    )

    /** The call log keeps its own value type, so it does not depend on the transport DTO. */
    private fun List<MessageDto>.toLogged() = map { LoggedMessage(it.role, it.content) }

    /** The catalogue is domain; the wire shape is not. They meet here and nowhere else. */
    private fun List<AgentTool>.toDto() = map {
        ToolDto(name = it.name, description = it.description, inputSchema = it.inputSchema, strict = it.strict)
    }

    /**
     * Records the declarations exactly as the request carries them.
     *
     * Serialised from [ToolDto] rather than re-rendered from [AgentTool], so the log cannot drift
     * from the request: whatever the encoder does with a null `strict` or a renamed field, the log
     * shows the same thing. [compactJson] matches the encoder the HTTP client uses — kotlinx omits
     * defaults and does not pretty-print — so its length is the size actually sent.
     */
    private fun List<ToolDto>.toLoggedTools() = map {
        LoggedTool(
            name  = it.name,
            json  = prettyJson.encodeToString(ToolDto.serializer(), it),
            chars = compactJson.encodeToString(ToolDto.serializer(), it).length
        )
    }

    /** Map to a valid API MessageDto — role must be "user" or "assistant". */
    private fun ChatMessage.toApiDto() =
        MessageDto(role = if (role == "user" || role == "assistant") role else "user", content = content)

    /**
     * Agent work must never take the process down: Room writes and the network calls behind them
     * used to run with no handler anywhere in the chain, so any failure reached the thread's
     * default uncaught-exception handler. Failures surface through the snackbar the UI has.
     */
    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.update { s: TransitionUiState -> s.copy(error = s.error ?: e.errorMessage(), isLoading = false) }
        }
    }

    private fun Throwable.errorMessage() = message ?: "Неизвестная ошибка"
}
