package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.model.Progress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Track AA: lifetime XP grant transition. The Room wrapper adds
 * the write mutex + transaction around [applyXpGrant]; these
 * pin the fold itself — once-only per source+key, XP-only (no
 * fabricated totals), ledger preserved through the payload
 * shape backup export/import round-trips.
 */
class XpGrantTest {

    private fun payloadOf(transition: XpGrantTransition): JsonObject =
        Json.parseToJsonElement(transition.payloadJson!!).jsonObject

    @Test
    fun `grant folds xp and lifetime xp only`() {
        val before = Progress(
            xp = 100, lifetimeXp = 250, totalAnswered = 40,
            totalCorrect = 30, streak = 3, quizzesCompleted = 5,
        )
        val transition = applyXpGrant(
            before, payload = null, amount = 25,
            source = "duel_win_bonus", idempotencyKey = "duel-1:acct-me",
        )
        val granted = transition.result as XpGrantResult.Granted
        assertEquals(25, granted.amount)
        assertEquals(125L, granted.progress.xp)
        assertEquals(275L, granted.progress.lifetimeXp)
        // Nothing else is fabricated by a grant.
        assertEquals(40, granted.progress.totalAnswered)
        assertEquals(30, granted.progress.totalCorrect)
        assertEquals(3, granted.progress.streak)
        assertEquals(5, granted.progress.quizzesCompleted)
        assertEquals(
            listOf("duel_win_bonus:duel-1:acct-me"),
            xpGrantLedger(payloadOf(transition)),
        )
        // Exported progress JSON carries the folded totals.
        val payload = payloadOf(transition)
        assertEquals(
            "125",
            (payload["xp"] as JsonPrimitive).content,
        )
        assertEquals(
            "275",
            (payload["lifetimeXp"] as JsonPrimitive).content,
        )
    }

    @Test
    fun `replay of same source and key grants nothing twice`() {
        val first = applyXpGrant(
            Progress(xp = 10, lifetimeXp = 10), null, 20,
            "live_room", "live-room:room-1:acct-me",
        )
        val granted = first.result as XpGrantResult.Granted
        val replay = applyXpGrant(
            granted.progress, payloadOf(first), 20,
            "live_room", "live-room:room-1:acct-me",
        )
        assertTrue(replay.result is XpGrantResult.AlreadyGranted)
        assertEquals(30L, replay.result.progress.lifetimeXp)
        assertNull(replay.payloadJson)
        // Same key under another source is a different grant.
        val other = applyXpGrant(
            granted.progress, payloadOf(first), 20,
            "duel_win_bonus", "live-room:room-1:acct-me",
        )
        assertTrue(other.result is XpGrantResult.Granted)
        assertEquals(50L, other.result.progress.lifetimeXp)
        assertEquals(2, xpGrantLedger(payloadOf(other)).size)
    }

    @Test
    fun `zero amount records its key exactly once`() {
        val first = applyXpGrant(
            Progress(), null, 0, "live_room", "live-room:room-2:acct-me",
        )
        assertTrue(first.result is XpGrantResult.Granted)
        assertEquals(0L, first.result.progress.lifetimeXp)
        val replay = applyXpGrant(
            first.result.progress, payloadOf(first), 0,
            "live_room", "live-room:room-2:acct-me",
        )
        assertTrue(replay.result is XpGrantResult.AlreadyGranted)
    }

    @Test
    fun `invalid grants are rejected without a payload write`() {
        val before = Progress(xp = 5, lifetimeXp = 5)
        val invalid = listOf(
            Triple(-1, "live_room", "k"),
            Triple(10, "", "k"),
            Triple(10, "  ", "k"),
            Triple(10, "Live Room", "k"),
            Triple(10, "live:room", "k"),
            Triple(10, "live_room", ""),
            Triple(10, "live_room", "  "),
            Triple(10, "a".repeat(XP_GRANT_MAX_PART_LENGTH + 1), "k"),
            Triple(10, "live_room", "k".repeat(XP_GRANT_MAX_PART_LENGTH + 1)),
        )
        for ((amount, source, key) in invalid) {
            val transition = applyXpGrant(before, null, amount, source, key)
            assertTrue(
                "$amount/$source/$key",
                transition.result is XpGrantResult.Rejected,
            )
            assertEquals(5L, transition.result.progress.lifetimeXp)
            assertNull(transition.payloadJson)
        }
    }

    @Test
    fun `ledger and unknown payload fields survive the fold`() {
        val payload = JsonObject(
            mapOf(
                "futureWebField" to JsonPrimitive("keep-me"),
                "appliedSessionIds" to JsonArray(
                    listOf(JsonPrimitive("session-1")),
                ),
                XP_GRANT_LEDGER_KEY to JsonArray(
                    listOf(
                        JsonPrimitive("live_room:old"),
                        JsonPrimitive("live_room:old"),
                        JsonPrimitive(""),
                    ),
                ),
            ),
        )
        val transition = applyXpGrant(
            Progress(appliedSessionIds = listOf("session-1")),
            payload, 10, "live_room", "new",
        )
        val stored = payloadOf(transition)
        assertEquals(
            "keep-me",
            (stored["futureWebField"] as JsonPrimitive).content,
        )
        assertEquals(
            listOf("live_room:old", "live_room:new"),
            xpGrantLedger(stored),
        )
    }

    @Test
    fun `corrupt ledger reads empty and ledger is capped`() {
        val corrupt = JsonObject(
            mapOf(XP_GRANT_LEDGER_KEY to JsonPrimitive("junk")),
        )
        assertEquals(emptyList<String>(), xpGrantLedger(corrupt))
        assertEquals(emptyList<String>(), xpGrantLedger(null))

        val full = JsonObject(
            mapOf(
                XP_GRANT_LEDGER_KEY to JsonArray(
                    (1..XP_GRANT_LEDGER_CAP).map {
                        JsonPrimitive("live_room:room-$it")
                    },
                ),
            ),
        )
        val transition = applyXpGrant(
            Progress(), full, 10, "live_room", "room-new",
        )
        val ledger = xpGrantLedger(payloadOf(transition))
        assertEquals(XP_GRANT_LEDGER_CAP, ledger.size)
        assertEquals("live_room:room-2", ledger.first())
        assertEquals("live_room:room-new", ledger.last())
    }

    @Test
    fun `xp saturates instead of overflowing`() {
        val transition = applyXpGrant(
            Progress(xp = Long.MAX_VALUE - 5, lifetimeXp = Long.MAX_VALUE),
            null, 25, "duel_win_bonus", "duel-9:acct-me",
        )
        assertEquals(Long.MAX_VALUE, transition.result.progress.xp)
        assertEquals(
            Long.MAX_VALUE,
            transition.result.progress.lifetimeXp,
        )
    }
}
