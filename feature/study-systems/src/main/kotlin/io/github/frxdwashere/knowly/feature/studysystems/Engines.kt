package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.Mulberry32
import io.github.frxdwashere.knowly.core.domain.isDue
import io.github.frxdwashere.knowly.core.domain.normalizeAnswerText
import io.github.frxdwashere.knowly.core.domain.seededShuffled
import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsStage

/**
 * Pure selection / analytics engines for Leeches, Weak Spots, Tag
 * Explorer, Question Bank, Card Browser and the repair queue, plus
 * queue builders for Exam / Cram / Arena / Focus. No clock, no I/O:
 * `nowMs` and seeds are injected, so every result is reproducible
 * and unit-testable. Suspended cards are excluded from study queues
 * (Cram ignores the schedule, not the learner's pause — web parity)
 * but stay visible in Leeches/Browser so they can be un-paused.
 */

// ---------------------------------------------------------------- Leeches

data class LeechItem(val card: StudyCard, val lapses: Int, val weakness: Double)

/** Web `collectLeeches`: lapses >= [threshold], worst first. Suspended included. */
fun collectLeeches(cards: List<StudyCard>, threshold: Int = LEECH_THRESHOLD): List<LeechItem> =
    cards.mapNotNull { c ->
        val srs = c.srs ?: return@mapNotNull null
        if (srs.reps <= 0 || srs.lapses < threshold.coerceAtLeast(1)) null
        else LeechItem(c, srs.lapses, weakness(srs))
    }.sortedWith(compareByDescending<LeechItem> { it.lapses }
        .thenByDescending { it.weakness }.thenBy { it.card.key })

/** Web `collectWeak` / `leechDrill`: shaky active cards, weakest first. */
fun collectWeak(cards: List<StudyCard>, limit: Int = 200): List<StudyCard> =
    cards.filter { !it.suspended && isWeak(it.srs) }
        .sortedWith(compareByDescending<StudyCard> { weakness(it.srs) }.thenBy { it.key })
        .take(limit.coerceAtLeast(0))

// ------------------------------------------------------------- Weak spots

data class WeakSpot(
    val concept: String,
    val correct: Int,
    val total: Int,
    /** 0..100 */
    val accuracyPercent: Double,
    val weakCards: Int,
    val leechCards: Int,
)

/**
 * Concept weak spots from lifetime [Progress.conceptStats] (web
 * gradebook: minimum 3 attempts), joined with live weak/leech card
 * counts per concept. Concepts with weak cards but no recorded
 * attempts yet still surface (accuracy = -1 sentinel is avoided;
 * they sort after measured spots and report total = 0).
 */
/**
 * Lifetime concept stats keyed by trimmed concept, merging keys
 * that differ only by padding. Writers record the authored concept
 * verbatim (" Cells " from an imported deck), while every reader
 * groups cards by trimmed concept — an untrimmed lookup silently
 * dropped the measured stat, and "Cells" / " Cells " split one
 * concept's attempts across two rows. Blank concepts carry no
 * identity and are dropped, as the card grouping drops them.
 * Case stays distinct, matching concept-row identity elsewhere.
 */
internal fun trimmedConceptStats(
    progress: Progress,
): Map<String, ConceptStat> {
    val merged = LinkedHashMap<String, ConceptStat>()
    for ((concept, stat) in progress.conceptStats) {
        val key = concept.trim()
        if (key.isEmpty()) continue
        val previous = merged[key]
        merged[key] = if (previous == null) {
            stat
        } else {
            ConceptStat(
                correct = previous.correct + stat.correct,
                total = previous.total + stat.total,
            )
        }
    }
    return merged
}

