package com.berg.airapp.day15.agent

import com.berg.airapp.day15.api.StreamChunk
import com.berg.airapp.day15.api.LlmClient
import com.berg.airapp.day15.api.dto.MessageDto
import com.berg.airapp.day15.data.TaskRepository
import com.berg.airapp.day15.domain.ArbiterUnavailable
import com.berg.airapp.day15.domain.ChatMessage
import com.berg.airapp.day15.domain.InvariantCheckResult
import com.berg.airapp.day15.domain.InvariantChecker
import com.berg.airapp.day15.domain.InvariantViolation
import com.berg.airapp.day15.domain.LlmCallLog
import com.berg.airapp.day15.domain.LoggedMessage
import com.berg.airapp.day15.domain.MessageType
import com.berg.airapp.day15.domain.ParsedInvariant
import com.berg.airapp.day15.domain.RejectedTransitionEvent
import com.berg.airapp.day15.domain.TagParser
import com.berg.airapp.day15.domain.TaskData
import com.berg.airapp.day15.domain.TaskMachine
import com.berg.airapp.day15.domain.TaskState
import com.berg.airapp.day15.domain.TransitionDecision
import com.berg.airapp.day15.domain.TransitionRequest
import com.berg.airapp.day15.domain.Verdict
import com.berg.airapp.day15.domain.prompt.TransitionPrompts
import com.berg.airapp.day15.memory.InvariantExtractor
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
    private val extractor: InvariantExtractor,
    private val store: TransitionStore,
    private val callLogs: CallLogRecorder,
    parentScope: CoroutineScope
) {

    private companion object {
        const val WINDOW_SIZE = 10

        /**
         * The Arbiter needs at least one message — the Claude API rejects an empty list — but
         * must never see the conversation. That this is a constant is the isolation guarantee.
         */
        val ARBITER_STUB = listOf(MessageDto(role = "user", content = "Оцени."))
    }

    private val scope = CoroutineScope(
        parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext.job)
    )

    private val turns = Channel<Turn>(Channel.UNLIMITED)

    /** The turn currently being served, so [stop] can interrupt it without killing the consumer. */
    private var running: Job? = null

    /** Memory extraction runs alongside the next turn rather than delaying it. */
    private var memoryJob: Job? = null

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

    /** Interrupts the whole pipeline: the running turn, everything queued, and the extractor. */
    fun stop() {
        while (turns.tryReceive().isSuccess) { /* drop queued work */ }
        running?.cancel()
        memoryJob?.cancel()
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

        val messages = buildContextMessages(task)
        val system   = buildSystem(task)
        val log = LlmCallLog(
            index        = callLogs.nextIndex(),
            phase        = phase,
            maxTokens    = TransitionPrompts.maxTokensFor(task.state),
            systemPrompt = system,
            messages     = messages.toLogged()
        )

        var inputTokens  = 0
        var outputTokens = 0
        var accumulated  = ""
        var failure: Throwable? = null

        // No cancellation handler here on purpose: cancellation is delivered on resume, i.e.
        // after the caller that cancelled has already set up the next turn's display state.
        // Clearing streamingText/isLoading here would wipe the newer turn's spinner. Every
        // cancel site resets the display itself.
        api.stream(system, messages, log.maxTokens)
            .onEach { chunk ->
                when (chunk) {
                    is StreamChunk.Text -> {
                        accumulated += chunk.value
                        store.update { it.copy(streamingText = TagParser.stripPartial(accumulated), isLoading = false) }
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
        if (cause != null || accumulated.isEmpty()) {
            // A failed call is still a call: record it so the export shows what happened. An
            // empty-but-successful stream gets a reason too — it stops the orchestration just as
            // hard, and used to leave a log entry with neither response nor error.
            val reason = cause?.errorMessage() ?: "Пустой ответ модели — ни одного текстового блока"
            callLogs.record(log.copy(rawResponse = accumulated, error = reason))
            store.update {
                it.copy(
                    streamingText = "",
                    isLoading     = false,
                    error         = it.error ?: reason,
                    callCount     = callLogs.count
                )
            }
            return
        }

        val answer = ChatMessage(
            role         = "assistant",
            content      = TagParser.strip(accumulated),
            phase        = phase,
            inputTokens  = inputTokens,
            outputTokens = outputTokens
        )
        repository.appendMessage(taskId, answer)
        callLogs.record(log.copy(rawResponse = accumulated, inputTokens = inputTokens, outputTokens = outputTokens))
        // One atomic update: the streaming bubble is cleared in the same frame the finished
        // message appears. Clearing earlier left a window where the answer was in neither
        // streamingText nor messages, and the composer briefly re-opened mid-turn.
        store.update {
            it.copy(
                messages      = it.messages + answer,
                callCount     = callLogs.count,
                streamingText = "",
                isLoading     = false,
                isSettling    = true
            )
        }

        try {
            onResponseComplete(taskId, accumulated, phase, isRetry, log.index, autoTriggered)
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
        rawText: String,
        phase: String,
        isRetry: Boolean,
        logIndex: Int,
        autoTriggered: Boolean
    ) {
        // Invariants and the plan are facts the response carries. Gating them behind the retry
        // decision meant a planning answer that both stated the plan and tripped a keyword check
        // lost the plan entirely.
        if (phase == TaskState.PLANNING.name) {
            val tags = TagParser.parse(rawText)
            saveInvariants(taskId, tags.invariants, phase)
            dispatch(TransitionRequest.PlanCaptured(tags.task, tags.plan))
        }

        val retryScheduled = enforceInvariants(taskId, rawText, isRetry, phase, logIndex, autoTriggered)
        if (!retryScheduled) handleTags(taskId, rawText)

        // Extract from the phase this response belonged to: handleTags may have just changed the
        // phase, and the new one has no messages yet. Auto-triggered turns are skipped — they are
        // the bulk of an N-step plan and each extraction costs two extra LLM calls.
        if (!autoTriggered) updateMemory(taskId, phase)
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
                task         = decision.task,
                planRejected = false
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

    private suspend fun handleTags(taskId: String, rawText: String) {
        val task = store.value.task ?: return
        val tags = TagParser.parse(rawText)

        // A tag that exists only inside a fence would otherwise be a completely silent no-op:
        // ignored by the parser and hidden from the chat by TagParser.strip. Say so instead.
        if (tags.fencedTagIgnored) {
            reject(
                task.state, task.state,
                "Служебный тег пришёл внутри блока кода и был проигнорирован. " +
                "Попросите агента повторить его обычной строкой."
            )
        }

        // [STEP DONE] → advance the plan.
        var resumeTrigger: String? = null
        if (tags.stepDone) {
            when (val decision = TaskMachine.decide(task, TransitionRequest.StepDone)) {
                is TransitionDecision.Apply -> {
                    val steppedWithinPlan = decision.task.state == task.state
                    if (!steppedWithinPlan || tags.next == null) {
                        apply(decision)
                        return
                    }
                    // A co-emitted [NEXT: X] must not be swallowed — it gets its turn below and is
                    // either performed or visibly refused. This turn's trigger is held back so the
                    // two do not both queue a turn, and replayed if the tag is refused: otherwise
                    // the run went idle mid-plan with the step already advanced.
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

        // [PLAN_SUBMITTED] → the user confirmed → the machine routes it to the Arbiter.
        if (current.state == TaskState.PLANNING && tags.planSubmitted) {
            dispatch(TransitionRequest.PlanSubmitted)
            return
        }

        // [VALIDATION_SUBMITTED] → the user confirmed the review.
        // The validation agent knows nothing about DONE — routing is code's job.
        if (current.state == TaskState.VALIDATION && tags.validationSubmitted) {
            dispatch(TransitionRequest.ValidationSubmitted)
            return
        }

        // [NEXT: X]
        val next = tags.next
        if (next != null) {
            val target = runCatching { TaskState.valueOf(next.target) }.getOrNull()
            val applied = if (target == null) {
                // An unknown target used to be dropped silently, which is exactly what this day
                // exists to prevent.
                reject(
                    current.state, current.state,
                    "Запрошено неизвестное состояние «${next.target}» — переход отклонён."
                )
                false
            } else {
                dispatch(TransitionRequest.Advance(target, next.reason))
            }
            if (!applied) resumeTrigger?.let { enqueue(Turn.Auto(taskId, it)) }
            return
        }

        // A rework turn closes in code — [STEP DONE] is disabled during rework, so the only other
        // exit would be a tag the model may never emit. Last, so an explicit [NEXT: X] above wins
        // and the EXECUTION → PLANNING rollback stays reachable mid-rework.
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
        rawText: String,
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

        val violations = InvariantChecker.validate(TagParser.strip(rawText), invariants, phase)
        val checkResults = invariants.filter { it.hasCodeCheck }.map { inv ->
            val violation = violations.find { it.invariant.key == inv.key }
            InvariantCheckResult(key = inv.key, pass = violation == null, reason = violation?.reason ?: "")
        }
        if (checkResults.isNotEmpty()) callLogs.attachInvariantResults(logIndex, checkResults)

        if (violations.isEmpty()) return false

        if (alreadyRetried) {
            // One retry, and no more: a model that did not fix it the first time returned a
            // byte-identical answer the second, so asking again only burns calls. What is left is
            // to tell the user — in the chat, under the answer that broke the rule. The notice is
            // kept out of the model's window in [buildContextMessages]; it asks for nothing, and
            // in the context it would read as a complaint sitting in front of the next step.
            val notice = ChatMessage(
                role    = "user",
                content = buildFinalViolationNotice(violations),
                phase   = store.value.task?.state?.name.orEmpty(),
                type    = MessageType.INVARIANT_FINAL
            )
            repository.appendMessage(taskId, notice)
            store.update { it.copy(messages = it.messages + notice) }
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

    /** The same violations, worded as a report to the user rather than as an instruction. */
    private fun buildFinalViolationNotice(violations: List<InvariantViolation>): String = buildString {
        append("⛔ Инвариант нарушен — повторная попытка не помогла:\n\n")
        violations.forEach { v ->
            append("• [${v.invariant.key}] ${v.invariant.description}: ${v.reason}\n")
        }
    }.trimEnd()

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
            val system = TransitionPrompts.arbiter(taskDescription(task), task.plan, store.value.invariants)
            val log = LlmCallLog(
                index        = callLogs.nextIndex(),
                phase        = "ARBITER",
                maxTokens    = TransitionPrompts.ARBITER_MAX_TOKENS,
                systemPrompt = system,
                messages     = ARBITER_STUB.toLogged()
            )

            val result  = callSilent(system, TransitionPrompts.ARBITER_MAX_TOKENS)
            val raw     = result.getOrDefault("")
            val verdict = result.fold(
                onSuccess = ::parseVerdict,
                onFailure = { ArbiterVerdict.Unavailable(it.errorMessage()) }
            )

            callLogs.record(log.copy(
                rawResponse = raw,
                error       = (verdict as? ArbiterVerdict.Unavailable)?.cause.orEmpty()
            ))
            store.update { it.copy(callCount = callLogs.count) }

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
     * Silent LLM call — no UI messages, no streaming display. Used by the Arbiter.
     *
     * Returns a [Result] instead of a bare String: a swallowed error used to read back as an empty
     * response, which parsed as "no verdict" and was reported as a plan-quality rejection.
     */
    private suspend fun callSilent(system: String, maxTokens: Int): Result<String> {
        val accumulated = StringBuilder()
        return try {
            api.stream(system, ARBITER_STUB, maxTokens)
                .onEach { chunk -> if (chunk is StreamChunk.Text) accumulated.append(chunk.value) }
                .collect {}
            Result.success(accumulated.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** An unparseable verdict is [ArbiterVerdict.Unavailable], never a rejection. */
    private fun parseVerdict(raw: String): ArbiterVerdict =
        when (val verdict = TagParser.parseVerdict(raw)) {
            is Verdict.Ok       -> ArbiterVerdict.Approved
            is Verdict.Rejected -> ArbiterVerdict.Rejected(verdict.reason)
            null                -> ArbiterVerdict.Unavailable("арбитр не вернул вердикт в ожидаемом формате")
        }

    private sealed interface ArbiterVerdict {
        data object Approved : ArbiterVerdict
        data class Rejected(val reason: String) : ArbiterVerdict
        data class Unavailable(val cause: String) : ArbiterVerdict
    }

    // ── Memory ────────────────────────────────────────────────────────

    /**
     * Best-effort enrichment: two extra LLM calls after a user turn.
     *
     * Runs outside the turn queue so it does not delay the next turn, but is tracked so Stop and
     * Reset can interrupt it.
     *
     * Windowed like the turn itself. It used to send the whole phase — every auto-triggered step
     * and every code block in it — twice per user turn, and neither call appears in the transcript
     * or in the token counters, so the cost was both quadratic in the number of turns and
     * invisible. The window is enough because the extractor is not asked to read the history from
     * scratch: it receives the accumulated profile and working context and updates them, so
     * anything older has already been folded into the maps it is given.
     */
    private fun updateMemory(taskId: String, phase: String) {
        memoryJob?.cancel()
        memoryJob = scope.launch {
            store.update { it.copy(isExtracting = true) }
            try {
                if (store.value.task?.id != taskId) return@launch
                val messages = store.value.messages
                    .filter { it.phase == phase }
                    .takeLast(WINDOW_SIZE)
                    .map { it.toApiDto() }
                if (messages.isEmpty()) return@launch

                val (newProfile, newWorking) = extractor.updateFromChat(
                    messages       = messages,
                    currentProfile = store.value.profileFields,
                    currentWorking = store.value.workingFacts
                )

                // The task may have been reset while the extractor was running — writing now would
                // resurrect rows for a task that no longer exists.
                if (store.value.task?.id != taskId) return@launch

                repository.saveFacts(taskId, newProfile, newWorking)
                store.update { current ->
                    current.copy(
                        profileFields = if (newProfile.isNotEmpty()) current.profileFields + newProfile else current.profileFields,
                        workingFacts  = if (newWorking.isNotEmpty()) current.workingFacts + newWorking else current.workingFacts
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never fatal, and never clobber a more relevant error from the main stream.
                store.update { s -> s.copy(error = s.error ?: "Память не обновлена: ${e.errorMessage()}") }
            } finally {
                store.update { it.copy(isExtracting = false) }
            }
        }
    }

    // ── Prompt and context ────────────────────────────────────────────

    /**
     * What the task actually is, as opposed to what the chat happened to open with.
     *
     * [TaskData.title] is the user's first message, verbatim and forever — a conversation that
     * starts with "привет" carries that as its task for the rest of the run. The memory extractor
     * refines it into `workingFacts["task"]` once the real request is clear, and EXECUTION,
     * VALIDATION and DONE have always read the refined version.
     *
     * The Arbiter did not, and it is the one caller that cannot recover on its own: by design it
     * sees the task and the plan and never the conversation, so a greeting in the title left it
     * judging a sorting plan against the word "привет" and rejecting it — correctly, on the
     * information it had.
     */
    private fun taskDescription(task: TaskData): String =
        store.value.workingFacts["task"]?.takeIf { it.isNotBlank() } ?: task.title

    private fun buildSystem(task: TaskData): String {
        val s          = store.value
        val taskDesc   = taskDescription(task)
        val invariants = s.invariants
        return when (task.state) {
            TaskState.PLANNING   -> TransitionPrompts.planning(s.profileFields, task.title, invariants)
            TaskState.EXECUTION  -> TransitionPrompts.execution(
                s.profileFields, taskDesc,
                task.step, task.total, task.current,
                task.plan, task.done, s.workingFacts,
                invariants, task.reworkNote
            )
            TaskState.VALIDATION -> TransitionPrompts.validation(taskDesc, task.plan, task.done, invariants)
            TaskState.DONE       -> TransitionPrompts.done(taskDesc, invariants)
            TaskState.IDLE       -> ""
        }
    }

    private fun buildContextMessages(task: TaskData): List<MessageDto> {
        // The chat list is also the model's context, so a message the user must see is a message
        // the model reads. INVARIANT_FINAL is the one kind addressed to the user alone, and it is
        // dropped here — the direction AUTO_TRIGGER already covers the other way round, being sent
        // to the model and hidden from the screen.
        val all = store.value.messages.filter { it.type != MessageType.INVARIANT_FINAL }
        val window = when (task.state) {
            TaskState.VALIDATION -> {
                val execMsgs = all.filter { it.phase == TaskState.EXECUTION.name }.takeLast(WINDOW_SIZE)
                // Windowed too: across repeated VALIDATION ↔ EXECUTION rounds this list grew
                // without bound against a 2048-token budget.
                val valMsgs = all.filter { it.phase == TaskState.VALIDATION.name }.takeLast(WINDOW_SIZE)
                execMsgs + valMsgs
            }
            else -> all.filter { it.phase == task.state.name }.takeLast(WINDOW_SIZE)
        }
        val conversation = window.map { it.toApiDto() }.asValidConversation()
        // The API rejects an empty messages array; fall back to the task itself.
        return conversation.ifEmpty { listOf(MessageDto(role = "user", content = task.title)) }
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

    /** The call log keeps its own value type, so it does not depend on the transport DTO. */
    private fun List<MessageDto>.toLogged() = map { LoggedMessage(it.role, it.content) }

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
