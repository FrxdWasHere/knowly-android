package io.github.frxdwashere.knowly.data.library.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room schema v1 for Knowly Android 0.1 (Room 2.8.5, platform SQLite, FTS4).
 *
 * Design invariants (Phase 0 rulings + blueprint sections 4.2, 6, 7):
 * - One database holds every profile; isolation is by `profile_id` +
 *   `generation_id` scoping on every content row. A profile has exactly one
 *   active generation (see [ProfilePointerEntity]); readers only ever query
 *   the active generation, so a candidate generation being built beside it
 *   is invisible until the pointer swap commits.
 * - Wire IDs are preserved verbatim as opaque strings; they are only unique
 *   inside a generation, hence composite primary keys starting with
 *   `generation_id`.
 * - Structured payloads that must round-trip losslessly (question bodies,
 *   settings, unknown AppState fields, notes/localContent) are stored as
 *   JSON text; columns exist only for what queries index, sort, or count.
 *   Absent vs null vs empty is preserved inside the JSON payloads.
 * - No foreign keys: generation build/prune deletes whole generations in a
 *   known order inside one transaction, and FK enforcement would only add
 *   failure modes to candidate builds. Referential integrity is checked by
 *   the pure staged-import validator before any write.
 * - No network types anywhere in this layer; the demo profile is a profile
 *   row with [ProfileEntity.isDemo] set, in its own generations.
 */

/** A local/demo/(future account) profile. `kind` is a [ProfileKind] name. */
@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey
    @ColumnInfo(name = "profile_id")
    val profileId: String,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    /** Demo isolation flag: demo generations never merge/export as real. */
    @ColumnInfo(name = "is_demo")
    val isDemo: Boolean,
    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long,
)

/**
 * One immutable content generation of a profile. Lifecycle:
 * CANDIDATE (being built/validated, invisible) -> ACTIVE (pointed to) ->
 * PREVIOUS (recovery point after a swap) -> RETIRED (prunable).
 * FAILED candidates are prunable immediately. See GenerationLogic.
 */
@Entity(
    tableName = "generations",
    indices = [
        Index(value = ["profile_id", "state"]),
        Index(value = ["profile_id", "created_at_ms"]),
    ],
)
data class GenerationEntity(
    @PrimaryKey
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    @ColumnInfo(name = "profile_id")
    val profileId: String,
    /** GenerationState name. */
    @ColumnInfo(name = "state")
    val state: String,
    /** GenerationSource name: EMPTY, SEED, DECK_IMPORT, BACKUP_RESTORE, MIGRATION. */
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long,
    @ColumnInfo(name = "validated_at_ms")
    val validatedAtMs: Long?,
    @ColumnInfo(name = "deck_count")
    val deckCount: Int,
    @ColumnInfo(name = "question_count")
    val questionCount: Int,
    /** Manifest JSON as recomputed at build time (counts/sizes truthful). */
    @ColumnInfo(name = "manifest_json")
    val manifestJson: String?,
    /** Manual restore point: pinned generations are never pruned (H2). */
    @ColumnInfo(name = "pinned", defaultValue = "0")
    val pinned: Boolean = false,
)

/**
 * The atomic pointer: one row per profile. Swapping generations is a single
 * row update inside the same transaction that validated the candidate, so a
 * process kill leaves either the old or the new generation active, whole.
 */
@Entity(tableName = "profile_pointers")
data class ProfilePointerEntity(
    @PrimaryKey
    @ColumnInfo(name = "profile_id")
    val profileId: String,
    @ColumnInfo(name = "active_generation_id")
    val activeGenerationId: String,
    @ColumnInfo(name = "previous_generation_id")
    val previousGenerationId: String?,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long,
    /**
     * Monotonic library version, incremented by every mutating write.
     * Staged import previews bind to it; a confirm whose bound version
     * no longer matches is stale and rejected (C2).
     */
    @ColumnInfo(name = "library_version", defaultValue = "0")
    val libraryVersion: Long = 0,
)

