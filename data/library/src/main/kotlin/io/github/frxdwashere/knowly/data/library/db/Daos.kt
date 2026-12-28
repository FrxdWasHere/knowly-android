package io.github.frxdwashere.knowly.data.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.github.frxdwashere.knowly.data.library.backup.PRESERVED_BLOB_KEY
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobDropBlocker
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobDropBlockerKind
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobDropGateRun
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobDropResult
import io.github.frxdwashere.knowly.data.library.backup.preservedBlobDropPlan
import io.github.frxdwashere.knowly.data.library.backup.PreservedPoolState
import io.github.frxdwashere.knowly.data.library.backup.PreservedShadowBackfillReport
import io.github.frxdwashere.knowly.data.library.backup.preservedBlobJsonFromShadowRows
import io.github.frxdwashere.knowly.data.library.backup.preservedBlobPresenceForCopy
import io.github.frxdwashere.knowly.data.library.backup.preservedBlobPresenceRewrite
import io.github.frxdwashere.knowly.data.library.backup.preservedBlobQuarantineForCopy
import io.github.frxdwashere.knowly.data.library.backup.preservedBlobQuarantineRewrite
import io.github.frxdwashere.knowly.data.library.backup.preservedPoolStateForWrite as resolvePreservedPoolStateForWrite
import io.github.frxdwashere.knowly.data.library.backup.preservedPoolWritePlan
import io.github.frxdwashere.knowly.data.library.backup.preservedShadowBackfillPlan
import io.github.frxdwashere.knowly.data.library.backup.preservedShadowRowsForCopy
import io.github.frxdwashere.knowly.data.library.backup.preservedShadowRewrite
import io.github.frxdwashere.knowly.data.library.backup.verifyPreservedBlobDropGate
import kotlinx.coroutines.flow.Flow

/**
 * DAOs for schema v1. Every content query is generation-scoped; callers pass
 * the active generation id from [ProfilePointerEntity] (repository does this
 * once), so candidate/previous generations are never read by features.
 * Bulk inserts during a candidate build use ABORT: a duplicate id must fail
 * the whole transaction, leaving the prior generation intact.
 */

@Dao
interface ProfileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: ProfileEntity)

    @Query("SELECT * FROM profiles ORDER BY is_demo ASC, display_name ASC")
    fun observeProfiles(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles WHERE profile_id = :profileId")
    suspend fun profile(profileId: String): ProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPointer(pointer: ProfilePointerEntity)

    @Query("SELECT * FROM profile_pointers WHERE profile_id = :profileId")
    fun observePointer(profileId: String): Flow<ProfilePointerEntity?>

    @Query("SELECT * FROM profile_pointers WHERE profile_id = :profileId")
    suspend fun pointer(profileId: String): ProfilePointerEntity?

    /** Increment the library version after a mutating write (C2). */
    @Query(
        "UPDATE profile_pointers SET library_version = library_version + 1, " +
            "updated_at_ms = :nowMs WHERE profile_id = :profileId",
    )
    suspend fun bumpLibraryVersion(profileId: String, nowMs: Long)
}

