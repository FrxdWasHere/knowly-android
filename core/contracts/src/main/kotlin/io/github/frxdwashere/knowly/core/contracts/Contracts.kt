package io.github.frxdwashere.knowly.core.contracts

import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.QuestionType
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Wire-contract DTOs for Knowly Android 0.1 (Wave 2 slice 2).
 *
 * Two regimes, never conflated (Phase 0 ruling 7):
 *  - strict structured import ([StrictImportParser]): unknown/cross-type
 *    fields, JSON nulls anywhere, dangling checkpoints and non-verbatim
 *    highlights are errors with stable codes + JSON paths;
 *  - tolerant backup restore ([BackupParser]): damaged entries are
 *    repaired/dropped with counts and warnings, unknown fields are
 *    preserved opaquely as raw [JsonElement]s, manifest counts are
 *    recomputed and never trusted.
 *
 * Both parsers are total: damaged input yields a [ValidationReport],
 * never an uncaught exception.
 */

/** Stable machine-readable codes carried by [ValidationError.code]. */
object ContractCodes {
    const val INVALID_JSON = "INVALID_JSON"
    const val SIZE_CAP = "SIZE_CAP"
    const val DEPTH_CAP = "DEPTH_CAP"
    const val NULL_VALUE = "NULL_VALUE"
    const val UNKNOWN_FIELD = "UNKNOWN_FIELD"
    const val CROSS_TYPE_FIELD = "CROSS_TYPE_FIELD"
    const val REQUIRED_FIELD = "REQUIRED_FIELD"
    const val TYPE_MISMATCH = "TYPE_MISMATCH"
    const val ENUM_VALUE = "ENUM_VALUE"
    const val MIN_ITEMS = "MIN_ITEMS"
    const val MAX_ITEMS = "MAX_ITEMS"
    const val DUPLICATE_NORMALIZED = "DUPLICATE_NORMALIZED"
    const val DUPLICATE_QUESTION_TEXT = "DUPLICATE_QUESTION_TEXT"
    const val QUESTION_ID_DUPLICATE = "QUESTION_ID_DUPLICATE"
    const val BLOCK_ID_DUPLICATE = "BLOCK_ID_DUPLICATE"
    const val DUPLICATE_ID = "DUPLICATE_ID"
    const val ANSWER_NOT_IN_OPTIONS = "ANSWER_NOT_IN_OPTIONS"
    const val ANSWER_CONFLICT = "ANSWER_CONFLICT"
    const val PLACEHOLDER_COUNT_MISMATCH = "PLACEHOLDER_COUNT_MISMATCH"
    const val WORDBANK_BLANK_NOT_IN_POOL = "WORDBANK_BLANK_NOT_IN_POOL"
    const val WHYCORRECT_FORBIDDEN = "WHYCORRECT_FORBIDDEN"
    const val HIGHLIGHT_NOT_LIST = "HIGHLIGHT_NOT_LIST"
    const val HIGHLIGHT_NOT_SUBSTRING = "HIGHLIGHT_NOT_SUBSTRING"
    const val HIGHLIGHT_HAS_MARKUP = "HIGHLIGHT_HAS_MARKUP"
    const val HIGHLIGHT_DUPLICATE = "HIGHLIGHT_DUPLICATE"
    const val HIGHLIGHT_NO_BODY = "HIGHLIGHT_NO_BODY"
    const val CHECKPOINT_UNRESOLVED = "CHECKPOINT_UNRESOLVED"
    const val CHECKPOINT_AMBIGUOUS = "CHECKPOINT_AMBIGUOUS"
    const val UNKNOWN_IMPORT_KIND = "UNKNOWN_IMPORT_KIND"
    const val UNSAFE_URL = "UNSAFE_URL"
    const val DUPLICATE_KEY = "DUPLICATE_KEY"
    const val NODE_CAP = "NODE_CAP"
    const val ERRORS_TRUNCATED = "ERRORS_TRUNCATED"
    const val WARNINGS_TRUNCATED = "WARNINGS_TRUNCATED"
    const val WHYCORRECT_MISSING = "WHYCORRECT_MISSING"
    const val WHYWRONG_INCOMPLETE = "WHYWRONG_INCOMPLETE"
    const val WHYWRONG_STALE = "WHYWRONG_STALE"
    const val WHYWRONG_DUPLICATE = "WHYWRONG_DUPLICATE"
    const val WHYWRONG_CORRECT_OPTION = "WHYWRONG_CORRECT_OPTION"
    const val WORDBANK_FEW_DISTRACTORS = "WORDBANK_FEW_DISTRACTORS"
    const val LEARNING_PATH_UNRESOLVED = "LEARNING_PATH_UNRESOLVED"

