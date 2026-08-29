package com.berg.airapp.day15.domain

/**
 * Hands the recorded LLM calls to the user.
 *
 * An interface so the ViewModel stops taking an Android `Context` as a method parameter: sharing
 * used to mean `File`, `FileProvider` and `startActivity` inside `viewModelScope`, which made the
 * whole path unreachable from a JVM test and tied a coroutine to the Activity that started it.
 */
interface LogSharer {
    suspend fun share(logs: List<LlmCallLog>)
    /** Removes previously exported files. Called when the task is reset. */
    suspend fun clearExports()
}