@Dao
interface GenerationDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertGeneration(generation: GenerationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGeneration(generation: GenerationEntity)

    @Query("SELECT * FROM generations WHERE generation_id = :generationId")
    suspend fun generation(generationId: String): GenerationEntity?

    @Query(
        "SELECT * FROM generations WHERE profile_id = :profileId " +
            "ORDER BY created_at_ms DESC",
    )
    suspend fun generationsForProfile(profileId: String): List<GenerationEntity>

    @Query(
        "SELECT * FROM generations WHERE profile_id = :profileId " +
            "ORDER BY created_at_ms DESC",
    )
    fun observeGenerations(profileId: String): Flow<List<GenerationEntity>>

    @Query(
        "UPDATE generations SET state = :state, validated_at_ms = :validatedAtMs, " +
            "deck_count = :deckCount, question_count = :questionCount " +
            "WHERE generation_id = :generationId",
    )
    suspend fun updateGenerationState(
        generationId: String,
        state: String,
        validatedAtMs: Long?,
        deckCount: Int,
        questionCount: Int,
    )

    @Query("UPDATE generations SET state = :state WHERE generation_id = :generationId")
    suspend fun setGenerationState(generationId: String, state: String)

    @Query(
        "UPDATE generations SET pinned = :pinned " +
            "WHERE generation_id = :generationId AND profile_id = :profileId",
    )
    suspend fun setGenerationPinned(profileId: String, generationId: String, pinned: Boolean)

    @Query(
        "UPDATE generations SET manifest_json = :manifestJson " +
            "WHERE generation_id = :generationId",
    )
    suspend fun setGenerationManifest(generationId: String, manifestJson: String)

    @Query("SELECT COUNT(*) FROM srs_cards WHERE generation_id = :generationId")
    suspend fun srsCardCount(generationId: String): Int

    @Query("SELECT COUNT(*) FROM session_summaries WHERE generation_id = :generationId")
    suspend fun sessionSummaryCount(generationId: String): Int

    @Query("SELECT COUNT(*) FROM answer_history WHERE generation_id = :generationId")
    suspend fun answerHistoryCount(generationId: String): Int

    // Whole-generation copy for the deck-import recovery snapshot (C1):
    // the candidate generation starts as an exact copy of the active
    // one, deck changes are applied to the copy, and the pointer swap
    // leaves the pre-import generation as PREVIOUS. Search docIds are
    // recomputed length-prefixed so pre-Wave-4 separator docIds cannot
    // collide with new ones inside the copied generation (H1).
    @Query(
        "INSERT INTO decks (generation_id, deck_id, title, subject, description, " +
            "color_token, tags_json, favorite, is_stem, needs_equations, needs_graphs, " +
            "created_at_ms, last_studied_at_ms, sort_index, payload_json) " +
            "SELECT :toGenerationId, deck_id, title, subject, description, color_token, " +
            "tags_json, favorite, is_stem, needs_equations, needs_graphs, created_at_ms, " +
            "last_studied_at_ms, sort_index, payload_json FROM decks " +
            "WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyDecks(fromGenerationId: String, toGenerationId: String)

    @Query(
        "INSERT INTO questions (generation_id, deck_id, question_id, type, difficulty, " +
            "concept, sort_index, prompt_text, answer_text, payload_json, " +
            "owner_kind, owner_id, course_id) " +
            "SELECT :toGenerationId, deck_id, question_id, type, difficulty, concept, " +
            "sort_index, prompt_text, answer_text, payload_json, " +
            "owner_kind, owner_id, course_id FROM questions " +
            "WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyQuestions(fromGenerationId: String, toGenerationId: String)

    @Query(
        "INSERT INTO srs_cards (generation_id, deck_id, question_id, ease, interval_days, " +
            "due_at_ms, reps, lapses, last_reviewed_at_ms, streak, suspended, bookmarked, " +
            "mastered, note, payload_json) " +
            "SELECT :toGenerationId, deck_id, question_id, ease, interval_days, due_at_ms, " +
            "reps, lapses, last_reviewed_at_ms, streak, suspended, bookmarked, mastered, " +
            "note, payload_json FROM srs_cards WHERE generation_id = :fromGenerationId",
    )
    suspend fun copySrsCards(fromGenerationId: String, toGenerationId: String)

    @Query(
        "INSERT INTO progress (generation_id, xp, lifetime_xp, total_answered, " +
            "total_correct, total_incorrect, total_skipped, study_time_ms, streak, " +
            "longest_streak, last_study_day, night_owl, early_bird, perfect_quizzes, " +
            "quizzes_completed, best_accuracy, best_combo, payload_json, updated_at_ms) " +
            "SELECT :toGenerationId, xp, lifetime_xp, total_answered, total_correct, " +
            "total_incorrect, total_skipped, study_time_ms, streak, longest_streak, " +
            "last_study_day, night_owl, early_bird, perfect_quizzes, quizzes_completed, " +
            "best_accuracy, best_combo, payload_json, updated_at_ms FROM progress " +
            "WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyProgress(fromGenerationId: String, toGenerationId: String)

    @Query(
        "INSERT INTO answer_history (generation_id, event_id, deck_id, question_id, " +
            "session_id, answered_at_ms, correct, grade, response_ms, xp_awarded, " +
            "payload_json) " +
            "SELECT :toGenerationId, event_id, deck_id, question_id, session_id, " +
            "answered_at_ms, correct, grade, response_ms, xp_awarded, payload_json " +
            "FROM answer_history WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyAnswerHistory(fromGenerationId: String, toGenerationId: String)

    @Query(
        "INSERT INTO session_summaries (generation_id, session_id, deck_id, mode, " +
            "started_at_ms, ended_at_ms, total, correct, xp_awarded, payload_json) " +
            "SELECT :toGenerationId, session_id, deck_id, mode, started_at_ms, ended_at_ms, " +
            "total, correct, xp_awarded, payload_json FROM session_summaries " +
            "WHERE generation_id = :fromGenerationId",
    )
    suspend fun copySessionSummaries(fromGenerationId: String, toGenerationId: String)

    @Query(
        "INSERT INTO settings (generation_id, settings_json, updated_at_ms) " +
            "SELECT :toGenerationId, settings_json, updated_at_ms FROM settings " +
            "WHERE generation_id = :fromGenerationId",
    )
    suspend fun copySettings(fromGenerationId: String, toGenerationId: String)

    @Query(
        "INSERT INTO opaque_blobs (generation_id, blob_key, blob_json, byte_size, " +
            "updated_at_ms) " +
            "SELECT :toGenerationId, blob_key, blob_json, byte_size, updated_at_ms " +
            "FROM opaque_blobs WHERE generation_id = :fromGenerationId",
    )
    suspend fun copyOpaqueBlobRows(fromGenerationId: String, toGenerationId: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPreservedShadows(
        rows: List<PreservedExamQuestionShadowEntity>,
    )

    @Query(
        "DELETE FROM preserved_exam_question_shadows " +
            "WHERE generation_id = :generationId",
    )
    suspend fun deletePreservedShadows(generationId: String)

    /** P3 shadow rows for one generation, in blob order. */
    @Query(
        "SELECT * FROM preserved_exam_question_shadows " +
            "WHERE generation_id = :generationId ORDER BY entry_index ASC",
    )
    suspend fun preservedShadows(
        generationId: String,
    ): List<PreservedExamQuestionShadowEntity>

    @Query(
        "SELECT blob_json FROM opaque_blobs " +
            "WHERE generation_id = :generationId AND blob_key = :blobKey",
    )
    suspend fun opaqueBlobJson(generationId: String, blobKey: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreservedBlobQuarantine(
        quarantine: PreservedBlobQuarantineEntity,
    )

    @Query(
        "DELETE FROM preserved_blob_quarantine " +
            "WHERE generation_id = :generationId",
    )
    suspend fun deletePreservedBlobQuarantine(generationId: String)

    @Query(
        "SELECT * FROM preserved_blob_quarantine " +
            "WHERE generation_id = :generationId",
    )
    suspend fun preservedBlobQuarantine(
        generationId: String,
    ): PreservedBlobQuarantineEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreservedBlobPresence(
        presence: PreservedBlobPresenceEntity,
    )

    @Query(
        "DELETE FROM preserved_blob_presence " +
            "WHERE generation_id = :generationId",
    )
    suspend fun deletePreservedBlobPresence(generationId: String)

    @Query(
        "SELECT * FROM preserved_blob_presence " +
            "WHERE generation_id = :generationId",
    )
    suspend fun preservedBlobPresence(
        generationId: String,
    ): PreservedBlobPresenceEntity?

    /**
     * Copy blobs plus their P3 shadow rows, quarantine row,
     * and empty-array presence marker.
     * Shadow rows copy row-wise when proven: source rows in
     * exact parity with the copied blob are re-stamped to
     * the target without re-deriving from the blob, and a
     * self-consistent row set beside an absent blob is
     * carried as the pool's only copy (see
     * preservedShadowRowsForCopy). Derivation from the
     * copied blob remains only as the repair for missing or
     * stale rows beside a present blob, so a source
     * generation that predates schema v7 (blob but no
     * shadow rows yet) still self-heals in the candidate
     * generation. Quarantine and marker likewise derive
     * from a copied blob (pre-v8/v9 self-heal) and carry
     * row-wise beside an absent one: beside no blob each
     * may be the only copy of an unrepresentable pool or
     * the only `[]` proof, and an exact generation copy
     * must not lose either (see
     * preservedBlobQuarantineForCopy /
     * preservedBlobPresenceForCopy). The blob itself is
     * still copied and dual-written, not dropped.
     */
    @Transaction
    suspend fun copyOpaqueBlobs(fromGenerationId: String, toGenerationId: String) {
        // Read the source shadow rows, quarantine, and
        // marker before any target write: a same-generation
        // copy must not delete its own rows before deciding
        // what to carry.
        val sourceRows = preservedShadows(fromGenerationId)
        val sourceQuarantine =
            preservedBlobQuarantine(fromGenerationId)
        val sourcePresence =
            preservedBlobPresence(fromGenerationId)
        copyOpaqueBlobRows(fromGenerationId, toGenerationId)
        deletePreservedShadows(toGenerationId)
        val copiedBlobJson =
            opaqueBlobJson(toGenerationId, PRESERVED_BLOB_KEY)
        val rows = preservedShadowRowsForCopy(
            fromGenerationId = fromGenerationId,
            toGenerationId = toGenerationId,
            copiedBlobJson = copiedBlobJson,
            sourceRows = sourceRows,
        )
        if (rows.isNotEmpty()) insertPreservedShadows(rows)
        deletePreservedBlobQuarantine(toGenerationId)
        val quarantine = preservedBlobQuarantineForCopy(
            fromGenerationId = fromGenerationId,
            toGenerationId = toGenerationId,
            copiedBlobJson = copiedBlobJson,
            sourceQuarantine = sourceQuarantine,
        )
        if (quarantine != null) {
            upsertPreservedBlobQuarantine(quarantine)
        }
        deletePreservedBlobPresence(toGenerationId)
        val presence = preservedBlobPresenceForCopy(
            fromGenerationId = fromGenerationId,
            toGenerationId = toGenerationId,
            copiedBlobJson = copiedBlobJson,
            sourcePresence = sourcePresence,
        )
        if (presence != null) {
            upsertPreservedBlobPresence(presence)
        }
    }

    @Query(
        "INSERT INTO search_documents (generation_id, profile_id, doc_id, entity_kind, " +
            "deck_id, question_id, title, subtitle, title_shadow, tags_shadow, " +
            "body_shadow, updated_at_ms) " +
            "SELECT :toGenerationId, profile_id, " +
            "CASE WHEN entity_kind = 'deck' " +
            "THEN 'deck:' || length(deck_id) || ':' || deck_id " +
            "WHEN entity_kind = 'question' " +
            "THEN 'question:' || length(deck_id) || ':' || deck_id || ':' || " +
            "length(question_id) || ':' || question_id " +
            "ELSE doc_id END, " +
            "entity_kind, deck_id, question_id, title, subtitle, title_shadow, " +
            "tags_shadow, body_shadow, updated_at_ms FROM search_documents " +
            "WHERE generation_id = :fromGenerationId",
    )
    suspend fun copySearchDocuments(fromGenerationId: String, toGenerationId: String)

    // Whole-generation prune. Order is irrelevant (no FKs) but kept stable;
    // callers run all of these inside one transaction. Deleting
    // search_documents fires the Room FTS triggers, cleaning search_fts.
    @Query("DELETE FROM search_documents WHERE generation_id = :generationId")
    suspend fun deleteSearchDocuments(generationId: String)

    @Query("DELETE FROM answer_history WHERE generation_id = :generationId")
    suspend fun deleteAnswerHistory(generationId: String)

    @Query("DELETE FROM session_summaries WHERE generation_id = :generationId")
    suspend fun deleteSessionSummaries(generationId: String)

    @Query("DELETE FROM srs_cards WHERE generation_id = :generationId")
    suspend fun deleteSrsCards(generationId: String)

    @Query("DELETE FROM questions WHERE generation_id = :generationId")
    suspend fun deleteQuestions(generationId: String)

    @Query("DELETE FROM decks WHERE generation_id = :generationId")
    suspend fun deleteDecks(generationId: String)

    @Query("DELETE FROM progress WHERE generation_id = :generationId")
    suspend fun deleteProgress(generationId: String)

    @Query("DELETE FROM settings WHERE generation_id = :generationId")
    suspend fun deleteSettings(generationId: String)

    @Query("DELETE FROM opaque_blobs WHERE generation_id = :generationId")
    suspend fun deleteOpaqueBlobRows(generationId: String)

    /**
     * Prune blobs, P3 shadow rows, quarantine, and the
     * presence marker together.
     */
    @Transaction
    suspend fun deleteOpaqueBlobs(generationId: String) {
        deleteOpaqueBlobRows(generationId)
        deletePreservedShadows(generationId)
        deletePreservedBlobQuarantine(generationId)
        deletePreservedBlobPresence(generationId)
    }

    @Query("DELETE FROM generations WHERE generation_id = :generationId")
    suspend fun deleteGenerationRow(generationId: String)
}

/** Library list projection; due = no SRS row yet, or due and not suspended. */
data class DeckSummaryRow(
    val deckId: String,
    val title: String,
    val cardCount: Int,
    val dueCount: Int,
)

/**
 * Aggregate library projection for `observeLibrary`: one row per deck
 * with card/due/new counts computed in SQL, so the shell never loads
 * question/deck/SRS payloads just to render counts. Counting rules
 * mirror the repository contract: suspended cards count as neither
 * due nor new; a flag-only SRS row (never reviewed: reps 0,
 * last-reviewed 0, interval 0 — see `isFlagOnlySrs`) counts as new,
 * as does a question with no SRS row; due is a reviewed,
 * unsuspended card with `due_at_ms <= nowMs`. Exam-grade preserved
 * questions live in an opaque blob, not these tables, so the
 * repository folds those in separately.
 */
data class DeckLibraryRow(
    val deckId: String,
    val title: String,
    val subject: String,
    val description: String?,
    val favorite: Boolean,
    /** Deck payload JSON (labelIds etc.); deck-level fields only. */
    val payloadJson: String? = null,
    val cardCount: Int,
    val dueCount: Int,
    val newCount: Int,
)

/**
 * SRS scheduling state only — no note/payload — for counting
 * exam-grade preserved questions, whose ids are known only after
 * parsing their blob. Matched by (deckId, questionId) in Kotlin.
 */
data class CardStateRow(
    val deckId: String,
    val questionId: String,
    val dueAtMs: Long,
    val reps: Int,
    val lastReviewedAtMs: Long,
    val intervalDays: Double,
    val suspended: Boolean,
)

@Dao
interface DeckDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDecks(decks: List<DeckEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDeck(deck: DeckEntity)

    @Query(
        "SELECT d.deck_id AS deckId, d.title AS title, " +
            "COUNT(DISTINCT q.question_id) AS cardCount, " +
            "COALESCE(SUM(CASE WHEN q.question_id IS NOT NULL " +
            "AND (s.question_id IS NULL OR s.due_at_ms <= :nowMs) " +
            "AND COALESCE(s.suspended, 0) = 0 THEN 1 ELSE 0 END), 0) AS dueCount " +
            "FROM decks AS d " +
            "LEFT JOIN questions AS q " +
            "ON q.generation_id = d.generation_id AND q.deck_id = d.deck_id " +
            "AND q.owner_kind = 'deck' " +
            "LEFT JOIN srs_cards AS s " +
            "ON s.generation_id = q.generation_id AND s.deck_id = q.deck_id " +
            "AND s.question_id = q.question_id " +
            "WHERE d.generation_id = :generationId " +
            "GROUP BY d.deck_id, d.title, d.sort_index " +
            "ORDER BY d.sort_index ASC, d.title ASC",
    )
    suspend fun deckSummaries(generationId: String, nowMs: Long): List<DeckSummaryRow>

    @Query(
        "SELECT d.deck_id AS deckId, d.title AS title, " +
            "COUNT(DISTINCT q.question_id) AS cardCount, " +
            "COALESCE(SUM(CASE WHEN q.question_id IS NOT NULL " +
            "AND (s.question_id IS NULL OR s.due_at_ms <= :nowMs) " +
            "AND COALESCE(s.suspended, 0) = 0 THEN 1 ELSE 0 END), 0) AS dueCount " +
            "FROM decks AS d " +
            "LEFT JOIN questions AS q " +
            "ON q.generation_id = d.generation_id AND q.deck_id = d.deck_id " +
            "AND q.owner_kind = 'deck' " +
            "LEFT JOIN srs_cards AS s " +
            "ON s.generation_id = q.generation_id AND s.deck_id = q.deck_id " +
            "AND s.question_id = q.question_id " +
            "WHERE d.generation_id = :generationId " +
            "GROUP BY d.deck_id, d.title, d.sort_index " +
            "ORDER BY d.sort_index ASC, d.title ASC",
    )
    fun observeDeckSummaries(generationId: String, nowMs: Long): Flow<List<DeckSummaryRow>>

    /**
     * [DeckLibraryRow] aggregate for one generation; see that type
     * for the counting rules. Suspend (not Flow) so the caller
     * passes a fresh `nowMs` on every invalidation instead of
     * baking the subscription time into due counts. The SRS join
     * is 1:1 at most (composite PK), so COUNT cannot fan out.
     * Questions whose deck row is missing are in no row here; the
     * caller adds them to the library total via
     * [QuestionDao.questionCount], matching prior behaviour.
     */
    @Query(
        "SELECT d.deck_id AS deckId, d.title AS title, " +
            "d.subject AS subject, d.description AS description, " +
            "d.favorite AS favorite, d.payload_json AS payloadJson, " +
            "COUNT(q.question_id) AS cardCount, " +
            "COALESCE(SUM(CASE WHEN q.question_id IS NOT NULL " +
            "AND s.question_id IS NOT NULL AND s.suspended = 0 " +
            "AND NOT (s.reps = 0 AND s.last_reviewed_at_ms = 0 " +
            "AND s.interval_days = 0) " +
            "AND s.due_at_ms <= :nowMs THEN 1 ELSE 0 END), 0) AS dueCount, " +
            "COALESCE(SUM(CASE WHEN q.question_id IS NOT NULL " +
            "AND COALESCE(s.suspended, 0) = 0 " +
            "AND (s.question_id IS NULL OR (s.reps = 0 " +
            "AND s.last_reviewed_at_ms = 0 AND s.interval_days = 0)) " +
            "THEN 1 ELSE 0 END), 0) AS newCount " +
            "FROM decks AS d " +
            "LEFT JOIN questions AS q " +
            "ON q.generation_id = d.generation_id AND q.deck_id = d.deck_id " +
            "AND q.owner_kind = 'deck' " +
            "LEFT JOIN srs_cards AS s " +
            "ON s.generation_id = q.generation_id AND s.deck_id = q.deck_id " +
            "AND s.question_id = q.question_id " +
            "WHERE d.generation_id = :generationId " +
            "GROUP BY d.deck_id, d.title, d.subject, d.description, " +
            "d.favorite, d.payload_json, d.sort_index " +
            "ORDER BY d.sort_index ASC, d.title ASC",
    )
    suspend fun deckLibraryRows(
        generationId: String,
        nowMs: Long,
    ): List<DeckLibraryRow>

    @Query(
        "SELECT * FROM decks WHERE generation_id = :generationId " +
            "ORDER BY sort_index ASC, title ASC",
    )
    fun observeDecks(generationId: String): Flow<List<DeckEntity>>

    @Query(
        "SELECT * FROM decks WHERE generation_id = :generationId AND deck_id = :deckId",
    )
    suspend fun deck(generationId: String, deckId: String): DeckEntity?

    @Query(
        "SELECT * FROM decks WHERE generation_id = :generationId " +
            "ORDER BY sort_index ASC, title ASC",
    )
    suspend fun decks(generationId: String): List<DeckEntity>

    @Query("SELECT deck_id FROM decks WHERE generation_id = :generationId")
    suspend fun deckIds(generationId: String): List<String>

    @Query("SELECT COUNT(*) FROM decks WHERE generation_id = :generationId")
    suspend fun deckCount(generationId: String): Int

    @Query(
        "DELETE FROM decks WHERE generation_id = :generationId AND deck_id = :deckId",
    )
    suspend fun deleteDeck(generationId: String, deckId: String)
}

@Dao
interface QuestionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertQuestions(questions: List<QuestionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuestion(question: QuestionEntity)

    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "AND deck_id = :deckId AND owner_kind = 'deck' ORDER BY sort_index ASC",
    )
    fun observeQuestions(generationId: String, deckId: String): Flow<List<QuestionEntity>>

    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "AND deck_id = :deckId AND owner_kind = 'deck' ORDER BY sort_index ASC",
    )
    suspend fun questions(generationId: String, deckId: String): List<QuestionEntity>

    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "AND deck_id = :deckId AND question_id = :questionId AND owner_kind = 'deck'",
    )
    suspend fun question(
        generationId: String,
        deckId: String,
        questionId: String,
    ): QuestionEntity?

    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "AND owner_kind = 'deck' ORDER BY deck_id ASC, sort_index ASC",
    )
    suspend fun questionsForGeneration(generationId: String): List<QuestionEntity>

    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "AND owner_kind = 'deck' ORDER BY deck_id ASC, sort_index ASC",
    )
    fun observeQuestionsForGeneration(generationId: String): Flow<List<QuestionEntity>>

    @Query(
        "SELECT COUNT(*) FROM questions WHERE generation_id = :generationId " +
            "AND owner_kind = 'deck'",
    )
    suspend fun questionCount(generationId: String): Int

    /** Checkpoint/assessment questions only (structured reads). */
    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "AND owner_kind != 'deck' ORDER BY owner_kind ASC, course_id ASC, " +
            "owner_id ASC, sort_index ASC",
    )
    suspend fun structuredQuestions(generationId: String): List<QuestionEntity>

    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "AND owner_kind = :ownerKind AND owner_id = :ownerId " +
            "ORDER BY sort_index ASC",
    )
    suspend fun questionsForOwner(
        generationId: String,
        ownerKind: String,
        ownerId: String,
    ): List<QuestionEntity>

    @Query(
        "SELECT COUNT(*) FROM questions WHERE generation_id = :generationId " +
            "AND deck_id = :deckId AND owner_kind = 'deck'",
    )
    suspend fun questionCountForDeck(generationId: String, deckId: String): Int

    @Query(
        "DELETE FROM questions WHERE generation_id = :generationId AND deck_id = :deckId " +
            "AND owner_kind = 'deck'",
    )
    suspend fun deleteQuestionsForDeck(generationId: String, deckId: String)
}

