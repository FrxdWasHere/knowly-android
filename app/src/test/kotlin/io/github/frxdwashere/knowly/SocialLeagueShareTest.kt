package io.github.frxdwashere.knowly

import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.feature.social.LiveRoomXpAward
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Track Y app hooks: league history parsing from a backup
 * export and once-only finished-room session recording.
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

    @Test
    fun `record live room session once only with quiz summary`() =
        runBlocking {
            val finished = mutableListOf<Array<Any?>>()
            val repository = Proxy.newProxyInstance(
                KnowlyRepository::class.java.classLoader,
                arrayOf(KnowlyRepository::class.java),
            ) { _, method, args ->
                if (method.name == "finishSession") {
                    finished += args ?: emptyArray()
                }
                null
            } as KnowlyRepository
            val claimed = mutableSetOf<String>()
            val guard = object : LiveRoomAwardGuard {
                override fun claim(awardKey: String): Boolean =
                    claimed.add(awardKey)
            }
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
            // Demo never records.
            assertFalse(
                recordLiveRoomSession(
                    repository, AppProfile.DEMO, guard, award, 100_000L,
                ),
            )
            assertTrue(finished.isEmpty())
            assertTrue(claimed.isEmpty())

            assertTrue(
                recordLiveRoomSession(
                    repository, AppProfile.LOCAL, guard, award, 100_000L,
                ),
            )
            // Once-only: a revisit/replay records nothing again.
            assertFalse(
                recordLiveRoomSession(
                    repository, AppProfile.LOCAL, guard, award, 101_000L,
                ),
            )
            assertEquals(1, finished.size)
            val args = finished.single()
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
        }
}
