package com.berg.airapp.day15.domain

/**
 * The agent's control protocol: everything that turns free-form model text into a signal.
 *
 * Extracted from the ViewModel, where the vocabulary had no owner — the regexes lived in one
 * companion object, the reaction to each tag in `handleTags`, the extraction of two of them in
 * separate methods, and every tag additionally had to be listed by hand in `stripTags`. Adding a
 * tag meant four coordinated edits, and forgetting the `strip` entry leaked a raw tag into the
 * user's chat bubble. Here [strip] is driven off the same list [parse] reads, so that class of
 * mistake is gone.
 *
 * Deliberately free of Android, coroutines and the presentation package: `[NEXT: X]` returns the
 * target as a raw string rather than a `TaskState`, so resolving it stays the caller's business
 * and this object can be exercised in a plain JVM test.
 */
object TagParser {

    // ── Tag patterns ──────────────────────────────────────────────────

    private val NEXT_TAG = Regex("""\[NEXT:\s*(\w+)(?:\s+reason=([^\]]*))?\]""", RegexOption.IGNORE_CASE)
    private val PLAN_TAG = Regex("""\[PLAN:\s*([^\]]+)\]""", RegexOption.IGNORE_CASE)

    /**
     * The planner's own statement of the task, emitted beside the plan.
     *
     * `TaskData.title` is the first thing the user typed and nothing ever changed it, so a chat
     * opened with "привет" carried that as its task for the whole run. Every phase but one could
     * live with it, because they also see the conversation. The Arbiter cannot: by design it gets
     * the task and the plan and never the chat, so it was judging real plans against a greeting.
     *
     * Reading the task off the memory extractor's `workingFacts["task"]` also works, and works
     * today — but only while the extractor happens to choose that key. This tag does not depend
     * on a guess.
     */
    private val TASK_TAG = Regex("""\[TASK:\s*([^\]]+)\]""", RegexOption.IGNORE_CASE)

    /** The planning agent emits this neutral tag when the user confirms the plan.
     *  It does NOT know what happens next — routing to the Arbiter is code's responsibility. */
    private val PLAN_SUBMITTED_TAG = Regex("""\[PLAN_SUBMITTED\]""", RegexOption.IGNORE_CASE)

    /** The validation agent emits this when the user confirms — code then transitions to DONE. */
    private val VALIDATION_SUBMITTED_TAG = Regex("""\[VALIDATION_SUBMITTED\]""", RegexOption.IGNORE_CASE)

    private val STEP_DONE_TAG = Regex("""\[STEP DONE\]""", RegexOption.IGNORE_CASE)
    private val VERDICT_TAG   = Regex("""\[VERDICT:\s*(OK|REJECTED)(?:\s*\|\s*([^\]]*))?\]""", RegexOption.IGNORE_CASE)
    private val INV_TAG       = Regex(
        """\[INV:\s*([^|\]\n]+)\|([^|\]\n]+)((?:\|[^\]\n]+)*)\]""",
        RegexOption.IGNORE_CASE
    )

    /** Every pattern [strip] must remove. A new tag cannot be added without landing here. */
    private val ALL_TAGS = listOf(
        NEXT_TAG, PLAN_TAG, TASK_TAG, PLAN_SUBMITTED_TAG, VALIDATION_SUBMITTED_TAG,
        STEP_DONE_TAG, VERDICT_TAG, INV_TAG
    )

    /** Openers used to tell a half-streamed tag from an ordinary `[` in prose. */
    private val TAG_OPENERS = listOf(
        "[NEXT:", "[PLAN:", "[TASK:", "[PLAN_SUBMITTED]", "[VALIDATION_SUBMITTED]",
        "[STEP DONE]", "[VERDICT:", "[INV:"
    )

    /**
     * Every control tag is documented by example inside the system prompts, so a model that echoes
     * its own instructions would drive the state machine — a restated `[INV: ...]` example silently
     * installs permanent invariants, a restated `[PLAN: ...]` fabricates a plan. The examples live
     * inside fenced blocks and fenced blocks are removed before parsing, so echoing them is inert.
     *
     * Not a complete defence — an unfenced paraphrase still parses. The real fix is to carry
     * control signals in a structured field instead of prose (see REFACTOR.md, этап 8).
     *
     * Line-anchored on both ends: an inline ``` inside prose would otherwise shift every subsequent
     * pairing and delete the region between a real closing fence and the next opening one — which
     * is exactly where the prompts ask for the tag.
     */
    private val CODE_FENCE = Regex(
        """^[ \t]*```[^\n]*\n[\s\S]*?^[ \t]*```[ \t]*$""",
        RegexOption.MULTILINE
    )

    private val BLANK_RUN = Regex("\n{3,}")

    // ── Parsing ───────────────────────────────────────────────────────

    /**
     * Reads every control signal out of one model response.
     *
     * Fenced blocks are removed first, so the prompt's own examples are inert.
     * [ParsedTags.fencedTagIgnored] reports the case where that removal swallowed a real tag —
     * without it the tag would be a completely silent no-op, ignored by the parser and hidden
     * from the chat by [strip].
     */
    fun parse(raw: String): ParsedTags {
        val text = stripCodeFences(raw)
        val next = NEXT_TAG.find(text)?.let {
            NextTag(target = it.groupValues[1].uppercase(), reason = it.groupValues[2].trim())
        }
        return ParsedTags(
            plan                = parsePlan(text),
            task                = TASK_TAG.find(text)?.groupValues?.get(1)?.trim().orEmpty(),
            planSubmitted       = PLAN_SUBMITTED_TAG.containsMatchIn(text),
            validationSubmitted = VALIDATION_SUBMITTED_TAG.containsMatchIn(text),
            stepDone            = STEP_DONE_TAG.containsMatchIn(text),
            next                = next,
            invariants          = parseInvariants(text),
            fencedTagIgnored    = hasControlTag(raw) && !hasControlTag(text)
        )
    }

