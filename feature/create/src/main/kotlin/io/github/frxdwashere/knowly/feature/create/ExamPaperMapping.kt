package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.model.ChartType
import io.github.frxdwashere.knowly.core.model.ChecklistStep
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.EXAM_COLORS
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamPart
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.ExamSource
import io.github.frxdwashere.knowly.core.model.ExamSourceKind
import io.github.frxdwashere.knowly.core.model.GridSpec
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.QuestionSurface
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.core.model.RubricCriterion
import io.github.frxdwashere.knowly.core.model.StimulusChart
import io.github.frxdwashere.knowly.core.model.StimulusTable
import io.github.frxdwashere.knowly.core.model.Tier2
import io.github.frxdwashere.knowly.core.model.TutorNotes
import io.github.frxdwashere.knowly.core.model.WhyWrong
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Exam paper <-> draft mapping. The draft carries every domain
 * field, so load -> edit -> save is lossless for known fields
 * (source, favourite/archived, created-at and every question
 * payload ride through), and the canonical flat `answer` is
 * re-derived from the structured payload exactly as strict import
 * derives it, so an edited paper grades and exports identically
 * to an imported one.
 */

/**
 * All 29 type wires, in registry order (paper editor;
 * unification step 3, editor surface): derived from the
 * registry capability flags, same order as before.
 */
val EXAM_ALL_TYPE_WIRES: List<String> =
    QuestionTypeRegistry
        .typesFor(QuestionSurface.EXAM_PAPER_EDITOR)
        .map { it.wireName }

/** Number as typed in a form: 2.0 -> "2", 2.5 -> "2.5". */
internal fun examNumberText(value: Double): String =
    if (value == value.toLong().toDouble() &&
        kotlin.math.abs(value) < 1e15
    ) {
        value.toLong().toString()
    } else {
        value.toString()
    }

internal fun String.parsedExamNumber(): Double? =
    trim().toDoubleOrNull()?.takeIf { it.isFinite() }

fun ExamQuestion.toExamDraft(rawJson: String = ""): ExamQuestionDraft =
    ExamQuestionDraft(
        id = id,
        type = type.wireName,
        question = question,
        answer = answer,
        difficulty = difficulty.wireName,
        options = options,
        correctOptions = correctOptions,
        explanation = explanation ?: "",
        incorrectExplanation = incorrectExplanation ?: "",
        concept = concept ?: "",
        hint = hint ?: "",
        tags = tags,
        tutorSimple = tutor?.simple ?: "",
        tutorWhyCorrect = tutor?.whyCorrect ?: "",
        tutorMnemonic = tutor?.mnemonic ?: "",
        tutorExample = tutor?.example ?: "",
        tutorWhyWrong = tutor?.whyWrong.orEmpty()
            .map { WhyWrongDraft(it.option, it.why) },
        stimulus = stimulus ?: "",
        points = examNumberText(points),
        items = items,
        pairs = pairs.map { PairDraft(it.left, it.right) },
        blanks = blanks,
        wordBank = wordBank,
        tableColumns = stimulusTable?.columns ?: emptyList(),
        tableRows = stimulusTable?.rows.orEmpty()
            .map { ExamTableRowDraft(it) },
        chartType = stimulusChart?.chartType?.wireName ?: "bar",
        chartLabels = stimulusChart?.labels ?: emptyList(),
        chartValues = stimulusChart?.values.orEmpty()
            .map { examNumberText(it) },
        chartUnit = stimulusChart?.unit ?: "",
        numericValue = numeric?.let { examNumberText(it.value) } ?: "",
        numericTolerance = numeric?.tolerance
            ?.let { examNumberText(it) } ?: "",
        numericUnit = numeric?.unit ?: "",
        rubric = rubric.map {
            RubricDraft(it.criterion, examNumberText(it.points))
        },
        parts = parts.map { part ->
            ExamPartDraft(
                id = part.id,
                label = part.label,
                question = part.question,
                answer = part.answer,
                options = part.options,
                points = part.points?.let { examNumberText(it) } ?: "",
            )
        },
        assertion = assertion ?: "",
        reason = reason ?: "",
        diagram = diagram ?: "",
        gridRows = grid?.rows ?: emptyList(),
        gridColumns = grid?.columns ?: emptyList(),
        gridCorrect = grid?.correct ?: emptyList(),
        checklist = checklist.map {
            ChecklistDraft(it.step, examNumberText(it.points))
        },
        tier2Question = tier2?.question ?: "",
        tier2Options = tier2?.options ?: emptyList(),
        tier2Answer = tier2?.answer ?: "",
        payloadLoaded = true,
        rawJson = rawJson,
    )