    // Strict-import warnings (listed repairs / authoring guidance).
    const val WRAPPER_UNWRAPPED = "WRAPPER_UNWRAPPED"
    const val DIFFICULTY_DEFAULTED = "DIFFICULTY_DEFAULTED"
    const val EMPTY_MODULE = "EMPTY_MODULE"
    const val HIGHLIGHT_EMPTY = "HIGHLIGHT_EMPTY"
    const val HIGHLIGHT_MANY = "HIGHLIGHT_MANY"
    const val FORMULA_DELIMITERS = "FORMULA_DELIMITERS"
    const val COMPARISON_ROW_PADDED = "COMPARISON_ROW_PADDED"
    const val FLOWCHART_BRANCH_MISSING = "FLOWCHART_BRANCH_MISSING"
    const val VOCABULARY_DUPLICATE_WORD = "VOCABULARY_DUPLICATE_WORD"
    const val SCENARIO_NO_BEST = "SCENARIO_NO_BEST"

    // Backup regime.
    const val NOT_A_BACKUP = "NOT_A_BACKUP"
    const val MISSING_VERSION = "MISSING_VERSION"
    const val FUTURE_VERSION = "FUTURE_VERSION"
    const val MISSING_STATE = "MISSING_STATE"
    const val ENVELOPE_DAMAGED = "ENVELOPE_DAMAGED"
    const val LEGACY_V1 = "LEGACY_V1"
    const val MANIFEST_MISSING = "MANIFEST_MISSING"
    const val MANIFEST_MISMATCH = "MANIFEST_MISMATCH"
    const val POTATO_STRIPPED = "POTATO_STRIPPED"
    const val UNSAFE_MEDIA = "UNSAFE_MEDIA"
    const val ENTRY_DROPPED = "ENTRY_DROPPED"
    const val ENTRY_REPAIRED = "ENTRY_REPAIRED"
    const val UNKNOWN_PRESERVED = "UNKNOWN_PRESERVED"

    // Lenient import repairs (existing-content compatibility).
    const val WHYCORRECT_REPAIRED = "WHYCORRECT_REPAIRED"
}

// ---------------------------------------------------------------- DTOs

data class WhyWrongDto(val option: String, val why: String)

data class TutorDto(
    val simple: String? = null,
    val whyCorrect: String? = null,
    val mnemonic: String? = null,
    val example: String? = null,
    val whyWrong: List<WhyWrongDto> = emptyList(),
)

data class MatchPairDto(val left: String, val right: String)

/**
 * One question. [answer] is always the canonical stored string
 * (multiple-select = JSON array string, ordering/word-bank = "a | b",
 * matching = "L => R | …", true-false = "true"/"false"); structured
 * fields are authoritative and [answer] is derived from them.
 * [authoredPosition] is the question's index in its full authored
 * pool (native + exam-grade interleaved) when the import path saw
 * the interleaving; null when the pool arrived already split.
 * Together with the position mirror on each preserved exam-grade
 * raw object (see [BackupParser.PRESERVED_POSITION_QUESTION_KEY])
 * it reconstructs the authored pool order exactly.
 */
data class QuestionDto(
    val id: String? = null,
    val type: QuestionType,
    val question: String,
    val answer: String,
    val difficulty: String = "medium",
    val options: List<String> = emptyList(),
    val correctOptions: List<String> = emptyList(),
    val explanation: String? = null,
    val incorrectExplanation: String? = null,
    val concept: String? = null,
    val hint: String? = null,
    val tags: List<String> = emptyList(),
    val items: List<String> = emptyList(),
    val pairs: List<MatchPairDto> = emptyList(),
    val blanks: List<String> = emptyList(),
    val wordBank: List<String> = emptyList(),
    val tutor: TutorDto? = null,
    /** Authored index in the full pool, when known. */
    val authoredPosition: Int? = null,
) {
    /**
     * Generated shape minus [authoredPosition]: module/course
     * content ids hash `dto.toString()`, and a native-only pool's
     * identity must not change just because positions are now
     * carried. (A mixed pool's identity does change — the
     * preserved raw objects carry their positions, and
     * interleaving is authored content.) Update when fields change.
     */
    override fun toString(): String =
        "QuestionDto(id=$id, type=$type, question=$question, " +
            "answer=$answer, difficulty=$difficulty, options=$options, " +
            "correctOptions=$correctOptions, explanation=$explanation, " +
            "incorrectExplanation=$incorrectExplanation, " +
            "concept=$concept, hint=$hint, tags=$tags, items=$items, " +
            "pairs=$pairs, blanks=$blanks, wordBank=$wordBank, " +
            "tutor=$tutor)"
}

