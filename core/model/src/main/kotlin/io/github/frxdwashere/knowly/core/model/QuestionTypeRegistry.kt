package io.github.frxdwashere.knowly.core.model

/**
 * How one question type travels the deck wire today: the native nine
 * model as deck [Question]s; the twenty exam-grade types ride the
 * preserved side-channel as [ExamQuestion]s until the deck model
 * itself is widened. One classification for every deck-wire reader
 * (strict import, backup repair, structured mapping, print filter)
 * so the split can never drift between surfaces.
 */
enum class DeckWireRoute { NATIVE, PRESERVED_EXAM_GRADE }

/**
 * A surface a question type can appear on. Capability flags are
 * the migration step before widening [QuestionType]: surfaces
 * ask the registry instead of re-deriving "native nine vs
 * exam-grade twenty" from the enum split, so widening later
 * converts `when`s surface by surface behind these flags.
 * Every flag below is a shipped behaviour, not an aspiration:
 * all 29 types study/SRS (heterogeneous Daily Review and deck
 * practice), sit (exam/drill sittings), print (interleaved,
 * flashcard type filter spans all 29), preview in Forge
 * (counts + labels span the preserved pool), and are authored
 * on exam papers; the splits are the pool editors (native
 * types in the native question editor, exam-grade types in the
 * exam-grade payload editor) and the Forge deck prompt (the
 * deck generator contract asks for the native nine; the exam
 * prompt asks across all 29).
 */
enum class QuestionSurface {
    DECK_STUDY,
    EXAM_SITTING,
    PRINT,
    EXAM_PAPER_EDITOR,
    NATIVE_POOL_EDITOR,
    EXAM_GRADE_POOL_EDITOR,
    FORGE_PREVIEW,
    FORGE_DECK_PROMPT,
    FORGE_EXAM_PROMPT,
}

/**
 * Unified metadata over all 29 Knowly question types, without widening
 * [QuestionType].
 *
 * Why not widen the enum? [QuestionType] is referenced from ~85 files
 * (381 `QuestionType.` mentions) with dozens of exhaustive `when`s in
 * study, library, reader, print, and create. Adding the twenty
 * exam-grade types there would force every one of those sites to answer
 * "how does a deck study session render an essay?" in the same commit —
 * a giant, risky refactor. The preserved side-channel (exam-grade items
 * carried as preserved entries / [ExamQuestion]) already works and is
 * counted, searched, and printed.
 *
 * This registry is the safe first step toward unification: one lookup
 * that maps any wire name to its native type (if any), its exam type,
 * grading behaviour, and EN/FIL labels, so new code never has to guess
 * which enum owns a type. Existing call sites are untouched; migrate
 * them opportunistically. See docs/QUESTION-TYPE-UNIFICATION.md.
 */
data class QuestionTypeInfo(
    val wireName: String,
    /** The deck-native type, or null for the twenty exam-grade types. */
    val native: QuestionType?,
    val exam: ExamQuestionType,
    val labelEn: String,
    val labelFil: String,
) {
    val examGrade: Boolean get() = exam.examGrade

    /** Deck-wire route for this type; see [DeckWireRoute]. */
    val deckWireRoute: DeckWireRoute
        get() = if (native != null) {
            DeckWireRoute.NATIVE
        } else {
            DeckWireRoute.PRESERVED_EXAM_GRADE
        }
    /** Surfaces this type ships on; see [QuestionSurface]. */
    val capabilities: Set<QuestionSurface>
        get() = if (native != null) {
            NATIVE_CAPABILITIES
        } else {
            EXAM_GRADE_CAPABILITIES
        }

    fun supports(surface: QuestionSurface): Boolean =
        surface in capabilities

    val autoGraded: Boolean get() = exam.autoGraded

    /** Self-marked against a rubric/checklist; mirrors [ExamQuestion.isSelfMarked]. */
    val selfMarked: Boolean get() = !autoGraded

    /** Display label in the caller's language; EN is [ExamQuestionType.label]. */
    fun label(filipino: Boolean): String = if (filipino) labelFil else labelEn

    companion object {
        private val SHARED_CAPABILITIES: Set<QuestionSurface> = setOf(
            QuestionSurface.DECK_STUDY,
            QuestionSurface.EXAM_SITTING,
            QuestionSurface.PRINT,
            QuestionSurface.EXAM_PAPER_EDITOR,
            QuestionSurface.FORGE_PREVIEW,
            QuestionSurface.FORGE_EXAM_PROMPT,
        )
        private val NATIVE_CAPABILITIES: Set<QuestionSurface> =
            SHARED_CAPABILITIES + setOf(
                QuestionSurface.NATIVE_POOL_EDITOR,
                QuestionSurface.FORGE_DECK_PROMPT,
            )
        private val EXAM_GRADE_CAPABILITIES: Set<QuestionSurface> =
            SHARED_CAPABILITIES +
                QuestionSurface.EXAM_GRADE_POOL_EDITOR
    }
}

