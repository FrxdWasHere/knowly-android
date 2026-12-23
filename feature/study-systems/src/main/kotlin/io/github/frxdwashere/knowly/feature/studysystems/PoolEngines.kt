package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.Mulberry32
import io.github.frxdwashere.knowly.core.domain.seededShuffled
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Progress

/**
 * Whole-pool analytics and queue selection: the Leeches / Weak
 * Spots / Repair surfaces, the Cram / Arena / Focus queues and
 * Exam assembly over
 * [QuestionBankEntry] rows (native nine-type plus preserved
 * exam-grade deck questions), mirroring the native engines in
 * `Engines.kt` semantics exactly — same suspended handling, same
 * ordering, same tie-breaks, same seeded shuffles — so a deck's
 * exam-grade cards stop being invisible on the fix-your-weakness
 * and practice surfaces while hub counts, stats, Question Bank and
 * Card Browser already include them. SRS/flags join by question id
 * for both pools, so weak / leech / due mean the same thing on
 * either side.
 *
 * The drill sitting itself still grades native questions only
 * (exam-grade questions sit through deck practice / Daily Review
 * papers); these engines only decide what the learner sees and how
 * it ranks. Callers derive entries with
 * `questionBankEntries(includeSearchHaystack = false)` — analytics
 * never search, so they must not pay the per-card haystack
 * normalisation the bank's keystroke path needs.
 *
 * Every engine is a single pass with counters, never per-group card
 * lists: on a full library the group-by-then-count shape allocated a
 * list per tag/concept on the composition path.
 */

data class PoolLeechItem(
    val entry: QuestionBankEntry,
    val lapses: Int,
    val weakness: Double,
)

/** [collectLeeches] over the whole pool. Suspended included. */
fun collectPoolLeeches(
    entries: List<QuestionBankEntry>,
    threshold: Int = LEECH_THRESHOLD,
): List<PoolLeechItem> {
    val floor = threshold.coerceAtLeast(1)
    return entries.mapNotNull { entry ->
        val srs = entry.srs ?: return@mapNotNull null
        if (srs.reps <= 0 || srs.lapses < floor) null
        else PoolLeechItem(entry, srs.lapses, weakness(srs))
    }.sortedWith(
        compareByDescending<PoolLeechItem> { it.lapses }
            .thenByDescending { it.weakness }
            .thenBy { it.entry.key },
    )
}

/** [weakSpots] over the whole pool (concept from either pool). */
fun poolWeakSpots(
    progress: Progress,
    entries: List<QuestionBankEntry>,
    limit: Int = 20,
): List<WeakSpot> {
    // concept -> [weak, leech] over active (non-suspended) entries.
    val counts = HashMap<String, IntArray>()
    for (entry in entries) {
        if (entry.suspended) continue
        val concept = entry.concept?.trim().orEmpty()
        if (concept.isEmpty()) continue
        val weak = isWeak(entry.srs)
        val leech = (entry.srs?.lapses ?: 0) >= LEECH_THRESHOLD
        if (!weak && !leech) {
            // Still register the concept: a measured concept with no
            // weak cards surfaces on accuracy alone, exactly as the
            // native engine's group-by did.
            counts.getOrPut(concept) { IntArray(2) }
            continue
        }
        val bucket = counts.getOrPut(concept) { IntArray(2) }
        if (weak) bucket[0]++
        if (leech) bucket[1]++
    }
    val concepts = HashSet<String>(counts.keys)
    for (key in progress.conceptStats.keys) {
        val concept = key.trim()
        if (concept.isNotEmpty()) concepts += concept
    }
    return concepts.mapNotNull { concept ->
        val stat = progress.conceptStats[concept]
        val bucket = counts[concept]
        val weak = bucket?.get(0) ?: 0
        val leeches = bucket?.get(1) ?: 0
        val measured = stat != null && stat.total >= 3
        if (!measured && weak == 0) return@mapNotNull null
        WeakSpot(
            concept = concept,
            correct = stat?.correct?.coerceAtLeast(0) ?: 0,
            total = stat?.total?.coerceAtLeast(0) ?: 0,
            accuracyPercent = if (stat != null && stat.total > 0)
                stat.correct.coerceIn(0, stat.total) * 100.0 / stat.total
            else 100.0,
            weakCards = weak, leechCards = leeches,
        )
    }.sortedWith(
        compareBy<WeakSpot> { if (it.total >= 3) 0 else 1 }
            .thenBy { it.accuracyPercent }
            .thenByDescending { it.weakCards + it.leechCards }
            .thenBy { it.concept.lowercase() },
    ).take(limit.coerceAtLeast(0))
}

