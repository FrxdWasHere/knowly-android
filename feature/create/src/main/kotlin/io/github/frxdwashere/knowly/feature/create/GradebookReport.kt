package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.model.ConceptStat
import kotlin.math.round

/**
 * Gradebook (web `/gradebook`, `src/lib/gradebook.ts`) and Progress
 * Report (web `/report`) derivation — local-only rollups of data the
 * app already stores. No new tracking: deck rows come from recorded
 * session summaries, course rows from stored assessment attempts,
 * weakest concepts from lifetime concept stats.
 *
 * Android session summaries carry one deck per session (web results
 * can span decks and attribute per answer), so per-deck accuracy is
 * question-weighted over that deck's sessions: a 30-question session
 * counts 15x a 2-question one, exactly like web. Like web, skipped
 * answers are excluded from gradebook averages (web filters
 * `answer.skipped`); best/last use the stored session percentage,
 * which on Android already counts skips as blanks (#109).
 */

const val GRADEBOOK_DEFAULT_PASSING_SCORE = 70

/** Minimum attempts before a concept counts as a weak spot (web). */
const val GRADEBOOK_WEAK_CONCEPT_MIN_ATTEMPTS = 3
const val GRADEBOOK_WEAK_CONCEPT_LIMIT = 8
const val GRADEBOOK_DRAG_SUMMARY_LIMIT = 4

/** Attempts counted as "recent" for the trend delta (web). */
const val GRADEBOOK_TREND_RECENT_ATTEMPTS = 3

/** One recorded session, as read from the repository history. */
data class SessionGrade(
    val sessionId: String,
    val deckId: String?,
    val mode: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    /** Every question asked, skips included. */
    val total: Int,
    /** Non-skipped answers. */
    val answered: Int,
    val correct: Int,
    val xpEarned: Int,
    val durationMs: Long,
    /** Stored session score 0-100; null derives correct/total. */
    val percentage: Double? = null,
    /** Stored passing score for this session, when recorded. */
    val passingScore: Int? = null,
) {
    val scorePercent: Double?
        get() = percentage?.takeIf { it.isFinite() }
            ?: if (total > 0) correct * 100.0 / total else null
}

data class DeckGradeInput(
    val deckId: String,
    val title: String,
    val subject: String,
    val questionCount: Int,
)

data class AssessmentGradeInput(
    val assessmentId: String,
    val title: String,
    /** (createdAtMs, score, total, percentage) per stored attempt. */
    val attempts: List<AssessmentAttemptGrade>,
)

data class AssessmentAttemptGrade(
    val createdAtMs: Long,
    val score: Double,
    val total: Double,
    val percentage: Double,
)

data class CourseGradeInput(
    val courseId: String,
    val title: String,
    val subject: String,
    val lessonsCompleted: Int,
    val lessonsTotal: Int,
    val assessments: List<AssessmentGradeInput>,
)

data class DeckGradeRow(
    val deckId: String,
    val title: String,
    val subject: String,
    val questionCount: Int,
    val attempts: Int,
    /** Question-weighted accuracy 0-100, one decimal; null if none. */
    val average: Double?,
    val best: Double?,
    val lastAttemptAtMs: Long?,
    val lastPercentage: Double?,
    /** Recent-3 minus earlier accuracy, points; null if no earlier. */
    val trend: Double?,
    val passingScore: Int,
)

data class CourseGradeRow(
    val courseId: String,
    val title: String,
    val subject: String,
    val lessonsCompleted: Int,
    val lessonsTotal: Int,
    val attempts: Int,
    val average: Double?,
    val best: Double?,
    val lastAttemptAtMs: Long?,
    val lastPercentage: Double?,
)

data class SubjectGradeRow(
    val subject: String,
    val deckCount: Int,
    val courseCount: Int,
    val attempts: Int,
    val answered: Int,
    val correct: Int,
    val average: Double?,
    val best: Double?,
)

data class ConceptWeakness(
    val concept: String,
    val correct: Int,
    val total: Int,
    val accuracy: Double,
)

