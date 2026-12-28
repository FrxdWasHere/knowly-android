package io.github.frxdwashere.knowly.feature.social

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.identity.AccountId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Track Z: other-user profile card, decks, remix, privacy states. */
class PublicProfileScreensTest {

    @get:Rule
    val rule = createComposeRule()


    /** Guarded click (instrumentation-coverage gate): semantics
     * OnClick after scroll, never a raw touch that can miss. */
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

    private fun ana() = SocialProfile(
        accountId = AccountId("f1"),
        displayName = "Ana",
        username = "ana",
        bio = "Bio reviewer",
        isVerified = true,
        totalXp = 1234,
        currentStreak = 5,
        longestStreak = 21,
        memberSinceEpochMs = 1_700_000_000_000L,
    )

    private fun deck() = PublishedDeck(
        id = "pub-1",
        ownerId = AccountId("f1"),
        title = "Biology 10",
        subject = "Biology",
        description = "Cells and systems.",
        tags = listOf("bio"),
        questionCount = 20,
        remixCount = 3,
    )

    @Test
    fun profilePanelShowsShowcaseDecksAndRemix() {
        var remixed: PublishedDeck? = null
        rule.setContent {
            KnowlyTheme {
                PublicProfilePanel(
                    state = PublicProfileUiState(
                        profile = ana(),
                        decks = listOf(deck()),
                        recentActivity = ActivityItem(
                            "act-1", ana(), ActivityKind.STUDIED,
                            "studied · Biology 10 · +20 XP", 2000L,
                        ),
                    ),
                    onClose = {},
                    onRemixDeck = { remixed = it },
                )
            }
        }
        rule.onNodeWithText("Ana").assertIsDisplayed()
        rule.onNodeWithText("@ana").assertIsDisplayed()
        rule.onNodeWithTag("profile_total_xp").assertIsDisplayed()
        rule.onNodeWithText("1234").assertIsDisplayed()
        rule.onNodeWithTag("profile_current_streak")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("profile_member_since")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("profile_recent_activity")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("published_deck_pub-1")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("remix_deck_pub-1"))
        assertEquals("pub-1", remixed?.id)
    }

    @Test
    fun privateProfileAndUnknownStatsAreHonest() {
        rule.setContent {
            KnowlyTheme {
                PublicProfilePanel(
                    state = PublicProfileUiState(
                        profile = SocialProfile(
                            AccountId("f9"), "Hidden", "hidden",
                        ),
                        error = PublicProfileError.NOT_AVAILABLE,
                    ),
                    onClose = {},
                )
            }
        }
        rule.onNodeWithTag("public_profile_not_available")
            .assertIsDisplayed()
        rule.onNodeWithText("Hidden").assertDoesNotExist()
    }

    @Test
    fun friendRowTapOpensProfilePanel() {
        var opened: AccountId? = null
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    state = SocialUiState(
                        gateOpen = true,
                        friends = listOf(
                            Friend(ana(), FriendshipState.ACCEPTED),
                        ),
                    ),
                    callbacks = SocialCallbacks(
                        onOpenProfile = { opened = it },
                    ),
                )
            }
        }
        clickNode(rule.onNodeWithTag("view_profile_f1"))
        assertEquals(AccountId("f1"), opened)
        rule.onNodeWithTag("public_profile_panel")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("1234").assertIsDisplayed()
    }

    @Test
    fun loadingFailedRetryCloseAndAvatarRender() {
        var retried = false
        var closed = false
        rule.setContent {
            KnowlyTheme {
                PublicProfilePanel(
                    state = PublicProfileUiState(
                        profile = ana(),
                        loading = true,
                        error = PublicProfileError.FAILED,
                    ),
                    onClose = { closed = true },
                    onRetry = { retried = true },
                )
            }
        }
        rule.onNodeWithTag("profile_avatar").assertIsDisplayed()
        rule.onNodeWithTag("public_profile_load_failed")
            .assertIsDisplayed()
        rule.onNodeWithTag("public_profile_loading")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("public_profile_retry"))
        assertEquals(true, retried)
        clickNode(rule.onNodeWithTag("public_profile_close"))
        assertEquals(true, closed)
    }

    @Test
    fun decksFailedAndUnknownStatsAreHonest() {
        rule.setContent {
            KnowlyTheme {
                PublicProfilePanel(
                    state = PublicProfileUiState(
                        profile = SocialProfile(
                            AccountId("f2"), "Ben", "ben",
                        ),
                        decks = null,
                        decksError = true,
                    ),
                    onClose = {},
                )
            }
        }
        rule.onNodeWithTag("profile_stats_unknown")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("profile_decks_failed")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun decksUnavailableIsHonestWhenNotLoaded() {
        rule.setContent {
            KnowlyTheme {
                PublicProfilePanel(
                    state = PublicProfileUiState(
                        profile = ana(),
                        decks = null,
                        decksUnavailable = true,
                    ),
                    onClose = {},
                )
            }
        }
        rule.onNodeWithTag("profile_decks_unavailable")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun leagueOptedOutBannerRendersOnLeaguesTab() {
        rule.setContent {
            KnowlyTheme {
                SocialScreen(
                    state = SocialUiState(
                        gateOpen = true,
                        leagueOptedOut = true,
                    ),
                )
            }
        }
        clickNode(rule.onNodeWithText("Leagues"))
        rule.onNodeWithTag("league_opted_out_banner")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun emptyDecksStateIsHonest() {
        rule.setContent {
            KnowlyTheme {
                PublicProfilePanel(
                    state = PublicProfileUiState(
                        profile = ana(),
                        decks = emptyList(),
                    ),
                    onClose = {},
                )
            }
        }
        rule.onNodeWithTag("profile_decks_empty")
            .performScrollTo().assertIsDisplayed()
    }
}
