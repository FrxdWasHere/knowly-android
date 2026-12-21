package io.github.frxdwashere.knowly.feature.social

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Login-page screenshot hooks + entry-path proof (Fred's ruling:
 * login first; new/local -> onboarding, existing -> dashboard; the
 * shell owns routing, these tests pin the page's side of it).
 * The gated state is the shipped default until a Supabase public
 * config is compiled in; open-gate states here are fixtures with
 * fake callbacks only — no network, no fake proof.
 */
class LoginScreensTest {

    @get:Rule
    val rule = createComposeRule()

    @OptIn(ExperimentalTestApi::class)
    private fun captureNonBlank() {
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    private fun clickTag(tag: String) {
        rule.onNodeWithTag(tag).performScrollTo()
        rule.onAllNodes(
            hasClickAction() and
                (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        ).onFirst().performClick()
        rule.waitForIdle()
    }

    private fun typeInto(tag: String, text: String) {
        rule.onNodeWithTag(tag).performScrollTo()
        rule.onAllNodes(
            hasSetTextAction() and hasAnyAncestor(hasTestTag(tag)),
        ).onFirst().performTextInput(text)
        rule.waitForIdle()
    }

    @Test
    fun gatedLogin_honestForm_localAndDemoFire_captures() {
        var local = 0
        var demo = 0
        rule.setContent {
            KnowlyTheme {
                LoginScreen(
                    state = AccountUiState(gateOpen = false),
                    callbacks = AccountCallbacks(
                        onLocalAccount = { local++ },
                        onExploreDemo = { demo++ },
                    ),
                )
            }
        }
        rule.onNodeWithTag("login_hero").assertExists()
        rule.onNodeWithTag("login_sheet").assertExists()
        rule.onNodeWithText("Keep the flame going.").assertExists()
        // Gated: banner says why, account CTA cannot fire.
        rule.onNodeWithTag("account_gated_banner").performScrollTo()
            .assertExists()
        rule.onAllNodes(
            hasClickAction() and
                (hasTestTag("login_account_cta") or
                    hasAnyAncestor(hasTestTag("login_account_cta"))),
        ).onFirst().assertIsNotEnabled()
        captureNonBlank()
        // CTAs fully displayed, not clipped at the sheet/nav edge.
        rule.onNodeWithTag("login_local_cta").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithTag("login_demo_cta").performScrollTo()
            .assertIsDisplayed()
        // The real paths today.
        clickTag("login_local_cta")
        clickTag("login_demo_cta")
        assertEquals(1, local)
        assertEquals(1, demo)
    }

    @Test
    fun gatedLogin_createModeShowsConfirm_captures() {
        rule.setContent {
            KnowlyTheme(darkTheme = true, potato = true) {
                LoginScreen(state = AccountUiState(gateOpen = false))
            }
        }
        clickTag("login_mode_new")
        rule.onNodeWithTag("login_confirm_field").performScrollTo()
            .assertExists()
        // Mode pill and CTA share the label; the CTA is the tag.
        rule.onNodeWithTag("login_account_cta").assertExists()
        captureNonBlank()
        clickTag("login_mode_existing")
        rule.onNodeWithTag("login_confirm_field").assertDoesNotExist()
    }

    @Test
    fun openGate_existingSignInFiresWithCredentials() {
        var signedIn: Pair<String, String>? = null
        rule.setContent {
            KnowlyTheme {
                LoginScreen(
                    state = AccountUiState(gateOpen = true),
                    callbacks = AccountCallbacks(
                        onSignInExisting = { email, password ->
                            signedIn = email to password
                        },
                    ),
                )
            }
        }
        typeInto("login_email_field", "learner@example.com")
        typeInto("login_password_field", "password-123")
        clickTag("login_account_cta")
        assertEquals("learner@example.com" to "password-123", signedIn)
        captureNonBlank()
    }

    @Test
    fun openGate_createAccountFiresWithConfirm() {
        var created: Triple<String, String, String>? = null
        rule.setContent {
            KnowlyTheme {
                LoginScreen(
                    state = AccountUiState(gateOpen = true),
                    callbacks = AccountCallbacks(
                        onCreateAccount = { email, password, confirm ->
                            created = Triple(email, password, confirm)
                        },
                    ),
                )
            }
        }
        clickTag("login_mode_new")
        typeInto("login_email_field", "new@example.com")
        typeInto("login_password_field", "password-123")
        typeInto("login_confirm_field", "password-123")
        clickTag("login_account_cta")
        assertEquals(
            Triple("new@example.com", "password-123", "password-123"),
            created,
        )
    }

    @Test
    fun awaitingConfirmationAndError_render_captures() {
        rule.setContent {
            KnowlyTheme {
                LoginScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        awaitingConfirmationEmail = "new@example.com",
                        authError = "That email and password did not match.",
                    ),
                )
            }
        }
        rule.onNodeWithTag("login_awaiting_confirmation")
            .performScrollTo().assertExists()
        rule.onNodeWithTag("login_auth_error").performScrollTo()
            .assertExists()
        captureNonBlank()
    }
}