fun weakSpots(progress: Progress, cards: List<StudyCard>, limit: Int = 20): List<WeakSpot> {
    val byConcept = cards.filter { !it.suspended }
        .groupBy { it.question.concept?.trim().orEmpty() }
    val stats = trimmedConceptStats(progress)
    val concepts = (stats.keys + byConcept.keys)
        .filter { it.isNotEmpty() }.toSet()
    return concepts.mapNotNull { concept ->
        val stat = stats[concept]
        val group = byConcept[concept].orEmpty()
        val weak = group.count { isWeak(it.srs) }
        val leeches = group.count { (it.srs?.lapses ?: 0) >= LEECH_THRESHOLD }
        val measured = stat != null && stat.total >= 3
        if (!measured && weak == 0) return@mapNotNull null
        WeakSpot(
            concept = concept,
            correct = stat?.correct?.coerceAtLeast(0) ?: 0,
            total = stat?.total?.coerceAtLeast(0) ?: 0,
            accuracyPercent = if (stat != null && stat.total > 0)
                stat.correct.coerceIn(0, stat.total) * 100.0 / stat.total else 100.0,
            weakCards = weak, leechCards = leeches,
        )
    }.sortedWith(compareBy<WeakSpot> { if (it.total >= 3) 0 else 1 }
        .thenBy { it.accuracyPercent }
        .thenByDescending { it.weakCards + it.leechCards }
        .thenBy { it.concept.lowercase() })
        .take(limit.coerceAtLeast(0))
}

// ------------------------------------------------------------ Tag explorer

data class TagStat(
    val tag: String,
    val cardCount: Int,
    val deckCount: Int,
    val dueCount: Int,
    val weakCount: Int,
    val masteredCount: Int,
    val suspendedCount: Int,
)

/** One card as Tag Explorer counts it, native or exam-grade. */
private data class TagRow(
    val deckId: DeckId,
    val tags: List<String>,
    val srs: SrsCard?,
    val mastered: Boolean,
    val suspended: Boolean,
) {
    fun isDueAt(nowMs: Long): Boolean = !suspended && isDue(srs, nowMs)
}

private fun aggregateTagStats(rows: List<TagRow>, nowMs: Long): List<TagStat> {
    val byTag = mutableMapOf<String, MutableList<TagRow>>()
    for (row in rows) {
        // Trim + de-duplicate per card: "bio" and " bio " on one
        // card are one membership, never two counts.
        for (tag in row.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()) {
            byTag.getOrPut(tag) { mutableListOf() }.add(row)
        }
    }
    return byTag.map { (tag, group) ->
        TagStat(tag, group.size, group.map { it.deckId }.toSet().size,
            group.count { it.isDueAt(nowMs) }, group.count { isWeak(it.srs) },
            group.count { it.mastered }, group.count { it.suspended })
    }.sortedWith(compareByDescending<TagStat> { it.cardCount }.thenBy { it.tag.lowercase() })
}

/** Native-only tag counts over an explicit card list. */
fun tagStats(cards: List<StudyCard>, nowMs: Long): List<TagStat> =
    aggregateTagStats(
        cards.map { TagRow(it.deckId, it.allTags, it.srs, it.mastered, it.suspended) },
        nowMs,
    )

/**
 * Tag Explorer counts over the whole deck pool: native questions
 * plus preserved exam-grade questions, matching the hub / stats /
 * Question Bank / Card Browser counts (a native-only list silently
 * undercounted every tag an exam-grade question carries, and hid
 * exam-only tags entirely). Exam-grade rows join their deck's
 * SRS/flag state by question id, exactly as stats count them;
 * duplicate refs and refs colliding with a native id never
 * double-count, and refs to a deck outside the library are
 * excluded. Identity-only refs (no parsed content) still count
 * under their deck tags, as they count in stats; only their
 * question tags are unknown. No search haystacks are built — this
 * is a counting pass, not a browse surface.
 */
fun StudyLibrary.tagStats(nowMs: Long): List<TagStat> {
    val examByDeck = examGrade.groupBy { it.deckId }
    val rows = decks.flatMap { deck ->
        val nativeIds = deck.questions.mapTo(HashSet()) { it.id }
        val native = deck.questions.map { q ->
            TagRow(
                deckId = deck.id, tags = q.tags + deck.tags,
                srs = deck.srs[q.id], mastered = q.id in deck.masteredIds,
                suspended = q.id in deck.suspended,
            )
        }
        val seen = HashSet<QuestionId>()
        val exam = examByDeck[deck.id].orEmpty()
            .filter { it.questionId !in nativeIds }
            .filter { seen.add(it.questionId) }
            .map { ref ->
                TagRow(
                    deckId = deck.id,
                    tags = ref.question?.tags.orEmpty() + deck.tags,
                    srs = deck.srs[ref.questionId],
                    mastered = ref.questionId in deck.masteredIds,
                    suspended = ref.questionId in deck.suspended,
                )
            }
        native + exam
    }
    return aggregateTagStats(rows, nowMs)
}

