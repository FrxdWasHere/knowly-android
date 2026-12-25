package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.isDue
import io.github.frxdwashere.knowly.core.domain.normalizeAnswerText
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.DeckWireRoute
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionSurface
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.core.model.SrsCard

/**
 * One Question Bank row: a native nine-type deck question or a
 * preserved exam-grade (twenty-type) deck question, joined with its
 * deck identity and per-card study state. The bank is the browse /
 * search surface for the whole deck pool, so it must not silently
 * drop the exam-grade side channel the way a native-only card list
 * does — hub counts and library stats already include that pool.
 *
 * Exactly one of [nativeCard] / [examQuestion] is non-null. Toggles
 * key on ([deckId], [questionId]) either way: bookmark / suspend /
 * mastered / SRS / notes all join by question id in the owning deck,
 * for exam-grade questions exactly as for native ones.
 */
data class QuestionBankEntry(
    val deckId: DeckId,
    val deckTitle: String,
    val subject: String,
    val questionId: QuestionId,
    /** Wire type name, one of the 29 registry types. */
    val wireType: String,
    val difficulty: Difficulty,
    val prompt: String,
    val srs: SrsCard? = null,
    val bookmarked: Boolean = false,
    val suspended: Boolean = false,
    val mastered: Boolean = false,
    val note: String? = null,
    /** Question tags plus deck tags, de-duplicated, authored order kept. */
    val tags: List<String> = emptyList(),
    /** Authored concept, either pool; Weak Spots / Repair group by it. */
    val concept: String? = null,
    val nativeCard: StudyCard? = null,
    val examQuestion: ExamQuestion? = null,
    /** Normalised searchable text; see [queryQuestionBank]. */
    internal val searchHaystack: String = "",
) {
    /** Stable cross-deck identity: question ids are only unique per deck. */
    val key: String get() = "${deckId.value}\u0001${questionId.value}"
    val examGrade: Boolean get() = examQuestion != null
    val isNew: Boolean get() = srs == null || srs.reps <= 0
    fun isDueAt(nowMs: Long): Boolean = !suspended && isDue(srs, nowMs)
}

/**
 * The whole bank for [StudyLibrary]: per deck, native questions in
 * authored order, then that deck's preserved exam-grade questions in
 * authored-position order (position-less refs keep pool order).
 * Native questions carry no full-pool index in the deck model, so
 * exact native/exam-grade interleaving cannot be reconstructed here;
 * grouping by deck keeps every question findable without inventing
 * an order. Refs are de-duplicated and never re-list an id the deck
 * already holds natively (same rule as stats); refs without parsed
 * question content, or to a deck not in the library, are skipped —
 * identity-only refs still count in stats, they just have no prompt
 * to browse.
 *
 * [includeSearchHaystack] false skips the per-card normalised
 * haystack (join + lowercase + regex passes over the whole library)
 * for surfaces that never search — Leeches / Weak Spots / Tags /
 * Repair analytics. Such entries must not be handed to
 * [queryQuestionBank] with text; it would match nothing.
 */
