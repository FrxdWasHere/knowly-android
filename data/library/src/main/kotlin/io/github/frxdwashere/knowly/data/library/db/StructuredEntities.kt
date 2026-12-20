package io.github.frxdwashere.knowly.data.library.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

/**
 * Structured-content tables (schema v3, Read layer): courses, course
 * modules, lessons, assessments, standalone modules, content blocks,
 * cheat sheets, and their progress/checkpoint state.
 *
 * Same invariants as the v1/v2 tables: generation-scoped composite PKs,
 * wire ids verbatim, no FKs (generation build/prune deletes whole
 * generations in a known order), columns for what queries index/sort,
 * and `payload_json` holding the unknown/future fields of each stored
 * object (modelled fields and children stripped) so backup export can
 * overlay them back losslessly. Checkpoint/assessment questions live in
 * the shared `questions` table under an owner discriminator; checkpoint
 * SRS has its own table because web stores it per lesson, not per deck.
 *
 * JSON list columns (`tags_json`, `label_ids_json`, …) are verbatim
 * string arrays. `estimated_minutes` is REAL: web numbers are not
 * guaranteed integral.
 */

@Entity(
    tableName = "courses",
    primaryKeys = ["generation_id", "course_id"],
    indices = [
        Index(value = ["generation_id", "sort_index"]),
        Index(value = ["generation_id", "favorite"]),
        Index(value = ["generation_id", "archived"]),
    ],
)
data class CourseEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "course_id") val courseId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "subject") val subject: String,
    @ColumnInfo(name = "description") val description: String?,
    @ColumnInfo(name = "level") val level: String?,
    @ColumnInfo(name = "color_token") val colorToken: String?,
    @ColumnInfo(name = "emoji") val emoji: String?,
    @ColumnInfo(name = "tags_json") val tagsJson: String,
    @ColumnInfo(name = "is_stem") val isStem: Boolean?,
    @ColumnInfo(name = "needs_equations") val needsEquations: Boolean?,
    @ColumnInfo(name = "needs_graphs") val needsGraphs: Boolean?,
    @ColumnInfo(name = "label_ids_json") val labelIdsJson: String,
    @ColumnInfo(name = "favorite") val favorite: Boolean,
    @ColumnInfo(name = "objectives_json") val objectivesJson: String,
    @ColumnInfo(name = "estimated_minutes") val estimatedMinutes: Double?,
    @ColumnInfo(name = "linked_deck_ids_json") val linkedDeckIdsJson: String,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
    @ColumnInfo(name = "archived") val archived: Boolean,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

@Entity(
    tableName = "course_sources",
    primaryKeys = ["generation_id", "course_id", "source_id"],
    indices = [Index(value = ["generation_id", "course_id", "sort_index"])],
)
data class CourseSourceEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "course_id") val courseId: String,
    @ColumnInfo(name = "source_id") val sourceId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "content") val content: String,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

@Entity(
    tableName = "course_modules",
    primaryKeys = ["generation_id", "course_id", "course_module_id"],
    indices = [Index(value = ["generation_id", "course_id", "sort_index"])],
)
data class CourseModuleEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "course_id") val courseId: String,
    @ColumnInfo(name = "course_module_id") val courseModuleId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "summary") val summary: String?,
    @ColumnInfo(name = "objectives_json") val objectivesJson: String,
    @ColumnInfo(name = "linked_deck_ids_json") val linkedDeckIdsJson: String,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

@Entity(
    tableName = "lessons",
    primaryKeys = ["generation_id", "course_id", "lesson_id"],
    indices = [
        Index(value = ["generation_id", "course_id", "course_module_id", "sort_index"]),
    ],
)
data class LessonEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "course_id") val courseId: String,
    @ColumnInfo(name = "course_module_id") val courseModuleId: String,
    @ColumnInfo(name = "lesson_id") val lessonId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "summary") val summary: String?,
    @ColumnInfo(name = "objectives_json") val objectivesJson: String,
    @ColumnInfo(name = "estimated_minutes") val estimatedMinutes: Double?,
    @ColumnInfo(name = "linked_deck_ids_json") val linkedDeckIdsJson: String,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

/**
 * Course-module quiz or course final exam. [ownerKind] is
 * "course_module" or "course"; [courseModuleId] is "" for the final exam
 * (empty, not null, so the PK stays total).
 */
