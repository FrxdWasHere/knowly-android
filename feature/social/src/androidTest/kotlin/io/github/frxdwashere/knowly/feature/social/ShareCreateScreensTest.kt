package io.github.frxdwashere.knowly.feature.social

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Track Y share-create card: deck pick, visibility/emails,
 * expiry, create, copyable `knowly://share/<token>` link —
 * EN and FIL. The create callback is a fake; no backend.
 */
class ShareCreateScreensTest {

    @get:Rule
    val rule = createComposeRule()

    private val deck = Deck(
        id = DeckId("deck-1"),
        title = "Biology",
        subject = "Science",
        questions = listOf(
            Question(
                id = QuestionId("q1"),
                type = QuestionType.MULTIPLE_CHOICE,
                question = "Powerhouse?",
                answer = "Mitochondria",
                options = listOf("Mitochondria", "Nucleus"),
            ),
        ),
    )

    private fun setCard(
        requests: MutableList<ShareCreateRequest>,
        locale: Locale? = null,
    ) {
        rule.setContent {
            val content: @androidx.compose.runtime.Composable () -> Unit = {
                KnowlyTheme {
                    Column(
                        modifier = Modifier.verticalScroll(
                            rememberScrollState(),
                        ),
                    ) {
                        ShareCreateCard(
                            decks = listOf(deck),
                            onCreate = { request ->
                                requests += request
                                ShareLink(
                                    token = "T".repeat(43),
                                    ownerId = AccountId("acct-me"),
                                    resourceType = "deck",
                                    resourceId = request.deck.id.value,
                                    title = request.deck.title,
                                    visibility = request.visibility,
                                    allowedEmails = request.allowedEmails,
                                    expiresAtEpochMs =
                                        request.expiresAtEpochMs,
                                )
                            },
                            nowEpochMs = { 1_000L },
                        )
                    }
                }
            }
            if (locale == null) {
                content()
            } else {
                val context = LocalContext.current
                val configuration = Configuration(
                    LocalConfiguration.current,
                ).apply { setLocale(locale) }
                CompositionLocalProvider(
                    LocalContext provides
                        context.createConfigurationContext(configuration),
                    LocalConfiguration provides configuration,
                ) { content() }
            }
        }
    }

    @Test
    fun createAnyoneLinkShowsCopyableDeepLink() {
        val requests = mutableListOf<ShareCreateRequest>()
        setCard(requests)
        rule.onNodeWithText("Share a deck").assertIsDisplayed()
        rule.onNodeWithTag("share_create_button")
            .performScrollTo().assertIsEnabled()
        rule.onNodeWithTag("share_create_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(1, requests.size)
        assertEquals("anyone", requests.single().visibility)
        assertTrue(requests.single().allowedEmails.isEmpty())
        assertEquals(null, requests.single().expiresAtEpochMs)
        rule.onNodeWithTag("share_created_link")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("knowly://share/" + "T".repeat(43))
            .assertIsDisplayed()
        rule.onNodeWithTag("share_copy_button")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("share_copied")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun restrictedNeedsEmailsAndExpiryTravels() {
        val requests = mutableListOf<ShareCreateRequest>()
        setCard(requests)
        rule.onNodeWithText("Restricted")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        // No invited email yet: create stays off, honestly.
        rule.onNodeWithTag("share_create_emails_needed")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("share_create_button")
            .performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("share_create_emails_field")
            .performScrollTo()
            .performTextInput("Friend@Example.com")
        rule.onNodeWithText("7 days")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("share_create_button")
            .performScrollTo().assertIsEnabled()
        rule.onNodeWithTag("share_create_button")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(1, requests.size)
        assertEquals("restricted", requests.single().visibility)
        assertEquals(
            listOf("friend@example.com"),
            requests.single().allowedEmails,
        )
        assertEquals(
            1_000L + 7L * 24 * 60 * 60 * 1000,
            requests.single().expiresAtEpochMs,
        )
    }

    @Test
    fun cardControlsAndNoDecksStatesRender() {
        val requests = mutableListOf<ShareCreateRequest>()
        setCard(requests)
        rule.onNodeWithTag("share_create_card").assertIsDisplayed()
        rule.onNodeWithTag("share_create_visibility")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("share_create_expiry")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun noDecksStateIsHonest() {
        rule.setContent {
            KnowlyTheme {
                ShareCreateCard(
                    decks = emptyList(),
                    onCreate = {
                        throw IllegalStateException("no deck")
                    },
                )
            }
        }
        rule.onNodeWithTag("share_create_card").assertIsDisplayed()
        rule.onNodeWithTag("share_create_no_decks")
            .assertIsDisplayed()
        rule.onNodeWithTag("share_create_button")
            .assertDoesNotExist()
    }

    @Test
    fun createFailureShowsHonestError() {
        rule.setContent {
            KnowlyTheme {
                Column(
                    modifier = Modifier.verticalScroll(
                        rememberScrollState(),
                    ),
                ) {
                    ShareCreateCard(
                        decks = listOf(deck),
                        onCreate = {
                            throw IllegalStateException("offline")
                        },
                        nowEpochMs = { 1_000L },
                    )
                }
            }
        }
        rule.onNodeWithTag("share_create_button")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("share_create_error")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("share_created_link")
            .assertDoesNotExist()
    }

    @Test
    fun filipinoCardRenders() {
        val requests = mutableListOf<ShareCreateRequest>()
        setCard(requests, locale = Locale.forLanguageTag("fil"))
        rule.onNodeWithText("Magbahagi ng deck").assertIsDisplayed()
        rule.onNodeWithText("Sinumang may link")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Hindi kailanman")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("share_create_button")
            .performScrollTo().assertIsDisplayed()
    }
}
