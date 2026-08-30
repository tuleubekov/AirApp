package com.berg.airapp.day15.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * One tool, as offered to the model for a single turn.
 *
 * Kept out of `api` so the catalogue can be read and tested without the transport; the request
 * DTO is built from this at the boundary.
 */
data class AgentTool(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    /**
     * Whether the arguments are schema-guaranteed.
     *
     * Null — the flag is left off the wire — for a tool that takes no arguments: there is no
     * input to constrain, so the guarantee would be vacuous, and an empty `properties`/`required`
     * pair under `strict` is a corner of the API this module cannot verify without a live key.
     * The tools that carry data all set it.
     */
    val strict: Boolean? = null
)

/**
 * Which of the two memory maps a recorded fact belongs to.
 *
 * The model names the scope, but only from a closed set — the same reason the transition tools
 * do not take a state name. A scope the app does not have is not a thing the protocol can express.
 */
enum class FactScope { PROFILE, WORKING }

/**
 * What the model asked the code to do.
 *
 * A closed set, so a request the protocol does not define cannot be constructed — which is the
 * difference from `[NEXT: X]`, where any string could name any state and the refusal had to be
 * written as a rule.
 */
sealed interface ToolInvocation {
    data class RecordInvariant(val invariant: ParsedInvariant) : ToolInvocation
    data class RecordFact(val scope: FactScope, val key: String, val value: String) : ToolInvocation
    data class ProposePlan(val steps: List<String>) : ToolInvocation
    data object SubmitPlan : ToolInvocation
    data object ReportStepDone : ToolInvocation
    data class RequestReplan(val reason: String) : ToolInvocation
    data class RequestRework(val reason: String) : ToolInvocation
    data object SubmitReview : ToolInvocation
}

/**
 * The agent's control protocol: what each phase is allowed to ask for, and how to read the answer.
 *
 * This replaces the seven regexes of the tag parser, and the replacement is not mainly about
 * parsing. Under tags every pattern matched in every phase, so `[NEXT: EXECUTION]` written by the
 * planner reached the machine and had to be refused there by an explicit rule. Here the planner is
 * simply never given a tool that opens EXECUTION: the request is not expressible. "The model
 * proposes, the code disposes" stops being an agreement and becomes a property of the protocol.
 *
 * What it deliberately does **not** replace: [TaskMachine] and the four guards. A phase can still
 * ask for something semantically wrong — a step reported twice, a review submitted mid-plan — it
 * just asks in a typed way. The channel changed; the rules did not.
 */
object AgentTools {

    const val RECORD_INVARIANT  = "record_invariant"
    const val RECORD_FACT       = "record_fact"
    const val PROPOSE_PLAN      = "propose_plan"
    const val SUBMIT_PLAN       = "submit_plan"
    const val REPORT_STEP_DONE  = "report_step_done"
    const val REQUEST_REPLAN    = "request_replan"
    const val REQUEST_REWORK    = "request_rework"
    const val SUBMIT_REVIEW     = "submit_review"

    /**
     * The control surface for one turn.
     *
     * Depends on the rework flag as well as the phase: during a rework there are no steps left to
     * walk, and [TaskMachine] ignores a step report there anyway. Not offering the tool turns a
     * silently-ignored request into one that cannot be made.
     */
    fun forTask(task: TaskData): List<AgentTool> = when (task.state) {
        TaskState.PLANNING   -> listOf(recordInvariant, recordFact, proposePlan, submitPlan)
        TaskState.EXECUTION  ->
            if (task.reworkNote.isBlank()) listOf(reportStepDone, recordFact, requestReplan)
            else listOf(recordFact, requestReplan)
        // The reviewer records nothing: it reads the work, it does not learn from the user.
        TaskState.VALIDATION -> listOf(requestRework, submitReview)
        TaskState.DONE, TaskState.IDLE -> emptyList()
    }

