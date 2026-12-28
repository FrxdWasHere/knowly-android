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
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Question
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Duel REST transport (Track X), mirroring web `1f31f7c`
 * `src/lib/social/duels.ts`. Separate interface from
 * [SocialTransport] like [LiveRoomTransport]; the social
 * transports delegate here. Listing stays on
 * [SocialTransport.duels] (full rows now), everything else lives
 * here.
 *
 * Rules enforced in this layer, not just the picker (web Item 78):
 * create checks self / question count / accepted friendship
 * itself (the `duels` RLS was not verified to enforce friendship,
 * so it is not assumed of the DB); decline/cancel are
 * side+pending guarded; submit re-reads before the final update
 * when it would leave the duel active (Item 11 race fix) and
 * reads repair a stuck active row with both scores posted.
 * Scores are client-computed and casual — never verified.
 */
interface DuelTransport {
    /**
     * Challenge [challengedId] to a deck snapshot. [deckSnapshotId]
     * is `share:<token>` or `local:<deckId>` (see Duel.kt).
     * NOT_FRIENDS when the friendship is not accepted (or blocked).
     */
    suspend fun createDuel(
        me: AccountId,
        challengedId: AccountId,
        deckSnapshotId: String,
        deckTitle: String,
        questionCount: Int,
        seed: String,
        accessToken: String,
    ): Duel

    /** One duel by id; NOT_MEMBER when absent/RLS-hidden. Repairs stuck rows. */
    suspend fun duel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel

    /**
     * Post my result. The second submit completes the duel and
     * sets the winner (score → time → hints; dead tie = null).
     * CONFLICT when terminal, expired, or already posted.
     */
    suspend fun submitDuelResult(
        me: AccountId,
        duelId: String,
        result: DuelResult,
        accessToken: String,
    ): Duel

    /** Decline (challenged side, while pending). */
    suspend fun declineDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel

    /**
     * Withdraw my challenge (challenger side, while pending).
     * Lands as declined — the status check has no "cancelled".
     */
    suspend fun cancelDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel

    /** Mark a stale pending/active duel expired. */
    suspend fun markDuelExpired(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel

    /** Head-to-head W/L/D against one friend (completed duels). */
    suspend fun headToHead(
        me: AccountId,
        friendId: AccountId,
        accessToken: String,
    ): HeadToHeadStats

    /**
     * The questions both sides play, resolved from the duel's
     * snapshot: `share:<token>` through `read_shared_resource`,
     * `local:<deckId>` from [localDecks] (bare ids try local
     * first, then share, as web). Seeded selection, identical on
     * every client. Throws when the snapshot cannot fill the
     * duel — never pads or invents questions.
     */
    suspend fun duelQuestions(
        me: AccountId,
        duel: Duel,
        localDecks: List<Deck>,
        accessToken: String,
    ): List<Question>
}

/**
 * In-memory duels for tests/previews; mirrors participant scoping
 * and the friendship gate. [areFriends]/[isBlocked]/[profileOf]
 * are supplied by [FakeSocialTransport] so one fake graph drives
 * every surface; standalone use defaults to friends-with-everyone
 * for focused duel tests.
 */
class FakeDuelTransport(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val areFriends: (AccountId, AccountId) -> Boolean =
        { _, _ -> true },
    private val isBlocked: (AccountId, AccountId) -> Boolean =
        { _, _ -> false },
    private val profileOf: (AccountId) -> SocialProfile = { id ->
        SocialProfile(id, displayName = "Learner", username = "learner")
    },
) : DuelTransport {

    var requestCount: Int = 0
        private set

    private val duelMap = linkedMapOf<String, Duel>()
    private val snapshotQuestions = linkedMapOf<String, List<Question>>()
    private var sequence = 0

    /** Seed a duel row (tests/previews). Viewer fields are derived. */
    fun seedDuel(duel: Duel) {
        duelMap[duel.id] = duel
    }

    /** Seed the snapshot pool a `share:<token>` duel derives from. */
    fun seedDuelQuestions(snapshotId: String, questions: List<Question>) {
        snapshotQuestions[snapshotId] = questions
        parseDuelSnapshotId(snapshotId)?.let { ref ->
            if (ref is DuelSnapshotRef.Share) {
                snapshotQuestions[ref.token] = questions
            }
        }
    }

    private fun gate() {
        requestCount++
    }

    /** Viewer-relative summary fields for [me] on a stored row. */
    private fun viewed(duel: Duel, me: AccountId): Duel {
        val opponentId = when (duel.sideOf(me)) {
            DuelSide.CHALLENGER -> duel.challengedId
            DuelSide.CHALLENGED -> duel.challengerId
            null -> duel.opponent.accountId
        }
        return duel.copy(
            opponent = opponentId?.let(profileOf) ?: duel.opponent,
            myScore = duel.myResult(me)?.score ?: duel.myScore,
            opponentScore = duel.opponentResult(me)?.score
                ?: duel.opponentScore,
        )
    }

    /** My duels, newest first, blocked opponents hidden. */
    fun list(me: AccountId): List<Duel> {
        gate()
        return duelMap.values
            .filter { it.sideOf(me) != null || it.opponent.accountId != me }
            .filter { duel ->
                val opponentId = when (duel.sideOf(me)) {
                    DuelSide.CHALLENGER -> duel.challengedId
                    DuelSide.CHALLENGED -> duel.challengerId
                    null -> duel.opponent.accountId
                }
                opponentId == null || !isBlocked(me, opponentId)
            }
            .sortedByDescending { it.createdAtEpochMs }
            .map { viewed(it, me) }
    }

    private fun stored(me: AccountId, duelId: String): Duel {
        val duel = duelMap[duelId]
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        if (duel.sideOf(me) == null &&
            duel.challengerId != null
        ) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
        return duel
    }

    /** Repair a stuck row in place; returns the row as written. */
    private fun repairIfStuck(duel: Duel): Duel {
        if (!duel.isStuck()) return duel
        val winner = when (duel.outcome()) {
            DuelOutcome.CHALLENGER -> duel.challengerId
            DuelOutcome.CHALLENGED -> duel.challengedId
            else -> null
        }
        val repaired = duel.copy(
            state = DuelState.FINISHED,
            statusWire = "completed",
            winnerId = winner,
        )
        duelMap[duel.id] = repaired
        return repaired
    }

    override suspend fun createDuel(
        me: AccountId,
        challengedId: AccountId,
        deckSnapshotId: String,
        deckTitle: String,
        questionCount: Int,
        seed: String,
        accessToken: String,
    ): Duel {
        gate()
        if (challengedId == me) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        require(questionCount > 0) { "a duel needs at least one question" }
        require(deckSnapshotId.isNotBlank()) { "deck snapshot required" }
        require(seed.isNotBlank()) { "duel seed required" }
        if (isBlocked(me, challengedId) || !areFriends(me, challengedId)) {
            throw SocialException(SocialFailure.NOT_FRIENDS)
        }
        sequence++
        val now = clock()
        val duel = Duel(
            id = "fake-duel-$sequence",
            opponent = profileOf(challengedId),
            state = DuelState.INVITED,
            challengerId = me,
            challengedId = challengedId,
            deckSnapshotId = deckSnapshotId,
            deckTitle = deckTitle,
            questionCount = questionCount,
            seed = seed,
            statusWire = "pending",
            expiresAtEpochMs = now + 7L * 24 * 60 * 60 * 1000,
            createdAtEpochMs = now,
        )
        duelMap[duel.id] = duel
        return viewed(duel, me)
    }

    override suspend fun duel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel {
        gate()
        return viewed(repairIfStuck(stored(me, duelId)), me)
    }

    override suspend fun submitDuelResult(
        me: AccountId,
        duelId: String,
        result: DuelResult,
        accessToken: String,
    ): Duel {
        gate()
        var duel = repairIfStuck(stored(me, duelId))
        var plan = planDuelSubmit(duel, me, result, clock())
        if (!plan.completes) {
            // Race fix (web Item 11): the opponent may have
            // submitted since the first read — re-read and
            // recompute so the second writer completes the duel.
            duel = repairIfStuck(stored(me, duelId))
            plan = planDuelSubmit(duel, me, result, clock())
        }
        val updated = duel.copy(
            state = if (plan.completes) {
                DuelState.FINISHED
            } else {
                DuelState.ACTIVE
            },
            statusWire = if (plan.completes) "completed" else "active",
            challengerResult = if (plan.side == DuelSide.CHALLENGER) {
                result
            } else {
                duel.challengerResult
            },
            challengedResult = if (plan.side == DuelSide.CHALLENGED) {
                result
            } else {
                duel.challengedResult
            },
            winnerId = if (plan.completes) plan.winnerId else duel.winnerId,
        )
        duelMap[duelId] = updated
        return viewed(updated, me)
    }

    override suspend fun declineDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel {
        gate()
        val duel = stored(me, duelId)
        if (duel.challengedId != me || duel.state != DuelState.INVITED) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        val updated = duel.copy(
            state = DuelState.DECLINED, statusWire = "declined",
        )
        duelMap[duelId] = updated
        return viewed(updated, me)
    }

    override suspend fun cancelDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel {
        gate()
        val duel = stored(me, duelId)
        if (duel.challengerId != me || duel.state != DuelState.INVITED) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        val updated = duel.copy(
            state = DuelState.DECLINED, statusWire = "declined",
        )
        duelMap[duelId] = updated
        return viewed(updated, me)
    }

    override suspend fun markDuelExpired(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel {
        gate()
        val duel = stored(me, duelId)
        if (duel.state != DuelState.INVITED &&
            duel.state != DuelState.ACTIVE
        ) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        val updated = duel.copy(
            state = DuelState.EXPIRED, statusWire = "expired",
        )
        duelMap[duelId] = updated
        return viewed(updated, me)
    }

    override suspend fun headToHead(
        me: AccountId,
        friendId: AccountId,
        accessToken: String,
    ): HeadToHeadStats {
        gate()
        return headToHeadStats(list(me), me, friendId)
    }

    override suspend fun duelQuestions(
        me: AccountId,
        duel: Duel,
        localDecks: List<Deck>,
        accessToken: String,
    ): List<Question> {
        gate()
        val fresh = repairIfStuck(stored(me, duel.id))
        val pool = resolvePool(fresh, localDecks)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        val selected = selectDuelQuestions(
            pool, fresh.seed, fresh.questionCount,
        )
        if (selected.isEmpty() || selected.size < fresh.questionCount) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        return selected
    }

    private fun resolvePool(
        duel: Duel,
        localDecks: List<Deck>,
    ): List<Question>? = when (val ref = parseDuelSnapshotId(duel.deckSnapshotId)) {
        is DuelSnapshotRef.Share ->
            snapshotQuestions[ref.token]
                ?: snapshotQuestions[duel.deckSnapshotId]
        is DuelSnapshotRef.Local ->
            localDecks.firstOrNull { it.id.value == ref.deckId }
                ?.let { duelPlayableQuestions(it) }
                ?: snapshotQuestions[ref.deckId]
        null -> null
    }
}

/**
 * Real Supabase PostgREST duel transport. Columns from web
 * `1f31f7c` types (`duels`: id/challenger_id/challenged_id/
 * deck_snapshot_id/deck_title/question_count/seed/status/
 * challenger_score/challenger_time_ms/challenger_hints_used/
 * challenger_completed_at/challenged_* / winner_id/expires_at/
 * created_at/updated_at). Plain table writes exactly like web
 * `duels.ts` — no RPC. Errors throw [SocialException]; nothing
 * is faked or swallowed.
 */
class SupabaseDuelTransport(
    private val config: CloudConfig,
    gates: FeatureGates,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) : DuelTransport {

    init {
        // SOCIAL, not COMPETITION: constructed inside
        // SupabaseSocialTransport, whose contract is SOCIAL.
        // Per-call COMPETITION gating lives in SocialRepository.
        NetworkPolicy.requireConstructable(CloudFeature.SOCIAL, gates, config)
    }

    private val base = config.projectUrl.trimEnd('/')

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun fail(status: Int): Nothing = throw SocialException(
        when (status) {
            401, 403 -> SocialFailure.BLOCKED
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
    ): String {
        val response = http.execute(
            HttpRequest(
                method = "POST",
                url = "$base$path",
                headers = supabaseHeaders(
                    config, accessToken,
                    mapOf("Prefer" to "return=representation"),
                ),
                body = body,
            ),
        )
        if (!response.isSuccess) fail(response.status)
        return response.body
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

    private fun epochMs(value: String?): Long = value?.let {
        runCatching {
            java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli()
        }.getOrNull() ?: runCatching {
            java.time.Instant.parse(it).toEpochMilli()
        }.getOrNull()
    } ?: 0L

    private fun resultFromRow(
        row: JsonObject,
        side: String,
        questionCount: Int,
    ): DuelResult? {
        val score = str(row, "${side}_score")?.toIntOrNull() ?: return null
        val timeMs = str(row, "${side}_time_ms")?.toLongOrNull() ?: return null
        return DuelResult(
            score = score,
            total = questionCount,
            timeMs = timeMs,
            hintsUsed = str(row, "${side}_hints_used")?.toIntOrNull() ?: 0,
        )
    }

    /** Full row → viewer-relative [Duel]; opponent profile filled by caller. */
    internal fun duelFromRow(row: JsonObject, me: AccountId): Duel {
        val challengerId = AccountId(
            str(row, "challenger_id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
        )
        val challengedId = AccountId(
            str(row, "challenged_id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
        )
        val questionCount = str(row, "question_count")?.toIntOrNull() ?: 0
        val status = str(row, "status").orEmpty()
        val challengerResult = resultFromRow(row, "challenger", questionCount)
        val challengedResult = resultFromRow(row, "challenged", questionCount)
        val iAmChallenger = challengerId == me
        return Duel(
            id = str(row, "id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
            opponent = SocialProfile(
                accountId = if (iAmChallenger) challengedId else challengerId,
                displayName = "",
                username = "",
            ),
            state = when (status) {
                "completed", "finished" -> DuelState.FINISHED
                "declined" -> DuelState.DECLINED
                "expired" -> DuelState.EXPIRED
                "pending", "invited" -> DuelState.INVITED
                else -> DuelState.ACTIVE
            },
            myScore = if (iAmChallenger) {
                challengerResult?.score
            } else {
                challengedResult?.score
            },
            opponentScore = if (iAmChallenger) {
                challengedResult?.score
            } else {
                challengerResult?.score
            },
            challengerId = challengerId,
            challengedId = challengedId,
            deckSnapshotId = str(row, "deck_snapshot_id").orEmpty(),
            deckTitle = str(row, "deck_title").orEmpty(),
            questionCount = questionCount,
            seed = str(row, "seed").orEmpty(),
            statusWire = status,
            challengerResult = challengerResult,
            challengedResult = challengedResult,
            winnerId = str(row, "winner_id")?.let { AccountId(it) },
            expiresAtEpochMs = epochMs(str(row, "expires_at")),
            createdAtEpochMs = epochMs(str(row, "created_at")),
        )
    }

    /** Fill opponent display names; missing rows stay placeholder. */
    private suspend fun withProfiles(
        duels: List<Duel>,
        accessToken: String,
    ): List<Duel> {
        val ids = duels.map { it.opponent.accountId.value }.distinct()
        if (ids.isEmpty()) return duels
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
            )
        }.toMap()
        return duels.map { duel ->
            profiles[duel.opponent.accountId]
                ?.let { duel.copy(opponent = it) } ?: duel
        }
    }

    /** My duels, newest first (web `listMyDuels`). */
    suspend fun list(me: AccountId, accessToken: String): List<Duel> {
        val rows = get(
            "/rest/v1/duels?select=*&or=(challenger_id.eq.${enc(me.value)}," +
                "challenged_id.eq.${enc(me.value)})&order=created_at.desc",
            accessToken,
        )
        return withProfiles(
            rows.map { duelFromRow(it.jsonObject, me) },
            accessToken,
        )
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

    override suspend fun createDuel(
        me: AccountId,
        challengedId: AccountId,
        deckSnapshotId: String,
        deckTitle: String,
        questionCount: Int,
        seed: String,
        accessToken: String,
    ): Duel {
        if (challengedId == me) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        require(questionCount > 0) { "a duel needs at least one question" }
        require(deckSnapshotId.isNotBlank()) { "deck snapshot required" }
        require(seed.isNotBlank()) { "duel seed required" }
        // Item 78: the picker is not the enforcement.
        if (!areFriends(me, challengedId, accessToken)) {
            throw SocialException(SocialFailure.NOT_FRIENDS)
        }
        val body = post(
            "/rest/v1/duels",
            buildJsonObject {
                put("challenger_id", me.value)
                put("challenged_id", challengedId.value)
                put("deck_snapshot_id", deckSnapshotId)
                put("deck_title", deckTitle)
                put("question_count", questionCount)
                put("seed", seed)
            }.toString(),
            accessToken,
        )
        val row = (Json.parseToJsonElement(body) as? JsonArray)
            ?.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.UNKNOWN)
        return withProfiles(
            listOf(duelFromRow(row, me)), accessToken,
        ).single()
    }

    /** Raw read; empty = absent or RLS-hidden (indistinguishable). */
    private suspend fun readDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel {
        val rows = get(
            "/rest/v1/duels?select=*&id=eq.${enc(duelId)}",
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        return duelFromRow(row, me)
    }

    /** Complete a stuck row (web `repairStuckDuel`). */
    private suspend fun repairIfStuck(
        me: AccountId,
        duel: Duel,
        accessToken: String,
    ): Duel {
        if (!duel.isStuck()) return duel
        val winner = when (duel.outcome()) {
            DuelOutcome.CHALLENGER -> duel.challengerId
            DuelOutcome.CHALLENGED -> duel.challengedId
            DuelOutcome.DRAW -> null
            DuelOutcome.INCOMPLETE -> return duel
        }
        val rows = patch(
            "/rest/v1/duels?id=eq.${enc(duel.id)}&status=eq.active",
            buildJsonObject {
                put("status", "completed")
                if (winner != null) {
                    put("winner_id", winner.value)
                } else {
                    put("winner_id", JsonNull)
                }
            }.toString(),
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject ?: return duel
        // Merge the patch onto the echoed row (web): the caller
        // sees the duel as written even if the echo is stale.
        return duelFromRow(row, me).copy(
            state = DuelState.FINISHED,
            statusWire = "completed",
            winnerId = winner,
            challengerResult = duel.challengerResult,
            challengedResult = duel.challengedResult,
        )
    }

    override suspend fun duel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel {
        val duel = readDuel(me, duelId, accessToken)
        // A failed repair never fails the read (web getDuel).
        val repaired = runCatching {
            repairIfStuck(me, duel, accessToken)
        }.getOrDefault(duel)
        return withProfiles(listOf(repaired), accessToken).single()
    }

    override suspend fun submitDuelResult(
        me: AccountId,
        duelId: String,
        result: DuelResult,
        accessToken: String,
    ): Duel {
        var duel = repairIfStuck(
            me, readDuel(me, duelId, accessToken), accessToken,
        )
        var plan = planDuelSubmit(duel, me, result, clock())
        if (!plan.completes) {
            // Race fix (web Item 11): re-read immediately before
            // the update and recompute, so the second writer
            // completes the duel instead of both leaving it
            // active. The residual window is closed by the
            // repair sweep on read/list.
            duel = repairIfStuck(
                me, readDuel(me, duelId, accessToken), accessToken,
            )
            plan = planDuelSubmit(duel, me, result, clock())
        }
        val sideWire = if (plan.side == DuelSide.CHALLENGER) {
            "challenger"
        } else {
            "challenged"
        }
        val completedAt = java.time.Instant.ofEpochMilli(clock()).toString()
        // Guards beyond web's eq(id): still open, and my side not
        // already posted — a double-submit or a duel that closed
        // meanwhile conflicts instead of overwriting.
        val rows = patch(
            "/rest/v1/duels?id=eq.${enc(duelId)}" +
                "&status=in.(pending,active)" +
                "&${sideWire}_score=is.null",
            buildJsonObject {
                put("${sideWire}_score", result.score)
                put("${sideWire}_time_ms", result.timeMs)
                put("${sideWire}_hints_used", result.hintsUsed)
                put("${sideWire}_completed_at", completedAt)
                if (plan.completes) {
                    put("status", "completed")
                    if (plan.winnerId != null) {
                        put("winner_id", plan.winnerId.value)
                    } else {
                        put("winner_id", JsonNull)
                    }
                } else {
                    put("status", "active")
                }
            }.toString(),
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.CONFLICT)
        val written = duelFromRow(row, me).copy(
            state = if (plan.completes) {
                DuelState.FINISHED
            } else {
                DuelState.ACTIVE
            },
            statusWire = if (plan.completes) "completed" else "active",
            winnerId = if (plan.completes) plan.winnerId else duel.winnerId,
            challengerResult = if (plan.side == DuelSide.CHALLENGER) {
                result
            } else {
                duel.challengerResult
            },
            challengedResult = if (plan.side == DuelSide.CHALLENGED) {
                result
            } else {
                duel.challengedResult
            },
        )
        return withProfiles(listOf(written), accessToken).single()
    }

    private suspend fun guardedStatusPatch(
        me: AccountId,
        duelId: String,
        guard: String,
        status: String,
        accessToken: String,
    ): Duel {
        val rows = patch(
            "/rest/v1/duels?id=eq.${enc(duelId)}$guard",
            buildJsonObject { put("status", status) }.toString(),
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.CONFLICT)
        return withProfiles(
            listOf(duelFromRow(row, me)), accessToken,
        ).single()
    }

    override suspend fun declineDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel = guardedStatusPatch(
        me, duelId,
        "&challenged_id=eq.${enc(me.value)}&status=eq.pending",
        "declined", accessToken,
    )

    override suspend fun cancelDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel = guardedStatusPatch(
        me, duelId,
        "&challenger_id=eq.${enc(me.value)}&status=eq.pending",
        "declined", accessToken,
    )

    override suspend fun markDuelExpired(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel = guardedStatusPatch(
        me, duelId,
        "&status=in.(pending,active)",
        "expired", accessToken,
    )

    override suspend fun headToHead(
        me: AccountId,
        friendId: AccountId,
        accessToken: String,
    ): HeadToHeadStats {
        // Web getHeadToHead: winner_id over completed duels both
        // directions. Best/streak need scores, so they stay
        // list-derived (headToHeadStats); this is the server count.
        val rows = get(
            "/rest/v1/duels?select=winner_id&status=eq.completed&or=(" +
                "and(challenger_id.eq.${enc(me.value)}," +
                "challenged_id.eq.${enc(friendId.value)})," +
                "and(challenger_id.eq.${enc(friendId.value)}," +
                "challenged_id.eq.${enc(me.value)}))",
            accessToken,
        )
        var wins = 0
        var losses = 0
        var draws = 0
        for (element in rows) {
            when (str(element.jsonObject, "winner_id")) {
                null -> draws++
                me.value -> wins++
                else -> losses++
            }
        }
        return HeadToHeadStats(
            wins = wins, losses = losses, draws = draws,
            total = wins + losses + draws,
            isRivalry = wins + losses + draws >= 10,
        )
    }

    override suspend fun duelQuestions(
        me: AccountId,
        duel: Duel,
        localDecks: List<Deck>,
        accessToken: String,
    ): List<Question> {
        // Re-read so snapshot/seed/count are the server's and RLS
        // proves participation first.
        val fresh = readDuel(me, duel.id, accessToken)
        val pool = when (val ref = parseDuelSnapshotId(fresh.deckSnapshotId)) {
            is DuelSnapshotRef.Share -> sharePool(ref.token, accessToken)
            is DuelSnapshotRef.Local -> {
                val local = localDecks.firstOrNull {
                    it.id.value == ref.deckId
                }
                when {
                    local != null -> duelPlayableQuestions(local)
                    // Bare ids may be legacy share tokens (web).
                    ShareTokens.isValid(ref.deckId) ->
                        sharePool(ref.deckId, accessToken)
                    else -> throw SocialException(SocialFailure.UNKNOWN)
                }
            }
            null -> throw SocialException(SocialFailure.UNKNOWN)
        }
        val selected = selectDuelQuestions(
            pool, fresh.seed, fresh.questionCount,
        )
        if (selected.isEmpty() || selected.size < fresh.questionCount) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        return selected
    }

    private suspend fun sharePool(
        token: String,
        accessToken: String,
    ): List<Question> {
        val body = post(
            "/rest/v1/rpc/read_shared_resource",
            buildJsonObject { put("p_token", token) }.toString(),
            accessToken,
        )
        val result = runCatching {
            Json.parseToJsonElement(body).jsonObject
        }.getOrNull() ?: throw SocialException(SocialFailure.UNKNOWN)
        val payload = result["payload"] as? JsonObject
            ?: throw SocialException(SocialFailure.UNKNOWN)
        if (str(result, "resourceType") != "deck" ||
            str(payload, "resourceType") != "deck"
        ) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        return parseDuelSnapshotQuestions(payload)
    }
}