/**
 * Native cards carrying [tag], trimmed on BOTH sides: [tagStats]
 * counts " bio " under "bio", so the drill filter must match the
 * same membership or a counted tag drills nothing. Case-insensitive,
 * as before.
 */
fun cardsForTag(cards: List<StudyCard>, tag: String): List<StudyCard> {
    val target = tag.trim()
    if (target.isEmpty()) return emptyList()
    return cards.filter { c ->
        c.allTags.any { it.trim().equals(target, ignoreCase = true) }
    }
}

/**
 * Native-only tag drill queue (legacy/native callers). The shell
 * drills [tagDrillEntries] over the whole pool instead.
 */
fun tagDrillCards(cards: List<StudyCard>, tag: String): List<StudyCard> =
    cardsForTag(cards, tag).filter { !it.suspended }

/**
 * Native-only weak-spot drill queue (legacy/native callers):
 * trimmed match, case-sensitive row identity. The shell drills
 * [conceptDrillEntries] over the whole pool instead.
 */
fun conceptDrillCards(cards: List<StudyCard>, concept: String): List<StudyCard> {
    val target = concept.trim()
    if (target.isEmpty()) return emptyList()
    return cards.filter { !it.suspended && it.question.concept?.trim() == target }
}

/** Trimmed, lower-cased tags with at least one drillable native card. */
fun drillableTagKeys(cards: List<StudyCard>): Set<String> =
    cards.filter { !it.suspended }
        .flatMap { it.allTags }
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()

/** Trimmed concepts with at least one drillable native card. */
fun drillableConcepts(cards: List<StudyCard>): Set<String> =
    cards.filter { !it.suspended }
        .mapNotNull { it.question.concept?.trim()?.takeIf { c -> c.isNotEmpty() } }
        .toSet()

// ------------------------------------------------- Question bank / browser

enum class CardSort { AUTHORED, WEAKEST, MOST_LAPSED, DUE_SOONEST, HARDEST, NEWEST_SEEN }
enum class CardFlag { ANY, BOOKMARKED, SUSPENDED, MASTERED, DUE, NEW, WEAK, LEECH }

data class CardQuery(
    val text: String = "",
    val deckIds: Set<String> = emptySet(),
    val types: Set<QuestionType> = emptySet(),
    val difficulties: Set<Difficulty> = emptySet(),
    val stages: Set<SrsStage> = emptySet(),
    val tags: Set<String> = emptySet(),
    val concept: String? = null,
    val subject: String? = null,
    val flag: CardFlag = CardFlag.ANY,
    val sort: CardSort = CardSort.AUTHORED,
    val includeSuspended: Boolean = true,
)

/** Normalised searchable text for one card; see [queryCards]. */
private fun cardSearchHaystack(c: StudyCard): String =
    normalizeAnswerText(buildString {
        append(c.question.question).append(' ').append(c.question.canonicalAnswer())
        append(' ').append(c.question.explanation.orEmpty())
        append(' ').append(c.question.concept.orEmpty())
        append(' ').append(c.allTags.joinToString(" "))
        append(' ').append(c.deckTitle).append(' ').append(c.note.orEmpty())
    })

/**
 * Precomputed [cardSearchHaystack]s for one exact [cards] list
 * instance, aligned by index. Building a haystack joins seven fields
 * and runs lowercase + two regex passes over the result; doing that
 * for every card on every Question Bank keystroke (on the main
 * thread, in composition) was the typing jank on a full library.
 * Build once off the main thread ([buildCardSearchIndex]), then each
 * keystroke is a substring scan with no per-card allocation.
 *
 * Identity, not equality, ties an index to its cards: a rebuilt list
 * (new library emission, bookmark toggle) never silently reuses
 * haystacks computed for different card objects — [queryCards]
 * ignores a mismatched index and computes haystacks directly, which
 * is exactly the pre-index behaviour.
 */
class CardSearchIndex internal constructor(
    internal val cards: List<StudyCard>,
    internal val haystacks: List<String>,
)

/**
 * Retained-text budget for a [CardSearchIndex]. The index duplicates
 * the library's searchable text (normalised) for as long as the
 * caller holds it, so it is capped rather than unbounded: past
 * [maxChars] this returns null and search falls back to computing
 * haystacks per query. 8M chars is far beyond a school library
 * (thousands of cards) while bounding retention on low-end devices.
 */
