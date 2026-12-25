package io.github.frxdwashere.knowly.feature.create

/**
 * Editor validation: the same rules the strict import contract
 * enforces, checked against the draft so the author sees field-level
 * problems before save instead of a raw import report after it.
 *
 * Tutor coverage (whyCorrect / whyWrong on MC/MS/TF) is a WARNING
 * here, not an error: the repository import path is lenient about
 * tutor explanations for existing content, and a hand-authored deck
 * must not be unsavable just because explanations come later. Forge
 * output is held to the strict bar separately (see ForgeReturn).
 *
 * [DraftIssue.path] is a structured locator (kind + 1-based
 * positions, optionally nested under a parent locator) and
 * [DraftIssue.detailLocator] the same for a field-level locator;
 * [DraftIssue.detail] carries a raw offending value when useful.
 * No user-facing English is built here: the UI maps
 * [DraftIssueCode] and [LocatorKind] to localised text (EN/FIL).
 */

enum class IssueSeverity { ERROR, WARNING }

enum class DraftIssueCode {
    TITLE_BLANK,
    NO_QUESTIONS,
    QUESTION_BLANK,
    DUPLICATE_QUESTION,
    /** Blank or duplicate question id (detail: the id). */
    DUPLICATE_QUESTION_ID,
    ANSWER_BLANK,
    OPTIONS_TOO_FEW,
    OPTION_BLANK,
    OPTION_DUPLICATE,
    ANSWER_NOT_IN_OPTIONS,
    CORRECT_TOO_FEW,
    CORRECT_NOT_IN_OPTIONS,
    CORRECT_ALL_OPTIONS,
    TF_ANSWER_INVALID,
    FILL_NO_PLACEHOLDER,
    ITEMS_TOO_FEW,
    ITEM_BLANK,
    ITEM_DUPLICATE,
    PAIRS_TOO_FEW,
    PAIR_BLANK,
    PAIR_DUPLICATE,
    BLANKS_EMPTY,
    BLANK_BLANK,
    PLACEHOLDER_MISMATCH,
    BLANK_NOT_IN_POOL,
    WORDBANK_DISTRACTORS,
    WORDBANK_DUPLICATE,
    WHY_CORRECT_MISSING,
    WHY_WRONG_MISSING,
    WHY_CORRECT_FORBIDDEN,
    BLOCK_MARKDOWN_BLANK,
    HIGHLIGHT_NOT_SUBSTRING,
    HIGHLIGHT_MARKUP,
    HIGHLIGHT_DUPLICATE,
    CHECKPOINT_UNRESOLVED,
    IMAGE_URL_INVALID,
    IMAGE_ALT_BLANK,
    ACTIVITY_NO_TARGET,
    CONTENT_JSON_INVALID,
    CONTENT_MISSING,
    /** A required structured-form field is blank (detail: locator). */
    CONTENT_FIELD_BLANK,
    /** Too few entries in a structured list (detail: locator/min). */
    CONTENT_TOO_FEW,
    /** Too many entries / out-of-range count (detail: locator). */
    CONTENT_TOO_MANY,
    /** Duplicate entry in a structured list (detail: value). */
    CONTENT_DUPLICATE,
    /** Non-numeric / out-of-range / unknown-enum value (detail). */
    CONTENT_VALUE_INVALID,
    /** Choice-question answer matches no option (detail: answer). */
    CONTENT_ANSWER_NOT_IN_OPTIONS,
    /** Scenario with no "best" choice (warning, as strict import). */
    CONTENT_NO_BEST,
    /** Flowchart decision without branch text (warning). */
    CONTENT_BRANCH_MISSING,
    /** Formula latex carries $ delimiters (warning). */
    CONTENT_FORMULA_DELIMITERS,
    /** Duplicate vocabulary word (warning, as strict import). */
    CONTENT_DUPLICATE_WORD,
    UNKNOWN_BLOCK_TYPE,
    NO_BLOCKS,
    NO_MODULES,
    NO_LESSONS,
    LESSON_TITLE_BLANK,
    MODULE_TITLE_BLANK,
    NO_SECTIONS,
    TOO_MANY_SECTIONS,
    SECTION_TITLE_BLANK,
    SECTION_NO_POINTS,
    TOO_MANY_POINTS,
    POINT_BLANK,
    ESTIMATED_MINUTES_INVALID,
    PASSING_SCORE_INVALID,
    DIFFICULTY_INVALID,
}