@Dao
interface SrsDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCards(cards: List<SrsCardEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCard(card: SrsCardEntity)

    @Query(
        "SELECT * FROM srs_cards WHERE generation_id = :generationId " +
            "AND deck_id = :deckId AND question_id = :questionId",
    )
    suspend fun card(generationId: String, deckId: String, questionId: String): SrsCardEntity?

    @Query("SELECT * FROM srs_cards WHERE generation_id = :generationId")
    suspend fun cards(generationId: String): List<SrsCardEntity>

    @Query("SELECT * FROM srs_cards WHERE generation_id = :generationId")
    fun observeCards(generationId: String): Flow<List<SrsCardEntity>>

    /**
     * Scheduling state for the named questions only (exam-grade
     * preserved ids). May return same-id rows from other decks;
     * callers match on (deckId, questionId). Callers chunk
     * [questionIds] below SQLite's bound-variable limit and never
     * pass an empty list.
     */
    @Query(
        "SELECT deck_id AS deckId, question_id AS questionId, " +
            "due_at_ms AS dueAtMs, reps AS reps, " +
            "last_reviewed_at_ms AS lastReviewedAtMs, " +
            "interval_days AS intervalDays, suspended AS suspended " +
            "FROM srs_cards WHERE generation_id = :generationId " +
            "AND question_id IN (:questionIds)",
    )
    suspend fun cardStatesForQuestions(
        generationId: String,
        questionIds: List<String>,
    ): List<CardStateRow>

    @Query(
        "SELECT * FROM srs_cards WHERE generation_id = :generationId AND deck_id = :deckId",
    )
    suspend fun cardsForDeck(generationId: String, deckId: String): List<SrsCardEntity>

    @Query(
        "SELECT * FROM srs_cards WHERE generation_id = :generationId AND deck_id = :deckId",
    )
    fun observeCardsForDeck(generationId: String, deckId: String): Flow<List<SrsCardEntity>>

    @Query(
        "SELECT * FROM srs_cards WHERE generation_id = :generationId " +
            "AND suspended = 0 AND due_at_ms <= :nowMs ORDER BY due_at_ms ASC LIMIT :limit",
    )
    suspend fun dueCards(generationId: String, nowMs: Long, limit: Int): List<SrsCardEntity>

    @Query(
        "SELECT * FROM srs_cards WHERE generation_id = :generationId " +
            "AND suspended = 0 AND due_at_ms <= :nowMs ORDER BY due_at_ms ASC LIMIT :limit",
    )
    fun observeDueCards(
        generationId: String,
        nowMs: Long,
        limit: Int,
    ): Flow<List<SrsCardEntity>>

    @Query(
        "SELECT COUNT(*) FROM srs_cards WHERE generation_id = :generationId " +
            "AND suspended = 0 AND due_at_ms <= :nowMs",
    )
    suspend fun dueCardCount(generationId: String, nowMs: Long): Int

    @Query(
        "DELETE FROM srs_cards WHERE generation_id = :generationId AND deck_id = :deckId",
    )
    suspend fun deleteCardsForDeck(generationId: String, deckId: String)
}

