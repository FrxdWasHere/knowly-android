package io.github.frxdwashere.knowly

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.feature.social.SocialNotificationCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Track S shell badge decisions: gating and the seen watermark. */
class SocialBadgeTest {

    private val account = AccountId("acct-me")
    private val counts = SocialNotificationCounts(
        unreadMessages = 3,
        incomingFriendRequests = 1,
        unreadByThread = mapOf("dm-1" to 3),
    )

    @Test
    fun `badge live only for signed-in non-demo configured`() {
        assertTrue(socialBadgeLive(AppProfile.LOCAL, account, true))
        assertFalse(socialBadgeLive(AppProfile.DEMO, account, true))
        assertFalse(socialBadgeLive(AppProfile.LOCAL, null, true))
        assertFalse(socialBadgeLive(AppProfile.LOCAL, account, false))
        assertFalse(socialBadgeLive(AppProfile.DEMO, null, false))
    }

    @Test
    fun `demo and signed-out render zero even with stale counts`() {
        assertEquals(counts, socialBadgeCounts(live = true, counts))
        assertEquals(
            SocialNotificationCounts.Zero,
            socialBadgeCounts(live = false, counts),
        )
    }

    @Test
    fun `first sight watermark starts now, history is not unread`() {
        assertEquals(5_000L, resolveSeenWatermark(null, 5_000L))
    }

    @Test
    fun `stored watermark is kept, future and negative clamp to now`() {
        assertEquals(1_000L, resolveSeenWatermark(1_000L, 5_000L))
        assertEquals(5_000L, resolveSeenWatermark(9_000L, 5_000L))
        assertEquals(5_000L, resolveSeenWatermark(-1L, 5_000L))
    }
}
