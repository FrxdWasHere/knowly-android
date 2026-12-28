package io.github.frxdwashere.knowly.feature.social

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsToggleable
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Compose coverage for the gated social/account surfaces: the default
 * (gate closed) and demo states must render honestly with no fake
 * graph, and the deletion flow must stay disabled until export
 * reminder + password + typed DELETE are all satisfied.
 */
class SocialScreensTest {

    @get:Rule
    val rule = createComposeRule()

    /**
     * Guarded click: fail fast (5s) on a missing node instead of
     * burning minutes in scroll/touch, and fire the semantics
     * OnClick action (walking to parents for merged rows) when the
     * node is not fully visible, where touch injection can land on
     * a dialog scrim / neighbouring row without throwing (notebook
     * dialog fix 69c8072). Raw performClick outside this helper is
     * not used in androidTest.
     */
    private fun clickNode(node: SemanticsNodeInteraction) {
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode() // throws with matcher
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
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

    @Test
    fun gatedSocialShowsHonestBannerAndNoTabs() {
        rule.setContent {
            KnowlyTheme {
                SocialScreen(SocialUiState(gateOpen = false))
            }
        }
        rule.onNodeWithTag("social_gated_banner").assertIsDisplayed()
        rule.onNodeWithTag("social_tabs").assertDoesNotExist()
    }

    @Test
    fun chatPresenceAndTypingRenderWhenRealtimePopulatesThem() {
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    state = SocialUiState(
                        gateOpen = true,
                        openThread = ChatThread(
                            id = "t1",
                            title = "Ana",
                            participantIds = listOf(AccountId("f1")),
                            isGroup = false,
                        ),
                        presentNames = listOf("Ana"),
                        typingNames = listOf("Ana"),
                    ),
                )
            }
        }
        clickNode(rule.onNodeWithText("Chat"))
        rule.onNodeWithTag("chat_present")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("chat_typing")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun notificationsCardShowsUnreadAndRequests() {
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    SocialUiState(
                        gateOpen = true,
                        notifications = SocialNotificationCounts(
                            unreadMessages = 3,
                            incomingFriendRequests = 2,
                            unreadByThread = mapOf("t1" to 3),
                        ),
                    ),
                )
            }
        }
        rule.onNodeWithTag("social_notifications")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("social_notifications_unread")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("social_notifications_requests")
            .performScrollTo().assertIsDisplayed()
        // Tab suffixes carry the same counts.
        rule.onNodeWithText("Chat (3)").assertIsDisplayed()
        rule.onNodeWithText("Friends (2)").assertIsDisplayed()
    }

    @Test
    fun demoSocialShowsDemoBanner() {
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    SocialUiState(profileKind = ProfileKind.DEMO, gateOpen = false),
                )
            }
        }
        rule.onNodeWithTag("social_demo_banner").assertIsDisplayed()
    }

    @Test
    fun openSocialShowsFriendsAndPrivacy() {
        val friend = Friend(
            profile = SocialProfile(AccountId("f1"), "Ana", "ana"),
            state = FriendshipState.ACCEPTED,
        )
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    SocialUiState(gateOpen = true, friends = listOf(friend)),
                )
            }
        }
        rule.onNodeWithTag("social_tabs").assertIsDisplayed()
        rule.onNodeWithTag("friend_f1").assertIsDisplayed()
        rule.onNodeWithTag("privacy_section").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun liveSocialShowsProfileLoadingErrorsAndRetryFires() {
        var retries = 0
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    state = SocialUiState(
                        gateOpen = true,
                        loading = true,
                        loadError = true,
                        actionError = true,
                        myProfile = SocialProfile(
                            AccountId("me1"),
                            "Fred",
                            "fred",
                        ),
                    ),
                    callbacks = SocialCallbacks(onRetry = { retries++ }),
                )
            }
        }
        rule.onNodeWithTag("social_action_error_banner")
            .assertIsDisplayed()
        rule.onNodeWithTag("social_loading").assertIsDisplayed()
        rule.onNodeWithTag("social_error_banner").assertIsDisplayed()
        rule.onNodeWithTag("social_my_profile")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("social_retry_button"))
        assertEquals(1, retries)
    }

    @Test
    fun syncNowFiresAndStatusMessageShows() {
        var syncs = 0
        rule.setContent {
            KnowlyTheme {
                AccountScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        signedInEmail = "learner@example.com",
                        syncGateOpen = true,
                        syncStatusMessage = "Cloud state checked.",
                    ),
                    callbacks = AccountCallbacks(
                        onSyncNow = { syncs++ },
                    ),
                )
            }
        }
        rule.onNodeWithTag("sync_status_message")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("sync_now_button")
            .performScrollTo().assertIsEnabled()
        clickNode(rule.onNodeWithTag("sync_now_button"))
        assertEquals(1, syncs)
    }

    @Test
    fun gatedAccountShowsBannerAndNoDeletion() {
        rule.setContent {
            KnowlyTheme {
                AccountScreen(AccountUiState(gateOpen = false))
            }
        }
        rule.onNodeWithTag("account_gated_banner").assertExists()
        rule.onNodeWithTag("delete_entry_button").assertDoesNotExist()
    }

    @Test
    fun deletionStaysDisabledUntilAllStepsDone() {
        var deletedWith: Pair<String, String>? = null
        rule.setContent {
            KnowlyTheme {
                AccountScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        signedInEmail = "learner@example.com",
                    ),
                    callbacks = AccountCallbacks(
                        onDeleteAccount = { password, phrase ->
                            deletedWith = password to phrase
                        },
                    ),
                )
            }
        }
        clickNode(rule.onNodeWithTag("delete_entry_button"))
        rule.onNodeWithTag("account_deletion_section")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("deletion_confirm_button").performScrollTo()
        // The tag node itself is the button: KnowlyButton's wrapper
        // carries role + label + OnClick + disabled, and the inner
        // clickable's semantics are cleared, so there is no
        // descendant OnClick node to find (CI 51400386350 social).
        rule.onNodeWithTag("deletion_confirm_button")
            .assertIsNotEnabled()
        clickNode(rule.onNodeWithTag("deletion_export_switch"))
        // fieldTestTag puts the tag on the editable node itself, so
        // text input targets it directly (no ancestor search).
        rule.onNodeWithTag("deletion_password_field").performScrollTo()
            .performTextInput("password-123")
        rule.onNodeWithTag("deletion_phrase_field").performScrollTo()
            .performTextInput("DELETE")
        rule.onNodeWithTag("deletion_confirm_button")
            .performScrollTo().assertIsEnabled()
        clickNode(rule.onNodeWithTag("deletion_confirm_button"))
        assertEquals("password-123" to "DELETE", deletedWith)
    }

    @Test
    fun syncGateClosedShowsOffCopyAndNoChoices() {
        rule.setContent {
            KnowlyTheme {
                AccountScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        signedInEmail = "learner@example.com",
                        syncGateOpen = false,
                        syncConflictPending = true,
                    ),
                )
            }
        }
        rule.onNodeWithTag("sync_gated_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("conflict_keep_both").assertDoesNotExist()
        rule.onNodeWithTag("conflict_take_cloud").assertDoesNotExist()
        rule.onNodeWithTag("conflict_keep_mine").assertDoesNotExist()
    }

    @Test
    fun syncGateOpenConflictOffersKeepBoth() {
        val choices =
            mutableListOf<io.github.frxdwashere.knowly.core.sync.ConflictChoice>()
        rule.setContent {
            KnowlyTheme {
                AccountScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        signedInEmail = "learner@example.com",
                        syncGateOpen = true,
                        syncConflictPending = true,
                    ),
                    callbacks = AccountCallbacks(
                        onSyncChoice = { choices += it },
                    ),
                )
            }
        }
        clickNode(rule.onNodeWithTag("conflict_keep_both"))
        assertEquals(
            listOf(
                io.github.frxdwashere.knowly.core.sync
                    .ConflictChoice.KEEP_BOTH,
            ),
            choices,
        )
    }

    @Test
    fun syncConflictRendersPerSideCounts() {
        fun counts(decks: Int) =
            io.github.frxdwashere.knowly.core.sync
                .CloudSnapshotCodec.SnapshotCounts(
                    decks = decks, cards = decks * 10, courses = 1,
                    modules = 2, exams = 3, sessions = 4,
                    notebooks = 5, notebookPages = 6,
                    items = decks, questions = decks * 10,
                )
        rule.setContent {
            KnowlyTheme {
                AccountScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        signedInEmail = "learner@example.com",
                        syncGateOpen = true,
                        syncConflictPending = true,
                        syncConflictMine = counts(7),
                        syncConflictTheirs = counts(9),
                    ),
                )
            }
        }
        rule.onNodeWithTag("sync_conflict_counts_mine")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("sync_conflict_counts_theirs")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun conflictScreenOffersAllThreeChoices() {
        val choices = mutableListOf<io.github.frxdwashere.knowly.core.sync.ConflictChoice>()
        rule.setContent {
            KnowlyTheme {
                SyncConflictScreen(onChoice = { choices += it })
            }
        }
        rule.onNodeWithTag("conflict_keep_both").assertIsDisplayed()
        rule.onNodeWithTag("conflict_take_cloud").assertIsDisplayed()
        clickNode(rule.onNodeWithTag("conflict_keep_mine"))
        assertEquals(
            listOf(io.github.frxdwashere.knowly.core.sync.ConflictChoice.KEEP_LOCAL_FORCE),
            choices,
        )
    }

    // -- Track Q: social semantics audit + Filipino/200% smoke -----
    // Tabs, friend rows and privacy switches must carry spoken
    // labels and 48dp targets on the merged tree TalkBack reads,
    // in English and Filipino at 200% text. Physical TalkBack
    // traversal stays Fred/device proof. (UI semantics only; no
    // social transport is touched.)

    private fun auditClickableSemantics(surface: String, density: Float) {
        val nodes = rule.onAllNodes(hasClickAction())
            .fetchSemanticsNodes()
        assertTrue("$surface: no clickable nodes composed", nodes.isNotEmpty())
        // Only fully-visible nodes carry true target bounds:
        // off-screen scroll children report 0dp and fold-clipped
        // rows report their clipped height, neither is the real
        // touch target. Callers scroll + re-audit to cover the rest.
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val visible = nodes.filter { node ->
            val b = node.boundsInRoot
            b.width > 0f && b.height > 0f &&
                b.left >= root.left - 1f && b.top >= root.top - 1f &&
                b.right <= root.right + 1f &&
                b.bottom <= root.bottom + 1f
        }
        assertTrue("$surface: no visible clickable nodes", visible.isNotEmpty())
        val failures = visible.mapNotNull { node ->
            val label = listOfNotNull(
                node.config.getOrNull(SemanticsProperties.Text)
                    ?.joinToString(" ") { it.text },
                node.config
                    .getOrNull(SemanticsProperties.ContentDescription)
                    ?.joinToString(" "),
            ).joinToString(" ").trim()
            val widthDp = node.boundsInRoot.width / density
            val heightDp = node.boundsInRoot.height / density
            // A node touching the root's top or bottom edge may
            // be fold-clipped by its scroll viewport (reported
            // height < real target; the friend row clipped at
            // the top after scrolling to privacy measured
            // 29.7dp of a 52dp button); label still audited,
            // size audited when fully in view (first audit).
            val foldClipped =
                node.boundsInRoot.bottom >= root.bottom - 2f ||
                    node.boundsInRoot.top <= root.top + 2f
            when {
                label.isBlank() ->
                    "unlabelled clickable at ${node.boundsInRoot}"
                !foldClipped &&
                    (widthDp < 47.5f || heightDp < 47.5f) ->
                    "'$label' target ${widthDp}x${heightDp}dp < 48dp"
                else -> null
            }
        }
        assertTrue(
            "$surface semantics audit:\n" + failures.joinToString("\n"),
            failures.isEmpty(),
        )
    }

    private fun openSocialState() = SocialUiState(
        gateOpen = true,
        friends = listOf(
            Friend(
                profile = SocialProfile(AccountId("f1"), "Ana", "ana"),
                state = FriendshipState.ACCEPTED,
            ),
        ),
    )

    @Test
    fun socialOpen_semanticsAudit_tabsAndPrivacySwitchesLabelled48dp() {
        var density = 1f
        var privacyChanges = 0
        rule.setContent {
            density = LocalDensity.current.density
            KnowlyTheme {
                SocialScreen(
                    state = openSocialState(),
                    callbacks = SocialCallbacks(
                        onPrivacyChange = { privacyChanges++ },
                    ),
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Friends").assertIsSelected()
        auditClickableSemantics("Social EN", density)
        // Privacy switches announce label + off state (private by
        // default) and flip through merged semantics.
        rule.onNodeWithTag("privacy_section")
            .performScrollTo().assertIsDisplayed()
        val profileSwitch =
            rule.onNodeWithContentDescription("Public profile")
        profileSwitch.assertIsToggleable()
        profileSwitch.assertIsOff()
        profileSwitch.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(1, privacyChanges)
        auditClickableSemantics("Social EN privacy", density)
    }

    @Test
    fun socialOpen_filipinoAt200Percent_tabsUnclipped_switchFires() {
        var density = 1f
        var privacyChanges = 0
        rule.setContent {
            val context = LocalContext.current
            val baseConfiguration = LocalConfiguration.current
            val current = LocalDensity.current
            density = current.density
            // Shell locale seam (MainActivity): fil configuration
            // context so stringResource reads values-fil.
            val filConfiguration = Configuration(baseConfiguration).apply {
                setLocale(Locale.forLanguageTag("fil"))
            }
            CompositionLocalProvider(
                LocalContext provides
                    context.createConfigurationContext(filConfiguration),
                LocalConfiguration provides filConfiguration,
                LocalDensity provides Density(
                    density = current.density,
                    fontScale = 2f,
                ),
            ) {
                KnowlyTheme {
                    SocialScreen(
                        state = openSocialState(),
                        callbacks = SocialCallbacks(
                            onPrivacyChange = { privacyChanges++ },
                        ),
                    )
                }
            }
        }
        rule.waitForIdle()
        // Filipino tabs, no English fallback; selected tab inside
        // the window at 200% (labels ellipsize, targets do not
        // clip off-screen).
        rule.onNodeWithText("Mga kaibigan").assertIsSelected()
        rule.onNodeWithText("Friends").assertDoesNotExist()
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val tabBounds = rule.onNodeWithText("Mga kaibigan")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Filipino tab clipped: $tabBounds vs root $root",
            tabBounds.left >= root.left - 1f &&
                tabBounds.right <= root.right + 1f,
        )
        assertTrue(
            "tab height ${tabBounds.height / density}dp < 48dp",
            tabBounds.height / density >= 47.5f,
        )
        auditClickableSemantics("Social FIL 200%", density)
        // Switch tabs through merged semantics at 200%.
        rule.onNodeWithText("Chat")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("Chat").assertIsSelected()
        // Privacy switch in Filipino: labelled, off, fires.
        rule.onNodeWithTag("privacy_section")
            .performScrollTo().assertIsDisplayed()
        val profileSwitch =
            rule.onNodeWithContentDescription("Public na profile")
        profileSwitch.assertIsToggleable()
        profileSwitch.assertIsOff()
        profileSwitch.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(1, privacyChanges)
        auditClickableSemantics("Social FIL 200% privacy", density)
    }

    @Test
    fun shareOpenCardPreviewsImportsAndErrorsHonestly() {
        var opened: String? = null
        var imported: SharedResource? = null
        val resource = SharedResource(
            identifier = "bio-review-10",
            title = "Biology 10",
            resourceType = "deck",
            payloadJson = "{}",
            subject = "Biology",
            questionCount = 3,
        )
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    state = SocialUiState(
                        gateOpen = true,
                        sharedResource = resource,
                        shareOpenError = ShareOpenError.NOT_FOUND,
                        shareImported = true,
                        shareImportError = true,
                    ),
                    callbacks = SocialCallbacks(
                        onOpenSharedLink = { opened = it },
                        onImportSharedResource = { imported = it },
                    ),
                )
            }
        }
        rule.onNodeWithTag("share_open_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("share_link_field")
            .performScrollTo().performTextInput("bio-review-10")
        clickNode(rule.onNodeWithTag("share_open_button"))
        assertEquals("bio-review-10", opened)
        rule.onNodeWithTag("share_open_error")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("share_preview")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Biology 10").assertIsDisplayed()
        // Imported state disables re-import; both outcome lines show.
        rule.onNodeWithTag("share_import_button")
            .performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("share_imported")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("share_import_error")
            .performScrollTo().assertIsDisplayed()
        assertEquals(null, imported)
    }

    @Test
    fun shareCardHiddenWithoutWiring() {
        rule.setContent {
            KnowlyTheme {
                SocialScreen(SocialUiState(gateOpen = true))
            }
        }
        rule.onNodeWithTag("share_open_card").assertDoesNotExist()
    }

    @Test
    fun chatSearchAndGroupCreateFireWhenWired() {
        var searched: String? = null
        var created: Pair<String, List<AccountId>>? = null
        val ana = Friend(
            profile = SocialProfile(AccountId("f1"), "Ana", "ana"),
            state = FriendshipState.ACCEPTED,
        )
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    state = SocialUiState(
                        gateOpen = true,
                        friends = listOf(ana),
                        chatSearchResults = emptyList(),
                    ),
                    callbacks = SocialCallbacks(
                        onSearchChat = { searched = it },
                        onCreateGroup = { title, members ->
                            created = title to members
                        },
                    ),
                )
            }
        }
        clickNode(rule.onNodeWithText("Chat"))
        rule.onNodeWithTag("chat_search")
            .performScrollTo().performTextInput("bio")
        clickNode(rule.onNodeWithTag("chat_search_button"))
        assertEquals("bio", searched)
        rule.onNodeWithTag("chat_search_empty")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("chat_group_title")
            .performScrollTo().performTextInput("Bio crew")
        clickNode(rule.onNodeWithTag("chat_group_pick_f1"))
        clickNode(rule.onNodeWithTag("chat_create_group"))
        assertEquals(
            "Bio crew" to listOf(AccountId("f1")),
            created,
        )
    }

    @Test
    fun chatReplyBannerAndCancelFireWhenWired() {
        val message = ChatMessage(
            id = "m1",
            threadId = "t1",
            authorId = AccountId("f1"),
            body = "review ch 7?",
            sentAtEpochMs = 1_700_000_000_000L,
        )
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    state = SocialUiState(
                        gateOpen = true,
                        myAccountId = AccountId("me"),
                        openThread = ChatThread(
                            id = "t1",
                            title = "Ana",
                            participantIds = listOf(AccountId("f1")),
                            isGroup = false,
                        ),
                        openThreadMessages = listOf(message),
                        authorNames = mapOf(
                            AccountId("f1") to "Ana",
                        ),
                    ),
                    callbacks = SocialCallbacks(
                        onSendReply = { _, _, _ -> },
                    ),
                )
            }
        }
        clickNode(rule.onNodeWithText("Chat"))
        clickNode(rule.onNodeWithTag("chat_reply_m1"))
        rule.onNodeWithTag("chat_replying")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("chat_cancel_reply"))
        rule.onNodeWithTag("chat_replying").assertDoesNotExist()
    }

    @Test
    fun chatMediaControlsDraftStickerAttachForwardMentionFire() {
        var attached: Pair<String, String>? = null
        var sticker: Pair<String, String>? = null
        var forwarded: Pair<String, String>? = null
        var voiceThread: String? = null
        val drafts = mutableMapOf("t1" to "saved draft @an")
        val ana = Friend(
            profile = SocialProfile(AccountId("f1"), "Ana", "ana"),
            state = FriendshipState.ACCEPTED,
        )
        val image = ChatMessage(
            id = "m1", threadId = "t1", authorId = AccountId("f1"),
            body = "look", sentAtEpochMs = 1_700_000_000_000L,
            attachmentId = "chat-attachment://" +
                "123e4567-e89b-12d3-a456-426614174000/" +
                "123e4567-e89b-12d3-a456-426614174001/a.jpg",
            kind = "image",
            attachmentMeta = ChatAttachmentMeta(
                name = "a.jpg", sizeBytes = 3, mime = "image/jpeg",
            ),
        )
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    state = SocialUiState(
                        gateOpen = true,
                        myAccountId = AccountId("me"),
                        friends = listOf(ana),
                        threads = listOf(
                            ChatThread(
                                "t1", "Ana",
                                listOf(AccountId("me"), AccountId("f1")),
                                isGroup = false,
                            ),
                            ChatThread(
                                "t2", "Bio crew",
                                listOf(AccountId("me"), AccountId("f1")),
                                isGroup = true,
                            ),
                        ),
                        openThread = ChatThread(
                            "t1", "Ana",
                            listOf(AccountId("me"), AccountId("f1")),
                            isGroup = false,
                        ),
                        openThreadMessages = listOf(image),
                        authorNames = mapOf(AccountId("f1") to "Ana"),
                        chatMediaError = ChatMediaError.TOO_LARGE,
                    ),
                    callbacks = SocialCallbacks(
                        onAttachFile = { t, caption ->
                            attached = t to caption
                        },
                        onSendSticker = { t, id -> sticker = t to id },
                        onToggleVoice = { voiceThread = it },
                        onForwardMessage = { message, dest ->
                            forwarded = message.id to dest
                        },
                        onLoadDraft = { drafts[it] },
                        onDraftChange = { t, text ->
                            if (text.isBlank()) drafts.remove(t)
                            else drafts[t] = text
                        },
                        onLoadAttachmentThumbnail = { null },
                    ),
                )
            }
        }
        rule.onNodeWithTag("chat_media_error_banner")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithText("Chat"))
        // Thumbnail loader returned null: honest failure + retry.
        rule.onNodeWithTag("chat_media_failed_m1")
            .performScrollTo().assertIsDisplayed()
        // Draft restored; trailing @an offers the mention chip.
        rule.onNodeWithText("saved draft @an", substring = true)
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("chat_mentions").assertExists()
        clickNode(rule.onNodeWithTag("chat_mention_f1"))
        assertEquals("saved draft @ana ", drafts["t1"])
        // Attach carries the draft as caption and clears it.
        clickNode(rule.onNodeWithTag("chat_attach"))
        assertEquals("t1" to "saved draft @ana", attached)
        assertEquals(null, drafts["t1"])
        // Sticker grid fires the built-in pack id.
        clickNode(rule.onNodeWithTag("chat_stickers_toggle"))
        rule.onNodeWithTag("chat_stickers").assertExists()
        clickNode(rule.onNodeWithTag("chat_sticker_party"))
        assertEquals("t1" to "party", sticker)
        // Voice toggle fires for the open thread.
        clickNode(rule.onNodeWithTag("chat_voice"))
        assertEquals("t1", voiceThread)
        // Forward picker lists the other thread only.
        clickNode(rule.onNodeWithTag("chat_forward_m1"))
        rule.onNodeWithTag("chat_forwarding")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("chat_forward_to_t1").assertDoesNotExist()
        // Cancel closes the picker without forwarding.
        clickNode(rule.onNodeWithTag("chat_cancel_forward"))
        rule.onNodeWithTag("chat_forwarding").assertDoesNotExist()
        assertEquals(null, forwarded)
        clickNode(rule.onNodeWithTag("chat_forward_m1"))
        clickNode(rule.onNodeWithTag("chat_forward_to_t2"))
        assertEquals("m1" to "t2", forwarded)
    }

    @Test
    fun chatMediaLabelsFilipino() {
        rule.setContent {
            val context = LocalContext.current
            val baseConfiguration = LocalConfiguration.current
            val filConfiguration = Configuration(baseConfiguration).apply {
                setLocale(Locale.forLanguageTag("fil"))
            }
            CompositionLocalProvider(
                LocalContext provides
                    context.createConfigurationContext(filConfiguration),
                LocalConfiguration provides filConfiguration,
            ) {
                KnowlyTheme {
                    SocialScreen(
                        state = SocialUiState(
                            gateOpen = true,
                            myAccountId = AccountId("me"),
                            openThread = ChatThread(
                                "t1", "Ana",
                                listOf(AccountId("me"), AccountId("f1")),
                                isGroup = false,
                            ),
                            voiceRecording = true,
                        ),
                        callbacks = SocialCallbacks(
                            onAttachFile = { _, _ -> },
                            onSendSticker = { _, _ -> },
                            onToggleVoice = { },
                        ),
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Chat")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("Mag-attach ng file")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Mga sticker").assertIsDisplayed()
        rule.onNodeWithTag("chat_voice_recording")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Attach file").assertDoesNotExist()
    }
}
