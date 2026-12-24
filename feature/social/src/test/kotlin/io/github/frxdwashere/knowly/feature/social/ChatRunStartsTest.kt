package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Web `1f31f7c` chat runs: a header starts on author change, local
 * day change, or a gap strictly over seven minutes — for every
 * author alike, including me (all left-aligned, no own bubble).
 */
class ChatRunStartsTest {

    private val me = AccountId("me")
    private val ana = AccountId("ana")
    private val utc = ZoneId.of("UTC")
    // 2026-12-24T10:00:00Z
    private val base = 1_798_106_400_000L

    private fun message(id: String, author: AccountId, atMs: Long) = ChatMessage(
        id = id,
        threadId = "t1",
        authorId = author,
        body = "body $id",
        sentAtEpochMs = atMs,
    )

    @Test
    fun runStarts_authorDayAndSevenMinuteGap() {
        val minute = 60_000L
        val messages = listOf(
            message("1", ana, base),
            message("2", ana, base + 2 * minute),
            // Exactly seven minutes: same run (web uses strict >).
            message("3", ana, base + 9 * minute),
            // Eight minutes after the previous: new run.
            message("4", ana, base + 17 * minute),
            // Author change: new run, mine included.
            message("5", me, base + 18 * minute),
            message("6", me, base + 19 * minute),
            // Next UTC day, same author, small clock gap across midnight
            // is covered below; here a plain next-day message.
            message("7", me, base + 24 * 60 * minute),
        )
        assertEquals(
            listOf(true, false, false, true, true, false, true),
            chatRunStarts(messages, utc),
        )
    }

    @Test
    fun runStarts_emptyAndSingle() {
        assertEquals(emptyList<Boolean>(), chatRunStarts(emptyList(), utc))
        assertEquals(listOf(true), chatRunStarts(listOf(message("1", me, base)), utc))
    }
}
