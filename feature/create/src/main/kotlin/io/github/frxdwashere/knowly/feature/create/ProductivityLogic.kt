package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.model.Progress
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Goals / achievements / stats derivation from real progress.
 *
 * Achievement ids, names and thresholds mirror web gamification.ts
 * so an unlock means the same thing on both platforms. Evaluation is
 * display-only here: persisting newly unlocked ids needs a repository
 * write that does not exist yet (see module README), so the UI shows
 * "earned" from live progress unioned with the stored
 * [Progress.unlockedAchievements] and never claims it saved anything.
 */

data class AchievementDef(
    val id: String,
    /** String-resource key suffix resolved by the UI. */
    val nameKey: String,
    val descriptionKey: String,
)

val ACHIEVEMENT_CATALOG: List<AchievementDef> = listOf(
    AchievementDef("first-deck", "first_deck", "first_deck_desc"),
    AchievementDef("hundred", "hundred", "hundred_desc"),
    AchievementDef("thousand", "thousand", "thousand_desc"),
    AchievementDef("perfect", "perfect", "perfect_desc"),
    AchievementDef("streak-7", "streak_7", "streak_7_desc"),
    AchievementDef("streak-30", "streak_30", "streak_30_desc"),
    AchievementDef("night-owl", "night_owl", "night_owl_desc"),
    AchievementDef("early-bird", "early_bird", "early_bird_desc"),
    AchievementDef("deck-master", "deck_master", "deck_master_desc"),
    AchievementDef("quiz-master", "quiz_master", "quiz_master_desc"),
    AchievementDef("recall-expert", "recall_expert", "recall_expert_desc"),
    AchievementDef("combo-10", "combo_10", "combo_10_desc"),
)

data class AchievementInputs(
    val progress: Progress,
    val deckCount: Int,
    /** Null = not loaded yet; deck-master stays unevaluated. */
    val masteredDeckCount: Int? = null,
)

data class AchievementState(
    val def: AchievementDef,
    val earned: Boolean,
    /** 0..1 progress toward the threshold, when measurable. */
    val fraction: Float? = null,
)

fun evaluateAchievements(inputs: AchievementInputs): List<AchievementState> {
    val p = inputs.progress
    fun ratio(value: Int, target: Int): Float =
        (value.toFloat() / target).coerceIn(0f, 1f)
    fun check(id: String): Pair<Boolean, Float?> = when (id) {
        "first-deck" -> (inputs.deckCount >= 1) to ratio(inputs.deckCount, 1)
        "hundred" -> (p.totalAnswered >= 100) to ratio(p.totalAnswered, 100)
        "thousand" -> (p.totalAnswered >= 1_000) to ratio(p.totalAnswered, 1_000)
        "perfect" -> (p.perfectQuizzes >= 1) to ratio(p.perfectQuizzes, 1)
        "streak-7" -> (p.longestStreak >= 7) to ratio(p.longestStreak, 7)
        "streak-30" -> (p.longestStreak >= 30) to ratio(p.longestStreak, 30)
        "night-owl" -> p.nightOwl to null
        "early-bird" -> p.earlyBird to null
        "deck-master" -> {
            val mastered = inputs.masteredDeckCount
            ((mastered ?: 0) >= 1) to mastered?.let { ratio(it, 1) }
        }
        "quiz-master" -> (p.quizzesCompleted >= 25) to ratio(p.quizzesCompleted, 25)
        "recall-expert" -> {
            val accuracy = if (p.totalAnswered > 0) {
                p.totalCorrect.toDouble() / p.totalAnswered
            } else {
                0.0
            }
            (p.totalAnswered >= 200 && accuracy >= 0.9) to ratio(p.totalAnswered, 200)
        }
        "combo-10" -> (p.bestCombo >= 10) to ratio(p.bestCombo, 10)
        else -> false to null
    }
    val stored = p.unlockedAchievements.toSet()
    return ACHIEVEMENT_CATALOG.map { def ->
        val (earnedNow, fraction) = check(def.id)
        AchievementState(
            def = def,
            earned = earnedNow || def.id in stored,
            fraction = fraction,
        )
    }
}

/** Web level curve: level n needs round(100 * n^1.35) XP. */
data class LevelInfo(
    val level: Int,
    val intoLevelXp: Long,
    val neededXp: Long,
) {
    val fraction: Float
        get() = if (neededXp <= 0L) 1f
        else (intoLevelXp.toFloat() / neededXp).coerceIn(0f, 1f)
}