data class DeckDto(
    val title: String,
    val subject: String = "General",
    val description: String? = null,
    val tags: List<String> = emptyList(),
    val isSTEM: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val questions: List<QuestionDto> = emptyList(),
    /**
     * Exam-grade questions from the same pool, verbatim (side
     * channel), each carrying its authored pool index under
     * [BackupParser.PRESERVED_POSITION_QUESTION_KEY] so the
     * mapping layer can interleave the pool back on export.
     */
    val preservedExamQuestions: List<JsonObject> = emptyList(),
    /**
     * Learning path, validated strictly (shape, enums, ranges and question
     * references) by [StrictImportParser]; kept as the authored/stored JSON
     * object for lossless payload storage.
     */
    val learningPathRaw: JsonElement? = null,
    val lengthPreset: String? = null,
)

/** One content block; structured payload stays a raw [JsonObject]. */
data class BlockDto(
    val id: String? = null,
    val type: String,
    val markdown: String? = null,
    val highlightedText: List<String> = emptyList(),
    val tone: String? = null,
    val title: String? = null,
    val url: String? = null,
    val alt: String? = null,
    val caption: String? = null,
    val questionId: String? = null,
    val deckId: String? = null,
    val content: JsonObject? = null,
)

data class ModuleDto(
    /** Stored-shape id; absent in authored files, minted at import. */
    val id: String? = null,
    val title: String,
    val subject: String = "General",
    val description: String? = null,
    val difficulty: Int = 2,
    val emoji: String? = null,
    val color: String? = null,
    val tags: List<String> = emptyList(),
    val isSTEM: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val objectives: List<String> = emptyList(),
    val estimatedMinutes: Double? = null,
    val blocks: List<BlockDto> = emptyList(),
    val questions: List<QuestionDto> = emptyList(),
    /**
     * Exam-grade checkpoint questions, verbatim (side channel),
     * each carrying its authored pool index under
     * [BackupParser.PRESERVED_POSITION_QUESTION_KEY].
     */
    val preservedExamQuestions: List<JsonObject> = emptyList(),
    val linkedDeckIds: List<String> = emptyList(),
    // Stored-shape fields (web Module); absent in authored files.
    val labelIds: List<String> = emptyList(),
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val createdAt: Long? = null,
    val updatedAt: Long? = null,
    val notes: String? = null,
    val notebookId: String? = null,
)

data class AssessmentDto(
    val id: String? = null,
    val title: String = "Assessment",
    val passingScore: Double = 80.0,
    val timeLimitMinutes: Double? = null,
    val questions: List<QuestionDto> = emptyList(),
    /**
     * Exam-grade assessment questions, verbatim (side channel),
     * each carrying its authored pool index under
     * [BackupParser.PRESERVED_POSITION_QUESTION_KEY].
     */
    val preservedExamQuestions: List<JsonObject> = emptyList(),
)

data class LessonDto(
    val id: String? = null,
    val title: String,
    val summary: String? = null,
    val objectives: List<String> = emptyList(),
    val estimatedMinutes: Double? = null,
    val blocks: List<BlockDto> = emptyList(),
    val questions: List<QuestionDto> = emptyList(),
    /**
     * Exam-grade checkpoint questions, verbatim (side channel),
     * each carrying its authored pool index under
     * [BackupParser.PRESERVED_POSITION_QUESTION_KEY].
     */
    val preservedExamQuestions: List<JsonObject> = emptyList(),
    val linkedDeckIds: List<String> = emptyList(),
)

data class CourseModuleDto(
    val id: String? = null,
    val title: String,
    val summary: String? = null,
    val objectives: List<String> = emptyList(),
    val lessons: List<LessonDto> = emptyList(),
    val quiz: AssessmentDto? = null,
    val linkedDeckIds: List<String> = emptyList(),
)

data class SourceDto(
    val id: String? = null,
    val title: String = "Reference",
    val content: String = "",
)

data class CourseDto(
    /** Stored-shape id; absent in authored files, minted at import. */
    val id: String? = null,
    val title: String,
    val subject: String = "General",
    val description: String? = null,
    val level: String? = null,
    val emoji: String? = null,
    val color: String? = null,
    val tags: List<String> = emptyList(),
    val isSTEM: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val objectives: List<String> = emptyList(),
    val estimatedMinutes: Double? = null,
    val sources: List<SourceDto> = emptyList(),
    val modules: List<CourseModuleDto> = emptyList(),
    val finalExam: AssessmentDto? = null,
    val linkedDeckIds: List<String> = emptyList(),
    // Stored-shape fields (web Course); absent in authored files.
    val labelIds: List<String> = emptyList(),
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val createdAt: Long? = null,
    val updatedAt: Long? = null,
)