@Entity(
    tableName = "decks",
    primaryKeys = ["generation_id", "deck_id"],
    indices = [
        Index(value = ["generation_id", "sort_index"]),
        Index(value = ["generation_id", "favorite"]),
        Index(value = ["generation_id", "last_studied_at_ms"]),
    ],
)
data class DeckEntity(
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    @ColumnInfo(name = "deck_id")
    val deckId: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "subject")
    val subject: String,
    @ColumnInfo(name = "description")
    val description: String?,
    /** CSS-token colour as stored on web (e.g. var(--deck-1)); mapped in UI. */
    @ColumnInfo(name = "color_token")
    val colorToken: String?,
    /** JSON array of tag strings, verbatim. */
    @ColumnInfo(name = "tags_json")
    val tagsJson: String,
    @ColumnInfo(name = "favorite")
    val favorite: Boolean,
    @ColumnInfo(name = "is_stem")
    val isStem: Boolean?,
    @ColumnInfo(name = "needs_equations")
    val needsEquations: Boolean?,
    @ColumnInfo(name = "needs_graphs")
    val needsGraphs: Boolean?,
    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long,
    @ColumnInfo(name = "last_studied_at_ms")
    val lastStudiedAtMs: Long?,
    @ColumnInfo(name = "sort_index")
    val sortIndex: Int,
    /**
     * Full deck JSON minus its questions (learning path, label ids, unknown
     * fields) for lossless re-export. Null when the source had nothing
     * beyond the columns above.
     */
    @ColumnInfo(name = "payload_json")
    val payloadJson: String?,
)

@Entity(
    tableName = "questions",
    primaryKeys = ["generation_id", "deck_id", "question_id"],
    indices = [
        Index(value = ["generation_id", "deck_id", "sort_index"]),
        Index(value = ["generation_id", "type"]),
        Index(value = ["generation_id", "concept"]),
        Index(value = ["generation_id", "owner_kind", "owner_id"]),
    ],
)
data class QuestionEntity(
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    @ColumnInfo(name = "deck_id")
    val deckId: String,
    @ColumnInfo(name = "question_id")
    val questionId: String,
    /** QuestionType wire name (e.g. "multiple-choice"). */
    @ColumnInfo(name = "type")
    val type: String,
    /** easy / medium / hard as authored. */
    @ColumnInfo(name = "difficulty")
    val difficulty: String,
    @ColumnInfo(name = "concept")
    val concept: String?,
    @ColumnInfo(name = "sort_index")
    val sortIndex: Int,
    /** Plain-text prompt extracted for display/search; payload stays source of truth. */
    @ColumnInfo(name = "prompt_text")
    val promptText: String,
    @ColumnInfo(name = "answer_text")
    val answerText: String?,
    /** Complete structured question JSON, verbatim. Never null. */
    @ColumnInfo(name = "payload_json")
    val payloadJson: String,
    /**
     * Owner discriminator (v3): "deck" | "lesson" | "module" | "assessment".
     * Checkpoint/assessment questions share this table so grading, search
     * and payload preservation work unchanged. For non-deck owners,
     * [deckId] holds the length-prefixed owner scope key (see
     * importing/StructuredStaged.kt) so the composite PK stays unique
     * across owners that reuse question ids; [ownerId] is the verbatim
     * lesson/module/assessment id and [courseId] scopes lesson/assessment
     * owners. Deck queries must filter owner_kind = 'deck'.
     */
    @ColumnInfo(name = "owner_kind", defaultValue = "'deck'")
    val ownerKind: String = "deck",
    @ColumnInfo(name = "owner_id", defaultValue = "''")
    val ownerId: String = "",
    @ColumnInfo(name = "course_id")
    val courseId: String? = null,
)

/**
 * SRS state per question (web SrsCard shape). Absent row = new card, always
 * due. Bookmark/mastered/suspended/note live here because web stores them
 * per deck+question alongside SRS.
 */
