package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.cardStage
import io.github.frxdwashere.knowly.core.domain.currentStreak
import io.github.frxdwashere.knowly.core.domain.isDue
import io.github.frxdwashere.knowly.core.domain.levelFromXp
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsStage
import java.time.Instant
import java.time.ZoneId

/**
 * Achievements + stats, computed from real [Progress] / deck state.
 * Achievement ids match the web catalogue (`gamification.ts`) so an
 * unlock recorded on either platform means the same thing; titles
 * are localised in [StudyStrings] by id. Evaluation is pure and
 * idempotent: already-unlocked ids are never re-reported as new.
 */
data class AchievementDef(val id: String, val target: Long)

val ACHIEVEMENTS: List<AchievementDef> = listOf(
    AchievementDef("first-deck", 1),
    AchievementDef("hundred", 100),
    AchievementDef("thousand", 1_000),
    AchievementDef("perfect", 1),
    AchievementDef("streak-7", 7),
    AchievementDef("streak-30", 30),
    AchievementDef("night-owl", 1),
    AchievementDef("early-bird", 1),
    AchievementDef("deck-master", 1),
    AchievementDef("quiz-master", 10),
    AchievementDef("recall-expert", 90),
    AchievementDef("combo-10", 10),
)

data class AchievementState(
    val id: String,
    val current: Long,
    val target: Long,
    val unlocked: Boolean,
) {
    val fraction: Double get() =
        if (target <= 0) 1.0 else (current.toDouble() / target).coerceIn(0.0, 1.0)
}

/**
 * Identity of one preserved exam-grade deck question. The question
 * itself lives in the preserved pool blob, outside [Deck.questions];
 * its study state rides in the owning deck's SRS map and flag sets
 * keyed by [questionId] — the same join deck detail uses — so stats
 * and the deck-master gate only need the identity, never a second
 * copy of the state that could drift from the deck's. [question]
 * carries the parsed content when the composition root loaded it
 * (Question Bank browsing/search); identity-only refs still count
 * everywhere counts are taken. [position] is the authored full-pool
 * index when known.
 */
data class ExamGradeCardRef(
    val deckId: DeckId,
    val questionId: QuestionId,
    val question: ExamQuestion? = null,
    val position: Int? = null,
)

/**
 * Exam-grade refs that actually add cards to [deck]: de-duplicated,
 * and never re-counting an id the deck already holds natively (an
 * authored pool's ids are unique, so a collision is the same
 * question, not a second card).
 */
private fun Deck.examGradeIds(
    examGrade: List<ExamGradeCardRef>,
): Set<QuestionId> {
    val nativeIds = questions.mapTo(HashSet()) { it.id }
    return examGrade.asSequence()
        .filter { it.deckId == id }
        .map { it.questionId }
        .filter { it !in nativeIds }
        .toSet()
}

private fun achievementCurrent(
    id: String,
    progress: Progress,
    decks: List<Deck>,
    examGrade: List<ExamGradeCardRef>,
): Long = when (id) {
    "first-deck" -> decks.size.toLong()
    "hundred", "thousand" -> progress.totalAnswered.coerceAtLeast(0).toLong()
    "perfect" -> progress.perfectQuizzes.coerceAtLeast(0).toLong()
    "streak-7", "streak-30" -> maxOf(progress.streak, progress.longestStreak)
        .coerceAtLeast(0).toLong()
    "night-owl" -> if (progress.nightOwl) 1 else 0
    "early-bird" -> if (progress.earlyBird) 1 else 0
    // Every question in the deck — native plus preserved exam-grade
    // — mastered. A deck of only exam-grade questions can master;
    // unmastered exam-grade questions block the unlock.
    "deck-master" -> decks.count { deck ->
        val ids = deck.questions.map { it.id } + deck.examGradeIds(examGrade)
        ids.isNotEmpty() && ids.all { it in deck.masteredIds }
    }.toLong()
    "quiz-master" -> progress.quizzesCompleted.coerceAtLeast(0).toLong()
    "recall-expert" -> if (progress.bestAccuracy.isFinite())
        progress.bestAccuracy.coerceIn(0.0, 100.0).toLong() else 0
    "combo-10" -> progress.bestCombo.coerceAtLeast(0).toLong()
    else -> 0
}

fun evaluateAchievements(
    progress: Progress,
    decks: List<Deck>,
    examGrade: List<ExamGradeCardRef> = emptyList(),
): List<AchievementState> {
    val recorded = progress.unlockedAchievements.toSet()
    return ACHIEVEMENTS.map { def ->
        val current = achievementCurrent(def.id, progress, decks, examGrade)
        AchievementState(
            id = def.id, current = current, target = def.target,
            unlocked = def.id in recorded || current >= def.target,
        )
    }
}

/** Web #121 achievements filter: All / Unlocked / Locked. */
enum class AchievementFilter { ALL, UNLOCKED, LOCKED }

fun filterAchievements(
    achievements: List<AchievementState>,
    filter: AchievementFilter,
): List<AchievementState> = when (filter) {
    AchievementFilter.ALL -> achievements
    AchievementFilter.UNLOCKED -> achievements.filter { it.unlocked }
    AchievementFilter.LOCKED -> achievements.filter { !it.unlocked }
}

/** Ids earned now but not yet recorded — safe to call repeatedly. */
fun newlyUnlocked(
    progress: Progress,
    decks: List<Deck>,
    examGrade: List<ExamGradeCardRef> = emptyList(),
): List<String> {
    val recorded = progress.unlockedAchievements.toSet()
    return evaluateAchievements(progress, decks, examGrade)
        .filter { it.unlocked && it.id !in recorded }.map { it.id }
}

