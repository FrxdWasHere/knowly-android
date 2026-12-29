package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.NetworkPolicy
import io.github.frxdwashere.knowly.core.identity.UrlConnectionHttpExecutor
import io.github.frxdwashere.knowly.core.identity.supabaseHeaders
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Streak-race REST transport (Track AG), mirroring web
 * `src/lib/social/streak-races.ts`. Separate interface from
 * [SocialTransport] like [DuelTransport]; orchestration
 * (backfill + evaluate sweeps) lives in [StreakRaceRepository].
 *
 * Rules enforced here, not just the picker (web Item 78): create
 * checks self / duration / accepted friendship itself; accept is
 * player-B + pending guarded and starts the clock; cancel covers
 * pending + active for either player (decline and withdraw both
 * land as `cancelled` — there is no declined status); day rows
 * are own-rows-only on an active race inside its window.
 * Completion is guarded server-side by `streak_races_guard`,
 * which recomputes the winner from `streak_race_days` — a
 * client-claimed winner is never trusted.
 */
interface StreakRaceTransport {
    /**
     * Challenge [friendId] to a [durationDays]-day race (7/14/30).
     * SELF_ACTION for self, NOT_FRIENDS when the friendship is not
     * accepted (or blocked).
     */
    suspend fun createStreakRace(
        me: AccountId,
        friendId: AccountId,
        durationDays: Int,
        accessToken: String,
    ): StreakRace

    /** One race by id; NOT_MEMBER when absent/RLS-hidden. */
    suspend fun streakRace(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): StreakRace

    /** My races, newest first; optional status filter (web). */
    suspend fun myStreakRaces(
        me: AccountId,
        status: StreakRaceStatus?,
        accessToken: String,
    ): List<StreakRace>

    /**
     * Accept a pending race (player B only): starts the clock,
     * ends_at = start + duration − 1 day. CONFLICT otherwise.
     */
    suspend fun acceptStreakRace(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): StreakRace

    /**
     * Decline (player B, pending), withdraw (player A, pending)
     * or cancel (either player, active) — all land `cancelled`.
     * CONFLICT when already terminal.
     */
    suspend fun cancelStreakRace(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): StreakRace

    /** All day rows for a race, in day order. */
    suspend fun streakRaceDays(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): List<StreakRaceDay>

    /**
     * Record that I studied on [day] (YYYY-MM-DD). Idempotent
     * upsert on race/user/day — safe after every session.
     */
    suspend fun markRaceDayStudied(
        me: AccountId,
        raceId: String,
        day: String,
        accessToken: String,
    ): StreakRaceDay

    /**
     * Flip an active race to completed with [winnerId] (null =
     * draw). The server recomputes the winner and may reject a
     * race it cannot decide yet in UTC — that surfaces as an
     * error and the race stays active; never retry blindly.
     */
    suspend fun completeStreakRace(
        me: AccountId,
        raceId: String,
        winnerId: AccountId?,
        accessToken: String,
    ): StreakRace
}

private fun requireRaceDuration(durationDays: Int) {
    require(durationDays in STREAK_RACE_DURATIONS) {
        "streak race duration must be 7, 14 or 30 days"
    }
}

private fun requireDayKey(day: String) {
    require(runCatching { LocalDate.parse(day) }.isSuccess) {
        "race day must be a YYYY-MM-DD key"
    }
}

/**
 * In-memory races for tests/previews; mirrors participant
 * scoping, the friendship gate and the server guard's
 * transitions. [areFriends]/[isBlocked]/[profileOf] can be
 * supplied by a shared fake graph; standalone defaults to
 * friends-with-everyone for focused race tests.
 */
