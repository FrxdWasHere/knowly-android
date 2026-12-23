package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.data.library.db.CardStateRow
import io.github.frxdwashere.knowly.data.library.db.DeckLibraryRow
import io.github.frxdwashere.knowly.data.library.db.ProfilePointerEntity
import io.github.frxdwashere.knowly.data.library.mapping.isFlagOnlySrs
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonObjectOrNull
import io.github.frxdwashere.knowly.data.library.mapping.stringList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Active generation ids from pointer emissions, deduplicated.
 *
 * The pointer row changes on every mutating write (library-version
 * bump, updated-at), so observing it raw makes `flatMapLatest`
 * cancel and resubscribe every content flow — re-querying decks,
 * questions, and cards — even though the generation never changed.
 * Content changes already re-emit through the generation-scoped
 * table flows, and no observed state carries pointer fields
 * (version/previous/updated-at), so collapsing pointer emissions to
 * generation changes preserves emission semantics exactly while
 * resubscribing only on a real generation swap (or first
 * creation/removal of the pointer).
 */
internal fun Flow<ProfilePointerEntity?>.distinctActiveGenerationIds():
    Flow<String?> =
    map { it?.activeGenerationId }.distinctUntilChanged()

/**
 * Generations already proven to need no legacy structured-blob
 * promotion (promotion marker present, promotion just performed, or
 * no promoted `state:*` blobs present).
 *
 * `ensureProfile`/promotion checks run on nearly every repository
 * operation under the write mutex; without this gate each one paid
 * a database round-trip (previously: loading every opaque blob).
 * Keying by generation id is safe because legacy blobs can only
 * arrive via import/copy, which always lands in a brand-new
 * generation id — a checked generation cannot gain promoted blobs
 * afterwards. A generation whose blobs exist but fail to
 * parse/promote is deliberately NOT marked, preserving the previous
 * retry-on-next-call behaviour for corrupt data.
 *
 * Not thread-safe: callers hold the repository write mutex.
 * Bounded: when full the set clears and generations simply recheck
 * with one EXISTS query.
 */
internal class LegacyPromotionGate(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private val checkedGenerationIds = LinkedHashSet<String>()

    fun isChecked(generationId: String): Boolean =
        generationId in checkedGenerationIds

    fun markChecked(generationId: String) {
        if (generationId in checkedGenerationIds) return
        if (checkedGenerationIds.size >= maxEntries) {
            checkedGenerationIds.clear()
        }
        checkedGenerationIds += generationId
    }

    private companion object {
        const val DEFAULT_MAX_ENTRIES: Int = 16
    }
}

/**
 * Fold the SQL aggregate rows into [LibraryState], adding the
 * exam-grade preserved questions that live in an opaque blob rather
 * than the questions table. Their due/new rules are identical to
 * the SQL ones (suspended counts as neither; no SRS row or a
 * flag-only row is new; reviewed and `dueAtMs <= nowMs` is due),
 * matched to [examCards] by (deckId, questionId).
 *
 * [totalDeckQuestions] counts every deck-owner question in the
 * generation, including any whose deck row is missing: those are
 * in no summary and no due/new total, but they were always in
 * [LibraryState.totalQuestions]. Preserved questions whose deck
 * is missing are excluded everywhere, as before.
 */
internal fun buildLibraryState(
    profile: AppProfile,
    rows: List<DeckLibraryRow>,
    totalDeckQuestions: Int,
    progress: Progress,
    examGrade: List<PreservedExamQuestion>,
    examCards: List<CardStateRow>,
    nowMs: Long,
): LibraryState {
    val examByDeck = examGrade.groupBy { it.containerId }
    val cardByKey = examCards.associateBy { it.deckId to it.questionId }
    val deckIds = rows.mapTo(HashSet()) { it.deckId }
    var dueTotal = 0
    var newTotal = 0
    val summaries = rows.map { row ->
        var due = row.dueCount
        var new = row.newCount
        val deckExam = examByDeck[row.deckId].orEmpty()
        for (preserved in deckExam) {
            val card = cardByKey[row.deckId to preserved.question.id]
            when {
                card?.suspended == true -> Unit
                card == null || isFlagOnlySrs(
                    card.reps, card.lastReviewedAtMs, card.intervalDays,
                ) -> new++
                card.dueAtMs <= nowMs -> due++
            }
        }
        dueTotal += due
        newTotal += new
        DeckSummary(
            id = DeckId(row.deckId),
            title = row.title,
            cardCount = row.cardCount + deckExam.size,
            dueCount = due,
            subject = row.subject,
            description = row.description,
            favorite = row.favorite,
            newCount = new,
            labelIds = parseJsonObjectOrNull(row.payloadJson)
                ?.stringList("labelIds") ?: emptyList(),
        )
    }
    return LibraryState(
        profile = profile,
        isDemo = profile == AppProfile.DEMO,
        decks = summaries,
        progress = progress,
        dueCount = dueTotal,
        newCount = newTotal,
        totalQuestions = totalDeckQuestions + examGrade.count {
            it.containerId in deckIds
        },
    )
}
