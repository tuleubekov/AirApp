package com.berg.airapp.day15.architecture

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Guards a coupling that no compiler can see.
 *
 * The Arbiter's approval and its rejection were told apart by whether the message text began with
 * "❌" — an emoji persisted into `tr_messages.content` and read back as a discriminator. Rewording
 * or localising that string silently turned a rejection into an ordinary assistant bubble, with no
 * compile error and nothing in the ViewModel hinting the string was load-bearing.
 */
class MessageRenderingTest {

    private val sourceRoot: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "src/main/java/com/berg/airapp/day15") }
        .firstOrNull { it.isDirectory }
        ?: fail("module sources not found from ${File("").absolutePath}") as File

    private fun sources(): List<File> =
        sourceRoot.walkTopDown().filter { it.extension == "kt" }.toList()

    @Test
    fun `nothing decides how a message renders by the emoji its text starts with`() {
        val offenders = sources()
            .filter { it.readText().contains("""startsWith("❌")""") ||
                      it.readText().contains("""startsWith("✅")""") }
            .map { it.name }
        assertTrue("the verdict belongs in MessageType, not in the copy: $offenders", offenders.isEmpty())
    }

    @Test
    fun `the legacy verdict kind is read for old rows but never written`() {
        val agent = File(sourceRoot, "agent").walkTopDown().filter { it.extension == "kt" }
        val writes = agent.filter { it.readText().contains("MessageType.ARBITER_VERDICT") }.map { it.name }.toList()
        assertTrue("ARBITER_VERDICT is legacy — new messages must be APPROVED or REJECTED: $writes",
            writes.isEmpty())

        // …and it must still exist, or old rows decode to CHAT and render as the user's own message.
        val types = File(sourceRoot, "domain/Task.kt").readText()
        assertTrue(types.contains("ARBITER_VERDICT"))
        assertTrue(types.contains("ARBITER_APPROVED"))
        assertTrue(types.contains("ARBITER_REJECTED"))
    }

    @Test
    fun `list rows are keyed by identity, never by list position`() {
        // An index inside a key invalidates every row after any removal.
        val screen = File(sourceRoot, "presentation/TransitionScreen.kt").readText()
        assertFalse("""key = "phase_${'$'}{msg.phase}_${'$'}index"""" in screen)
        assertTrue("itemsIndexed(visibleMessages, key = { _, msg -> msg.id })" in screen)
    }
}