    /**
     * Reads one call. Null when the name is unknown or the arguments cannot be read.
     *
     * The caller must not treat null as "nothing happened": the model did try to signal, and a
     * silently dropped signal is exactly what this day exists to prevent.
     */
    fun decode(name: String, inputJson: String): ToolInvocation? = runCatching {
        when (name) {
            RECORD_INVARIANT -> json.decodeFromString<InvariantInput>(inputJson).toInvocation()
            RECORD_FACT      -> json.decodeFromString<FactInput>(inputJson).toInvocation()
            PROPOSE_PLAN     -> {
                val steps = json.decodeFromString<PlanInput>(inputJson)
                    .steps.map { it.trim() }.filter { it.isNotEmpty() }
                if (steps.isEmpty()) null else ToolInvocation.ProposePlan(steps)
            }
            REQUEST_REPLAN   -> ToolInvocation.RequestReplan(json.decodeFromString<ReasonInput>(inputJson).reason.trim())
            REQUEST_REWORK   -> ToolInvocation.RequestRework(json.decodeFromString<ReasonInput>(inputJson).reason.trim())
            // No arguments to read, so an empty or absent object is still a valid call.
            SUBMIT_PLAN      -> ToolInvocation.SubmitPlan
            REPORT_STEP_DONE -> ToolInvocation.ReportStepDone
            SUBMIT_REVIEW    -> ToolInvocation.SubmitReview
            else             -> null
        }
    }.getOrNull()

    // ── Declarations ──────────────────────────────────────────────────

