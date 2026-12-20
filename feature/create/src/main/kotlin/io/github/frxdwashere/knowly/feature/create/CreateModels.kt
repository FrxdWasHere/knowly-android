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
 * - deck: [DeckDraft.existingDeckId] is null for a new deck; editing
 *   keeps the id and saves through `confirmImportReplacing`, which
 *   preserves study state by question id.
 * - module / course / cheat sheet: the id is minted when the draft is
 *   created and always emitted, so re-saving replaces the same row
 *   instead of minting a content-hash duplicate on every title edit.
 */

enum class ArtifactKind { DECK, MODULE, COURSE, CHEAT_SHEET }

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
    val isSTEM: Boolean = false,
    val needsEquations: Boolean = false,
    val needsGraphs: Boolean = false,
    val questions: List<QuestionDraft> = listOf(QuestionDraft()),
    /**
     * Opaque authored `learningPath` JSON carried through an edit so
     * saving a deck never silently drops its learning path (the editor
     * does not edit it; a future learning-path editor owns that).
     */
    val learningPathJson: String? = null,
    val lengthPreset: String? = null,
    /** True when the loaded deck carries fields the authored format
     * cannot round-trip (colour / labels / linked modules). The editor
     * discloses this instead of pretending the save is lossless. */
    val hasUncarriedFields: Boolean = false,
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
     * Structured-block payload (`content` object) as JSON text. The
     * editor seeds a valid template for new structured blocks and
     * preserves existing payloads verbatim; strict validation on save
     * is the authority on its shape.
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