fun StudyLibrary.questionBankEntries(
    includeSearchHaystack: Boolean = true,
): List<QuestionBankEntry> {
    val examByDeck = examGrade.groupBy { it.deckId }
    return decks.flatMap { deck ->
        val nativeIds = deck.questions.mapTo(HashSet()) { it.id }
        val native = deck.toStudyCards().map { card ->
            QuestionBankEntry(
                deckId = deck.id, deckTitle = deck.title,
                subject = deck.subject, questionId = card.question.id,
                wireType = card.question.type.wireName,
                difficulty = card.question.difficulty,
                prompt = card.question.question,
                srs = card.srs, bookmarked = card.bookmarked,
                suspended = card.suspended, mastered = card.mastered,
                note = card.note, tags = card.allTags,
                concept = card.question.concept,
                nativeCard = card,
                searchHaystack = if (!includeSearchHaystack) "" else
                normalizeAnswerText(buildString {
                    append(card.question.question).append(' ')
                    append(card.question.canonicalAnswer()).append(' ')
                    append(card.question.explanation.orEmpty()).append(' ')
                    append(card.question.concept.orEmpty()).append(' ')
                    append(card.allTags.joinToString(" ")).append(' ')
                    append(deck.title).append(' ')
                    append(card.note.orEmpty())
                }),
            )
        }
        val seen = HashSet<QuestionId>()
        val exam = examByDeck[deck.id].orEmpty()
            .filter { it.question != null }
            .filter { it.questionId !in nativeIds }
            .filter { seen.add(it.questionId) }
            .sortedWith(
                compareBy<ExamGradeCardRef> { it.position ?: Int.MAX_VALUE },
            )
            .map { ref ->
                val q = ref.question!!
                val tags = (q.tags + deck.tags).distinct()
                val note = deck.notes[ref.questionId]
                QuestionBankEntry(
                    deckId = deck.id, deckTitle = deck.title,
                    subject = deck.subject, questionId = ref.questionId,
                    wireType = q.type.wireName, difficulty = q.difficulty,
                    prompt = q.question,
                    srs = deck.srs[ref.questionId],
                    bookmarked = ref.questionId in deck.bookmarks,
                    suspended = ref.questionId in deck.suspended,
                    mastered = ref.questionId in deck.masteredIds,
                    note = note, tags = tags, concept = q.concept,
                    examQuestion = q,
                    searchHaystack = if (!includeSearchHaystack) "" else
                    normalizeAnswerText(
                        examSearchText(q, deck.title, tags, note),
                    ),
                )
            }
        native + exam
    }
}

/**
 * Searchable text for one exam-grade question: prompt, canonical
 * answer, explanation, concept, tags, deck title and note (the
 * native haystack fields), plus every structured payload a learner
 * might search by — stimulus, options, items, pairs, blanks, word
 * bank, assertion/reason, diagram, parts, rubric, checklist, grid
 * and tier-2. Searching only the prompt would make a passage-set
 * question unfindable by its passage.
 */
private fun examSearchText(
    q: ExamQuestion,
    deckTitle: String,
    tags: List<String>,
    note: String?,
): String = buildString {
    append(q.question).append(' ').append(q.answer).append(' ')
    append(q.explanation.orEmpty()).append(' ')
    append(q.concept.orEmpty()).append(' ')
    append(tags.joinToString(" ")).append(' ')
    append(deckTitle).append(' ').append(note.orEmpty()).append(' ')
    append(q.stimulus.orEmpty()).append(' ')
    q.stimulusTable?.let { table ->
        append(table.columns.joinToString(" ")).append(' ')
        table.rows.forEach { append(it.joinToString(" ")).append(' ') }
    }
    q.stimulusChart?.let { chart ->
        append(chart.labels.joinToString(" ")).append(' ')
        append(chart.unit.orEmpty()).append(' ')
    }
    append(q.options.joinToString(" ")).append(' ')
    append(q.correctOptions.joinToString(" ")).append(' ')
    append(q.items.joinToString(" ")).append(' ')
    q.pairs.forEach { append(it.left).append(' ').append(it.right).append(' ') }
    append(q.blanks.joinToString(" ")).append(' ')
    append(q.wordBank.joinToString(" ")).append(' ')
    append(q.assertion.orEmpty()).append(' ')
    append(q.reason.orEmpty()).append(' ')
    append(q.diagram.orEmpty()).append(' ')
    q.parts.forEach { part ->
        append(part.label).append(' ').append(part.question).append(' ')
        append(part.answer).append(' ')
        append(part.options.joinToString(" ")).append(' ')
    }
    q.rubric.forEach { append(it.criterion).append(' ') }
    q.checklist.forEach { append(it.step).append(' ') }
    q.grid?.let { grid ->
        append(grid.rows.joinToString(" ")).append(' ')
        append(grid.columns.joinToString(" ")).append(' ')
        append(grid.correct.joinToString(" ")).append(' ')
    }
    q.tier2?.let { tier ->
        append(tier.question).append(' ')
        append(tier.options.joinToString(" ")).append(' ')
        append(tier.answer)
    }
}

