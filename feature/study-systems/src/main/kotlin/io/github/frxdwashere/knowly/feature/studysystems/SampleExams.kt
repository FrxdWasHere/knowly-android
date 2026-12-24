package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.encodeCompoundAnswer
import io.github.frxdwashere.knowly.core.domain.encodePairAnswer
import io.github.frxdwashere.knowly.core.domain.gradeExamQuestionFraction
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.EXAM_COLORS
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.ExamAttemptItem
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.ExamSource
import io.github.frxdwashere.knowly.core.model.ExamSourceKind
import io.github.frxdwashere.knowly.core.model.examPaperFingerprint
import kotlin.math.round

/**
 * Seeded demo practice exams (web `1f31f7c` `sample-exams.ts`,
 * backported in Android terms).
 *
 * Web builds one 60-item paper per sample deck (25 decks → 25
 * exams) plus five completed sittings. Android's bundled demo
 * library is three 20-card decks, so the honest equivalent is one
 * practice paper per demo deck drawn from that deck's own usable
 * questions — never invented questions, never a repeated prompt
 * on the same paper — sectioned like web (A selected response,
 * B concepts and sequences, C short response) with web's points
 * per type, plus completed sittings for the first papers so the
 * demo has an exam history. Flashcards are study cards, not exam
 * items, and stay out.
 */
private val PAPER_THEMES =
    listOf("classic", "workbook", "minimalist", "module", "manuscript")

private const val DAY_MS = 86_400_000L

/** Web section + points for each native type on a sample paper. */
private fun sectionAndPoints(type: ExamQuestionType): Pair<Int, Double>? =
    when (type) {
        ExamQuestionType.MULTIPLE_CHOICE -> 0 to 1.0
        ExamQuestionType.MULTIPLE_SELECT -> 0 to 2.0
        ExamQuestionType.TRUE_FALSE -> 1 to 1.0
        ExamQuestionType.MATCHING -> 1 to 2.0
        ExamQuestionType.ORDERING -> 1 to 2.0
        ExamQuestionType.FILL_BLANK -> 1 to 2.0
        ExamQuestionType.WORD_BANK -> 1 to 2.0
        ExamQuestionType.SHORT_ANSWER -> 2 to 3.0
        else -> null
    }

fun buildSampleExams(decks: List<Deck>, nowMs: Long): List<Exam> =
    decks.mapIndexedNotNull { index, deck ->
        val seenPrompts = mutableSetOf<String>()
        val sectionQuestions = List(3) {
            mutableListOf<io.github.frxdwashere.knowly.core.model.ExamQuestion>()
        }
        var number = 0
        for (question in deck.activeQuestions) {
            val examQuestion = question.toExamQuestion()
            val (section, points) =
                sectionAndPoints(examQuestion.type) ?: continue
            val promptKey = examQuestion.question.trim().lowercase()
                .replace(Regex("\\s+"), " ")
            if (!seenPrompts.add(promptKey)) continue
            number++
            sectionQuestions[section] += examQuestion.copy(
                id = "demo-exam-${index + 1}-q$number",
                points = points,
            )
        }
        if (number == 0) return@mapIndexedNotNull null
        val titles = listOf(
            "Section A — Selected response" to
                "Choose the best answer or all correct answers, as directed.",
            "Section B — Concepts and sequences" to
                "Judge statements, match pairs, arrange items, or complete the blanks.",
            "Section C — Short response" to
                "Answer in your own words. Include working where appropriate.",
        )
        val createdAt = nowMs - (index + 1) * DAY_MS
        Exam(
            id = "demo-exam-${deck.id.value}",
            title = "${deck.title} — Practice Exam",
            subject = deck.subject,
            description =
                "A $number-item practice paper covering the topics in ${deck.title}.",
            color = EXAM_COLORS[index % EXAM_COLORS.size],
            tags = listOf("demo", "practice", deck.subject),
            instructions =
                "Answer all $number questions. Read each section's instructions " +
                    "and show working where appropriate.",
            timeLimitMinutes = 90.0,
            passingScore = 60.0,
            theme = PAPER_THEMES[index % PAPER_THEMES.size],
            source = ExamSource(
                kind = ExamSourceKind.DECK,
                id = deck.id.value,
                title = deck.title,
            ),
            favorite = index < 3,
            createdAt = createdAt,
            updatedAt = createdAt,
            sections = titles.mapIndexed { sectionIndex, (title, instructions) ->
                ExamSection(
                    id = "demo-exam-${index + 1}-${'a' + sectionIndex}",
                    title = title,
                    instructions = instructions,
                    questions = sectionQuestions[sectionIndex],
                )
            }.filter { it.questions.isNotEmpty() },
        )
    }

/**
 * A few completed sittings give the demo a useful exam history
 * (web `buildSampleExamAttempts`): deterministic misses, graded
 * with the real grader, bound to the paper fingerprint.
 */
fun buildSampleExamAttempts(
    exams: List<Exam>,
    nowMs: Long,
): List<ExamAttempt> =
    listOf(0, 3, 4, 7, 9).mapIndexedNotNull { sitting, examIndex ->
        val exam = exams.getOrNull(examIndex)
            ?: return@mapIndexedNotNull null
        val items = exam.questions.mapIndexed { index, question ->
            val missed = (index + sitting * 3) % (5 + sitting) == 0
            val given = when {
                question.type == ExamQuestionType.MULTIPLE_SELECT ->
                    if (missed) {
                        val wrong = question.options.firstOrNull {
                            it !in question.correctOptions
                        } ?: ""
                        "[\"" + wrong.replace("\\", "\\\\")
                            .replace("\"", "\\\"") + "\"]"
                    } else {
                        question.answer
                    }
                question.type == ExamQuestionType.MATCHING ->
                    encodePairAnswer(
                        if (missed) emptyList() else question.pairs,
                    )
                question.type == ExamQuestionType.ORDERING ->
                    encodeCompoundAnswer(
                        if (missed) {
                            question.items.reversed()
                        } else {
                            question.items
                        },
                    )
                !missed -> question.answer
                question.type == ExamQuestionType.TRUE_FALSE ->
                    if (question.answer == "true") "false" else "true"
                question.type == ExamQuestionType.MULTIPLE_CHOICE ->
                    question.options.firstOrNull {
                        it != question.answer
                    } ?: ""
                else -> "I am not sure."
            }
            val fraction = gradeExamQuestionFraction(question, given)
            ExamAttemptItem(
                questionId = question.id,
                given = given,
                earned = round(fraction * question.points * 1e6) / 1e6,
                possible = question.points,
                correct = fraction >= 0.999,
            )
        }
        val score = round(items.sumOf { it.earned } * 1e6) / 1e6
        val total = exam.totalPoints
        val percentage = if (total > 0) score / total * 100 else 0.0
        val submittedAt = nowMs - (sitting + 1) * 6 * 3_600_000L
        val durationMs = (54 + sitting * 4) * 60_000L
        ExamAttempt(
            id = "demo-exam-attempt-${sitting + 1}",
            examId = exam.id,
            paperFingerprint = examPaperFingerprint(exam),
            startedAt = submittedAt - durationMs,
            submittedAt = submittedAt,
            durationMs = durationMs,
            items = items,
            score = score,
            total = total,
            percentage = percentage,
            passed = percentage >= exam.passingScore,
        )
    }