@Dao
interface ProgressDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(progress: ProgressEntity)

    @Query("SELECT * FROM progress WHERE generation_id = :generationId")
    suspend fun progress(generationId: String): ProgressEntity?

    @Query("SELECT * FROM progress WHERE generation_id = :generationId")
    fun observeProgress(generationId: String): Flow<ProgressEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAnswerEvents(events: List<AnswerHistoryEntity>)

    @Query(
        "SELECT * FROM answer_history WHERE generation_id = :generationId " +
            "ORDER BY answered_at_ms DESC LIMIT :limit",
    )
    fun observeRecentAnswers(
        generationId: String,
        limit: Int,
    ): Flow<List<AnswerHistoryEntity>>

    @Query(
        "SELECT * FROM answer_history WHERE generation_id = :generationId " +
            "AND event_id = :eventId",
    )
    suspend fun answerEvent(generationId: String, eventId: String): AnswerHistoryEntity?

    @Query(
        "SELECT COUNT(*) FROM answer_history WHERE generation_id = :generationId",
    )
    suspend fun answerEventCount(generationId: String): Int

    /** Every answer event, oldest first, for backup export (H3). */
    @Query(
        "SELECT * FROM answer_history WHERE generation_id = :generationId " +
            "ORDER BY answered_at_ms ASC, event_id ASC",
    )
    suspend fun answerEvents(generationId: String): List<AnswerHistoryEntity>

    @Query(
        "SELECT * FROM session_summaries WHERE generation_id = :generationId " +
            "AND session_id = :sessionId",
    )
    suspend fun sessionSummary(
        generationId: String,
        sessionId: String,
    ): SessionSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSessionSummary(summary: SessionSummaryEntity)

    @Query(
        "SELECT * FROM session_summaries WHERE generation_id = :generationId " +
            "ORDER BY ended_at_ms ASC, session_id ASC",
    )
    suspend fun sessionSummaries(generationId: String): List<SessionSummaryEntity>

    @Query(
        "SELECT * FROM session_summaries WHERE generation_id = :generationId " +
            "ORDER BY ended_at_ms DESC LIMIT :limit",
    )
    fun observeSessionSummaries(
        generationId: String,
        limit: Int,
    ): Flow<List<SessionSummaryEntity>>
}

