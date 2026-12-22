package io.github.frxdwashere.knowly.data.library.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Proper Exams persistence (schema v6; web PR #94/#95). Profile-scoped
 * like the study-systems tables ('LOCAL' | 'DEMO'), outside the
 * generation swap: importing a paper never rewrites the deck library
 * generation. Backup/sync carriage (state v10 `exams`/`examAttempts`)
 * replaces these tables whole on a backup restore — the same
 * whole-library semantics as every other modelled section — inside
 * the restore transaction, with the pre-restore papers captured in
 * the external recovery snapshot.
 *
 * [payloadJson] is the exact web wire shape ([io.github.frxdwashere
 * .knowly.core.contracts.ExamExport]) so a paper round-trips to web
 * unchanged; title/subject/fingerprint columns are query/display
 * projections of that payload, never a second source of truth.
 */
@Entity(
    tableName = "proper_exam",
    primaryKeys = ["profile", "exam_id"],
    indices = [Index(value = ["profile", "updated_at_ms"])],
)
data class ProperExamEntity(
    @ColumnInfo(name = "profile") val profile: String,
    @ColumnInfo(name = "exam_id") val examId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "subject") val subject: String,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    /** Grading-relevant paper fingerprint (web PR #95). */
    @ColumnInfo(name = "fingerprint") val fingerprint: String,
    @ColumnInfo(name = "archived") val archived: Boolean,
    @ColumnInfo(name = "favorite") val favorite: Boolean,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
)

/**
 * One submitted sitting of a Proper Exam. [payloadJson] carries the
 * full attempt (items with given answers and earned marks);
 * [fingerprint] binds it to the paper revision it was marked against
 * (null only for pre-fingerprint attempts, which keep counting toward
 * best score per web PR #95).
 */
@Entity(
    tableName = "proper_exam_attempt",
    primaryKeys = ["profile", "attempt_id"],
    indices = [
        Index(value = ["profile", "exam_id", "submitted_at_ms"]),
    ],
)
data class ProperExamAttemptEntity(
    @ColumnInfo(name = "profile") val profile: String,
    @ColumnInfo(name = "attempt_id") val attemptId: String,
    @ColumnInfo(name = "exam_id") val examId: String,
    @ColumnInfo(name = "fingerprint") val fingerprint: String?,
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "percentage") val percentage: Double,
    @ColumnInfo(name = "passed") val passed: Boolean,
    @ColumnInfo(name = "submitted_at_ms") val submittedAtMs: Long,
)

@Dao
interface ProperExamDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExam(row: ProperExamEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExams(rows: List<ProperExamEntity>)

    @Query(
        "SELECT * FROM proper_exam WHERE profile = :profile " +
            "ORDER BY updated_at_ms DESC, exam_id ASC",
    )
    suspend fun exams(profile: String): List<ProperExamEntity>

    @Query(
        "SELECT * FROM proper_exam WHERE profile = :profile " +
            "AND exam_id = :examId",
    )
    suspend fun exam(profile: String, examId: String): ProperExamEntity?

    @Query(
        "DELETE FROM proper_exam WHERE profile = :profile " +
            "AND exam_id = :examId",
    )
    suspend fun deleteExam(profile: String, examId: String): Int

    /** REPLACE so rubric self-marking updates the same attempt row. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttempt(row: ProperExamAttemptEntity)

    @Query(
        "SELECT * FROM proper_exam_attempt WHERE profile = :profile " +
            "AND exam_id = :examId ORDER BY submitted_at_ms ASC",
    )
    suspend fun attempts(
        profile: String,
        examId: String,
    ): List<ProperExamAttemptEntity>

    @Query(
        "SELECT * FROM proper_exam_attempt WHERE profile = :profile " +
            "ORDER BY submitted_at_ms ASC",
    )
    suspend fun allAttempts(profile: String): List<ProperExamAttemptEntity>

    @Query(
        "DELETE FROM proper_exam_attempt WHERE profile = :profile " +
            "AND exam_id = :examId",
    )
    suspend fun deleteAttemptsForExam(profile: String, examId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttempts(rows: List<ProperExamAttemptEntity>)

    /** Whole-profile clear for backup restore replace (same txn). */
    @Query("DELETE FROM proper_exam WHERE profile = :profile")
    suspend fun deleteAllExams(profile: String)

    @Query("DELETE FROM proper_exam_attempt WHERE profile = :profile")
    suspend fun deleteAllAttempts(profile: String)
}
