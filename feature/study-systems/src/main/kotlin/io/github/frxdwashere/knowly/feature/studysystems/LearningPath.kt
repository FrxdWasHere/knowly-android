package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Progress

/**
 * Active learning paths. The core model deliberately does not carry
 * learning-path data (Deck.kt: it round-trips through backup
 * preservation), so a path here is *derived live* from real deck /
 * SRS / concept data — stages grouped by concept (fallback: tag,
 * then difficulty band), weakest stage first — and can be persisted
 * through [StudySystemsStore] once the data layer lands the table
 * (see INTEGRATION.md). Nothing is invented: a node is DONE only
 * when its cards are mastered or mature-and-not-weak, AVAILABLE
 * when every earlier stage is done, otherwise LOCKED.
 */
enum class PathNodeState { DONE, AVAILABLE, LOCKED }

data class PathNode(
    val id: String,
    val title: String,
    val cardKeys: List<String>,
    val state: PathNodeState,
    val doneCards: Int,
    val weakCards: Int,
    val estimatedMinutes: Int,
) {
    val totalCards: Int get() = cardKeys.size
    val fraction: Double get() = if (totalCards == 0) 1.0 else doneCards.toDouble() / totalCards
}

data class LearningPath(
    val id: String,
    val deckId: String,
    val title: String,
    val nodes: List<PathNode>,
) {
    val fraction: Double get() {
        val total = nodes.sumOf { it.totalCards }
        return if (total == 0) 0.0 else nodes.sumOf { it.doneCards }.toDouble() / total
    }
    val nextNode: PathNode? get() = nodes.firstOrNull { it.state == PathNodeState.AVAILABLE }
    val isComplete: Boolean get() = nodes.isNotEmpty() && nodes.all { it.state == PathNodeState.DONE }
}

private fun StudyCard.pathDone(): Boolean =
    mastered || (srs != null && srs.reps > 0 && !isWeak(srs) &&
        srs.intervalDays.isFinite() && srs.intervalDays >= 21.0)

/** Derive the active path for one deck from its live cards. */
fun deriveLearningPath(deck: Deck, progress: Progress = Progress()): LearningPath {
    val cards = deck.toStudyCards().filter { !it.suspended }
    return buildPath(deck.id.value, deck.title, cards, progress)
}

/** Derive a cross-deck path (e.g. one subject) from live cards. */
fun deriveLearningPath(
    id: String, title: String, cards: List<StudyCard>, progress: Progress = Progress(),
): LearningPath = buildPath(id, title, cards.filter { !it.suspended }, progress)

private fun buildPath(
    id: String, title: String, cards: List<StudyCard>, progress: Progress,
): LearningPath {
    if (cards.isEmpty()) return LearningPath(id, id, title, emptyList())
    val grouped = cards.groupBy { card ->
        card.question.concept?.trim()?.takeIf { it.isNotEmpty() }
            ?: card.allTags.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: card.question.difficulty.wireName
    }
    // Weakest measured concept first, then most weak cards, then name:
    // the path attacks what is actually dragging the learner.
    val ordered = grouped.entries.sortedWith(
        compareBy<Map.Entry<String, List<StudyCard>>> { entry ->
            val stat = progress.conceptStats[entry.key]
            if (stat != null && stat.total >= 3)
                stat.correct.coerceIn(0, stat.total).toDouble() / stat.total else 1.0
        }.thenByDescending { entry -> entry.value.count { isWeak(it.srs) } }
            .thenBy { it.key.lowercase() },
    )
    var earlierDone = true
    val nodes = ordered.map { (name, group) ->
        val done = group.count { it.pathDone() }
        val nodeDone = done == group.size
        val state = when {
            nodeDone -> PathNodeState.DONE
            earlierDone -> PathNodeState.AVAILABLE
            else -> PathNodeState.LOCKED
        }
        if (!nodeDone) earlierDone = false
        PathNode(
            id = "$id::$name", title = name,
            cardKeys = group.map { it.key }, state = state,
            doneCards = done, weakCards = group.count { isWeak(it.srs) },
            // ~45s per remaining card, at least a minute a node.
            estimatedMinutes = maxOf(1, ((group.size - done) * 3 + 3) / 4),
        )
    }
    return LearningPath(id = id, deckId = id, title = title, nodes = nodes)
}

/**
 * Repair a persisted path against the live library (web Feature 123
 * rule): drop dangling card refs and empty nodes, de-duplicate a
 * card to its first node, recompute states. Progress is derived, so
 * repair can never resurrect mastery a later miss cleared.
 */
fun repairLearningPath(path: LearningPath, library: List<StudyCard>): LearningPath {
    val byKey = library.associateBy { it.key }
    val seen = mutableSetOf<String>()
    var earlierDone = true
    val nodes = path.nodes.mapNotNull { node ->
        val keys = node.cardKeys.filter { it in byKey && seen.add(it) }
        if (keys.isEmpty()) return@mapNotNull null
        val group = keys.map { byKey.getValue(it) }
        val done = group.count { it.pathDone() }
        val nodeDone = done == group.size
        val state = when {
            nodeDone -> PathNodeState.DONE
            earlierDone -> PathNodeState.AVAILABLE
            else -> PathNodeState.LOCKED
        }
        if (!nodeDone) earlierDone = false
        node.copy(
            cardKeys = keys, state = state, doneCards = done,
            weakCards = group.count { isWeak(it.srs) },
            estimatedMinutes = maxOf(1, ((group.size - done) * 3 + 3) / 4),
        )
    }
    return path.copy(nodes = nodes)
}

/** Cards for the next available node, weakest first — the study queue. */
fun LearningPath.nextQueue(library: List<StudyCard>): List<StudyCard> {
    val node = nextNode ?: return emptyList()
    val byKey = library.associateBy { it.key }
    return node.cardKeys.mapNotNull { byKey[it] }
        .filter { !it.suspended }
        .sortedWith(compareByDescending<StudyCard> { weakness(it.srs) }.thenBy { it.key })
}