@Dao
interface SettingsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: SettingsEntity)

    @Query("SELECT * FROM settings WHERE generation_id = :generationId")
    suspend fun settings(generationId: String): SettingsEntity?

    @Query("SELECT * FROM settings WHERE generation_id = :generationId")
    fun observeSettings(generationId: String): Flow<SettingsEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOpaqueBlobRows(blobs: List<OpaqueBlobEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPreservedShadows(
        rows: List<PreservedExamQuestionShadowEntity>,
    )

    @Query(
        "DELETE FROM preserved_exam_question_shadows " +
            "WHERE generation_id = :generationId",
    )
    suspend fun deletePreservedShadows(generationId: String)

    /** P3 shadow rows for one generation, in blob order. */
    @Query(
        "SELECT * FROM preserved_exam_question_shadows " +
            "WHERE generation_id = :generationId ORDER BY entry_index ASC",
    )
    suspend fun preservedShadows(
        generationId: String,
    ): List<PreservedExamQuestionShadowEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreservedBlobQuarantine(
        quarantine: PreservedBlobQuarantineEntity,
    )

    @Query(
        "DELETE FROM preserved_blob_quarantine " +
            "WHERE generation_id = :generationId",
    )
    suspend fun deletePreservedBlobQuarantine(generationId: String)

    /** Quarantine row for one generation, when it has one. */
    @Query(
        "SELECT * FROM preserved_blob_quarantine " +
            "WHERE generation_id = :generationId",
    )
    suspend fun preservedBlobQuarantine(
        generationId: String,
    ): PreservedBlobQuarantineEntity?

    /** Every quarantine row, in generation order. */
    @Query(
        "SELECT * FROM preserved_blob_quarantine " +
            "ORDER BY generation_id ASC",
    )
    suspend fun allPreservedBlobQuarantine(
    ): List<PreservedBlobQuarantineEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPreservedBlobPresence(
        presence: PreservedBlobPresenceEntity,
    )

    @Query(
        "DELETE FROM preserved_blob_presence " +
            "WHERE generation_id = :generationId",
    )
    suspend fun deletePreservedBlobPresence(generationId: String)

    /** Presence marker for one generation, when it has one. */
    @Query(
        "SELECT * FROM preserved_blob_presence " +
            "WHERE generation_id = :generationId",
    )
    suspend fun preservedBlobPresence(
        generationId: String,
    ): PreservedBlobPresenceEntity?

    /** Every presence marker, in generation order. */
    @Query(
        "SELECT * FROM preserved_blob_presence " +
            "ORDER BY generation_id ASC",
    )
    suspend fun allPreservedBlobPresence(
    ): List<PreservedBlobPresenceEntity>

    /**
     * Shadow-row read flip, with the blob as fallback authority:
     * read the preserved blob and its P3 shadow rows in one
     * transaction, rewrite the rows from the blob when they are
     * missing or stale for [generationId] (a pre-v7 generation
     * that has not been written or copied since the v7 migration
     * has a blob with no rows; a same-count stale set is caught
     * by the exact parity check, not a count), re-read the rows
     * after any repair, and return the JSON reassembled from
     * those rows in entry-index order — but only when
     * [preservedBlobJsonFromShadowRows] proves them in exact
     * parity with an array blob. Any remaining mismatch, and a
     * blank/corrupt/non-array blob, returns the blob text
     * exactly as stored; a present blob always wins over its
     * quarantine copy. An absent blob beside a self-consistent
     * quarantine row (the post-drop only-copy state) returns
     * that row's text verbatim, exactly as if it were still
     * the present blob; absent beside a self-consistent
     * shadow-row set returns the pool reassembled from the
     * rows (never cleared by the read — beside no blob they
     * may be the only copy); absent beside an empty-array
     * presence marker (and no quarantine row or rows)
     * returns `[]`; absent with none of those — or a stale/
     * self-inconsistent quarantine row or row set — stays
     * absent. A failure
     * anywhere in here propagates
     * (rolling the repair back); the repository catches it and
     * falls back to the blob text it already read, so a flip
     * failure never fails a read. In parity (the steady state)
     * this writes nothing, but it does read blob + rows and
     * re-derive parity on every call — the transitional cost
     * of proving rows against a blob that is still dual-written
     * and not yet dropped.
     */
    @Transaction
    suspend fun preservedBlobJsonBackfillingShadows(
        generationId: String,
    ): String? {
        val blobJson = opaqueBlob(generationId, PRESERVED_BLOB_KEY)
            ?.blobJson
        val derived = repairPreservedDerived(generationId, blobJson)
        return preservedBlobJsonFromShadowRows(
            generationId,
            blobJson,
            derived.rows,
            derived.quarantine,
            derived.presence,
        )
    }

    /**
     * Write-path pool resolution: the preserved pool state a
     * writer must base its replacement on (see
     * [resolvePreservedPoolStateForWrite]), read and repaired in
     * one transaction exactly like the flipped read — a
     * present blob repairs its shadow rows, quarantine, and
     * marker first, so the writer decides over rows proven
     * against the blob; an absent blob writes nothing and
     * resolves from whichever only copy remains (rows,
     * quarantine, or marker), or [PreservedPoolState
     * .Untrusted] when no proof vouches for the stored
     * claims, in which case the writer must not write over
     * them. Unlike the flipped read there is no blob-text
     * fallback for a failure here: a writer that cannot
     * prove what it is replacing must fail its transaction
     * rather than clobber another container's pool.
     */
    @Transaction
    suspend fun preservedPoolStateForWrite(
        generationId: String,
    ): PreservedPoolState {
        val blobJson = opaqueBlob(generationId, PRESERVED_BLOB_KEY)
            ?.blobJson
        val derived = repairPreservedDerived(generationId, blobJson)
        return resolvePreservedPoolStateForWrite(
            generationId,
            blobJson,
            derived.rows,
            derived.quarantine,
            derived.presence,
        )
    }

    /**
     * The central preserved-pool write seam: store a whole
     * pool [poolJson] for [generationId] as its shadow rows,
     * quarantine copy, and presence marker (the pure
     * [preservedPoolWritePlan]), plus the dual-written blob
     * row while the blob exists, in one transaction. Every
     * preserved-pool writer flows through here — editor
     * save, import merge, deck-tools replacement, backup
     * restore, and generic opaque-blob upserts carrying the
     * preserved key ([upsertOpaqueBlobs] delegates) — so
     * rows == pool entries, quarantine == verbatim
     * unrepresentable text (or no row), and marker ==
     * present empty array (or no row) cannot drift apart.
     * When the blob drops, deleting the blob-row write here
     * is the whole writer change. [nowMs] stamps the blob
     * row only; derived rows carry no timestamps.
     */
    @Transaction
    suspend fun replacePreservedPool(
        generationId: String,
        poolJson: String,
        nowMs: Long,
    ) {
        val plan = preservedPoolWritePlan(generationId, poolJson)
        upsertOpaqueBlobRows(
            listOf(
                OpaqueBlobEntity(
                    generationId = generationId,
                    blobKey = PRESERVED_BLOB_KEY,
                    blobJson = plan.poolJson,
                    byteSize = plan.poolJson
                        .toByteArray(Charsets.UTF_8).size.toLong(),
                    updatedAtMs = nowMs,
                ),
            ),
        )
        deletePreservedShadows(generationId)
        if (plan.rows.isNotEmpty()) {
            insertPreservedShadows(plan.rows)
        }
        deletePreservedBlobQuarantine(generationId)
        plan.quarantine?.let { upsertPreservedBlobQuarantine(it) }
        deletePreservedBlobPresence(generationId)
        plan.presence?.let { upsertPreservedBlobPresence(it) }
    }

    /** Every generation id, all profiles and states. */
    @Query("SELECT generation_id FROM generations")
    suspend fun allGenerationIds(): List<String>

    /** Every blob row under [blobKey], across generations. */
    @Query("SELECT * FROM opaque_blobs WHERE blob_key = :blobKey")
    suspend fun opaqueBlobsForKey(
        blobKey: String,
    ): List<OpaqueBlobEntity>

    /** Every P3 shadow row, in generation/blob order. */
    @Query(
        "SELECT * FROM preserved_exam_question_shadows " +
            "ORDER BY generation_id ASC, entry_index ASC",
    )
    suspend fun allPreservedShadows(
    ): List<PreservedExamQuestionShadowEntity>

    /**
     * Read-flip prep seam: backfill P3 shadow rows,
     * quarantine rows, and presence markers for EVERY
     * generation in one transaction, including generations
     * never read or written since schema v7/v8/v9 (blob
     * but no rows), orphan blobs/rows/quarantine/markers
     * with no generations-table entry. Rows, quarantine,
     * and marker beside an absent blob are all kept — each
     * may be the pool's only copy/proof, and the drop gate
     * names a self-inconsistent set instead of the sweep
     * discarding it. The checked set and rewrite decision are the pure
     * [preservedShadowBackfillPlan] over one snapshot read
     * inside this transaction, so a concurrent blob write
     * either commits before the snapshot (and is checked) or
     * after it (and syncs its own rows through the write
     * seam); generations created after the sweep are likewise
     * born in parity through the write/copy seams. Atomic:
     * any failure rolls every rewrite back and propagates —
     * unlike backfill-on-read, a failed sweep must never look
     * like proof. Idempotent: in parity everywhere, this
     * writes nothing and reports zero rewrites. The blob is
     * never written here. The read flip does not need this
     * sweep — it proves/repairs parity per generation in the
     * read transaction itself — so this remains a one-shot
     * repair sweep, run by the blob-drop gate below rather
     * than wired into startup or read paths, and
     * not a hot path: it
     * loads every preserved blob and shadow row at once, which
     * is bounded by retained generations but still a one-shot
     * gate, not per-read work.
     */
    @Transaction
    suspend fun backfillPreservedShadowsForAllGenerations(
    ): PreservedShadowBackfillReport {
        val plan = preservedShadowBackfillPlan(
            generationIds = allGenerationIds(),
            preservedBlobsByGeneration = opaqueBlobsForKey(
                PRESERVED_BLOB_KEY,
            ).associate { it.generationId to it.blobJson },
            existingRowsByGeneration = allPreservedShadows()
                .groupBy { it.generationId },
            existingQuarantineByGeneration =
                allPreservedBlobQuarantine()
                    .associateBy { it.generationId },
            existingPresenceByGeneration =
                allPreservedBlobPresence()
                    .associateBy { it.generationId },
        )
        for ((generationId, rows) in plan.rewrites) {
            deletePreservedShadows(generationId)
            if (rows.isNotEmpty()) insertPreservedShadows(rows)
        }
        for ((generationId, quarantine) in
            plan.quarantineRewrites
        ) {
            deletePreservedBlobQuarantine(generationId)
            if (quarantine != null) {
                upsertPreservedBlobQuarantine(quarantine)
            }
        }
        for ((generationId, presence) in
            plan.presenceRewrites
        ) {
            deletePreservedBlobPresence(generationId)
            if (presence != null) {
                upsertPreservedBlobPresence(presence)
            }
        }
        return plan.report
    }

    /**
     * Blob-drop gate: the proof a future slice must pass
     * before the preserved blob and its dual-write can be
     * dropped. In one transaction: snapshot every preserved
     * blob, run the all-generations backfill sweep (repairs
     * missing/stale rows, quarantine copies, and presence
     * markers from a present blob; absent-blob rows,
     * quarantine, and markers are kept as possible only
     * copies), re-read blobs, rows, quarantine, and
     * markers, and verify the re-read rows/quarantine/
     * markers against the pre-sweep blob snapshot
     * with [verifyPreservedBlobDropGate] — exact parity for
     * every generation and container, plus the stricter
     * droppability rule parity alone misses: a present
     * blank/corrupt/non-array blob derives zero rows, so it
     * can be "in parity" while the blob text is still the
     * only copy; such a generation passes only with an
     * exact quarantine copy proven beside it (named in the
     * report's quarantined generations) and blocks by name
     * otherwise; likewise a present empty array passes
     * only with its presence marker proven beside it
     * (named in the report's empty-blob generations),
     * since rows and quarantine derive nothing for `[]`
     * exactly as for an absent blob.
     * The blob map is also compared before/after, so a blob
     * that moved under the sweep fails the gate instead of
     * being verified against itself.
     *
     * Fail-closed and non-destructive: this drops nothing and
     * never writes the blob. A failed gate returns a report
     * naming every blocking generation/container (the
     * derived-row repairs may stand; they are idempotent and
     * the next run rewrites nothing), and the caller must keep
     * the blob. A database failure propagates and rolls the
     * whole transaction back, repairs included, so a thrown
     * gate has proven nothing. Idempotent: a second run over
     * a passing snapshot rewrites zero rows and passes again.
     *
     * Deliberately not wired into startup, read, or export
     * paths: it loads every preserved blob and shadow row at
     * once and its repairs are writes, and blocking a backup
     * export on a failed gate would punish the safety copy
     * for the storage split's unfinished proof. It is the
     * documented pre-drop proof seam. Note for the drop
     * slice: a Room migration runs before any DAO exists, so
     * the drop cannot be gated by this call inside the
     * migration that removes the blob — it must run as a
     * runtime data step after an additive schema change (or
     * in the prior version), with the delete in a transaction
     * that re-verifies, never as an unproven migration.
     */
    @Transaction
    suspend fun runPreservedBlobDropGate(
    ): PreservedBlobDropGateRun {
        val blobsBefore = opaqueBlobsForKey(PRESERVED_BLOB_KEY)
            .associate { it.generationId to it.blobJson }
        val backfill = backfillPreservedShadowsForAllGenerations()
        val blobsAfter = opaqueBlobsForKey(PRESERVED_BLOB_KEY)
            .associate { it.generationId to it.blobJson }
        var gate = verifyPreservedBlobDropGate(
            generationIds = allGenerationIds(),
            preservedBlobsByGeneration = blobsBefore,
            existingRowsByGeneration = allPreservedShadows()
                .groupBy { it.generationId },
            quarantineByGeneration =
                allPreservedBlobQuarantine()
                    .associateBy { it.generationId },
            presenceByGeneration =
                allPreservedBlobPresence()
                    .associateBy { it.generationId },
        )
        if (blobsAfter != blobsBefore) {
            val changed = (blobsBefore.keys + blobsAfter.keys)
                .filter { blobsBefore[it] != blobsAfter[it] }
                .sorted()
            gate = gate.copy(
                blockers = gate.blockers + changed.map { id ->
                    PreservedBlobDropBlocker(
                        generationId = id,
                        kind = PreservedBlobDropBlockerKind
                            .BLOB_MODIFIED_DURING_GATE,
                        entryIndex = null,
                        containerKind = null,
                        containerId = null,
                        questionId = null,
                        detail = "preserved blob changed while " +
                            "the gate ran; nothing was proven",
                    )
                },
            )
        }
        return PreservedBlobDropGateRun(backfill, gate)
    }

    /**
     * Delete every blob row under [blobKey], across
     * generations; returns rows deleted. Only the runtime
     * drop below calls this, only with [PRESERVED_BLOB_KEY]:
     * shadow rows, quarantine rows, and presence markers live
     * in their own tables and are never touched by a drop.
     */
    @Query("DELETE FROM opaque_blobs WHERE blob_key = :blobKey")
    suspend fun deleteOpaqueBlobRowsForKey(blobKey: String): Int

    /** Whether any blob row exists under [blobKey] at all. */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM opaque_blobs " +
            "WHERE blob_key = :blobKey)",
    )
    suspend fun anyOpaqueBlobRowForKey(blobKey: String): Boolean

    /**
     * Runtime preserved-blob drop: the data step the gate
     * above proves, in ONE transaction. Sweep + verify every
     * generation ([runPreservedBlobDropGate] joins this
     * transaction), then re-read and re-verify the snapshot
     * immediately before deleting, so the delete rests on
     * the state actually present, not an earlier proof. Only
     * when the gate passes for ALL generations are the
     * preserved blob rows deleted — every generation's, via
     * [preservedBlobDropPlan] — and only those rows: shadow
     * rows, quarantine rows, and presence markers are the
     * proven copies and stay. One inconsistent generation
     * refuses the whole drop and deletes nothing (the
     * sweep's derived-row repairs may stand, as with a plain
     * gate run). After deleting, the absent-blob state is
     * re-verified in the same transaction; a failure there
     * (or a deleted-row count that does not match the plan)
     * throws, rolling back the delete and the repairs with
     * it, so a returned [PreservedBlobDropResult] with
     * deleted rows always carries a passing post-drop proof.
     *
     * No schema change or version bump: this deletes data
     * rows from `opaque_blobs` (other keys keep using the
     * table), and it must never become a Room migration —
     * no DAO exists inside a migration to run the gate.
     * The blob fallback reads and the dual-write in
     * [replacePreservedPool] deliberately remain in this
     * slice (see PreservedBlobDropGate): a later pool write
     * recreates its generation's blob row, so the drop is
     * idempotent and safe to re-run — with no preserved blob
     * rows present it is a cheap no-op that proves and
     * deletes nothing, which is what makes it callable on
     * every launch by a future wiring slice. Until that
     * wiring lands this seam is exercised by tests/CI only,
     * like the gate before it.
     */
    @Transaction
    suspend fun dropPreservedBlobsIfGatePasses(
    ): PreservedBlobDropResult {
        if (!anyOpaqueBlobRowForKey(PRESERVED_BLOB_KEY)) {
            // Nothing to drop: do not sweep or prove. An
            // absent-blob inconsistency, if one exists, is
            // untouched either way and stays the gate's to
            // name when a blob row next appears.
            return PreservedBlobDropResult(
                gateRun = PreservedBlobDropGateRun(
                    backfill = PreservedShadowBackfillReport(
                        checkedGenerations = 0,
                        rewrittenGenerations = 0,
                        rowsWritten = 0,
                    ),
                    gate = verifyPreservedBlobDropGate(
                        generationIds = emptyList(),
                        preservedBlobsByGeneration = emptyMap(),
                        existingRowsByGeneration = emptyMap(),
                    ),
                ),
                droppedGenerationIds = emptyList(),
                deletedBlobRows = 0,
            )
        }
        val run = runPreservedBlobDropGate()
        if (!run.passed) {
            return PreservedBlobDropResult(
                gateRun = run,
                droppedGenerationIds = emptyList(),
                deletedBlobRows = 0,
            )
        }
        // Re-verify the re-read snapshot immediately before
        // the delete, inside this transaction.
        val blobs = opaqueBlobsForKey(PRESERVED_BLOB_KEY)
            .associate { it.generationId to it.blobJson }
        val reverified = verifyPreservedBlobDropGate(
            generationIds = allGenerationIds(),
            preservedBlobsByGeneration = blobs,
            existingRowsByGeneration = allPreservedShadows()
                .groupBy { it.generationId },
            quarantineByGeneration =
                allPreservedBlobQuarantine()
                    .associateBy { it.generationId },
            presenceByGeneration =
                allPreservedBlobPresence()
                    .associateBy { it.generationId },
        )
        if (!reverified.passed) {
            return PreservedBlobDropResult(
                gateRun = run.copy(gate = reverified),
                droppedGenerationIds = emptyList(),
                deletedBlobRows = 0,
            )
        }
        val plan = preservedBlobDropPlan(reverified, blobs.keys)
        val deleted = deleteOpaqueBlobRowsForKey(PRESERVED_BLOB_KEY)
        check(deleted == plan.size) {
            "preserved blob drop deleted $deleted rows for " +
                "${plan.size} planned generations; rolling back"
        }
        // Post-drop proof: the absent-blob state must pass
        // the same gate, surfacing shadow-only, quarantined,
        // and empty generations as the only copies.
        val postDrop = verifyPreservedBlobDropGate(
            generationIds = allGenerationIds(),
            preservedBlobsByGeneration =
                opaqueBlobsForKey(PRESERVED_BLOB_KEY)
                    .associate { it.generationId to it.blobJson },
            existingRowsByGeneration = allPreservedShadows()
                .groupBy { it.generationId },
            quarantineByGeneration =
                allPreservedBlobQuarantine()
                    .associateBy { it.generationId },
            presenceByGeneration =
                allPreservedBlobPresence()
                    .associateBy { it.generationId },
        )
        check(postDrop.passed) {
            "preserved blob drop post-verification failed " +
                "(${postDrop.blockers.size} blockers); " +
                "rolling back"
        }
        return PreservedBlobDropResult(
            gateRun = run.copy(gate = reverified),
            droppedGenerationIds = plan,
            deletedBlobRows = deleted,
            postDropGate = postDrop,
        )
    }

    /**
     * Generic opaque-blob upsert. Any preserved-pool entry
     * delegates to [replacePreservedPool] (shadow rows,
     * quarantine, marker, and the dual-written blob row in
     * this transaction); every other key upserts as a plain
     * blob row. A list carrying the preserved key twice for
     * one generation ends with the last entry's pool state,
     * matching REPLACE semantics on the blob row itself.
     */
    @Transaction
    suspend fun upsertOpaqueBlobs(blobs: List<OpaqueBlobEntity>) {
        val plain = blobs.filter { it.blobKey != PRESERVED_BLOB_KEY }
        if (plain.isNotEmpty()) upsertOpaqueBlobRows(plain)
        for (blob in blobs) {
            if (blob.blobKey != PRESERVED_BLOB_KEY) continue
            replacePreservedPool(
                blob.generationId,
                blob.blobJson,
                blob.updatedAtMs,
            )
        }
    }

    @Query(
        "SELECT * FROM opaque_blobs WHERE generation_id = :generationId " +
            "AND blob_key = :blobKey",
    )
    suspend fun opaqueBlob(generationId: String, blobKey: String): OpaqueBlobEntity?

    @Query("SELECT * FROM opaque_blobs WHERE generation_id = :generationId ORDER BY blob_key ASC")
    suspend fun opaqueBlobs(generationId: String): List<OpaqueBlobEntity>

    /**
     * Marker/presence check without materializing blob bodies:
     * point lookup on the (generation_id, blob_key) primary key.
     * Hot paths (ensureProfile/promotion) must use this instead of
     * loading every blob — journal/templates/etc. can be megabytes.
     */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM opaque_blobs " +
            "WHERE generation_id = :generationId AND blob_key = :blobKey)",
    )
    suspend fun opaqueBlobExists(generationId: String, blobKey: String): Boolean

    /** [opaqueBlobExists] for any of [blobKeys]; bodies stay unread. */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM opaque_blobs " +
            "WHERE generation_id = :generationId AND blob_key IN (:blobKeys))",
    )
    suspend fun anyOpaqueBlobExists(
        generationId: String,
        blobKeys: List<String>,
    ): Boolean

    /** Only the named blobs, for callers that need a known key subset. */
    @Query(
        "SELECT * FROM opaque_blobs WHERE generation_id = :generationId " +
            "AND blob_key IN (:blobKeys) ORDER BY blob_key ASC",
    )
    suspend fun opaqueBlobsForKeys(
        generationId: String,
        blobKeys: List<String>,
    ): List<OpaqueBlobEntity>

    @Query(
        "DELETE FROM opaque_blobs WHERE generation_id = :generationId AND blob_key = :blobKey",
    )
    suspend fun deleteOpaqueBlobRow(generationId: String, blobKey: String)

    /**
     * Delete one blob; deleting the preserved blob clears
     * its shadows, its quarantine row, and its presence
     * marker. This is the intentional-deletion seam:
     * unlike a sweep beside an absent blob (which keeps
     * quarantine and marker, the possible only copy/proof),
     * an explicit delete removes the pool, its quarantine
     * copy, and its `[]` proof together.
     */
    @Transaction
    suspend fun deleteOpaqueBlob(generationId: String, blobKey: String) {
        deleteOpaqueBlobRow(generationId, blobKey)
        if (blobKey == PRESERVED_BLOB_KEY) {
            deletePreservedShadows(generationId)
            deletePreservedBlobQuarantine(generationId)
            deletePreservedBlobPresence(generationId)
        }
    }
}

