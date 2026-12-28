package io.github.frxdwashere.knowly.feature.social

/**
 * In-app notification counts (Track S, wave 4): the numbers behind
 * the More-tab / Social-entry badge and the Social screen's
 * notification summary. No push/FCM — these are in-app only, fed by
 * the `chat-notifications:<uid>` and `friendships:incoming:<uid>`
 * realtime channels signalling "reload", with REST as the truth
 * ([SocialRepository.notificationCounts]).
 *
 * "Unread" is honest about what the backend can prove: there is no
 * server read-state column (no `last_read_at` on
 * `chat_thread_members`, verified against web types 2026-12-28), so
 * unread = messages from other people in my threads newer than this
 * device's last-seen watermark for the account (owned by the app
 * shell; first sight of an account starts the watermark at now, so
 * pre-existing history is never dressed up as unread). Incoming
 * friend requests are server truth and need no watermark.
 *
 * Demo / signed-out / unconfigured are always [Zero]: the shell
 * never fetches, and the repository gate refuses before any
 * transport call, so no count here is ever faked or seeded.
 */
data class SocialNotificationCounts(
    val unreadMessages: Int = 0,
    val incomingFriendRequests: Int = 0,
    /** Per-thread unread, for the chat list's unread chips. */
    val unreadByThread: Map<String, Int> = emptyMap(),
) {
    init {
        require(unreadMessages >= 0 && incomingFriendRequests >= 0) {
            "notification counts are never negative"
        }
        require(unreadByThread.values.all { it > 0 }) {
            "per-thread unread holds positive counts only"
        }
    }

    /** Badge number: unread messages + incoming friend requests. */
    val total: Int get() = unreadMessages + incomingFriendRequests

    /** After the user has seen Social: unread clears, requests stay. */
    fun markedSeen(): SocialNotificationCounts = copy(
        unreadMessages = 0,
        unreadByThread = emptyMap(),
    )

    companion object {
        val Zero = SocialNotificationCounts()

        /**
         * Derive counts from REST truth: [friends] for incoming
         * requests, [unreadByThread] from the unread-messages query.
         * The message total is the sum of the per-thread counts, so
         * badge and chat chips can never disagree.
         */
        fun from(
            friends: List<Friend>,
            unreadByThread: Map<String, Int>,
        ): SocialNotificationCounts {
            val positive = unreadByThread.filterValues { it > 0 }
            return SocialNotificationCounts(
                unreadMessages = positive.values.sum(),
                incomingFriendRequests = friends.count {
                    it.state == FriendshipState.PENDING_INCOMING
                },
                unreadByThread = positive,
            )
        }
    }
}