    /**
     * The Arbiter's verdict.
     *
     * Parsed on the raw text: the Arbiter's whole output is a verdict line, so a model that wraps
     * it in a fence must still be understood. Returns null when nothing parses — the caller treats
     * that as "arbiter unavailable", never as a rejection.
     */
    fun parseVerdict(raw: String): Verdict? {
        val match = VERDICT_TAG.find(raw) ?: return null
        return if (match.groupValues[1].equals("OK", ignoreCase = true)) {
            Verdict.Ok
        } else {
            Verdict.Rejected(match.groupValues.getOrNull(2)?.trim().orEmpty())
        }
    }

    private fun parsePlan(text: String): List<String> {
        val match = PLAN_TAG.find(text) ?: return emptyList()
        return match.groupValues[1].split("|").map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun parseInvariants(text: String): List<ParsedInvariant> =
        INV_TAG.findAll(text).mapNotNull { match ->
            val key         = match.groupValues[1].trim().replace(" ", "_").lowercase()
            val description = match.groupValues[2].trim()
            if (key.isBlank() || description.isBlank()) return@mapNotNull null

            var forbidden = ""
            var required  = ""
            match.groupValues[3].split("|").forEach { part ->
                val p = part.trim()
                when {
                    p.startsWith("FORBIDDEN=", ignoreCase = true) -> forbidden = p.substringAfter("=").trim()
                    p.startsWith("REQUIRED=",  ignoreCase = true) -> required  = p.substringAfter("=").trim()
                }
            }
            ParsedInvariant(key, description, forbidden, required)
        }.toList()

    /** True if [text] carries any tag that would drive the state machine. */
    private fun hasControlTag(text: String): Boolean =
        STEP_DONE_TAG.containsMatchIn(text) ||
        PLAN_SUBMITTED_TAG.containsMatchIn(text) ||
        VALIDATION_SUBMITTED_TAG.containsMatchIn(text) ||
        NEXT_TAG.containsMatchIn(text) ||
        PLAN_TAG.containsMatchIn(text)

    // ── Display ───────────────────────────────────────────────────────

    /** Removes every tag for display. Driven off [ALL_TAGS], so nothing can be forgotten. */
    fun strip(text: String): String =
        ALL_TAGS.fold(text) { acc, tag -> acc.replace(tag, "") }
            .replace(BLANK_RUN, "\n\n")
            .trim()

    /**
     * [strip] for a response that is still streaming.
     *
     * Every pattern needs its closing bracket, so a half-emitted tag matches nothing and used to
     * crawl across the bubble verbatim — `[INV: no_rxjava | Не использовать RxJav` — directly
     * contradicting the prompt's promise that these tags are invisible. The tail from an unclosed
     * bracket is held back until the bracket closes, and only when that tail actually looks like
     * the beginning of a known tag, so an ordinary `[` in prose still renders immediately.
     */
    fun stripPartial(text: String): String {
        val open = text.lastIndexOf('[')
        val unclosed = open >= 0 && text.indexOf(']', open) == -1
        val cut = if (unclosed && looksLikeTagStart(text.substring(open))) open else text.length
        return strip(text.substring(0, cut))
    }

    private fun looksLikeTagStart(tail: String): Boolean =
        TAG_OPENERS.any { opener ->
            tail.regionMatches(0, opener, 0, minOf(tail.length, opener.length), ignoreCase = true)
        }

    private fun stripCodeFences(text: String): String = text.replace(CODE_FENCE, "")
}

// ── Result types ──────────────────────────────────────────────────────

/** `[NEXT: X reason=...]`. [target] is the raw uppercased name — the caller resolves it. */
data class NextTag(val target: String, val reason: String)

/** An `[INV: ...]` tag, before it becomes either an [Invariant] or a persisted row. */
data class ParsedInvariant(
    val key: String,
    val description: String,
    /** Comma-joined, as stored. */
    val forbiddenRaw: String,
    /** Comma-joined, as stored. */
    val requiredRaw: String
) {
    fun toInvariant() = Invariant(
        key         = key,
        description = description,
        forbidden   = forbiddenRaw.toKeywordList(),
        required    = requiredRaw.toKeywordList()
    )
}

/** The Arbiter's answer. Absence of a verdict is not a rejection — see [TagParser.parseVerdict]. */
sealed interface Verdict {
    data object Ok : Verdict
    data class Rejected(val reason: String) : Verdict
}

/** Splits the comma-joined form used by both the `[INV:]` tag and the invariant table. */
fun String.toKeywordList(): List<String> =
    split(",").map { it.trim() }.filter { it.isNotEmpty() }

data class ParsedTags(
    val plan: List<String>,
    /** The planner's statement of the task. Empty when the response carried no `[TASK:]`. */
    val task: String,
    val planSubmitted: Boolean,
    val validationSubmitted: Boolean,
    val stepDone: Boolean,
    val next: NextTag?,
    val invariants: List<ParsedInvariant>,
    /** A control tag was present, but only inside a fenced block, so it was ignored. */
    val fencedTagIgnored: Boolean
)
