package io.github.frxdwashere.knowly.feature.create

/**
 * Structured-block form validation: the strict import contract's
 * per-type content rules, checked against the typed
 * [BlockContentDraft] so the author sees field-level problems in the
 * native form instead of a raw import report after save. Errors block
 * save; the three strict-import warnings (scenario without a "best"
 * choice, flowchart decision without branch text, formula $ delimiters,
 * duplicate vocabulary word) stay warnings here too.
 *
 * Field locators are structured [IssueLocator]s; the UI renders
 * them from string resources (EN/FIL), never English built here.
 */

private class ContentIssues(private val path: IssueLocator) {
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

    /** Non-blank + normalized-unique list, as strict stringList checks. */
    fun checkUniqueTexts(
        values: List<String>,
        locator: (Int) -> IssueLocator,
    ) {
        val seen = mutableSetOf<String>()
        values.forEachIndexed { index, value ->
            if (value.isBlank()) {
                errLoc(DraftIssueCode.CONTENT_FIELD_BLANK, locator(index))
            } else if (!seen.add(normalizeContentKey(value))) {
                err(DraftIssueCode.CONTENT_DUPLICATE, value.trim().take(64))
            }
        }
    }
}

private val CONTENT_WHITESPACE_RUN = Regex("\\s+")

private fun normalizeContentKey(value: String): String =
    value.trim().lowercase().replace(CONTENT_WHITESPACE_RUN, " ")