/**
 * The domain question for this draft. Callers validate first;
 * unparseable numbers fall back to the domain defaults rather
 * than throwing, matching import's fail-soft numeric handling.
 * Payloads are emitted only when the draft carries them, so
 * switching a question's type never leaks another type's
 * structure into the saved paper — except fields the domain
 * keeps regardless of type (options, stimulus, ...), which are
 * carried as authored exactly as import carries them.
 */
fun ExamQuestionDraft.toExamQuestion(): ExamQuestion {
    val examType = ExamQuestionType.fromWireName(type)
        ?: ExamQuestionType.MULTIPLE_CHOICE
    val cleanOptions = options.map { it.trim() }.filter { it.isNotEmpty() }
    val cleanCorrect = correctOptions.map { it.trim() }
        .filter { it.isNotEmpty() }
    val cleanItems = items.map { it.trim() }.filter { it.isNotEmpty() }
    val cleanBlanks = blanks.map { it.trim() }.filter { it.isNotEmpty() }
    val cleanPairs = pairs
        .map { MatchPair(it.left.trim(), it.right.trim()) }
        .filter { it.left.isNotEmpty() || it.right.isNotEmpty() }
    val cleanParts = parts.map { part ->
        ExamPart(
            id = part.id.ifBlank { newLocalId("part") },
            label = part.label.trim(),
            question = part.question.trim(),
            answer = part.answer.trim(),
            options = part.options.map { it.trim() }
                .filter { it.isNotEmpty() },
            points = part.points.parsedExamNumber()
                ?.takeIf { it > 0 },
        )
    }
    val numeric = numericValue.parsedExamNumber()?.let { value ->
        NumericAnswer(
            value = value,
            tolerance = numericTolerance.parsedExamNumber()
                ?.takeIf { it >= 0 },
            unit = numericUnit.trim().takeIf { it.isNotEmpty() },
        )
    }
    val grid = if (
        gridRows.any { it.isNotBlank() } ||
        gridColumns.any { it.isNotBlank() } ||
        gridCorrect.isNotEmpty()
    ) {
        GridSpec(
            rows = gridRows.map { it.trim() }.filter { it.isNotEmpty() },
            columns = gridColumns.map { it.trim() }
                .filter { it.isNotEmpty() },
            correct = gridCorrect,
        )
    } else {
        null
    }
    val tutor = TutorNotes(
        simple = tutorSimple.trim().takeIf { it.isNotEmpty() },
        whyCorrect = tutorWhyCorrect.trim().takeIf { it.isNotEmpty() },
        mnemonic = tutorMnemonic.trim().takeIf { it.isNotEmpty() },
        example = tutorExample.trim().takeIf { it.isNotEmpty() },
        whyWrong = tutorWhyWrong
            .filter { it.option.isNotBlank() && it.why.isNotBlank() }
            .map { WhyWrong(it.option.trim(), it.why.trim()) },
    ).takeIf {
        it.simple != null || it.whyCorrect != null ||
            it.mnemonic != null || it.example != null ||
            it.whyWrong.isNotEmpty()
    }
    return ExamQuestion(
        id = id,
        type = examType,
        question = question.trim(),
        answer = canonicalExamAnswer(
            type = examType,
            authored = answer.trim(),
            correctOptions = cleanCorrect,
            items = cleanItems,
            pairs = cleanPairs,
            blanks = cleanBlanks,
            parts = cleanParts,
            numeric = numeric,
            grid = grid,
        ),
        difficulty = Difficulty.fromWireName(difficulty)
            ?: Difficulty.MEDIUM,
        options = if (
            examType == ExamQuestionType.TRUE_FALSE &&
            cleanOptions.isEmpty()
        ) {
            listOf("true", "false")
        } else {
            cleanOptions
        },
        correctOptions = cleanCorrect,
        explanation = explanation.trim().takeIf { it.isNotEmpty() },
        incorrectExplanation = incorrectExplanation.trim()
            .takeIf { it.isNotEmpty() },
        concept = concept.trim().takeIf { it.isNotEmpty() },
        hint = hint.trim().takeIf { it.isNotEmpty() },
        tags = tags.map { it.trim() }.filter { it.isNotEmpty() },
        tutor = tutor,
        items = cleanItems,
        pairs = cleanPairs,
        blanks = cleanBlanks,
        wordBank = wordBank.map { it.trim() }.filter { it.isNotEmpty() },
        stimulus = stimulus.trim().takeIf { it.isNotEmpty() },
        stimulusTable = if (
            tableColumns.any { it.isNotBlank() } || tableRows.isNotEmpty()
        ) {
            StimulusTable(
                columns = tableColumns.map { it.trim() },
                rows = tableRows.map { row ->
                    row.cells.map { it.trim() }
                },
            )
        } else {
            null
        },
        stimulusChart = if (
            chartLabels.any { it.isNotBlank() } ||
            chartValues.any { it.isNotBlank() }
        ) {
            StimulusChart(
                chartType = ChartType.fromWireName(chartType)
                    ?: ChartType.BAR,
                labels = chartLabels.map { it.trim() },
                values = chartValues.map {
                    it.parsedExamNumber() ?: 0.0
                },
                unit = chartUnit.trim().takeIf { it.isNotEmpty() },
            )
        } else {
            null
        },
        numeric = numeric,
        rubric = rubric
            .filter { it.criterion.isNotBlank() }
            .map {
                RubricCriterion(
                    criterion = it.criterion.trim(),
                    points = it.points.parsedExamNumber()
                        ?.takeIf { p -> p > 0 } ?: 1.0,
                )
            },
        parts = cleanParts,
        points = points.parsedExamNumber()?.takeIf { it > 0 } ?: 1.0,
        assertion = assertion.trim().takeIf { it.isNotEmpty() },
        reason = reason.trim().takeIf { it.isNotEmpty() },
        diagram = diagram.trim().takeIf { it.isNotEmpty() },
        grid = grid,
        checklist = checklist
            .filter { it.step.isNotBlank() }
            .map {
                ChecklistStep(
                    step = it.step.trim(),
                    points = it.points.parsedExamNumber()
                        ?.takeIf { p -> p > 0 } ?: 1.0,
                )
            },
        tier2 = if (
            tier2Question.isNotBlank() || tier2Options.isNotEmpty() ||
            tier2Answer.isNotBlank()
        ) {
            Tier2(
                question = tier2Question.trim(),
                options = tier2Options.map { it.trim() }
                    .filter { it.isNotEmpty() },
                answer = tier2Answer.trim(),
            )
        } else {
            null
        },
    )
}

