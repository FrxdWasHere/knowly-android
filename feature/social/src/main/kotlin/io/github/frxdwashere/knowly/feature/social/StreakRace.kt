package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Streak races (Track AG), mirroring web `e12f1dc`
 * `src/lib/social/streak-races.ts` + `streak-race-logic.ts` +
 * `summarizeRaceDays` in `src/lib/social-helpers.ts`:
 *
 * Player A challenges player B (pending) → B accepts (active,
 * started_at set, ends_at = start + duration − 1 day) → each day
 * the app writes one `streak_race_days` row per player from local
 * `Progress.studyDays` → evaluation walks the days in order: the
 * first day exactly one player studied decides it (the other
 * loses), both missing the same day is a draw, both finishing
 * every day is a draw, and days after today are never judged.
 *
 * Server note (migration `20261213190000_security_fixes.sql`
 * `streak_races_guard`): the DB recomputes the winner and only
 * judges days fully past in UTC (unless the whole window has
 * elapsed), so a locally-decided race can be rejected as "not
 * decided yet" near midnight. Callers must keep such a race
 * active and re-evaluate on the next view — never fake a result.
 */

val STREAK_RACE_DURATIONS: List<Int> = listOf(7, 14, 30)

enum class StreakRaceStatus { PENDING, ACTIVE, COMPLETED, CANCELLED }

/** One `streak_races` row, viewer-relative opponent filled in. */
data class StreakRace(
    val id: String,
    val playerAId: AccountId,
    val playerBId: AccountId,
    /** 7 | 14 | 30 (web `duration_days`). */
    val durationDays: Int,
    val status: StreakRaceStatus,
    val startedAtEpochMs: Long? = null,
    val endsAtEpochMs: Long? = null,
    /** Null while open, and null on a completed draw. */
    val winnerId: AccountId? = null,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    /** The other player; placeholder name until profiles load. */
    val opponent: SocialProfile,
) {
    fun opponentId(me: AccountId): AccountId =
        if (playerAId == me) playerBId else playerAId

    fun isParticipant(me: AccountId): Boolean =
        playerAId == me || playerBId == me

    /** Web `iAmChallenged`: I am player B and it is still pending. */
    fun iAmChallenged(me: AccountId): Boolean =
        playerBId == me && status == StreakRaceStatus.PENDING

    /** Local day key the race started on (first race day). */
    fun startDayKey(zone: ZoneId = ZoneId.systemDefault()): String? =
        startedAtEpochMs?.let { localDayKey(it, zone) }

    /** Final day key (web `streakRaceEndKey`), null before accept. */
    fun endDayKey(zone: ZoneId = ZoneId.systemDefault()): String? =
        startDayKey(zone)?.let { raceEndKey(durationDays, it) }
}

/** One `streak_race_days` row. [day] is a local YYYY-MM-DD key. */
data class StreakRaceDay(
    val id: String,
    val raceId: String,
    val userId: AccountId,
    val day: String,
    val completed: Boolean,
    val completedAtEpochMs: Long? = null,
)

/** Web `StreakRaceOutcome`. */
sealed interface StreakRaceOutcome {
    data object Ongoing : StreakRaceOutcome
    data class AWon(val missedDay: String) : StreakRaceOutcome
    data class BWon(val missedDay: String) : StreakRaceOutcome

    /** [missedDay] null when both finished every day. */
    data class Draw(val missedDay: String?) : StreakRaceOutcome
}

