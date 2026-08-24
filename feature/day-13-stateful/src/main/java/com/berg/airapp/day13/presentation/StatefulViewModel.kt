package com.berg.airapp.day13.presentation

import androidx.lifecycle.viewModelScope
import com.berg.airapp.core.presentation.BaseViewModel
import com.berg.airapp.day13.api.StatefulApi
import com.berg.airapp.day13.api.StreamChunk
import com.berg.airapp.day13.api.dto.MessageDto
import com.berg.airapp.day13.db.MessageDao
import com.berg.airapp.day13.db.MessageEntity
import com.berg.airapp.day13.db.ProfileFactDao
import com.berg.airapp.day13.db.ProfileFactEntity
import com.berg.airapp.day13.db.TaskDao
import com.berg.airapp.day13.db.TaskEntity
import com.berg.airapp.day13.db.WorkingFactDao
import com.berg.airapp.day13.db.WorkingFactEntity
import com.berg.airapp.day13.memory.StatefulExtractor
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class StatefulViewModel(
    private val api: StatefulApi,
    private val extractor: StatefulExtractor,
    private val taskDao: TaskDao,
    private val messageDao: MessageDao,
    private val profileFactDao: ProfileFactDao,
    private val workingFactDao: WorkingFactDao
) : BaseViewModel<StatefulUiState>(StatefulUiState()) {

    companion object {
        private const val WINDOW_SIZE = 10

        /** Output token budget per state — sized to the task, not globally capped */
        private fun maxTokensFor(state: TaskState) = when (state) {
            TaskState.PLANNING   -> 4096  // detailed plan + tags at the end
            TaskState.EXECUTION  -> 8192  // code + explanation — no artificial cap
            TaskState.VALIDATION -> 2048  // review is shorter
            TaskState.DONE       -> 1024  // brief summary
            TaskState.IDLE       -> 1024
        }

        // ── Tag patterns ────────────────────────────────────────────────
        private val NEXT_TAG = Regex("""\[NEXT:\s*(\w+)(?:\s+reason=([^\]]*))?\]""", RegexOption.IGNORE_CASE)
        private val PLAN_TAG = Regex("""\[PLAN:\s*([^\]]+)\]""", RegexOption.IGNORE_CASE)
        private val STEP_DONE_TAG = Regex("""\[STEP DONE\]""", RegexOption.IGNORE_CASE)

        // ── System prompts — each agent knows ONLY its own role ────────

        private fun systemPlanning(profile: Map<String, String>, task: String) = buildString {
            append("Ты — агент ПЛАНИРОВАНИЯ. Твоя единственная задача: составить план.\n")
            if (profile.isNotEmpty()) {
                append("\n## Профиль пользователя:\n")
                profile.forEach { (k, v) -> append("• $k: $v\n") }
            }
            append("""

## Запрос пользователя: "$task"

Действия:
1. Если задача непонятна или неполная — задай уточняющие вопросы. Не предлагай план.
2. Когда задача ясна — предложи конкретный план: 3-7 пронумерованных шагов.
3. После финального плана добавь в самый конец одну строку:
   [PLAN: шаг 1|шаг 2|шаг 3]

Больше никаких тегов. Пользователь сам решит когда переходить к выполнению.
Ты НЕ выполняешь задачу. Только планируешь.""")
        }

        private fun systemExecution(
            profile: Map<String, String>, task: String,
            step: Int, total: Int, current: String,
            plan: List<String>, done: List<String>,
            working: Map<String, String>
        ) = buildString {
            append("Ты — агент ВЫПОЛНЕНИЯ. Твоя задача: выполнять шаги плана один за другим.\n")
            if (profile.isNotEmpty()) {
                append("\n## Профиль:\n")
                profile.forEach { (k, v) -> append("• $k: $v\n") }
            }
            append("\n## Задача: \"$task\"")
            append("\n## Текущий шаг $step/$total: $current\n")
            append("\n### Весь план:\n")
            plan.forEachIndexed { i, s -> append("${i + 1}. $s\n") }
            if (done.isNotEmpty()) {
                append("\n### Уже выполнено:\n")
                done.forEach { append("✅ $it\n") }
            }
            if (working.isNotEmpty()) {
                append("\n### Рабочий контекст:\n")
                working.forEach { (k, v) -> append("• $k: $v\n") }
            }
            append("""

Выполни шаг "$current".
По завершении добавь [STEP DONE] в конец ответа.
Когда ВСЕ $total шагов выполнены — добавь [NEXT: VALIDATION].

Ты НЕ проверяешь работу. Только выполняешь шаги.""")
        }

        private fun systemValidation(task: String, plan: List<String>, done: List<String>) = buildString {
            append("Ты — агент ВАЛИДАЦИИ. Твоя единственная задача: проверить выполненную работу.\n")
            append("\n## Задача: \"$task\"\n")
            append("\n## План:\n")
            plan.forEachIndexed { i, s -> append("${i + 1}. $s\n") }
            append("\n## Что выполнено:\n")
            if (done.isEmpty()) append("(ничего)\n")
            else done.forEach { append("✅ $it\n") }
            append("""

СТРОГИЕ ПРАВИЛА:
— Ты ТОЛЬКО рецензент. НЕ пиши код. НЕ исправляй ошибки самостоятельно.
— Дай краткий вывод по каждому пункту плана (не более 300 слов суммарно).
— В самом конце ответа — ОДНА из двух строк:
  • Всё в порядке → [NEXT: DONE]
  • Нужны доработки → [NEXT: EXECUTION reason=что конкретно исправить]""")
        }

        private fun systemDone(task: String) =
            "Задача \"$task\" завершена. Дай краткий итог в 2-3 предложениях: что сделано и каков результат."
    }

    // ── Init ───────────────────────────────────────────────────────────

    init {
        viewModelScope.launch { loadFromDb() }
    }

    private suspend fun loadFromDb() {
        val entity = taskDao.loadLatest() ?: return
        val messages = messageDao.loadByTask(entity.id).map { it.toChatMessage() }
        val profile = profileFactDao.loadByTask(entity.id).associate { it.key to it.value }
        val working = workingFactDao.loadByTask(entity.id).associate { it.key to it.value }
        val task = entity.toTaskData()
        updateState {
            it.copy(
                task = task,
                messages = messages,
                profileFields = profile,
                workingFacts = working
            )
        }
    }

    // ── Input ──────────────────────────────────────────────────────────

    fun onInputChanged(text: String) = updateState { it.copy(inputText = text) }

    fun sendMessage() {
        val text = uiState.value.inputText.trim()
        if (text.isBlank() || uiState.value.isLoading) return
        updateState { it.copy(inputText = "") }

        val state = uiState.value
        if (state.task == null) {
            startTask(text)
        } else {
            val phase = state.task.state.name
            val userMsg = ChatMessage(role = "user", content = text, phase = phase)
            viewModelScope.launch { messageDao.insert(userMsg.toEntity(state.task.id)) }
            updateState { it.copy(messages = it.messages + userMsg, isLoading = true, error = null) }
            sendChatMessage(state.task.id)
        }
    }

    // ── Task creation ──────────────────────────────────────────────────

    private fun startTask(title: String) {
        val task = TaskData(title = title, state = TaskState.PLANNING)
        viewModelScope.launch {
            taskDao.save(task.toEntity())
            val userMsg = ChatMessage(role = "user", content = title, phase = TaskState.PLANNING.name)
            messageDao.insert(userMsg.toEntity(task.id))
            updateState {
                it.copy(
                    task = task,
                    messages = listOf(userMsg),
                    isLoading = true,
                    error = null
                )
            }
            sendChatMessage(task.id)
        }
    }

    // ── State transitions ──────────────────────────────────────────────

    /** User confirmed the pending transition */
    fun confirmTransition() {
        val pending = uiState.value.pendingTransition ?: return
        val task = uiState.value.task ?: return
        val allowed = TRANSITIONS[task.state] ?: return
        if (pending.to !in allowed) return

        val event = TransitionEvent(from = task.state, to = pending.to, reason = pending.reason)

        // Plan was pre-parsed from raw text in handleTags (before tag stripping)
        val newTask = if (pending.to == TaskState.EXECUTION) {
            val plan = pending.parsedPlan
            val total = plan.size.coerceAtLeast(1)
            task.copy(
                state = pending.to,
                plan = plan,
                total = total,
                step = 1,
                current = plan.firstOrNull() ?: "",
                done = emptyList()
            )
        } else {
            task.copy(state = pending.to)
        }

        viewModelScope.launch {
            taskDao.updateProgress(
                newTask.id, newTask.state.name, newTask.step, newTask.total,
                encodeList(newTask.plan), encodeList(newTask.done), newTask.current
            )
            updateState { current ->
                current.copy(
                    task = newTask,
                    pendingTransition = null,
                    transitionEvents = current.transitionEvents + event
                )
            }
            // Auto-start next phase
            when (pending.to) {
                TaskState.EXECUTION -> sendAutoTrigger(newTask.id, "Начни выполнение шага 1: ${newTask.current}")
                TaskState.VALIDATION -> sendAutoTrigger(newTask.id, "Проверь выполненные шаги.")
                TaskState.DONE -> sendAutoTrigger(newTask.id, "Подведи итог.")
                else -> {}
            }
        }
    }

    fun dismissTransitionEvent(id: String) {
        updateState { it.copy(transitionEvents = it.transitionEvents.filter { e -> e.id != id }) }
    }

    // ── Chat ───────────────────────────────────────────────────────────

    private fun sendChatMessage(taskId: String) {
        viewModelScope.launch {
            val task = uiState.value.task ?: return@launch
            val system = buildSystem(task)
            val contextMessages = buildContextMessages(task)
            streamResponse(
                taskId = taskId,
                phase = task.state.name,
                system = system,
                messages = contextMessages,
                maxTokens = maxTokensFor(task.state)
            ) { fullText ->
                handleTags(taskId, fullText)
                updateMemory(taskId)
            }
        }
    }

    private fun sendAutoTrigger(taskId: String, trigger: String) {
        viewModelScope.launch {
            updateState { it.copy(isLoading = true) }
            val task = uiState.value.task ?: return@launch
            val phase = task.state.name
            val system = buildSystem(task)
            // Save trigger as a visible user message tagged with the new phase
            val triggerMsg = ChatMessage(role = "user", content = trigger, phase = phase)
            messageDao.insert(triggerMsg.toEntity(taskId))
            updateState { it.copy(messages = it.messages + triggerMsg) }
            val context = buildContextMessages(task)
            streamResponse(
                taskId = taskId,
                phase = phase,
                system = system,
                messages = context,
                maxTokens = maxTokensFor(task.state)
            ) { fullText ->
                handleTags(taskId, fullText)
            }
        }
    }

    // ── Tag processing ─────────────────────────────────────────────────

    private fun handleTags(taskId: String, rawText: String) {
        val task = uiState.value.task ?: return

        // [STEP DONE] → advance step, then auto-continue to the next one
        if (STEP_DONE_TAG.containsMatchIn(rawText)) {
            advanceStep(taskId, task)
            // Read updated task after advance (advanceStep calls updateState synchronously)
            val nextTask = uiState.value.task
            val hasNextStep = nextTask != null
                    && nextTask.state == TaskState.EXECUTION
                    && nextTask.step <= nextTask.total
                    && !NEXT_TAG.containsMatchIn(rawText)   // no [NEXT: VALIDATION] yet
            if (hasNextStep && nextTask != null) {
                sendAutoTrigger(taskId, "Продолжай. Выполни шаг ${nextTask.step}/${nextTask.total}: ${nextTask.current}")
            }
        }

        // PLANNING: [PLAN: ...] is the only signal — user decides when to proceed
        if (task.state == TaskState.PLANNING && PLAN_TAG.containsMatchIn(rawText)) {
            val plan = parsePlan(rawText)
            if (plan.isNotEmpty()) {
                updateState { it.copy(pendingTransition = PendingTransition(to = TaskState.EXECUTION, parsedPlan = plan)) }
            }
            return  // don't process [NEXT:] in PLANNING — user is in control
        }

        // All other states: [NEXT: X] → propose transition
        val nextMatch = NEXT_TAG.find(rawText)
        if (nextMatch != null) {
            val targetName = nextMatch.groupValues[1].uppercase()
            val reason = nextMatch.groupValues[2].trim()
            val target = runCatching { TaskState.valueOf(targetName) }.getOrNull()
            if (target != null && target in (TRANSITIONS[task.state] ?: emptyList())) {
                updateState { it.copy(pendingTransition = PendingTransition(to = target, reason = reason)) }
            }
        }
    }

    private fun advanceStep(taskId: String, task: TaskData) {
        val newDone = task.done + task.current          // last step always recorded
        val newStep = task.step + 1
        val newCurrent = if (newStep <= task.total) task.plan.getOrElse(newStep - 1) { "" } else ""
        val newTask = task.copy(step = newStep, done = newDone, current = newCurrent)
        viewModelScope.launch {
            taskDao.updateProgress(
                taskId, newTask.state.name, newTask.step, newTask.total,
                encodeList(newTask.plan), encodeList(newTask.done), newTask.current
            )
        }
        updateState { it.copy(task = newTask) }
    }

    // ── Memory update ──────────────────────────────────────────────────

    private fun updateMemory(taskId: String) {
        viewModelScope.launch {
            updateState { it.copy(isExtracting = true) }
            // Pass only current phase messages to extractors — focused context
            val task = uiState.value.task ?: run {
                updateState { it.copy(isExtracting = false) }; return@launch
            }
            val messages = uiState.value.messages
                .filter { it.phase == task.state.name }
                .map { MessageDto(it.role, it.content) }

            val (newProfile, newWorking) = extractor.updateFromChat(
                messages = messages,
                currentProfile = uiState.value.profileFields,
                currentWorking = uiState.value.workingFacts
            )

            if (newProfile.isNotEmpty()) {
                newProfile.forEach { (k, v) ->
                    profileFactDao.upsert(ProfileFactEntity(taskId = taskId, key = k, value = v))
                }
            }
            if (newWorking.isNotEmpty()) {
                newWorking.forEach { (k, v) ->
                    workingFactDao.upsert(WorkingFactEntity(taskId = taskId, key = k, value = v))
                }
            }
            updateState { current ->
                current.copy(
                    profileFields = if (newProfile.isNotEmpty()) current.profileFields + newProfile else current.profileFields,
                    workingFacts = if (newWorking.isNotEmpty()) current.workingFacts + newWorking else current.workingFacts,
                    isExtracting = false
                )
            }
        }
    }

    // ── Per-phase context (sliding window within current phase) ────────

    private fun buildContextMessages(task: TaskData): List<MessageDto> {
        val all = uiState.value.messages
        return when (task.state) {
            // VALIDATION is a reviewer — it must see what EXECUTION produced.
            // Give it EXECUTION output (code) + its own conversation so far.
            TaskState.VALIDATION -> {
                val execMsgs = all.filter { it.phase == TaskState.EXECUTION.name }.takeLast(WINDOW_SIZE)
                val valMsgs  = all.filter { it.phase == TaskState.VALIDATION.name }
                (execMsgs + valMsgs).map { MessageDto(it.role, it.content) }
            }
            else -> all
                .filter { it.phase == task.state.name }
                .takeLast(WINDOW_SIZE)
                .map { MessageDto(it.role, it.content) }
        }
    }

    // ── System prompt builder ──────────────────────────────────────────

    private fun buildSystem(task: TaskData): String {
        val s = uiState.value
        // Use working context's task description if available — task.title is the first
        // user message (often a greeting), not the refined task description from planning.
        val taskDesc = s.workingFacts["task"]?.takeIf { it.isNotBlank() } ?: task.title
        return when (task.state) {
            TaskState.PLANNING   -> systemPlanning(s.profileFields, task.title)
            TaskState.EXECUTION  -> systemExecution(
                s.profileFields, taskDesc,
                task.step, task.total, task.current,
                task.plan, task.done, s.workingFacts
            )
            TaskState.VALIDATION -> systemValidation(taskDesc, task.plan, task.done)
            TaskState.DONE       -> systemDone(taskDesc)
            TaskState.IDLE       -> ""
        }
    }

    // ── Streaming ──────────────────────────────────────────────────────

    private fun streamResponse(
        taskId: String,
        phase: String,
        system: String,
        messages: List<MessageDto>,
        maxTokens: Int = 1024,
        onDone: suspend (String) -> Unit
    ) {
        viewModelScope.launch {
            var inputTokens = 0
            var outputTokens = 0
            var accumulated = ""

            api.stream(system, messages, maxTokens)
                .onEach { chunk ->
                    when (chunk) {
                        is StreamChunk.Text -> {
                            accumulated += chunk.value
                            updateState { it.copy(streamingText = stripTags(accumulated), isLoading = false) }
                        }
                        is StreamChunk.Usage -> {
                            inputTokens = chunk.inputTokens
                            outputTokens = chunk.outputTokens
                        }
                    }
                }
                .onCompletion { cause ->
                    if (cause == null && accumulated.isNotEmpty()) {
                        val displayContent = stripTags(accumulated)
                        val msg = ChatMessage(
                            role = "assistant",
                            content = displayContent,
                            phase = phase,          // tag with current phase
                            inputTokens = inputTokens,
                            outputTokens = outputTokens
                        )
                        messageDao.insert(msg.toEntity(taskId))
                        updateState { it.copy(messages = it.messages + msg, streamingText = "", isLoading = false) }
                        onDone(accumulated)
                    } else {
                        updateState { it.copy(streamingText = "", isLoading = false) }
                    }
                }
                .catch { e ->
                    updateState { it.copy(streamingText = "", error = e.errorMessage(), isLoading = false) }
                }
                .collect {}
        }
    }

    // ── Controls ───────────────────────────────────────────────────────

    fun resetTask() {
        val taskId = uiState.value.task?.id ?: return
        viewModelScope.launch {
            messageDao.deleteByTask(taskId)
            workingFactDao.deleteAll(taskId)
            profileFactDao.deleteAll(taskId)
            taskDao.delete(taskId)          // remove task entity so loadLatest() finds nothing
            updateState { StatefulUiState() }
        }
    }

    fun toggleProfile() = updateState { it.copy(profileExpanded = !it.profileExpanded) }
    fun toggleWorking() = updateState { it.copy(workingExpanded = !it.workingExpanded) }
    fun dismissError() = updateState { it.copy(error = null) }

    // ── Helpers ────────────────────────────────────────────────────────

    private fun parsePlan(text: String): List<String> {
        val match = PLAN_TAG.find(text) ?: return emptyList()
        return match.groupValues[1].split("|").map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun stripTags(text: String): String =
        text
            .replace(NEXT_TAG, "")
            .replace(PLAN_TAG, "")
            .replace(STEP_DONE_TAG, "")
            .trim()

    private fun encodeList(list: List<String>): String =
        Json.encodeToString(list)

    private fun decodeList(json: String): List<String> =
        runCatching { Json.decodeFromString<List<String>>(json) }.getOrDefault(emptyList())

    private fun Throwable.errorMessage() = message ?: "Неизвестная ошибка"

    // ── Entity converters ──────────────────────────────────────────────

    private fun TaskData.toEntity() = TaskEntity(
        id = id, title = title, state = state.name,
        step = step, total = total,
        planJson = encodeList(plan), doneJson = encodeList(done),
        current = current, summaryText = summary, summaryCoveredUpTo = summaryCoveredUpTo
    )

    private fun TaskEntity.toTaskData() = TaskData(
        id = id, title = title, state = TaskState.valueOf(state),
        step = step, total = total,
        plan = decodeList(planJson), done = decodeList(doneJson),
        current = current, summary = summaryText, summaryCoveredUpTo = summaryCoveredUpTo
    )

    private fun ChatMessage.toEntity(taskId: String) = MessageEntity(
        id = id, taskId = taskId, role = role, content = content,
        phase = phase, inputTokens = inputTokens, outputTokens = outputTokens
    )

    private fun MessageEntity.toChatMessage() = ChatMessage(
        id = id, role = role, content = content,
        phase = phase, inputTokens = inputTokens, outputTokens = outputTokens
    )
}
