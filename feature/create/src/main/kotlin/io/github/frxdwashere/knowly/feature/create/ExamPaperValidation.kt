package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.model.ASSERTION_REASON_VERDICTS
import io.github.frxdwashere.knowly.core.model.EXAM_THEME_IDS
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.MAX_EXAM_QUESTIONS
import io.github.frxdwashere.knowly.core.model.MAX_EXAM_SECTIONS

/**
 * Exam paper + exam-question payload validation: the strict
 * import contract's per-type payload rules (web schema.ts via
 * ExamImportParser), checked against the typed draft so the
 * author sees field-level problems in the editor — debounced
 * live, flushed on save — instead of a refused save afterwards.
 * Severities mirror import: a missing rubric on a self-marked
 * type and duplicate question text are warnings; everything
 * grading depends on is an error. Marks (question/part/rubric/
 * checklist points) must be in (0, 1000], as on the wire.
 */

private class ExamIssues(private val path: String) {
    val issues = mutableListOf<DraftIssue>()

    fun err(code: DraftIssueCode, detail: String? = null) {
        issues += DraftIssue(IssueSeverity.ERROR, code, path, detail)
    }

    fun warn(code: DraftIssueCode, detail: String? = null) {
        issues += DraftIssue(IssueSeverity.WARNING, code, path, detail)
    }

    fun requireText(value: String, locator: String) {
        if (value.isBlank()) {
            err(DraftIssueCode.CONTENT_FIELD_BLANK, locator)
        }
    }

    fun requireMin(size: Int, min: Int, locator: String) {
        if (size < min) {
            err(DraftIssueCode.CONTENT_TOO_FEW, "$locator (min $min)")
        }
    }

    /** Marks text must parse into (0, 1000]; blank only if allowed. */
    fun checkPoints(value: String, locator: String, required: Boolean) {
        if (value.isBlank()) {
            if (required) {
                err(DraftIssueCode.CONTENT_FIELD_BLANK, locator)
            }
            return
        }
        val parsed = value.parsedExamNumber()
        if (parsed == null || parsed <= 0 || parsed > 1000) {
            err(
                DraftIssueCode.CONTENT_VALUE_INVALID,
                "$locator (0-1000)",
            )
        }
    }

    /** Non-blank + normalized-unique entries, as strict import. */
    fun checkUniqueTexts(values: List<String>, locator: (Int) -> String) {
        val seen = mutableSetOf<String>()
        values.forEachIndexed { index, value ->
            if (value.isBlank()) {
                err(DraftIssueCode.CONTENT_FIELD_BLANK, locator(index))
            } else if (!seen.add(normalizeExamKey(value))) {
                err(
                    DraftIssueCode.CONTENT_DUPLICATE,
                    value.trim().take(64),
                )
            }
        }
    }
}

private val EXAM_WHITESPACE_RUN = Regex("\\s+")
private val EXAM_PLACEHOLDER_RUN = Regex("_{3,}")

private fun normalizeExamKey(value: String): String =
    value.trim().lowercase().replace(EXAM_WHITESPACE_RUN, " ")

private fun examPlaceholderCount(text: String): Int =
    EXAM_PLACEHOLDER_RUN.findAll(text).count()

/**
 * Validate one question's type-specific payload + marks. Shared
 * fields (question text, type, id) are the caller's job; this is
 * everything grading reads beyond them.
 */
