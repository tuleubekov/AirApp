package com.berg.airapp.day15.presentation

import com.berg.airapp.day15.domain.ArbiterUnavailable
import com.berg.airapp.day15.domain.ChatMessage
import com.berg.airapp.day15.domain.Invariant
import com.berg.airapp.day15.domain.InvariantConflict
import com.berg.airapp.day15.domain.RejectedTransitionEvent
import com.berg.airapp.day15.domain.TaskData
import com.berg.airapp.day15.domain.TransitionEvent

/**
 * Everything the screen renders, and nothing else.
 *
 * The task models, the message types and the transition events used to live in this file under a
 * `// ── Domain models ──` comment — which was the only thing separating the layers, and it lost:
 * `domain/TransitionGuard` ended up importing `TaskState` from here. They now live in `domain`,
 * and this file is what its name says.
 */
data class TransitionUiState(
    val task: TaskData? = null,
    val messages: List<ChatMessage> = emptyList(),
    val streamingText: String = "",
    val profileFields: Map<String, String> = emptyMap(),
    val workingFacts: Map<String, String> = emptyMap(),
    val invariants: List<Invariant> = emptyList(),
    val inputText: String = "",
    val isLoading: Boolean = false,
    /**
     * A response has been committed and its follow-up action is still being decided.
     *
     * The decision suspends on Room writes, and `isLoading` is already false by then, so without
     * this the composer briefly re-opened between a finished turn and the turn it starts —
     * and a message sent in that window cancelled the pending follow-up.
     */
    val isSettling: Boolean = false,
    val isExtracting: Boolean = false,
    /** Day 15 Arbiter: true while the Arbiter LLM is evaluating the plan. */
    val isArbiterChecking: Boolean = false,
    /** Set when the Arbiter call failed to reach the API — offers a retry, keeps the plan. */
    val arbiterUnavailable: ArbiterUnavailable? = null,
    /**
     * The Arbiter rejected the current plan on its merits.
     *
     * [TaskData.hasPlan] deliberately stays true through a rejection (the plan still exists),
     * so this is what stops the "План готов — напишите «продолжаем»" hint from rendering
     * directly under "❌ Арбитр: ...". Cleared when a new plan is proposed.
     */
    val planRejected: Boolean = false,
    val transitionEvents: List<TransitionEvent> = emptyList(),
    /** Day 15: rejected transitions shown as banners — rejection is never silent. */
    val rejectedTransitions: List<RejectedTransitionEvent> = emptyList(),
    val conflictBanners: List<InvariantConflict> = emptyList(),
    /** How many LLM calls have been recorded. The transcripts live in CallLogRecorder. */
    val callCount: Int = 0,
    /**
     * What the session has cost, over every recorded call.
     *
     * Summed by [com.berg.airapp.day15.agent.CallLogRecorder], not from [messages]: the Arbiter
     * and the memory extractor produce no chat bubble, so a total taken from the messages was
     * incapable of counting them and reported roughly half of the real spend.
     */
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val error: String? = null
)