/** One cheat-sheet point; [id] is the stored point identity when present. */
data class CheatPointDto(
    val id: String? = null,
    val text: String,
)

data class CheatSectionDto(
    val id: String? = null,
    val title: String,
    val points: List<CheatPointDto> = emptyList(),
)

data class CheatSheetDto(
    /** Stored-shape id; absent in authored files, minted at import. */
    val id: String? = null,
    val title: String,
    val subject: String = "General",
    val color: String? = null,
    val sections: List<CheatSectionDto> = emptyList(),
    val createdAt: Long? = null,
    val updatedAt: Long? = null,
)

enum class ImportKind { DECK, QUESTION_PACK, MODULE, COURSE, CHEAT_SHEET, EXAM, SELECTION }

/**
 * Strict-import outcome. Exactly one DTO slot is populated on success
 * (question packs land in [deck]); all slots are null when
 * [report] carries errors — import is all-or-nothing per file.
 * [ImportKind.SELECTION] (web `knowly-selection-export` envelope,
 * PR #97) instead carries one validated result per entry in [items],
 * all of the single [selectionKind]; still all-or-nothing.
 */
data class StrictImportResult(
    val kind: ImportKind?,
    val deck: DeckDto? = null,
    val module: ModuleDto? = null,
    val course: CourseDto? = null,
    val cheatSheet: CheatSheetDto? = null,
    /** Proper Exam paper (web PR #94); fresh id minted at parse. */
    val exam: Exam? = null,
    /** Selection-envelope entries (kind SELECTION only). */
    val items: List<StrictImportResult> = emptyList(),
    /** Web envelope kind string, e.g. "deck" (SELECTION only). */
    val selectionKind: String? = null,
    val report: ValidationReport,
) {
    val isValid: Boolean get() = report.isValid && kind != null
}

// ------------------------------------------------------------- backup DTOs

/** Counts always recomputed from the (repaired) payload, never trusted. */
data class BackupCounts(
    val decks: Int = 0,
    val cards: Int = 0,
    val courses: Int = 0,
    val modules: Int = 0,
    val sessions: Int = 0,
    val notebooks: Int = 0,
    val notebookPages: Int = 0,
    val restorePoints: Int = 0,
    val modulePrintPages: Int = 0,
)

data class BackupPreview(
    /** Envelope version actually accepted (1 = legacy raw state). */
    val version: Int,
    val legacyV1: Boolean = false,
    val appVersion: String? = null,
    val createdAt: String? = null,
    /** Recomputed from state.settings.displayName when present. */
    val owner: String = "",
    val counts: BackupCounts = BackupCounts(),
    /** True UTF-8 byte length of the input text. */
    val byteSize: Long = 0,
    /** True when a present manifest disagreed with the payload. */
    val manifestMismatch: Boolean = false,
)

/** What tolerant restore had to fix; nothing is dropped silently. */
data class RepairSummary(
    val droppedDecks: Int = 0,
    val droppedQuestions: Int = 0,
    val droppedCourses: Int = 0,
    val droppedModules: Int = 0,
    val droppedNotebooks: Int = 0,
    val droppedNotebookPages: Int = 0,
    val droppedRestorePoints: Int = 0,
    val droppedOtherEntries: Int = 0,
    val repairedEntries: Int = 0,
    val strippedPotatoMode: Int = 0,
    val sanitizedMedia: Int = 0,
)

/** Lightweight deck view over a restored backup, for preview lists. */
data class BackupDeckDto(
    val id: String?,
    val title: String,
    val subject: String,
    val questions: List<QuestionDto>,
    /** Repaired raw deck object; unknown fields preserved. */
    val raw: JsonObject,
)

data class ParsedBackup(
    val preview: BackupPreview,
    /** Repaired AppState; unknown fields preserved, potatoMode stripped. */
    val state: JsonObject,
    val notes: JsonObject,
    val localContent: JsonObject,
    /** Top-level media wins over settings copies; unsafe URLs dropped. */
    val avatar: String?,
    val wallpaper: String?,
    val decks: List<BackupDeckDto>,
    val unknownEnvelopeFields: Map<String, JsonElement> = emptyMap(),
    val repairs: RepairSummary = RepairSummary(),
)

data class BackupParseResult(
    val backup: ParsedBackup?,
    val report: ValidationReport,
) {
    val isValid: Boolean get() = backup != null && report.isValid
}
