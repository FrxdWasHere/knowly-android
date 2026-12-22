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
 * [DraftIssue.detail] carries a short locator/value (e.g. "Event 2",
 * the offending value) the UI interpolates into localised text.
 */

private class ContentIssues(private val path: String) {
    val issues = mutableListOf<DraftIssue>()

    fun err(code: DraftIssueCode, detail: String? = null) {
        issues += DraftIssue(IssueSeverity.ERROR, code, path, detail)
    }

    fun warn(code: DraftIssueCode, detail: String? = null) {
        issues += DraftIssue(IssueSeverity.WARNING, code, path, detail)
    }

    fun requireText(value: String, locator: String) {
        if (value.isBlank()) err(DraftIssueCode.CONTENT_FIELD_BLANK, locator)
    }

    fun requireMin(size: Int, min: Int, locator: String) {
        if (size < min) {
            err(DraftIssueCode.CONTENT_TOO_FEW, "$locator (min $min)")
        }
    }

    /** Non-blank + normalized-unique list, as strict stringList checks. */
    fun checkUniqueTexts(values: List<String>, locator: (Int) -> String) {
        val seen = mutableSetOf<String>()
        values.forEachIndexed { index, value ->
            if (value.isBlank()) {
                err(DraftIssueCode.CONTENT_FIELD_BLANK, locator(index))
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
    path: String,
): List<DraftIssue> {
    val check = ContentIssues(path)
    when (type) {
        "timeline" -> {
            check.requireMin(content.timelineEvents.size, 2, "Events")
            content.timelineEvents.forEachIndexed { i, event ->
                check.requireText(event.date, "Event ${i + 1} date")
                check.requireText(event.label, "Event ${i + 1} label")
            }
        }
        "worked-problem" -> {
            check.requireText(content.problem, "Problem")
            check.requireMin(content.workedSteps.size, 1, "Steps")
            content.workedSteps.forEachIndexed { i, step ->
                check.requireText(step.body, "Step ${i + 1}")
            }
        }
        "comparison-table" -> {
            if (content.tableColumns.size !in 2..5) {
                check.err(
                    DraftIssueCode.CONTENT_TOO_FEW,
                    "Columns (2-5, now ${content.tableColumns.size})",
                )
            }
            check.checkUniqueTexts(content.tableColumns) { "Column ${it + 1}" }
            check.requireMin(content.tableRows.size, 1, "Rows")
            content.tableRows.forEachIndexed { i, row ->
                check.requireText(row.label, "Row ${i + 1} label")
                if (row.cells.size > content.tableColumns.size) {
                    check.err(
                        DraftIssueCode.CONTENT_TOO_MANY,
                        "Row ${i + 1} cells",
                    )
                }
            }
        }
        "flowchart" -> {
            check.requireMin(content.flowSteps.size, 1, "Steps")
            content.flowSteps.forEachIndexed { i, step ->
                check.requireText(step.label, "Step ${i + 1} label")
                if (step.kind.isNotBlank() &&
                    step.kind !in setOf("start", "step", "decision", "end")
                ) {
                    check.err(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        step.kind.take(64),
                    )
                }
                if (step.kind == "decision" && step.branch.isBlank()) {
                    check.warn(
                        DraftIssueCode.CONTENT_BRANCH_MISSING,
                        "Step ${i + 1}",
                    )
                }
            }
        }
        "chart" -> validateChart(content, check)
        "reading-passage" -> {
            check.requireText(content.passage, "Passage")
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
            check.requireMin(content.vocabEntries.size, 1, "Entries")
            val seenWords = mutableSetOf<String>()
            content.vocabEntries.forEachIndexed { i, entry ->
                check.requireText(entry.word, "Entry ${i + 1} word")
                check.requireText(
                    entry.definition, "Entry ${i + 1} definition",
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
            check.requireText(content.latex, "Formula")
            if (content.latex.contains('$')) {
                check.warn(DraftIssueCode.CONTENT_FORMULA_DELIMITERS)
            }
            content.formulaVariables.forEachIndexed { i, variable ->
                check.requireText(variable.symbol, "Variable ${i + 1} symbol")
                check.requireText(
                    variable.meaning, "Variable ${i + 1} meaning",
                )
            }
        }
        "mind-map" -> {
            check.requireText(content.mindMapCenter, "Center topic")
            check.requireMin(content.mindMapBranches.size, 1, "Branches")
            content.mindMapBranches.forEachIndexed { i, branch ->
                check.requireText(branch.label, "Branch ${i + 1} label")
                check.checkUniqueTexts(branch.children) { child ->
                    "Branch ${i + 1} detail ${child + 1}"
                }
            }
        }
        "scenario" -> {
            check.requireText(content.scenarioSituation, "Situation")
            check.requireMin(content.scenarioChoices.size, 2, "Choices")
            var hasBest = false
            content.scenarioChoices.forEachIndexed { i, choice ->
                check.requireText(choice.label, "Choice ${i + 1} label")
                check.requireText(choice.outcome, "Choice ${i + 1} outcome")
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
    check.requireMin(content.chartPoints.size, 2, "Chart points")
    check.checkUniqueTexts(content.chartPoints.map { it.label }) {
        "Point ${it + 1} label"
    }
    var pieTotal = 0.0
    content.chartPoints.forEachIndexed { i, point ->
        val value = point.value.trim().toDoubleOrNull()
        if (value == null || !value.isFinite()) {
            check.err(
                DraftIssueCode.CONTENT_VALUE_INVALID,
                "Point ${i + 1}: ${point.value.trim().take(32)}",
            )
        } else if (content.chartType == "pie" && value < 0) {
            check.err(
                DraftIssueCode.CONTENT_VALUE_INVALID,
                "Point ${i + 1}: ${point.value.trim().take(32)}",
            )
        } else {
            pieTotal += value
        }
    }
    if (content.chartType == "pie" && content.chartPoints.isNotEmpty() &&
        pieTotal <= 0.0
    ) {
        check.err(DraftIssueCode.CONTENT_VALUE_INVALID, "Pie total")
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
        val locator = "Question ${i + 1}"
        check.requireText(q.question, locator)
        if (q.options.size !in 2..6) {
            check.err(
                DraftIssueCode.CONTENT_TOO_FEW,
                "$locator options (2-6, now ${q.options.size})",
            )
        }
        check.checkUniqueTexts(q.options) { "$locator option ${it + 1}" }
        if (q.answer.isBlank()) {
            check.err(DraftIssueCode.CONTENT_FIELD_BLANK, "$locator answer")
        } else if (q.options.isNotEmpty() && q.answer !in q.options) {
            check.err(
                DraftIssueCode.CONTENT_ANSWER_NOT_IN_OPTIONS,
                q.answer.take(64),
            )
        }
        if (withLines) {
            val start = parseLine(q.lineStart, "$locator line start", check)
            val end = parseLine(q.lineEnd, "$locator line end", check)
            if (start != null && end != null && start > end) {
                check.err(
                    DraftIssueCode.CONTENT_VALUE_INVALID,
                    "$locator lines $start-$end",
                )
            }
            if (passageLines > 0) {
                if (start != null && start > passageLines) {
                    check.err(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        "$locator line $start of $passageLines",
                    )
                }
                if (end != null && end > passageLines) {
                    check.err(
                        DraftIssueCode.CONTENT_VALUE_INVALID,
                        "$locator line $end of $passageLines",
                    )
                }
            }
        }
    }
}

private fun parseLine(
    raw: String,
    locator: String,
    check: ContentIssues,
): Int? {
    if (raw.isBlank()) return null
    val value = raw.trim().toIntOrNull()
    if (value == null || value < 1) {
        check.err(
            DraftIssueCode.CONTENT_VALUE_INVALID,
            "$locator: ${raw.trim().take(32)}",
        )
        return null
    }
    return value
}