/**
 * Flat canonical answer, derived from the structured payload for
 * compound types exactly as strict import derives it (escaped
 * `a | b` compound, `L => R` pairs, JSON array for select/grid,
 * numeric value for computation, lower-cased true/false).
 */
internal fun canonicalExamAnswer(
    type: ExamQuestionType,
    authored: String,
    correctOptions: List<String>,
    items: List<String>,
    pairs: List<MatchPair>,
    blanks: List<String>,
    parts: List<ExamPart>,
    numeric: NumericAnswer?,
    grid: GridSpec?,
): String = when (type) {
    ExamQuestionType.MULTIPLE_SELECT ->
        JsonArray(correctOptions.map { JsonPrimitive(it) }).toString()
    ExamQuestionType.ORDERING, ExamQuestionType.RANKING ->
        encodeExamCompound(items)
    ExamQuestionType.MATCHING, ExamQuestionType.DIAGRAM_LABELLING ->
        pairs.joinToString(" | ") {
            "${escapeExamPart(it.left)} => ${escapeExamPart(it.right)}"
        }
    ExamQuestionType.WORD_BANK, ExamQuestionType.CLOZE_PASSAGE ->
        encodeExamCompound(blanks)
    ExamQuestionType.PASSAGE_SET, ExamQuestionType.CASE_SET,
    ExamQuestionType.SOURCE_ANALYSIS, ExamQuestionType.MULTI_PART,
    -> encodeExamCompound(parts.map { it.answer })
    ExamQuestionType.GRID_SELECTION ->
        JsonArray(
            (grid?.correct ?: emptyList()).map { JsonPrimitive(it) },
        ).toString()
    ExamQuestionType.COMPUTATION ->
        numeric?.let { examNumberText(it.value) } ?: authored
    ExamQuestionType.TRUE_FALSE -> authored.lowercase()
    else -> authored
}

