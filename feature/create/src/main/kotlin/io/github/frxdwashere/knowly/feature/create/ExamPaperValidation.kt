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

private class ExamIssues(private val path: IssueLocator) {
    val issues = mutableListOf<DraftIssue>()

    fun err(code: DraftIssueCode, detail: String? = null) {
        issues += DraftIssue(IssueSeverity.ERROR, code, path, detail)
    }

    fun errLoc(code: DraftIssueCode, locator: IssueLocator) {
        issues += DraftIssue(
            IssueSeverity.ERROR, code, path, detailLocator = locator,
        )
    }

    fun warn(code: DraftIssueCode, detail: String? = null) {
        issues += DraftIssue(IssueSeverity.WARNING, code, path, detail)
    }

    fun warnLoc(code: DraftIssueCode, locator: IssueLocator) {
        issues += DraftIssue(
            IssueSeverity.WARNING, code, path, detailLocator = locator,
        )
    }

    fun requireText(value: String, locator: IssueLocator) {
        if (value.isBlank()) {
            errLoc(DraftIssueCode.CONTENT_FIELD_BLANK, locator)
        }
    }

    fun requireMin(size: Int, min: Int, locator: IssueLocator) {
        if (size < min) {
            errLoc(
                DraftIssueCode.CONTENT_TOO_FEW,
                loc(LocatorKind.MINIMUM, min, parent = locator),
            )
        }
    }

    /** Marks text must parse into (0, 1000]; blank only if allowed. */
    fun checkPoints(
        value: String,
        locator: IssueLocator,
        required: Boolean,
    ) {
        if (value.isBlank()) {
            if (required) {
                errLoc(DraftIssueCode.CONTENT_FIELD_BLANK, locator)
            }
            return
        }
        val parsed = value.parsedExamNumber()
        if (parsed == null || parsed <= 0 || parsed > 1000) {
            errLoc(
                DraftIssueCode.CONTENT_VALUE_INVALID,
                loc(LocatorKind.RANGE_0_1000, parent = locator),
            )
        }
    }