/** Derived preserved-pool rows as stored after repair. */
private data class PreservedDerivedSnapshot(
    val rows: List<PreservedExamQuestionShadowEntity>,
    val quarantine: PreservedBlobQuarantineEntity?,
    val presence: PreservedBlobPresenceEntity?,
)

/**
 * Prove or repair the derived preserved-pool rows for
 * [generationId] against its present [blobJson], in the
 * caller's transaction: quarantine, marker, and shadow
 * rows are rewritten from the blob when missing or stale
 * (a pre-v7/v8/v9 generation gains them lazily; same-count
 * drift is caught by exact parity, not a count), and rows
 * are re-read after any repair so decisions rest on rows
 * actually stored. An absent blob repairs nothing: rows,
 * quarantine, and marker beside it may each be the pool's
 * only copy/proof, so they are read exactly as stored and
 * left for the caller's decision (flipped read, write-path
 * resolution, drop gate) to trust or name.
 */
private suspend fun SettingsDao.repairPreservedDerived(
    generationId: String,
    blobJson: String?,
): PreservedDerivedSnapshot {
    var quarantine = preservedBlobQuarantine(generationId)
    val quarantineRewrite = preservedBlobQuarantineRewrite(
        generationId,
        blobJson,
        quarantine,
    )
    if (quarantineRewrite != null) {
        deletePreservedBlobQuarantine(generationId)
        quarantine = quarantineRewrite.quarantine
        quarantine?.let { upsertPreservedBlobQuarantine(it) }
    }
    var presence = preservedBlobPresence(generationId)
    val presenceRewrite = preservedBlobPresenceRewrite(
        generationId,
        blobJson,
        presence,
    )
    if (presenceRewrite != null) {
        deletePreservedBlobPresence(generationId)
        presence = presenceRewrite.presence
        presence?.let { upsertPreservedBlobPresence(it) }
    }
    val existing = preservedShadows(generationId)
    val rewrite = preservedShadowRewrite(
        generationId,
        blobJson,
        existing,
    )
    val rows = if (rewrite == null) {
        existing
    } else {
        deletePreservedShadows(generationId)
        if (rewrite.isNotEmpty()) insertPreservedShadows(rewrite)
        preservedShadows(generationId)
    }
    return PreservedDerivedSnapshot(rows, quarantine, presence)
}

