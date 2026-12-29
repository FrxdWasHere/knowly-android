package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.DenyReason
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.GateClosedException
import io.github.frxdwashere.knowly.core.identity.NetworkPolicy
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/**
 * Streak-race repository (Track AG): session/gate checks plus
 * the web orchestration that lives outside the raw table calls —
 * route-load backfill + evaluate (`streak-races.tsx`, Item 68)
 * and after-session sync (`social-sync.ts`). Standalone like
 * [SocialRepository] so app wiring can construct it beside it;
 * entry points check profile/session/config before touching the
 * transport, so demo/local/signed-out records zero requests.
 */
class StreakRaceRepository(
    private val transport: StreakRaceTransport,
    private val gates: FeatureGates,
    private val config: CloudConfig?,
    private val profileProvider: () -> ProfileKind,
    private val sessionProvider: () -> Session?,
    /** True only with [FakeStreakRaceTransport]; see SocialRepository. */
    private val allowFakeTransportWithoutEvidence: Boolean = false,
    private val todayProvider: () -> LocalDate = { LocalDate.now() },
    private val zone: ZoneId = ZoneId.systemDefault(),
) {

    /** UI state: is the feature even offerable right now? */
    fun decision() = NetworkPolicy.decide(
        profile = profileProvider(),
        signedIn = sessionProvider() != null,
        feature = CloudFeature.COMPETITION,
        gates = gates,
        config = config,
    )

    /** My account id when signed in (for viewer-relative UI). */
    fun myAccountId(): AccountId? = sessionProvider()?.accountId

    private fun requireAccess(): Session {
        val session = sessionProvider()
        if (allowFakeTransportWithoutEvidence) {
            when (profileProvider()) {
                ProfileKind.DEMO -> throw GateClosedException(
                    CloudFeature.COMPETITION,
                    listOf(DenyReason.DEMO_PROFILE),
                )
                ProfileKind.LOCAL -> throw GateClosedException(
                    CloudFeature.COMPETITION,
                    listOf(DenyReason.LOCAL_ONLY_PROFILE),
                )
                ProfileKind.ACCOUNT -> Unit
            }
            return session ?: throw GateClosedException(
                CloudFeature.COMPETITION,
                listOf(DenyReason.SIGNED_OUT),
            )
        }
        val decision = decision()
        if (!decision.allowed || session == null) {
            throw GateClosedException(
                CloudFeature.COMPETITION, decision.reasons,
            )
        }
        return session
    }

    /**
     * My races, newest first. Viewing judges races too (web
     * route load): each active race is backfilled from local
     * [studyDays] first — a day studied offline counts — then
     * evaluated, so a race past its end closes even when nobody
     * studies any more. One race failing (including the server
     * guard's not-decided-yet-in-UTC rejection) never blocks the
     * list; that race simply stays active until the next view.
     * The list is refetched once if any race flipped.
     */
    suspend fun races(
        studyDays: Map<String, Int> = emptyMap(),
    ): List<StreakRace> {
        val session = requireAccess()
        val listed = transport.myStreakRaces(
            session.accountId, null, session.accessToken,
        )
        val active = listed.filter {
            it.status == StreakRaceStatus.ACTIVE &&
                it.startedAtEpochMs != null
        }
        if (active.isEmpty()) return listed
        var changed = false
        for (race in active) {
            try {
                backfill(session, race, studyDays)
                val judged = evaluate(session, race.id)
                if (judged.status != race.status) changed = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One race failing must not block the page (web).
            }
        }
        if (!changed) return listed
        return runCatching {
            transport.myStreakRaces(
                session.accountId, null, session.accessToken,
            )
        }.getOrDefault(listed)
    }

    /** One race by id. */
    suspend fun race(raceId: String): StreakRace {
        val session = requireAccess()
        return transport.streakRace(
            session.accountId, raceId, session.accessToken,
        )
    }

    /** Challenge an accepted friend (7/14/30 days). */
    suspend fun createRace(
        friendId: AccountId,
        durationDays: Int,
    ): StreakRace {
        val session = requireAccess()
        if (friendId == session.accountId) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        return transport.createStreakRace(
            session.accountId, friendId, durationDays,
            session.accessToken,
        )
    }

    /** Accept a pending race (player B): starts the clock. */
    suspend fun acceptRace(raceId: String): StreakRace {
        val session = requireAccess()
        return transport.acceptStreakRace(
            session.accountId, raceId, session.accessToken,
        )
    }

    /** Decline / withdraw / cancel — lands `cancelled`. */
    suspend fun cancelRace(raceId: String): StreakRace {
        val session = requireAccess()
        return transport.cancelStreakRace(
            session.accountId, raceId, session.accessToken,
        )
    }

    /** Day rows for progress dots, in day order. */
    suspend fun raceDays(raceId: String): List<StreakRaceDay> {
        val session = requireAccess()
        return transport.streakRaceDays(
            session.accountId, raceId, session.accessToken,
        )
    }

    /**
     * Backfill an active race from local [studyDays] (web
     * `backfillRaceDays`): one idempotent upsert per studied race
     * day up to today. Returns how many days were written; a
     * non-active race writes nothing.
     */
    suspend fun backfillRaceDays(
        raceId: String,
        studyDays: Map<String, Int>,
    ): Int {
        val session = requireAccess()
        val race = transport.streakRace(
            session.accountId, raceId, session.accessToken,
        )
        return backfill(session, race, studyDays)
    }

    private suspend fun backfill(
        session: Session,
        race: StreakRace,
        studyDays: Map<String, Int>,
    ): Int {
        if (race.status != StreakRaceStatus.ACTIVE) return 0
        val startKey = race.startDayKey(zone) ?: return 0
        val keys = raceDaysToBackfill(
            race.durationDays, startKey, studyDays, todayProvider(),
        )
        for (key in keys) {
            transport.markRaceDayStudied(
                session.accountId, race.id, key, session.accessToken,
            )
        }
        return keys.size
    }

    /**
     * Evaluate an active race as of today and, when decided,
     * flip it to completed with the winner (null on a draw) —
     * web `evaluateRace`. Ongoing and non-active races return
     * unchanged. A server rejection (not decided yet in UTC)
     * propagates; the race stays active.
     */
    suspend fun evaluateRace(raceId: String): StreakRace {
        val session = requireAccess()
        return evaluate(session, raceId)
    }

    private suspend fun evaluate(
        session: Session,
        raceId: String,
    ): StreakRace {
        val race = transport.streakRace(
            session.accountId, raceId, session.accessToken,
        )
        if (race.status != StreakRaceStatus.ACTIVE) return race
        val startKey = race.startDayKey(zone) ?: return race
        val days = transport.streakRaceDays(
            session.accountId, raceId, session.accessToken,
        )
        fun studied(userId: AccountId): Set<String> = days
            .filter { it.userId == userId && it.completed }
            .map { it.day }.toSet()
        val outcome = evaluateStreakRace(
            race.durationDays,
            startKey,
            studied(race.playerAId),
            studied(race.playerBId),
            todayProvider(),
        )
        val winnerId = when (outcome) {
            StreakRaceOutcome.Ongoing -> return race
            is StreakRaceOutcome.AWon -> race.playerAId
            is StreakRaceOutcome.BWon -> race.playerBId
            is StreakRaceOutcome.Draw -> null
        }
        return transport.completeStreakRace(
            session.accountId, raceId, winnerId, session.accessToken,
        )
    }

    /**
     * After-session sync (web `social-sync.ts`): for every active
     * race, backfill from [studyDays], mark today studied, then
     * evaluate. Never throws for race failures — one race failing
     * must not block the others or the session flow. Returns how
     * many races were synced; zero when signed out/demo/local
     * (no requests are made then).
     */
    suspend fun syncAfterSession(
        studyDays: Map<String, Int>,
    ): Int {
        val session = try {
            requireAccess()
        } catch (e: GateClosedException) {
            return 0
        }
        val active = try {
            transport.myStreakRaces(
                session.accountId,
                StreakRaceStatus.ACTIVE,
                session.accessToken,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return 0
        }
        var synced = 0
        for (race in active) {
            try {
                backfill(session, race, studyDays)
                transport.markRaceDayStudied(
                    session.accountId,
                    race.id,
                    todayProvider().toString(),
                    session.accessToken,
                )
                evaluate(session, race.id)
                synced++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Race marking must never break the session flow.
            }
        }
        return synced
    }
}