/** Structured drag-summary line; the UI localises it (EN/FIL). */
sealed interface DragLine {
    data object NoAttempts : DragLine
    data class LowestSubject(
        val subject: String,
        val average: Double,
        val attempts: Int,
    ) : DragLine

    data class BelowPass(
        val deckTitle: String,
        val passingScore: Int,
        val average: Double,
        val best: Double?,
    ) : DragLine

    data class Slipping(val deckTitle: String, val points: Double) : DragLine
    data class WeakestConcept(
        val concept: String,
        val accuracy: Double,
        val correct: Int,
        val total: Int,
    ) : DragLine

    data class Unattempted(val deckTitle: String?, val count: Int) : DragLine
    data class NothingDragging(val average: Double) : DragLine
}

data class GradebookData(
    val attempts: Int,
    val answered: Int,
    val correct: Int,
    val average: Double?,
    val best: Double?,
    val subjects: List<SubjectGradeRow>,
    val decks: List<DeckGradeRow>,
    val courses: List<CourseGradeRow>,
    val weakestConcepts: List<ConceptWeakness>,
    val dragSummary: List<DragLine>,
)

private fun pct(correct: Double, total: Double): Double? =
    if (total > 0) round(correct / total * 1000) / 10 else null

private fun pct(correct: Int, total: Int): Double? =
    pct(correct.toDouble(), total.toDouble())