@Dao
interface SearchDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDocuments(documents: List<SearchDocumentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(document: SearchDocumentEntity)

    /**
     * FTS4 MATCH over shadow text, generation+profile filtered on the
     * content table. [matchQuery] must come from SearchQuery.buildMatchQuery
     * (user text is never raw FTS syntax). Callers rerank in the app layer;
     * fetch a generous limit (e.g. 200) before reranking.
     */
    @Query(
        "SELECT d.* FROM search_documents AS d, search_fts " +
            "WHERE search_fts MATCH :matchQuery " +
            "AND search_fts.rowid = d.row_id " +
            "AND d.generation_id = :generationId " +
            "AND d.profile_id = :profileId " +
            "AND d.entity_kind IN ('deck', 'question') " +
            "ORDER BY d.row_id DESC LIMIT :limit",
    )
    suspend fun search(
        generationId: String,
        profileId: String,
        matchQuery: String,
        limit: Int,
    ): List<SearchDocumentEntity>

    @Query(
        "SELECT d.* FROM search_documents AS d, search_fts " +
            "WHERE search_fts MATCH :matchQuery " +
            "AND search_fts.rowid = d.row_id " +
            "AND d.generation_id = :generationId " +
            "AND d.profile_id = :profileId " +
            "AND d.entity_kind IN ('deck', 'question') " +
            "ORDER BY d.row_id DESC LIMIT :limit",
    )
    fun observeSearch(
        generationId: String,
        profileId: String,
        matchQuery: String,
        limit: Int,
    ): Flow<List<SearchDocumentEntity>>

    /** FTS search over structured kinds (course/module/lesson/cheat/block). */
    @Query(
        "SELECT d.* FROM search_documents AS d, search_fts " +
            "WHERE search_fts MATCH :matchQuery " +
            "AND search_fts.rowid = d.row_id " +
            "AND d.generation_id = :generationId " +
            "AND d.profile_id = :profileId " +
            "AND d.entity_kind IN ('course', 'module', 'lesson', 'cheat-sheet', 'block') " +
            "ORDER BY d.row_id DESC LIMIT :limit",
    )
    suspend fun searchStructured(
        generationId: String,
        profileId: String,
        matchQuery: String,
        limit: Int,
    ): List<SearchDocumentEntity>

    @Query(
        "SELECT COUNT(*) FROM search_documents WHERE generation_id = :generationId",
    )
    suspend fun documentCount(generationId: String): Int

    @Query(
        "SELECT COUNT(*) FROM search_documents WHERE generation_id = :generationId " +
            "AND entity_kind IN ('course', 'module', 'lesson', 'cheat-sheet', 'block')",
    )
    suspend fun structuredDocumentCount(generationId: String): Int

    /** Structured docs store their entity id in deck_id (see ImportApplier). */
    @Query(
        "DELETE FROM search_documents WHERE generation_id = :generationId " +
            "AND entity_kind = :entityKind AND deck_id = :entityId",
    )
    suspend fun deleteDocumentsForEntity(
        generationId: String,
        entityKind: String,
        entityId: String,
    )

    @Query(
        "DELETE FROM search_documents WHERE generation_id = :generationId " +
            "AND entity_kind IN ('course', 'module', 'lesson', 'cheat-sheet', 'block') " +
            "AND deck_id = :entityId",
    )
    suspend fun deleteStructuredDocumentsForEntity(
        generationId: String,
        entityId: String,
    )

    @Query(
        "DELETE FROM search_documents WHERE generation_id = :generationId " +
            "AND doc_id = :docId",
    )
    suspend fun deleteDocument(generationId: String, docId: String)

    @Query(
        "DELETE FROM search_documents WHERE generation_id = :generationId " +
            "AND deck_id = :deckId",
    )
    suspend fun deleteDocumentsForDeck(generationId: String, deckId: String)

    @Query("DELETE FROM search_documents WHERE generation_id = :generationId")
    suspend fun deleteDocumentsForGeneration(generationId: String)
}

