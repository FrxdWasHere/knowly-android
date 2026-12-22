package io.github.frxdwashere.knowly.core.model

/**
 * Structured content model (Read layer): courses, standalone modules,
 * lessons, checkpoints, assessments and cheat sheets, mirroring the web
 * stored shapes (`types.ts` Course/Module/CourseProgress/ModuleProgress,
 * `cheat-sheets.ts` CheatSheet). These are the *stored* shapes — ids,
 * favorite, labelIds, archived and timestamps are first-class, unlike the
 * authored import DTOs in `:core:contracts`, which are narrower.
 *
 * Unknown/future wire fields are not modelled here; the data layer keeps
 * them in per-row payload JSON and overlays them on backup export, so a
 * model round-trip through Room never silently drops them.
 */

@JvmInline value class CourseId(val value: String)
@JvmInline value class CourseModuleId(val value: String)
@JvmInline value class LessonId(val value: String)
@JvmInline value class ModuleId(val value: String)
@JvmInline value class BlockId(val value: String)
@JvmInline value class AssessmentId(val value: String)
@JvmInline value class CheatSheetId(val value: String)
@JvmInline value class CheatSectionId(val value: String)
@JvmInline value class CheatPointId(val value: String)

/** The 17 course/module block types, wire names as in web `CourseBlockType`. */
enum class BlockType(val wireName: String) {
    MARKDOWN("markdown"),
    CALLOUT("callout"),
    EXAMPLE("example"),
    IMAGE("image"),
    CHECKPOINT("checkpoint"),
    DIVIDER("divider"),
    ACTIVITY("activity"),
    TIMELINE("timeline"),
    WORKED_PROBLEM("worked-problem"),
    COMPARISON_TABLE("comparison-table"),
    FLOWCHART("flowchart"),
    CHART("chart"),
    READING_PASSAGE("reading-passage"),
    VOCABULARY("vocabulary"),
    FORMULA("formula"),
    MIND_MAP("mind-map"),
    SCENARIO("scenario"),
    ;

    /** True for the 10 types whose payload lives in [ContentBlock.data]. */
    val isStructured: Boolean
        get() = this !in setOf(MARKDOWN, CALLOUT, EXAMPLE, IMAGE, CHECKPOINT, DIVIDER, ACTIVITY)

    companion object {
        fun fromWireName(name: String): BlockType? =
            entries.firstOrNull { it.wireName == name }
    }
}

enum class CalloutTone(val wireName: String) {
    INFO("info"),
    TIP("tip"),
    WARNING("warning"),
    DEFINITION("definition"),
    ;

    companion object {
        fun fromWireName(name: String): CalloutTone? =
            entries.firstOrNull { it.wireName == name }
    }
}

/** Inline choice question inside chart / reading-passage blocks. */
data class BlockChoiceQuestion(
    val question: String,
    val options: List<String> = emptyList(),
    /** Must exactly match one of [options] in valid content. */
    val answer: String = "",
    val explanation: String? = null,
    /** Reading-passage only: 1-based line range the question refers to. */
    val lineStart: Int? = null,
    val lineEnd: Int? = null,
)

/**
 * Typed payload for the 10 structured block types (web `ContentBlockData`).
 * [Unknown] is the raw-payload fallback for a structured type this build
 * does not understand yet (future web block kinds arriving via backup):
 * [Unknown.rawJson] is the verbatim `content` object text, re-emitted
 * unchanged on export so the block survives until a renderer knows it.
 */
sealed interface ContentBlockData {
    data class Timeline(val events: List<Event> = emptyList()) : ContentBlockData {
        data class Event(val date: String, val label: String, val detail: String? = null)
    }

    data class WorkedProblem(
        val problem: String,
        val hint: String? = null,
        val steps: List<Step> = emptyList(),
        val answer: String? = null,
    ) : ContentBlockData {
        data class Step(val title: String? = null, val body: String)
    }

    data class ComparisonTable(
        /** Column headings, not counting the row-label column. */
        val columns: List<String> = emptyList(),
        val rows: List<Row> = emptyList(),
    ) : ContentBlockData {
        data class Row(val label: String, val cells: List<String> = emptyList())
    }

    data class Flowchart(val steps: List<Step> = emptyList()) : ContentBlockData {
        data class Step(
            val label: String,
            /** start | step | decision | end, as authored. */
            val kind: String? = null,
            val detail: String? = null,
            /** Decision steps: what each branch means. */
            val branch: String? = null,
        )
    }