/** Local YYYY-MM-DD key for an instant (web `localDayKey`). */
fun localDayKey(
    epochMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String = Instant.ofEpochMilli(epochMs).atZone(zone)
    .toLocalDate().toString()

fun localDayKey(today: LocalDate): String = today.toString()

/** All YYYY-MM-DD keys a race covers, from its start, in order. */
fun raceDayKeys(durationDays: Int, startKey: String): List<String> {
    val start = LocalDate.parse(startKey)
    return (0 until durationDays).map { start.plusDays(it.toLong()).toString() }
}

/** YYYY-MM-DD of the race's final day. */
fun raceEndKey(durationDays: Int, startKey: String): String =
    raceDayKeys(durationDays, startKey).last()

/**
 * Evaluate a race as of [today] (web `evaluateStreakRace`):
 * first missed day loses, both miss the same day = draw, future
 * days never judged, both complete through the final day = draw.
 */
fun evaluateStreakRace(
    durationDays: Int,
    startKey: String,
    aStudiedDays: Set<String>,
    bStudiedDays: Set<String>,
    today: LocalDate = LocalDate.now(),
): StreakRaceOutcome {
    val todayKey = today.toString()
    for (key in raceDayKeys(durationDays, startKey)) {
        if (key > todayKey) break // future days are never judged
        val aStudied = key in aStudiedDays
        val bStudied = key in bStudiedDays
        if (aStudied && bStudied) continue
        if (!aStudied && !bStudied) return StreakRaceOutcome.Draw(key)
        if (!aStudied) return StreakRaceOutcome.BWon(key)
        return StreakRaceOutcome.AWon(key)
    }
    return if (todayKey >= raceEndKey(durationDays, startKey)) {
        StreakRaceOutcome.Draw(null)
    } else {
        StreakRaceOutcome.Ongoing
    }
}

/**
 * Which race days to backfill from local `studyDays` (web Item
 * 68): days inside the race window actually studied, up to today.
 * Future days and unstudied days are never written.
 */
fun raceDaysToBackfill(
    durationDays: Int,
    startKey: String,
    studyDays: Map<String, Int>,
    today: LocalDate = LocalDate.now(),
): List<String> {
    val todayKey = today.toString()
    return raceDayKeys(durationDays, startKey).filter { key ->
        key <= todayKey && (studyDays[key] ?: 0) > 0
    }
}

/** Progress-bar data for one race (web `summarizeRaceDays`). */
data class StreakRaceSummary(
    val dayKeys: List<String>,
    val aStudied: Set<String>,
    val bStudied: Set<String>,
    val aCount: Int,
    val bCount: Int,
    val daysPlayed: Int,
    val todayKey: String,
    val studiedTodayA: Boolean,
    val studiedTodayB: Boolean,
    val outcome: StreakRaceOutcome,
) {
    fun studiedToday(me: AccountId, race: StreakRace): Boolean =
        if (race.playerAId == me) studiedTodayA else studiedTodayB
}

/** Null until the race has started (web returns null then too). */
fun summarizeStreakRaceDays(
    race: StreakRace,
    days: List<StreakRaceDay>,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): StreakRaceSummary? {
    val startKey = race.startDayKey(zone) ?: return null
    val dayKeys = raceDayKeys(race.durationDays, startKey)
    val aStudied = days
        .filter { it.userId == race.playerAId && it.completed }
        .map { it.day }.toSet()
    val bStudied = days
        .filter { it.userId == race.playerBId && it.completed }
        .map { it.day }.toSet()
    val todayKey = today.toString()
    return StreakRaceSummary(
        dayKeys = dayKeys,
        aStudied = aStudied,
        bStudied = bStudied,
        aCount = aStudied.count { it in dayKeys },
        bCount = bStudied.count { it in dayKeys },
        daysPlayed = dayKeys.count { it <= todayKey },
        todayKey = todayKey,
        studiedTodayA = todayKey in aStudied,
        studiedTodayB = todayKey in bStudied,
        outcome = evaluateStreakRace(
            race.durationDays, startKey, aStudied, bStudied, today,
        ),
    )
}

/** Route sections (web streak-races route), order preserved. */
data class StreakRaceSections(
    /** Pending races where I am player B. */
    val incoming: List<StreakRace>,
    /** Pending races I sent, awaiting acceptance. */
    val waiting: List<StreakRace>,
    val active: List<StreakRace>,
    /** Completed + cancelled. */
    val finished: List<StreakRace>,
)

fun splitStreakRaceSections(
    races: List<StreakRace>,
    me: AccountId,
): StreakRaceSections = StreakRaceSections(
    incoming = races.filter {
        it.status == StreakRaceStatus.PENDING && it.playerBId == me
    },
    waiting = races.filter {
        it.status == StreakRaceStatus.PENDING && it.playerAId == me
    },
    active = races.filter { it.status == StreakRaceStatus.ACTIVE },
    finished = races.filter {
        it.status == StreakRaceStatus.COMPLETED ||
            it.status == StreakRaceStatus.CANCELLED
    },
)