/**
 * What a validation locator points at. The UI renders each kind
 * from string resources; [IssueLocator.number] / number2 / number3
 * are 1-based positions or counts, [IssueLocator.raw] a user value
 * (part label, offending text), [IssueLocator.parent] the enclosing
 * locator ("Module 2" + "Lesson 1" + "Checkpoint 3").
 */
enum class LocatorKind {
    TITLE, QUESTIONS, QUESTION, EXAM_QUESTION, CHECKPOINT,
    EXAM_CHECKPOINT, BLOCK, BLOCKS, DIFFICULTY, ESTIMATED_MINUTES,
    MODULES, MODULE, LESSON, QUIZ, FINAL_EXAM, SECTIONS, SECTION,
    PASSING_SCORE, TIME_LIMIT, THEME,
    EVENTS, EVENT_DATE, EVENT_LABEL, PROBLEM, STEPS, STEP,
    COLUMNS_RANGE, COLUMN, ROWS, ROW_LABEL, ROW_CELLS, STEP_LABEL,
    PASSAGE, ENTRIES, ENTRY_WORD, ENTRY_DEFINITION, FORMULA,
    VARIABLE_SYMBOL, VARIABLE_MEANING, CENTER_TOPIC, BRANCHES,
    BRANCH_LABEL, BRANCH_DETAIL, SITUATION, CHOICES, CHOICE_LABEL,
    CHOICE_OUTCOME, CHART_POINTS, POINT_LABEL, POINT_VALUE,
    PIE_TOTAL, OPTIONS_RANGE, OPTION, ANSWER, LINE_START, LINE_END,
    LINES_RANGE, LINE_OF, LINE_VALUE,
    MARKS, DIFFICULTY_VALUE, OPTIONS, PARTS, STIMULUS, PART_LABEL,
    PART_QUESTION, PART_ANSWER, PART_OPTIONS, PART_MARKS, PAIRS,
    PAIR, PAIR_LEFT, PAIR_RIGHT, ITEMS, ITEM, PLACEHOLDER_COUNTS,
    BLANK, TABLE_COLUMNS, TABLE_COLUMN, TABLE_ROWS,
    TABLE_ROW_CELLS, CHART_TYPE_VALUE, CHART_LABELS,
    CHART_LABELS_VALUES, CHART_VALUE, NUMERIC_VALUE, TOLERANCE,
    ASSERTION, REASON, VERDICT, TIER2_QUESTION, TIER2_OPTIONS,
    TIER2_ANSWER, GRID_ROWS, GRID_COLUMNS, GRID_ROW, GRID_COLUMN,
    GRID_CELLS, RUBRIC, RUBRIC_CRITERION, RUBRIC_MARKS, CHECKLIST,
    CHECKLIST_STEP, CHECKLIST_MARKS,
    MINIMUM, RANGE_0_1000, COUNT_MAX, MINUTES,
}

data class IssueLocator(
    val kind: LocatorKind,
    val number: Int? = null,
    val number2: Int? = null,
    val number3: Int? = null,
    val raw: String? = null,
    val parent: IssueLocator? = null,
) {
    fun child(
        kind: LocatorKind,
        number: Int? = null,
        raw: String? = null,
    ): IssueLocator = IssueLocator(
        kind, number = number, raw = raw, parent = this,
    )
}

internal fun loc(
    kind: LocatorKind,
    number: Int? = null,
    number2: Int? = null,
    number3: Int? = null,
    raw: String? = null,
    parent: IssueLocator? = null,
): IssueLocator = IssueLocator(kind, number, number2, number3, raw, parent)

data class DraftIssue(
    val severity: IssueSeverity,
    val code: DraftIssueCode,
    /** Structured locator; the UI localises it (EN/FIL). */
    val path: IssueLocator,
    /** Raw offending value, shown verbatim when present. */
    val detail: String? = null,
    /** Field-level locator detail, localised by the UI. Takes
     * precedence over [detail] when both are set. */
    val detailLocator: IssueLocator? = null,
) {
    val isError: Boolean get() = severity == IssueSeverity.ERROR
}

