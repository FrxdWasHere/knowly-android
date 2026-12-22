package io.github.frxdwashere.knowly.feature.social

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import org.junit.Assert.assertEquals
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
        rule.onNodeWithTag("delete_entry_button").performScrollTo().performClick()
        rule.onNodeWithTag("account_deletion_section")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("deletion_confirm_button").performScrollTo()
        rule.onAllNodes(
            androidx.compose.ui.test.hasClickAction() and
                androidx.compose.ui.test.hasAnyAncestor(
                    androidx.compose.ui.test.hasTestTag("deletion_confirm_button"),
                ),
        ).onFirst().assertIsNotEnabled()
        rule.onNodeWithTag("deletion_export_switch").performScrollTo().performClick()
        rule.onNodeWithTag("deletion_password_field").performScrollTo()
        rule.onAllNodes(
            androidx.compose.ui.test.hasSetTextAction() and
                androidx.compose.ui.test.hasAnyAncestor(
                    androidx.compose.ui.test.hasTestTag("deletion_password_field"),
                ),
        ).onFirst().performTextInput("password-123")
        rule.onNodeWithTag("deletion_phrase_field").performScrollTo()
        rule.onAllNodes(
            androidx.compose.ui.test.hasSetTextAction() and
                androidx.compose.ui.test.hasAnyAncestor(
                    androidx.compose.ui.test.hasTestTag("deletion_phrase_field"),
                ),
        ).onFirst().performTextInput("DELETE")
        rule.onNodeWithTag("deletion_confirm_button").performScrollTo().performClick()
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
        rule.onNodeWithTag("conflict_keep_both")
            .performScrollTo().performClick()
        assertEquals(
            listOf(
                io.github.frxdwashere.knowly.core.sync
                    .ConflictChoice.KEEP_BOTH,
            ),
            choices,
        )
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
        rule.onNodeWithTag("conflict_keep_mine").performScrollTo().performClick()
        assertEquals(
            listOf(io.github.frxdwashere.knowly.core.sync.ConflictChoice.KEEP_LOCAL_FORCE),
            choices,
        )
    }
}
