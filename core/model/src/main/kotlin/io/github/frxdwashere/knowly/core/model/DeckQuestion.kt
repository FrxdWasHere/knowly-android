package io.github.frxdwashere.knowly.core.model

/**
 * One question in a deck / lesson / module / assessment pool, across
 * all 29 wire types: the native nine modelled as [Question], the
 * twenty exam-grade types carried by the preserved side-channel as
 * [ExamQuestion] (see [DeckWireRoute]).
 *
 * This is the unified accessor step of question-type unification
 * (docs/QUESTION-TYPE-UNIFICATION.md step 3): consumers that only
 * need the shared shape — id, type metadata, prompt, canonical
 * answer, structured payloads — read it here instead of branching
 * on which half of the pool a question came from, while storage
 * stays exactly as it is (native rows + preserved blob), so
 * backup/import compatibility is untouched. Widening
 * [QuestionType] itself remains the later, deliberate step; when
 * it lands, this wrapper collapses onto the widened model.
 *
 * Exactly one of [native] / [preserved] is non-null, and a
 * [preserved] question is always exam-grade: a native-typed
 * [ExamQuestion] (an exam-paper item) is not a deck-pool question
 * and must not enter through the side-channel door.
 */
data class DeckQuestion(
    val native: Question? = null,
    val preserved: ExamQuestion? = null,
) {
    init {
        require((native == null) != (preserved == null)) {
            "DeckQuestion wraps exactly one of native / preserved"
        }
        require(preserved == null || preserved.type.examGrade) {
            "preserved DeckQuestion must be exam-grade, was " +
                preserved?.type?.wireName
        }
    }

    /** Registry metadata for this question's type, native or not. */
    val typeInfo: QuestionTypeInfo
        get() = native?.let { QuestionTypeRegistry.of(it.type) }
            ?: QuestionTypeRegistry.of(preserved!!.type)

    val wireName: String get() = typeInfo.wireName

    /** Which storage half carries this question today. */
    val route: DeckWireRoute get() = typeInfo.deckWireRoute

    val id: String get() = native?.id?.value ?: preserved!!.id

    val question: String get() = native?.question ?: preserved!!.question

    /**
     * Canonical flat answer: re-derived from the structured fields
     * for native structured types ([Question.canonicalAnswer]),
     * the stored canonical string for preserved items.
     */
    val answer: String get() = native?.canonicalAnswer() ?: preserved!!.answer

    val difficulty: Difficulty
        get() = native?.difficulty ?: preserved!!.difficulty

    val options: List<String> get() = native?.options ?: preserved!!.options

    val correctOptions: List<String>
        get() = native?.correctOptions ?: preserved!!.correctOptions

    val items: List<String> get() = native?.items ?: preserved!!.items

    val pairs: List<MatchPair> get() = native?.pairs ?: preserved!!.pairs

    val blanks: List<String> get() = native?.blanks ?: preserved!!.blanks

    val wordBank: List<String> get() = native?.wordBank ?: preserved!!.wordBank

    // Nullable shared fields branch on which half is present,
    // never `native?.x ?: preserved!!.x`: a native question with
    // a null concept/explanation/hint/tutor would fall through
    // the elvis into the absent preserved half and crash.
    val explanation: String?
        get() = if (native != null) {
            native.explanation
        } else {
            preserved!!.explanation
        }

    val incorrectExplanation: String?
        get() = if (native != null) {
            native.incorrectExplanation
        } else {
            preserved!!.incorrectExplanation
        }

    val concept: String?
        get() = if (native != null) native.concept
        else preserved!!.concept

    val hint: String?
        get() = if (native != null) native.hint else preserved!!.hint

    val tags: List<String> get() = native?.tags ?: preserved!!.tags

    val tutor: TutorNotes?
        get() = if (native != null) native.tutor else preserved!!.tutor

    /**
     * Marks on a paper. The native deck wire carries no points, so
     * native questions are worth the exam default of 1.
     */
    val points: Double get() = preserved?.points ?: 1.0

    val autoGraded: Boolean get() = typeInfo.autoGraded

    /** Self-marked against a rubric/checklist; see [ExamQuestion.isSelfMarked]. */
    val selfMarked: Boolean get() = typeInfo.selfMarked

    // Exam-grade payloads. Native questions carry none of these, so
    // they read as absent rather than forcing a route branch.
    val stimulus: String? get() = preserved?.stimulus
    val stimulusTable: StimulusTable? get() = preserved?.stimulusTable
    val stimulusChart: StimulusChart? get() = preserved?.stimulusChart
    val numeric: NumericAnswer? get() = preserved?.numeric
    val rubric: List<RubricCriterion> get() = preserved?.rubric ?: emptyList()
    val parts: List<ExamPart> get() = preserved?.parts ?: emptyList()
    val assertion: String? get() = preserved?.assertion
    val reason: String? get() = preserved?.reason
    val diagram: String? get() = preserved?.diagram
    val grid: GridSpec? get() = preserved?.grid
    val checklist: List<ChecklistStep> get() = preserved?.checklist ?: emptyList()
    val tier2: Tier2? get() = preserved?.tier2

    /**
     * The 29-type exam shape of this question. A preserved question
     * is returned as-is (identity — no payload can be lost); a
     * native question converts field-for-field with its canonical
     * answer, the same conversion exam sittings have always done.
     */
    fun toExamQuestion(): ExamQuestion = preserved ?: native!!.let { q ->
        ExamQuestion(
            id = q.id.value,
            type = QuestionTypeRegistry.of(q.type).exam,
            question = q.question,
            answer = q.canonicalAnswer(),
            difficulty = q.difficulty,
            options = q.options,
            correctOptions = q.correctOptions,
            explanation = q.explanation,
            incorrectExplanation = q.incorrectExplanation,
            concept = q.concept,
            hint = q.hint,
            tags = q.tags,
            tutor = q.tutor,
            items = q.items,
            pairs = q.pairs,
            blanks = q.blanks,
            wordBank = q.wordBank,
        )
    }

    /**
     * The native nine-type model, or null for a preserved
     * exam-grade question, which that model cannot represent —
     * callers must keep it on the side-channel, never coerce it.
     */
    fun toNativeQuestion(): Question? = native

    companion object {
        fun ofNative(question: Question): DeckQuestion =
            DeckQuestion(native = question)

        /** Null when [question] is native-typed (not side-channel). */
        fun ofPreservedOrNull(question: ExamQuestion): DeckQuestion? =
            if (question.type.examGrade) {
                DeckQuestion(preserved = question)
            } else {
                null
            }
    }
}

