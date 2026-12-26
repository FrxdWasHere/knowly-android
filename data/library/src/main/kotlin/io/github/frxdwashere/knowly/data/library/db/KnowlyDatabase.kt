package io.github.frxdwashere.knowly.data.library.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Knowly local database, schema version 9.
 *
 * v2 (Wave 4 slice A): `generations.pinned` (manual restore points are
 * never pruned), `profile_pointers.library_version` (stale-preview
 * binding), `srs_cards.payload_json` (unknown SRS fields preserved).
 *
 * v3 (Read layer): structured-content tables (courses, course modules,
 * lessons, assessments, modules, content blocks, cheat sheets and their
 * progress/checkpoint state) plus the `questions` owner discriminator
 * (deck/lesson/module/assessment). Additive only; existing deck
 * questions backfill owner_kind='deck', owner_id=deck_id. Structured
 * content previously carried as `state:courses/modules/cheatSheets/…`
 * opaque blobs is promoted to these tables by the repository on first
 * read/import (blob-promotion registry), not by SQL migration.
 *
 * v4 (Wave 2): study-systems tables (sitting snapshot, exam attempts,
 * learning paths, achievement unlocks, focus blocks), profile-scoped.
 *
 * v5 (Wave 3 backup coverage): `exam_attempt` primary key becomes
 * (profile, session_id) — the v4 session-only key let demo/local
 * attempts collide; `focus_block.block_id` stable backup identity;
 * `backup_recovery_snapshot` table holding pre-restore external
 * state (study-systems + productivity/notebook payloads) keyed by
 * recovery generation. Backup wire format stays v2 (additive
 * `studySystems` envelope section); this is a local schema bump only.
 *
 * v6 (Proper Exams, web PR #94/#95): `proper_exam` +
 * `proper_exam_attempt`, profile-scoped like study-systems and
 * outside the generation swap. Additive only.
 *
 * v7 (QuestionType unification P3, storage split):
 * `preserved_exam_question_shadows` — one derived row per entry
 * of the preserved exam-grade blob, generation-scoped. Create
 * table only; existing data untouched and the blob remains
 * the fallback authority (reads now flip to rows under exact
 * parity, blob text otherwise; blob not dropped). Shadow
 * rows are rewritten in the same transaction as every
 * preserved-blob write (the
 * blob-write seam in Daos.kt); a pre-v7 generation gains rows on
 * its next preserved-blob write or generation copy, the same
 * lazy-promotion shape as v3.
 *
 * v8 (QuestionType unification, blob-drop quarantine):
 * `preserved_blob_quarantine` — one verbatim copy per
 * generation whose present preserved blob is blank,
 * corrupt, or not a JSON array (the blobs shadow rows
 * cannot represent, so their text is the only copy a
 * future blob drop could lose). Create table only;
 * existing data untouched, the blob remains dual-written
 * and not dropped, and backup wire shape is unchanged
 * (the quarantine is local-only, never an opaque blob).
 * Rows are synced at the same blob-write/copy/prune/erase
 * seams as shadow rows and repaired by backfill-on-read
 * and the all-generations sweep, so a pre-v8 generation
 * gains its quarantine row on its next preserved-blob
 * write, generation copy, preserved read, or gate sweep.
 *
 * v9 (QuestionType unification, absent-vs-empty presence):
 * `preserved_blob_presence` — one marker row per
 * generation whose present preserved blob is an empty
 * JSON array, the one representable state shadow rows
 * and quarantine cannot hold (absent and `[]` both derive
 * zero rows and no quarantine, yet backup export
 * distinguishes them). Create table only; existing data
 * untouched, the blob remains dual-written and not
 * dropped, and backup wire shape is unchanged (the
 * marker is local-only, never an opaque blob). Rows are
 * synced at the same blob-write/copy/prune/erase seams
 * as shadow rows and repaired by backfill-on-read and
 * the all-generations sweep, so a pre-v9 generation
 * gains its marker on its next preserved-blob write,
 * generation copy, preserved read, or gate sweep.
 *
 * exportSchema is false for this staging slice to avoid a schema-directory
 * requirement; the coordinator flips it on (with the schema dir checked in)
 * before schema freeze, per blueprint section 4.2. No destructive fallback
 * is ever configured: a failed migration must leave the last known-good
 * generation intact and reach a named recovery path.
 */
@Database(
    entities = [
        ProfileEntity::class,
        GenerationEntity::class,
        ProfilePointerEntity::class,
        DeckEntity::class,
        QuestionEntity::class,
        SrsCardEntity::class,
        ProgressEntity::class,
        AnswerHistoryEntity::class,
        SessionSummaryEntity::class,
        SettingsEntity::class,
        OpaqueBlobEntity::class,
        SearchDocumentEntity::class,
        SearchFtsEntity::class,
        CourseEntity::class,
        CourseSourceEntity::class,
        CourseModuleEntity::class,
        LessonEntity::class,
        AssessmentEntity::class,
        ModuleEntity::class,
        ContentBlockEntity::class,
        CheatSheetEntity::class,
        CheatSectionEntity::class,
        CheatPointEntity::class,
        CourseProgressEntity::class,
        LessonProgressEntity::class,
        ModuleProgressEntity::class,
        CheckpointQuestionStatEntity::class,
        AssessmentResultEntity::class,
        CheckpointSrsEntity::class,
        StudySittingSnapshotEntity::class,
        ExamAttemptEntity::class,
        LearningPathEntity::class,
        AchievementUnlockEntity::class,
        FocusBlockEntity::class,
        BackupRecoverySnapshotEntity::class,
        ProperExamEntity::class,
        ProperExamAttemptEntity::class,
        PreservedExamQuestionShadowEntity::class,
        PreservedBlobQuarantineEntity::class,
        PreservedBlobPresenceEntity::class,
    ],
    version = 9,
    exportSchema = false,
)
abstract class KnowlyDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun generationDao(): GenerationDao
    abstract fun deckDao(): DeckDao
    abstract fun questionDao(): QuestionDao
    abstract fun srsDao(): SrsDao
    abstract fun progressDao(): ProgressDao
    abstract fun settingsDao(): SettingsDao
    abstract fun searchDao(): SearchDao
    abstract fun structuredDao(): StructuredDao
    abstract fun studySystemsDao(): StudySystemsDao
    abstract fun properExamDao(): ProperExamDao
    abstract fun eraseDao(): EraseDao
}