const val MAX_CARD_SEARCH_INDEX_CHARS: Int = 8_000_000

fun buildCardSearchIndex(
    cards: List<StudyCard>,
    maxChars: Int = MAX_CARD_SEARCH_INDEX_CHARS,
): CardSearchIndex? {
    val haystacks = ArrayList<String>(cards.size)
    var totalChars = 0L
    for (card in cards) {
        val haystack = cardSearchHaystack(card)
        totalChars += haystack.length
        if (totalChars > maxChars) return null
        haystacks += haystack
    }
    return CardSearchIndex(cards, haystacks)
}

/**
 * Question Bank + Card Browser search. Text matches question, answer,
 * explanation, concept, tags, deck title and note (normalised, every
 * token must hit). Pass a [CardSearchIndex] built for this exact
 * [cards] list to skip per-card haystack construction (the
 * per-keystroke path); without one, haystacks are computed inline.
 */
fun queryCards(
    cards: List<StudyCard>,
    query: CardQuery,
    nowMs: Long,
    index: CardSearchIndex? = null,
): List<StudyCard> {
    // Distinct, longest first: the longest token is usually the most
    // selective, so a non-matching card fails on the first scan
    // instead of after every short token has hit.
    val tokens = normalizeAnswerText(query.text).split(' ')
        .filter { it.isNotEmpty() }.distinct()
        .sortedByDescending { it.length }
    val haystacks = index?.takeIf { it.cards === cards }?.haystacks
    val filtered = cards.filterIndexed { position, c ->
        if (!query.includeSuspended && c.suspended) return@filterIndexed false
        if (query.deckIds.isNotEmpty() && c.deckId.value !in query.deckIds) return@filterIndexed false
        if (query.types.isNotEmpty() && c.question.type !in query.types) return@filterIndexed false
        if (query.difficulties.isNotEmpty() && c.question.difficulty !in query.difficulties) return@filterIndexed false
        if (query.stages.isNotEmpty() && c.stage !in query.stages) return@filterIndexed false
        if (query.tags.isNotEmpty() && c.allTags.none { t -> query.tags.any { it.equals(t, true) } }) return@filterIndexed false
        if (query.concept != null && !c.question.concept.orEmpty().equals(query.concept, true)) return@filterIndexed false
        if (query.subject != null && !c.subject.equals(query.subject, true)) return@filterIndexed false
        val flagOk = when (query.flag) {
            CardFlag.ANY -> true
            CardFlag.BOOKMARKED -> c.bookmarked
            CardFlag.SUSPENDED -> c.suspended
            CardFlag.MASTERED -> c.mastered
            CardFlag.DUE -> c.isDueAt(nowMs)
            CardFlag.NEW -> c.isNew && !c.suspended
            CardFlag.WEAK -> isWeak(c.srs)
            CardFlag.LEECH -> (c.srs?.lapses ?: 0) >= LEECH_THRESHOLD
        }
        if (!flagOk) return@filterIndexed false
        if (tokens.isEmpty()) {
            true
        } else {
            val hay = haystacks?.get(position) ?: cardSearchHaystack(c)
            tokens.all { it in hay }
        }
    }
    return when (query.sort) {
        CardSort.AUTHORED -> filtered
        CardSort.WEAKEST -> filtered.sortedWith(
            compareByDescending<StudyCard> { weakness(it.srs) }.thenBy { it.key })
        CardSort.MOST_LAPSED -> filtered.sortedWith(
            compareByDescending<StudyCard> { it.srs?.lapses ?: 0 }.thenBy { it.key })
        CardSort.DUE_SOONEST -> filtered.sortedWith(
            compareBy<StudyCard> { it.srs?.dueMs ?: Long.MIN_VALUE }.thenBy { it.key })
        CardSort.HARDEST -> filtered.sortedWith(
            compareByDescending<StudyCard> { it.question.difficulty.ordinal }.thenBy { it.key })
        CardSort.NEWEST_SEEN -> filtered.sortedWith(
            compareByDescending<StudyCard> { it.srs?.lastReviewedMs ?: 0L }.thenBy { it.key })
    }
}