object QuestionTypeRegistry {
    private val filLabels: Map<String, String> = mapOf(
        "flashcard" to "Flashcard",
        "multiple-choice" to "Multiple choice",
        "multiple-select" to "Multiple select",
        "true-false" to "Totoo o mali",
        "fill-blank" to "Punan ang patlang",
        "short-answer" to "Maikling sagot",
        "ordering" to "Pagkakasunod-sunod",
        "matching" to "Pagtutugma",
        "word-bank" to "Word bank",
        "passage-set" to "Set ng talata",
        "cloze-passage" to "Cloze na talata",
        "table-interpretation" to "Pagbasa ng talahanayan",
        "chart-reading" to "Pagbasa ng chart / graph",
        "multi-part" to "Maraming bahagi",
        "computation" to "Pagkukuwenta",
        "error-spotting" to "Paghahanap ng mali",
        "sentence-correction" to "Pagwawasto ng pangungusap",
        "assertion-reason" to "Assertion–Reason",
        "case-set" to "Set ng kaso / sitwasyon",
        "source-analysis" to "Pagsusuri ng sanggunian",
        "diagram-labelling" to "Paglalagay ng label sa diagram",
        "odd-one-out" to "Hindi kabilang",
        "ranking" to "Pagraranggo ayon sa pamantayan",
        "two-tier" to "Two-tier diagnostic",
        "confidence-mc" to "MC na may kumpiyansa",
        "grid-selection" to "Pagpili sa grid / matrix",
        "short-response" to "Maikling binuong sagot",
        "essay" to "Sanaysay / mahabang sagot",
        "practical-task" to "Praktikal / performance task",
    )

    /** All 29 types, in [ExamQuestionType] declaration order. */
    val all: List<QuestionTypeInfo> = ExamQuestionType.entries.map { exam ->
        QuestionTypeInfo(
            wireName = exam.wireName,
            native = if (exam.examGrade) null else QuestionType.fromWireName(exam.wireName),
            exam = exam,
            labelEn = exam.label,
            labelFil = filLabels.getValue(exam.wireName),
        )
    }

    private val byWire: Map<String, QuestionTypeInfo> = all.associateBy { it.wireName }

    fun fromWireName(wireName: String): QuestionTypeInfo? = byWire[wireName]

    /**
     * Deck-wire route for a raw wire name, or null when the wire name
     * is not one of the 29 known types (callers reject/repair it —
     * never guess a route for an unknown type).
     */
    fun routeForWireName(wireName: String): DeckWireRoute? =
        byWire[wireName]?.deckWireRoute

    /**
     * The native nine-type model for a wire name, or null for
     * exam-grade and unknown wires. This is the widening guard:
     * when [QuestionType] widens to 29 entries, exam-grade wires
     * must still route to the preserved channel, never silently
     * enter the native pool — so native-pool readers ask here,
     * not [QuestionType.fromWireName].
     */
    fun nativeFromWireName(wireName: String): QuestionType? =
        byWire[wireName]?.native

    fun of(native: QuestionType): QuestionTypeInfo = byWire.getValue(native.wireName)

    fun of(exam: ExamQuestionType): QuestionTypeInfo = byWire.getValue(exam.wireName)

    val nativeTypes: List<QuestionTypeInfo> get() = all.filter { it.native != null }
    val examGradeTypes: List<QuestionTypeInfo> get() = all.filter { it.examGrade }

    /** Types shipping on [surface], in registry order. */
    fun typesFor(surface: QuestionSurface): List<QuestionTypeInfo> =
        all.filter { it.supports(surface) }
}
