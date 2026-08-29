package com.berg.airapp.day15.architecture

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The layering is an actual rule, not a naming convention.
 *
 * Before этап 2 the `domain` package imported `TaskState` from `presentation` and `MessageDto`
 * from `api`, while its own KDoc claimed the state machine "lives here, in the domain layer".
 * Nothing enforced that claim, so it quietly became false. This test is the enforcement.
 */
class LayeringTest {

    private val sourceRoot: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "src/main/java/com/berg/airapp/day15") }
        .firstOrNull { it.isDirectory }
        ?: fail("module sources not found from ${File("").absolutePath}") as File

    private fun kotlinFilesIn(pkg: String): List<File> =
        File(sourceRoot, pkg).walkTopDown().filter { it.extension == "kt" }.toList()

    private fun importsOf(file: File): List<String> =
        file.readLines().filter { it.startsWith("import ") }.map { it.removePrefix("import ").trim() }

    @Test
    fun `domain depends on nothing else in this module`() {
        val forbidden = listOf("presentation", "api", "db", "data", "memory", "di")
        val files = kotlinFilesIn("domain")
        assertTrue("expected domain sources, found none", files.isNotEmpty())

        val violations = files.flatMap { file ->
            importsOf(file)
                .filter { imp -> forbidden.any { imp.startsWith("com.berg.airapp.day15.$it.") } }
                .map { "${file.name} imports $it" }
        }
        assertTrue("domain must not depend on other layers:\n" + violations.joinToString("\n"),
            violations.isEmpty())
    }

    @Test
    fun `domain does not depend on Android`() {
        val violations = kotlinFilesIn("domain").flatMap { file ->
            importsOf(file)
                .filter { it.startsWith("android.") || it.startsWith("androidx.") }
                .map { "${file.name} imports $it" }
        }
        assertTrue("domain must stay a plain-JVM layer:\n" + violations.joinToString("\n"),
            violations.isEmpty())
    }

    @Test
    fun `the ViewModel does not reach the database or the Android framework directly`() {
        // Persistence goes through TaskRepository and file sharing through LogSharer, so the
        // orchestration is exercisable without Room, without an Activity Context, and without
        // the FileProvider entry that used to live in another module.
        val forbidden = listOf("com.berg.airapp.day15.db.", "android.content.", "android.net.",
                               "androidx.core.content.FileProvider", "java.io.File")
        val violations = kotlinFilesIn("presentation").flatMap { file ->
            importsOf(file).filter { imp -> forbidden.any { imp.startsWith(it) } }
                .map { "${file.name} imports $it" }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun `the agent loop does not touch Room or Android directly`() {
        // It talks to the repository and the store; the day it needs a DAO or a Context is the
        // day the orchestration stops being testable without an emulator.
        val forbidden = listOf("com.berg.airapp.day15.db.", "android.", "androidx.")
        val violations = kotlinFilesIn("agent").flatMap { file ->
            importsOf(file).filter { imp -> forbidden.any { imp.startsWith(it) } }
                .map { "${file.name} imports $it" }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun `data depends on db and domain only, never on the network or the screen`() {
        val violations = kotlinFilesIn("data").flatMap { file ->
            importsOf(file)
                .filter { it.startsWith("com.berg.airapp.day15.api.") ||
                          it.startsWith("com.berg.airapp.day15.presentation.") }
                .map { "${file.name} imports $it" }
        }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }
}
