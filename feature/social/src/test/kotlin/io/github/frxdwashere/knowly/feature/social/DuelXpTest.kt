package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Track AA: duel XP/activity rules. Pins web `1f31f7c`
 * (`duel-scoring.ts` +25, duel play route activity events,
 * `maybeAwardDuelWinBonus` payable moments) with Android's
 * honest xp_earned: no base duel quiz XP is granted yet, so
 * the feed reports 0 / +25, never invented attempt XP.
 */
class DuelXpTest {

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")

    private fun duel(
        state: DuelState,
        winnerId: AccountId? = null,
    ) = Duel(
        id = "duel-1",
        opponent = SocialProfile(friend, "Friend", "friend"),
        state = state,
        challengerId = me,
        challengedId = friend,
        deckTitle = "Biology",
        questionCount = 10,
        winnerId = winnerId,
    )

    @Test
    fun `win bonus owed only for a completed duel I won`() {
        val award = duelWinBonusAward(
            duel(DuelState.FINISHED, winnerId = me), me,
        )!!
        assertEquals(25, award.xpEarned)
        assertEquals(DUEL_WIN_BONUS_XP, award.xpEarned)
        assertEquals("duel-win-bonus:duel-1:acct-me", award.sessionId)
        assertEquals("duel_win_bonus", award.grantSource)
        assertEquals(award.sessionId, award.grantKey)
        assertEquals("Biology", award.deckTitle)

        // Draw, opponent won, not completed, signed out: nothing.
        assertNull(duelWinBonusAward(duel(DuelState.FINISHED), me))
        assertNull(
            duelWinBonusAward(
                duel(DuelState.FINISHED, winnerId = friend), me,
            ),
        )
        assertNull(
            duelWinBonusAward(
                duel(DuelState.ACTIVE, winnerId = me), me,
            ),
        )
        assertNull(
            duelWinBonusAward(
                duel(DuelState.FINISHED, winnerId = me), null,
            ),
        )
    }

    @Test
    fun `submit logs duel_completed and duel_won only on my win`() {
        val attempt = DuelResult(
            score = 8, total = 10, timeMs = 60_000, hintsUsed = 1,
        )
        val won = duelSubmitActivityEvents(
            duel(DuelState.FINISHED, winnerId = me), me, attempt,
        )
        assertEquals(
            listOf("duel_completed", "duel_won"),
            won.map { it.actionType },
        )
        for (event in won) {
            assertEquals("duel-1", event.duelId)
            assertEquals("Biology", event.deckTitle)
            assertEquals(8, event.score)
            assertEquals(80, event.percentage)
        }
        assertEquals(0, won[0].xpEarned)
        assertEquals(25, won[1].xpEarned)

        // First submit (duel still open): completed only, as web.
        val open = duelSubmitActivityEvents(
            duel(DuelState.ACTIVE), me, attempt,
        )
        assertEquals(listOf("duel_completed"), open.map { it.actionType })

        // Completed but opponent won / draw: completed only.
        for (winner in listOf(friend, null)) {
            val events = duelSubmitActivityEvents(
                duel(DuelState.FINISHED, winnerId = winner), me, attempt,
            )
            assertEquals(
                listOf("duel_completed"),
                events.map { it.actionType },
            )
        }
    }

    @Test
    fun `activity percentage rounds like web and survives zero total`() {
        val events = duelSubmitActivityEvents(
            duel(DuelState.ACTIVE), me,
            DuelResult(score = 2, total = 3, timeMs = 1, hintsUsed = 0),
        )
        assertEquals(67, events.single().percentage)
        val zero = duelSubmitActivityEvents(
            duel(DuelState.ACTIVE), me,
            DuelResult(score = 0, total = 0, timeMs = 1, hintsUsed = 0),
        )
        assertEquals(0, zero.single().percentage)
    }
}
