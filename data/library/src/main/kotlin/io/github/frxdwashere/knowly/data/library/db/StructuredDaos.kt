package io.github.frxdwashere.knowly.data.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Structured-content DAO (schema v3). Every query is generation-scoped.
 * Bulk inserts ABORT on duplicate ids so a candidate build fails whole.
 * Progress/checkpoint writes REPLACE single rows (reader state updates).
 */
@Dao
interface StructuredDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCourses(rows: List<CourseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCourses(rows: List<CourseEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCourseSources(rows: List<CourseSourceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCourseSources(rows: List<CourseSourceEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCourseModules(rows: List<CourseModuleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCourseModules(rows: List<CourseModuleEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLessons(rows: List<LessonEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLessons(rows: List<LessonEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAssessments(rows: List<AssessmentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssessments(rows: List<AssessmentEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertModules(rows: List<ModuleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModules(rows: List<ModuleEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertContentBlocks(rows: List<ContentBlockEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContentBlocks(rows: List<ContentBlockEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCheatSheets(rows: List<CheatSheetEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheatSheets(rows: List<CheatSheetEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCheatSections(rows: List<CheatSectionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheatSections(rows: List<CheatSectionEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCheatPoints(rows: List<CheatPointEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheatPoints(rows: List<CheatPointEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCourseProgress(rows: List<CourseProgressEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCourseProgress(rows: List<CourseProgressEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLessonProgress(rows: List<LessonProgressEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLessonProgress(rows: List<LessonProgressEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertModuleProgress(rows: List<ModuleProgressEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModuleProgress(rows: List<ModuleProgressEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCheckpointQuestionStats(rows: List<CheckpointQuestionStatEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckpointQuestionStats(rows: List<CheckpointQuestionStatEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAssessmentResults(rows: List<AssessmentResultEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAssessmentResults(rows: List<AssessmentResultEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCheckpointSrs(rows: List<CheckpointSrsEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckpointSrs(rows: List<CheckpointSrsEntity>)


    // ------------------------------------------------------------ courses
    @Query("SELECT * FROM courses WHERE generation_id = :generationId ORDER BY sort_index ASC, title ASC")
    suspend fun courses(generationId: String): List<CourseEntity>

    @Query("SELECT * FROM courses WHERE generation_id = :generationId ORDER BY sort_index ASC, title ASC")
    fun observeCourses(generationId: String): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun course(generationId: String, courseId: String): CourseEntity?

    @Query("SELECT course_id FROM courses WHERE generation_id = :generationId")
    suspend fun courseIds(generationId: String): List<String>

    @Query("SELECT * FROM course_sources WHERE generation_id = :generationId ORDER BY course_id ASC, sort_index ASC")
    suspend fun courseSources(generationId: String): List<CourseSourceEntity>

    @Query("SELECT * FROM course_modules WHERE generation_id = :generationId ORDER BY course_id ASC, sort_index ASC")
    suspend fun courseModules(generationId: String): List<CourseModuleEntity>

    @Query("SELECT * FROM lessons WHERE generation_id = :generationId ORDER BY course_id ASC, sort_index ASC")
    suspend fun lessons(generationId: String): List<LessonEntity>

    @Query("SELECT * FROM assessments WHERE generation_id = :generationId ORDER BY course_id ASC, sort_index ASC")
    suspend fun assessments(generationId: String): List<AssessmentEntity>

    @Query("SELECT * FROM lessons WHERE generation_id = :generationId AND lesson_id = :lessonId LIMIT 1")
    suspend fun lesson(generationId: String, lessonId: String): LessonEntity?

    @Query("SELECT * FROM assessments WHERE generation_id = :generationId AND assessment_id = :assessmentId LIMIT 1")
    suspend fun assessment(generationId: String, assessmentId: String): AssessmentEntity?

    // ------------------------------------------------------------ modules
    @Query("SELECT * FROM modules WHERE generation_id = :generationId ORDER BY sort_index ASC, title ASC")
    suspend fun modules(generationId: String): List<ModuleEntity>

    @Query("SELECT * FROM modules WHERE generation_id = :generationId ORDER BY sort_index ASC, title ASC")
    fun observeModules(generationId: String): Flow<List<ModuleEntity>>

    @Query("SELECT * FROM modules WHERE generation_id = :generationId AND module_id = :moduleId")
    suspend fun module(generationId: String, moduleId: String): ModuleEntity?

    @Query("SELECT module_id FROM modules WHERE generation_id = :generationId")
    suspend fun moduleIds(generationId: String): List<String>

    // ------------------------------------------------------------ blocks
    @Query("SELECT * FROM content_blocks WHERE generation_id = :generationId ORDER BY owner_kind ASC, course_id ASC, owner_id ASC, sort_index ASC")
    suspend fun blocks(generationId: String): List<ContentBlockEntity>

    @Query(
        "SELECT * FROM content_blocks WHERE generation_id = :generationId " +
            "AND owner_kind = :ownerKind AND course_id = :courseId AND owner_id = :ownerId " +
            "ORDER BY sort_index ASC",
    )
    suspend fun blocksForOwner(
        generationId: String,
        ownerKind: String,
        courseId: String,
        ownerId: String,
    ): List<ContentBlockEntity>

    // ------------------------------------------------------------ cheat sheets
    @Query("SELECT * FROM cheat_sheets WHERE generation_id = :generationId ORDER BY sort_index ASC, title ASC")
    suspend fun cheatSheets(generationId: String): List<CheatSheetEntity>

    @Query("SELECT * FROM cheat_sheets WHERE generation_id = :generationId ORDER BY sort_index ASC, title ASC")
    fun observeCheatSheets(generationId: String): Flow<List<CheatSheetEntity>>

    @Query("SELECT * FROM cheat_sheets WHERE generation_id = :generationId AND sheet_id = :sheetId")
    suspend fun cheatSheet(generationId: String, sheetId: String): CheatSheetEntity?

    @Query("SELECT sheet_id FROM cheat_sheets WHERE generation_id = :generationId")
    suspend fun cheatSheetIds(generationId: String): List<String>

    @Query("SELECT * FROM cheat_sections WHERE generation_id = :generationId ORDER BY sheet_id ASC, sort_index ASC")
    suspend fun cheatSections(generationId: String): List<CheatSectionEntity>

    @Query("SELECT * FROM cheat_points WHERE generation_id = :generationId ORDER BY sheet_id ASC, section_id ASC, sort_index ASC")
    suspend fun cheatPoints(generationId: String): List<CheatPointEntity>

    // ------------------------------------------------------------ progress
    @Query("SELECT * FROM course_progress WHERE generation_id = :generationId")
    suspend fun courseProgress(generationId: String): List<CourseProgressEntity>

    @Query("SELECT * FROM course_progress WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun courseProgressFor(generationId: String, courseId: String): CourseProgressEntity?

    @Query("SELECT * FROM lesson_progress WHERE generation_id = :generationId")
    suspend fun lessonProgress(generationId: String): List<LessonProgressEntity>

    @Query("SELECT * FROM module_progress WHERE generation_id = :generationId")
    suspend fun moduleProgress(generationId: String): List<ModuleProgressEntity>

    @Query("SELECT * FROM module_progress WHERE generation_id = :generationId AND module_id = :moduleId")
    suspend fun moduleProgressFor(generationId: String, moduleId: String): ModuleProgressEntity?

    @Query("SELECT * FROM checkpoint_question_stats WHERE generation_id = :generationId")
    suspend fun questionStats(generationId: String): List<CheckpointQuestionStatEntity>

    @Query("SELECT * FROM assessment_results WHERE generation_id = :generationId ORDER BY course_id ASC, assessment_id ASC, sort_index ASC")
    suspend fun assessmentResults(generationId: String): List<AssessmentResultEntity>

    @Query("SELECT * FROM checkpoint_srs WHERE generation_id = :generationId")
    suspend fun checkpointSrs(generationId: String): List<CheckpointSrsEntity>

    @Query(
        "SELECT * FROM checkpoint_srs WHERE generation_id = :generationId " +
            "AND due_at_ms <= :nowMs ORDER BY due_at_ms ASC LIMIT :limit",
    )
    suspend fun dueCheckpointSrs(
        generationId: String,
        nowMs: Long,
        limit: Int,
    ): List<CheckpointSrsEntity>

    @Query("SELECT COUNT(*) FROM courses WHERE generation_id = :generationId")
    suspend fun courseCount(generationId: String): Int

    @Query("SELECT COUNT(*) FROM modules WHERE generation_id = :generationId")
    suspend fun moduleCount(generationId: String): Int

    @Query("SELECT COUNT(*) FROM cheat_sheets WHERE generation_id = :generationId")
    suspend fun cheatSheetCount(generationId: String): Int

    // ---------------------------------------------- replace-one deletes
    // Content rows only: progress/stats/results/SRS for the same id are
    // preserved across a re-import replace (study state survives).
    @Query("DELETE FROM courses WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun deleteCourse(generationId: String, courseId: String)

    @Query("DELETE FROM course_sources WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun deleteCourseSources(generationId: String, courseId: String)

    @Query("DELETE FROM course_modules WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun deleteCourseModules(generationId: String, courseId: String)

    @Query("DELETE FROM lessons WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun deleteLessonsForCourse(generationId: String, courseId: String)

    @Query("DELETE FROM assessments WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun deleteAssessmentsForCourse(generationId: String, courseId: String)

    @Query(
        "DELETE FROM content_blocks WHERE generation_id = :generationId " +
            "AND owner_kind = 'lesson' AND course_id = :courseId",
    )
    suspend fun deleteLessonBlocksForCourse(generationId: String, courseId: String)

    @Query(
        "DELETE FROM questions WHERE generation_id = :generationId " +
            "AND course_id = :courseId AND owner_kind IN ('lesson', 'assessment')",
    )
    suspend fun deleteCourseQuestions(generationId: String, courseId: String)

    @Query("DELETE FROM modules WHERE generation_id = :generationId AND module_id = :moduleId")
    suspend fun deleteModule(generationId: String, moduleId: String)

    @Query(
        "DELETE FROM content_blocks WHERE generation_id = :generationId " +
            "AND owner_kind = 'module' AND owner_id = :moduleId",
    )
    suspend fun deleteModuleBlocks(generationId: String, moduleId: String)

    @Query(
        "DELETE FROM questions WHERE generation_id = :generationId " +
            "AND owner_kind = 'module' AND owner_id = :moduleId",
    )
    suspend fun deleteModuleQuestions(generationId: String, moduleId: String)

    @Query("DELETE FROM cheat_sheets WHERE generation_id = :generationId AND sheet_id = :sheetId")
    suspend fun deleteCheatSheet(generationId: String, sheetId: String)

    @Query("DELETE FROM cheat_sections WHERE generation_id = :generationId AND sheet_id = :sheetId")
    suspend fun deleteCheatSections(generationId: String, sheetId: String)

    @Query("DELETE FROM cheat_points WHERE generation_id = :generationId AND sheet_id = :sheetId")
    suspend fun deleteCheatPoints(generationId: String, sheetId: String)

    @Query("DELETE FROM course_progress WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun deleteCourseProgress(generationId: String, courseId: String)

    @Query("DELETE FROM lesson_progress WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun deleteLessonProgressForCourse(generationId: String, courseId: String)

    @Query("DELETE FROM checkpoint_question_stats WHERE generation_id = :generationId AND owner_kind = 'course' AND owner_id = :courseId")
    suspend fun deleteCheckpointQuestionStatsForCourse(generationId: String, courseId: String)

    @Query("DELETE FROM checkpoint_question_stats WHERE generation_id = :generationId AND owner_kind = 'module' AND owner_id = :moduleId")
    suspend fun deleteCheckpointQuestionStatsForModule(generationId: String, moduleId: String)

    @Query("DELETE FROM assessment_results WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun deleteAssessmentResultsForCourse(generationId: String, courseId: String)

    @Query("DELETE FROM checkpoint_srs WHERE generation_id = :generationId AND course_id = :courseId")
    suspend fun deleteCheckpointSrsForCourse(generationId: String, courseId: String)

    @Query("DELETE FROM module_progress WHERE generation_id = :generationId AND module_id = :moduleId")
    suspend fun deleteModuleProgress(generationId: String, moduleId: String)


    // ---------------------------------------------- generation copy/prune

    @Query(
        "INSERT INTO courses (generation_id, course_id, title, subject, description, level, color_token, emoji, tags_json, is_stem, needs_equations, needs_graphs, label_ids_json, favorite, objectives_json, estimated_minutes, linked_deck_ids_json, created_at_ms, updated_at_ms, archived, sort_index, payload_json) " +
            "SELECT :toGenerationId, course_id, title, subject, description, level, color_token, emoji, tags_json, is_stem, needs_equations, needs_graphs, label_ids_json, favorite, objectives_json, estimated_minutes, linked_deck_ids_json, created_at_ms, updated_at_ms, archived, sort_index, payload_json FROM courses WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyCourses(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM courses WHERE generation_id = :generationId")
    suspend fun deleteCoursesForGeneration(generationId: String)

    @Query(
        "INSERT INTO course_sources (generation_id, course_id, source_id, title, content, sort_index, payload_json) " +
            "SELECT :toGenerationId, course_id, source_id, title, content, sort_index, payload_json FROM course_sources WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyCourseSources(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM course_sources WHERE generation_id = :generationId")
    suspend fun deleteCourseSourcesForGeneration(generationId: String)

    @Query(
        "INSERT INTO course_modules (generation_id, course_id, course_module_id, title, summary, objectives_json, linked_deck_ids_json, sort_index, payload_json) " +
            "SELECT :toGenerationId, course_id, course_module_id, title, summary, objectives_json, linked_deck_ids_json, sort_index, payload_json FROM course_modules WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyCourseModules(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM course_modules WHERE generation_id = :generationId")
    suspend fun deleteCourseModulesForGeneration(generationId: String)

    @Query(
        "INSERT INTO lessons (generation_id, course_id, course_module_id, lesson_id, title, summary, objectives_json, estimated_minutes, linked_deck_ids_json, sort_index, payload_json) " +
            "SELECT :toGenerationId, course_id, course_module_id, lesson_id, title, summary, objectives_json, estimated_minutes, linked_deck_ids_json, sort_index, payload_json FROM lessons WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyLessons(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM lessons WHERE generation_id = :generationId")
    suspend fun deleteLessonsForGeneration(generationId: String)

    @Query(
        "INSERT INTO assessments (generation_id, course_id, assessment_id, owner_kind, course_module_id, title, passing_score, time_limit_minutes, sort_index, payload_json) " +
            "SELECT :toGenerationId, course_id, assessment_id, owner_kind, course_module_id, title, passing_score, time_limit_minutes, sort_index, payload_json FROM assessments WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyAssessments(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM assessments WHERE generation_id = :generationId")
    suspend fun deleteAssessmentsForGeneration(generationId: String)

    @Query(
        "INSERT INTO modules (generation_id, module_id, title, subject, description, color_token, emoji, tags_json, is_stem, needs_equations, needs_graphs, objectives_json, linked_deck_ids_json, estimated_minutes, difficulty, notes, notebook_id, label_ids_json, favorite, created_at_ms, updated_at_ms, archived, sort_index, payload_json) " +
            "SELECT :toGenerationId, module_id, title, subject, description, color_token, emoji, tags_json, is_stem, needs_equations, needs_graphs, objectives_json, linked_deck_ids_json, estimated_minutes, difficulty, notes, notebook_id, label_ids_json, favorite, created_at_ms, updated_at_ms, archived, sort_index, payload_json FROM modules WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyModules(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM modules WHERE generation_id = :generationId")
    suspend fun deleteModulesForGeneration(generationId: String)

    @Query(
        "INSERT INTO content_blocks (generation_id, owner_kind, course_id, owner_id, block_id, type, markdown, highlighted_text_json, tone, title, url, alt, caption, question_id, deck_id, content_json, sort_index, payload_json) " +
            "SELECT :toGenerationId, owner_kind, course_id, owner_id, block_id, type, markdown, highlighted_text_json, tone, title, url, alt, caption, question_id, deck_id, content_json, sort_index, payload_json FROM content_blocks WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyContentBlocks(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM content_blocks WHERE generation_id = :generationId")
    suspend fun deleteContentBlocksForGeneration(generationId: String)

    @Query(
        "INSERT INTO cheat_sheets (generation_id, sheet_id, title, subject, color_token, created_at_ms, updated_at_ms, sort_index, payload_json) " +
            "SELECT :toGenerationId, sheet_id, title, subject, color_token, created_at_ms, updated_at_ms, sort_index, payload_json FROM cheat_sheets WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyCheatSheets(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM cheat_sheets WHERE generation_id = :generationId")
    suspend fun deleteCheatSheetsForGeneration(generationId: String)

    @Query(
        "INSERT INTO cheat_sections (generation_id, sheet_id, section_id, title, sort_index, payload_json) " +
            "SELECT :toGenerationId, sheet_id, section_id, title, sort_index, payload_json FROM cheat_sections WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyCheatSections(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM cheat_sections WHERE generation_id = :generationId")
    suspend fun deleteCheatSectionsForGeneration(generationId: String)

    @Query(
        "INSERT INTO cheat_points (generation_id, sheet_id, section_id, point_id, text, sort_index, payload_json) " +
            "SELECT :toGenerationId, sheet_id, section_id, point_id, text, sort_index, payload_json FROM cheat_points WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyCheatPoints(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM cheat_points WHERE generation_id = :generationId")
    suspend fun deleteCheatPointsForGeneration(generationId: String)

    @Query(
        "INSERT INTO course_progress (generation_id, course_id, started_at_ms, last_studied_at_ms, payload_json) " +
            "SELECT :toGenerationId, course_id, started_at_ms, last_studied_at_ms, payload_json FROM course_progress WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyCourseProgress(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM course_progress WHERE generation_id = :generationId")
    suspend fun deleteCourseProgressForGeneration(generationId: String)

    @Query(
        "INSERT INTO lesson_progress (generation_id, course_id, lesson_id, status, opened_at_ms, completed_at_ms, read_fraction, notes, bookmarks_json, payload_json) " +
            "SELECT :toGenerationId, course_id, lesson_id, status, opened_at_ms, completed_at_ms, read_fraction, notes, bookmarks_json, payload_json FROM lesson_progress WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyLessonProgress(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM lesson_progress WHERE generation_id = :generationId")
    suspend fun deleteLessonProgressForGeneration(generationId: String)

    @Query(
        "INSERT INTO module_progress (generation_id, module_id, status, opened_at_ms, completed_at_ms, read_fraction, notes, bookmarks_json, payload_json) " +
            "SELECT :toGenerationId, module_id, status, opened_at_ms, completed_at_ms, read_fraction, notes, bookmarks_json, payload_json FROM module_progress WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyModuleProgress(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM module_progress WHERE generation_id = :generationId")
    suspend fun deleteModuleProgressForGeneration(generationId: String)

    @Query(
        "INSERT INTO checkpoint_question_stats (generation_id, owner_kind, owner_id, question_id, attempts, correct, last_answered_at_ms, payload_json) " +
            "SELECT :toGenerationId, owner_kind, owner_id, question_id, attempts, correct, last_answered_at_ms, payload_json FROM checkpoint_question_stats WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyCheckpointQuestionStats(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM checkpoint_question_stats WHERE generation_id = :generationId")
    suspend fun deleteCheckpointQuestionStatsForGeneration(generationId: String)

    @Query(
        "INSERT INTO assessment_results (generation_id, course_id, assessment_id, result_id, created_at_ms, score, total, percentage, passed, duration_ms, sort_index, payload_json) " +
            "SELECT :toGenerationId, course_id, assessment_id, result_id, created_at_ms, score, total, percentage, passed, duration_ms, sort_index, payload_json FROM assessment_results WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyAssessmentResults(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM assessment_results WHERE generation_id = :generationId")
    suspend fun deleteAssessmentResultsForGeneration(generationId: String)

    @Query(
        "INSERT INTO checkpoint_srs (generation_id, course_id, lesson_id, question_id, ease, interval_days, due_at_ms, reps, lapses, last_reviewed_at_ms, streak, payload_json) " +
            "SELECT :toGenerationId, course_id, lesson_id, question_id, ease, interval_days, due_at_ms, reps, lapses, last_reviewed_at_ms, streak, payload_json FROM checkpoint_srs WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyCheckpointSrs(fromGenerationId: String, toGenerationId: String)

    @Query("DELETE FROM checkpoint_srs WHERE generation_id = :generationId")
    suspend fun deleteCheckpointSrsForGeneration(generationId: String)

}