fun validateExamQuestionPayload(
    draft: ExamQuestionDraft,
    path: String,
): List<DraftIssue> {
    val check = ExamIssues(path)
    val type = ExamQuestionType.fromWireName(draft.type) ?: run {
        check.err(DraftIssueCode.CONTENT_VALUE_INVALID, draft.type)
        return check.issues
    }
    check.checkPoints(draft.points, "Marks", required = true)
    if (draft.difficulty !in setOf("easy", "medium", "hard")) {
        check.err(
            DraftIssueCode.CONTENT_VALUE_INVALID,
            "Difficulty: ${draft.difficulty}",
        )
    }

    val options = draft.options.map { it.trim() }
        .filter { it.isNotEmpty() }
    fun requireOptions() {
        check.requireMin(options.size, 2, "Options")
        check.checkUniqueTexts(draft.options.filter {
            it.isNotBlank()
        }) { "Option ${it + 1}" }
        if (draft.answer.isBlank()) {
            check.err(DraftIssueCode.ANSWER_BLANK)
        } else if (options.isNotEmpty() &&
            draft.answer.trim() !in options
        ) {
            check.err(
                DraftIssueCode.ANSWER_NOT_IN_OPTIONS,
                draft.answer.trim().take(64),
            )
        }
    }
    fun requireParts(needsStimulus: Boolean) {
        check.requireMin(draft.parts.size, 2, "Parts")
        if (needsStimulus) {
            check.requireText(draft.stimulus, "Stimulus")
        }
        draft.parts.forEachIndexed { index, part ->
            val locator = "Part ${part.label.ifBlank { "${index + 1}" }}"
            check.requireText(part.label, "$locator label")
            if (part.question.isBlank()) {
                check.warn(
                    DraftIssueCode.CONTENT_FIELD_BLANK,
                    "$locator question",
                )
            }
            check.requireText(part.answer, "$locator answer")
            val partOptions = part.options.map { it.trim() }
                .filter { it.isNotEmpty() }
            if (partOptions.isNotEmpty()) {
                check.requireMin(partOptions.size, 2, "$locator options")
                if (part.answer.isNotBlank() &&
                    part.answer.trim() !in partOptions
                ) {
                    check.err(
                        DraftIssueCode.ANSWER_NOT_IN_OPTIONS,
                        part.answer.trim().take(64),
                    )
                }
            }
            check.checkPoints(
                part.points, "$locator marks", required = false,
            )
        }
    }
    fun requirePairs() {
        check.requireMin(draft.pairs.size, 2, "Pairs")
        draft.pairs.forEachIndexed { index, pair ->
            if (pair.left.isBlank() || pair.right.isBlank()) {
                check.err(
                    DraftIssueCode.PAIR_BLANK, "Pair ${index + 1}",
                )
            }
        }
        check.checkUniqueTexts(
            draft.pairs.map { it.left }.filter { it.isNotBlank() },
        ) { "Pair ${it + 1} left" }
        check.checkUniqueTexts(
            draft.pairs.map { it.right }.filter { it.isNotBlank() },
        ) { "Pair ${it + 1} right" }
    }
    fun requireAnswer() {
        if (draft.answer.isBlank()) {
            check.err(DraftIssueCode.ANSWER_BLANK)
        }
    }

    when (type) {
        ExamQuestionType.MULTIPLE_CHOICE,
        ExamQuestionType.ERROR_SPOTTING,
        ExamQuestionType.ODD_ONE_OUT,
        ExamQuestionType.CONFIDENCE_MC,
        -> requireOptions()
        ExamQuestionType.MULTIPLE_SELECT -> {
            check.requireMin(options.size, 2, "Options")
            check.checkUniqueTexts(
                draft.options.filter { it.isNotBlank() },
            ) { "Option ${it + 1}" }
            val correct = draft.correctOptions.map { it.trim() }
                .filter { it.isNotEmpty() }
            if (correct.isEmpty()) {
                check.err(DraftIssueCode.CORRECT_TOO_FEW)
            }
            correct.forEach { entry ->
                if (entry !in options) {
                    check.err(
                        DraftIssueCode.CORRECT_NOT_IN_OPTIONS,
                        entry.take(64),
                    )
                }
            }
        }
        ExamQuestionType.TRUE_FALSE -> {
            if (draft.answer.trim().lowercase() !in
                setOf("true", "false")
            ) {
                check.err(DraftIssueCode.TF_ANSWER_INVALID)
            }
        }
        ExamQuestionType.FILL_BLANK -> {
            if (examPlaceholderCount(draft.question) < 1) {
                check.err(DraftIssueCode.FILL_NO_PLACEHOLDER)
            }
            requireAnswer()
        }
        ExamQuestionType.SHORT_ANSWER, ExamQuestionType.FLASHCARD,
        ExamQuestionType.SENTENCE_CORRECTION,
        -> requireAnswer()
        ExamQuestionType.ORDERING -> {
            check.requireMin(draft.items.size, 2, "Items")
            check.checkUniqueTexts(draft.items) { "Item ${it + 1}" }
        }
        ExamQuestionType.RANKING -> {
            check.requireMin(draft.items.size, 3, "Items")
            check.checkUniqueTexts(draft.items) { "Item ${it + 1}" }
        }
        ExamQuestionType.MATCHING,
        ExamQuestionType.DIAGRAM_LABELLING,
        -> requirePairs()
        ExamQuestionType.WORD_BANK -> {
            val slots = examPlaceholderCount(draft.question)
            val blanks = draft.blanks.map { it.trim() }
            if (blanks.isEmpty() || slots != blanks.size) {
                check.err(
                    DraftIssueCode.PLACEHOLDER_MISMATCH,
                    "$slots ___ / ${blanks.size} blanks",
                )
            }
            blanks.forEachIndexed { index, blank ->
                if (blank.isEmpty()) {
                    check.err(
                        DraftIssueCode.BLANK_BLANK, "Blank ${index + 1}",
                    )
                }
            }
            val pool = draft.wordBank.map { it.trim() }
                .filter { it.isNotEmpty() }
            if (pool.isNotEmpty()) {
                blanks.filter { it.isNotEmpty() }.forEach { blank ->
                    if (blank !in pool) {
                        check.err(
                            DraftIssueCode.BLANK_NOT_IN_POOL,
                            blank.take(64),
                        )
                    }
                }
            }
        }
        ExamQuestionType.CLOZE_PASSAGE -> {
            val slots = examPlaceholderCount(
                draft.stimulus.ifBlank { draft.question },
            )
            val blanks = draft.blanks.map { it.trim() }
            if (blanks.isEmpty() || slots != blanks.size) {
                check.err(
                    DraftIssueCode.PLACEHOLDER_MISMATCH,
                    "$slots ___ / ${blanks.size} blanks",
                )
            }
            blanks.forEachIndexed { index, blank ->
                if (blank.isEmpty()) {
                    check.err(
                        DraftIssueCode.BLANK_BLANK, "Blank ${index + 1}",
                    )
                }
            }
        }
        ExamQuestionType.PASSAGE_SET, ExamQuestionType.CASE_SET,
        ExamQuestionType.SOURCE_ANALYSIS,
        -> requireParts(needsStimulus = true)
        ExamQuestionType.MULTI_PART ->
            requireParts(needsStimulus = false)
        ExamQuestionType.TABLE_INTERPRETATION -> {
            requireOptions()
            val columns = draft.tableColumns.map { it.trim() }
            check.requireMin(
                columns.count { it.isNotEmpty() }, 1, "Table columns",
            )
            columns.forEachIndexed { index, column ->
                if (column.isEmpty()) {
                    check.err(
                        DraftIssueCode.CONTENT_FIELD_BLANK,
                        "Table column ${index + 1}",
                    )
                }
            }
            check.requireMin(draft.tableRows.size, 1, "Table rows")
            draft.tableRows.forEachIndexed { index, row ->
                if (row.cells.size != columns.size) {
                    check.err(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        "Table row ${index + 1} " +
                            "(${row.cells.size}/${columns.size} cells)",
                    )
                }
            }
        }
        ExamQuestionType.CHART_READING -> {
            requireOptions()
            if (draft.chartType !in setOf("bar", "line", "pie")) {
                check.err(
                    DraftIssueCode.CONTENT_VALUE_INVALID,
                    "Chart type: ${draft.chartType}",
                )
            }
            check.requireMin(
                draft.chartLabels.count { it.isNotBlank() },
                1, "Chart labels",
            )
            if (draft.chartLabels.size != draft.chartValues.size) {
                check.err(
                    DraftIssueCode.CONTENT_VALUE_INVALID,
                    "Chart labels/values " +
                        "(${draft.chartLabels.size}/" +
                        "${draft.chartValues.size})",
                )
            }
            draft.chartValues.forEachIndexed { index, value ->
                if (value.parsedExamNumber() == null) {
                    check.err(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        "Chart value ${index + 1}",
                    )
                }
            }
        }
        ExamQuestionType.COMPUTATION -> {
            if (draft.numericValue.isBlank()) {
                check.err(
                    DraftIssueCode.CONTENT_FIELD_BLANK, "Numeric value",
                )
            } else if (draft.numericValue.parsedExamNumber() == null) {
                check.err(
                    DraftIssueCode.CONTENT_VALUE_INVALID,
                    "Numeric value",
                )
            }
            if (draft.numericTolerance.isNotBlank()) {
                val tolerance = draft.numericTolerance
                    .parsedExamNumber()
                if (tolerance == null || tolerance < 0) {
                    check.err(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        "Tolerance",
                    )
                }
            }
        }
        ExamQuestionType.ASSERTION_REASON -> {
            check.requireText(draft.assertion, "Assertion")
            check.requireText(draft.reason, "Reason")
            if (draft.answer.trim() !in ASSERTION_REASON_VERDICTS) {
                check.err(
                    DraftIssueCode.CONTENT_VALUE_INVALID,
                    "Verdict",
                )
            }
        }
        ExamQuestionType.TWO_TIER -> {
            requireOptions()
            check.requireText(draft.tier2Question, "Tier 2 question")
            val tier2Options = draft.tier2Options.map { it.trim() }
                .filter { it.isNotEmpty() }
            check.requireMin(tier2Options.size, 2, "Tier 2 options")
            if (draft.tier2Answer.isBlank()) {
                check.err(
                    DraftIssueCode.CONTENT_FIELD_BLANK, "Tier 2 answer",
                )
            } else if (tier2Options.isNotEmpty() &&
                draft.tier2Answer.trim() !in tier2Options
            ) {
                check.err(
                    DraftIssueCode.ANSWER_NOT_IN_OPTIONS,
                    draft.tier2Answer.trim().take(64),
                )
            }
        }
        ExamQuestionType.GRID_SELECTION -> {
            val rows = draft.gridRows.map { it.trim() }
            val columns = draft.gridColumns.map { it.trim() }
            check.requireMin(
                rows.count { it.isNotEmpty() }, 1, "Grid rows",
            )
            check.requireMin(
                columns.count { it.isNotEmpty() }, 1, "Grid columns",
            )
            check.checkUniqueTexts(rows) { "Grid row ${it + 1}" }
            check.checkUniqueTexts(columns) { "Grid column ${it + 1}" }
            if (draft.gridCorrect.isEmpty()) {
                check.err(DraftIssueCode.CORRECT_TOO_FEW)
            }
            if (draft.gridCorrect.toSet().size !=
                draft.gridCorrect.size
            ) {
                check.err(
                    DraftIssueCode.CONTENT_DUPLICATE, "Grid cells",
                )
            }
            val cells = rows.filter { it.isNotEmpty() }
                .flatMap { row ->
                    columns.filter { it.isNotEmpty() }
                        .map { column -> "$row × $column" }
                }.toSet()
            draft.gridCorrect.forEach { cell ->
                if (cell !in cells) {
                    check.err(
                        DraftIssueCode.CORRECT_NOT_IN_OPTIONS,
                        cell.take(64),
                    )
                }
            }
        }
        ExamQuestionType.SHORT_RESPONSE, ExamQuestionType.ESSAY -> {
            requireAnswer()
            if (draft.rubric.isEmpty()) {
                check.warn(
                    DraftIssueCode.CONTENT_FIELD_BLANK, "Rubric",
                )
            }
            draft.rubric.forEachIndexed { index, entry ->
                check.requireText(
                    entry.criterion, "Rubric ${index + 1} criterion",
                )
                check.checkPoints(
                    entry.points,
                    "Rubric ${index + 1} marks",
                    required = true,
                )
            }
        }
        ExamQuestionType.PRACTICAL_TASK -> {
            check.requireMin(draft.checklist.size, 1, "Checklist")
            draft.checklist.forEachIndexed { index, entry ->
                check.requireText(
                    entry.step, "Checklist ${index + 1} step",
                )
                check.checkPoints(
                    entry.points,
                    "Checklist ${index + 1} marks",
                    required = true,
                )
            }
        }
    }
    return check.issues
}

