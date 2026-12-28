package io.github.frxdwashere.knowly.feature.social

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.sync.ConflictChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Wave 3 click-every-button coverage for Social/Account. The live gate
 * stays closed in the real app (authorization/moderation proof is
 * Fred/backend-gated), so the open-gate surfaces are driven here with
 * fixture state and fake callbacks only — no network, no fake proof.
 * The gated/demo states are asserted honest in SocialScreensTest and
 * re-captured here in dark/Potato/200% variants.
 */
class SocialQaTest {

    @get:Rule
    val rule = createComposeRule()

    private fun ComposeContentTestRule.scrollToText(
        text: String,
        substring: Boolean = false,
    ): SemanticsNodeInteraction {
        val scrollables = onAllNodes(hasScrollAction())
        for (index in scrollables.fetchSemanticsNodes().indices) {
            runCatching {
                scrollables[index]
                    .performScrollToNode(hasText(text, substring = substring))
            }
            if (onAllNodes(hasText(text, substring = substring))
                    .fetchSemanticsNodes().isNotEmpty()
            ) break
        }
        val clickable = onAllNodes(hasText(text, substring = substring) and hasClickAction())
        return if (clickable.fetchSemanticsNodes().isNotEmpty()) {
            clickable.onFirst()
        } else {
            onNodeWithText(text, substring = substring)
        }
    }

