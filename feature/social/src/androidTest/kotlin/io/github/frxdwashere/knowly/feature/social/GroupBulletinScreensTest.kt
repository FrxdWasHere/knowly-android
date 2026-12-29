package io.github.frxdwashere.knowly.feature.social

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.identity.AccountId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Track AH screens: bulletin board (post/delete own/report
 * others) and group admin (roles, rename/remove/leave/delete
 * for admins, honest note + leave for members), EN + FIL.
 */
class GroupBulletinScreensTest {

    @get:Rule
    val rule = createComposeRule()

    private val me = AccountId("me")
    private val friend = AccountId("friend")
    private val other = AccountId("other")

    private fun clickTag(tag: String) {
        val node = rule.onNodeWithTag(tag)
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        node.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private val posts = listOf(
        BulletinPost(
            id = "p-mine", authorId = me, body = "My post",
            createdAtEpochMs = 1_700_000_100_000L,
            authorName = "Me",
        ),
        BulletinPost(
            id = "p-friend", authorId = friend, body = "Friend post",
            createdAtEpochMs = 1_700_000_000_000L,
            authorName = "Ana",
        ),
    )

    @Test
    fun bulletinBoardEnPostDeleteOwnReportOthers() {
        var posted: String? = null
        var deleted: String? = null
        var currentPosts by mutableStateOf(posts)
        rule.setContent {
            KnowlyTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BulletinBoardSection(
                        posts = currentPosts,
                        myAccountId = me,
                        onPost = { posted = it },
                        onDeletePost = { deleted = it },
                        onReportPost = { _, _, _ -> },
                    )
                }
            }
        }
        rule.onNodeWithTag("bulletin_board").assertExists()
        rule.onNodeWithText("Bulletin board").assertIsDisplayed()
        rule.onNodeWithText("My post").assertIsDisplayed()
        rule.onNodeWithText("Ana").assertIsDisplayed()
        // Own post: delete, no report. Friend's: report, no delete.
        rule.onNodeWithTag("bulletin_delete_p-mine").assertExists()
        rule.onNodeWithTag("bulletin_report_p-mine").assertDoesNotExist()
        rule.onNodeWithTag("bulletin_report_p-friend").assertExists()
        rule.onNodeWithTag("bulletin_delete_p-friend")
            .assertDoesNotExist()
        // Composer posts trimmed text.
        rule.onNodeWithTag("bulletin_composer")
            .performTextInput("Hello board")
        clickTag("bulletin_post_button")
        assertEquals("Hello board", posted)
        // Delete asks first; confirm by tag (the chip and the
        // confirm button share the "Delete post" text).
        clickTag("bulletin_delete_p-mine")
        rule.onNodeWithText("Delete this post?").assertIsDisplayed()
        clickTag("bulletin_delete_confirm")
        assertEquals("p-mine", deleted)
        // More than one page: the rest hides behind show-more
        // until expanded.
        currentPosts = (0..10).map { index ->
            BulletinPost(
                id = "p-$index", authorId = friend,
                body = "Post $index",
                createdAtEpochMs = 1_700_000_000_000L + index,
                authorName = "Ana",
            )
        }
        rule.waitForIdle()
        rule.onNodeWithTag("bulletin_post_p-10").assertDoesNotExist()
        rule.onNodeWithTag("bulletin_show_more")
            .performScrollTo().assertIsDisplayed()
        clickTag("bulletin_show_more")
        rule.onNodeWithTag("bulletin_post_p-10").assertExists()
        rule.onNodeWithText("Show fewer posts").assertExists()
    }

    @Test
    fun bulletinBoardFilipino() {
        var currentPosts by mutableStateOf(posts)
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
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        BulletinBoardSection(
                            posts = currentPosts,
                            myAccountId = me,
                            onPost = {},
                            onDeletePost = {},
                            onReportPost = { _, _, _ -> },
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Bulletin board").assertIsDisplayed()
        rule.onNodeWithText("Ikaw").assertIsDisplayed()
        rule.onNodeWithText("I-post").assertIsDisplayed()
        rule.onNodeWithText("I-delete ang post").assertIsDisplayed()
        rule.onNodeWithText("I-report ang post").assertIsDisplayed()
        rule.onNodeWithText("Delete post").assertDoesNotExist()
        // Empty board renders its honest empty state.
        currentPosts = emptyList()
        rule.waitForIdle()
        rule.onNodeWithTag("bulletin_board").assertExists()
        rule.onNodeWithTag("bulletin_empty")
            .performScrollTo().assertIsDisplayed()
    }

    private fun groupThread(admin: AccountId) = ChatThread(
        id = "g1",
        title = "Study crew",
        participantIds = listOf(me, friend, other),
        isGroup = true,
        memberRoles = mapOf(
            me to if (admin == me) {
                GroupMemberRole.ADMIN
            } else {
                GroupMemberRole.MEMBER
            },
            friend to if (admin == friend) {
                GroupMemberRole.ADMIN
            } else {
                GroupMemberRole.MEMBER
            },
            other to GroupMemberRole.MEMBER,
        ),
    )

    @Test
    fun groupAdminSeesRenameRemoveLeaveDelete() {
        var renamed: Pair<String, String>? = null
        var removed: AccountId? = null
        var left: String? = null
        var iconPicked: String? = null
        var iconCleared: String? = null
        rule.setContent {
            KnowlyTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    GroupAdminSection(
                        thread = groupThread(admin = me).copy(
                            iconImage = "https://example.com/i.png",
                        ),
                        myAccountId = me,
                        authorNames = mapOf(
                            friend to "Ana", other to "Ben",
                        ),
                        onRenameGroup = { id, title ->
                            renamed = id to title
                        },
                        onRemoveMember = { _, userId ->
                            removed = userId
                        },
                        onLeaveGroup = { left = it },
                        onDeleteGroup = {},
                        onPickGroupIcon = { iconPicked = it },
                        onClearGroupIcon = { iconCleared = it },
                    )
                }
            }
        }
        rule.onNodeWithTag("group_admin").assertExists()
        rule.onNodeWithText("Members").assertIsDisplayed()
        rule.onNodeWithText("Admin").assertIsDisplayed()
        // Icon is set: the set chip shows, pick and clear fire.
        rule.onNodeWithTag("group_icon_set")
            .performScrollTo().assertIsDisplayed()
        clickTag("group_icon_pick")
        assertEquals("g1", iconPicked)
        clickTag("group_icon_clear")
        assertEquals("g1", iconCleared)
        // Remove chips for both non-admin members, never for me.
        rule.onNodeWithTag("group_remove_friend").assertExists()
        rule.onNodeWithTag("group_remove_other").assertExists()
        rule.onNodeWithTag("group_remove_me").assertDoesNotExist()
        rule.onNodeWithTag("group_admin_only_note").assertDoesNotExist()
        // Rename: edit then save.
        rule.onNodeWithTag("group_rename_field")
            .performTextClearance()
        rule.onNodeWithTag("group_rename_field")
            .performTextInput("Bio crew")
        clickTag("group_rename_button")
        assertEquals("g1" to "Bio crew", renamed)
        // Remove asks first, naming the member.
        clickTag("group_remove_other")
        rule.onNodeWithText("Remove Ben?").assertIsDisplayed()
        rule.onNodeWithText("Remove from group")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(other, removed)
        // Leave asks first with the handover explanation;
        // confirm by tag (button and confirm share the text).
        clickTag("group_leave_button")
        rule.onNodeWithText("Leave this group?").assertIsDisplayed()
        clickTag("group_leave_confirm")
        assertEquals("g1", left)
    }

    @Test
    fun groupMemberSeesNoteAndLeaveOnlyFilipino() {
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
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        GroupAdminSection(
                            thread = groupThread(admin = friend),
                            myAccountId = me,
                            authorNames = mapOf(
                                friend to "Ana", other to "Ben",
                            ),
                            onRenameGroup = { _, _ -> },
                            onRemoveMember = { _, _ -> },
                            onLeaveGroup = {},
                            onDeleteGroup = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithTag("group_admin").assertExists()
        rule.onNodeWithText("Mga miyembro").assertIsDisplayed()
        rule.onNodeWithTag("group_admin_only_note")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Umalis sa grupo").assertIsDisplayed()
        // No admin controls for a plain member.
        rule.onNodeWithTag("group_rename_button").assertDoesNotExist()
        rule.onNodeWithTag("group_delete_button").assertDoesNotExist()
        rule.onNodeWithTag("group_remove_other").assertDoesNotExist()
        rule.onNodeWithText("Leave group").assertDoesNotExist()
    }
}
