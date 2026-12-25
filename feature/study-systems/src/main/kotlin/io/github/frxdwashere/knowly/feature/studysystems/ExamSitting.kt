package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.ExamResponse
import io.github.frxdwashere.knowly.core.domain.Mulberry32
import io.github.frxdwashere.knowly.core.domain.gradeExam
import io.github.frxdwashere.knowly.core.domain.regradeExamAttempt
import io.github.frxdwashere.knowly.core.domain.seededShuffled
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.ExamSource
import io.github.frxdwashere.knowly.core.model.ExamSourceKind
import io.github.frxdwashere.knowly.core.model.MAX_EXAM_QUESTIONS
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.DeckWireRoute
import io.github.frxdwashere.knowly.core.model.QuestionSurface
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.core.model.RubricCriterion
import io.github.frxdwashere.knowly.core.model.examPaperFingerprint

/**
 * One Proper Exam sitting: the simulated-paper state machine behind
 * [io.github.frxdwashere.knowly.feature.studysystems.ui.ExamPaperScreen].
 * Pure and clock-injected like [SittingState]; the parent owns persistence
 * of the submitted [ExamAttempt] (library storage is a separate slice).
 *
 * Answers are web serialised strings (compound codec / JSON arrays), so a
 * sitting grades identically here and on web. Presentation order is
 * derived from [seed] per question and never written back; a retake uses
 * a fresh seed and reshuffles.
 */