// Compound codec: keep in sync with ExamImport / ExamGrading.
private fun escapeExamPart(part: String): String =
    part.replace("\\", "\\\\").replace("|", "\\|")
        .replace(" => ", " =\\> ")

private fun encodeExamCompound(parts: List<String>): String =
    parts.joinToString(" | ") { escapeExamPart(it) }

fun Exam.toPaperDraft(): ExamPaperDraft = ExamPaperDraft(
    id = id,
    isExisting = true,
    title = title,
    subject = subject,
    description = description ?: "",
    color = color,
    tags = tags,
    instructions = instructions,
    timeLimitMinutes = timeLimitMinutes
        ?.let { examNumberText(it) } ?: "",
    passingScore = examNumberText(passingScore),
    theme = theme ?: "",
    sections = sections.map { section ->
        ExamSectionDraft(
            id = section.id,
            title = section.title,
            instructions = section.instructions ?: "",
            stimulus = section.stimulus ?: "",
            questions = section.questions.map { it.toExamDraft() },
        )
    },
    sourceKind = source?.kind?.wireName ?: "",
    sourceId = source?.id ?: "",
    sourceTitle = source?.title ?: "",
    favorite = favorite,
    archived = archived,
    createdAtMs = createdAt.takeIf { it > 0 },
)

/** The domain paper for this draft; validate before calling. */
fun ExamPaperDraft.toExam(nowMs: Long): Exam = Exam(
    id = id,
    title = title.trim(),
    subject = subject.trim().ifBlank { "General" },
    description = description.trim().takeIf { it.isNotEmpty() },
    color = color.trim().takeIf { it.isNotEmpty() }
        ?: EXAM_COLORS.first(),
    tags = tags.map { it.trim() }.filter { it.isNotEmpty() },
    instructions = instructions.trim(),
    timeLimitMinutes = timeLimitMinutes.parsedExamNumber()
        ?.takeIf { it > 0 },
    passingScore = passingScore.parsedExamNumber()
        ?.coerceIn(0.0, 100.0) ?: 60.0,
    theme = theme.trim().takeIf { it.isNotEmpty() },
    sections = sections.map { section ->
        ExamSection(
            id = section.id.ifBlank { newLocalId("exs") },
            title = section.title.trim(),
            instructions = section.instructions.trim()
                .takeIf { it.isNotEmpty() },
            stimulus = section.stimulus.trim()
                .takeIf { it.isNotEmpty() },
            questions = section.questions.map { it.toExamQuestion() },
        )
    },
    source = ExamSourceKind.fromWireName(sourceKind)?.let { kind ->
        ExamSource(
            kind = kind,
            id = sourceId.trim().takeIf { it.isNotEmpty() },
            title = sourceTitle.trim().takeIf { it.isNotEmpty() },
        )
    },
    favorite = favorite,
    archived = archived,
    createdAt = createdAtMs ?: nowMs,
    updatedAt = nowMs,
)

