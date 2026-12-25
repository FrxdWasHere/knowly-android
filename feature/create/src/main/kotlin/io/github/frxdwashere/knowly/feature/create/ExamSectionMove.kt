package io.github.frxdwashere.knowly.feature.create

/**
 * Move one question from its section to another section of the
 * same exam paper.
 *
 * The question draft is relocated as-is — never copied or
 * re-seeded — so its id, marks ([ExamQuestionDraft.points]),
 * structured payload, [ExamQuestionDraft.payloadLoaded] and
 * verbatim [ExamQuestionDraft.rawJson] (unknown future fields
 * included) survive the move untouched, and the paper's total
 * marks and question count are invariant. Both sections keep
 * their id, title, instructions and shared stimulus; every other
 * section and question keeps its relative order. A source section
 * left empty is retained (validation warns about an empty
 * section; it does not silently delete the section or block the
 * move), so the author decides whether to refill or delete it.
 *
 * [toQuestionIndex] is the insertion position in the target
 * section, clamped into range; the default appends to the end of
 * the target section, which is what the editor's move-to-section
 * chips do (reorder within the section afterwards with the usual
 * up/down controls).
 *
 * Returns this draft unchanged when the move cannot apply — the
 * target is the question's own section, or any index is out of
 * range (a stale index from a just-deleted row) — matching the
 * editor's other reorder operations. Validation is unaffected:
 * a moved question is validated exactly as before, in its new
 * section.
 */
fun ExamPaperDraft.moveExamQuestion(
    fromSectionIndex: Int,
    questionIndex: Int,
    toSectionIndex: Int,
    toQuestionIndex: Int = Int.MAX_VALUE,
): ExamPaperDraft {
    if (fromSectionIndex == toSectionIndex) return this
    val source = sections.getOrNull(fromSectionIndex) ?: return this
    val target = sections.getOrNull(toSectionIndex) ?: return this
    val question = source.questions.getOrNull(questionIndex)
        ?: return this
    val insertAt = toQuestionIndex
        .coerceIn(0, target.questions.size)
    return copy(
        sections = sections.mapIndexed { index, section ->
            when (index) {
                fromSectionIndex -> section.copy(
                    questions = section.questions
                        .filterIndexed { i, _ -> i != questionIndex },
                )
                toSectionIndex -> section.copy(
                    questions = section.questions.toMutableList()
                        .also { it.add(insertAt, question) },
                )
                else -> section
            }
        },
    )
}

/**
 * Label for a newly added exam section: the first letter A-Z not
 * already ending an existing section title ("Section A"), so
 * deleting a middle section never duplicates a later label and
 * a 27th section never runs past 'Z' into punctuation. When every
 * letter is taken the section count + 1 is used instead. The UI
 * wraps the label in its localised section-title template.
 */
fun nextExamSectionLabel(existingTitles: List<String>): String {
    val used = existingTitles.mapNotNull { raw ->
        val title = raw.trim()
        val last = title.lastOrNull()?.uppercaseChar()
            ?.takeIf { it in 'A'..'Z' } ?: return@mapNotNull null
        // "A" or "... A" counts; a word ending in a letter does not.
        if (title.length == 1 ||
            title[title.length - 2].isWhitespace()
        ) {
            last
        } else {
            null
        }
    }.toSet()
    val free = ('A'..'Z').firstOrNull { it !in used }
    return free?.toString() ?: (existingTitles.size + 1).toString()
}