fun levelFromXp(xp: Long): LevelInfo {
    var level = 1
    var required = 100L
    // Saturate like core-domain levelFromXp (web #122): imported XP is
    // untrusted and an absurd finite value must not turn this loop
    // into a hang on the UI thread.
    var remaining = xp.coerceIn(0L, 1_000_000_000_000_000L)
    while (remaining >= required) {
        remaining -= required
        level++
        required = (100.0 * level.toDouble().pow(1.35)).roundToInt().toLong()
    }
    return LevelInfo(level, remaining, required)
}

data class StatsSummary(
    val level: LevelInfo,
    val xp: Long,
    val lifetimeXp: Long,
    val totalAnswered: Int,
    val totalCorrect: Int,
    /** 0..1, null when nothing answered yet. */
    val accuracy: Float?,
    val studyMinutes: Long,
    val streak: Int,
    val longestStreak: Int,
    val bestCombo: Int,
    val quizzesCompleted: Int,
    val perfectQuizzes: Int,
    val answeredToday: Int,
    val dailyGoal: Int,
    val goalFraction: Float,
    val goalMet: Boolean,
    /** Answered per day for the last [windowDays] keys supplied. */
    val recentDays: List<DayCount>,
    /** Strongest concepts (accuracy, min sample), best first. */
    val strengths: List<ConceptLine>,
    /** Weakest concepts, worst first. */
    val focusAreas: List<ConceptLine>,
)

data class DayCount(val dayKey: String, val answered: Int)

data class ConceptLine(
    val concept: String,
    val correct: Int,
    val total: Int,
) {
    val accuracy: Float get() = if (total == 0) 0f else correct.toFloat() / total
}

/**
 * @param recentDayKeys oldest-first local day keys (YYYY-MM-DD)
 * ending today, supplied by the caller so this stays clock-free.
 */
fun summarizeStats(
    progress: Progress,
    dailyGoal: Int,
    todayKey: String,
    recentDayKeys: List<String>,
): StatsSummary {
    val goal = dailyGoal.coerceAtLeast(1)
    val answeredToday = progress.studyDays[todayKey] ?: 0
    // Writers record authored concepts verbatim; merge keys that
    // differ only by padding so one concept is one strength/focus
    // line (same trim join as Weak Spots). Blank keys drop.
    val merged = LinkedHashMap<String, ConceptLine>()
    for ((concept, stat) in progress.conceptStats) {
        val key = concept.trim()
        if (key.isEmpty()) continue
        val previous = merged[key]
        merged[key] = ConceptLine(
            key,
            (previous?.correct ?: 0) + stat.correct,
            (previous?.total ?: 0) + stat.total,
        )
    }
    val concepts = merged.values.filter { it.total >= 3 }
    return StatsSummary(
        level = levelFromXp(progress.lifetimeXp),
        xp = progress.xp,
        lifetimeXp = progress.lifetimeXp,
        totalAnswered = progress.totalAnswered,
        totalCorrect = progress.totalCorrect,
        accuracy = if (progress.totalAnswered > 0) {
            progress.totalCorrect.toFloat() / progress.totalAnswered
        } else {
            null
        },
        studyMinutes = progress.studyTimeMs / 60_000L,
        streak = progress.streak,
        longestStreak = progress.longestStreak,
        bestCombo = progress.bestCombo,
        quizzesCompleted = progress.quizzesCompleted,
        perfectQuizzes = progress.perfectQuizzes,
        answeredToday = answeredToday,
        dailyGoal = goal,
        goalFraction = (answeredToday.toFloat() / goal).coerceIn(0f, 1f),
        goalMet = answeredToday >= goal,
        recentDays = recentDayKeys.map { key ->
            DayCount(key, progress.studyDays[key] ?: 0)
        },
        strengths = concepts
            .sortedWith(compareByDescending<ConceptLine> { it.accuracy }
                .thenByDescending { it.total })
            .take(5),
        focusAreas = concepts
            .sortedWith(compareBy<ConceptLine> { it.accuracy }
                .thenByDescending { it.total })
            .take(5),
    )
}

/** Heat level 0..4 for a day, mirroring web goals calendar. */
fun goalHeatLevel(answered: Int, dailyGoal: Int): Int {
    val goal = dailyGoal.coerceAtLeast(1)
    return when {
        answered <= 0 -> 0
        answered >= goal * 2 -> 4
        answered >= goal -> 3
        answered >= goal * 0.5 -> 2
        else -> 1
    }
}