fun List<DraftIssue>.errors(): List<DraftIssue> = filter { it.isError }
fun List<DraftIssue>.warnings(): List<DraftIssue> = filter { !it.isError }

// Hoisted: validation runs on every editor keystroke over the
// whole draft, so compiling these per question was pure waste.
private val WHITESPACE_RUN = Regex("\\s+")
private val PLACEHOLDER_RUN = Regex("_{3,}")

private fun normalizeKey(value: String): String =
    value.trim().lowercase().replace(WHITESPACE_RUN, " ")

private fun placeholderCount(text: String): Int =
    PLACEHOLDER_RUN.findAll(text).count()

/** Validate one question pool; [label] names the pool for paths. */
fun validateQuestions(
    questions: List<QuestionDraft>,
    label: (Int) -> IssueLocator = {
        loc(LocatorKind.QUESTION, it + 1)
    },
    requireNonEmpty: Boolean = true,
    poolPath: IssueLocator = loc(LocatorKind.QUESTIONS),
): List<DraftIssue> {
    val issues = mutableListOf<DraftIssue>()
    if (requireNonEmpty && questions.isEmpty()) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.NO_QUESTIONS, poolPath,
        )
    }
    val seenText = mutableSetOf<String>()
    questions.forEachIndexed { index, q ->
        val path = label(index)
        if (q.question.isBlank()) {
            issues += DraftIssue(IssueSeverity.ERROR, DraftIssueCode.QUESTION_BLANK, path)
        } else if (!seenText.add(normalizeKey(q.question))) {
            issues += DraftIssue(
                IssueSeverity.ERROR, DraftIssueCode.DUPLICATE_QUESTION, path,
                q.question.trim().take(64),
            )
        }
        validateQuestion(q, path, issues)
    }
    return issues
}