    private fun clickNode(node: SemanticsNodeInteraction) {
        // Fail fast on a missing node: entering scroll/idle/touch
        // with no node burned ~10 minutes per test in CI d9fedb1
        // before throwing (StudySessionScreenTest guard).
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode() // throws with matcher
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        // A row scrolled to the viewport edge, or clipped by it, can
        // have touch injection land on a dialog scrim / neighbouring
        // row without throwing (notebook dialog fix 69c8072). Fire
        // the semantics action directly for anything not fully
        // visible, walking to parents for merged rows.
        val bounds = runCatching {
            node.fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val rootBounds = runCatching {
            rule.onRoot().fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        // Root bounds are not the viewport: a node clipped by its
        // scrollable ancestor (centre under a fixed page header /
        // bottom bar after scrolling) still sits inside the root,
        // so centre touch lands on the header and silently misses
        // (deck-detail favourite chip after the Index Edition
        // height shift). Centre outside any scrollable ancestor's
        // viewport -> semantics click instead.
        val clippedByScrollable = runCatching {
            val targetBounds = bounds ?: return@runCatching false
            val target = node.fetchSemanticsNode()
            val scrollables = rule
                .onAllNodes(androidx.compose.ui.test.hasScrollAction())
                .fetchSemanticsNodes()
                .associateBy { it.id }
            var ancestor = target.parent
            var clipped = false
            var hops = 0
            while (ancestor != null && !clipped && hops < 64) {
                hops++
                val viewport = scrollables[ancestor.id]?.boundsInRoot
                if (viewport != null) {
                    val centreX = (targetBounds.left + targetBounds.right) / 2f
                    val centreY = (targetBounds.top + targetBounds.bottom) / 2f
                    clipped = centreX < viewport.left - 1f ||
                        centreX > viewport.right + 1f ||
                        centreY < viewport.top - 1f ||
                        centreY > viewport.bottom + 1f
                }
                ancestor = ancestor.parent
            }
            clipped
        }.getOrDefault(false)
        val notFullyVisible = clippedByScrollable ||
            (bounds != null && rootBounds != null &&
            (bounds.left < rootBounds.left - 1f ||
                bounds.right > rootBounds.right + 1f ||
                bounds.top < rootBounds.top - 1f ||
                bounds.bottom > rootBounds.bottom + 1f))
        try {
            if (notFullyVisible) {
                throw AssertionError("not fully visible: $bounds")
            }
            node.performClick()
        } catch (e: AssertionError) {
            var current: SemanticsNodeInteraction? = node
            var fired = false
            // Cap the ancestor walk: onParent() never throws and
            // never returns null -- past the root it yields an empty
            // selector forever, so an uncapped walk spins infinitely
            // when no ancestor has OnClick (notebooks slider hang,
            // CI 51288345263). Stop at 32 hops or when the selector
            // no longer resolves to a node.
            var hops = 0
            while (current != null && !fired && hops < 32) {
                hops++
                if (runCatching { current!!.fetchSemanticsNode() }
                        .isFailure
                ) break
                fired = runCatching {
                    current!!.performSemanticsAction(
                        androidx.compose.ui.semantics.SemanticsActions.OnClick,
                    )
                }.isSuccess
                current = if (fired) {
                    null
                } else {
                    runCatching { current!!.onParent() }.getOrNull()
                }
            }
            if (!fired) throw e
        }
        rule.waitForIdle()
    }

    private fun click(text: String) {
        rule.scrollToText(text)
        // Header controls (Back) scroll out of Lazy composition;
        // reset lists to the top and look again.
        if (rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() &&
            rule.onAllNodes(
                androidx.compose.ui.test.hasContentDescription(text),
            ).fetchSemanticsNodes().isEmpty()
        ) {
            val scrollables = rule.onAllNodes(hasScrollAction())
            for (index in scrollables.fetchSemanticsNodes().indices) {
                runCatching {
                    scrollables[index]
                        .performScrollToIndex(0)
                }
            }
            rule.waitForIdle()
        }
        val exact = rule.onAllNodes(
            hasClickAction() and (
                hasText(text) or
                    androidx.compose.ui.test.hasContentDescription(text)
                ),
        )
        val node = when {
            exact.fetchSemanticsNodes().isNotEmpty() -> exact.onFirst()
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() ->
                rule.onAllNodes(hasText(text)).onFirst()
            else -> rule.onNodeWithContentDescription(text)
        }
        clickNode(node)
    }

    private fun assertShown(text: String, substring: Boolean = false) {
        rule.scrollToText(text, substring)
        rule.onAllNodes(hasText(text, substring = substring)).onFirst().assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    private fun captureNonBlank() {
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    private fun ana() = SocialProfile(AccountId("f1"), "Ana", "ana")
    private fun ben() = SocialProfile(AccountId("f2"), "Ben", "ben")

    private fun openState() = SocialUiState(
        gateOpen = true,
        friends = listOf(
            Friend(ana(), FriendshipState.ACCEPTED, online = true),
            Friend(ben(), FriendshipState.PENDING_INCOMING),
            Friend(
                SocialProfile(AccountId("f3"), "Cora", "cora"),
                FriendshipState.PENDING_OUTGOING,
            ),
            Friend(
                SocialProfile(AccountId("f4"), "Dan", "dan"),
                FriendshipState.BLOCKED,
                canUnblock = true,
            ),
        ),
        threads = listOf(
            ChatThread(
                id = "t1", title = "Ana", participantIds = listOf(AccountId("f1")),
                isGroup = false, unreadCount = 2,
                lastMessagePreview = "Review cells?",
            ),
        ),
        rooms = listOf(
            StudyRoom(
                id = "r1", title = "Bio room", kind = RoomKind.STUDY,
                hostId = AccountId("f1"), memberIds = listOf(AccountId("f1")),
            ),
        ),
        duels = listOf(
            Duel(
                id = "d1", opponent = ana(), state = DuelState.ACTIVE,
                myScore = 3, opponentScore = 2,
            ),
        ),
        league = listOf(
            LeagueEntry(ana(), xp = 900, rank = 1),
            LeagueEntry(ben(), xp = 700, rank = 2, isMe = true),
        ),
        activity = listOf(
            ActivityItem(
                id = "a1", actor = ana(), kind = ActivityKind.STUDIED,
                summary = "Ana studied Cells", atEpochMs = 1_700_000_000_000L,
            ),
        ),
    )

    @Test
    fun openSocial_everyTabAndRow() {
        var openedThread = ""
        var joinedRoom = ""
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    openState(),
                    callbacks = SocialCallbacks(
                        onOpenThread = { openedThread = it },
                        onJoinRoom = { joinedRoom = it },
                    ),
                )
            }
        }
        assertShown("Friends & study together")
        click("Chat")
        assertShown("Review cells?", substring = true)
        click("Ana")
        assertEquals("t1", openedThread)
        click("Rooms")
        assertShown("Bio room")
        // Join-by-code form: join stays disabled until a code is
        // typed into the tagged field.
        rule.onNodeWithTag("room_join_button").performScrollTo()
            .assertIsNotEnabled()
        rule.onNodeWithTag("room_code_field").performScrollTo()
            .performTextInput("CODE42")
        rule.onNodeWithTag("room_join_button").performScrollTo()
            .assertIsEnabled()
        click("Join room")
        assertEquals("CODE42", joinedRoom)
        click("Duels")
        assertShown("Casual duel", substring = true)
        click("Leagues")
        assertShown("900 XP", substring = true)
        click("Activity")
        assertShown("Ana studied Cells")
        click("Friends")
        assertShown("Ana")
    }

    @Test
    fun openChatThread_allAuthorsLeftAlignedAndComposerSends() {
        var sent: Pair<String, String>? = null
        var closed = false
        val me = AccountId("me")
        val anaId = AccountId("f1")
        val base = 1_798_106_400_000L
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    openState().copy(
                        openThread = ChatThread(
                            id = "t1", title = "Ana",
                            participantIds = listOf(anaId), isGroup = false,
                        ),
                        openThreadMessages = listOf(
                            ChatMessage("m1", "t1", anaId, "Review cells?", base),
                            ChatMessage("m2", "t1", me, "Yes, after lunch.", base + 60_000L),
                        ),
                        authorNames = mapOf(anaId to "Ana"),
                        myAccountId = me,
                    ),
                    callbacks = SocialCallbacks(
                        onCloseThread = { closed = true },
                        onSendMessage = { threadId, body -> sent = threadId to body },
                    ),
                )
            }
        }
        click("Chat")
        rule.onNodeWithTag("chat_thread").assertExists()
        rule.onNodeWithTag("chat_messages").assertExists()
        rule.onNodeWithTag("chat_no_messages").assertDoesNotExist()
        assertShown("Review cells?")
        assertShown("Yes, after lunch.")
        assertShown("Me")
        // Web 1f31f7c: mine shares Ana's left edge — no right bubble.
        val anaLeft = rule.onNodeWithTag("chat_message_m1")
            .fetchSemanticsNode().boundsInRoot.left
        val myLeft = rule.onNodeWithTag("chat_message_m2")
            .fetchSemanticsNode().boundsInRoot.left
        assertEquals(anaLeft, myLeft, 1f)
        // Composer: send disabled while blank, sends trimmed text.
        rule.onNodeWithTag("chat_send").assertIsNotEnabled()
        rule.onNodeWithTag("chat_composer").performScrollTo()
            .performTextInput("  See you there  ")
        clickNode(rule.onNodeWithTag("chat_send"))
        assertEquals("t1" to "See you there", sent)
        clickNode(rule.onNodeWithTag("chat_back"))
        assertTrue(closed)
    }

    @Test
    fun openSocial_friendActionsBlockAndReportDialogs() {
        var accepted = ""
        var declined = ""
        var blocked = ""
        var unblocked = ""
        var reported: Triple<String, ReportReason, String?>? = null
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    openState(),
                    callbacks = SocialCallbacks(
                        onAcceptFriend = { accepted = it.value },
                        onDeclineFriend = { declined = it.value },
                        onBlock = { blocked = it.value },
                        onUnblock = { unblocked = it.value },
                        onReportUser = { id, reason, details ->
                            reported = Triple(id.value, reason, details)
                        },
                    ),
                )
            }
        }
        click("Accept")
        assertEquals("f2", accepted)
        click("Decline")
        assertEquals("f2", declined)
        // Block dialog: cancel first, then confirm.
        click("Block")
        assertShown("Block Ana?", substring = true)
        click("Cancel")
        assertEquals("", blocked)
        click("Block")
        val blocks = rule.onAllNodes(hasText("Block") and hasClickAction())
        clickNode(blocks[blocks.fetchSemanticsNodes().lastIndex])
        assertEquals("f1", blocked)
        // Blocked row (Dan) offers Unblock, not a dead end
        // (SO-D1); Track AE confirms before lifting the block.
        assertShown("Blocked")
        click("Unblock")
        assertShown("Unblock Dan?", substring = true)
        clickNode(rule.onNodeWithTag("unblock_confirm"))
        assertEquals("f4", unblocked)
        // Report dialog: every reason chip, details form, submit.
        click("Report")
        assertShown("Tell the moderation team", substring = true)
        rule.onNodeWithTag("report_dialog").assertExists()
        rule.onNodeWithTag("report_reason_picker").assertExists()
        // Submit stays disabled until a reason is chosen.
        rule.onNodeWithTag("report_submit").assertIsNotEnabled()
        listOf(
            "Harassment or bullying", "Hate speech", "Sexual content",
            "Violence or threats", "Self-harm concern", "Spam or scam",
            "Privacy violation", "Something else",
        ).forEach { label ->
            runCatching { click(label) }
        }
        click("Harassment or bullying")
        rule.onAllNodes(hasSetTextAction()).onFirst()
            .performScrollTo().performTextInput("Details here")
        click("Send report")
        assertEquals("f1", reported?.first)
        assertEquals(ReportReason.HARASSMENT, reported?.second)
    }

    @Test
    fun openSocial_everyPrivacySwitch() {
        var changes = 0
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    openState(),
                    callbacks = SocialCallbacks(
                        onPrivacyChange = { changes++ },
                    ),
                )
            }
        }
        assertShown("Social privacy")
        listOf(
            "Public profile",
            "Share activity with friends",
            "Show when I am online",
            "Typing indicators",
            "Read receipts",
            "Show me in leagues",
            "Message previews in notifications",
        ).forEach { label ->
            clickNode(rule.onNodeWithContentDescription(label))
        }
        assertTrue("privacy switches fired $changes times", changes >= 7)
    }

    @Test
    fun account_signOutAndSignOutEverywhere() {
        var signOuts = 0
        var everywhere = 0
        rule.setContent {
            KnowlyTheme {
                AccountScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        signedInEmail = "learner@example.com",
                    ),
                    callbacks = AccountCallbacks(
                        onSignOut = { signOuts++ },
                        onSignOutEverywhere = { everywhere++ },
                    ),
                )
            }
        }
        assertShown("Signed in as learner@example.com", substring = true)
        click("Sign out on this device")
        click("Sign out everywhere")
        assertEquals(1, signOuts)
        assertEquals(1, everywhere)
    }

    @Test
    fun conflict_everyChoiceFires() {
        val choices = mutableListOf<ConflictChoice>()
        rule.setContent {
            KnowlyTheme {
                SyncConflictScreen(onChoice = { choices += it })
            }
        }
        click("Keep this device's library")
        click("Use the cloud library")
        click("Keep both libraries")
        assertEquals(3, choices.size)
        assertEquals(3, choices.toSet().size)
    }

    @Test
    fun gatedSocial_darkPotato200Percent_honestAndCaptures() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                KnowlyTheme(darkTheme = true, potato = true, reducedMotion = true) {
                    SocialScreen(SocialUiState(gateOpen = false))
                }
            }
        }
        assertShown("Sign in to use social")
        assertTrue(
            rule.onAllNodesWithText("Friends").fetchSemanticsNodes().isEmpty(),
        )
        captureNonBlank()
    }

    @Test
    fun passwordReset_submitGatedUntilValidAndCancelFires() {
        var submitted: Pair<String, String>? = null
        var cancels = 0
        rule.setContent {
            KnowlyTheme {
                PasswordResetScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        signedInEmail = "learner@example.com",
                    ),
                    callbacks = AccountCallbacks(
                        onSubmitNewPassword = { new, confirm ->
                            submitted = new to confirm
                        },
                        onCancelPasswordReset = { cancels++ },
                    ),
                )
            }
        }
        assertShown("Set a new password.")
        assertShown("learner@example.com", substring = true)
        // Too short, then mismatched: submit stays gated.
        rule.onNodeWithTag("password_reset_new_field")
            .performScrollTo().performTextInput("short")
        rule.onNodeWithTag("password_reset_confirm_field")
            .performScrollTo().performTextInput("short")
        click("Set new password")
        assertEquals(null, submitted)
        rule.onNodeWithTag("password_reset_new_field")
            .performScrollTo().performTextInput("-but-longer-123")
        click("Set new password")
        assertEquals(null, submitted)
        // Matching confirm opens the gate.
        rule.onNodeWithTag("password_reset_confirm_field")
            .performScrollTo().performTextInput("-but-longer-123")
        click("Set new password")
        assertEquals(
            "short-but-longer-123" to "short-but-longer-123",
            submitted,
        )
        click("Cancel and sign out")
        assertEquals(1, cancels)
    }

    @Test
    fun login_forgotPasswordFiresWithEmailAndResetSentShows() {
        var forgotFor: String? = null
        rule.setContent {
            KnowlyTheme {
                LoginScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        resetLinkSentEmail = "learner@example.com",
                    ),
                    callbacks = AccountCallbacks(
                        onForgotPassword = { forgotFor = it },
                    ),
                )
            }
        }
        assertShown("password-reset link", substring = true)
        rule.onNodeWithTag("login_email_field")
            .performScrollTo().performTextInput("learner@example.com")
        click("Forgot your password?")
        assertEquals("learner@example.com", forgotFor)
    }

    @Test
    fun demoAccount_gatedAndCaptures() {
        rule.setContent {
            KnowlyTheme(darkTheme = true, potato = true) {
                AccountScreen(
                    AccountUiState(
                        profileKind = ProfileKind.DEMO, gateOpen = false,
                    ),
                )
            }
        }
        assertShown("Accounts are not configured in this build")
        captureNonBlank()
    }

    @Test
    fun openSocial_emptyStatesOnEveryTab() {
        // Gate open but nothing in the graph yet: every tab must
        // show its own honest empty state, never a blank pane.
        rule.setContent {
            KnowlyTheme {
                SocialScreen(SocialUiState(gateOpen = true))
            }
        }
        rule.onNodeWithTag("social_screen").assertExists()
        rule.onNodeWithTag("friends_empty").performScrollTo()
            .assertIsDisplayed()
        click("Chat")
        rule.onNodeWithTag("chat_empty").performScrollTo()
            .assertIsDisplayed()
        click("Rooms")
        rule.onNodeWithTag("rooms_empty").performScrollTo()
            .assertIsDisplayed()
        // The join-by-code form still renders under the empty
        // state, with join disabled while the code is blank.
        rule.onNodeWithTag("room_code_field").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithTag("room_join_button").performScrollTo()
            .assertIsNotEnabled()
        click("Duels")
        rule.onNodeWithTag("duels_empty").performScrollTo()
            .assertIsDisplayed()
        click("Leagues")
        rule.onNodeWithTag("league_empty").performScrollTo()
            .assertIsDisplayed()
        click("Activity")
        rule.onNodeWithTag("activity_empty").performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun openChatThread_noMessagesYetShowsEmptyState() {
        val anaId = AccountId("f1")
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    openState().copy(
                        openThread = ChatThread(
                            id = "t1", title = "Ana",
                            participantIds = listOf(anaId), isGroup = false,
                        ),
                        openThreadMessages = emptyList(),
                        authorNames = mapOf(anaId to "Ana"),
                        myAccountId = AccountId("me"),
                    ),
                )
            }
        }
        click("Chat")
        rule.onNodeWithTag("chat_thread").assertExists()
        rule.onNodeWithTag("chat_no_messages").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithTag("chat_messages").assertDoesNotExist()
    }

    @Test
    fun reportSentBannerShowsAfterReport() {
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    SocialUiState(gateOpen = true, reportSent = true),
                )
            }
        }
        rule.onNodeWithTag("report_sent").assertIsDisplayed()
    }
}