@Entity(
    tableName = "srs_cards",
    primaryKeys = ["generation_id", "deck_id", "question_id"],
    indices = [
        Index(value = ["generation_id", "due_at_ms"]),
        Index(value = ["generation_id", "suspended", "due_at_ms"]),
    ],
)
data class SrsCardEntity(
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    @ColumnInfo(name = "deck_id")
    val deckId: String,
    @ColumnInfo(name = "question_id")
    val questionId: String,
    @ColumnInfo(name = "ease")
    val ease: Double,
    /** Interval in days; 0 = relearning, fractional = learning step. */
    @ColumnInfo(name = "interval_days")
    val intervalDays: Double,
    @ColumnInfo(name = "due_at_ms")
    val dueAtMs: Long,
    @ColumnInfo(name = "reps")
    val reps: Int,
    @ColumnInfo(name = "lapses")
    val lapses: Int,
    @ColumnInfo(name = "last_reviewed_at_ms")
    val lastReviewedAtMs: Long,
    @ColumnInfo(name = "streak")
    val streak: Int,
    @ColumnInfo(name = "suspended")
    val suspended: Boolean,
    @ColumnInfo(name = "bookmarked")
    val bookmarked: Boolean,
    @ColumnInfo(name = "mastered")
    val mastered: Boolean,
    @ColumnInfo(name = "note")
    val note: String?,
    /** Unknown SRS-card fields from a backup, preserved opaquely (M2). */
    @ColumnInfo(name = "payload_json")
    val payloadJson: String? = null,
)

/** Singleton progress row per generation (web Progress shape). */
@Entity(tableName = "progress")
data class ProgressEntity(
    @PrimaryKey
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    @ColumnInfo(name = "xp")
    val xp: Long,
    @ColumnInfo(name = "lifetime_xp")
    val lifetimeXp: Long,
    @ColumnInfo(name = "total_answered")
    val totalAnswered: Long,
    @ColumnInfo(name = "total_correct")
    val totalCorrect: Long,
    @ColumnInfo(name = "total_incorrect")
    val totalIncorrect: Long,
    @ColumnInfo(name = "total_skipped")
    val totalSkipped: Long,
    @ColumnInfo(name = "study_time_ms")
    val studyTimeMs: Long,
    @ColumnInfo(name = "streak")
    val streak: Int,
    @ColumnInfo(name = "longest_streak")
    val longestStreak: Int,
    /** Local day key (YYYY-MM-DD) or null, as on web. */
    @ColumnInfo(name = "last_study_day")
    val lastStudyDay: String?,
    @ColumnInfo(name = "night_owl")
    val nightOwl: Boolean,
    @ColumnInfo(name = "early_bird")
    val earlyBird: Boolean,
    @ColumnInfo(name = "perfect_quizzes")
    val perfectQuizzes: Int,
    @ColumnInfo(name = "quizzes_completed")
    val quizzesCompleted: Int,
    @ColumnInfo(name = "best_accuracy")
    val bestAccuracy: Double,
    @ColumnInfo(name = "best_combo")
    val bestCombo: Int,
    /** studyDays / conceptStats / unlockedAchievements / unknown fields, JSON. */
    @ColumnInfo(name = "payload_json")
    val payloadJson: String?,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long,
)

/** One answered-question event; progress is a projection over these. */
@Entity(
    tableName = "answer_history",
    primaryKeys = ["generation_id", "event_id"],
    indices = [
        Index(value = ["generation_id", "answered_at_ms"]),
        Index(value = ["generation_id", "deck_id", "question_id"]),
        Index(value = ["generation_id", "session_id"]),
    ],
)
data class AnswerHistoryEntity(
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    @ColumnInfo(name = "event_id")
    val eventId: String,
    @ColumnInfo(name = "deck_id")
    val deckId: String,
    @ColumnInfo(name = "question_id")
    val questionId: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String?,
    @ColumnInfo(name = "answered_at_ms")
    val answeredAtMs: Long,
    /** Null = skipped (neither correct nor incorrect). */
    @ColumnInfo(name = "correct")
    val correct: Boolean?,
    /** SRS grade name (again/hard/good/easy) or null when not graded. */
    @ColumnInfo(name = "grade")
    val grade: String?,
    @ColumnInfo(name = "response_ms")
    val responseMs: Long?,
    @ColumnInfo(name = "xp_awarded")
    val xpAwarded: Int,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String?,
)