    data class Chart(
        /** bar | line | pie, as authored. */
        val chartType: String,
        val labels: List<String> = emptyList(),
        val values: List<Double> = emptyList(),
        val unit: String? = null,
        val questions: List<BlockChoiceQuestion> = emptyList(),
    ) : ContentBlockData

    data class ReadingPassage(
        val passage: String,
        /** Print continuation chunks: passage lines before this chunk. */
        val lineOffset: Int? = null,
        val questions: List<BlockChoiceQuestion> = emptyList(),
    ) : ContentBlockData

    data class Vocabulary(val entries: List<Entry> = emptyList()) : ContentBlockData {
        data class Entry(
            val word: String,
            val pronunciation: String? = null,
            val definition: String,
            val example: String? = null,
        )
    }

    data class Formula(
        /** LaTeX source, without $ delimiters. */
        val latex: String,
        val variables: List<Variable> = emptyList(),
        val example: String? = null,
    ) : ContentBlockData {
        data class Variable(val symbol: String, val meaning: String)
    }

    data class MindMap(
        val center: String,
        val branches: List<Branch> = emptyList(),
    ) : ContentBlockData {
        data class Branch(val label: String, val children: List<String> = emptyList())
    }

    data class Scenario(
        val situation: String,
        val choices: List<Choice> = emptyList(),
    ) : ContentBlockData {
        data class Choice(
            val label: String,
            val outcome: String,
            /** best | okay | poor, as authored. */
            val verdict: String? = null,
        )
    }

    data class Unknown(val rawJson: String) : ContentBlockData
}

/**
 * One content block in a lesson or standalone module (web `CourseBlock`).
 *
 * [type] is null only for a future/unknown wire type preserved from a
 * backup; [typeName] always carries the verbatim wire name so export
 * re-emits it. Renderers switch on [type] and fall back to a labelled
 * placeholder for null. [highlightedText] entries are exact, case-sensitive
 * substrings of [markdown] in valid content (asserted at import).
 * Checkpoint blocks reference a question in the owning lesson/module pool
 * via [questionId]; activity blocks reference a deck via [deckId].
 */
data class ContentBlock(
    val id: BlockId,
    val type: BlockType?,
    val typeName: String = type?.wireName ?: "",
    val markdown: String? = null,
    val highlightedText: List<String> = emptyList(),
    val tone: CalloutTone? = null,
    val title: String? = null,
    val url: String? = null,
    val alt: String? = null,
    val caption: String? = null,
    val questionId: QuestionId? = null,
    val deckId: DeckId? = null,
    val data: ContentBlockData? = null,
)

/** A quiz / final exam attached to a course module or course. */
data class Assessment(
    val id: AssessmentId,
    val title: String = "Assessment",
    val questions: List<Question> = emptyList(),
    /** Percent needed to pass, 0–100. */
    val passingScore: Double = 80.0,
    val timeLimitMinutes: Double? = null,
)

data class Lesson(
    val id: LessonId,
    val title: String,
    val summary: String? = null,
    val objectives: List<String> = emptyList(),
    val estimatedMinutes: Double? = null,
    val blocks: List<ContentBlock> = emptyList(),
    /** Course-owned checkpoint questions referenced by checkpoint blocks. */
    val questions: List<Question> = emptyList(),
    val linkedDeckIds: List<DeckId> = emptyList(),
) {
    fun question(id: QuestionId): Question? = questions.firstOrNull { it.id == id }
}

data class CourseModule(
    val id: CourseModuleId,
    val title: String,
    val summary: String? = null,
    val objectives: List<String> = emptyList(),
    val lessons: List<Lesson> = emptyList(),
    val quiz: Assessment? = null,
    val linkedDeckIds: List<DeckId> = emptyList(),
)

data class CourseSource(
    val id: String,
    val title: String = "Reference",
    val content: String = "",
)