/**
 * Type filter chips for the bank, in registry order: the native
 * nine always (the bank's long-standing filter row), plus each
 * exam-grade type actually present in [entries] — twenty extra
 * chips for types the library does not hold would bury the row,
 * but a present exam-grade type must be filterable.
 */
fun questionBankTypeFilters(
    entries: List<QuestionBankEntry>,
): List<String> {
    val present = entries.mapTo(HashSet()) { it.wireType }
    // Unification step 3 (study surface): the chip list derives
    // from the DECK_STUDY capability flags + deck-wire route —
    // native-route types always, preserved-route types only when
    // present — in registry order, as before.
    return QuestionTypeRegistry
        .typesFor(QuestionSurface.DECK_STUDY)
        .filter {
            it.deckWireRoute == DeckWireRoute.NATIVE ||
                it.wireName in present
        }
        .map { it.wireName }
}

/**
 * Question Bank search over native + exam-grade entries. Text
 * matches the precomputed haystack (normalised, every token must
 * hit, longest token first as in [queryCards]); [wireType] filters
 * to one of the 29 types when non-null. Authored/grouped order is
 * preserved — the bank is a browse surface, not a ranked queue.
 */
fun queryQuestionBank(
    entries: List<QuestionBankEntry>,
    text: String = "",
    wireType: String? = null,
): List<QuestionBankEntry> {
    val tokens = normalizeAnswerText(text).split(' ')
        .filter { it.isNotEmpty() }.distinct()
        .sortedByDescending { it.length }
    return entries.filter { entry ->
        if (wireType != null && entry.wireType != wireType) {
            return@filter false
        }
        tokens.all { it in entry.searchHaystack }
    }
}

/**
 * Card Browser over native + exam-grade entries: the same flag and
 * sort semantics [queryCards] applies to native cards (suspended
 * cards stay listed so they can be un-paused; NEW excludes
 * suspended; sorts tie-break on the cross-deck key), spanning the
 * whole deck pool the hub count already includes. AUTHORED keeps
 * [questionBankEntries] order (deck-grouped, exam-grade by authored
 * position). Exam-grade SRS joins by question id, so due / weak /
 * leech / lapses mean the same for both pools.
 */
fun queryCardBrowser(
    entries: List<QuestionBankEntry>,
    flag: CardFlag = CardFlag.ANY,
    sort: CardSort = CardSort.WEAKEST,
    nowMs: Long,
): List<QuestionBankEntry> {
    val filtered = entries.filter { entry ->
        when (flag) {
            CardFlag.ANY -> true
            CardFlag.BOOKMARKED -> entry.bookmarked
            CardFlag.SUSPENDED -> entry.suspended
            CardFlag.MASTERED -> entry.mastered
            CardFlag.DUE -> entry.isDueAt(nowMs)
            CardFlag.NEW -> entry.isNew && !entry.suspended
            CardFlag.WEAK -> isWeak(entry.srs)
            CardFlag.LEECH -> (entry.srs?.lapses ?: 0) >= LEECH_THRESHOLD
        }
    }
    return when (sort) {
        CardSort.AUTHORED -> filtered
        CardSort.WEAKEST -> filtered.sortedWith(
            compareByDescending<QuestionBankEntry> { weakness(it.srs) }
                .thenBy { it.key },
        )
        CardSort.MOST_LAPSED -> filtered.sortedWith(
            compareByDescending<QuestionBankEntry> { it.srs?.lapses ?: 0 }
                .thenBy { it.key },
        )
        CardSort.DUE_SOONEST -> filtered.sortedWith(
            compareBy<QuestionBankEntry> { it.srs?.dueMs ?: Long.MIN_VALUE }
                .thenBy { it.key },
        )
        CardSort.HARDEST -> filtered.sortedWith(
            compareByDescending<QuestionBankEntry> { it.difficulty.ordinal }
                .thenBy { it.key },
        )
        CardSort.NEWEST_SEEN -> filtered.sortedWith(
            compareByDescending<QuestionBankEntry> {
                it.srs?.lastReviewedMs ?: 0L
            }.thenBy { it.key },
        )
    }
}