/** One page of a browser result; [total] is the unpaged count. */
data class CardPage(val items: List<StudyCard>, val total: Int, val page: Int, val pageSize: Int) {
    val pageCount: Int get() = if (pageSize <= 0) 0 else (total + pageSize - 1) / pageSize
}

fun paginate(cards: List<StudyCard>, page: Int, pageSize: Int = 50): CardPage {
    val size = pageSize.coerceIn(1, 500)
    val safePage = page.coerceAtLeast(0)
    val from = (safePage.toLong() * size).coerceAtMost(cards.size.toLong()).toInt()
    return CardPage(cards.drop(from).take(size), cards.size, safePage, size)
}

// ------------------------------------------------------------ Repair queue

enum class RepairReason { LEECH, WEAK, OVERDUE, LOW_EASE, BOOKMARKED_WEAK, WEAK_CONCEPT }

data class RepairItem(val card: StudyCard, val priority: Double, val reasons: List<RepairReason>)

/**
 * The repair queue: one de-duplicated, priority-ordered list merging
 * leeches, weak cards, overdue weak cards and cards in measured weak
 * concepts. Suspended cards are excluded (repairing a paused card
 * would fight the learner's pause; un-pause from Leeches instead).
 */
fun repairQueue(
    cards: List<StudyCard>,
    progress: Progress,
    nowMs: Long,
    limit: Int = 30,
): List<RepairItem> {
    val weakConcepts = weakSpots(progress, cards, limit = 50)
        .filter { it.total >= 3 && it.accuracyPercent < 70.0 }
        .map { it.concept.lowercase() }.toSet()
    return cards.filter { !it.suspended }.mapNotNull { c ->
        val srs = c.srs
        val reasons = mutableListOf<RepairReason>()
        var priority = weakness(srs)
        if (srs != null && srs.lapses >= LEECH_THRESHOLD) { reasons += RepairReason.LEECH; priority += 10.0 }
        if (isWeak(srs)) reasons += RepairReason.WEAK
        if (srs != null && srs.reps > 0 && srs.dueMs < nowMs && isWeak(srs)) {
            reasons += RepairReason.OVERDUE
            priority += minOf(5.0, (nowMs - srs.dueMs).toDouble() / 86_400_000.0)
        }
        if (srs != null && srs.reps > 0 && srs.ease.isFinite() && srs.ease < 2.0) {
            reasons += RepairReason.LOW_EASE; priority += 2.0
        }
        if (c.bookmarked && isWeak(srs)) { reasons += RepairReason.BOOKMARKED_WEAK; priority += 1.0 }
        if (c.question.concept?.trim()?.lowercase() in weakConcepts && !c.mastered) {
            reasons += RepairReason.WEAK_CONCEPT; priority += 1.5
        }
        if (reasons.isEmpty()) null else RepairItem(c, priority, reasons.distinct())
    }.sortedWith(compareByDescending<RepairItem> { it.priority }.thenBy { it.card.key })
        .take(limit.coerceAtLeast(0))
}

// ------------------------------------------------------------ Queue builders

enum class CramOrder { RANDOM, WEAKEST, UNSEEN }

/** Web Cram: schedule-free blitz; suspended excluded, seeded shuffle. */
fun cramQueue(
    cards: List<StudyCard>,
    order: CramOrder = CramOrder.RANDOM,
    count: Int = 20,
    seed: Int = 0,
): List<StudyCard> {
    val active = cards.filter { !it.suspended }
    val ordered = when (order) {
        CramOrder.RANDOM -> active.seededShuffled(Mulberry32(seed))
        CramOrder.WEAKEST -> active.sortedWith(
            compareByDescending<StudyCard> { weakness(it.srs) + if (it.isNew) 0.5 else 0.0 }
                .thenBy { it.key })
        CramOrder.UNSEEN -> active.sortedWith(
            compareByDescending<StudyCard> { if (it.isNew) 1 else 0 }.thenBy { it.key })
            .let { sorted ->
                val unseen = sorted.filter { it.isNew }.seededShuffled(Mulberry32(seed))
                val seen = sorted.filter { !it.isNew }.seededShuffled(Mulberry32(seed xor 0x5f3759df))
                unseen + seen
            }
    }
    return if (count <= 0) ordered else ordered.take(count)
}