/** This native question as a unified deck-pool question. */
fun Question.toDeckQuestion(): DeckQuestion = DeckQuestion.ofNative(this)

/**
 * This exam question as a unified deck-pool question, or null
 * when it is native-typed: such items belong in the native pool
 * as [Question]s, not in the preserved side-channel.
 */
fun ExamQuestion.toDeckQuestionOrNull(): DeckQuestion? =
    DeckQuestion.ofPreservedOrNull(this)

/**
 * Merge a split deck pool back into authored order: [native] in
 * authored order (null placeholders count toward positions, e.g.
 * export-filtered questions), each [preserved] pair carrying its
 * authored position or null for legacy unpositioned entries.
 * Positioned entries land at their authored index (clamped,
 * duplicate positions keep input order); unpositioned append.
 * This is the one merge every pool consumer shares — deck-wire
 * export delegates here instead of re-deriving it — while storage
 * stays split (native rows + preserved blob) until the deliberate
 * storage-unification step.
 */
fun <T> mergeAuthoredPool(
    native: List<T?>,
    preserved: List<Pair<Int?, T>>,
): List<T> {
    val merged = native.toMutableList()
    val positioned = preserved.filter { it.first != null }
        .sortedBy { it.first }
    var lastInsertedAt = -1
    for ((position, item) in positioned) {
        val at = maxOf(
            position!!.coerceIn(0, merged.size),
            minOf(lastInsertedAt + 1, merged.size),
        )
        merged.add(at, item)
        lastInsertedAt = at
    }
    for ((position, item) in preserved) {
        if (position == null) merged += item
    }
    return merged.filterNotNull()
}

/**
 * The unified 29-type deck pool in authored order. Native-typed
 * preserved entries are dropped (they belong in the native pool,
 * never coerced through the side-channel door).
 */
fun deckQuestionPool(
    native: List<Question>,
    preserved: List<Pair<Int?, ExamQuestion>>,
): List<DeckQuestion> = mergeAuthoredPool(
    native.map { it.toDeckQuestion() },
    preserved.mapNotNull { (position, question) ->
        question.toDeckQuestionOrNull()?.let { position to it }
    },
)
