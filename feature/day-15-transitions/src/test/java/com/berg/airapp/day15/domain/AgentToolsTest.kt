package com.berg.airapp.day15.domain

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The control protocol, in place of the seven regexes it replaced.
 *
 * The tag-parser tests that used to live here asked whether a signal could be recognised inside
 * prose — a question that only existed because the signal travelled in prose. What is worth
 * asserting now is different: which phase may ask for what, and that an argument the code will
 * act on cannot be half-read.
 */
class AgentToolsTest {

    private fun task(state: TaskState, reworkNote: String = "") =
        TaskData(title = "задача", state = state, reworkNote = reworkNote)

    private val everyTool = listOf(
        AgentTools.RECORD_INVARIANT, AgentTools.RECORD_FACT, AgentTools.PROPOSE_PLAN, AgentTools.SUBMIT_PLAN,
        AgentTools.REPORT_STEP_DONE, AgentTools.REQUEST_REPLAN,
        AgentTools.REQUEST_REWORK, AgentTools.SUBMIT_REVIEW
    )

    private fun namesFor(state: TaskState, reworkNote: String = "") =
        AgentTools.forTask(task(state, reworkNote)).map { it.name }

    // ── What each phase may ask for ───────────────────────────────────

    @Test
    fun `the planner is given nothing that moves the task forward on its own`() {
        val planning = namesFor(TaskState.PLANNING)
        assertEquals(
            listOf(AgentTools.RECORD_INVARIANT, AgentTools.RECORD_FACT,
                   AgentTools.PROPOSE_PLAN, AgentTools.SUBMIT_PLAN),
            planning
        )
        // PLANNING → EXECUTION belongs to the Arbiter. Under tags this had to be a rule in
        // TaskMachine because [NEXT: EXECUTION] parsed anywhere; here it is simply absent.
        assertFalse(AgentTools.REPORT_STEP_DONE in planning)
        assertFalse(AgentTools.SUBMIT_REVIEW in planning)
    }

    @Test
    fun `a rework turn cannot report a step, because there are none left`() {
        val forward = namesFor(TaskState.EXECUTION)
        val rework  = namesFor(TaskState.EXECUTION, reworkNote = "исправь тесты")

        assertTrue(AgentTools.REPORT_STEP_DONE in forward)
        assertFalse("TaskMachine would ignore it; better not to offer it", AgentTools.REPORT_STEP_DONE in rework)
        // record_fact survives the rework: a fix is still work, and the decisions it makes are
        // worth keeping. Only the step tools go, because a rework has no steps left to walk.
        assertEquals("the plan can still be declared unworkable",
            listOf(AgentTools.RECORD_FACT, AgentTools.REQUEST_REPLAN), rework)
    }

    @Test
    fun `validation reviews and returns work, and never executes`() {
        val validation = namesFor(TaskState.VALIDATION)
        assertEquals(listOf(AgentTools.REQUEST_REWORK, AgentTools.SUBMIT_REVIEW), validation)
        assertFalse(AgentTools.REPORT_STEP_DONE in validation)
    }

    @Test
    fun `a finished or unstarted task is given no control at all`() {
        assertTrue(AgentTools.forTask(task(TaskState.DONE)).isEmpty())
        assertTrue(AgentTools.forTask(task(TaskState.IDLE)).isEmpty())
    }

    @Test
    fun `every declared tool is reachable from some phase`() {
        val offered = TaskState.entries
            .flatMap { namesFor(it) + namesFor(it, reworkNote = "n") }
            .toSet()
        assertEquals("a tool no phase offers is dead weight in the catalogue",
            everyTool.toSet(), offered)
    }

    // ── Schemas ───────────────────────────────────────────────────────