fun buildGradebook(
    decks: List<DeckGradeInput>,
    courses: List<CourseGradeInput>,
    sessions: List<SessionGrade>,
    conceptStats: Map<String, ConceptStat>,
): GradebookData {
    val deckRows = decks.map { deck ->
        val own = sessions
            .filter { it.deckId == deck.deckId }
            .sortedBy { it.endedAtMs }
        val recent = own.takeLast(GRADEBOOK_TREND_RECENT_ATTEMPTS)
        val earlier = own.dropLast(recent.size)
        val recentAvg = pct(recent.sumOf { it.correct }, recent.sumOf { it.answered })
        val earlierAvg = pct(earlier.sumOf { it.correct }, earlier.sumOf { it.answered })
        val last = own.lastOrNull()
        DeckGradeRow(
            deckId = deck.deckId,
            title = deck.title,
            subject = deck.subject,
            questionCount = deck.questionCount,
            attempts = own.size,
            average = pct(own.sumOf { it.correct }, own.sumOf { it.answered }),
            best = own.mapNotNull { it.scorePercent }.maxOrNull()
                ?.let { round(it * 10) / 10 },
            lastAttemptAtMs = last?.endedAtMs,
            lastPercentage = last?.scorePercent?.let { round(it * 10) / 10 },
            trend = if (recentAvg != null && earlierAvg != null) {
                round((recentAvg - earlierAvg) * 10) / 10
            } else {
                null
            },
            passingScore = last?.passingScore
                ?: GRADEBOOK_DEFAULT_PASSING_SCORE,
        )
    }

    val courseRows = courses.map { course ->
        val attempts = course.assessments.flatMap { it.attempts }
            .sortedBy { it.createdAtMs }
        val last = attempts.lastOrNull()
        CourseGradeRow(
            courseId = course.courseId,
            title = course.title,
            subject = course.subject,
            lessonsCompleted = course.lessonsCompleted,
            lessonsTotal = course.lessonsTotal,
            attempts = attempts.size,
            average = pct(
                attempts.sumOf { it.score },
                attempts.sumOf { it.total },
            ),
            best = attempts.maxOfOrNull { it.percentage }
                ?.let { round(it * 10) / 10 },
            lastAttemptAtMs = last?.createdAtMs,
            lastPercentage = last?.percentage?.let { round(it * 10) / 10 },
        )
    }

    // Subject rollups: deck sessions + course assessment scores,
    // question-weighted, blank subjects excluded (web bumpSubject).
    data class SubjectAcc(
        var deckCount: Int = 0,
        var courseCount: Int = 0,
        var attempts: Int = 0,
        var answered: Int = 0,
        var correct: Int = 0,
        var best: Double? = null,
    )

    val subjectMap = LinkedHashMap<String, SubjectAcc>()
    decks.forEach { deck ->
        if (deck.subject.isNotBlank()) {
            subjectMap.getOrPut(deck.subject) { SubjectAcc() }.deckCount += 1
        }
    }
    courses.forEach { course ->
        if (course.subject.isNotBlank()) {
            subjectMap.getOrPut(course.subject) { SubjectAcc() }.courseCount += 1
        }
    }
    val subjectOfDeck = decks.associate { it.deckId to it.subject }
    sessions.forEach { session ->
        val subject = session.deckId?.let { subjectOfDeck[it] }
            ?.takeIf { it.isNotBlank() } ?: return@forEach
        val acc = subjectMap.getOrPut(subject) { SubjectAcc() }
        acc.attempts += 1
        acc.answered += session.answered
        acc.correct += session.correct
        session.scorePercent?.let { score ->
            acc.best = maxOf(acc.best ?: score, score)
        }
    }
    courses.forEach { course ->
        if (course.subject.isBlank()) return@forEach
        val acc = subjectMap[course.subject] ?: return@forEach
        course.assessments.forEach { assessment ->
            acc.attempts += assessment.attempts.size
            assessment.attempts.forEach { attempt ->
                acc.answered += round(attempt.total).toInt()
                acc.correct += round(attempt.score).toInt()
                acc.best = maxOf(acc.best ?: attempt.percentage, attempt.percentage)
            }
        }
    }
    val subjects = subjectMap.entries.map { (subject, acc) ->
        SubjectGradeRow(
            subject = subject,
            deckCount = acc.deckCount,
            courseCount = acc.courseCount,
            attempts = acc.attempts,
            answered = acc.answered,
            correct = acc.correct,
            average = pct(acc.correct, acc.answered),
            best = acc.best?.let { round(it * 10) / 10 },
        )
    }.sortedBy { it.average ?: 101.0 }

    val weakest = conceptStats.entries
        .filter { it.value.total >= GRADEBOOK_WEAK_CONCEPT_MIN_ATTEMPTS }
        .map { (concept, stat) ->
            ConceptWeakness(
                concept = concept,
                correct = stat.correct,
                total = stat.total,
                accuracy = round(
                    stat.correct.toDouble() / stat.total * 1000,
                ) / 10,
            )
        }
        .sortedWith(
            compareBy<ConceptWeakness> { it.accuracy }
                .thenByDescending { it.total },
        )
        .take(GRADEBOOK_WEAK_CONCEPT_LIMIT)

    // Totals count every recorded deck session, including decks with a
    // blank subject (subject rollups above exclude those); otherwise a
    // blank-subject library would read as "no graded attempts".
    val deckSessions = sessions.filter { it.deckId != null }
    val totalAnswered = deckSessions.sumOf { it.answered }
    val totalCorrect = deckSessions.sumOf { it.correct }
    val totalAttempts = deckSessions.size +
        courseRows.sumOf { it.attempts }
    val average = pct(totalCorrect, totalAnswered)
    val best = subjects.mapNotNull { it.best }.maxOrNull()

    return GradebookData(
        attempts = totalAttempts,
        answered = totalAnswered,
        correct = totalCorrect,
        average = average,
        best = best,
        subjects = subjects,
        decks = deckRows,
        courses = courseRows,
        weakestConcepts = weakest,
        dragSummary = buildDragSummary(
            subjects = subjects,
            decks = deckRows,
            weakest = weakest,
            attempts = totalAttempts,
            average = average,
        ),
    )
}