/**
 * Arena queue: due + weak cards first (shuffled within tier), then
 * the rest shuffled — a duel against what is actually shaky, never a
 * fixed authored order.
 */
fun arenaQueue(cards: List<StudyCard>, nowMs: Long, count: Int = 20, seed: Int = 0): List<StudyCard> {
    val active = cards.filter { !it.suspended }
    val rng = Mulberry32(seed)
    // Seen-and-due or weak first; brand-new cards are "due" by
    // definition but must not crowd out the shaky ones in a duel.
    val hot = active.filter { (!it.isNew && it.isDueAt(nowMs)) || isWeak(it.srs) }
        .seededShuffled(rng)
    val hotSet = hot.toHashSet()
    val rest = active.filter { it !in hotSet }.seededShuffled(rng)
    val all = hot + rest
    return if (count <= 0) all else all.take(count)
}

/** Focus queue: due first (oldest due), then weak, then new. */
fun focusQueue(cards: List<StudyCard>, nowMs: Long, count: Int = 50): List<StudyCard> {
    val active = cards.filter { !it.suspended }
    val due = active.filter { !it.isNew && it.isDueAt(nowMs) }
        .sortedBy { it.srs?.dueMs ?: Long.MAX_VALUE }
    val dueSet = due.toHashSet()
    val weak = collectWeak(active).filter { it !in dueSet }
    val weakSet = weak.toHashSet()
    val fresh = active.filter { it.isNew && it !in weakSet }
    val all = (due + weak + fresh).distinctBy { it.key }
    return if (count <= 0) all else all.take(count)
}

data class ExamBlueprint(
    val count: Int = 30,
    val deckIds: Set<String> = emptySet(),
    val types: Set<QuestionType> = emptySet(),
    val tags: Set<String> = emptySet(),
    /** Relative difficulty mix; missing = 1.0. Zero excludes that band. */
    val difficultyWeights: Map<Difficulty, Double> = emptyMap(),
    val includeSuspended: Boolean = false,
    val seed: Int = 0,
)

/**
 * Exam paper assembly: stratified sampling so the paper mirrors the
 * requested difficulty mix and spreads across question types instead
 * of clumping, with question order shuffled by seed. Deterministic
 * for a given (cards, blueprint) pair; never duplicates a card.
 */
fun assembleExam(cards: List<StudyCard>, blueprint: ExamBlueprint): List<StudyCard> {
    val pool = cards.filter { c ->
        (blueprint.includeSuspended || !c.suspended) &&
            (blueprint.deckIds.isEmpty() || c.deckId.value in blueprint.deckIds) &&
            (blueprint.types.isEmpty() || c.question.type in blueprint.types) &&
            (blueprint.tags.isEmpty() || c.allTags.any { t -> blueprint.tags.any { it.equals(t, true) } })
    }
    if (pool.isEmpty() || blueprint.count <= 0) return emptyList()
    val rng = Mulberry32(blueprint.seed)
    // Shuffle inside each difficulty band, then interleave bands by
    // weighted round-robin so early paper positions are not all easy.
    val bands = Difficulty.entries.mapNotNull { d ->
        val weight = blueprint.difficultyWeights[d] ?: 1.0
        if (weight <= 0.0) return@mapNotNull null
        val band = pool.filter { it.question.difficulty == d }
            .groupBy { it.question.type }.values
            .flatMap { it.seededShuffled(rng) }
            .seededShuffled(rng)
        if (band.isEmpty()) null else Triple(d, weight, ArrayDeque(band))
    }.toMutableList()
    val picked = mutableListOf<StudyCard>()
    val credit = bands.associate { it.first to 0.0 }.toMutableMap()
    while (picked.size < blueprint.count && bands.any { it.third.isNotEmpty() }) {
        for ((difficulty, weight, queue) in bands) {
            credit[difficulty] = (credit[difficulty] ?: 0.0) + weight
        }
        val next = bands.filter { it.third.isNotEmpty() }
            .maxByOrNull { credit[it.first] ?: 0.0 } ?: break
        credit[next.first] = (credit[next.first] ?: 0.0) - bands.sumOf { it.second }
        picked += next.third.removeFirst()
    }
    // Final paper order shuffled: bands must not leak as ordering.
    return picked.seededShuffled(Mulberry32(blueprint.seed xor 0x27d4eb2d))
}