private fun validateQuestion(
    q: QuestionDraft,
    path: IssueLocator,
    issues: MutableList<DraftIssue>,
) {
    fun err(code: DraftIssueCode, detail: String? = null) {
        issues += DraftIssue(IssueSeverity.ERROR, code, path, detail)
    }
    fun warn(code: DraftIssueCode, detail: String? = null) {
        issues += DraftIssue(IssueSeverity.WARNING, code, path, detail)
    }
    when (q.type) {
        "multiple-choice" -> {
            checkOptions(q.options, path, issues, min = 2)
            if (q.answer.isBlank()) {
                err(DraftIssueCode.ANSWER_BLANK)
            } else if (q.answer !in q.options) {
                err(DraftIssueCode.ANSWER_NOT_IN_OPTIONS, q.answer.take(64))
            }
        }
        "multiple-select" -> {
            if (q.options.size !in 3..6) {
                err(DraftIssueCode.OPTIONS_TOO_FEW, q.options.size.toString())
            }
            checkOptionValues(q.options, path, issues)
            if (q.correctOptions.size < 2) {
                err(DraftIssueCode.CORRECT_TOO_FEW)
            }
            q.correctOptions.forEach { correct ->
                if (correct !in q.options) {
                    err(DraftIssueCode.CORRECT_NOT_IN_OPTIONS, correct.take(64))
                }
            }
            if (q.options.isNotEmpty() && q.correctOptions.size >= q.options.size) {
                err(DraftIssueCode.CORRECT_ALL_OPTIONS)
            }
        }
        "true-false" -> {
            if (q.answer.trim().lowercase() !in setOf("true", "false")) {
                err(DraftIssueCode.TF_ANSWER_INVALID)
            }
        }
        "fill-blank" -> {
            if (placeholderCount(q.question) < 1) {
                err(DraftIssueCode.FILL_NO_PLACEHOLDER)
            }
            if (q.answer.isBlank()) err(DraftIssueCode.ANSWER_BLANK)
        }
        "short-answer", "flashcard" -> {
            if (q.answer.isBlank()) err(DraftIssueCode.ANSWER_BLANK)
        }
        "ordering" -> {
            if (q.items.size < 2) err(DraftIssueCode.ITEMS_TOO_FEW)
            checkUniqueNonBlank(
                q.items, path, issues,
                DraftIssueCode.ITEM_BLANK, DraftIssueCode.ITEM_DUPLICATE,
            )
        }
        "matching" -> {
            if (q.pairs.size < 2) err(DraftIssueCode.PAIRS_TOO_FEW)
            q.pairs.forEach { pair ->
                if (pair.left.isBlank() || pair.right.isBlank()) {
                    err(DraftIssueCode.PAIR_BLANK)
                }
            }
            checkUniqueNonBlank(
                q.pairs.map { it.left }, path, issues,
                DraftIssueCode.PAIR_BLANK, DraftIssueCode.PAIR_DUPLICATE,
            )
            checkUniqueNonBlank(
                q.pairs.map { it.right }, path, issues,
                DraftIssueCode.PAIR_BLANK, DraftIssueCode.PAIR_DUPLICATE,
            )
        }
        "word-bank" -> {
            if (q.blanks.isEmpty()) err(DraftIssueCode.BLANKS_EMPTY)
            q.blanks.forEach { if (it.isBlank()) err(DraftIssueCode.BLANK_BLANK) }
            val placeholders = placeholderCount(q.question)
            if (placeholders != q.blanks.size) {
                issues += DraftIssue(
                    IssueSeverity.ERROR,
                    DraftIssueCode.PLACEHOLDER_MISMATCH,
                    path,
                    detailLocator = loc(
                        LocatorKind.PLACEHOLDER_COUNTS,
                        placeholders, q.blanks.size,
                    ),
                )
            }
            val pool = q.wordBank.map { normalizeKey(it) }.toSet()
            q.blanks.forEach { blank ->
                if (blank.isNotBlank() && normalizeKey(blank) !in pool) {
                    err(DraftIssueCode.BLANK_NOT_IN_POOL, blank.trim().take(64))
                }
            }
            checkUniqueNonBlank(
                q.wordBank, path, issues,
                DraftIssueCode.BLANK_BLANK, DraftIssueCode.WORDBANK_DUPLICATE,
            )
            if (q.wordBank.size < q.blanks.size + 2) {
                err(DraftIssueCode.WORDBANK_DISTRACTORS)
            }
        }
    }
    // Tutor coverage: warning in the editor, error for Forge output.
    if (q.type in WHY_CORRECT_TYPES) {
        if (q.tutorWhyCorrect.isBlank()) warn(DraftIssueCode.WHY_CORRECT_MISSING)
        val correctSet = when (q.type) {
            "multiple-choice" -> setOf(q.answer)
            "multiple-select" -> q.correctOptions.toSet()
            else -> setOf(q.answer.trim().lowercase())
        }
        val incorrect = when (q.type) {
            "true-false" -> listOf(
                if (q.answer.trim().lowercase() == "true") "false" else "true",
            )
            else -> q.options.filter { it.isNotBlank() && it !in correctSet }
        }
        val covered = q.tutorWhyWrong
            .filter { it.why.isNotBlank() }
            .map { if (q.type == "true-false") it.option.trim().lowercase() else it.option }
            .toSet()
        val uncovered = incorrect.filter {
            (if (q.type == "true-false") it.lowercase() else it) !in covered
        }
        if (uncovered.isNotEmpty()) {
            warn(
                DraftIssueCode.WHY_WRONG_MISSING,
                uncovered.joinToString(", ") { it.take(32) },
            )
        }
    } else if (q.tutorWhyCorrect.isNotBlank() || q.tutorWhyWrong.isNotEmpty()) {
        warn(DraftIssueCode.WHY_CORRECT_FORBIDDEN)
    }
}

private fun checkOptions(
    options: List<String>,
    path: IssueLocator,
    issues: MutableList<DraftIssue>,
    min: Int,
) {
    if (options.size < min) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.OPTIONS_TOO_FEW, path,
            options.size.toString(),
        )
    }
    checkOptionValues(options, path, issues)
}

private fun checkOptionValues(
    options: List<String>,
    path: IssueLocator,
    issues: MutableList<DraftIssue>,
) = checkUniqueNonBlank(
    options, path, issues,
    DraftIssueCode.OPTION_BLANK, DraftIssueCode.OPTION_DUPLICATE,
)