/** Validate a whole exam paper draft (meta, sections, items). */
fun validateExamPaper(draft: ExamPaperDraft): List<DraftIssue> {
    val issues = mutableListOf<DraftIssue>()
    fun err(code: DraftIssueCode, path: String, detail: String? = null) {
        issues += DraftIssue(IssueSeverity.ERROR, code, path, detail)
    }
    if (draft.title.isBlank()) {
        err(DraftIssueCode.TITLE_BLANK, "Title")
    }
    val passing = draft.passingScore.parsedExamNumber()
    if (passing == null || passing !in 0.0..100.0) {
        err(DraftIssueCode.PASSING_SCORE_INVALID, "Passing score")
    }
    if (draft.timeLimitMinutes.isNotBlank()) {
        val limit = draft.timeLimitMinutes.parsedExamNumber()
        if (limit == null || limit <= 0 || limit > 100_000) {
            err(
                DraftIssueCode.CONTENT_VALUE_INVALID,
                "Time limit", "minutes",
            )
        }
    }
    if (draft.theme.isNotBlank() && draft.theme !in EXAM_THEME_IDS) {
        err(
            DraftIssueCode.CONTENT_VALUE_INVALID,
            "Theme", draft.theme.take(64),
        )
    }
    if (draft.sections.isEmpty()) {
        err(DraftIssueCode.NO_SECTIONS, "Sections")
    }
    if (draft.sections.size > MAX_EXAM_SECTIONS) {
        err(
            DraftIssueCode.TOO_MANY_SECTIONS, "Sections",
            draft.sections.size.toString(),
        )
    }
    val questionCount = draft.sections.sumOf { it.questions.size }
    if (questionCount == 0) {
        err(DraftIssueCode.NO_QUESTIONS, "Questions")
    }
    if (questionCount > MAX_EXAM_QUESTIONS) {
        err(
            DraftIssueCode.CONTENT_TOO_MANY, "Questions",
            "$questionCount (max $MAX_EXAM_QUESTIONS)",
        )
    }
    val seenIds = mutableSetOf<String>()
    val seenText = mutableSetOf<String>()
    draft.sections.forEachIndexed { sectionIndex, section ->
        val sectionPath = "Section ${sectionIndex + 1}"
        if (section.title.isBlank()) {
            err(DraftIssueCode.SECTION_TITLE_BLANK, sectionPath)
        }
        if (section.questions.isEmpty()) {
            issues += DraftIssue(
                IssueSeverity.WARNING,
                DraftIssueCode.NO_QUESTIONS,
                sectionPath,
            )
        }
        section.questions.forEachIndexed { questionIndex, question ->
            val path = "$sectionPath question ${questionIndex + 1}"
            if (question.question.isBlank()) {
                err(DraftIssueCode.QUESTION_BLANK, path)
            } else if (!seenText.add(normalizeExamKey(question.question))) {
                issues += DraftIssue(
                    IssueSeverity.WARNING,
                    DraftIssueCode.DUPLICATE_QUESTION,
                    path,
                    question.question.trim().take(64),
                )
            }
            if (question.id.isBlank() || !seenIds.add(question.id)) {
                err(
                    DraftIssueCode.DUPLICATE_QUESTION,
                    path, question.id.take(64),
                )
            }
            issues += validateExamQuestionPayload(question, path)
        }
    }
    return issues
}
