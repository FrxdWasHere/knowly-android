package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.Progress

/**
 * Whole-pool analytics: the Leeches / Weak Spots / Repair
 * surfaces over [QuestionBankEntry] rows (native nine-type
 * plus preserved exam-grade deck questions), mirroring the native
 * engines in `Engines.kt` semantics exactly — same suspended
 * handling, same ordering, same tie-breaks — so a deck's exam-grade
 * cards stop being invisible on the fix-your-weakness surfaces while
 * hub counts, stats, Question Bank and Card Browser already include
 * them. SRS/flags join by question id for both pools, so weak /
 * leech / due mean the same thing on either side.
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
