package com.berg.airapp.day15.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Arbiter answers through a schema rather than in prose.
 *
 * The cases below are exactly the ones that used to be indistinguishable from a rejection when
 * the verdict travelled as "[VERDICT: OK]" inside free text.
 */
class ArbiterProtocolTest {

    @Test
    fun `an approval decodes`() {
        assertEquals(Verdict.Ok, ArbiterProtocol.decode("""{"approved": true, "reason": ""}"""))
    }

    @Test
    fun `a rejection carries its reason`() {
        assertEquals(
            Verdict.Rejected("шаг 3 не конкретен"),
            ArbiterProtocol.decode("""{"approved": false, "reason": "шаг 3 не конкретен"}""")
        )
    }

    @Test
    fun `an unreadable answer is null, never a rejection`() {
        // Each of these used to land in the same branch as a real "план не готов".
        assertNull("empty body", ArbiterProtocol.decode(""))
        assertNull("prose instead of the object", ArbiterProtocol.decode("Думаю, план хорош"))
        assertNull("truncated mid-object", ArbiterProtocol.decode("""{"approved": tr"""))
        assertNull("wrong shape", ArbiterProtocol.decode("""{"verdict": "OK"}"""))
    }

    @Test
    fun `a missing reason on an approval is fine`() {
        assertEquals(Verdict.Ok, ArbiterProtocol.decode("""{"approved": true}"""))
    }

    @Test
    fun `the schema is the shape structured outputs require`() {
        val schema = ArbiterProtocol.SCHEMA
        assertEquals("object", schema["type"].toString().trim('"'))
        // additionalProperties: false and an explicit required list are both mandatory.
        assertEquals("false", schema["additionalProperties"].toString())
        assertTrue(schema["required"].toString().contains("approved"))
        assertTrue(schema.containsKey("properties"))
    }
}