private fun checkUniqueNonBlank(
    values: List<String>,
    path: IssueLocator,
    issues: MutableList<DraftIssue>,
    blankCode: DraftIssueCode,
    duplicateCode: DraftIssueCode,
) {
    val seen = mutableSetOf<String>()
    values.forEach { value ->
        if (value.isBlank()) {
            issues += DraftIssue(IssueSeverity.ERROR, blankCode, path)
        } else if (!seen.add(normalizeKey(value))) {
            issues += DraftIssue(
                IssueSeverity.ERROR, duplicateCode, path, value.trim().take(64),
            )
        }
    }
}

/** Validate blocks against their checkpoint question pool. */
fun validateBlocks(
    blocks: List<BlockDraft>,
    pool: List<QuestionDraft>,
    label: (Int) -> IssueLocator = { loc(LocatorKind.BLOCK, it + 1) },
    examPool: List<ExamQuestionDraft> = emptyList(),
): List<DraftIssue> {
    val issues = mutableListOf<DraftIssue>()
    // Checkpoint blocks may point at either pool; both sit inline.
    val poolIds = pool.map { it.id }.toSet() +
        examPool.map { it.id }.toSet()
    blocks.forEachIndexed { index, block ->
        val path = label(index)
        fun err(code: DraftIssueCode, detail: String? = null) {
            issues += DraftIssue(IssueSeverity.ERROR, code, path, detail)
        }
        if (block.type !in ALL_BLOCK_TYPES) {
            err(DraftIssueCode.UNKNOWN_BLOCK_TYPE, block.type)
            return@forEachIndexed
        }
        when (block.type) {
            "markdown", "callout", "example" -> {
                if (block.markdown.isBlank()) {
                    err(DraftIssueCode.BLOCK_MARKDOWN_BLANK)
                }
                if (block.type == "callout" && block.tone.isNotBlank() &&
                    block.tone !in setOf("info", "tip", "warning", "definition")
                ) {
                    err(DraftIssueCode.CONTENT_VALUE_INVALID, block.tone.take(64))
                }
            }
            "image" -> {
                if (!isSafeMediaUrl(block.url)) {
                    err(DraftIssueCode.IMAGE_URL_INVALID)
                }
                if (block.alt.isBlank()) err(DraftIssueCode.IMAGE_ALT_BLANK)
            }
            "checkpoint" -> {
                if (block.questionId.isBlank() || block.questionId !in poolIds) {
                    err(DraftIssueCode.CHECKPOINT_UNRESOLVED)
                }
            }
            "activity" -> {
                if (block.deckId.isBlank() && block.markdown.isBlank()) {
                    err(DraftIssueCode.ACTIVITY_NO_TARGET)
                }
            }
            "divider" -> Unit
            else -> {
                // Structured types validate through the typed form
                // model. A legacy/import JSON payload that cannot be
                // parsed into the form is reported, never silently
                // replaced by the template seed.
                val content = block.content
                    ?: blockContentFromJsonText(block.type, block.contentJson)
                when {
                    content != null ->
                        issues += validateBlockContent(block.type, content, path)
                    block.contentJson.isNotBlank() ->
                        err(DraftIssueCode.CONTENT_JSON_INVALID)
                    else -> err(DraftIssueCode.CONTENT_MISSING)
                }
            }
        }
        // highlightedText: a list of exact substrings of THIS block.
        if (block.highlightedText.isNotEmpty()) {
            val seen = mutableSetOf<String>()
            block.highlightedText.forEach { highlight ->
                if (!seen.add(highlight)) {
                    err(DraftIssueCode.HIGHLIGHT_DUPLICATE, highlight.take(64))
                }
                if (highlight.contains("**") || highlight.contains("__") ||
                    highlight.contains('`') || highlight.contains('$') ||
                    highlight.startsWith("#") || highlight.startsWith(">")
                ) {
                    err(DraftIssueCode.HIGHLIGHT_MARKUP, highlight.take(64))
                }
                if (block.markdown.isBlank() || highlight !in block.markdown) {
                    err(DraftIssueCode.HIGHLIGHT_NOT_SUBSTRING, highlight.take(64))
                }
            }
        }
    }
    return issues
}

private fun isSafeMediaUrl(url: String): Boolean =
    url.startsWith("https://") || url.startsWith("data:image/")

private fun checkMinutes(
    value: String,
    path: IssueLocator,
    issues: MutableList<DraftIssue>,
) {
    if (value.isBlank()) return
    val parsed = value.trim().toDoubleOrNull()
    if (parsed == null || !parsed.isFinite() || parsed <= 0) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.ESTIMATED_MINUTES_INVALID, path,
        )
    }
}


