package io.github.frxdwashere.knowly.feature.social

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.identity.AccountId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Track AE friends/activity surfaces: invite code, exact-match
 * add-friend, request/friend/blocked sections, remove/cancel
 * confirmations, feed filters + delete-own + load-more, EN
 * and FIL. Fixture state only — no network.
 */
class FriendsActivityScreensTest {

    @get:Rule
    val rule = createComposeRule()

    private val me = AccountId("acct-me")
    private val ana = SocialProfile(
        AccountId("acct-ana"), "Ana", "ana_10",
        totalXp = 900, currentStreak = 5,
    )
    private val ben = SocialProfile(AccountId("acct-ben"), "Ben", "ben_10")
    private val cora =
        SocialProfile(AccountId("acct-cora"), "Cora", "cora_10")
    private val dan = SocialProfile(AccountId("acct-dan"), "Dan", "dan_10")
    private val eve = SocialProfile(AccountId("acct-eve"), "Eve", "eve_10")

    private fun clickNode(node: SemanticsNodeInteraction) {
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode()
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        node.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun setContent(
        state: SocialUiState,
        callbacks: SocialCallbacks = SocialCallbacks(),
        locale: Locale = Locale.ENGLISH,
    ) {
        rule.setContent {
            val context = LocalContext.current
            val configuration = Configuration().apply {
                setLocale(locale)
            }
            CompositionLocalProvider(
                LocalContext provides
                    context.createConfigurationContext(configuration),
                LocalConfiguration provides configuration,
                LocalDensity provides Density(2f, 1f),
            ) {
                KnowlyTheme {
                    SocialScreen(state, callbacks)
                }
            }
        }
    }

    private fun friendsState() = SocialUiState(
        gateOpen = true,
        myAccountId = me,
        myInviteCode = "ME2345",
        friends = listOf(
            Friend(ana, FriendshipState.ACCEPTED),
            Friend(ben, FriendshipState.PENDING_INCOMING),
            Friend(cora, FriendshipState.PENDING_OUTGOING),
            Friend(dan, FriendshipState.BLOCKED, canUnblock = true),
            Friend(eve, FriendshipState.BLOCKED, canUnblock = false),
            Friend(
                SocialProfile(AccountId("acct-fay"), "Fay", "fay_10"),
                FriendshipState.DECLINED,
            ),
        ),
    )

    @Test
    fun friendsSectionsLookupRemoveCancel() {
        var lookup: Pair<FriendLookupKind, String>? = null
        var removed = ""
        var cancelled = ""
        setContent(
            friendsState().copy(lookupResult = cora),
            SocialCallbacks(
                onLookupFriend = { kind, raw -> lookup = kind to raw },
                onSendFriendRequest = {},
                onRemoveFriend = { removed = it.value },
                onCancelOutgoingRequest = { cancelled = it.value },
            ),
        )
        // Invite code card, formatted XXX-XXX.
        rule.onNodeWithTag("my_invite_code").assertExists()
        rule.onNodeWithTag("my_invite_code_value")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("ME2-345").assertIsDisplayed()
        // Exact-match add-friend: lookup disabled until typed.
        rule.onNodeWithTag("add_friend_card").assertExists()
        rule.onNodeWithTag("add_friend_kind").assertExists()
        rule.onNodeWithText("Add a friend").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithTag("add_friend_lookup")
            .performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("add_friend_field")
            .performScrollTo().performTextInput("@Cora_10")
        clickNode(rule.onNodeWithTag("add_friend_lookup"))
        assertEquals(
            FriendLookupKind.USERNAME to "cora_10", lookup,
        )
        // Found Cora, but a request is already outgoing: the
        // reason shows instead of a send button.
        rule.onNodeWithTag("add_friend_found")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("add_friend_reason")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("add_friend_send").assertDoesNotExist()

        // Sections: requests, friends, blocked. Declined Fay
        // renders nowhere.
        rule.onNodeWithText("Friend requests (2)")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("friend_acct-fay").assertDoesNotExist()
        clickNode(rule.onNodeWithTag("cancel_request_acct-cora"))
        assertEquals("acct-cora", cancelled)

        rule.onNodeWithText("Friends (1)").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("900 XP · 5-day streak")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("remove_acct-ana"))
        rule.onNodeWithText("Remove Ana?").assertIsDisplayed()
        clickNode(rule.onNodeWithTag("remove_confirm"))
        assertEquals("acct-ana", removed)

        // Blocked: Dan (my block) can unblock, Eve (hers)
        // gets the honest note and no button.
        rule.onNodeWithText("Blocked (2)").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithTag("unblock_acct-dan")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("unblock_acct-eve").assertDoesNotExist()
        rule.onNodeWithText(
            "Blocked — only they can lift this block.",
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun activityFilterDeleteAndLoadMore() {
        var deleted = ""
        var loadMore = false
        val mine = ActivityItem(
            id = "e1",
            actor = SocialProfile(me, "Me", "me_handle"),
            kind = ActivityKind.STUDIED,
            summary = "",
            atEpochMs = 300,
            actionType = "quiz_completed",
            deckTitle = "Cells",
            percentage = 90,
            xpEarned = 40,
            isMe = true,
        )
        val duel = ActivityItem(
            id = "e2", actor = ana, kind = ActivityKind.DUEL_FINISHED,
            summary = "", atEpochMs = 200,
            actionType = "duel_won", score = 8,
        )
        setContent(
            SocialUiState(
                gateOpen = true,
                myAccountId = me,
                activity = listOf(mine, duel),
                activityHasMore = true,
            ),
            SocialCallbacks(
                onLoadMoreActivity = { loadMore = true },
                onDeleteActivity = { deleted = it },
            ),
        )
        clickNode(
            rule.onNodeWithText("Activity", useUnmergedTree = true),
        )
        rule.onNodeWithText("You").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("finished a quiz — Cells · 90%")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("+40 XP").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("won a duel (8 pts)")
            .performScrollTo().assertIsDisplayed()
        // Filter to duels: my quiz row leaves, duel stays.
        clickNode(rule.onNodeWithTag("activity_filter_DUELS"))
        rule.onNodeWithTag("activity_e1").assertDoesNotExist()
        rule.onNodeWithTag("activity_e2").performScrollTo()
            .assertIsDisplayed()
        clickNode(rule.onNodeWithTag("activity_filter_ALL"))
        // Delete is own-only.
        rule.onNodeWithTag("activity_delete_e2").assertDoesNotExist()
        clickNode(rule.onNodeWithTag("activity_delete_e1"))
        assertEquals("e1", deleted)
        clickNode(rule.onNodeWithTag("activity_load_more"))
        assertEquals(true, loadMore)
    }

    @Test
    fun filipinoFriendsAndActivity() {
        setContent(
            friendsState().copy(
                activity = listOf(
                    ActivityItem(
                        id = "e1", actor = ana,
                        kind = ActivityKind.STUDIED, summary = "",
                        atEpochMs = 100,
                        actionType = "deck_finished",
                        deckTitle = "Cells",
                    ),
                ),
            ),
            SocialCallbacks(onLookupFriend = { _, _ -> }),
            locale = Locale.forLanguageTag("fil"),
        )
        rule.onNodeWithText("Magdagdag ng kaibigan")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Ang invite code ko")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Mga kaibigan (1)")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Naka-block (2)")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(
            "Naka-block — sila lang ang puwedeng mag-alis " +
                "ng block na ito.",
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun emptySectionsAndLookupOutcomes() {
        setContent(
            SocialUiState(
                gateOpen = true,
                myAccountId = me,
                lookupError = FriendLookupError.NOT_FOUND,
                lookupSent = true,
            ),
            SocialCallbacks(
                onLookupFriend = { _, _ -> },
                onSendFriendRequest = {},
            ),
        )
        rule.onNodeWithTag("add_friend_error")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("add_friend_sent")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("requests_empty")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("friends_empty")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("blocked_empty")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun activityEmptyAndFilterEmpty() {
        setContent(
            SocialUiState(gateOpen = true, myAccountId = me),
        )
        clickNode(
            rule.onNodeWithText("Activity", useUnmergedTree = true),
        )
        rule.onNodeWithTag("activity_empty")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun activityFilterWithNoMatches() {
        setContent(
            SocialUiState(
                gateOpen = true,
                myAccountId = me,
                activity = listOf(
                    ActivityItem(
                        id = "e2", actor = ana,
                        kind = ActivityKind.DUEL_FINISHED,
                        summary = "", atEpochMs = 200,
                        actionType = "duel_won", score = 8,
                    ),
                ),
            ),
        )
        clickNode(
            rule.onNodeWithText("Activity", useUnmergedTree = true),
        )
        clickNode(rule.onNodeWithTag("activity_filter_STUDY"))
        rule.onNodeWithTag("activity_filter_empty")
            .performScrollTo().assertIsDisplayed()
    }
}