/** Total marks across the paper, from parseable question points. */
val ExamPaperDraft.totalMarks: Double
    get() = sections.sumOf { section ->
        section.questions.sumOf {
            it.points.parsedExamNumber()?.takeIf { p -> p > 0 } ?: 0.0
        }
    }

/**
 * Seed the structured payload a type needs so its form opens with
 * editable rows instead of nothing. Existing authored values are
 * kept; only empty payloads are seeded. Switching type therefore
 * never destroys work, and validation — not the seed — decides
 * what is still missing.
 */
fun ExamQuestionDraft.seededExamPayload(type: String): ExamQuestionDraft {
    val seeded = copy(type = type, payloadLoaded = true)
    return when (type) {
        "multiple-choice", "multiple-select", "error-spotting",
        "odd-one-out", "confidence-mc", "table-interpretation",
        "chart-reading", "two-tier",
        -> seeded.copy(
            options = seeded.options.ifEmpty { listOf("", "", "", "") },
            tableColumns = if (type == "table-interpretation") {
                seeded.tableColumns.ifEmpty { listOf("", "") }
            } else {
                seeded.tableColumns
            },
            tableRows = if (type == "table-interpretation") {
                seeded.tableRows.ifEmpty {
                    listOf(ExamTableRowDraft(listOf("", "")))
                }
            } else {
                seeded.tableRows
            },
            chartLabels = if (type == "chart-reading") {
                seeded.chartLabels.ifEmpty { listOf("", "") }
            } else {
                seeded.chartLabels
            },
            chartValues = if (type == "chart-reading") {
                seeded.chartValues.ifEmpty { listOf("", "") }
            } else {
                seeded.chartValues
            },
            tier2Options = if (type == "two-tier") {
                seeded.tier2Options.ifEmpty { listOf("", "", "") }
            } else {
                seeded.tier2Options
            },
        )
        "true-false" -> seeded.copy(
            answer = seeded.answer.trim().lowercase()
                .takeIf { it == "true" || it == "false" } ?: "true",
        )
        "ordering" -> seeded.copy(
            items = seeded.items.ifEmpty { listOf("", "") },
        )
        "ranking" -> seeded.copy(
            items = if (seeded.items.size < 3) {
                seeded.items + List(3 - seeded.items.size) { "" }
            } else {
                seeded.items
            },
        )
        "matching", "diagram-labelling" -> seeded.copy(
            pairs = seeded.pairs.ifEmpty {
                listOf(PairDraft(), PairDraft())
            },
        )
        "word-bank" -> seeded.copy(
            blanks = seeded.blanks.ifEmpty { listOf("") },
            wordBank = seeded.wordBank.ifEmpty { listOf("", "", "") },
        )
        "cloze-passage" -> seeded.copy(
            blanks = seeded.blanks.ifEmpty { listOf("") },
        )
        "passage-set", "case-set", "source-analysis", "multi-part" ->
            seeded.copy(
                parts = if (seeded.parts.size < 2) {
                    seeded.parts + List(2 - seeded.parts.size) { index ->
                        ExamPartDraft(
                            label = ('a' + seeded.parts.size + index)
                                .toString(),
                        )
                    }
                } else {
                    seeded.parts
                },
            )
        "grid-selection" -> seeded.copy(
            gridRows = seeded.gridRows.ifEmpty { listOf("", "") },
            gridColumns = seeded.gridColumns.ifEmpty { listOf("", "") },
        )
        "short-response", "essay" -> seeded.copy(
            rubric = seeded.rubric.ifEmpty { listOf(RubricDraft()) },
        )
        "practical-task" -> seeded.copy(
            checklist = seeded.checklist.ifEmpty {
                listOf(ChecklistDraft())
            },
        )
        else -> seeded
    }
}