data class PoolRepairItem(
    val entry: QuestionBankEntry,
    val priority: Double,
    val reasons: List<RepairReason>,
)

/** [repairQueue] over the whole pool. Suspended excluded. */
fun poolRepairQueue(
    entries: List<QuestionBankEntry>,
    progress: Progress,
    nowMs: Long,
    limit: Int = 30,
): List<PoolRepairItem> {
    val weakConcepts = poolWeakSpots(progress, entries, limit = 50)
        .filter { it.total >= 3 && it.accuracyPercent < 70.0 }
        .map { it.concept.lowercase() }.toSet()
    return entries.filter { !it.suspended }.mapNotNull { entry ->
        val srs = entry.srs
        val reasons = mutableListOf<RepairReason>()
        var priority = weakness(srs)
        if (srs != null && srs.lapses >= LEECH_THRESHOLD) {
            reasons += RepairReason.LEECH; priority += 10.0
        }
        if (isWeak(srs)) reasons += RepairReason.WEAK
        if (srs != null && srs.reps > 0 && srs.dueMs < nowMs &&
            isWeak(srs)
        ) {
            reasons += RepairReason.OVERDUE
            priority += minOf(
                5.0, (nowMs - srs.dueMs).toDouble() / 86_400_000.0,
            )
        }
        if (srs != null && srs.reps > 0 && srs.ease.isFinite() &&
            srs.ease < 2.0
        ) {
            reasons += RepairReason.LOW_EASE; priority += 2.0
        }
        if (entry.bookmarked && isWeak(srs)) {
            reasons += RepairReason.BOOKMARKED_WEAK; priority += 1.0
        }
        if (entry.concept?.trim()?.lowercase() in weakConcepts &&
            !entry.mastered
        ) {
            reasons += RepairReason.WEAK_CONCEPT; priority += 1.5
        }
        if (reasons.isEmpty()) null
        else PoolRepairItem(entry, priority, reasons.distinct())
    }.sortedWith(
        compareByDescending<PoolRepairItem> { it.priority }
            .thenBy { it.entry.key },
    ).take(limit.coerceAtLeast(0))
}

// ---------------------------------------------------------- Queue builders

/**
 * [cramQueue] over the whole pool: schedule-free blitz selection,
 * suspended excluded, seeded shuffle. Selection spans native +
 * exam-grade; the sitting still grades the native subset (see the
 * file header), so an exam-grade card in the selected queue is
 * visible in the preview and displaces a lower-ranked native card
 * exactly as it does in the Repair queue — it is never silently
 * backfilled past.
 */
fun poolCramQueue(
    entries: List<QuestionBankEntry>,
    order: CramOrder = CramOrder.RANDOM,
    count: Int = 20,
    seed: Int = 0,
): List<QuestionBankEntry> {
    val active = entries.filter { !it.suspended }
    val ordered = when (order) {
        CramOrder.RANDOM -> active.seededShuffled(Mulberry32(seed))
        CramOrder.WEAKEST -> active.sortedWith(
            compareByDescending<QuestionBankEntry> {
                weakness(it.srs) + if (it.isNew) 0.5 else 0.0
            }.thenBy { it.key },
        )
        CramOrder.UNSEEN -> {
            val unseen = active.filter { it.isNew }
                .seededShuffled(Mulberry32(seed))
            val seen = active.filter { !it.isNew }
                .seededShuffled(Mulberry32(seed xor 0x5f3759df))
            unseen + seen
        }
    }
    return if (count <= 0) ordered else ordered.take(count)
}

/**
 * [arenaQueue] over the whole pool: seen-and-due or weak entries
 * first (shuffled within tier, one RNG stream across both tiers as
 * in the native engine), then the rest shuffled. Suspended
 * excluded; brand-new entries never crowd out the shaky ones.
 */
fun poolArenaQueue(
    entries: List<QuestionBankEntry>,
    nowMs: Long,
    count: Int = 20,
    seed: Int = 0,
): List<QuestionBankEntry> {
    val active = entries.filter { !it.suspended }
    val rng = Mulberry32(seed)
    val hot = active.filter {
        (!it.isNew && it.isDueAt(nowMs)) || isWeak(it.srs)
    }.seededShuffled(rng)
    val hotKeys = hot.mapTo(HashSet()) { it.key }
    val rest = active.filter { it.key !in hotKeys }.seededShuffled(rng)
    val all = hot + rest
    return if (count <= 0) all else all.take(count)
}

