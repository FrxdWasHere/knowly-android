package io.github.frxdwashere.knowly.feature.create

import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * Create / Forge slice models (Wave 2).
 *
 * Drafts are the editable, autosavable form of the four authored
 * artifact kinds. They deliberately use wire strings (question type,
 * difficulty, block type, tone) instead of core:model enums so a draft
 * round-trips through JSON without custom serializers and so an
 * unknown/future value loaded from existing content is visible in the
 * editor instead of crashing it.
 *
 * Identity policy (matches the data layer's import identity):
 * - deck: [DeckDraft.existingDeckId] is null for a new deck (saved
 *   through preview/confirm import); editing keeps the id and saves
 *   through the repository `updateDeck` API, which preserves colour,
 *   labels, linked modules, favourite, learning path and all study
 *   state losslessly.
 * - module / course / cheat sheet: the id is minted when the draft is
 *   created and always emitted, so re-saving replaces the same row
 *   instead of minting a content-hash duplicate on every title edit.
 *
 * Structured blocks edit through the typed [BlockContentDraft] form
 * model (one bespoke native form per block type). The validated JSON
 * templates remain only as the seed for a new structured block and as
 * the import fallback for unknown/future block types; no editor
 * surface asks the author to write JSON.
 */

enum class ArtifactKind { DECK, MODULE, COURSE, CHEAT_SHEET, EXAM }

fun newLocalId(prefix: String): String = "$prefix-${UUID.randomUUID()}"

@Serializable
data class WhyWrongDraft(
    val option: String = "",
    val why: String = "",
)

@Serializable
data class QuestionDraft(
    /** Stable question id; minted for new questions so checkpoint
     * blocks and study-state preservation have something to key on. */
    val id: String = newLocalId("q"),
    /** QuestionType wire name. */
    val type: String = "multiple-choice",
    val question: String = "",
    /** Canonical answer text for answer-graded types; derived for
     * multiple-select / ordering / matching / word-bank on save. */
    val answer: String = "",
    /** Difficulty wire name: easy | medium | hard. */
    val difficulty: String = "medium",
    val options: List<String> = listOf("", "", "", ""),
    val correctOptions: List<String> = emptyList(),
    val items: List<String> = listOf("", ""),
    val pairs: List<PairDraft> = listOf(PairDraft(), PairDraft()),
    val blanks: List<String> = listOf(""),
    val wordBank: List<String> = listOf("", "", ""),
    val explanation: String = "",
    val incorrectExplanation: String = "",
    val concept: String = "",
    val hint: String = "",
    val tags: List<String> = emptyList(),
    val tutorSimple: String = "",
    val tutorWhyCorrect: String = "",
    val tutorMnemonic: String = "",
    val tutorExample: String = "",
    val tutorWhyWrong: List<WhyWrongDraft> = emptyList(),
)

/**
 * One preserved exam-grade question in the editor (deck, module/lesson checkpoint, or assessment). Common
 * fields edit natively; the structured payload (parts, grid,
 * rubric, stimulus table/chart, ...) rides verbatim in [rawJson]
 * and only the edited common fields overlay it on save, so an
 * edit can never silently drop type-specific structure.
 */
@Serializable
data class ExamQuestionDraft(
    val id: String = newLocalId("eq"),
    /** ExamQuestionType wire name (one of the 20 exam-grade). */
    val type: String = "odd-one-out",
    val question: String = "",
    val answer: String = "",
    val difficulty: String = "medium",
    val options: List<String> = emptyList(),
    val correctOptions: List<String> = emptyList(),
    val explanation: String = "",
    val concept: String = "",
    val hint: String = "",
    val stimulus: String = "",
    /** Verbatim stored question JSON; blank for a new question. */
    val rawJson: String = "",
)

@Serializable
data class PairDraft(
    val left: String = "",
    val right: String = "",
)

@Serializable
data class DeckDraft(
    /** Null = new deck; non-null = edit this deck in place. */
    val existingDeckId: String? = null,
    val title: String = "",
    val subject: String = "General",
    val description: String = "",
    val tags: List<String> = emptyList(),
    /** Tri-state as stored; null = never set (switch shows off, a
     * no-op edit-save keeps it null instead of rewriting it false). */
    val isSTEM: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val questions: List<QuestionDraft> = listOf(QuestionDraft()),
    /** Preserved exam-grade questions of an existing deck. */
    val examQuestions: List<ExamQuestionDraft> = emptyList(),
    /** True once the stored pool was loaded (or edited in the UI).
     * A recovered pre-pool draft has this false, so its save must
     * not clear the stored pool it never saw. */
    val examQuestionsLoaded: Boolean = false,
    // Stored fields the editor does not edit. They are carried for
    // disclosure only: `updateDeck` preserves the stored values
    // regardless of what the draft says, so an edit-save is lossless
    // even from a recovered draft that predates these fields.
    val color: String = "",
    val labelIds: List<String> = emptyList(),
    val linkedModuleIds: List<String> = emptyList(),
    val favorite: Boolean = false,
) {
    /** True when the loaded deck carries preserved stored fields. */
    val hasPreservedFields: Boolean
        get() = color.isNotBlank() || labelIds.isNotEmpty() ||
            linkedModuleIds.isNotEmpty() || favorite
}

@Serializable
data class TimelineEventDraft(
    val date: String = "",
    val label: String = "",
    val detail: String = "",
)

@Serializable
data class WorkedStepDraft(
    val title: String = "",
    val body: String = "",
)

@Serializable
data class TableRowDraft(
    val label: String = "",
    /** One cell per table column, kept aligned by the form. */
    val cells: List<String> = emptyList(),
)

@Serializable
data class FlowStepDraft(
    val label: String = "",
    /** start | step | decision | end; blank = absent. */
    val kind: String = "",
    val detail: String = "",
    /** Decision steps: what each branch means. */
    val branch: String = "",
)

@Serializable
data class ChartPointDraft(
    val label: String = "",
    /** Edited as text so decimals can be typed; validated numeric. */
    val value: String = "",
)

/** Inline choice question inside chart / reading-passage blocks. */
@Serializable
data class ChoiceQuestionDraft(
    val question: String = "",
    val options: List<String> = listOf("", ""),
    /** Must exactly match one of [options]. */
    val answer: String = "",
    val explanation: String = "",
    /** Reading-passage only, edited as text; blank = absent. */
    val lineStart: String = "",
    val lineEnd: String = "",
)

@Serializable
data class VocabEntryDraft(
    val word: String = "",
    val pronunciation: String = "",
    val definition: String = "",
    val example: String = "",
)

@Serializable
data class FormulaVariableDraft(
    val symbol: String = "",
    val meaning: String = "",
)

@Serializable
data class MindMapBranchDraft(
    val label: String = "",
    val children: List<String> = emptyList(),
)

@Serializable
data class ScenarioChoiceDraft(
    val label: String = "",
    val outcome: String = "",
    /** best | okay | poor; blank = absent. */
    val verdict: String = "",
)

/**
 * Typed form model for the 10 structured block types. Flat like
 * [QuestionDraft]: each bespoke form edits only its own fields,
 * mapping/validation read only the fields belonging to the block's
 * type, so switching a block's type never leaks cross-type fields
 * into the authored JSON. Numbers that are typed in a form
 * (chart values, line numbers) stay text here and are validated
 * before save.
 */
@Serializable
data class BlockContentDraft(
    // timeline
    val timelineEvents: List<TimelineEventDraft> = emptyList(),
    // worked-problem
    val problem: String = "",
    val hint: String = "",
    val workedSteps: List<WorkedStepDraft> = emptyList(),
    val workedAnswer: String = "",
    // comparison-table
    val tableColumns: List<String> = emptyList(),
    val tableRows: List<TableRowDraft> = emptyList(),
    // flowchart
    val flowSteps: List<FlowStepDraft> = emptyList(),
    // chart
    /** bar | line | pie */
    val chartType: String = "bar",
    val chartPoints: List<ChartPointDraft> = emptyList(),
    val chartUnit: String = "",
    val chartQuestions: List<ChoiceQuestionDraft> = emptyList(),
    // reading-passage
    val passage: String = "",
    /** Edited as text; blank = absent. */
    val lineOffset: String = "",
    val passageQuestions: List<ChoiceQuestionDraft> = emptyList(),
    // vocabulary
    val vocabEntries: List<VocabEntryDraft> = emptyList(),
    // formula
    val latex: String = "",
    val formulaVariables: List<FormulaVariableDraft> = emptyList(),
    val formulaExample: String = "",
    // mind-map
    val mindMapCenter: String = "",
    val mindMapBranches: List<MindMapBranchDraft> = emptyList(),
    // scenario
    val scenarioSituation: String = "",
    val scenarioChoices: List<ScenarioChoiceDraft> = emptyList(),
)

@Serializable
data class BlockDraft(
    val id: String = newLocalId("block"),
    /** BlockType wire name (17 types). */
    val type: String = "markdown",
    val title: String = "",
    val markdown: String = "",
    /** Exact substrings of [markdown]; edited one per line. */
    val highlightedText: List<String> = emptyList(),
    /** Callout tone wire name; blank = absent. */
    val tone: String = "",
    val url: String = "",
    val alt: String = "",
    val caption: String = "",
    /** Checkpoint blocks: id of a question in the owning pool. */
    val questionId: String = "",
    /** Activity blocks: linked deck id. */
    val deckId: String = "",
    /**
     * Typed structured payload edited by the bespoke native form for
     * the block's type. Null for the 7 core types and for
     * unknown/future types.
     */
    val content: BlockContentDraft? = null,
    /**
     * Legacy/import fallback payload (`content` object) as JSON text:
     * recovered drafts from before the native forms carry only this
     * (it is parsed into [content] on use), and unknown/future block
     * types preserve their payload verbatim here because no form
     * knows their shape yet. Never edited as JSON in the UI.
     */
    val contentJson: String = "",
)

@Serializable
data class ModuleDraft(
    val id: String = newLocalId("module"),
    /** True when this draft edits an already-saved module. */
    val isExisting: Boolean = false,
    val title: String = "",
    val subject: String = "General",
    val description: String = "",
    /** 1 = Foundation, 2 = Core, 3 = Advanced. */
    val difficulty: Int = 2,
    val emoji: String = "",
    val color: String = "",
    val tags: List<String> = emptyList(),
    val isSTEM: Boolean = false,
    val needsEquations: Boolean = false,
    val needsGraphs: Boolean = false,
    val objectives: List<String> = emptyList(),
    /** Edited as text; blank = absent. */
    val estimatedMinutes: String = "",
    val blocks: List<BlockDraft> = listOf(BlockDraft()),
    /** Checkpoint question pool referenced by checkpoint blocks. */
    val questions: List<QuestionDraft> = emptyList(),
    /** Exam-grade checkpoint pool (container `module`); checkpoint
     * blocks may reference these ids too. */
    val examQuestions: List<ExamQuestionDraft> = emptyList(),
    /** See [DeckDraft.examQuestionsLoaded]. */
    val examQuestionsLoaded: Boolean = false,
    val linkedDeckIds: List<String> = emptyList(),
    // Carried-through stored fields (not edited here, never dropped).
    val labelIds: List<String> = emptyList(),
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val notes: String? = null,
    val notebookId: String? = null,
    val createdAtMs: Long? = null,
)

@Serializable
data class AssessmentDraft(
    val id: String = newLocalId("assessment"),
    val title: String = "Assessment",
    /** Edited as text, 0-100. */
    val passingScore: String = "80",
    /** Edited as text; blank = no time limit. */
    val timeLimitMinutes: String = "",
    val questions: List<QuestionDraft> = emptyList(),
    /** Preserved exam-grade questions (container `assessment`),
     * loaded for edit/delete; see gateway save. */
    val examQuestions: List<ExamQuestionDraft> = emptyList(),
    /** See [DeckDraft.examQuestionsLoaded]. */
    val examQuestionsLoaded: Boolean = false,
)

@Serializable
data class LessonDraft(
    val id: String = newLocalId("lesson"),
    val title: String = "",
    val summary: String = "",
    val objectives: List<String> = emptyList(),
    val estimatedMinutes: String = "",
    val blocks: List<BlockDraft> = listOf(BlockDraft()),
    val questions: List<QuestionDraft> = emptyList(),
    /** Exam-grade checkpoint pool (container `lesson`); checkpoint
     * blocks may reference these ids too. */
    val examQuestions: List<ExamQuestionDraft> = emptyList(),
    /** See [DeckDraft.examQuestionsLoaded]. */
    val examQuestionsLoaded: Boolean = false,
    val linkedDeckIds: List<String> = emptyList(),
)

@Serializable
data class CourseModuleDraft(
    val id: String = newLocalId("course-module"),
    val title: String = "",
    val summary: String = "",
    val objectives: List<String> = emptyList(),
    val lessons: List<LessonDraft> = listOf(LessonDraft()),
    val quiz: AssessmentDraft? = null,
    val linkedDeckIds: List<String> = emptyList(),
)

@Serializable
data class SourceDraft(
    val id: String = newLocalId("source"),
    val title: String = "Reference",
    val content: String = "",
)

@Serializable
data class CourseDraft(
    val id: String = newLocalId("course"),
    val isExisting: Boolean = false,
    val title: String = "",
    val subject: String = "General",
    val description: String = "",
    val level: String = "",
    val emoji: String = "",
    val color: String = "",
    val tags: List<String> = emptyList(),
    val isSTEM: Boolean = false,
    val needsEquations: Boolean = false,
    val needsGraphs: Boolean = false,
    val objectives: List<String> = emptyList(),
    val estimatedMinutes: String = "",
    val sources: List<SourceDraft> = emptyList(),
    val modules: List<CourseModuleDraft> = listOf(CourseModuleDraft()),
    val finalExam: AssessmentDraft? = null,
    val linkedDeckIds: List<String> = emptyList(),
    val labelIds: List<String> = emptyList(),
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val createdAtMs: Long? = null,
)

@Serializable
data class CheatPointDraft(
    val id: String = newLocalId("point"),
    val text: String = "",
)

@Serializable
data class CheatSectionDraft(
    val id: String = newLocalId("section"),
    val title: String = "",
    val points: List<CheatPointDraft> = listOf(CheatPointDraft()),
)

@Serializable
data class CheatSheetDraft(
    val id: String = newLocalId("cheat-sheet"),
    val isExisting: Boolean = false,
    val title: String = "",
    val subject: String = "General",
    val color: String = "",
    val sections: List<CheatSectionDraft> = listOf(CheatSectionDraft()),
    val createdAtMs: Long? = null,
)

// ------------------------------------------------------------ Forge

/** What the user asks their own LLM to generate (BYO-LLM; Knowly
 * itself never calls a model and never sends this anywhere). */
data class ForgeRequest(
    val kind: ArtifactKind = ArtifactKind.DECK,
    val topic: String = "",
    val subject: String = "",
    val gradeLevel: String = "",
    /** Content language: "en" or "fil". */
    val contentLanguage: String = "en",
    /** Deck: question count. Module: block target. Course: lesson
     * target. Cheat sheet: section target. */
    val targetCount: Int = 20,
    /** easy | medium | hard | mixed */
    val difficulty: String = "mixed",
    /** QuestionType wire names to use; empty = model chooses a mix. */
    val questionTypes: List<String> = emptyList(),
    /** Pasted lesson/source material the artifact must be built from. */
    val sourceMaterial: String = "",
    /** Existing library content picked as source material (#98).
     * Extracted text, embedded fenced alongside [sourceMaterial]. */
    val sources: List<ForgeSourceMaterial> = emptyList(),
    /** Free-form extra instructions from the user. */
    val instructions: String = "",
    val includeLearningPath: Boolean = false,
    /** Module difficulty 1-3 (module kind only). */
    val moduleDifficulty: Int = 2,
)

// ------------------------------------------------------ productivity

/** Journal mood wire names, matching web `JournalMood`. */
enum class JournalMood(val wireName: String) {
    GREAT("great"), GOOD("good"), OKAY("okay"), ROUGH("rough");

    companion object {
        fun fromWireName(name: String): JournalMood =
            entries.firstOrNull { it.wireName == name } ?: OKAY
    }
}

@Serializable
data class JournalEntryDraft(
    val id: String = newLocalId("journal"),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val title: String = "",
    val body: String = "",
    /** JournalMood wire name. */
    val mood: String = JournalMood.OKAY.wireName,
    val tags: List<String> = emptyList(),
)

/**
 * Local productivity state that has no repository home yet: the daily
 * goal (web `settings.dailyGoal`) and journal entries (web
 * `AppState.journal`). Persisted by [ProductivityStore]; integration
 * should move both into the data layer so backup/restore carries them
 * (see module README). Nothing here is faked: stats and achievements
 * are computed from real repository progress.
 */
@Serializable
data class ProductivityState(
    val dailyGoal: Int = DEFAULT_DAILY_GOAL,
    val journal: List<JournalEntryDraft> = emptyList(),
) {
    companion object {
        /** Matches web defaults.ts `dailyGoal: 20`. */
        const val DEFAULT_DAILY_GOAL: Int = 20
    }
}