    /**
     * Non-blank + normalized-unique entries, as strict import.
     * [values] carry their original 0-based index so a locator
     * still names the field the author sees after blank entries
     * were filtered out of a pool.
     */
    fun checkUniqueTexts(
        values: Iterable<IndexedValue<String>>,
        locator: (Int) -> IssueLocator,
    ) {
        val seen = mutableSetOf<String>()
        values.forEach { (index, value) ->
            if (value.isBlank()) {
                errLoc(
                    DraftIssueCode.CONTENT_FIELD_BLANK, locator(index),
                )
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
    path: IssueLocator,
): List<DraftIssue> {
    val check = ExamIssues(path)
    val type = ExamQuestionType.fromWireName(draft.type) ?: run {
        check.err(DraftIssueCode.CONTENT_VALUE_INVALID, draft.type)
        return check.issues
    }
    check.checkPoints(
        draft.points, loc(LocatorKind.MARKS), required = true,
    )
    if (draft.difficulty !in setOf("easy", "medium", "hard")) {
        check.errLoc(
            DraftIssueCode.CONTENT_VALUE_INVALID,
            loc(LocatorKind.DIFFICULTY_VALUE, raw = draft.difficulty),
        )
    }

    val options = draft.options.map { it.trim() }
        .filter { it.isNotEmpty() }
    fun requireOptions() {
        check.requireMin(options.size, 2, loc(LocatorKind.OPTIONS))
        check.checkUniqueTexts(
            draft.options.withIndex()
                .filter { it.value.isNotBlank() },
        ) { loc(LocatorKind.OPTION, it + 1) }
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
        check.requireMin(draft.parts.size, 2, loc(LocatorKind.PARTS))
        if (needsStimulus) {
            check.requireText(draft.stimulus, loc(LocatorKind.STIMULUS))
        }
        draft.parts.forEachIndexed { index, part ->
            val partLabel = part.label.ifBlank { "${index + 1}" }
            check.requireText(
                part.label,
                loc(LocatorKind.PART_LABEL, raw = partLabel),
            )
            if (part.question.isBlank()) {
                check.warnLoc(
                    DraftIssueCode.CONTENT_FIELD_BLANK,
                    loc(LocatorKind.PART_QUESTION, raw = partLabel),
                )
            }
            check.requireText(
                part.answer,
                loc(LocatorKind.PART_ANSWER, raw = partLabel),
            )
            val partOptions = part.options.map { it.trim() }
                .filter { it.isNotEmpty() }
            if (partOptions.isNotEmpty()) {
                check.requireMin(
                    partOptions.size, 2,
                    loc(LocatorKind.PART_OPTIONS, raw = partLabel),
                )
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
                part.points,
                loc(LocatorKind.PART_MARKS, raw = partLabel),
                required = false,
            )
        }
    }
    fun requirePairs() {
        check.requireMin(draft.pairs.size, 2, loc(LocatorKind.PAIRS))
        draft.pairs.forEachIndexed { index, pair ->
            if (pair.left.isBlank() || pair.right.isBlank()) {
                check.errLoc(
                    DraftIssueCode.PAIR_BLANK,
                    loc(LocatorKind.PAIR, index + 1),
                )
            }
        }
        check.checkUniqueTexts(
            draft.pairs.map { it.left }.withIndex()
                .filter { it.value.isNotBlank() },
        ) { loc(LocatorKind.PAIR_LEFT, it + 1) }
        check.checkUniqueTexts(
            draft.pairs.map { it.right }.withIndex()
                .filter { it.value.isNotBlank() },
        ) { loc(LocatorKind.PAIR_RIGHT, it + 1) }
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
            check.requireMin(
                options.size, 2, loc(LocatorKind.OPTIONS),
            )
            check.checkUniqueTexts(
                draft.options.withIndex()
                    .filter { it.value.isNotBlank() },
            ) { loc(LocatorKind.OPTION, it + 1) }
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
            check.requireMin(draft.items.size, 2, loc(LocatorKind.ITEMS))
            check.checkUniqueTexts(draft.items.withIndex()) {
                loc(LocatorKind.ITEM, it + 1)
            }
        }
        ExamQuestionType.RANKING -> {
            check.requireMin(draft.items.size, 3, loc(LocatorKind.ITEMS))
            check.checkUniqueTexts(draft.items.withIndex()) {
                loc(LocatorKind.ITEM, it + 1)
            }
        }
        ExamQuestionType.MATCHING,
        ExamQuestionType.DIAGRAM_LABELLING,
        -> requirePairs()
        ExamQuestionType.WORD_BANK -> {
            val slots = examPlaceholderCount(draft.question)
            val blanks = draft.blanks.map { it.trim() }
            if (blanks.isEmpty() || slots != blanks.size) {
                check.errLoc(
                    DraftIssueCode.PLACEHOLDER_MISMATCH,
                    loc(
                        LocatorKind.PLACEHOLDER_COUNTS,
                        slots, blanks.size,
                    ),
                )
            }
            blanks.forEachIndexed { index, blank ->
                if (blank.isEmpty()) {
                    check.errLoc(
                        DraftIssueCode.BLANK_BLANK,
                        loc(LocatorKind.BLANK, index + 1),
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
                check.errLoc(
                    DraftIssueCode.PLACEHOLDER_MISMATCH,
                    loc(
                        LocatorKind.PLACEHOLDER_COUNTS,
                        slots, blanks.size,
                    ),
                )
            }
            blanks.forEachIndexed { index, blank ->
                if (blank.isEmpty()) {
                    check.errLoc(
                        DraftIssueCode.BLANK_BLANK,
                        loc(LocatorKind.BLANK, index + 1),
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
                columns.count { it.isNotEmpty() }, 1,
                loc(LocatorKind.TABLE_COLUMNS),
            )
            columns.forEachIndexed { index, column ->
                if (column.isEmpty()) {
                    check.errLoc(
                        DraftIssueCode.CONTENT_FIELD_BLANK,
                        loc(LocatorKind.TABLE_COLUMN, index + 1),
                    )
                }
            }
            check.requireMin(
                draft.tableRows.size, 1,
                loc(LocatorKind.TABLE_ROWS),
            )
            draft.tableRows.forEachIndexed { index, row ->
                if (row.cells.size != columns.size) {
                    check.errLoc(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        loc(
                            LocatorKind.TABLE_ROW_CELLS,
                            index + 1, row.cells.size, columns.size,
                        ),
                    )
                }
            }
        }
        ExamQuestionType.CHART_READING -> {
            requireOptions()
            if (draft.chartType !in setOf("bar", "line", "pie")) {
                check.errLoc(
                    DraftIssueCode.CONTENT_VALUE_INVALID,
                    loc(
                        LocatorKind.CHART_TYPE_VALUE,
                        raw = draft.chartType,
                    ),
                )
            }
            check.requireMin(
                draft.chartLabels.count { it.isNotBlank() },
                1, loc(LocatorKind.CHART_LABELS),
            )
            if (draft.chartLabels.size != draft.chartValues.size) {
                check.errLoc(
                    DraftIssueCode.CONTENT_VALUE_INVALID,
                    loc(
                        LocatorKind.CHART_LABELS_VALUES,
                        draft.chartLabels.size,
                        draft.chartValues.size,
                    ),
                )
            }
            draft.chartValues.forEachIndexed { index, value ->
                if (value.parsedExamNumber() == null) {
                    check.errLoc(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        loc(LocatorKind.CHART_VALUE, index + 1),
                    )
                }
            }
        }
        ExamQuestionType.COMPUTATION -> {
            if (draft.numericValue.isBlank()) {
                check.errLoc(
                    DraftIssueCode.CONTENT_FIELD_BLANK,
                    loc(LocatorKind.NUMERIC_VALUE),
                )
            } else if (draft.numericValue.parsedExamNumber() == null) {
                check.errLoc(
                    DraftIssueCode.CONTENT_VALUE_INVALID,
                    loc(LocatorKind.NUMERIC_VALUE),
                )
            }
            if (draft.numericTolerance.isNotBlank()) {
                val tolerance = draft.numericTolerance
                    .parsedExamNumber()
                if (tolerance == null || tolerance < 0) {
                    check.errLoc(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        loc(LocatorKind.TOLERANCE),
                    )
                }
            }
        }
        ExamQuestionType.ASSERTION_REASON -> {
            check.requireText(draft.assertion, loc(LocatorKind.ASSERTION))
            check.requireText(draft.reason, loc(LocatorKind.REASON))
            if (draft.answer.trim() !in ASSERTION_REASON_VERDICTS) {
                check.errLoc(
                    DraftIssueCode.CONTENT_VALUE_INVALID,
                    loc(LocatorKind.VERDICT),
                )
            }
        }
        ExamQuestionType.TWO_TIER -> {
            requireOptions()
            check.requireText(
                draft.tier2Question,
                loc(LocatorKind.TIER2_QUESTION),
            )
            val tier2Options = draft.tier2Options.map { it.trim() }
                .filter { it.isNotEmpty() }
            check.requireMin(
                tier2Options.size, 2,
                loc(LocatorKind.TIER2_OPTIONS),
            )
            if (draft.tier2Answer.isBlank()) {
                check.errLoc(
                    DraftIssueCode.CONTENT_FIELD_BLANK,
                    loc(LocatorKind.TIER2_ANSWER),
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
                rows.count { it.isNotEmpty() }, 1,
                loc(LocatorKind.GRID_ROWS),
            )
            check.requireMin(
                columns.count { it.isNotEmpty() }, 1,
                loc(LocatorKind.GRID_COLUMNS),
            )
            check.checkUniqueTexts(rows.withIndex()) {
                loc(LocatorKind.GRID_ROW, it + 1)
            }
            check.checkUniqueTexts(columns.withIndex()) {
                loc(LocatorKind.GRID_COLUMN, it + 1)
            }
            if (draft.gridCorrect.isEmpty()) {
                check.err(DraftIssueCode.CORRECT_TOO_FEW)
            }
            if (draft.gridCorrect.toSet().size !=
                draft.gridCorrect.size
            ) {
                check.errLoc(
                    DraftIssueCode.CONTENT_DUPLICATE,
                    loc(LocatorKind.GRID_CELLS),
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
                check.warnLoc(
                    DraftIssueCode.CONTENT_FIELD_BLANK,
                    loc(LocatorKind.RUBRIC),
                )
            }
            draft.rubric.forEachIndexed { index, entry ->
                check.requireText(
                    entry.criterion,
                    loc(LocatorKind.RUBRIC_CRITERION, index + 1),
                )
                check.checkPoints(
                    entry.points,
                    loc(LocatorKind.RUBRIC_MARKS, index + 1),
                    required = true,
                )
            }
        }
        ExamQuestionType.PRACTICAL_TASK -> {
            check.requireMin(
                draft.checklist.size, 1,
                loc(LocatorKind.CHECKLIST),
            )
            draft.checklist.forEachIndexed { index, entry ->
                check.requireText(
                    entry.step,
                    loc(LocatorKind.CHECKLIST_STEP, index + 1),
                )
                check.checkPoints(
                    entry.points,
                    loc(LocatorKind.CHECKLIST_MARKS, index + 1),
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
    fun err(
        code: DraftIssueCode,
        path: IssueLocator,
        detail: String? = null,
        detailLocator: IssueLocator? = null,
    ) {
        issues += DraftIssue(
            IssueSeverity.ERROR, code, path, detail, detailLocator,
        )
    }
    if (draft.title.isBlank()) {
        err(DraftIssueCode.TITLE_BLANK, loc(LocatorKind.TITLE))
    }
    val passing = draft.passingScore.parsedExamNumber()
    if (passing == null || passing !in 0.0..100.0) {
        err(
            DraftIssueCode.PASSING_SCORE_INVALID,
            loc(LocatorKind.PASSING_SCORE),
        )
    }
    if (draft.timeLimitMinutes.isNotBlank()) {
        val limit = draft.timeLimitMinutes.parsedExamNumber()
        if (limit == null || limit <= 0 || limit > 100_000) {
            err(
                DraftIssueCode.CONTENT_VALUE_INVALID,
                loc(LocatorKind.TIME_LIMIT),
                detailLocator = loc(LocatorKind.MINUTES),
            )
        }
    }
    if (draft.theme.isNotBlank() && draft.theme !in EXAM_THEME_IDS) {
        err(
            DraftIssueCode.CONTENT_VALUE_INVALID,
            loc(LocatorKind.THEME), draft.theme.take(64),
        )
    }
    if (draft.sections.isEmpty()) {
        err(DraftIssueCode.NO_SECTIONS, loc(LocatorKind.SECTIONS))
    }
    if (draft.sections.size > MAX_EXAM_SECTIONS) {
        err(
            DraftIssueCode.TOO_MANY_SECTIONS, loc(LocatorKind.SECTIONS),
            draft.sections.size.toString(),
        )
    }
    val questionCount = draft.sections.sumOf { it.questions.size }
    if (questionCount == 0) {
        err(DraftIssueCode.NO_QUESTIONS, loc(LocatorKind.QUESTIONS))
    }
    if (questionCount > MAX_EXAM_QUESTIONS) {
        err(
            DraftIssueCode.CONTENT_TOO_MANY, loc(LocatorKind.QUESTIONS),
            detailLocator = loc(
                LocatorKind.COUNT_MAX,
                questionCount, MAX_EXAM_QUESTIONS,
            ),
        )
    }
    val seenIds = mutableSetOf<String>()
    val seenText = mutableSetOf<String>()
    draft.sections.forEachIndexed { sectionIndex, section ->
        val sectionPath = loc(LocatorKind.SECTION, sectionIndex + 1)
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
            val path = sectionPath.child(
                LocatorKind.QUESTION, questionIndex + 1,
            )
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
                    DraftIssueCode.DUPLICATE_QUESTION_ID,
                    path, question.id.take(64),
                )
            }
            issues += validateExamQuestionPayload(question, path)
        }
    }
    return issues
}
