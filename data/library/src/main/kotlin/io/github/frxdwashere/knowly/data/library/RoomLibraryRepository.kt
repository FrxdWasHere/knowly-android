package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.data.library.db.DeckEntity
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import io.github.frxdwashere.knowly.data.library.db.ProgressEntity
import io.github.frxdwashere.knowly.data.library.db.QuestionEntity
import io.github.frxdwashere.knowly.data.library.db.SearchDocumentEntity
import io.github.frxdwashere.knowly.data.library.generation.ProfileIds
import io.github.frxdwashere.knowly.data.library.search.ScoredSearchHit
import io.github.frxdwashere.knowly.data.library.search.SearchHit
import io.github.frxdwashere.knowly.data.library.search.SearchQuery
import io.github.frxdwashere.knowly.data.library.search.SearchReranker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Room-backed [LibraryRepository] skeleton for one profile.
 *
 * Every read resolves the profile's active generation first, so candidate
 * and previous generations are invisible to features and a pointer swap is
 * picked up by [observeDeckSummaries] automatically. The demo profile is
 * just another [profileId] with its own generations; constructing this
 * repository builds no network client (there is none in 0.1).
 *
 * Coordinator wires construction (database + active profile); no Hilt
 * module lives in this slice.
 */
class RoomLibraryRepository(
    private val database: KnowlyDatabase,
    private val profileId: String = ProfileIds.LOCAL,
    private val clock: () -> Long = System::currentTimeMillis,
) : LibraryRepository {

    override suspend fun deckSummaries(): List<DeckSummary> {
        val generationId = activeGenerationId() ?: return emptyList()
        return database.deckDao()
            .deckSummaries(generationId, clock())
            .map { row ->
                DeckSummary(
                    id = DeckId(row.deckId),
                    title = row.title,
                    cardCount = row.cardCount,
                    dueCount = row.dueCount,
                )
            }
    }

    /** Live summaries; re-emits on content change and on generation swap. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeDeckSummaries(): Flow<List<DeckSummary>> =
        database.profileDao().observePointer(profileId)
            // Version bumps must not resubscribe the content flow.
            .distinctActiveGenerationIds()
            .flatMapLatest { generationId ->
                if (generationId == null) {
                    flowOf<List<DeckSummary>>(emptyList())
                } else {
                    database.deckDao()
                        .observeDeckSummaries(generationId, clock())
                        .map { rows ->
                            rows.map { row ->
                                DeckSummary(
                                    id = DeckId(row.deckId),
                                    title = row.title,
                                    cardCount = row.cardCount,
                                    dueCount = row.dueCount,
                                )
                            }
                        }
                }
            }

    suspend fun activeGenerationId(): String? =
        database.profileDao().pointer(profileId)?.activeGenerationId

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeDecks(): Flow<List<DeckEntity>> =
        database.profileDao().observePointer(profileId)
            .distinctActiveGenerationIds()
            .flatMapLatest { generationId ->
                if (generationId == null) {
                    flowOf<List<DeckEntity>>(emptyList())
                } else {
                    database.deckDao().observeDecks(generationId)
                }
            }

    suspend fun deck(deckId: DeckId): DeckEntity? {
        val generationId = activeGenerationId() ?: return null
        return database.deckDao().deck(generationId, deckId.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeQuestions(deckId: DeckId): Flow<List<QuestionEntity>> =
        database.profileDao().observePointer(profileId)
            .distinctActiveGenerationIds()
            .flatMapLatest { generationId ->
                if (generationId == null) {
                    flowOf<List<QuestionEntity>>(emptyList())
                } else {
                    database.questionDao()
                        .observeQuestions(generationId, deckId.value)
                }
            }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeProgress(): Flow<ProgressEntity?> =
        database.profileDao().observePointer(profileId)
            .distinctActiveGenerationIds()
            .flatMapLatest { generationId ->
                if (generationId == null) {
                    flowOf<ProgressEntity?>(null)
                } else {
                    database.progressDao().observeProgress(generationId)
                }
            }

    /**
     * FTS4 prefix search over shadow text in the active generation only,
     * reranked in the app layer. Blank/hostile-only queries return empty
     * without touching SQLite.
     */
    suspend fun search(rawQuery: String, limit: Int = 50): List<ScoredSearchHit> {
        val matchQuery = SearchQuery.buildMatchQuery(rawQuery) ?: return emptyList()
        val generationId = activeGenerationId() ?: return emptyList()
        val candidates = database.searchDao().search(
            generationId = generationId,
            profileId = profileId,
            matchQuery = matchQuery,
            limit = CANDIDATE_LIMIT,
        )
        return SearchReranker.rerank(candidates.map { it.toSearchHit() }, rawQuery)
            .take(limit.coerceAtLeast(0))
    }

    private companion object {
        /** Generous FTS candidate pool before reranking (P0-13: top ~200). */
        const val CANDIDATE_LIMIT: Int = 200
    }
}

private fun SearchDocumentEntity.toSearchHit(): SearchHit = SearchHit(
    docId = docId,
    entityKind = entityKind,
    deckId = deckId,
    questionId = questionId,
    title = title,
    subtitle = subtitle,
    titleShadow = titleShadow,
    tagsShadow = tagsShadow,
    bodyShadow = bodyShadow,
)