/**
 * Device erase (#101). Every generation-scoped and profile-scoped
 * table for one profile, in one transaction, so no restore point,
 * snapshot, or recovery copy can resurrect erased data. Notebooks
 * live in a separate file store and device settings in DataStore;
 * neither is touched here.
 */
@Dao
interface EraseDao {
    @Query(
        "SELECT generation_id FROM generations WHERE profile_id = :profileId",
    )
    suspend fun generationIds(profileId: String): List<String>

    // Generation-scoped tables (core + structured).
    @Query("DELETE FROM search_documents WHERE generation_id IN (:ids)")
    suspend fun deleteSearchDocuments(ids: List<String>)

    @Query("DELETE FROM answer_history WHERE generation_id IN (:ids)")
    suspend fun deleteAnswerHistory(ids: List<String>)

    @Query("DELETE FROM session_summaries WHERE generation_id IN (:ids)")
    suspend fun deleteSessionSummaries(ids: List<String>)

    @Query("DELETE FROM srs_cards WHERE generation_id IN (:ids)")
    suspend fun deleteSrsCards(ids: List<String>)

    @Query("DELETE FROM questions WHERE generation_id IN (:ids)")
    suspend fun deleteQuestions(ids: List<String>)

    @Query("DELETE FROM decks WHERE generation_id IN (:ids)")
    suspend fun deleteDecks(ids: List<String>)

    @Query("DELETE FROM progress WHERE generation_id IN (:ids)")
    suspend fun deleteProgress(ids: List<String>)

    @Query("DELETE FROM settings WHERE generation_id IN (:ids)")
    suspend fun deleteSettings(ids: List<String>)

    @Query("DELETE FROM opaque_blobs WHERE generation_id IN (:ids)")
    suspend fun deleteOpaqueBlobRows(ids: List<String>)

    @Query(
        "DELETE FROM preserved_exam_question_shadows " +
            "WHERE generation_id IN (:ids)",
    )
    suspend fun deletePreservedShadows(ids: List<String>)

    @Query(
        "DELETE FROM preserved_blob_quarantine " +
            "WHERE generation_id IN (:ids)",
    )
    suspend fun deletePreservedBlobQuarantine(ids: List<String>)

    @Query(
        "DELETE FROM preserved_blob_presence " +
            "WHERE generation_id IN (:ids)",
    )
    suspend fun deletePreservedBlobPresence(ids: List<String>)

    /**
     * Erase blobs, P3 shadow rows, quarantine, and presence
     * markers together.
     */
    @Transaction
    suspend fun deleteOpaqueBlobs(ids: List<String>) {
        deleteOpaqueBlobRows(ids)
        deletePreservedShadows(ids)
        deletePreservedBlobQuarantine(ids)
        deletePreservedBlobPresence(ids)
    }

    @Query("DELETE FROM courses WHERE generation_id IN (:ids)")
    suspend fun deleteCourses(ids: List<String>)

    @Query("DELETE FROM course_sources WHERE generation_id IN (:ids)")
    suspend fun deleteCourseSources(ids: List<String>)

    @Query("DELETE FROM course_modules WHERE generation_id IN (:ids)")
    suspend fun deleteCourseModules(ids: List<String>)

    @Query("DELETE FROM lessons WHERE generation_id IN (:ids)")
    suspend fun deleteLessons(ids: List<String>)

    @Query("DELETE FROM assessments WHERE generation_id IN (:ids)")
    suspend fun deleteAssessments(ids: List<String>)

    @Query("DELETE FROM modules WHERE generation_id IN (:ids)")
    suspend fun deleteModules(ids: List<String>)

    @Query("DELETE FROM content_blocks WHERE generation_id IN (:ids)")
    suspend fun deleteContentBlocks(ids: List<String>)

    @Query("DELETE FROM cheat_sheets WHERE generation_id IN (:ids)")
    suspend fun deleteCheatSheets(ids: List<String>)

    @Query("DELETE FROM cheat_sections WHERE generation_id IN (:ids)")
    suspend fun deleteCheatSections(ids: List<String>)

    @Query("DELETE FROM cheat_points WHERE generation_id IN (:ids)")
    suspend fun deleteCheatPoints(ids: List<String>)

    @Query("DELETE FROM course_progress WHERE generation_id IN (:ids)")
    suspend fun deleteCourseProgress(ids: List<String>)

    @Query("DELETE FROM lesson_progress WHERE generation_id IN (:ids)")
    suspend fun deleteLessonProgress(ids: List<String>)

    @Query("DELETE FROM module_progress WHERE generation_id IN (:ids)")
    suspend fun deleteModuleProgress(ids: List<String>)

    @Query(
        "DELETE FROM checkpoint_question_stats WHERE generation_id IN (:ids)",
    )
    suspend fun deleteCheckpointStats(ids: List<String>)

    @Query("DELETE FROM assessment_results WHERE generation_id IN (:ids)")
    suspend fun deleteAssessmentResults(ids: List<String>)

    @Query("DELETE FROM checkpoint_srs WHERE generation_id IN (:ids)")
    suspend fun deleteCheckpointSrs(ids: List<String>)

    // Profile-scoped tables (study systems + proper exams). The
    // stored profile key is AppProfile.name for these tables.
    @Query("DELETE FROM study_sitting_snapshot WHERE profile = :profile")
    suspend fun deleteSittingSnapshot(profile: String)

    @Query("DELETE FROM exam_attempt WHERE profile = :profile")
    suspend fun deleteExamAttempts(profile: String)

    @Query("DELETE FROM learning_path WHERE profile = :profile")
    suspend fun deleteLearningPaths(profile: String)

    @Query("DELETE FROM achievement_unlock WHERE profile = :profile")
    suspend fun deleteAchievementUnlocks(profile: String)

    @Query("DELETE FROM focus_block WHERE profile = :profile")
    suspend fun deleteFocusBlocks(profile: String)

    @Query("DELETE FROM backup_recovery_snapshot WHERE profile = :profile")
    suspend fun deleteRecoverySnapshots(profile: String)

    @Query("DELETE FROM proper_exam WHERE profile = :profile")
    suspend fun deleteProperExams(profile: String)

    @Query("DELETE FROM proper_exam_attempt WHERE profile = :profile")
    suspend fun deleteProperExamAttempts(profile: String)

    @Query("DELETE FROM generations WHERE profile_id = :profileId")
    suspend fun deleteGenerations(profileId: String)

    @Query("DELETE FROM profile_pointers WHERE profile_id = :profileId")
    suspend fun deletePointer(profileId: String)

    @Query("DELETE FROM profiles WHERE profile_id = :profileId")
    suspend fun deleteProfile(profileId: String)

    @Query(
        "SELECT COUNT(*) FROM generations WHERE profile_id = :profileId",
    )
    suspend fun generationCount(profileId: String): Int

    /**
     * Residual rows across EVERY generation-scoped table above.
     * Erase verifies this is 0 inside the transaction, so a table
     * a delete missed (or a future table added to the deletes but
     * not the check) fails the erase instead of reporting a false
     * success. `search_fts` is external-content over
     * `search_documents`; its triggers clear it with that table.
     */
    @Query(
        "SELECT " +
            "(SELECT COUNT(*) FROM search_documents WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM answer_history WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM session_summaries WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM srs_cards WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM questions WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM decks WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM progress WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM settings WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM opaque_blobs WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM preserved_exam_question_shadows " +
            "WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM preserved_blob_quarantine " +
            "WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM preserved_blob_presence " +
            "WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM courses WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM course_sources WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM course_modules WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM lessons WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM assessments WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM modules WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM content_blocks WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM cheat_sheets WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM cheat_sections WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM cheat_points WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM course_progress WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM lesson_progress WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM module_progress WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM checkpoint_question_stats WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM assessment_results WHERE generation_id IN (:ids)) + " +
            "(SELECT COUNT(*) FROM checkpoint_srs WHERE generation_id IN (:ids))",
    )
    suspend fun generationResidualCount(ids: List<String>): Int

    /** Residual rows across every profile-scoped table above. */
    @Query(
        "SELECT " +
            "(SELECT COUNT(*) FROM study_sitting_snapshot WHERE profile = :profile) + " +
            "(SELECT COUNT(*) FROM exam_attempt WHERE profile = :profile) + " +
            "(SELECT COUNT(*) FROM learning_path WHERE profile = :profile) + " +
            "(SELECT COUNT(*) FROM achievement_unlock WHERE profile = :profile) + " +
            "(SELECT COUNT(*) FROM focus_block WHERE profile = :profile) + " +
            "(SELECT COUNT(*) FROM backup_recovery_snapshot WHERE profile = :profile) + " +
            "(SELECT COUNT(*) FROM proper_exam WHERE profile = :profile) + " +
            "(SELECT COUNT(*) FROM proper_exam_attempt WHERE profile = :profile)",
    )
    suspend fun profileResidualCount(profile: String): Int
}