/**
 * Construction seam for the coordinator's DI wiring (no Hilt module here).
 * The database is purely local: building it constructs no network client,
 * which is what makes the demo profile's zero-network boundary structural.
 */
object KnowlyDatabaseFactory {
    const val DATABASE_NAME: String = "knowly.db"

    /** v1 -> v2: additive columns only; no data is rewritten. */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE generations ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL(
                "ALTER TABLE profile_pointers ADD COLUMN library_version " +
                    "INTEGER NOT NULL DEFAULT 0",
            )
            db.execSQL("ALTER TABLE srs_cards ADD COLUMN payload_json TEXT")
        }
    }

    /**
     * v2 -> v3 statements, exposed so host tests can execute them against
     * a real SQLite database and assert the migrated schema. Additive:
     * new tables/indexes plus three `questions` columns backfilled to
     * deck ownership. No existing row is rewritten beyond that backfill.
     */
    val MIGRATION_2_3_STATEMENTS: List<String> = listOf(
        "ALTER TABLE questions ADD COLUMN owner_kind TEXT NOT NULL DEFAULT 'deck'",
        "ALTER TABLE questions ADD COLUMN owner_id TEXT NOT NULL DEFAULT ''",
        "ALTER TABLE questions ADD COLUMN course_id TEXT",
        "UPDATE questions SET owner_id = deck_id",
        "CREATE INDEX IF NOT EXISTS `index_questions_generation_id_owner_kind_owner_id` " +
            "ON `questions` (`generation_id`, `owner_kind`, `owner_id`)",
        "CREATE TABLE IF NOT EXISTS `courses` (`generation_id` TEXT NOT NULL, `course_id` TEXT NOT NULL, `title` TEXT NOT NULL, `subject` TEXT NOT NULL, `description` TEXT, `level` TEXT, `color_token` TEXT, `emoji` TEXT, `tags_json` TEXT NOT NULL, `is_stem` INTEGER, `needs_equations` INTEGER, `needs_graphs` INTEGER, `label_ids_json` TEXT NOT NULL, `favorite` INTEGER NOT NULL, `objectives_json` TEXT NOT NULL, `estimated_minutes` REAL, `linked_deck_ids_json` TEXT NOT NULL, `created_at_ms` INTEGER NOT NULL, `updated_at_ms` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `course_id`))",
        "CREATE INDEX IF NOT EXISTS `index_courses_generation_id_sort_index` ON `courses` (`generation_id`, `sort_index`)",
        "CREATE INDEX IF NOT EXISTS `index_courses_generation_id_favorite` ON `courses` (`generation_id`, `favorite`)",
        "CREATE INDEX IF NOT EXISTS `index_courses_generation_id_archived` ON `courses` (`generation_id`, `archived`)",
        "CREATE TABLE IF NOT EXISTS `course_sources` (`generation_id` TEXT NOT NULL, `course_id` TEXT NOT NULL, `source_id` TEXT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `course_id`, `source_id`))",
        "CREATE INDEX IF NOT EXISTS `index_course_sources_generation_id_course_id_sort_index` ON `course_sources` (`generation_id`, `course_id`, `sort_index`)",
        "CREATE TABLE IF NOT EXISTS `course_modules` (`generation_id` TEXT NOT NULL, `course_id` TEXT NOT NULL, `course_module_id` TEXT NOT NULL, `title` TEXT NOT NULL, `summary` TEXT, `objectives_json` TEXT NOT NULL, `linked_deck_ids_json` TEXT NOT NULL, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `course_id`, `course_module_id`))",
        "CREATE INDEX IF NOT EXISTS `index_course_modules_generation_id_course_id_sort_index` ON `course_modules` (`generation_id`, `course_id`, `sort_index`)",
        "CREATE TABLE IF NOT EXISTS `lessons` (`generation_id` TEXT NOT NULL, `course_id` TEXT NOT NULL, `course_module_id` TEXT NOT NULL, `lesson_id` TEXT NOT NULL, `title` TEXT NOT NULL, `summary` TEXT, `objectives_json` TEXT NOT NULL, `estimated_minutes` REAL, `linked_deck_ids_json` TEXT NOT NULL, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `course_id`, `lesson_id`))",
        "CREATE INDEX IF NOT EXISTS `index_lessons_generation_id_course_id_course_module_id_sort_index` ON `lessons` (`generation_id`, `course_id`, `course_module_id`, `sort_index`)",
        "CREATE TABLE IF NOT EXISTS `assessments` (`generation_id` TEXT NOT NULL, `course_id` TEXT NOT NULL, `assessment_id` TEXT NOT NULL, `owner_kind` TEXT NOT NULL, `course_module_id` TEXT NOT NULL, `title` TEXT NOT NULL, `passing_score` REAL NOT NULL, `time_limit_minutes` REAL, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `course_id`, `assessment_id`))",
        "CREATE INDEX IF NOT EXISTS `index_assessments_generation_id_course_id_owner_kind` ON `assessments` (`generation_id`, `course_id`, `owner_kind`)",
        "CREATE TABLE IF NOT EXISTS `modules` (`generation_id` TEXT NOT NULL, `module_id` TEXT NOT NULL, `title` TEXT NOT NULL, `subject` TEXT NOT NULL, `description` TEXT, `color_token` TEXT, `emoji` TEXT, `tags_json` TEXT NOT NULL, `is_stem` INTEGER, `needs_equations` INTEGER, `needs_graphs` INTEGER, `objectives_json` TEXT NOT NULL, `linked_deck_ids_json` TEXT NOT NULL, `estimated_minutes` REAL NOT NULL, `difficulty` INTEGER NOT NULL, `notes` TEXT, `notebook_id` TEXT, `label_ids_json` TEXT NOT NULL, `favorite` INTEGER NOT NULL, `created_at_ms` INTEGER NOT NULL, `updated_at_ms` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `module_id`))",
        "CREATE INDEX IF NOT EXISTS `index_modules_generation_id_sort_index` ON `modules` (`generation_id`, `sort_index`)",
        "CREATE INDEX IF NOT EXISTS `index_modules_generation_id_favorite` ON `modules` (`generation_id`, `favorite`)",
        "CREATE INDEX IF NOT EXISTS `index_modules_generation_id_archived` ON `modules` (`generation_id`, `archived`)",
        "CREATE TABLE IF NOT EXISTS `content_blocks` (`generation_id` TEXT NOT NULL, `owner_kind` TEXT NOT NULL, `course_id` TEXT NOT NULL, `owner_id` TEXT NOT NULL, `block_id` TEXT NOT NULL, `type` TEXT NOT NULL, `markdown` TEXT, `highlighted_text_json` TEXT NOT NULL, `tone` TEXT, `title` TEXT, `url` TEXT, `alt` TEXT, `caption` TEXT, `question_id` TEXT, `deck_id` TEXT, `content_json` TEXT, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `owner_kind`, `course_id`, `owner_id`, `block_id`))",
        "CREATE INDEX IF NOT EXISTS `index_content_blocks_generation_id_owner_kind_course_id_owner_id_sort_index` ON `content_blocks` (`generation_id`, `owner_kind`, `course_id`, `owner_id`, `sort_index`)",
        "CREATE INDEX IF NOT EXISTS `index_content_blocks_generation_id_type` ON `content_blocks` (`generation_id`, `type`)",
        "CREATE TABLE IF NOT EXISTS `cheat_sheets` (`generation_id` TEXT NOT NULL, `sheet_id` TEXT NOT NULL, `title` TEXT NOT NULL, `subject` TEXT NOT NULL, `color_token` TEXT, `created_at_ms` INTEGER NOT NULL, `updated_at_ms` INTEGER NOT NULL, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `sheet_id`))",
        "CREATE INDEX IF NOT EXISTS `index_cheat_sheets_generation_id_sort_index` ON `cheat_sheets` (`generation_id`, `sort_index`)",
        "CREATE TABLE IF NOT EXISTS `cheat_sections` (`generation_id` TEXT NOT NULL, `sheet_id` TEXT NOT NULL, `section_id` TEXT NOT NULL, `title` TEXT NOT NULL, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `sheet_id`, `section_id`))",
        "CREATE INDEX IF NOT EXISTS `index_cheat_sections_generation_id_sheet_id_sort_index` ON `cheat_sections` (`generation_id`, `sheet_id`, `sort_index`)",
        "CREATE TABLE IF NOT EXISTS `cheat_points` (`generation_id` TEXT NOT NULL, `sheet_id` TEXT NOT NULL, `section_id` TEXT NOT NULL, `point_id` TEXT NOT NULL, `text` TEXT NOT NULL, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `sheet_id`, `section_id`, `point_id`))",
        "CREATE INDEX IF NOT EXISTS `index_cheat_points_generation_id_sheet_id_section_id_sort_index` ON `cheat_points` (`generation_id`, `sheet_id`, `section_id`, `sort_index`)",
        "CREATE TABLE IF NOT EXISTS `course_progress` (`generation_id` TEXT NOT NULL, `course_id` TEXT NOT NULL, `started_at_ms` INTEGER NOT NULL, `last_studied_at_ms` INTEGER, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `course_id`))",
        "CREATE TABLE IF NOT EXISTS `lesson_progress` (`generation_id` TEXT NOT NULL, `course_id` TEXT NOT NULL, `lesson_id` TEXT NOT NULL, `status` TEXT NOT NULL, `opened_at_ms` INTEGER, `completed_at_ms` INTEGER, `read_fraction` REAL, `notes` TEXT, `bookmarks_json` TEXT NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `course_id`, `lesson_id`))",
        "CREATE INDEX IF NOT EXISTS `index_lesson_progress_generation_id_course_id_status` ON `lesson_progress` (`generation_id`, `course_id`, `status`)",
        "CREATE TABLE IF NOT EXISTS `module_progress` (`generation_id` TEXT NOT NULL, `module_id` TEXT NOT NULL, `status` TEXT NOT NULL, `opened_at_ms` INTEGER NOT NULL, `completed_at_ms` INTEGER, `read_fraction` REAL, `notes` TEXT, `bookmarks_json` TEXT NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `module_id`))",
        "CREATE TABLE IF NOT EXISTS `checkpoint_question_stats` (`generation_id` TEXT NOT NULL, `owner_kind` TEXT NOT NULL, `owner_id` TEXT NOT NULL, `question_id` TEXT NOT NULL, `attempts` INTEGER NOT NULL, `correct` INTEGER NOT NULL, `last_answered_at_ms` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `owner_kind`, `owner_id`, `question_id`))",
        "CREATE TABLE IF NOT EXISTS `assessment_results` (`generation_id` TEXT NOT NULL, `course_id` TEXT NOT NULL, `assessment_id` TEXT NOT NULL, `result_id` TEXT NOT NULL, `created_at_ms` INTEGER NOT NULL, `score` REAL NOT NULL, `total` REAL NOT NULL, `percentage` REAL NOT NULL, `passed` INTEGER NOT NULL, `duration_ms` INTEGER NOT NULL, `sort_index` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `course_id`, `assessment_id`, `result_id`))",
        "CREATE INDEX IF NOT EXISTS `index_assessment_results_generation_id_course_id_assessment_id_sort_index` ON `assessment_results` (`generation_id`, `course_id`, `assessment_id`, `sort_index`)",
        "CREATE TABLE IF NOT EXISTS `checkpoint_srs` (`generation_id` TEXT NOT NULL, `course_id` TEXT NOT NULL, `lesson_id` TEXT NOT NULL, `question_id` TEXT NOT NULL, `ease` REAL NOT NULL, `interval_days` REAL NOT NULL, `due_at_ms` INTEGER NOT NULL, `reps` INTEGER NOT NULL, `lapses` INTEGER NOT NULL, `last_reviewed_at_ms` INTEGER NOT NULL, `streak` INTEGER NOT NULL, `payload_json` TEXT, PRIMARY KEY(`generation_id`, `course_id`, `lesson_id`, `question_id`))",
        "CREATE INDEX IF NOT EXISTS `index_checkpoint_srs_generation_id_due_at_ms` ON `checkpoint_srs` (`generation_id`, `due_at_ms`)",
    )

    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_2_3_STATEMENTS.forEach { db.execSQL(it) }
        }
    }

    /** v3 -> v4 statements, exposed for host migration tests. Additive. */
    val MIGRATION_3_4_STATEMENTS: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `study_sitting_snapshot` (`profile` TEXT NOT NULL, `snapshot` TEXT NOT NULL, `updated_at_ms` INTEGER NOT NULL, PRIMARY KEY(`profile`))",
        "CREATE TABLE IF NOT EXISTS `exam_attempt` (`session_id` TEXT NOT NULL, `profile` TEXT NOT NULL, `deck_ids_json` TEXT NOT NULL, `total` INTEGER NOT NULL, `correct` INTEGER NOT NULL, `accuracy_percent` REAL NOT NULL, `passed` INTEGER NOT NULL, `duration_ms` INTEGER NOT NULL, `finished_at_ms` INTEGER NOT NULL, PRIMARY KEY(`session_id`))",
        "CREATE INDEX IF NOT EXISTS `index_exam_attempt_profile_finished_at_ms` ON `exam_attempt` (`profile`, `finished_at_ms`)",
        "CREATE TABLE IF NOT EXISTS `learning_path` (`profile` TEXT NOT NULL, `path_id` TEXT NOT NULL, `deck_id` TEXT NOT NULL, `title` TEXT NOT NULL, `nodes_json` TEXT NOT NULL, `updated_at_ms` INTEGER NOT NULL, PRIMARY KEY(`profile`, `path_id`))",
        "CREATE TABLE IF NOT EXISTS `achievement_unlock` (`profile` TEXT NOT NULL, `achievement_id` TEXT NOT NULL, `unlocked_at_ms` INTEGER NOT NULL, PRIMARY KEY(`profile`, `achievement_id`))",
        "CREATE TABLE IF NOT EXISTS `focus_block` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `profile` TEXT NOT NULL, `work_ms` INTEGER NOT NULL, `finished_at_ms` INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_focus_block_profile_finished_at_ms` ON `focus_block` (`profile`, `finished_at_ms`)",
    )

    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_3_4_STATEMENTS.forEach { db.execSQL(it) }
        }
    }

    /**
     * v4 -> v5 statements, exposed for host migration tests.
     * exam_attempt is rebuilt for the composite PK (rows copied,
     * none dropped: v4 session ids were globally unique, so the
     * copy cannot collide); the rest is additive.
     */
    val MIGRATION_4_5_STATEMENTS: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `exam_attempt_new` (`session_id` TEXT NOT NULL, `profile` TEXT NOT NULL, `deck_ids_json` TEXT NOT NULL, `total` INTEGER NOT NULL, `correct` INTEGER NOT NULL, `accuracy_percent` REAL NOT NULL, `passed` INTEGER NOT NULL, `duration_ms` INTEGER NOT NULL, `finished_at_ms` INTEGER NOT NULL, PRIMARY KEY(`profile`, `session_id`))",
        "INSERT INTO `exam_attempt_new` (`session_id`, `profile`, `deck_ids_json`, `total`, `correct`, `accuracy_percent`, `passed`, `duration_ms`, `finished_at_ms`) SELECT `session_id`, `profile`, `deck_ids_json`, `total`, `correct`, `accuracy_percent`, `passed`, `duration_ms`, `finished_at_ms` FROM `exam_attempt`",
        "DROP TABLE `exam_attempt`",
        "ALTER TABLE `exam_attempt_new` RENAME TO `exam_attempt`",
        "CREATE INDEX IF NOT EXISTS `index_exam_attempt_profile_finished_at_ms` ON `exam_attempt` (`profile`, `finished_at_ms`)",
        "ALTER TABLE `focus_block` ADD COLUMN `block_id` TEXT",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_focus_block_profile_block_id` ON `focus_block` (`profile`, `block_id`)",
        "CREATE TABLE IF NOT EXISTS `backup_recovery_snapshot` (`profile` TEXT NOT NULL, `generation_id` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `created_at_ms` INTEGER NOT NULL, PRIMARY KEY(`profile`, `generation_id`))",
    )

    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_4_5_STATEMENTS.forEach { db.execSQL(it) }
        }
    }

    /** v5 -> v6 statements, exposed for host migration tests. Additive. */
    val MIGRATION_5_6_STATEMENTS: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `proper_exam` (`profile` TEXT NOT NULL, `exam_id` TEXT NOT NULL, `title` TEXT NOT NULL, `subject` TEXT NOT NULL, `payload_json` TEXT NOT NULL, `fingerprint` TEXT NOT NULL, `archived` INTEGER NOT NULL, `favorite` INTEGER NOT NULL, `updated_at_ms` INTEGER NOT NULL, PRIMARY KEY(`profile`, `exam_id`))",
        "CREATE INDEX IF NOT EXISTS `index_proper_exam_profile_updated_at_ms` ON `proper_exam` (`profile`, `updated_at_ms`)",
        "CREATE TABLE IF NOT EXISTS `proper_exam_attempt` (`profile` TEXT NOT NULL, `attempt_id` TEXT NOT NULL, `exam_id` TEXT NOT NULL, `fingerprint` TEXT, `payload_json` TEXT NOT NULL, `percentage` REAL NOT NULL, `passed` INTEGER NOT NULL, `submitted_at_ms` INTEGER NOT NULL, PRIMARY KEY(`profile`, `attempt_id`))",
        "CREATE INDEX IF NOT EXISTS `index_proper_exam_attempt_profile_exam_id_submitted_at_ms` ON `proper_exam_attempt` (`profile`, `exam_id`, `submitted_at_ms`)",
    )

    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_5_6_STATEMENTS.forEach { db.execSQL(it) }
        }
    }

    /**
     * v6 -> v7 statements, exposed for host migration tests.
     * Additive: create the P3 shadow table only. No existing row
     * is read, rewritten, or dropped; shadow rows for pre-v7
     * generations are derived lazily on the next preserved-blob
     * write or generation copy (see Daos.kt seam).
     */
    val MIGRATION_6_7_STATEMENTS: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `preserved_exam_question_shadows` (`generation_id` TEXT NOT NULL, `entry_index` INTEGER NOT NULL, `container_kind` TEXT, `container_id` TEXT, `question_id` TEXT, `wire_type` TEXT, `authored_position` INTEGER, `raw_entry_json` TEXT NOT NULL, PRIMARY KEY(`generation_id`, `entry_index`))",
        "CREATE INDEX IF NOT EXISTS `index_preserved_exam_question_shadows_generation_id_container_kind_container_id` ON `preserved_exam_question_shadows` (`generation_id`, `container_kind`, `container_id`)",
        "CREATE INDEX IF NOT EXISTS `index_preserved_exam_question_shadows_generation_id_question_id` ON `preserved_exam_question_shadows` (`generation_id`, `question_id`)",
    )

    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_6_7_STATEMENTS.forEach { db.execSQL(it) }
        }
    }

    /**
     * v7 -> v8 statements, exposed for host migration tests.
     * Additive: create the preserved-blob quarantine table
     * only. No existing row is read, rewritten, or dropped;
     * quarantine rows for pre-v8 generations are derived
     * lazily at the blob-write/copy/read/sweep seams (see
     * Daos.kt), exactly like v7 shadow rows.
     */
    val MIGRATION_7_8_STATEMENTS: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `preserved_blob_quarantine` (`generation_id` TEXT NOT NULL, `blob_json` TEXT NOT NULL, `reason` TEXT NOT NULL, PRIMARY KEY(`generation_id`))",
    )

    val MIGRATION_7_8: Migration = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_7_8_STATEMENTS.forEach { db.execSQL(it) }
        }
    }

    /**
     * v8 -> v9 statements, exposed for host migration tests.
     * Additive: create the preserved-blob presence marker
     * table only. No existing row is read, rewritten, or
     * dropped; marker rows for pre-v9 generations are
     * derived lazily at the blob-write/copy/read/sweep
     * seams (see Daos.kt), exactly like v7 shadow rows.
     */
    val MIGRATION_8_9_STATEMENTS: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `preserved_blob_presence` (`generation_id` TEXT NOT NULL, PRIMARY KEY(`generation_id`))",
    )

    val MIGRATION_8_9: Migration = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MIGRATION_8_9_STATEMENTS.forEach { db.execSQL(it) }
        }
    }

    fun create(context: Context, name: String = DATABASE_NAME): KnowlyDatabase =
        Room.databaseBuilder(context.applicationContext, KnowlyDatabase::class.java, name)
            .addMigrations(
                MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
            MIGRATION_7_8, MIGRATION_8_9,
            )
            .build()

    /** In-memory variant for instrumentation tests; never used in production. */
    fun createInMemory(context: Context): KnowlyDatabase =
        Room.inMemoryDatabaseBuilder(
            context.applicationContext,
            KnowlyDatabase::class.java,
        ).addMigrations(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
            MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
            MIGRATION_7_8, MIGRATION_8_9,
        ).build()
}
