package io.github.frxdwashere.knowly.core.model

/** One left/right pair of a matching question. Structured pairs are authoritative. */
data class MatchPair(
    val left: String,
    val right: String,
)

/** Per-distractor explanation (`tutor.whyWrong[]` on the wire). */
data class WhyWrong(
    val option: String,
    val why: String,
)

/** Optional tutor notes (`tutor` on the wire). */
data class TutorNotes(
    val simple: String? = null,
    val whyCorrect: String? = null,
    val mnemonic: String? = null,
    val example: String? = null,
    val whyWrong: List<WhyWrong> = emptyList(),
)

/**
 * A single study question, all nine [QuestionType]s.
 *
 * The structured fields are authoritative and are the only thing grading
 * reads for the interactive types:
 * - multiple-choice / true-false / fill-blank / short-answer / flashcard:
 *   [answer] is the expected text (flashcard: the back of the card).
 * - multiple-select: [correctOptions] (subset of [options]).
 * - ordering: [items] in correct order.
 * - matching: [pairs].
 * - word-bank: [blanks] in blank order, [wordBank] is the authored pool
 *   (answers plus distractors, as authored).
 *
 * [answer] is still carried for every type because the wire format stores a
 * flat derived string for the structured types (JSON array for
 * multiple-select, `"a | b"` for ordering/word-bank, `"L => R | …"` for
 * matching). It is a derived cache for export/round-trip only: domain code
 * must never re-parse it when the structured fields are present, because an
 * item containing `" | "` or `" => "` would corrupt the flat form.
 * [canonicalAnswer] re-derives it from the structured fields.
 */
data class Question(
    val id: QuestionId,
    val type: QuestionType,
    val question: String,
    val answer: String,
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val options: List<String> = emptyList(),
    val correctOptions: List<String> = emptyList(),
    val items: List<String> = emptyList(),
    val pairs: List<MatchPair> = emptyList(),
    val blanks: List<String> = emptyList(),
    val wordBank: List<String> = emptyList(),
    val explanation: String? = null,
    val incorrectExplanation: String? = null,
    val concept: String? = null,
    val hint: String? = null,
    val tags: List<String> = emptyList(),
    val tutor: TutorNotes? = null,
) {
    /**
     * The flat wire `answer` string derived from the structured fields.
     * Falls back to the stored [answer] only when the structured field for
     * the type is empty (damaged/legacy card), matching web `canonicalAnswer`.
     * For multiple-select with no [correctOptions] the web code re-parses the
     * stored JSON string; Android deliberately does not — an empty structured
     * field stays empty (`"[]"`) and grading fails closed.
     */
    fun canonicalAnswer(): String = when (type) {
        QuestionType.MULTIPLE_SELECT ->
            if (correctOptions.isEmpty()) answer else jsonStringArray(correctOptions)
        QuestionType.ORDERING ->
            if (items.isEmpty()) answer else items.joinToString(ITEM_SEPARATOR)
        QuestionType.MATCHING ->
            if (pairs.isEmpty()) answer
            else pairs.joinToString(ITEM_SEPARATOR) { "${it.left}$PAIR_SEPARATOR${it.right}" }
        QuestionType.WORD_BANK ->
            if (blanks.isEmpty()) answer else blanks.joinToString(ITEM_SEPARATOR)
        else -> answer
    }

    companion object {
        /** Separator joining items in the flat wire answer (`"a | b"`). */
        const val ITEM_SEPARATOR: String = " | "

        /** Separator joining a matching pair in the flat wire answer (`"L => R"`). */
        const val PAIR_SEPARATOR: String = " => "

        /** Placeholder marking a blank in fill-blank / word-bank prompts. */
        const val BLANK_TOKEN: String = "___"
    }
}

/** Minimal JSON string-array encoding, matching `JSON.stringify(string[])`. */
private fun jsonStringArray(values: List<String>): String {
    val out = StringBuilder("[")
    values.forEachIndexed { index, value ->
        if (index > 0) out.append(',')
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> {
                    if (ch < ' ') {
                        out.append("\\u")
                        out.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        out.append('"')
    }
    out.append(']')
    return out.toString()
}