data class Course(
    val id: CourseId,
    val title: String,
    val subject: String = "General",
    val description: String? = null,
    val level: String? = null,
    /** Colour token as stored on the wire; UI resolves it. */
    val color: String = "",
    val emoji: String? = null,
    val tags: List<String> = emptyList(),
    val isSTEM: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val labelIds: List<String> = emptyList(),
    val favorite: Boolean = false,
    val objectives: List<String> = emptyList(),
    val estimatedMinutes: Double? = null,
    val sources: List<CourseSource> = emptyList(),
    val modules: List<CourseModule> = emptyList(),
    val finalExam: Assessment? = null,
    val linkedDeckIds: List<DeckId> = emptyList(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val archived: Boolean = false,
) {
    val lessons: List<Lesson> get() = modules.flatMap { it.lessons }
    fun lesson(id: LessonId): Lesson? = lessons.firstOrNull { it.id == id }
    val assessments: List<Assessment>
        get() = modules.mapNotNull { it.quiz } + listOfNotNull(finalExam)
}

/**
 * A standalone study module (web `Module`). [description] is an authored
 * import field web's stored type does not carry; it is kept locally and
 * exported so authored content is not silently dropped.
 */
data class StudyModule(
    val id: ModuleId,
    val title: String,
    val subject: String = "General",
    val description: String? = null,
    val color: String = "",
    val emoji: String = "",
    val tags: List<String> = emptyList(),
    val isSTEM: Boolean = false,
    val needsEquations: Boolean = false,
    val needsGraphs: Boolean = false,
    val objectives: List<String> = emptyList(),
    val blocks: List<ContentBlock> = emptyList(),
    /** Checkpoint questions referenced by checkpoint blocks. */
    val questions: List<Question> = emptyList(),
    val linkedDeckIds: List<DeckId> = emptyList(),
    val estimatedMinutes: Double = 15.0,
    /** 1 = Foundation, 2 = Core, 3 = Advanced. */
    val difficulty: Int = 2,
    val notes: String? = null,
    /** Home textbook notebook id, if this module lives inside one. */
    val notebookId: String? = null,
    val labelIds: List<String> = emptyList(),
    val favorite: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val archived: Boolean = false,
) {
    fun question(id: QuestionId): Question? = questions.firstOrNull { it.id == id }
}

data class CheatPoint(
    val id: CheatPointId,
    val text: String,
)

data class CheatSection(
    val id: CheatSectionId,
    val title: String,
    val points: List<CheatPoint> = emptyList(),
)

data class CheatSheet(
    val id: CheatSheetId,
    val title: String,
    val subject: String = "",
    val color: String = "",
    val sections: List<CheatSection> = emptyList(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

// ------------------------------------------------------------ progress

enum class ReadingStatus(val wireName: String) {
    NOT_STARTED("not-started"),
    IN_PROGRESS("in-progress"),
    COMPLETED("completed"),
    ;

    companion object {
        fun fromWireName(name: String): ReadingStatus? =
            entries.firstOrNull { it.wireName == name }
    }
}

/** Attempts/correct tally for one checkpoint or assessment question. */
data class QuestionStat(
    val attempts: Int = 0,
    val correct: Int = 0,
    /** Course progress calls this `lastSeen`, module progress `lastAnsweredAt`. */
    val lastAnsweredAtMs: Long = 0L,
)

data class LessonProgress(
    val status: ReadingStatus = ReadingStatus.NOT_STARTED,
    val openedAtMs: Long? = null,
    val completedAtMs: Long? = null,
    /** Max scroll depth reached, 0–1. */
    val readFraction: Double? = null,
    /** Spaced-repetition schedule for this lesson's checkpoints. */
    val srs: Map<QuestionId, SrsCard> = emptyMap(),
    val notes: String? = null,
    /** Bookmarked block ids. */
    val bookmarks: List<String> = emptyList(),
)

data class AssessmentResult(
    val id: String,
    val assessmentId: AssessmentId,
    val createdAtMs: Long = 0L,
    val score: Double = 0.0,
    val total: Double = 0.0,
    val percentage: Double = 0.0,
    val passed: Boolean = false,
    val durationMs: Long = 0L,
)

data class CourseProgress(
    val courseId: CourseId,
    val startedAtMs: Long = 0L,
    val lastStudiedAtMs: Long? = null,
    val lessons: Map<LessonId, LessonProgress> = emptyMap(),
    val questionStats: Map<QuestionId, QuestionStat> = emptyMap(),
    /** Append-only results per assessment, oldest first. */
    val assessments: Map<AssessmentId, List<AssessmentResult>> = emptyMap(),
)

data class ModuleProgress(
    val moduleId: ModuleId,
    val status: ReadingStatus = ReadingStatus.NOT_STARTED,
    val openedAtMs: Long = 0L,
    val completedAtMs: Long? = null,
    val readFraction: Double? = null,
    val questionStats: Map<QuestionId, QuestionStat> = emptyMap(),
    /**
     * Checkpoint SRS by question id (all 29 types). Web
     * `ModuleProgress` has no SRS field yet, so this round-trips as
     * the additive `srs` object in backup `moduleProgress`, exactly
     * like a course lesson's `srs`; older clients ignore it.
     */
    val srs: Map<QuestionId, SrsCard> = emptyMap(),
    val notes: String? = null,
    val bookmarks: List<String> = emptyList(),
)