/**
 * Validate one exam-grade pool. Shared fields are checked here,
 * and a loaded/authored payload ([ExamQuestionDraft.payloadLoaded])
 * is checked against the strict per-type payload rules so a
 * broken grid/rubric/numeric is caught in the editor instead of
 * at the repository replace on save. A recovered pre-payload
 * draft is not payload-validated: its typed fields are defaults,
 * and the stored payload it never saw stays authoritative.
 * [siblingIds] are the nine-type pool ids: ids must be unique
 * across both pools or a checkpoint reference is ambiguous.
 */
fun validateExamQuestions(
    examQuestions: List<ExamQuestionDraft>,
    label: (Int) -> IssueLocator = {
        loc(LocatorKind.EXAM_QUESTION, it + 1)
    },
    siblingIds: Set<String> = emptySet(),
): List<DraftIssue> {
    val issues = mutableListOf<DraftIssue>()
    val seen = siblingIds.toMutableSet()
    examQuestions.forEachIndexed { index, exam ->
        val path = label(index)
        if (exam.question.isBlank()) {
            issues += DraftIssue(
                IssueSeverity.ERROR, DraftIssueCode.QUESTION_BLANK, path,
            )
        }
        if (exam.type !in EXAM_GRADE_TYPE_WIRES) {
            issues += DraftIssue(
                IssueSeverity.ERROR,
                DraftIssueCode.CONTENT_VALUE_INVALID,
                path,
                exam.type,
            )
        }
        if (exam.id.isBlank() || !seen.add(exam.id)) {
            issues += DraftIssue(
                IssueSeverity.ERROR,
                DraftIssueCode.DUPLICATE_QUESTION_ID,
                path,
                exam.id.take(64),
            )
        }
        if (exam.payloadLoaded && exam.type in EXAM_GRADE_TYPE_WIRES) {
            issues += validateExamQuestionPayload(exam, path)
        }
    }
    return issues
}

fun validateDeck(draft: DeckDraft): List<DraftIssue> {
    val issues = mutableListOf<DraftIssue>()
    if (draft.title.isBlank()) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.TITLE_BLANK,
            loc(LocatorKind.TITLE),
        )
    }
    issues += validateQuestions(draft.questions)
    issues += validateExamQuestions(
        draft.examQuestions,
        siblingIds = draft.questions.map { it.id }.toSet(),
    )
    return issues
}

fun validateModule(draft: ModuleDraft): List<DraftIssue> {
    val issues = mutableListOf<DraftIssue>()
    if (draft.title.isBlank()) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.TITLE_BLANK,
            loc(LocatorKind.TITLE),
        )
    }
    if (draft.difficulty !in 1..3) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.DIFFICULTY_INVALID,
            loc(LocatorKind.DIFFICULTY),
        )
    }
    checkMinutes(
        draft.estimatedMinutes,
        loc(LocatorKind.ESTIMATED_MINUTES), issues,
    )
    if (draft.blocks.isEmpty()) {
        issues += DraftIssue(
            IssueSeverity.WARNING, DraftIssueCode.NO_BLOCKS,
            loc(LocatorKind.BLOCKS),
        )
    }
    issues += validateQuestions(
        draft.questions,
        label = { loc(LocatorKind.CHECKPOINT, it + 1) },
        requireNonEmpty = false,
    )
    issues += validateExamQuestions(
        draft.examQuestions,
        label = { loc(LocatorKind.EXAM_CHECKPOINT, it + 1) },
        siblingIds = draft.questions.map { it.id }.toSet(),
    )
    issues += validateBlocks(
        draft.blocks, draft.questions, examPool = draft.examQuestions,
    )
    return issues
}

private fun validateAssessment(
    assessment: AssessmentDraft,
    path: IssueLocator,
    issues: MutableList<DraftIssue>,
) {
    val passing = assessment.passingScore.trim().toDoubleOrNull()
    if (passing == null || passing !in 0.0..100.0) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.PASSING_SCORE_INVALID, path,
        )
    }
    checkMinutes(assessment.timeLimitMinutes, path, issues)
    issues += validateQuestions(
        assessment.questions,
        label = { path.child(LocatorKind.QUESTION, it + 1) },
        requireNonEmpty = false,
    )
    issues += validateExamQuestions(
        assessment.examQuestions,
        label = { path.child(LocatorKind.EXAM_CHECKPOINT, it + 1) },
        siblingIds = assessment.questions.map { it.id }.toSet(),
    )
}