class FakeStreakRaceTransport(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val areFriends: (AccountId, AccountId) -> Boolean =
        { _, _ -> true },
    private val isBlocked: (AccountId, AccountId) -> Boolean =
        { _, _ -> false },
    private val profileOf: (AccountId) -> SocialProfile = { id ->
        SocialProfile(id, displayName = "Learner", username = "learner")
    },
) : StreakRaceTransport {

    var requestCount: Int = 0
        private set

    private val raceMap = linkedMapOf<String, StreakRace>()
    private val dayMap = linkedMapOf<String, StreakRaceDay>()
    private var sequence = 0

    /** Seed a race row (tests/previews). */
    fun seedRace(race: StreakRace) {
        raceMap[race.id] = race
    }

    /** Seed a day row (tests/previews). */
    fun seedDay(day: StreakRaceDay) {
        dayMap["${day.raceId}|${day.userId.value}|${day.day}"] = day
    }

    private fun viewed(race: StreakRace, me: AccountId): StreakRace =
        race.copy(opponent = profileOf(race.opponentId(me)))

    private fun stored(me: AccountId, raceId: String): StreakRace {
        val race = raceMap[raceId]
        if (race == null || !race.isParticipant(me)) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
        return race
    }

    override suspend fun createStreakRace(
        me: AccountId,
        friendId: AccountId,
        durationDays: Int,
        accessToken: String,
    ): StreakRace {
        requestCount++
        if (friendId == me) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        requireRaceDuration(durationDays)
        if (isBlocked(me, friendId)) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        if (!areFriends(me, friendId)) {
            throw SocialException(SocialFailure.NOT_FRIENDS)
        }
        val now = clock()
        val race = StreakRace(
            id = "race-${++sequence}",
            playerAId = me,
            playerBId = friendId,
            durationDays = durationDays,
            status = StreakRaceStatus.PENDING,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            opponent = profileOf(friendId),
        )
        raceMap[race.id] = race
        return race
    }

    override suspend fun streakRace(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): StreakRace {
        requestCount++
        return viewed(stored(me, raceId), me)
    }

    override suspend fun myStreakRaces(
        me: AccountId,
        status: StreakRaceStatus?,
        accessToken: String,
    ): List<StreakRace> {
        requestCount++
        return raceMap.values
            .filter { it.isParticipant(me) }
            .filter { status == null || it.status == status }
            .sortedByDescending { it.createdAtEpochMs }
            .map { viewed(it, me) }
    }

    override suspend fun acceptStreakRace(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): StreakRace {
        requestCount++
        val race = stored(me, raceId)
        if (race.status != StreakRaceStatus.PENDING ||
            race.playerBId != me
        ) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        val startedAt = clock()
        // Web: endsAt.setDate(start.getDate() + duration - 1).
        val endsAt = Instant.ofEpochMilli(startedAt).atZone(zone)
            .plusDays((race.durationDays - 1).toLong())
            .toInstant().toEpochMilli()
        val updated = race.copy(
            status = StreakRaceStatus.ACTIVE,
            startedAtEpochMs = startedAt,
            endsAtEpochMs = endsAt,
            updatedAtEpochMs = startedAt,
        )
        raceMap[raceId] = updated
        return viewed(updated, me)
    }

    override suspend fun cancelStreakRace(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): StreakRace {
        requestCount++
        val race = stored(me, raceId)
        if (race.status != StreakRaceStatus.PENDING &&
            race.status != StreakRaceStatus.ACTIVE
        ) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        val updated = race.copy(
            status = StreakRaceStatus.CANCELLED,
            winnerId = null,
            updatedAtEpochMs = clock(),
        )
        raceMap[raceId] = updated
        return viewed(updated, me)
    }

    override suspend fun streakRaceDays(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): List<StreakRaceDay> {
        requestCount++
        stored(me, raceId)
        return dayMap.values
            .filter { it.raceId == raceId }
            .sortedBy { it.day }
    }

    override suspend fun markRaceDayStudied(
        me: AccountId,
        raceId: String,
        day: String,
        accessToken: String,
    ): StreakRaceDay {
        requestCount++
        requireDayKey(day)
        val race = stored(me, raceId)
        val startKey = race.startDayKey(zone)
        if (race.status != StreakRaceStatus.ACTIVE || startKey == null) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        // Server guard window: start−1 … start+duration, never
        // beyond tomorrow (one-day timezone grace each side).
        val dayDate = LocalDate.parse(day)
        val start = LocalDate.parse(startKey)
        val today = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()
        if (dayDate.isBefore(start.minusDays(1)) ||
            dayDate.isAfter(start.plusDays(race.durationDays.toLong())) ||
            dayDate.isAfter(today.plusDays(1))
        ) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        val key = "$raceId|${me.value}|$day"
        val existing = dayMap[key]
        val row = StreakRaceDay(
            id = existing?.id ?: "race-day-${++sequence}",
            raceId = raceId,
            userId = me,
            day = day,
            completed = true,
            completedAtEpochMs = clock(),
        )
        dayMap[key] = row
        return row
    }

    override suspend fun completeStreakRace(
        me: AccountId,
        raceId: String,
        winnerId: AccountId?,
        accessToken: String,
    ): StreakRace {
        requestCount++
        val race = stored(me, raceId)
        if (race.status != StreakRaceStatus.ACTIVE) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        // Mirror the guard: the stored winner is recomputed from
        // day rows, never the caller's claim. A race the rows do
        // not decide yet is rejected, exactly like the server.
        val startKey = race.startDayKey(zone)
            ?: throw SocialException(SocialFailure.CONFLICT)
        val days = dayMap.values.filter { it.raceId == raceId }
        val today = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()
        val outcome = evaluateStreakRace(
            race.durationDays,
            startKey,
            days.filter { it.userId == race.playerAId && it.completed }
                .map { it.day }.toSet(),
            days.filter { it.userId == race.playerBId && it.completed }
                .map { it.day }.toSet(),
            today,
        )
        val recomputed = when (outcome) {
            StreakRaceOutcome.Ongoing ->
                throw SocialException(SocialFailure.CONFLICT)
            is StreakRaceOutcome.AWon -> race.playerAId
            is StreakRaceOutcome.BWon -> race.playerBId
            is StreakRaceOutcome.Draw -> null
        }
        val updated = race.copy(
            status = StreakRaceStatus.COMPLETED,
            winnerId = recomputed,
            updatedAtEpochMs = clock(),
        )
        raceMap[raceId] = updated
        return viewed(updated, me)
    }
}