data class ExamSittingState(
    val exam: Exam,
    val seed: Int,
    val startedAt: Long,
    val answers: Map<String, String> = emptyMap(),
    val selfMarks: Map<String, Double> = emptyMap(),
    val flagged: Set<String> = emptySet(),
    val submitted: ExamAttempt? = null,
    /** True when a self-mark was refused because the paper changed. */
    val reviewStale: Boolean = false,
) {
    // Presentation shuffles are pure in (seed, question) but were
    // recomputed on every recomposition — the 1s timer tick
    // reshuffled every visible question each second. Memoise per
    // sitting instance; copy() (answer/flag) starts a fresh cache,
    // which is still one shuffle per edit, not per tick. Not a
    // constructor property: equality/copy semantics unchanged.
    private val presentationCache = HashMap<String, Any>()

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> presented(key: String, compute: () -> T): T =
        presentationCache.getOrPut(key) { compute() } as T

    val isSubmitted: Boolean get() = submitted != null
    val answeredCount: Int get() = exam.questions.count { !answers[it.id].isNullOrBlank() }
    val unansweredCount: Int get() = exam.questions.size - answeredCount

    /** Milliseconds left on the clock; null when untimed. */
    fun remainingMs(nowMs: Long): Long? {
        val limit = exam.timeLimitMinutes ?: return null
        if (isSubmitted) return null
        return (startedAt + (limit * 60_000).toLong() - nowMs).coerceAtLeast(0L)
    }

    fun isExpired(nowMs: Long): Boolean = remainingMs(nowMs) == 0L

    /** Record/change a draft answer. No grading until submit. */
    fun answer(questionId: String, given: String): ExamSittingState =
        if (isSubmitted || answers[questionId] == given) {
            this
        } else {
            copy(answers = answers + (questionId to given))
        }

    fun toggleFlag(questionId: String): ExamSittingState =
        copy(flagged = if (questionId in flagged) flagged - questionId else flagged + questionId)

    private fun responses(): Map<String, ExamResponse> =
        exam.questions.associate { q ->
            q.id to ExamResponse(answers[q.id] ?: "", selfMarks[q.id])
        }

    /** Submit once: grade the whole paper into a fingerprint-bound attempt. */
    fun submit(nowMs: Long, attemptId: String): ExamSittingState {
        if (isSubmitted) return this
        return copy(
            submitted = gradeExam(exam, responses(), attemptId, startedAt, nowMs),
            reviewStale = false,
        )
    }

    /**
     * Rubric self-mark after submit. Re-grades the stored attempt live;
     * refused (reviewStale) when the paper definition changed under the
     * review, so marks are never recomputed against different questions.
     */
    fun selfMark(questionId: String, fraction: Double): ExamSittingState {
        val clamped = fraction.coerceIn(0.0, 1.0)
        // The self-mark slider emits continuously; an unchanged mark
        // must not re-grade the whole paper (see regrade below).
        if (selfMarks[questionId] == clamped) return this
        val attempt = submitted ?: return copy(
            selfMarks = selfMarks + (questionId to clamped),
        )
        val nextMarks = selfMarks + (questionId to clamped)
        val next = copy(selfMarks = nextMarks)
        val regraded = regradeExamAttempt(exam, attempt, next.responses())
            ?: return copy(reviewStale = true)
        return next.copy(submitted = regraded, reviewStale = false)
    }

    /** Fresh sitting of the same paper, reshuffled by [newSeed]. */
    fun retake(nowMs: Long, newSeed: Int): ExamSittingState =
        ExamSittingState(exam = exam, seed = newSeed, startedAt = nowMs)

    /**
     * Whether the open review still matches [current] paper definition
     * (web PR #95: restore/edit under an open review invalidates it).
     */
    fun reviewMatches(current: Exam): Boolean {
        val attempt = submitted ?: return true
        val fingerprint = attempt.paperFingerprint ?: return true
        return current.id == exam.id && examPaperFingerprint(current) == fingerprint
    }

    // ------------------------------------------------------ presentation

    private fun presentationSeed(question: ExamQuestion, salt: String): Int =
        seed * 1_000_003 + question.id.hashCode() * 31 + salt.hashCode()

    /** Options shuffled for this sitting (error-spotting keeps authored order). */
    fun presentedOptions(question: ExamQuestion): List<String> =
        presented("options:${question.id}") {
            when (question.type) {
                ExamQuestionType.TRUE_FALSE -> listOf("true", "false")
                ExamQuestionType.ERROR_SPOTTING,
                ExamQuestionType.ASSERTION_REASON -> question.options
                else -> shuffledNotAuthored(
                    question.options,
                    presentationSeed(question, "options"),
                )
            }
        }

    fun presentedTier2Options(question: ExamQuestion): List<String> =
        presented("tier2:${question.id}") {
            shuffledNotAuthored(
                question.tier2?.options ?: emptyList(),
                presentationSeed(question, "tier2"),
            )
        }

    fun presentedPartOptions(question: ExamQuestion, partIndex: Int): List<String> =
        presented("part:${question.id}:$partIndex") {
            shuffledNotAuthored(
                question.parts.getOrNull(partIndex)?.options ?: emptyList(),
                presentationSeed(question, "part-$partIndex"),
            )
        }

    /** Diagram labels shuffled independently of the prompt sides. */
    fun presentedDiagramLabels(question: ExamQuestion): List<String> =
        presented("labels:${question.id}") {
            shuffledNotAuthored(
                question.pairs.map { it.right },
                presentationSeed(question, "labels"),
            )
        }

    /** Matching rows: lefts shuffled, rights shuffled with no aligned pair. */
    fun presentedMatching(question: ExamQuestion): Pair<List<String>, List<String>> =
        presented("matching:${question.id}") {
            val lefts = shuffledNotAuthored(
                question.pairs.map { it.left },
                presentationSeed(question, "lefts"),
            )
            val correctRight = question.pairs.associate { it.left to it.right }
            val rights = question.pairs.map { it.right }
            if (rights.size < 2) {
                lefts to rights
            } else {
                val random = Mulberry32(presentationSeed(question, "rights"))
                var result: Pair<List<String>, List<String>>? = null
                repeat(16) {
                    if (result == null) {
                        val shuffled = rights.seededShuffled(random)
                        if (shuffled.indices.none {
                                shuffled[it] == correctRight[lefts[it]]
                            }
                        ) {
                            result = lefts to shuffled
                        }
                    }
                }
                result ?: (lefts to lefts.indices.map { i ->
                    correctRight.getValue(lefts[(i + 1) % lefts.size])
                })
            }
        }

    /** Ranking/ordering opens shuffled, never in the correct order. */
    fun presentedItems(question: ExamQuestion): List<String> =
        presented("items:${question.id}") {
            val items = question.items
            if (items.size < 2) {
                items
            } else {
                val random = Mulberry32(presentationSeed(question, "items"))
                var result: List<String>? = null
                repeat(16) {
                    if (result == null) {
                        val shuffled = items.seededShuffled(random)
                        if (shuffled.indices.none { shuffled[it] == items[it] }) {
                            result = shuffled
                        }
                    }
                }
                result ?: (items.drop(1) + items.first())
            }
        }

    fun presentedWordBank(question: ExamQuestion): List<String> =
        presented("wordbank:${question.id}") {
            val pool = question.blanks +
                question.wordBank.filter { it !in question.blanks }
            shuffledNotAuthored(pool, presentationSeed(question, "wordbank"))
        }

    private fun shuffledNotAuthored(values: List<String>, seed: Int): List<String> {
        if (values.size < 2) return values
        val random = Mulberry32(seed)
        repeat(16) {
            val shuffled = values.seededShuffled(random)
            if (shuffled != values) return shuffled
        }
        return values.drop(1) + values.first()
    }
}