/**
 * [focusQueue] over the whole pool: due first (oldest due), then
 * weak (weakest first, same 200 cap as the native engine's
 * `collectWeak`), then new. Suspended excluded, de-duplicated by
 * cross-deck key.
 */
fun poolFocusQueue(
    entries: List<QuestionBankEntry>,
    nowMs: Long,
    count: Int = 50,
): List<QuestionBankEntry> {
    val active = entries.filter { !it.suspended }
    val due = active.filter { !it.isNew && it.isDueAt(nowMs) }
        .sortedBy { it.srs?.dueMs ?: Long.MAX_VALUE }
    val dueKeys = due.mapTo(HashSet()) { it.key }
    // Cap before excluding the due tier, exactly as the native
    // engine's collectWeak(active).filter { it !in dueSet } does.
    val weak = active.filter { isWeak(it.srs) }
        .sortedWith(
            compareByDescending<QuestionBankEntry> { weakness(it.srs) }
                .thenBy { it.key },
        )
        .take(200)
        .filter { it.key !in dueKeys }
    val weakKeys = weak.mapTo(HashSet()) { it.key }
    val fresh = active.filter { it.isNew && it.key !in weakKeys }
    val all = (due + weak + fresh).distinctBy { it.key }
    return if (count <= 0) all else all.take(count)
}

/**
 * [assembleExam] over the whole pool: stratified sampling across
 * native + preserved exam-grade questions, so an exam-grade card
 * in a deck competes for paper slots by difficulty band and type
 * spread exactly as a native card does instead of being invisible
 * to assembly while hub counts include it. Same blueprint
 * semantics as the native engine — suspended excluded unless the
 * blueprint includes them, deck/tag filters, difficulty weights
 * (zero excludes the band), weighted round-robin across bands,
 * seeded shuffles, never a duplicate key. The blueprint's type
 * filter names native types only, so a type-filtered blueprint
 * matches entries by wire name and exam-grade types (which the
 * blueprint cannot name) do not pass it; the unfiltered blueprint
 * the shell builds spans all 29 types. Selection spans the pool;
 * the sitting still grades the native subset (see the file
 * header), with no backfill past the assembled paper.
 */
fun poolAssembleExam(
    entries: List<QuestionBankEntry>,
    blueprint: ExamBlueprint,
): List<QuestionBankEntry> {
    val typeWires = blueprint.types.mapTo(HashSet()) { it.wireName }
    val pool = entries.filter { entry ->
        (blueprint.includeSuspended || !entry.suspended) &&
            (blueprint.deckIds.isEmpty() ||
                entry.deckId.value in blueprint.deckIds) &&
            (typeWires.isEmpty() || entry.wireType in typeWires) &&
            (blueprint.tags.isEmpty() || entry.tags.any { tag ->
                blueprint.tags.any { it.equals(tag, true) }
            })
    }
    if (pool.isEmpty() || blueprint.count <= 0) return emptyList()
    val rng = Mulberry32(blueprint.seed)
    // Shuffle inside each difficulty band, then interleave bands by
    // weighted round-robin so early paper positions are not all easy.
    val bands = Difficulty.entries.mapNotNull { difficulty ->
        val weight = blueprint.difficultyWeights[difficulty] ?: 1.0
        if (weight <= 0.0) return@mapNotNull null
        val band = pool.filter { it.difficulty == difficulty }
            .groupBy { it.wireType }.values
            .flatMap { it.seededShuffled(rng) }
            .seededShuffled(rng)
        if (band.isEmpty()) null
        else Triple(difficulty, weight, ArrayDeque(band))
    }.toMutableList()
    val picked = mutableListOf<QuestionBankEntry>()
    val credit = bands.associate { it.first to 0.0 }.toMutableMap()
    while (picked.size < blueprint.count && bands.any { it.third.isNotEmpty() }) {
        for ((difficulty, weight, _) in bands) {
            credit[difficulty] = (credit[difficulty] ?: 0.0) + weight
        }
        val next = bands.filter { it.third.isNotEmpty() }
            .maxByOrNull { credit[it.first] ?: 0.0 } ?: break
        credit[next.first] =
            (credit[next.first] ?: 0.0) - bands.sumOf { it.second }
        picked += next.third.removeFirst()
    }
    // Final paper order shuffled: bands must not leak as ordering.
    return picked.seededShuffled(Mulberry32(blueprint.seed xor 0x27d4eb2d))
}