/** Validate one structured block's form content. */
fun validateBlockContent(
    type: String,
    content: BlockContentDraft,
    path: IssueLocator,
): List<DraftIssue> {
    val check = ContentIssues(path)
    when (type) {
        "timeline" -> {
            check.requireMin(
                content.timelineEvents.size, 2,
                loc(LocatorKind.EVENTS),
            )
            content.timelineEvents.forEachIndexed { i, event ->
                check.requireText(
                    event.date, loc(LocatorKind.EVENT_DATE, i + 1),
                )
                check.requireText(
                    event.label, loc(LocatorKind.EVENT_LABEL, i + 1),
                )
            }
        }
        "worked-problem" -> {
            check.requireText(content.problem, loc(LocatorKind.PROBLEM))
            check.requireMin(
                content.workedSteps.size, 1, loc(LocatorKind.STEPS),
            )
            content.workedSteps.forEachIndexed { i, step ->
                check.requireText(step.body, loc(LocatorKind.STEP, i + 1))
            }
        }
        "comparison-table" -> {
            if (content.tableColumns.size !in 2..5) {
                check.errLoc(
                    DraftIssueCode.CONTENT_TOO_FEW,
                    loc(
                        LocatorKind.COLUMNS_RANGE, 2, 5,
                        content.tableColumns.size,
                    ),
                )
            }
            check.checkUniqueTexts(content.tableColumns) {
                loc(LocatorKind.COLUMN, it + 1)
            }
            check.requireMin(
                content.tableRows.size, 1, loc(LocatorKind.ROWS),
            )
            content.tableRows.forEachIndexed { i, row ->
                check.requireText(
                    row.label, loc(LocatorKind.ROW_LABEL, i + 1),
                )
                if (row.cells.size > content.tableColumns.size) {
                    check.errLoc(
                        DraftIssueCode.CONTENT_TOO_MANY,
                        loc(LocatorKind.ROW_CELLS, i + 1),
                    )
                }
            }
        }
        "flowchart" -> {
            check.requireMin(
                content.flowSteps.size, 1, loc(LocatorKind.STEPS),
            )
            content.flowSteps.forEachIndexed { i, step ->
                check.requireText(
                    step.label, loc(LocatorKind.STEP_LABEL, i + 1),
                )
                if (step.kind.isNotBlank() &&
                    step.kind !in setOf("start", "step", "decision", "end")
                ) {
                    check.err(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        step.kind.take(64),
                    )
                }
                if (step.kind == "decision" && step.branch.isBlank()) {
                    check.warnLoc(
                        DraftIssueCode.CONTENT_BRANCH_MISSING,
                        loc(LocatorKind.STEP, i + 1),
                    )
                }
            }
        }
        "chart" -> validateChart(content, check)
        "reading-passage" -> {
            check.requireText(content.passage, loc(LocatorKind.PASSAGE))
            if (content.lineOffset.isNotBlank()) {
                val offset = content.lineOffset.trim().toIntOrNull()
                if (offset == null || offset < 0) {
                    check.err(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        content.lineOffset.trim().take(64),
                    )
                }
            }
            val lineCount = if (content.passage.isBlank()) {
                0
            } else {
                content.passage.count { it == '\n' } + 1
            }
            validateChoiceQuestions(
                content.passageQuestions, check,
                withLines = true, passageLines = lineCount,
            )
        }
        "vocabulary" -> {
            check.requireMin(
                content.vocabEntries.size, 1,
                loc(LocatorKind.ENTRIES),
            )
            val seenWords = mutableSetOf<String>()
            content.vocabEntries.forEachIndexed { i, entry ->
                check.requireText(
                    entry.word, loc(LocatorKind.ENTRY_WORD, i + 1),
                )
                check.requireText(
                    entry.definition,
                    loc(LocatorKind.ENTRY_DEFINITION, i + 1),
                )
                if (entry.word.isNotBlank() &&
                    !seenWords.add(normalizeContentKey(entry.word))
                ) {
                    check.warn(
                        DraftIssueCode.CONTENT_DUPLICATE_WORD,
                        entry.word.trim().take(64),
                    )
                }
            }
        }
        "formula" -> {
            check.requireText(content.latex, loc(LocatorKind.FORMULA))
            if (content.latex.contains('$')) {
                check.warn(DraftIssueCode.CONTENT_FORMULA_DELIMITERS)
            }
            content.formulaVariables.forEachIndexed { i, variable ->
                check.requireText(
                    variable.symbol,
                    loc(LocatorKind.VARIABLE_SYMBOL, i + 1),
                )
                check.requireText(
                    variable.meaning,
                    loc(LocatorKind.VARIABLE_MEANING, i + 1),
                )
            }
        }
        "mind-map" -> {
            check.requireText(
                content.mindMapCenter, loc(LocatorKind.CENTER_TOPIC),
            )
            check.requireMin(
                content.mindMapBranches.size, 1,
                loc(LocatorKind.BRANCHES),
            )
            content.mindMapBranches.forEachIndexed { i, branch ->
                check.requireText(
                    branch.label,
                    loc(LocatorKind.BRANCH_LABEL, i + 1),
                )
                check.checkUniqueTexts(branch.children) { child ->
                    loc(
                        LocatorKind.BRANCH_DETAIL,
                        i + 1, child + 1,
                    )
                }
            }
        }
        "scenario" -> {
            check.requireText(
                content.scenarioSituation,
                loc(LocatorKind.SITUATION),
            )
            check.requireMin(
                content.scenarioChoices.size, 2,
                loc(LocatorKind.CHOICES),
            )
            var hasBest = false
            content.scenarioChoices.forEachIndexed { i, choice ->
                check.requireText(
                    choice.label,
                    loc(LocatorKind.CHOICE_LABEL, i + 1),
                )
                check.requireText(
                    choice.outcome,
                    loc(LocatorKind.CHOICE_OUTCOME, i + 1),
                )
                if (choice.verdict.isNotBlank() &&
                    choice.verdict !in setOf("best", "okay", "poor")
                ) {
                    check.err(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        choice.verdict.take(64),
                    )
                }
                if (choice.verdict == "best") hasBest = true
            }
            if (content.scenarioChoices.isNotEmpty() && !hasBest) {
                check.warn(DraftIssueCode.CONTENT_NO_BEST)
            }
        }
    }
    return check.issues
}