/** Completed session summary (web history/results entries, capped upstream). */
@Entity(
    tableName = "session_summaries",
    primaryKeys = ["generation_id", "session_id"],
    indices = [
        Index(value = ["generation_id", "ended_at_ms"]),
        Index(value = ["generation_id", "deck_id"]),
    ],
)
data class SessionSummaryEntity(
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "deck_id")
    val deckId: String?,
    /** study / quiz / exam / review, as recorded. */
    @ColumnInfo(name = "mode")
    val mode: String,
    @ColumnInfo(name = "started_at_ms")
    val startedAtMs: Long,
    @ColumnInfo(name = "ended_at_ms")
    val endedAtMs: Long,
    @ColumnInfo(name = "total")
    val total: Int,
    @ColumnInfo(name = "correct")
    val correct: Int,
    @ColumnInfo(name = "xp_awarded")
    val xpAwarded: Int,
    /** Full summary/result JSON verbatim (config, per-question detail). */
    @ColumnInfo(name = "payload_json")
    val payloadJson: String?,
)

/** Singleton account-settings row per generation. Device state is NOT here. */
@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    /** Complete settings JSON (Potato/device fields stripped before storage). */
    @ColumnInfo(name = "settings_json")
    val settingsJson: String,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long,
)

/**
 * Opaque preservation: anything Android 0.1 does not model but must not lose
 * on backup round-trip (unknown AppState fields, notes notebooks/pages,
 * localContent restore points, module print pages, courses/modules/cheat
 * sheets until their releases). Keyed by a stable blob key, stored verbatim.
 */
@Entity(
    tableName = "opaque_blobs",
    primaryKeys = ["generation_id", "blob_key"],
    indices = [Index(value = ["generation_id"])],
)
data class OpaqueBlobEntity(
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    @ColumnInfo(name = "blob_key")
    val blobKey: String,
    @ColumnInfo(name = "blob_json")
    val blobJson: String,
    /** True UTF-8 byte size of [blobJson], recomputed on write. */
    @ColumnInfo(name = "byte_size")
    val byteSize: Long,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long,
)

/**
 * Derived search document: original text for display plus shadow-normalized
 * text for FTS4. Rebuildable from decks/questions at any time; corruption or
 * an engine switch drops and rebuilds these rows without touching source.
 * The FTS4 table is an external-content index over the shadow columns, kept
 * in sync by Room-generated triggers, so generation filtering happens on
 * this regular table in the search JOIN (never a global FTS scan).
 */
@Entity(
    tableName = "search_documents",
    indices = [
        Index(value = ["generation_id", "doc_id"], unique = true),
        Index(value = ["generation_id", "entity_kind"]),
        Index(value = ["generation_id", "deck_id"]),
    ],
)
data class SearchDocumentEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "row_id")
    val rowId: Long = 0,
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    @ColumnInfo(name = "profile_id")
    val profileId: String,
    /** Length-prefixed doc id (see importing/ImportIds.kt); colon-safe. */
    @ColumnInfo(name = "doc_id")
    val docId: String,
    /** "deck" or "question" in 0.1. */
    @ColumnInfo(name = "entity_kind")
    val entityKind: String,
    @ColumnInfo(name = "deck_id")
    val deckId: String,
    @ColumnInfo(name = "question_id")
    val questionId: String?,
    /** Original (un-normalized) title/prompt for display. */
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "subtitle")
    val subtitle: String?,
    @ColumnInfo(name = "title_shadow")
    val titleShadow: String,
    @ColumnInfo(name = "tags_shadow")
    val tagsShadow: String,
    @ColumnInfo(name = "body_shadow")
    val bodyShadow: String,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long,
)

/**
 * Platform FTS4 index over shadow text only (lowercase, diacritic-stripped,
 * punctuation-folded, with math/chemistry expansion tokens). Column names
 * must match [SearchDocumentEntity] shadow columns for external content.
 */
@Fts4(contentEntity = SearchDocumentEntity::class)
@Entity(tableName = "search_fts")
data class SearchFtsEntity(
    @ColumnInfo(name = "title_shadow")
    val titleShadow: String,
    @ColumnInfo(name = "tags_shadow")
    val tagsShadow: String,
    @ColumnInfo(name = "body_shadow")
    val bodyShadow: String,
)