private fun buildDragSummary(
    subjects: List<SubjectGradeRow>,
    decks: List<DeckGradeRow>,
    weakest: List<ConceptWeakness>,
    attempts: Int,
    average: Double?,
): List<DragLine> {
    if (attempts == 0) return listOf(DragLine.NoAttempts)
    val lines = mutableListOf<DragLine>()
    subjects.firstOrNull { it.attempts > 0 && it.average != null }
        ?.let { lowest ->
            lines += DragLine.LowestSubject(
                subject = lowest.subject,
                average = lowest.average!!,
                attempts = lowest.attempts,
            )
        }
    decks.filter {
        it.attempts > 0 && it.average != null && it.average < it.passingScore
    }.sortedBy { it.average }.take(2).forEach { deck ->
        lines += DragLine.BelowPass(
            deckTitle = deck.title,
            passingScore = deck.passingScore,
            average = deck.average!!,
            best = deck.best,
        )
    }
    decks.filter { it.trend != null && it.trend <= -5 }
        .sortedBy { it.trend }.take(2).forEach { deck ->
            lines += DragLine.Slipping(
                deckTitle = deck.title,
                points = kotlin.math.abs(deck.trend!!),
            )
        }
    weakest.firstOrNull()?.let { concept ->
        lines += DragLine.WeakestConcept(
            concept = concept.concept,
            accuracy = concept.accuracy,
            correct = concept.correct,
            total = concept.total,
        )
    }
    val unattempted = decks.filter { it.attempts == 0 }
    if (lines.size < 2 && unattempted.isNotEmpty()) {
        lines += DragLine.Unattempted(
            deckTitle = unattempted.singleOrNull()?.title,
            count = unattempted.size,
        )
    }
    if (lines.isEmpty() && average != null) {
        lines += DragLine.NothingDragging(average)
    }
    return lines.take(GRADEBOOK_DRAG_SUMMARY_LIMIT)
}

// ---------------------------------------------------------------------
// Progress Report (web `/report`): date-range totals over sessions.
// ---------------------------------------------------------------------

data class ReportDeckRow(
    val deckId: String?,
    val title: String,
    val sessions: Int,
    val answered: Int,
    val correct: Int,
) {
    val accuracyPercent: Int
        get() = if (answered > 0) {
            round(correct * 100.0 / answered).toInt()
        } else {
            0
        }
}

data class ProgressReportData(
    val sessions: Int,
    val answered: Int,
    val correct: Int,
    /** Rounded whole percent, web report semantics. */
    val accuracyPercent: Int,
    val xpEarned: Int,
    val minutes: Long,
    /** Distinct local days with answered > 0 inside the range. */
    val studyDays: Int,
    val rangeDays: Int,
    /** (dayStartMs, answered) ascending, only days with sessions. */
    val daily: List<Pair<Long, Int>>,
    val perDeck: List<ReportDeckRow>,
)

/**
 * [dayStartMs] maps a timestamp to its local day start (injected so
 * this stays pure and testable); [deckTitles] resolves deck ids,
 * unknown ids keep their raw id rather than vanishing.
 */
fun buildProgressReport(
    sessions: List<SessionGrade>,
    fromMs: Long,
    toMs: Long,
    deckTitles: Map<String, String>,
    dayStartMs: (Long) -> Long,
): ProgressReportData {
    val inRange = sessions
        .filter { it.endedAtMs in fromMs..toMs }
        .sortedBy { it.endedAtMs }
    val answered = inRange.sumOf { it.answered }
    val correct = inRange.sumOf { it.correct }
    val daily = inRange
        .groupBy { dayStartMs(it.endedAtMs) }
        .entries.sortedBy { it.key }
        .map { (day, daySessions) -> day to daySessions.sumOf { it.answered } }
    val rangeDays = maxOf(
        1,
        kotlin.math.floor((toMs - fromMs) / 86_400_000.0).toInt() + 1,
    )
    val perDeck = inRange
        .groupBy { it.deckId }
        .entries.map { (deckId, deckSessions) ->
            ReportDeckRow(
                deckId = deckId,
                title = deckId?.let { deckTitles[it] ?: it } ?: "",
                sessions = deckSessions.size,
                answered = deckSessions.sumOf { it.answered },
                correct = deckSessions.sumOf { it.correct },
            )
        }
        .sortedByDescending { it.answered }
    return ProgressReportData(
        sessions = inRange.size,
        answered = answered,
        correct = correct,
        accuracyPercent = if (answered > 0) {
            round(correct * 100.0 / answered).toInt()
        } else {
            0
        },
        xpEarned = inRange.sumOf { it.xpEarned },
        minutes = round(inRange.sumOf { it.durationMs } / 60_000.0).toLong(),
        studyDays = daily.count { it.second > 0 },
        rangeDays = rangeDays,
        daily = daily,
        perDeck = perDeck,
    )
}