/**
 * Deck → Exam builder logic (web `buildExamFromDeck`): pick N questions,
 * filter by type/difficulty, seeded shuffle, fresh question ids so the
 * paper never aliases deck identity. The caller supplies the pool (deck,
 * course or module questions already in [ExamQuestion] shape).
 */
/**
 * The preserved exam-grade slice of a pool, by registry flags
 * (unification step 3, exam-sitting surface): types that sit on
 * EXAM_SITTING and travel the preserved deck-wire route. Same
 * twenty types the old `type.examGrade` filter kept, in pool
 * order; native-route items in the pool stay out, as before.
 */
private fun List<ExamQuestion>.preservedExamGrade(): List<ExamQuestion> =
    filter { question ->
        val info = QuestionTypeRegistry.of(question.type)
        info.supports(QuestionSurface.EXAM_SITTING) &&
            info.deckWireRoute == DeckWireRoute.PRESERVED_EXAM_GRADE
    }

/**
 * Deck question -> exam question (original nine map 1:1 by wire
 * name). Canonical answer is re-derived from structured fields so
 * grading binds to the same answer deck study uses.
 */
fun Question.toExamQuestion(): ExamQuestion = ExamQuestion(
    id = id.value,
    // Registry lookup (unification step 3): every native type has
    // an exam counterpart, so no wire-name fallback is needed.
    type = QuestionTypeRegistry.of(type).exam,
    question = question,
    answer = canonicalAnswer(),
    difficulty = difficulty,
    options = options,
    correctOptions = correctOptions,
    explanation = explanation,
    incorrectExplanation = incorrectExplanation,
    concept = concept,
    hint = hint,
    tags = tags,
    tutor = tutor,
    items = items,
    pairs = pairs,
    blanks = blanks,
    wordBank = wordBank,
)

/**
 * Deck -> Proper Exam entry (web Deck -> Exam): pick [count]
 * questions from the deck's active pool, seeded, as a one-section
 * paper sourced from the deck. Null when the deck has no active
 * questions — never an empty paper.
 */
fun buildExamFromDeck(
    deck: Deck,
    count: Int = 20,
    seed: Int,
    examId: String,
    nowMs: Long = 0L,
    /** Preserved exam-grade questions belonging to this deck. */
    examGradePool: List<ExamQuestion> = emptyList(),
): Exam? {
    val pool = deck.activeQuestions.map { it.toExamQuestion() } +
        examGradePool.preservedExamGrade()
    if (pool.isEmpty()) return null
    return buildExamFromQuestions(
        title = "${deck.title} — Exam",
        subject = deck.subject,
        pool = pool,
        count = count,
        seed = seed,
        timeLimitMinutes = (minOf(count, pool.size) * 2).toDouble(),
        examId = examId,
        sectionId = "$examId-section-a",
        questionIdFactory = { index -> "$examId-q${index + 1}" },
        source = ExamSource(
            kind = ExamSourceKind.DECK,
            id = deck.id.value,
            title = deck.title,
        ),
        nowMs = nowMs,
    )
}

/**
 * Course -> Proper Exam entry (web Course -> Exam): one section per
 * course module, pooling that module's lesson checkpoint questions
 * and quiz questions, plus a final section for the course final
 * exam pool when present. [examGradePool] carries preserved
 * exam-grade questions for the course's lessons/assessments; they
 * join the section of the module that owns their container when
 * [examGradeSection] maps them, else the last section. Seeded
 * shuffle inside each section, total capped at [count], fresh
 * question ids, source-stamped. Null when the course has no
 * questions at all — never an empty paper.
 */