@Entity(
    tableName = "assessments",
    primaryKeys = ["generation_id", "course_id", "assessment_id"],
    indices = [Index(value = ["generation_id", "course_id", "owner_kind"])],
)
data class AssessmentEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "course_id") val courseId: String,
    @ColumnInfo(name = "assessment_id") val assessmentId: String,
    @ColumnInfo(name = "owner_kind") val ownerKind: String,
    @ColumnInfo(name = "course_module_id") val courseModuleId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "passing_score") val passingScore: Double,
    @ColumnInfo(name = "time_limit_minutes") val timeLimitMinutes: Double?,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

@Entity(
    tableName = "modules",
    primaryKeys = ["generation_id", "module_id"],
    indices = [
        Index(value = ["generation_id", "sort_index"]),
        Index(value = ["generation_id", "favorite"]),
        Index(value = ["generation_id", "archived"]),
    ],
)
data class ModuleEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "module_id") val moduleId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "subject") val subject: String,
    @ColumnInfo(name = "description") val description: String?,
    @ColumnInfo(name = "color_token") val colorToken: String?,
    @ColumnInfo(name = "emoji") val emoji: String?,
    @ColumnInfo(name = "tags_json") val tagsJson: String,
    @ColumnInfo(name = "is_stem") val isStem: Boolean?,
    @ColumnInfo(name = "needs_equations") val needsEquations: Boolean?,
    @ColumnInfo(name = "needs_graphs") val needsGraphs: Boolean?,
    @ColumnInfo(name = "objectives_json") val objectivesJson: String,
    @ColumnInfo(name = "linked_deck_ids_json") val linkedDeckIdsJson: String,
    @ColumnInfo(name = "estimated_minutes") val estimatedMinutes: Double,
    @ColumnInfo(name = "difficulty") val difficulty: Int,
    @ColumnInfo(name = "notes") val notes: String?,
    @ColumnInfo(name = "notebook_id") val notebookId: String?,
    @ColumnInfo(name = "label_ids_json") val labelIdsJson: String,
    @ColumnInfo(name = "favorite") val favorite: Boolean,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
    @ColumnInfo(name = "archived") val archived: Boolean,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

/**
 * One content block. Owner is a lesson ([ownerKind] "lesson",
 * [courseId] set) or a standalone module ("module", [courseId] "").
 * [type] is the verbatim wire type name — unknown future types are
 * preserved, with their whole object in [payloadJson]. For the 10
 * structured types [contentJson] is the verbatim `content` object;
 * the typed model is derived from it at read time.
 */
@Entity(
    tableName = "content_blocks",
    primaryKeys = ["generation_id", "owner_kind", "course_id", "owner_id", "block_id"],
    indices = [
        Index(
            value = [
                "generation_id", "owner_kind", "course_id", "owner_id", "sort_index",
            ],
        ),
        Index(value = ["generation_id", "type"]),
    ],
)
data class ContentBlockEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "owner_kind") val ownerKind: String,
    @ColumnInfo(name = "course_id") val courseId: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "block_id") val blockId: String,
    @ColumnInfo(name = "type") val type: String,
    @ColumnInfo(name = "markdown") val markdown: String?,
    @ColumnInfo(name = "highlighted_text_json") val highlightedTextJson: String,
    @ColumnInfo(name = "tone") val tone: String?,
    @ColumnInfo(name = "title") val title: String?,
    @ColumnInfo(name = "url") val url: String?,
    @ColumnInfo(name = "alt") val alt: String?,
    @ColumnInfo(name = "caption") val caption: String?,
    /** Checkpoint blocks: question id in the owner's pool. */
    @ColumnInfo(name = "question_id") val questionId: String?,
    /** Activity blocks: linked deck id. */
    @ColumnInfo(name = "deck_id") val deckId: String?,
    @ColumnInfo(name = "content_json") val contentJson: String?,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    /** Unknown block fields (whole object for unknown types). */
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

@Entity(
    tableName = "cheat_sheets",
    primaryKeys = ["generation_id", "sheet_id"],
    indices = [Index(value = ["generation_id", "sort_index"])],
)
data class CheatSheetEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "sheet_id") val sheetId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "subject") val subject: String,
    @ColumnInfo(name = "color_token") val colorToken: String?,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

@Entity(
    tableName = "cheat_sections",
    primaryKeys = ["generation_id", "sheet_id", "section_id"],
    indices = [Index(value = ["generation_id", "sheet_id", "sort_index"])],
)
data class CheatSectionEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "sheet_id") val sheetId: String,
    @ColumnInfo(name = "section_id") val sectionId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

/** Point ids are identity: minted once at import, preserved on re-import. */
@Entity(
    tableName = "cheat_points",
    primaryKeys = ["generation_id", "sheet_id", "section_id", "point_id"],
    indices = [
        Index(value = ["generation_id", "sheet_id", "section_id", "sort_index"]),
    ],
)
data class CheatPointEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "sheet_id") val sheetId: String,
    @ColumnInfo(name = "section_id") val sectionId: String,
    @ColumnInfo(name = "point_id") val pointId: String,
    @ColumnInfo(name = "text") val text: String,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

