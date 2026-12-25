package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnginesTest {
    private val now = 10_000_000L
    private val library = listOf(
        deck(
            questions = listOf(
                mc("leech", concept = "Cells", tags = listOf("bio")),
                mc("weak", concept = "Cells", tags = listOf("bio")),
                mc("fresh", concept = "Atoms", tags = listOf("chem")),
                mc("paused-leech", concept = "Cells"),
                mc("solid", concept = "Atoms", tags = listOf("chem")),
            ),
            srs = mapOf(
                "leech" to srs(lapses = 5, ease = 1.6, dueMs = now - 3 * 86_400_000L, streak = 0),
                "weak" to srs(lapses = 1, ease = 2.2, dueMs = now - 86_400_000L, streak = 0),
                "paused-leech" to srs(lapses = 4, ease = 1.8, streak = 0),
                "solid" to srs(lapses = 0, ease = 2.6, intervalDays = 30.0, dueMs = now + 86_400_000L, streak = 6),
            ),
            suspended = setOf("paused-leech"),
            bookmarks = setOf("weak"),
            tags = listOf("term-2"),
        ),
    )
    private val cards = library.toStudyCards()

    @Test fun leechesWorstFirstAndSuspendedVisible() {
        val leeches = collectLeeches(cards)
        assertEquals(listOf("leech", "paused-leech"), leeches.map { it.card.question.id.value })
        assertTrue(leeches[1].card.suspended)
    }

    @Test fun weakExcludesSuspendedAndUnseen() {
        assertEquals(
            listOf("leech", "weak"),
            collectWeak(cards).map { it.question.id.value },
        )
    }

    @Test fun weakSpotsNeedThreeAttemptsAndJoinLiveCards() {
        val spots = weakSpots(progressWithConcepts(), cards)
        assertEquals("Cells", spots.first().concept)
        assertEquals(20.0, spots.first().accuracyPercent, 0.001)
        assertEquals(2, spots.first().weakCards)
        assertTrue(spots.none { it.concept == "Tiny" })
    }

    @Test fun weakSpotsMergePaddedConceptStatKeys() {
        // Writers record the authored concept verbatim, so attempts
        // on " Cells " land under a padded key while cards group
        // under "Cells". The measured stat must join (and split
        // "Cells" / " Cells " keys merge), in both engines, or the
        // concept reads as unmeasured and Repair/Path ignore it.
        val progress = Progress(
            conceptStats = mapOf(
                " Cells " to ConceptStat(correct = 1, total = 4),
                "Cells" to ConceptStat(correct = 1, total = 6),
                "  " to ConceptStat(correct = 0, total = 9),
            ),
        )
        val spots = weakSpots(progress, cards)
        val cells = spots.single { it.concept == "Cells" }
        assertEquals(2, cells.correct)
        assertEquals(10, cells.total)
        assertEquals(20.0, cells.accuracyPercent, 0.001)
        assertTrue(spots.none { it.concept.isBlank() })
        val poolSpots = poolWeakSpots(
            progress,
            StudyLibrary(library, progress)
                .questionBankEntries(includeSearchHaystack = false),
        )
        assertEquals(
            cells,
            poolSpots.single { it.concept == "Cells" },
        )
        // Learning Path ordering joins the same merged stat: the
        // measured-weak concept leads the unmeasured one.
        val path = deriveLearningPath(
            "path", "Path",
            listOf(
                deck(
                    questions = listOf(
                        mc("a", concept = "Atoms"),
                        mc("b", concept = " Cells "),
                    ),
                ),
            ).toStudyCards(),
            progress,
        )
        assertEquals(
            listOf("Cells", "Atoms"),
            path.nodes.map { it.title },
        )
    }

    @Test fun tagStatsMergeDeckAndQuestionTags() {
        val tags = tagStats(cards, now).associateBy { it.tag }
        assertEquals(5, tags.getValue("term-2").cardCount)
        assertEquals(2, tags.getValue("bio").cardCount)
        assertEquals(2, cardsForTag(cards, "BIO").size)
    }

    @Test fun tagDrillTrimmedMatchExcludesSuspended() {
        // tagStats counts " bio " under "bio"; the drill queue must
        // match the same trimmed membership (both sides, any case),
        // and a suspended-only tag drills nothing (row inert).
        val padded = listOf(
            deck(
                questions = listOf(
                    mc("a", tags = listOf(" bio ")),
                    mc("b", tags = listOf("bio")),
                    mc("paused", tags = listOf("essay-only")),
                ),
                suspended = setOf("b", "paused"),
                tags = listOf(" deck-tag "),
            ),
        ).toStudyCards()
        assertEquals(
            listOf("a"),
            tagDrillCards(padded, " BIO ").map { it.question.id.value },
        )
        assertEquals(2, cardsForTag(padded, "bio").size)
        assertTrue(tagDrillCards(padded, "essay-only").isEmpty())
        assertTrue(tagDrillCards(padded, "  ").isEmpty())
        // Deck tags trim too; suspended-only tags are not drillable.
        assertEquals(setOf("bio", "deck-tag"), drillableTagKeys(padded))
    }

    @Test fun conceptDrillTrimmedMatchExcludesSuspended() {
        // poolWeakSpots groups by trimmed concept: " Cells " is the
        // "Cells" row and must drill. Case stays distinct, matching
        // row identity; suspended-only concepts drill nothing.
        val padded = listOf(
            deck(
                questions = listOf(
                    mc("a", concept = " Cells "),
                    mc("b", concept = "Cells"),
                    mc("lower", concept = "cells"),
                    mc("paused", concept = "Motion"),
                ),
                suspended = setOf("b", "paused"),
            ),
        ).toStudyCards()
        assertEquals(
            listOf("a"),
            conceptDrillCards(padded, " Cells ").map { it.question.id.value },
        )
        assertEquals(
            listOf("lower"),
            conceptDrillCards(padded, "cells").map { it.question.id.value },
        )
        assertTrue(conceptDrillCards(padded, "Motion").isEmpty())
        assertTrue(conceptDrillCards(padded, "  ").isEmpty())
        assertEquals(setOf("Cells", "cells"), drillableConcepts(padded))
    }

    @Test fun questionBankSearchAndFilters() {
        val byText = queryCards(
            cards, CardQuery(text = "question leech", includeSuspended = false), now)
        assertEquals(listOf("leech"), byText.map { it.question.id.value })
        val weakOnly = queryCards(cards, CardQuery(flag = CardFlag.WEAK, sort = CardSort.WEAKEST), now)
        assertEquals("leech", weakOnly.first().question.id.value)
        val chem = queryCards(cards, CardQuery(tags = setOf("chem")), now)
        assertEquals(2, chem.size)
        val page = paginate(cards, page = 1, pageSize = 2)
        assertEquals(5, page.total); assertEquals(3, page.pageCount); assertEquals(2, page.items.size)
    }

    @Test fun searchIndexMatchesUnindexedQuery() {
        val index = buildCardSearchIndex(cards)
        // Question, answer, concept, tag, deck title, punctuation and
        // duplicate-token queries must agree with the inline path.
        listOf(
            "question leech", "right-weak", "cells", "chem", "deck",
            "Question, LEECH!", "leech leech leech", "no-such-token", "",
        ).forEach { text ->
            val query = CardQuery(text = text)
            assertEquals(
                "text=$text",
                queryCards(cards, query, now).map { it.key },
                queryCards(cards, query, now, index).map { it.key },
            )
        }
        // Filters/sort still apply on the indexed path.
        val weak = CardQuery(text = "cells", flag = CardFlag.WEAK, sort = CardSort.WEAKEST)
        assertEquals(
            queryCards(cards, weak, now).map { it.key },
            queryCards(cards, weak, now, index).map { it.key },
        )
    }

    @Test fun searchIndexForOtherCardsIsIgnored() {
        // Same size, different list instance/content: the index must
        // not leak its haystacks into a query over other cards.
        val other = listOf(deck(questions = listOf(mc("other")))).toStudyCards()
        val foreign = buildCardSearchIndex(other)
        assertEquals(
            listOf("leech"),
            queryCards(cards, CardQuery(text = "leech", includeSuspended = false), now, foreign)
                .map { it.question.id.value },
        )
        assertTrue(
            queryCards(cards, CardQuery(text = "other"), now, foreign).isEmpty(),
        )
    }

    @Test fun searchIndexBudgetCapsRetention() {
        assertNull(buildCardSearchIndex(cards, maxChars = 1))
        assertTrue(buildCardSearchIndex(emptyList()) != null)
        // A capped-out (null) index is the plain inline path.
        assertEquals(
            listOf("leech"),
            queryCards(cards, CardQuery(text = "leech", includeSuspended = false), now, null)
                .map { it.question.id.value },
        )
    }

    @Test fun repairQueueMergesReasonsAndExcludesSuspended() {
        val queue = repairQueue(cards, progressWithConcepts(), now)
        assertEquals("leech", queue.first().card.question.id.value)
        assertTrue(RepairReason.LEECH in queue.first().reasons)
        assertTrue(RepairReason.OVERDUE in queue.first().reasons)
        assertTrue(queue.none { it.card.suspended })
        val weakItem = queue.first { it.card.question.id.value == "weak" }
        assertTrue(RepairReason.BOOKMARKED_WEAK in weakItem.reasons)
        assertTrue(RepairReason.WEAK_CONCEPT in weakItem.reasons)
    }

    @Test fun cramOrdersExcludeSuspendedAndAreSeeded() {
        val a = cramQueue(cards, CramOrder.RANDOM, count = 0, seed = 42)
        val b = cramQueue(cards, CramOrder.RANDOM, count = 0, seed = 42)
        assertEquals(a.map { it.key }, b.map { it.key })
        assertTrue(a.none { it.suspended })
        assertEquals("fresh", cramQueue(cards, CramOrder.UNSEEN, 0, 1).first().question.id.value)
        assertEquals("leech", cramQueue(cards, CramOrder.WEAKEST, 0, 1).first().question.id.value)
    }

    @Test fun arenaAndFocusQueuesLeadWithDueWeak() {
        val arena = arenaQueue(cards, now, count = 2, seed = 7)
        assertEquals(setOf("leech", "weak"), arena.map { it.question.id.value }.toSet())
        val focus = focusQueue(cards, now, count = 0)
        assertEquals("leech", focus.first().question.id.value) // oldest due
        assertTrue(focus.none { it.suspended })
    }

    @Test fun examAssemblyStratifiesAndNeverDuplicates() {
        val many = (1..30).map { i ->
            mc("q$i", difficulty = Difficulty.entries[i % 3])
        }
        val examCards = listOf(deck(questions = many)).toStudyCards()
        val paper = assembleExam(examCards, ExamBlueprint(count = 12, seed = 99))
        assertEquals(12, paper.size)
        assertEquals(12, paper.map { it.key }.toSet().size)
        val byDifficulty = paper.groupingBy { it.question.difficulty }.eachCount()
        assertTrue(byDifficulty.values.all { it in 3..5 })
        val again = assembleExam(examCards, ExamBlueprint(count = 12, seed = 99))
        assertEquals(paper.map { it.key }, again.map { it.key })
        val noHard = assembleExam(
            examCards,
            ExamBlueprint(count = 10, seed = 1, difficultyWeights = mapOf(Difficulty.HARD to 0.0)),
        )
        assertTrue(noHard.none { it.question.difficulty == Difficulty.HARD })
        assertTrue(assembleExam(examCards, ExamBlueprint(
            count = 5, types = setOf(QuestionType.FLASHCARD))).isEmpty())
    }
}
