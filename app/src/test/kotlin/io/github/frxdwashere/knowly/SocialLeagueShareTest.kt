package io.github.frxdwashere.knowly

import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.XpGrantResult
import io.github.frxdwashere.knowly.feature.social.DuelWinBonusAward
import io.github.frxdwashere.knowly.feature.social.LiveRoomXpAward
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Track Y/AA app hooks: league history parsing from a backup
 * export and once-only finished-room / duel-bonus recording
 * (session + lifetime XP grant).
 */
class SocialLeagueShareTest {

    @Test
    fun `parse history and accumulator from backup export`() {
        val snapshot = parseLeagueHistorySnapshot(
            """
            {"state":{
              "history":[
                {"id":"s1","createdAt":1000,"xpEarned":50},
                {"id":"s2","date":2000,"xpEarned":30},
                {"id":"s3","endedAt":3000,"xpAwarded":20},
                {"id":"bad","xpEarned":999},
                {"id":"bad2","createdAt":4000},
                "junk"
              ],
              "leagueXpByWeek":{"2026-12-28":500,"bad":"x"}
            }}
            """.trimIndent(),
        )
        assertEquals(3, snapshot.history.size)
        assertEquals(100, snapshot.history.sumOf { it.xpEarned })
        assertEquals(mapOf("2026-12-28" to 500), snapshot.leagueXpByWeek)
        assertTrue(parseLeagueHistorySnapshot(null).history.isEmpty())
        assertTrue(parseLeagueHistorySnapshot("not json").history.isEmpty())
        assertTrue(parseLeagueHistorySnapshot("{}").history.isEmpty())
    }

    /**
     * Repository proxy recording finishSession + grantXp, with
     * the grant ledger modelled faithfully: first source+key
     * grants, replays report AlreadyGranted.
     */
    private class RecordingRepository {
        val finished = mutableListOf<Array<Any?>>()
        val grants = mutableListOf<Array<Any?>>()
        private val grantedKeys = mutableSetOf<String>()
        val repository: KnowlyRepository = Proxy.newProxyInstance(
            KnowlyRepository::class.java.classLoader,
            arrayOf(KnowlyRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "finishSession" -> {
                    finished += args ?: emptyArray()
                    null
                }
                "grantXp" -> {
                    val call = args ?: emptyArray()
                    grants += call
                    val key = "${call[2]}:${call[3]}"
                    if (grantedKeys.add(key)) {
                        XpGrantResult.Granted(Progress(), call[1] as Int)
                    } else {
                        XpGrantResult.AlreadyGranted(Progress())
                    }
                }
                else -> null
            }
        } as KnowlyRepository
    }

    @Test
    fun `record live room session and lifetime grant once only`() =
        runBlocking {
            val recording = RecordingRepository()
            val award = LiveRoomXpAward(
                roomId = "room-1",
                userId = AccountId("acct-me"),
                deckTitle = "Biology",
                answeredCount = 3,
                correctCount = 2,
                skippedCount = 2,
                score = 27,
                totalTimeMs = 6_000L,
                xpEarned = 20,
            )
            // Demo never records or grants.
            assertFalse(
                recordLiveRoomSession(
                    recording.repository, AppProfile.DEMO, award, 100_000L,
                ),
            )
            assertTrue(recording.finished.isEmpty())
            assertTrue(recording.grants.isEmpty())

            assertTrue(
                recordLiveRoomSession(
                    recording.repository, AppProfile.LOCAL, award, 100_000L,
                ),
            )
            // Once-only: a revisit grants nothing again (the
            // session replay is the data layer's no-op).
            assertFalse(
                recordLiveRoomSession(
                    recording.repository, AppProfile.LOCAL, award, 101_000L,
                ),
            )
            val args = recording.finished.first()
            assertEquals(AppProfile.LOCAL, args[0])
            assertEquals("live-room:room-1:acct-me", args[1])
            assertEquals(SessionMode.QUIZ, args[2])
            assertEquals(null, args[3])
            val summary = args[4] as SessionSummary
            assertEquals(5, summary.total)
            assertEquals(3, summary.answered)
            assertEquals(2, summary.correct)
            assertEquals(1, summary.incorrect)
            assertEquals(2, summary.skipped)
            assertEquals(20, summary.xpEarned)
            assertEquals(40.0, summary.accuracyPercent, 0.001)
            assertEquals(6_000L, summary.durationMs)
            assertEquals(94_000L, args[5])
            assertEquals(100_000L, args[6])
            // Lifetime XP grant: amount/source/key/now.
            val grant = recording.grants.first()
            assertEquals(AppProfile.LOCAL, grant[0])
            assertEquals(20, grant[1])
            assertEquals("live_room", grant[2])
            assertEquals("live-room:room-1:acct-me", grant[3])
            assertEquals(100_000L, grant[4])
        }

    @Test
    fun `record duel win bonus session and lifetime grant once only`() =
        runBlocking {
            val recording = RecordingRepository()
            val award = DuelWinBonusAward(
                duelId = "duel-1",
                userId = AccountId("acct-me"),
                deckTitle = "Biology",
            )
            assertFalse(
                recordDuelWinBonus(
                    recording.repository, AppProfile.DEMO, award, 50_000L,
                ),
            )
            assertTrue(recording.finished.isEmpty())
            assertTrue(recording.grants.isEmpty())

            assertTrue(
                recordDuelWinBonus(
                    recording.repository, AppProfile.LOCAL, award, 50_000L,
                ),
            )
            // Second moment (submit + open-later) never re-pays.
            assertFalse(
                recordDuelWinBonus(
                    recording.repository, AppProfile.LOCAL, award, 51_000L,
                ),
            )
            val args = recording.finished.first()
            assertEquals("duel-win-bonus:duel-1:acct-me", args[1])
            assertEquals(SessionMode.QUIZ, args[2])
            val summary = args[4] as SessionSummary
            assertEquals(0, summary.total)
            assertEquals(0, summary.answered)
            assertEquals(25, summary.xpEarned)
            assertEquals(0L, summary.durationMs)
            val grant = recording.grants.first()
            assertEquals(25, grant[1])
            assertEquals("duel_win_bonus", grant[2])
            assertEquals("duel-win-bonus:duel-1:acct-me", grant[3])
        }
}