/** Supabase PostgREST transport (`streak_races`/`streak_race_days`). */
class SupabaseStreakRaceTransport(
    private val config: CloudConfig,
    gates: FeatureGates,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: ZoneId = ZoneId.systemDefault(),
) : StreakRaceTransport {

    init {
        // SOCIAL, not COMPETITION: same contract as the duel
        // transport; per-call COMPETITION gating lives in
        // StreakRaceRepository.
        NetworkPolicy.requireConstructable(CloudFeature.SOCIAL, gates, config)
    }

    private val base = config.projectUrl.trimEnd('/')

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun fail(status: Int): Nothing = throw SocialException(
        when (status) {
            401, 403 -> SocialFailure.BLOCKED
            409 -> SocialFailure.CONFLICT
            429 -> SocialFailure.RATE_LIMITED
            else -> SocialFailure.UNKNOWN
        },
    )

    private suspend fun get(path: String, accessToken: String): JsonArray {
        val response = http.execute(
            HttpRequest(
                method = "GET",
                url = "$base$path",
                headers = supabaseHeaders(config, accessToken),
            ),
        )
        if (!response.isSuccess) fail(response.status)
        return Json.parseToJsonElement(response.body) as? JsonArray
            ?: JsonArray(emptyList())
    }

    private suspend fun post(
        path: String,
        body: String,
        accessToken: String,
        prefer: String = "return=representation",
    ): JsonArray {
        val response = http.execute(
            HttpRequest(
                method = "POST",
                url = "$base$path",
                headers = supabaseHeaders(
                    config, accessToken, mapOf("Prefer" to prefer),
                ),
                body = body,
            ),
        )
        if (!response.isSuccess) fail(response.status)
        return Json.parseToJsonElement(response.body) as? JsonArray
            ?: JsonArray(emptyList())
    }

    private suspend fun patch(
        path: String,
        body: String,
        accessToken: String,
    ): JsonArray {
        val response = http.execute(
            HttpRequest(
                method = "PATCH",
                url = "$base$path",
                headers = supabaseHeaders(
                    config, accessToken,
                    mapOf("Prefer" to "return=representation"),
                ),
                body = body,
            ),
        )
        if (!response.isSuccess) fail(response.status)
        return Json.parseToJsonElement(response.body) as? JsonArray
            ?: JsonArray(emptyList())
    }

    private fun str(row: JsonObject, key: String): String? =
        row[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content

    private fun epochMsOrNull(value: String?): Long? = value?.let {
        runCatching {
            java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli()
        }.getOrNull() ?: runCatching {
            Instant.parse(it).toEpochMilli()
        }.getOrNull()
    }

    /** Full row → viewer-relative [StreakRace]; profiles filled by caller. */
    internal fun raceFromRow(row: JsonObject, me: AccountId): StreakRace {
        val playerAId = AccountId(
            str(row, "player_a_id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
        )
        val playerBId = AccountId(
            str(row, "player_b_id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
        )
        val status = when (str(row, "status")) {
            "pending" -> StreakRaceStatus.PENDING
            "active" -> StreakRaceStatus.ACTIVE
            "completed" -> StreakRaceStatus.COMPLETED
            "cancelled" -> StreakRaceStatus.CANCELLED
            else -> throw SocialException(SocialFailure.UNKNOWN)
        }
        val opponentId = if (playerAId == me) playerBId else playerAId
        return StreakRace(
            id = str(row, "id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
            playerAId = playerAId,
            playerBId = playerBId,
            durationDays = str(row, "duration_days")?.toIntOrNull()
                ?: throw SocialException(SocialFailure.UNKNOWN),
            status = status,
            startedAtEpochMs = epochMsOrNull(str(row, "started_at")),
            endsAtEpochMs = epochMsOrNull(str(row, "ends_at")),
            winnerId = str(row, "winner_id")?.let { AccountId(it) },
            createdAtEpochMs = epochMsOrNull(str(row, "created_at")) ?: 0L,
            updatedAtEpochMs = epochMsOrNull(str(row, "updated_at")) ?: 0L,
            opponent = SocialProfile(
                accountId = opponentId,
                displayName = "",
                username = "",
            ),
        )
    }

    private fun dayFromRow(row: JsonObject): StreakRaceDay = StreakRaceDay(
        id = str(row, "id")
            ?: throw SocialException(SocialFailure.UNKNOWN),
        raceId = str(row, "race_id")
            ?: throw SocialException(SocialFailure.UNKNOWN),
        userId = AccountId(
            str(row, "user_id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
        ),
        day = str(row, "day")
            ?: throw SocialException(SocialFailure.UNKNOWN),
        completed = str(row, "completed") == "true",
        completedAtEpochMs = epochMsOrNull(str(row, "completed_at")),
    )

    /** Fill opponent display names; missing rows stay placeholder. */
    private suspend fun withProfiles(
        races: List<StreakRace>,
        accessToken: String,
    ): List<StreakRace> {
        val ids = races.map { it.opponent.accountId.value }.distinct()
        if (ids.isEmpty()) return races
        val rows = get(
            "/rest/v1/profiles?select=*&id=in.(" +
                ids.joinToString(",") { enc(it) } + ")",
            accessToken,
        )
        val profiles = rows.mapNotNull { element ->
            val row = element.jsonObject
            val id = str(row, "id") ?: return@mapNotNull null
            AccountId(id) to SocialProfile(
                accountId = AccountId(id),
                displayName = str(row, "display_name").orEmpty(),
                username = str(row, "username").orEmpty(),
                school = str(row, "school"),
                gradeLevel = str(row, "grade_level"),
                avatarEmoji = str(row, "avatar_emoji"),
                isVerified = str(row, "is_verified") == "true",
            )
        }.toMap()
        return races.map { race ->
            profiles[race.opponent.accountId]
                ?.let { race.copy(opponent = it) } ?: race
        }
    }

    /** Web `areFriends`: accepted friendship row either direction. */
    private suspend fun areFriends(
        me: AccountId,
        other: AccountId,
        accessToken: String,
    ): Boolean {
        val rows = get(
            "/rest/v1/friendships?select=status,blocked_by&or=(" +
                "and(requester_id.eq.${enc(me.value)}," +
                "addressee_id.eq.${enc(other.value)})," +
                "and(requester_id.eq.${enc(other.value)}," +
                "addressee_id.eq.${enc(me.value)}))",
            accessToken,
        )
        return rows.any { element ->
            val row = element.jsonObject
            str(row, "status") == "accepted" &&
                str(row, "blocked_by") == null
        }
    }

    override suspend fun createStreakRace(
        me: AccountId,
        friendId: AccountId,
        durationDays: Int,
        accessToken: String,
    ): StreakRace {
        if (friendId == me) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        requireRaceDuration(durationDays)
        // Item 78: the picker is not the enforcement.
        if (!areFriends(me, friendId, accessToken)) {
            throw SocialException(SocialFailure.NOT_FRIENDS)
        }
        val rows = post(
            "/rest/v1/streak_races",
            buildJsonObject {
                put("player_a_id", me.value)
                put("player_b_id", friendId.value)
                put("duration_days", durationDays)
            }.toString(),
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.UNKNOWN)
        return withProfiles(
            listOf(raceFromRow(row, me)), accessToken,
        ).single()
    }

    /** Raw read; empty = absent or RLS-hidden (indistinguishable). */
    private suspend fun readRace(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): StreakRace {
        val rows = get(
            "/rest/v1/streak_races?select=*&id=eq.${enc(raceId)}",
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        val race = raceFromRow(row, me)
        if (!race.isParticipant(me)) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
        return race
    }

    override suspend fun streakRace(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): StreakRace = withProfiles(
        listOf(readRace(me, raceId, accessToken)), accessToken,
    ).single()

    override suspend fun myStreakRaces(
        me: AccountId,
        status: StreakRaceStatus?,
        accessToken: String,
    ): List<StreakRace> {
        var path = "/rest/v1/streak_races?select=*&or=(" +
            "player_a_id.eq.${enc(me.value)}," +
            "player_b_id.eq.${enc(me.value)})" +
            "&order=created_at.desc"
        if (status != null) {
            path += "&status=eq.${status.name.lowercase()}"
        }
        val rows = get(path, accessToken)
        return withProfiles(
            rows.map { raceFromRow(it.jsonObject, me) }, accessToken,
        )
    }

    override suspend fun acceptStreakRace(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): StreakRace {
        val race = readRace(me, raceId, accessToken)
        if (race.status != StreakRaceStatus.PENDING ||
            race.playerBId != me
        ) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        val startedAt = Instant.ofEpochMilli(clock()).atZone(zone)
        val endsAt = startedAt.plusDays((race.durationDays - 1).toLong())
        val rows = patch(
            "/rest/v1/streak_races?id=eq.${enc(raceId)}" +
                "&player_b_id=eq.${enc(me.value)}&status=eq.pending",
            buildJsonObject {
                put("status", "active")
                put("started_at", startedAt.toInstant().toString())
                put("ends_at", endsAt.toInstant().toString())
            }.toString(),
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.CONFLICT)
        return withProfiles(
            listOf(raceFromRow(row, me)), accessToken,
        ).single()
    }

    override suspend fun cancelStreakRace(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): StreakRace {
        val race = readRace(me, raceId, accessToken)
        if (race.status != StreakRaceStatus.PENDING &&
            race.status != StreakRaceStatus.ACTIVE
        ) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        val rows = patch(
            "/rest/v1/streak_races?id=eq.${enc(raceId)}" +
                "&status=in.(pending,active)",
            buildJsonObject { put("status", "cancelled") }.toString(),
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.CONFLICT)
        return withProfiles(
            listOf(raceFromRow(row, me)), accessToken,
        ).single()
    }

    override suspend fun streakRaceDays(
        me: AccountId,
        raceId: String,
        accessToken: String,
    ): List<StreakRaceDay> {
        readRace(me, raceId, accessToken)
        val rows = get(
            "/rest/v1/streak_race_days?select=*" +
                "&race_id=eq.${enc(raceId)}&order=day.asc",
            accessToken,
        )
        return rows.map { dayFromRow(it.jsonObject) }
    }

    override suspend fun markRaceDayStudied(
        me: AccountId,
        raceId: String,
        day: String,
        accessToken: String,
    ): StreakRaceDay {
        requireDayKey(day)
        val race = readRace(me, raceId, accessToken)
        if (race.status != StreakRaceStatus.ACTIVE) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        val rows = post(
            "/rest/v1/streak_race_days" +
                "?on_conflict=race_id,user_id,day",
            buildJsonObject {
                put("race_id", raceId)
                put("user_id", me.value)
                put("day", day)
                put("completed", true)
                put(
                    "completed_at",
                    Instant.ofEpochMilli(clock()).toString(),
                )
            }.toString(),
            accessToken,
            prefer = "resolution=merge-duplicates,return=representation",
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.UNKNOWN)
        return dayFromRow(row)
    }

    override suspend fun completeStreakRace(
        me: AccountId,
        raceId: String,
        winnerId: AccountId?,
        accessToken: String,
    ): StreakRace {
        val race = readRace(me, raceId, accessToken)
        if (race.status != StreakRaceStatus.ACTIVE) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        val rows = patch(
            "/rest/v1/streak_races?id=eq.${enc(raceId)}&status=eq.active",
            buildJsonObject {
                put("status", "completed")
                if (winnerId == null) {
                    put("winner_id", JsonNull)
                } else {
                    put("winner_id", winnerId.value)
                }
            }.toString(),
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.CONFLICT)
        return withProfiles(
            listOf(raceFromRow(row, me)), accessToken,
        ).single()
    }

    companion object {
        /**
         * Null instead of throwing when config/gates cannot
         * construct the transport (the init policy check throws
         * on invalid config) — mirror of
         * [SupabaseSocialTransport.createOrNull].
         */
        fun createOrNull(
            config: CloudConfig?,
            gates: FeatureGates,
            http: HttpExecutor = UrlConnectionHttpExecutor(),
        ): SupabaseStreakRaceTransport? {
            if (config == null) return null
            return runCatching {
                SupabaseStreakRaceTransport(config, gates, http)
            }.getOrNull()
        }
    }
}