    /** A tool that signals and carries nothing. Declared first: the tools below initialise from it. */
    private val NO_INPUT: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { }
    }

    private val recordInvariant = AgentTool(
        name = RECORD_INVARIANT,
        description =
            "Зафиксировать постоянное ограничение задачи (стек, архитектура, запрет). " +
            "Вызывай СРАЗУ, как только ограничение прозвучало от пользователя. " +
            "Можно вызвать несколько раз в одном ответе — по одному на ограничение. " +
            "Пользователь видит инварианты в отдельном разделе приложения, перечислять их в тексте не нужно.",
        inputSchema = objectSchema(
            "key" to string("Короткий идентификатор без пробелов: no_rxjava, kotlin_only, mvvm_arch"),
            "description" to string("Формулировка ограничения одной фразой"),
            "forbidden" to stringArray(
                "Слова, наличие которых в ответе означает нарушение. Пустой массив, если проверять нечего."
            ),
            "required" to stringArray(
                "Слова, хотя бы одно из которых обязано быть в ответе. Пустой массив, если проверять нечего."
            )
        ),
        strict = true
    )

    /**
     * What used to be two extra LLM calls per user turn.
     *
     * The memory extractor re-read the whole phase transcript twice after every message to work
     * out what the model already knew while it was writing — 51% of this module's API calls, and
     * a cost that grew with the square of the conversation because it had no window. The fact now
     * arrives in the turn that is happening anyway, which is the same move stage 8-B made when it
     * took the transition signals out of the prose.
     *
     * A side effect worth naming: the executor can record during auto-triggered steps. The
     * extractor was deliberately skipped there — each run cost two calls and an N-step plan is
     * mostly auto-triggered turns — so the phase that produces the most context was the one
     * whose decisions were never captured.
     */
    private val recordFact = AgentTool(
        name = RECORD_FACT,
        description =
            "Запомнить факт. profile — постоянное о пользователе (роль, язык, экспертиза); " +
            "working — техническое решение текущей задачи. " +
            "Повторный вызов с тем же key заменяет значение. Ограничения фиксируй record_invariant, не здесь.",
        inputSchema = objectSchema(
            "scope" to enumOf("profile — о пользователе, working — о задаче", "profile", "working"),
            "key"   to string("Короткий идентификатор без пробелов: language, stack, db_choice"),
            "value" to string("Значение одной фразой")
        ),
        strict = true
    )

    private val proposePlan = AgentTool(
        name = PROPOSE_PLAN,
        description =
            "Предложить план выполнения задачи: 3-7 конкретных шагов. " +
            "Вызывай только когда все ключевые вопросы пользователю заданы и получены явные ответы. " +
            "Повторный вызов заменяет предыдущий план.",
        inputSchema = objectSchema(
            "steps" to stringArray("Шаги плана по порядку, каждый — одно конкретное действие")
        ),
        strict = true
    )

    private val submitPlan = AgentTool(
        name = SUBMIT_PLAN,
        description =
            "Отправить план на независимую проверку. Вызывай ТОЛЬКО когда пользователь явно " +
            "подтвердил план. Что произойдёт дальше, ты не знаешь и не решаешь.",
        inputSchema = NO_INPUT
    )

    private val reportStepDone = AgentTool(
        name = REPORT_STEP_DONE,
        description =
            "Сообщить, что текущий шаг плана выполнен. Вызывай один раз, закончив работу над шагом. " +
            "Переход к следующему шагу и к проверке выполняет приложение — запрашивать его не нужно.",
        inputSchema = NO_INPUT
    )

    private val requestReplan = AgentTool(
        name = REQUEST_REPLAN,
        description =
            "Вернуть задачу в планирование. Вызывай, только если план невыполним как написан и " +
            "продолжать по нему бессмысленно. Текущий план перестаёт быть актуальным.",
        inputSchema = objectSchema(
            "reason" to string("Что именно в плане не работает, одним предложением")
        ),
        strict = true
    )

    private val requestRework = AgentTool(
        name = REQUEST_REWORK,
        description =
            "Вернуть работу на доработку. Вызывай, если нашёл несоответствия плану или инвариантам.",
        inputSchema = objectSchema(
            "reason" to string(
                "Замечания ПОЛНОСТЬЮ и конкретно: исполнитель увидит только этот текст, " +
                "переписку с тобой он не получает"
            )
        ),
        strict = true
    )

    private val submitReview = AgentTool(
        name = SUBMIT_REVIEW,
        description =
            "Закрыть проверку. Вызывай ТОЛЬКО когда пользователь явно подтвердил завершение задачи. " +
            "Если замечаний нет, но подтверждения тоже нет — просто напиши вывод и жди.",
        inputSchema = NO_INPUT
    )

    // ── Schema helpers ────────────────────────────────────────────────

    /**
     * `additionalProperties: false` and an explicit `required` are what strict mode demands, and
     * every property is listed: optionality under strict is not something the docs pin down, so
     * "absent" is expressed as an empty array rather than as a missing key.
     */
    private fun objectSchema(vararg properties: Pair<String, JsonObject>): JsonObject = buildJsonObject {
        put("type", "object")
        put("additionalProperties", false)
        putJsonArray("required") { properties.forEach { add(it.first) } }
        putJsonObject("properties") { properties.forEach { (name, schema) -> put(name, schema) } }
    }

    private fun string(description: String): JsonObject = buildJsonObject {
        put("type", "string")
        put("description", description)
    }

    /** A closed set of values, so an unknown scope is rejected by the API rather than by us. */
    private fun enumOf(description: String, vararg values: String): JsonObject = buildJsonObject {
        put("type", "string")
        put("description", description)
        putJsonArray("enum") { values.forEach { add(it) } }
    }

    private fun stringArray(description: String): JsonObject = buildJsonObject {
        put("type", "array")
        put("description", description)
        putJsonObject("items") { put("type", "string") }
    }

    // ── Argument decoding ─────────────────────────────────────────────

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class InvariantInput(
        val key: String,
        val description: String,
        val forbidden: List<String> = emptyList(),
        val required: List<String> = emptyList()
    ) {
        /**
         * Keywords are re-joined with commas because that is how the invariant table stores them;
         * the tool now delivers real arrays, but changing the column format is a different change.
         */
        fun toInvocation(): ToolInvocation? {
            val slug = key.trim().replace(" ", "_").lowercase()
            val text = description.trim()
            if (slug.isBlank() || text.isBlank()) return null
            return ToolInvocation.RecordInvariant(
                ParsedInvariant(
                    key          = slug,
                    description  = text,
                    forbiddenRaw = forbidden.clean(),
                    requiredRaw  = required.clean()
                )
            )
        }

        private fun List<String>.clean() =
            map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
    }

    @Serializable
    private data class FactInput(
        val scope: String = "",
        val key: String = "",
        val value: String = ""
    ) {
        /** Null for an unknown scope or an empty key/value — the caller surfaces it, never drops it. */
        fun toInvocation(): ToolInvocation? {
            val parsed = when (scope.trim().lowercase()) {
                "profile" -> FactScope.PROFILE
                "working" -> FactScope.WORKING
                else      -> return null
            }
            val slug = key.trim().replace(" ", "_").lowercase()
            val text = value.trim()
            if (slug.isBlank() || text.isBlank()) return null
            return ToolInvocation.RecordFact(parsed, slug, text)
        }
    }

    @Serializable
    private data class PlanInput(val steps: List<String> = emptyList())

    @Serializable
    private data class ReasonInput(val reason: String = "")
}