private fun validateChart(content: BlockContentDraft, check: ContentIssues) {
    if (content.chartType !in setOf("bar", "line", "pie")) {
        check.err(
            DraftIssueCode.CONTENT_VALUE_INVALID,
            content.chartType.take(64),
        )
    }
    check.requireMin(
        content.chartPoints.size, 2,
        loc(LocatorKind.CHART_POINTS),
    )
    check.checkUniqueTexts(content.chartPoints.map { it.label }) {
        loc(LocatorKind.POINT_LABEL, it + 1)
    }
    var pieTotal = 0.0
    content.chartPoints.forEachIndexed { i, point ->
        val value = point.value.trim().toDoubleOrNull()
        if (value == null || !value.isFinite()) {
            check.errLoc(
                DraftIssueCode.CONTENT_VALUE_INVALID,
                loc(
                    LocatorKind.POINT_VALUE, i + 1,
                    raw = point.value.trim().take(32),
                ),
            )
        } else if (content.chartType == "pie" && value < 0) {
            check.errLoc(
                DraftIssueCode.CONTENT_VALUE_INVALID,
                loc(
                    LocatorKind.POINT_VALUE, i + 1,
                    raw = point.value.trim().take(32),
                ),
            )
        } else {
            pieTotal += value
        }
    }
    if (content.chartType == "pie" && content.chartPoints.isNotEmpty() &&
        pieTotal <= 0.0
    ) {
        check.errLoc(
            DraftIssueCode.CONTENT_VALUE_INVALID,
            loc(LocatorKind.PIE_TOTAL),
        )
    }
    validateChoiceQuestions(
        content.chartQuestions, check,
        withLines = false, passageLines = 0,
    )
}

private fun validateChoiceQuestions(
    questions: List<ChoiceQuestionDraft>,
    check: ContentIssues,
    withLines: Boolean,
    passageLines: Int,
) {
    questions.forEachIndexed { i, q ->
        val locator = loc(LocatorKind.QUESTION, i + 1)
        check.requireText(q.question, locator)
        if (q.options.size !in 2..6) {
            check.errLoc(
                DraftIssueCode.CONTENT_TOO_FEW,
                loc(
                    LocatorKind.OPTIONS_RANGE, 2, 6, q.options.size,
                    parent = locator,
                ),
            )
        }
        check.checkUniqueTexts(q.options) {
            locator.child(LocatorKind.OPTION, it + 1)
        }
        if (q.answer.isBlank()) {
            check.errLoc(
                DraftIssueCode.CONTENT_FIELD_BLANK,
                locator.child(LocatorKind.ANSWER),
            )
        } else if (q.options.isNotEmpty() && q.answer !in q.options) {
            check.err(
                DraftIssueCode.CONTENT_ANSWER_NOT_IN_OPTIONS,
                q.answer.take(64),
            )
        }
        if (withLines) {
            val start = parseLine(
                q.lineStart,
                locator.child(LocatorKind.LINE_START), check,
            )
            val end = parseLine(
                q.lineEnd,
                locator.child(LocatorKind.LINE_END), check,
            )
            if (start != null && end != null && start > end) {
                check.errLoc(
                    DraftIssueCode.CONTENT_VALUE_INVALID,
                    loc(
                        LocatorKind.LINES_RANGE, start, end,
                        parent = locator,
                    ),
                )
            }
            if (passageLines > 0) {
                if (start != null && start > passageLines) {
                    check.errLoc(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        loc(
                            LocatorKind.LINE_OF, start, passageLines,
                            parent = locator,
                        ),
                    )
                }
                if (end != null && end > passageLines) {
                    check.errLoc(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        loc(
                            LocatorKind.LINE_OF, end, passageLines,
                            parent = locator,
                        ),
                    )
                }
            }
        }
    }
}

private fun parseLine(
    raw: String,
    locator: IssueLocator,
    check: ContentIssues,
): Int? {
    if (raw.isBlank()) return null
    val value = raw.trim().toIntOrNull()
    if (value == null || value < 1) {
        check.errLoc(
            DraftIssueCode.CONTENT_VALUE_INVALID,
            loc(
                LocatorKind.LINE_VALUE,
                raw = raw.trim().take(32), parent = locator,
            ),
        )
        return null
    }
    return value
}