fun buildExamFromCourse(
    course: Course,
    count: Int = 30,
    seed: Int,
    examId: String,
    nowMs: Long = 0L,
    examGradePool: List<ExamQuestion> = emptyList(),
): Exam? {
    val seen = mutableSetOf<String>()
    fun fresh(pool: List<ExamQuestion>): List<ExamQuestion> =
        pool.filter { seen.add(it.id) }
    val sectionPools = mutableListOf<Pair<String, List<ExamQuestion>>>()
    for (module in course.modules) {
        val pool = fresh(
            module.lessons.flatMap { lesson ->
                lesson.questions.map { it.toExamQuestion() }
            } + (module.quiz?.questions.orEmpty()
                .map { it.toExamQuestion() }),
        )
        if (pool.isNotEmpty()) sectionPools += module.title to pool
    }
    val finalPool = fresh(
        course.finalExam?.questions.orEmpty()
            .map { it.toExamQuestion() },
    )
    if (finalPool.isNotEmpty()) {
        sectionPools += (course.finalExam?.title ?: "Final exam") to
            finalPool
    }
    val preserved = fresh(
        examGradePool.preservedExamGrade(),
    )
    if (preserved.isNotEmpty()) {
        if (sectionPools.isEmpty()) {
            sectionPools += "Section A" to preserved
        } else {
            val (title, pool) = sectionPools.last()
            sectionPools[sectionPools.lastIndex] =
                title to (pool + preserved)
        }
    }
    return buildSectionedExam(
        title = "${course.title} — Exam",
        subject = course.subject,
        sectionPools = sectionPools,
        count = count,
        seed = seed,
        examId = examId,
        source = ExamSource(
            kind = ExamSourceKind.COURSE,
            id = course.id.value,
            title = course.title,
        ),
        nowMs = nowMs,
    )
}

/**
 * Module -> Proper Exam entry (web Module -> Exam): the module's
 * checkpoint questions plus its preserved exam-grade questions as
 * a one-section paper, source-stamped. Null when empty.
 */
fun buildExamFromModule(
    module: StudyModule,
    count: Int = 20,
    seed: Int,
    examId: String,
    nowMs: Long = 0L,
    examGradePool: List<ExamQuestion> = emptyList(),
): Exam? {
    val seen = mutableSetOf<String>()
    val pool = (module.questions.map { it.toExamQuestion() } +
        examGradePool.preservedExamGrade())
        .filter { seen.add(it.id) }
    return buildSectionedExam(
        title = "${module.title} — Exam",
        subject = module.subject,
        sectionPools = listOf("Section A" to pool),
        count = count,
        seed = seed,
        examId = examId,
        source = ExamSource(
            kind = ExamSourceKind.MODULE,
            id = module.id.value,
            title = module.title,
        ),
        nowMs = nowMs,
    )
}

/**
 * Shared sectioned builder: seeded shuffle per section, sections
 * filled in order until [count] questions are picked (later
 * sections drop out once the cap is hit, never an empty section),
 * fresh ids across the whole paper, 2 minutes per question.
 */
private fun buildSectionedExam(
    title: String,
    subject: String,
    sectionPools: List<Pair<String, List<ExamQuestion>>>,
    count: Int,
    seed: Int,
    examId: String,
    source: ExamSource,
    nowMs: Long,
): Exam? {
    val cap = minOf(MAX_EXAM_QUESTIONS, maxOf(1, count))
    var remaining = cap
    var questionIndex = 0
    val sections = mutableListOf<ExamSection>()
    for ((index, pair) in sectionPools.withIndex()) {
        if (remaining <= 0) break
        val (sectionTitle, pool) = pair
        if (pool.isEmpty()) continue
        val picked = pool.seededShuffled(seed + index * 7919)
            .take(remaining)
            .map { q ->
                questionIndex++
                q.copy(id = "$examId-q$questionIndex")
            }
        remaining -= picked.size
        sections += ExamSection(
            id = "$examId-section-${index + 1}",
            title = sectionTitle.take(200),
            questions = picked,
        )
    }
    if (sections.isEmpty()) return null
    val total = sections.sumOf { it.questions.size }
    return Exam(
        id = examId,
        title = title.take(500),
        subject = subject.take(200),
        instructions =
            "Answer every question. Write clearly. The total marks for each question are shown beside it.",
        timeLimitMinutes = (total * 2).toDouble(),
        sections = sections,
        source = source,
        createdAt = nowMs,
        updatedAt = nowMs,
    )
}

fun buildExamFromQuestions(
    title: String,
    subject: String,
    pool: List<ExamQuestion>,
    count: Int,
    seed: Int,
    types: Set<ExamQuestionType>? = null,
    difficulties: Set<Difficulty>? = null,
    timeLimitMinutes: Double? = null,
    examId: String,
    sectionId: String,
    questionIdFactory: (Int) -> String,
    source: ExamSource? = null,
    nowMs: Long = 0L,
): Exam {
    val filtered = pool.filter { q ->
        (types.isNullOrEmpty() || q.type in types) &&
            (difficulties.isNullOrEmpty() || q.difficulty in difficulties)
    }
    val picked = filtered.seededShuffled(seed)
        .take(minOf(MAX_EXAM_QUESTIONS, maxOf(1, count)))
        .mapIndexed { index, q -> q.copy(id = questionIdFactory(index)) }
    return Exam(
        id = examId,
        title = title.take(500),
        subject = subject.take(200),
        instructions =
            "Answer every question. Write clearly. The total marks for each question are shown beside it.",
        timeLimitMinutes = timeLimitMinutes,
        sections = listOf(ExamSection(sectionId, "Section A", questions = picked)),
        source = source,
        createdAt = nowMs,
        updatedAt = nowMs,
    )
}