// ------------------------------------------------------------------- stats

data class SubjectStat(
    val subject: String, val cards: Int, val due: Int, val weak: Int, val mastered: Int,
)

data class LibraryStats(
    val deckCount: Int,
    val cardCount: Int,
    val dueCount: Int,
    val newCount: Int,
    val weakCount: Int,
    val leechCount: Int,
    val masteredCount: Int,
    val suspendedCount: Int,
    val bookmarkedCount: Int,
    val stageCounts: Map<SrsStage, Int>,
    val level: Int,
    val xpIntoLevel: Long,
    val xpNeededForLevel: Long,
    val lifetimeXp: Long,
    val accuracyPercent: Double,
    val streak: Int,
    val longestStreak: Int,
    val studyTimeMs: Long,
    val subjects: List<SubjectStat>,
    /** Due counts for today + next 6 days (index 0 = overdue/today). */
    val forecast7Days: List<Int>,
)

/** One card as stats see it, native or preserved exam-grade. */
private data class StatRow(
    val subject: String,
    val srs: SrsCard?,
    val bookmarked: Boolean,
    val suspended: Boolean,
    val mastered: Boolean,
) {
    val stage: SrsStage get() = cardStage(srs)
    val isNew: Boolean get() = srs == null || srs.reps <= 0
    fun isDueAt(nowMs: Long): Boolean = !suspended && isDue(srs, nowMs)
}

/**
 * Library-wide stats over native deck questions plus the preserved
 * exam-grade pool ([examGrade], deck container only). Exam-grade
 * cards join their deck's SRS/flag state by question id, exactly as
 * deck detail counts them; refs to a deck not in [decks] are
 * excluded everywhere, matching the library summaries. Callers that
 * cannot supply the pool get native-only counts, so composition
 * roots should pass `StudyLibrary.examGrade`.
 */
fun libraryStats(
    decks: List<Deck>,
    progress: Progress,
    nowMs: Long,
    dailyNewCardCap: Int = 20,
    zoneId: ZoneId = ZoneId.systemDefault(),
    examGrade: List<ExamGradeCardRef> = emptyList(),
): LibraryStats {
    val cards = decks.flatMap { deck ->
        deck.questions.map { q ->
            StatRow(
                subject = deck.subject, srs = deck.srs[q.id],
                bookmarked = q.id in deck.bookmarks,
                suspended = q.id in deck.suspended,
                mastered = q.id in deck.masteredIds,
            )
        } + deck.examGradeIds(examGrade).map { questionId ->
            StatRow(
                subject = deck.subject, srs = deck.srs[questionId],
                bookmarked = questionId in deck.bookmarks,
                suspended = questionId in deck.suspended,
                mastered = questionId in deck.masteredIds,
            )
        }
    }
    val level = levelFromXp(progress.lifetimeXp)
    val answered = progress.totalAnswered.coerceAtLeast(0)
    // #109 forecast: local-calendar day buckets (DST-safe, never
    // now + i*DAY_MS) and capped new cards spread at the cap PER DAY
    // instead of piling every deferred card into tomorrow. Cap 0
    // introduces none. Overdue reviews stay in today's bucket.
    val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
    val cap = dailyNewCardCap.coerceIn(0, 100)
    val forecast = IntArray(7)
    var newSeen = 0
    for (card in cards) {
        if (card.suspended) continue
        val isNew = card.srs == null || card.srs.reps == 0
        if (isNew && card.isDueAt(nowMs)) {
            if (cap == 0) continue
            val offset = newSeen / cap
            newSeen++
            if (offset < 7) forecast[offset]++
            continue
        }
        val dueMs = card.srs?.dueMs ?: continue
        if (card.srs.reps == 0) continue
        val dueDay = Instant.ofEpochMilli(dueMs).atZone(zoneId).toLocalDate()
        val offset = java.time.temporal.ChronoUnit.DAYS
            .between(today, dueDay).toInt()
        when {
            offset <= 0 -> forecast[0]++
            offset < 7 -> forecast[offset]++
        }
    }
    return LibraryStats(
        deckCount = decks.size,
        cardCount = cards.size,
        dueCount = cards.count { it.isDueAt(nowMs) },
        newCount = cards.count { it.isNew && !it.suspended },
        weakCount = cards.count { !it.suspended && isWeak(it.srs) },
        leechCount = cards.count { (it.srs?.lapses ?: 0) >= LEECH_THRESHOLD },
        masteredCount = cards.count { it.mastered },
        suspendedCount = cards.count { it.suspended },
        bookmarkedCount = cards.count { it.bookmarked },
        stageCounts = SrsStage.entries.associateWith { stage ->
            cards.count { it.stage == stage }
        },
        level = level.level, xpIntoLevel = level.intoLevel,
        xpNeededForLevel = level.needed,
        lifetimeXp = progress.lifetimeXp.coerceAtLeast(0),
        accuracyPercent = if (answered == 0) 0.0
            else progress.totalCorrect.coerceIn(0, answered) * 100.0 / answered,
        // #109: display streak decays — studied today/yesterday or 0.
        streak = currentStreak(
            progress, today.toString(), today.minusDays(1).toString(),
        ),
        longestStreak = progress.longestStreak.coerceAtLeast(0),
        studyTimeMs = progress.studyTimeMs.coerceAtLeast(0),
        subjects = cards.groupBy { it.subject }.map { (subject, group) ->
            SubjectStat(subject, group.size, group.count { it.isDueAt(nowMs) },
                group.count { isWeak(it.srs) }, group.count { it.mastered })
        }.sortedByDescending { it.cards },
        forecast7Days = forecast.toList(),
    )
}