// ------------------------------------------------------------ progress

@Entity(
    tableName = "course_progress",
    primaryKeys = ["generation_id", "course_id"],
)
data class CourseProgressEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "course_id") val courseId: String,
    @ColumnInfo(name = "started_at_ms") val startedAtMs: Long,
    @ColumnInfo(name = "last_studied_at_ms") val lastStudiedAtMs: Long?,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

@Entity(
    tableName = "lesson_progress",
    primaryKeys = ["generation_id", "course_id", "lesson_id"],
    indices = [Index(value = ["generation_id", "course_id", "status"])],
)
data class LessonProgressEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "course_id") val courseId: String,
    @ColumnInfo(name = "lesson_id") val lessonId: String,
    /** ReadingStatus wire name. */
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "opened_at_ms") val openedAtMs: Long?,
    @ColumnInfo(name = "completed_at_ms") val completedAtMs: Long?,
    @ColumnInfo(name = "read_fraction") val readFraction: Double?,
    @ColumnInfo(name = "notes") val notes: String?,
    @ColumnInfo(name = "bookmarks_json") val bookmarksJson: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

@Entity(
    tableName = "module_progress",
    primaryKeys = ["generation_id", "module_id"],
)
data class ModuleProgressEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "module_id") val moduleId: String,
    @ColumnInfo(name = "status") val status: String,
    @ColumnInfo(name = "opened_at_ms") val openedAtMs: Long,
    @ColumnInfo(name = "completed_at_ms") val completedAtMs: Long?,
    @ColumnInfo(name = "read_fraction") val readFraction: Double?,
    @ColumnInfo(name = "notes") val notes: String?,
    @ColumnInfo(name = "bookmarks_json") val bookmarksJson: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

/**
 * Checkpoint/assessment question tallies. [ownerKind] "course" (web
 * CourseProgress.questionStats, across lessons and assessments) or
 * "module" (ModuleProgress.questionStats).
 */
@Entity(
    tableName = "checkpoint_question_stats",
    primaryKeys = ["generation_id", "owner_kind", "owner_id", "question_id"],
)
data class CheckpointQuestionStatEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "owner_kind") val ownerKind: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "question_id") val questionId: String,
    @ColumnInfo(name = "attempts") val attempts: Int,
    @ColumnInfo(name = "correct") val correct: Int,
    @ColumnInfo(name = "last_answered_at_ms") val lastAnsweredAtMs: Long,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

/** Append-only assessment results, oldest first by [sortIndex]. */
@Entity(
    tableName = "assessment_results",
    primaryKeys = ["generation_id", "course_id", "assessment_id", "result_id"],
    indices = [
        Index(value = ["generation_id", "course_id", "assessment_id", "sort_index"]),
    ],
)
data class AssessmentResultEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "course_id") val courseId: String,
    @ColumnInfo(name = "assessment_id") val assessmentId: String,
    @ColumnInfo(name = "result_id") val resultId: String,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
    @ColumnInfo(name = "score") val score: Double,
    @ColumnInfo(name = "total") val total: Double,
    @ColumnInfo(name = "percentage") val percentage: Double,
    @ColumnInfo(name = "passed") val passed: Boolean,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "sort_index") val sortIndex: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)

/** Checkpoint SRS, keyed by (course, lesson, question) as on web. */
@Entity(
    tableName = "checkpoint_srs",
    primaryKeys = ["generation_id", "course_id", "lesson_id", "question_id"],
    indices = [Index(value = ["generation_id", "due_at_ms"])],
)
data class CheckpointSrsEntity(
    @ColumnInfo(name = "generation_id") val generationId: String,
    @ColumnInfo(name = "course_id") val courseId: String,
    @ColumnInfo(name = "lesson_id") val lessonId: String,
    @ColumnInfo(name = "question_id") val questionId: String,
    @ColumnInfo(name = "ease") val ease: Double,
    @ColumnInfo(name = "interval_days") val intervalDays: Double,
    @ColumnInfo(name = "due_at_ms") val dueAtMs: Long,
    @ColumnInfo(name = "reps") val reps: Int,
    @ColumnInfo(name = "lapses") val lapses: Int,
    @ColumnInfo(name = "last_reviewed_at_ms") val lastReviewedAtMs: Long,
    @ColumnInfo(name = "streak") val streak: Int,
    @ColumnInfo(name = "payload_json") val payloadJson: String?,
)
