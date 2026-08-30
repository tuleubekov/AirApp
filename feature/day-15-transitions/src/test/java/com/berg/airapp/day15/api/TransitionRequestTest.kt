package com.berg.airapp.day15.api

import com.berg.airapp.day15.api.dto.MessageDto
import com.berg.airapp.day15.api.dto.OutputConfig
import com.berg.airapp.day15.api.dto.OutputFormat
import com.berg.airapp.day15.api.dto.ToolDto
import com.berg.airapp.day15.api.dto.TransitionRequest
import com.berg.airapp.day15.domain.ArbiterProtocol
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The request body is where an optional field silently becomes a 400.
 *
 * Both `output_config` and `temperature` are nullable and must vanish from the JSON when unset —
 * a conversational turn sending `"temperature": null` would be rejected outright. That depends on
 * kotlinx omitting properties equal to their default, which is an assumption worth pinning rather
 * than trusting.
 */
class TransitionRequestTest {

    private val json = Json   // production encodes with the same defaults

    private val chatTurn = TransitionRequest(
        model = "claude-haiku-4-5", maxTokens = 4096, system = "ты агент",
        messages = listOf(MessageDto("user", "привет")), stream = true
    )

    @Test
    fun `a conversational turn carries neither a schema nor a temperature`() {
        val encoded = json.encodeToString(chatTurn)
        assertFalse("null must be absent, not serialised", encoded.contains("output_config"))
        assertFalse(encoded.contains("temperature"))
        assertFalse("an empty tool list must not reach the wire as []", encoded.contains("tools"))
        assertTrue(encoded.contains(""""stream":true"""))
    }

    /**
     * `strict` is the same trap as `output_config.type` was: a Boolean whose default kotlinx would
     * drop. It defaults to null precisely so that `true` is never equal to the default and always
     * serialises, while an argument-less tool stays silent about a guarantee it cannot make.
     */
    @Test
    fun `strict survives serialisation when set, and vanishes when it is not`() {
        // Built here rather than taken from AgentTools: this test owns the wire contract, and
        // deriving the expectation from the catalogue would make it agree with any mutation of it.
        val withArguments = ToolDto(
            name = "propose_plan", description = "план",
            inputSchema = buildJsonObject { put("type", "object") },
            strict = true
        )
        val withoutArguments = withArguments.copy(name = "submit_plan", strict = null)

        val encoded = json.encodeToString(chatTurn.copy(tools = listOf(withArguments, withoutArguments)))

        assertTrue(encoded.contains(""""name":"propose_plan""""))
        assertTrue("the schema must travel with the tool", encoded.contains("input_schema"))
        assertEquals(
            "true is not the default, so it must reach the wire — exactly once here",
            1, Regex("\"strict\":true").findAll(encoded).count()
        )
        assertFalse("and null must be absent, not serialised", encoded.contains(""""strict":null"""))
    }

    @Test
    fun `the Arbiter's request carries both`() {
        val encoded = json.encodeToString(
            chatTurn.copy(
                outputConfig = OutputConfig(OutputFormat(schema = ArbiterProtocol.SCHEMA)),
                temperature = 0.0
            )
        )
        assertTrue(encoded.contains(""""type":"json_schema""""))
        assertTrue(encoded.contains("approved"))
        assertTrue(encoded.contains(""""temperature":0.0"""))
    }
}