    /**
     * Whether a tool is strict is decided by whether it has arguments at all — not the other way
     * round. Asserting over `filter { it.strict == true }` would have been self-referential:
     * dropping the flag from a tool would simply have removed it from the sample, and a mutation
     * that did exactly that survived the first version of this test.
     */
    @Test
    fun `strict follows from whether the tool takes arguments`() {
        val everyDeclaredTool = TaskState.entries
            .flatMap { AgentTools.forTask(task(it)) + AgentTools.forTask(task(it, reworkNote = "n")) }
            .distinctBy { it.name }
        assertEquals("the sample must cover the whole catalogue", everyTool.size, everyDeclaredTool.size)

        everyDeclaredTool.forEach { tool ->
            val schema     = tool.inputSchema
            val properties = schema["properties"]!!.jsonObject.keys

            if (properties.isEmpty()) {
                assertNull("${tool.name}: strict over an empty object is a corner we cannot verify",
                    tool.strict)
                return@forEach
            }

            assertEquals("${tool.name} carries arguments the code acts on, so it must pin their shape",
                true, tool.strict)
            assertFalse("${tool.name}: strict mode requires additionalProperties=false",
                schema["additionalProperties"]!!.jsonPrimitive.content.toBoolean())
            val required = schema["required"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet()
            assertEquals(
                "${tool.name}: optionality under strict is undocumented, so every property is required",
                properties, required
            )
        }
    }

    // ── Reading a call ────────────────────────────────────────────────

    @Test
    fun `record_invariant arrives as arrays and is stored comma-joined`() {
        val call = AgentTools.decode(
            AgentTools.RECORD_INVARIANT,
            """{"key": "No Rx", "description": " Без RxJava ",
                "forbidden": ["RxJava", " ReactiveX "], "required": []}"""
        )
        val parsed = (call as ToolInvocation.RecordInvariant).invariant
        assertEquals("the key is still normalised to a slug", "no_rx", parsed.key)
        assertEquals("Без RxJava", parsed.description)
        assertEquals("RxJava,ReactiveX", parsed.forbiddenRaw)
        assertEquals("", parsed.requiredRaw)
        assertEquals(listOf("RxJava", "ReactiveX"), parsed.toInvariant().forbidden)
    }

    @Test
    fun `an invariant with nothing in it is not an invariant`() {
        assertNull(AgentTools.decode(
            AgentTools.RECORD_INVARIANT,
            """{"key": "  ", "description": "что-то", "forbidden": [], "required": []}"""
        ))
        assertNull(AgentTools.decode(
            AgentTools.RECORD_INVARIANT,
            """{"key": "k", "description": "   ", "forbidden": [], "required": []}"""
        ))
    }

    @Test
    fun `record_fact is read into the scope the model named`() {
        val call = AgentTools.decode(
            AgentTools.RECORD_FACT,
            """{"scope": "profile", "key": " Preferred Language ", "value": " русский "}"""
        ) as ToolInvocation.RecordFact
        assertEquals(FactScope.PROFILE, call.scope)
        assertEquals("the key is normalised to a slug, as invariant keys are", "preferred_language", call.key)
        assertEquals("русский", call.value)
    }

    /**
     * A scope the app does not have is not "no fact happened" — the caller surfaces the
     * unreadable call rather than dropping it, which is the rule the whole protocol runs on.
     */
    @Test
    fun `record_fact with an unknown scope or an empty field is unreadable, not ignored`() {
        listOf(
            """{"scope": "invariants", "key": "k", "value": "v"}""",
            """{"scope": "profile", "key": "  ", "value": "v"}""",
            """{"scope": "profile", "key": "k", "value": ""}"""
        ).forEach { assertNull(it, AgentTools.decode(AgentTools.RECORD_FACT, it)) }
    }

    @Test
    fun `propose_plan drops blank steps and refuses an empty plan`() {
        val call = AgentTools.decode(AgentTools.PROPOSE_PLAN, """{"steps": [" раз ", "", "  ", "два"]}""")
        assertEquals(listOf("раз", "два"), (call as ToolInvocation.ProposePlan).steps)
        assertNull(AgentTools.decode(AgentTools.PROPOSE_PLAN, """{"steps": ["", " "]}"""))
    }

    @Test
    fun `a reason-carrying call keeps its text and knows which way it goes`() {
        val rework = AgentTools.decode(AgentTools.REQUEST_REWORK, """{"reason": " шаг 2 без тестов "}""")
        assertEquals("шаг 2 без тестов", (rework as ToolInvocation.RequestRework).reason)

        val replan = AgentTools.decode(AgentTools.REQUEST_REPLAN, """{"reason": "план невыполним"}""")
        assertTrue("the target state is the tool's, not the model's", replan is ToolInvocation.RequestReplan)
    }

    @Test
    fun `an argument-less call is valid however the stream ended`() {
        // The API may close such a block without a single input delta, so the transport hands
        // over "{}" — but an empty string must not be treated as a failure either.
        listOf("{}", "").forEach { input ->
            assertEquals(ToolInvocation.ReportStepDone, AgentTools.decode(AgentTools.REPORT_STEP_DONE, input))
            assertEquals(ToolInvocation.SubmitPlan, AgentTools.decode(AgentTools.SUBMIT_PLAN, input))
            assertEquals(ToolInvocation.SubmitReview, AgentTools.decode(AgentTools.SUBMIT_REVIEW, input))
        }
    }

    @Test
    fun `an unknown name or unreadable arguments read as nothing, for the caller to report`() {
        assertNull(AgentTools.decode("delete_everything", "{}"))
        assertNull(AgentTools.decode(AgentTools.PROPOSE_PLAN, "{не json"))
        assertNull(AgentTools.decode(AgentTools.REQUEST_REWORK, """{"reason": 42}"""))
    }
}
