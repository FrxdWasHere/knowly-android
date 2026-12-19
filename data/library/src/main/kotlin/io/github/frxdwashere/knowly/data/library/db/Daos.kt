package io.github.frxdwashere.knowly.data.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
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
    suspend fun deleteOpaqueBlobs(generationId: String)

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
            "LEFT JOIN srs_cards AS s " +
            "ON s.generation_id = q.generation_id AND s.deck_id = q.deck_id " +
            "AND s.question_id = q.question_id " +
            "WHERE d.generation_id = :generationId " +
            "GROUP BY d.deck_id, d.title, d.sort_index " +
            "ORDER BY d.sort_index ASC, d.title ASC",
    )
    fun observeDeckSummaries(generationId: String, nowMs: Long): Flow<List<DeckSummaryRow>>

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
            "AND deck_id = :deckId ORDER BY sort_index ASC",
    )
    fun observeQuestions(generationId: String, deckId: String): Flow<List<QuestionEntity>>

    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "AND deck_id = :deckId ORDER BY sort_index ASC",
    )
    suspend fun questions(generationId: String, deckId: String): List<QuestionEntity>

    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "AND deck_id = :deckId AND question_id = :questionId",
    )
    suspend fun question(
        generationId: String,
        deckId: String,
        questionId: String,
    ): QuestionEntity?

    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "ORDER BY deck_id ASC, sort_index ASC",
    )
    suspend fun questionsForGeneration(generationId: String): List<QuestionEntity>

    @Query(
        "SELECT * FROM questions WHERE generation_id = :generationId " +
            "ORDER BY deck_id ASC, sort_index ASC",
    )
    fun observeQuestionsForGeneration(generationId: String): Flow<List<QuestionEntity>>

    @Query("SELECT COUNT(*) FROM questions WHERE generation_id = :generationId")
    suspend fun questionCount(generationId: String): Int

    @Query(
        "SELECT COUNT(*) FROM questions WHERE generation_id = :generationId " +
            "AND deck_id = :deckId",
    )
    suspend fun questionCountForDeck(generationId: String, deckId: String): Int

    @Query(
        "DELETE FROM questions WHERE generation_id = :generationId AND deck_id = :deckId",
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
    suspend fun upsertOpaqueBlobs(blobs: List<OpaqueBlobEntity>)

    @Query(
        "SELECT * FROM opaque_blobs WHERE generation_id = :generationId " +
            "AND blob_key = :blobKey",
    )
    suspend fun opaqueBlob(generationId: String, blobKey: String): OpaqueBlobEntity?

    @Query("SELECT * FROM opaque_blobs WHERE generation_id = :generationId ORDER BY blob_key ASC")
    suspend fun opaqueBlobs(generationId: String): List<OpaqueBlobEntity>

    @Query(
        "DELETE FROM opaque_blobs WHERE generation_id = :generationId AND blob_key = :blobKey",
    )
    suspend fun deleteOpaqueBlob(generationId: String, blobKey: String)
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
            "LIMIT :limit",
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
            "LIMIT :limit",
    )
    fun observeSearch(
        generationId: String,
        profileId: String,
        matchQuery: String,
        limit: Int,
    ): Flow<List<SearchDocumentEntity>>

    @Query(
        "SELECT COUNT(*) FROM search_documents WHERE generation_id = :generationId",
    )
    suspend fun documentCount(generationId: String): Int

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