/** Demo/sample paper so the sitting UI can be eyeballed offline (web parity). */
fun buildSampleExam(nowMs: Long = 0L): Exam = Exam(
    id = "exam-sample-proper",
    title = "Sample Proper Exam — Science & Maths",
    subject = "Science",
    description = "A short simulated paper showing sections, points and mixed question types.",
    tags = listOf("sample", "proper-exam"),
    instructions =
        "Answer every question. The marks for each question are shown beside it. You have 20 minutes.",
    timeLimitMinutes = 20.0,
    passingScore = 60.0,
    theme = "classic",
    source = ExamSource(ExamSourceKind.MANUAL, title = "Sample"),
    createdAt = nowMs,
    updatedAt = nowMs,
    sections = listOf(
        ExamSection(
            id = "exam-sample-s1",
            title = "Section A — Multiple choice",
            instructions = "Choose the best answer for each question.",
            questions = listOf(
                ExamQuestion(
                    id = "exam-sample-q1",
                    type = ExamQuestionType.MULTIPLE_CHOICE,
                    question = "Which organelle produces most of a cell's ATP?",
                    options = listOf("Nucleus", "Ribosome", "Mitochondrion", "Golgi apparatus"),
                    answer = "Mitochondrion",
                    explanation = "Mitochondria carry out aerobic respiration.",
                    difficulty = Difficulty.EASY,
                    concept = "Cells",
                    points = 1.0,
                ),
                ExamQuestion(
                    id = "exam-sample-q2",
                    type = ExamQuestionType.TRUE_FALSE,
                    question = "Water boils at a lower temperature at higher altitude.",
                    answer = "true",
                    options = listOf("true", "false"),
                    explanation = "Lower air pressure lowers the boiling point.",
                    difficulty = Difficulty.MEDIUM,
                    concept = "States of matter",
                    points = 1.0,
                ),
            ),
        ),
        ExamSection(
            id = "exam-sample-s2",
            title = "Section B — Structured",
            instructions = "Show your working. Partial credit is given.",
            questions = listOf(
                ExamQuestion(
                    id = "exam-sample-q3",
                    type = ExamQuestionType.COMPUTATION,
                    question = "A train travels 180 km in 2.5 hours. Calculate its average speed in km/h.",
                    answer = "72",
                    numeric = NumericAnswer(value = 72.0, tolerance = 0.5, unit = "km/h"),
                    explanation = "180 ÷ 2.5 = 72 km/h.",
                    difficulty = Difficulty.MEDIUM,
                    concept = "Speed",
                    points = 2.0,
                ),
                ExamQuestion(
                    id = "exam-sample-q4",
                    type = ExamQuestionType.MATCHING,
                    question = "Match each quantity to its SI unit.",
                    answer = "Force => newton | Energy => joule | Power => watt",
                    pairs = listOf(
                        MatchPair("Force", "newton"),
                        MatchPair("Energy", "joule"),
                        MatchPair("Power", "watt"),
                    ),
                    difficulty = Difficulty.EASY,
                    concept = "Units",
                    points = 3.0,
                ),
                ExamQuestion(
                    id = "exam-sample-q5",
                    type = ExamQuestionType.RANKING,
                    question = "Rank these by size, smallest first.",
                    answer = "Atom | Molecule | Cell | Organ",
                    items = listOf("Atom", "Molecule", "Cell", "Organ"),
                    explanation = "Atoms form molecules, molecules form cells, cells form organs.",
                    difficulty = Difficulty.EASY,
                    concept = "Scale",
                    points = 2.0,
                ),
                ExamQuestion(
                    id = "exam-sample-q6",
                    type = ExamQuestionType.ESSAY,
                    question = "Explain why mitochondria are often called the powerhouse of the cell. (Self-marked against the rubric.)",
                    answer = "Model answer: mitochondria release energy from glucose by aerobic respiration, producing ATP.",
                    rubric = listOf(
                        RubricCriterion("Names aerobic respiration", 2.0),
                        RubricCriterion("Links respiration to ATP production", 2.0),
                        RubricCriterion("Clear, structured explanation", 1.0),
                    ),
                    difficulty = Difficulty.MEDIUM,
                    concept = "Cells",
                    points = 5.0,
                ),
            ),
        ),
    ),
)
