package com.berg.airapp.day12.presentation

import androidx.lifecycle.viewModelScope
import com.berg.airapp.core.presentation.BaseViewModel
import com.berg.airapp.day12.api.PersonaApi
import com.berg.airapp.day12.api.StreamChunk
import com.berg.airapp.day12.api.dto.MessageDto
import com.berg.airapp.day12.db.MessageDao
import com.berg.airapp.day12.db.MessageEntity
import com.berg.airapp.day12.db.ProfileFactDao
import com.berg.airapp.day12.db.ProfileFactEntity
import com.berg.airapp.day12.db.SessionDao
import com.berg.airapp.day12.db.SessionEntity
import com.berg.airapp.day12.db.WorkingFactDao
import com.berg.airapp.day12.db.WorkingFactEntity
import com.berg.airapp.day12.memory.PersonaExtractor
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.UUID

class PersonaViewModel(
    private val api: PersonaApi,
    private val extractor: PersonaExtractor,
    private val sessionDao: SessionDao,
    private val messageDao: MessageDao,
    private val profileFactDao: ProfileFactDao,
    private val workingFactDao: WorkingFactDao
) : BaseViewModel<PersonaUiState>(PersonaUiState()) {

    companion object {
        private const val WINDOW_SIZE = 10

        private const val BASE_SYSTEM = "Ты — Aria, умный ассистент. Отвечай чётко и по делу."

        private const val INTRO_HINT = """

Ты только что познакомился с новым пользователем.
Задай ему несколько коротких вопросов, чтобы лучше понять:
кто он, какой стек использует, как предпочитает получать ответы, на каком языке.
Спрашивай по одному вопросу за раз, естественно, в ходе разговора."""
    }

    init {
        viewModelScope.launch { loadFromDb() }
    }

    // ── DB init ────────────────────────────────────────────────────────

    private suspend fun loadFromDb() {
        val entities = sessionDao.loadAll()
        if (entities.isEmpty()) {
            createSession(firstName = true)
            return
        }
        val sessions = entities.map { entity ->
            val messages = messageDao.loadBySession(entity.id).map { it.toChatMessage() }
            val profile = profileFactDao.loadBySession(entity.id).associate { it.key to it.value }
            val working = workingFactDao.loadBySession(entity.id).associate { it.key to it.value }
            PersonaSession(
                id = entity.id,
                name = entity.name,
                messages = messages,
                profileFields = profile,
                workingFacts = working,
                summary = entity.summaryText,
                summaryCoveredUpTo = entity.summaryCoveredUpTo
            )
        }
        updateState { it.copy(sessions = sessions, activeSessionId = sessions.first().id) }
    }

    // ── Sessions ───────────────────────────────────────────────────────

    fun createNewSession() {
        if (uiState.value.isLoading) return
        createSession(firstName = false)
    }

    private fun createSession(firstName: Boolean) {
        val number = uiState.value.sessions.size + 1
        val session = PersonaSession(name = if (firstName) "Сессия 1" else "Сессия $number")
        viewModelScope.launch {
            sessionDao.save(session.toEntity())
            updateState { it.copy(sessions = it.sessions + session, activeSessionId = session.id) }
            // Агент приветствует первым
            startConversation(session.id)
        }
    }

    fun selectSession(id: String) {
        if (id != uiState.value.activeSessionId) {
            updateState { it.copy(activeSessionId = id) }
        }
    }

    /** Очистить сессию: сообщения + рабочая память + summary. Профиль остаётся. */
    fun clearSession() {
        val sessionId = uiState.value.activeSessionId
        viewModelScope.launch {
            messageDao.deleteBySession(sessionId)
            workingFactDao.deleteAll(sessionId)
            sessionDao.updateSummary(sessionId, "", 0)
            updateSession(sessionId) {
                it.copy(
                    messages = emptyList(),
                    workingFacts = emptyMap(),
                    summary = "",
                    summaryCoveredUpTo = 0,
                    streamingText = ""
                )
            }
            startConversation(sessionId)
        }
    }

    /** Полный сброс: сообщения + рабочая память + профиль + summary. */
    fun resetAll() {
        val sessionId = uiState.value.activeSessionId
        viewModelScope.launch {
            messageDao.deleteBySession(sessionId)
            workingFactDao.deleteAll(sessionId)
            profileFactDao.deleteAll(sessionId)
            sessionDao.updateSummary(sessionId, "", 0)
            updateSession(sessionId) {
                it.copy(
                    messages = emptyList(),
                    workingFacts = emptyMap(),
                    profileFields = emptyMap(),
                    summary = "",
                    summaryCoveredUpTo = 0,
                    streamingText = ""
                )
            }
            startConversation(sessionId)
        }
    }

    // ── Input ──────────────────────────────────────────────────────────

    fun onInputChanged(text: String) = updateState { it.copy(inputText = text) }

    fun sendMessage() {
        val text = uiState.value.inputText.trim()
        val sessionId = uiState.value.activeSessionId
        if (text.isBlank() || uiState.value.isLoading || uiState.value.activeSession == null) return

        val userMsg = ChatMessage(id = UUID.randomUUID().toString(), role = "user", content = text)
        viewModelScope.launch { messageDao.insert(userMsg.toEntity(sessionId)) }
        updateSession(sessionId) { it.copy(messages = it.messages + userMsg) }
        updateState { it.copy(inputText = "", isLoading = true, error = null) }

        sendChatMessage(sessionId)
    }

    // ── Chat ───────────────────────────────────────────────────────────

    /** Первое сообщение агента когда сессия только создана / очищена */
    private fun startConversation(sessionId: String) {
        viewModelScope.launch {
            updateState { it.copy(isLoading = true) }
            val session = getSession(sessionId) ?: return@launch
            val system = buildSystem(session)
            // Триггер чтобы агент сам начал — не добавляем в историю
            val trigger = listOf(MessageDto("user", "Начни"))
            streamForSession(sessionId = sessionId, system = system, messages = trigger, onDone = {})
        }
    }

    private fun sendChatMessage(sessionId: String) {
        viewModelScope.launch {
            val session = getSession(sessionId) ?: return@launch
            val system = buildSystem(session)
            val contextMessages = buildContextMessages(session)
            streamForSession(
                sessionId = sessionId,
                system = system,
                messages = contextMessages,
                onDone = { updateMemory(sessionId) }
            )
        }
    }

    // ── Memory update ──────────────────────────────────────────────────

    private fun updateMemory(sessionId: String) {
        viewModelScope.launch {
            updateState { it.copy(isExtracting = true) }
            val session = getSession(sessionId) ?: run {
                updateState { it.copy(isExtracting = false) }
                return@launch
            }
            val messages = session.messages.map { MessageDto(it.role, it.content) }

            val (newProfile, newWorking) = extractor.updateFromChat(
                messages = messages,
                currentProfile = session.profileFields,
                currentWorking = session.workingFacts
            )

            if (newProfile.isNotEmpty()) {
                newProfile.forEach { (k, v) ->
                    profileFactDao.upsert(ProfileFactEntity(sessionId = sessionId, key = k, value = v))
                }
            }
            if (newWorking.isNotEmpty()) {
                newWorking.forEach { (k, v) ->
                    workingFactDao.upsert(WorkingFactEntity(sessionId = sessionId, key = k, value = v))
                }
            }
            updateSession(sessionId) {
                it.copy(
                    profileFields = if (newProfile.isNotEmpty()) it.profileFields + newProfile else it.profileFields,
                    workingFacts = if (newWorking.isNotEmpty()) it.workingFacts + newWorking else it.workingFacts
                )
            }
            updateState { it.copy(isExtracting = false) }

            maybeSummarize(sessionId)
        }
    }

    // ── Sliding window + Summary ───────────────────────────────────────

    private fun buildContextMessages(session: PersonaSession): List<MessageDto> =
        session.messages.takeLast(WINDOW_SIZE).map { MessageDto(it.role, it.content) }

    private suspend fun maybeSummarize(sessionId: String) {
        val session = getSession(sessionId) ?: return
        val outsideWindow = maxOf(0, session.messages.size - WINDOW_SIZE)
        val uncovered = outsideWindow - session.summaryCoveredUpTo
        if (uncovered < WINDOW_SIZE) return

        val block = session.messages
            .subList(session.summaryCoveredUpTo, outsideWindow)
            .map { MessageDto(it.role, it.content) }

        val newSummary = extractor.summarize(session.summary, block)
        val newCoveredUpTo = outsideWindow

        sessionDao.updateSummary(sessionId, newSummary, newCoveredUpTo)
        updateSession(sessionId) { it.copy(summary = newSummary, summaryCoveredUpTo = newCoveredUpTo) }
    }

    private fun buildSystem(session: PersonaSession): String = buildString {
        append(BASE_SYSTEM)
        if (session.profileFields.isEmpty()) {
            // Нет профиля — просим агента познакомиться
            append(INTRO_HINT)
        } else {
            append("\n\n## Профиль пользователя:\n")
            session.profileFields.forEach { (k, v) -> append("• $k: $v\n") }
        }
        if (session.workingFacts.isNotEmpty()) {
            append("\n## Рабочий контекст:\n")
            session.workingFacts.forEach { (k, v) -> append("• $k: $v\n") }
        }
        if (session.summary.isNotBlank()) {
            append("\n## Краткое содержание предыдущего разговора:\n")
            append(session.summary)
        }
    }

    // ── Profile edit ───────────────────────────────────────────────────

    fun updateProfileField(key: String, value: String) {
        val sessionId = uiState.value.activeSessionId
        viewModelScope.launch {
            profileFactDao.upsert(ProfileFactEntity(sessionId = sessionId, key = key, value = value))
            updateSession(sessionId) { it.copy(profileFields = it.profileFields + (key to value)) }
        }
    }

    fun deleteProfileField(key: String) {
        val sessionId = uiState.value.activeSessionId
        viewModelScope.launch {
            profileFactDao.delete(sessionId, key)
            updateSession(sessionId) { it.copy(profileFields = it.profileFields - key) }
        }
    }

    fun clearWorking() {
        if (uiState.value.isExtracting) return  // ждём завершения фоновой экстракции
        val sessionId = uiState.value.activeSessionId
        viewModelScope.launch {
            workingFactDao.deleteAll(sessionId)
            updateSession(sessionId) { it.copy(workingFacts = emptyMap()) }
        }
    }

    fun deleteSession(sessionId: String) {
        if (uiState.value.sessions.size <= 1) return  // нельзя удалить последнюю
        viewModelScope.launch {
            messageDao.deleteBySession(sessionId)
            workingFactDao.deleteAll(sessionId)
            profileFactDao.deleteAll(sessionId)
            sessionDao.delete(sessionId)
            // Вычисляем remaining внутри updateState — берём актуальный список, не снимок
            updateState { current ->
                val remaining = current.sessions.filter { it.id != sessionId }
                if (remaining.isEmpty()) return@updateState current
                val newActiveId = if (current.activeSessionId == sessionId) remaining.last().id
                                  else current.activeSessionId
                current.copy(sessions = remaining, activeSessionId = newActiveId)
            }
        }
    }

    fun toggleProfile() = updateState { it.copy(profileExpanded = !it.profileExpanded) }
    fun toggleWorking() = updateState { it.copy(workingExpanded = !it.workingExpanded) }
    fun dismissError() = updateState { it.copy(error = null) }

    // ── Streaming ──────────────────────────────────────────────────────

    private fun streamForSession(
        sessionId: String,
        system: String,
        messages: List<MessageDto>,
        onDone: suspend (String) -> Unit
    ) {
        viewModelScope.launch {
            var inputTokens = 0
            var outputTokens = 0
            var accumulated = ""

            api.stream(system, messages)
                .onEach { chunk ->
                    when (chunk) {
                        is StreamChunk.Text -> {
                            accumulated += chunk.value
                            updateSession(sessionId) { it.copy(streamingText = it.streamingText + chunk.value) }
                            updateState { it.copy(isLoading = false) }
                        }
                        is StreamChunk.Usage -> {
                            inputTokens = chunk.inputTokens
                            outputTokens = chunk.outputTokens
                        }
                    }
                }
                .onCompletion { cause ->
                    if (cause == null && accumulated.isNotEmpty()) {
                        val msg = ChatMessage(
                            id = UUID.randomUUID().toString(),
                            role = "assistant",
                            content = accumulated,
                            inputTokens = inputTokens,
                            outputTokens = outputTokens
                        )
                        messageDao.insert(msg.toEntity(sessionId))
                        updateSession(sessionId) { it.copy(messages = it.messages + msg, streamingText = "") }
                        updateState { it.copy(isLoading = false) }
                        onDone(accumulated)
                    } else {
                        updateSession(sessionId) { it.copy(streamingText = "") }
                        updateState { it.copy(isLoading = false) }
                    }
                }
                .catch { e ->
                    updateSession(sessionId) { it.copy(streamingText = "") }
                    updateState { it.copy(error = e.toMessage(), isLoading = false) }
                }
                .collect {}
        }
    }

    // ── Helpers ────────────────────────────────────────────────────────

    private fun getSession(id: String) = uiState.value.sessions.find { it.id == id }

    private fun updateSession(sessionId: String, update: (PersonaSession) -> PersonaSession) {
        updateState { state ->
            state.copy(sessions = state.sessions.map { if (it.id == sessionId) update(it) else it })
        }
    }

    private fun PersonaSession.toEntity() = SessionEntity(
        id = id, name = name, summaryText = summary, summaryCoveredUpTo = summaryCoveredUpTo
    )

    private fun ChatMessage.toEntity(sessionId: String) = MessageEntity(
        id = id, sessionId = sessionId, role = role, content = content,
        inputTokens = inputTokens, outputTokens = outputTokens
    )

    private fun MessageEntity.toChatMessage() = ChatMessage(
        id = id, role = role, content = content,
        inputTokens = inputTokens, outputTokens = outputTokens
    )
}