fun validateCourse(draft: CourseDraft): List<DraftIssue> {
    val issues = mutableListOf<DraftIssue>()
    if (draft.title.isBlank()) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.TITLE_BLANK,
            loc(LocatorKind.TITLE),
        )
    }
    checkMinutes(
        draft.estimatedMinutes,
        loc(LocatorKind.ESTIMATED_MINUTES), issues,
    )
    if (draft.modules.isEmpty()) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.NO_MODULES,
            loc(LocatorKind.MODULES),
        )
    }
    draft.modules.forEachIndexed { mi, module ->
        val modulePath = loc(LocatorKind.MODULE, mi + 1)
        if (module.title.isBlank()) {
            issues += DraftIssue(
                IssueSeverity.ERROR, DraftIssueCode.MODULE_TITLE_BLANK, modulePath,
            )
        }
        if (module.lessons.isEmpty()) {
            issues += DraftIssue(
                IssueSeverity.ERROR, DraftIssueCode.NO_LESSONS, modulePath,
            )
        }
        module.lessons.forEachIndexed { li, lesson ->
            val lessonPath = modulePath.child(LocatorKind.LESSON, li + 1)
            if (lesson.title.isBlank()) {
                issues += DraftIssue(
                    IssueSeverity.ERROR, DraftIssueCode.LESSON_TITLE_BLANK, lessonPath,
                )
            }
            checkMinutes(lesson.estimatedMinutes, lessonPath, issues)
            issues += validateQuestions(
                lesson.questions,
                label = { lessonPath.child(LocatorKind.CHECKPOINT, it + 1) },
                requireNonEmpty = false,
            )
            issues += validateExamQuestions(
                lesson.examQuestions,
                label = {
                    lessonPath.child(
                        LocatorKind.EXAM_CHECKPOINT, it + 1,
                    )
                },
                siblingIds = lesson.questions.map { it.id }.toSet(),
            )
            issues += validateBlocks(
                lesson.blocks, lesson.questions,
                label = { lessonPath.child(LocatorKind.BLOCK, it + 1) },
                examPool = lesson.examQuestions,
            )
        }
        module.quiz?.let { validateAssessment(
                it, modulePath.child(LocatorKind.QUIZ), issues,
            ) }
    }
    draft.finalExam?.let {
        validateAssessment(it, loc(LocatorKind.FINAL_EXAM), issues)
    }
    return issues
}

fun validateCheatSheet(draft: CheatSheetDraft): List<DraftIssue> {
    val issues = mutableListOf<DraftIssue>()
    if (draft.title.isBlank()) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.TITLE_BLANK,
            loc(LocatorKind.TITLE),
        )
    }
    if (draft.sections.isEmpty()) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.NO_SECTIONS,
            loc(LocatorKind.SECTIONS),
        )
    }
    if (draft.sections.size > 20) {
        issues += DraftIssue(
            IssueSeverity.ERROR, DraftIssueCode.TOO_MANY_SECTIONS,
            loc(LocatorKind.SECTIONS),
            draft.sections.size.toString(),
        )
    }
    draft.sections.forEachIndexed { si, section ->
        val path = loc(LocatorKind.SECTION, si + 1)
        if (section.title.isBlank()) {
            issues += DraftIssue(
                IssueSeverity.ERROR, DraftIssueCode.SECTION_TITLE_BLANK, path,
            )
        }
        if (section.points.isEmpty()) {
            issues += DraftIssue(
                IssueSeverity.WARNING, DraftIssueCode.SECTION_NO_POINTS, path,
            )
        }
        if (section.points.size > 15) {
            issues += DraftIssue(
                IssueSeverity.ERROR, DraftIssueCode.TOO_MANY_POINTS, path,
                section.points.size.toString(),
            )
        }
        section.points.forEach { point ->
            if (point.text.isBlank()) {
                issues += DraftIssue(
                    IssueSeverity.ERROR, DraftIssueCode.POINT_BLANK, path,
                )
            }
        }
    }
    return issues
}
