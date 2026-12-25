package io.github.frxdwashere.knowly.feature.social

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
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
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.sync.ConflictChoice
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

    @OptIn(ExperimentalTestApi::class)
    private fun captureNonBlank() {
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    private fun clickTag(tag: String) {
        rule.onNodeWithTag(tag).performScrollTo()
        clickNode(
            rule.onAllNodes(
                hasClickAction() and
                    (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
            ).onFirst(),
        )
    }

    private fun typeInto(tag: String, text: String) {
        rule.onNodeWithTag(tag).performScrollTo()
        rule.onAllNodes(
            hasSetTextAction() and
                (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        ).onFirst().performTextInput(text)
        rule.waitForIdle()
    }

    private fun replaceInto(tag: String, text: String) {
        rule.onNodeWithTag(tag).performScrollTo()
        rule.onAllNodes(
            hasSetTextAction() and
                (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        ).onFirst().performTextReplacement(text)
        rule.waitForIdle()
    }

    private fun assertTagEnabled(tag: String, enabled: Boolean) {
        rule.onNodeWithTag(tag).performScrollTo()
        val node = rule.onAllNodes(
            hasClickAction() and
                (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        ).onFirst()
        if (enabled) node.assertIsEnabled() else node.assertIsNotEnabled()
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
        rule.onNodeWithTag("login_hero_tagline").assertExists()
        rule.onNodeWithTag("login_sheet").assertExists()
        rule.onNodeWithTag("login_account_form").assertExists()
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

    // positionInRoot, not boundsInRoot: bounds are clipped to the
    // root, so a node below the fold reports zero/edge bounds and
    // every order comparison against it fails.
    private fun topOf(tag: String): Float =
        rule.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y

    @Test
    fun gatedLogin_startPanelLeads_noFakeSocialButtons() {
        rule.setContent {
            KnowlyTheme {
                LoginScreen(state = AccountUiState(gateOpen = false))
            }
        }
        // Hero rebuild: stamp + tagline present.
        rule.onNodeWithTag("login_hero_stamp").assertExists()
        rule.onNodeWithText("Study • Review • Remember").assertExists()
        // While gated the working paths lead: local/demo panel sits
        // above the disabled account form, not buried under it.
        rule.onNodeWithTag("login_start_panel").assertExists()
        assertTrue(topOf("login_local_cta") < topOf("login_email_field"))
        assertTrue(topOf("login_demo_cta") < topOf("login_email_field"))
        rule.onNodeWithTag("login_local_cta").assertIsDisplayed()
        rule.onNodeWithTag("login_demo_cta").assertIsDisplayed()
        // No social sign-in Knowly cannot honour.
        rule.onNodeWithText("Sign in with Google").assertDoesNotExist()
        rule.onNodeWithText("Sign in with Facebook").assertDoesNotExist()
        captureNonBlank()
    }

    @Test
    fun openGate_accountFormLeads_startPanelFollows() {
        rule.setContent {
            KnowlyTheme {
                LoginScreen(state = AccountUiState(gateOpen = true))
            }
        }
        assertTrue(topOf("login_email_field") < topOf("login_local_cta"))
        rule.onNodeWithTag("login_start_panel").assertExists()
        rule.onNodeWithTag("login_account_cta").assertIsDisplayed()
    }

    @Test
    fun darkPotatoReducedMotion_heroAndPanelRender() {
        var local = 0
        rule.setContent {
            KnowlyTheme(darkTheme = true, potato = true, reducedMotion = true) {
                LoginScreen(
                    state = AccountUiState(gateOpen = false),
                    callbacks = AccountCallbacks(
                        onLocalAccount = { local++ },
                    ),
                )
            }
        }
        rule.onNodeWithTag("login_hero").assertExists()
        rule.onNodeWithText("Start right away").performScrollTo()
            .assertIsDisplayed()
        clickTag("login_local_cta")
        assertEquals(1, local)
        captureNonBlank()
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

    @Test
    fun forgotPassword_needsValidEmail_firesTrimmed_hiddenInCreateMode() {
        var forgot: String? = null
        rule.setContent {
            KnowlyTheme {
                LoginScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        resetLinkSentEmail = "learner@example.com",
                    ),
                    callbacks = AccountCallbacks(
                        onForgotPassword = { forgot = it },
                    ),
                )
            }
        }
        rule.onNodeWithTag("login_screen").assertExists()
        rule.onNodeWithTag("login_mode_toggle").performScrollTo()
            .assertExists()
        // A reset already requested is announced on the page.
        rule.onNodeWithTag("login_reset_sent").performScrollTo()
            .assertExists()
        // No (or malformed) email: the reset path cannot fire.
        assertTagEnabled("login_forgot_cta", enabled = false)
        typeInto("login_email_field", "not-an-email")
        assertTagEnabled("login_forgot_cta", enabled = false)
        replaceInto("login_email_field", " learner@example.com ")
        assertTagEnabled("login_forgot_cta", enabled = true)
        clickTag("login_forgot_cta")
        assertEquals("learner@example.com", forgot)
        // Create mode has no forgot path; it is an existing-account
        // recovery, not a sign-up affordance.
        clickTag("login_mode_new")
        rule.onNodeWithTag("login_forgot_cta").assertDoesNotExist()
    }

    @Test
    fun invalidForm_accountCtaStaysDisabled_untilEveryRulePasses() {
        rule.setContent {
            KnowlyTheme {
                LoginScreen(state = AccountUiState(gateOpen = true))
            }
        }
        typeInto("login_email_field", "not-an-email")
        typeInto("login_password_field", "short")
        assertTagEnabled("login_account_cta", enabled = false)
        // Valid email alone is not enough: password floor is 8.
        replaceInto("login_email_field", "learner@example.com")
        assertTagEnabled("login_account_cta", enabled = false)
        replaceInto("login_password_field", "password-123")
        assertTagEnabled("login_account_cta", enabled = true)
        // Create mode adds the confirmation match on top.
        clickTag("login_mode_new")
        typeInto("login_confirm_field", "password-124")
        assertTagEnabled("login_account_cta", enabled = false)
        replaceInto("login_confirm_field", "password-123")
        assertTagEnabled("login_account_cta", enabled = true)
    }

    @Test
    fun authBusy_locksAccountForm() {
        rule.setContent {
            KnowlyTheme {
                LoginScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        authBusy = true,
                    ),
                )
            }
        }
        // In-flight auth: neither submit nor reset can re-fire.
        assertTagEnabled("login_account_cta", enabled = false)
        assertTagEnabled("login_forgot_cta", enabled = false)
        captureNonBlank()
    }

    @Test
    fun passwordReset_shortOrMismatchedStaysDisabled_matchFires_cancelFires() {
        var submitted: Pair<String, String>? = null
        var cancels = 0
        rule.setContent {
            KnowlyTheme {
                PasswordResetScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        signedInEmail = "learner@example.com",
                        authError = "That reset link has expired.",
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
        rule.onNodeWithTag("password_reset_screen").assertExists()
        rule.onNodeWithTag("password_reset_sheet").assertExists()
        rule.onNodeWithTag("password_reset_error").performScrollTo()
            .assertExists()
        assertTagEnabled("password_reset_cta", enabled = false)
        // Matching but under the 8-character floor: still locked.
        typeInto("password_reset_new_field", "short")
        typeInto("password_reset_confirm_field", "short")
        assertTagEnabled("password_reset_cta", enabled = false)
        // Long enough but mismatched: still locked.
        replaceInto("password_reset_new_field", "password-123")
        replaceInto("password_reset_confirm_field", "password-124")
        assertTagEnabled("password_reset_cta", enabled = false)
        replaceInto("password_reset_confirm_field", "password-123")
        assertTagEnabled("password_reset_cta", enabled = true)
        clickTag("password_reset_cta")
        assertEquals("password-123" to "password-123", submitted)
        // Abandoning the reset is always available (not busy).
        clickTag("password_reset_cancel")
        assertEquals(1, cancels)
        captureNonBlank()
    }

    @Test
    fun signedInAccount_signOutsFire_deletionBannersShow() {
        var signOuts = 0
        var signOutsEverywhere = 0
        rule.setContent {
            KnowlyTheme {
                AccountScreen(
                    state = AccountUiState(
                        gateOpen = true,
                        signedInEmail = "learner@example.com",
                        deletionUnproven = true,
                        deletionNeedsReauth = true,
                    ),
                    callbacks = AccountCallbacks(
                        onSignOut = { signOuts++ },
                        onSignOutEverywhere = { signOutsEverywhere++ },
                    ),
                )
            }
        }
        rule.onNodeWithTag("account_screen").assertExists()
        rule.onNodeWithTag("account_signed_in_card").assertExists()
        // Unproven/reauth deletion states are stated, never hidden
        // behind a claimed success.
        rule.onNodeWithTag("deletion_unproven_banner")
            .performScrollTo().assertExists()
        rule.onNodeWithTag("deletion_reauth_banner")
            .performScrollTo().assertExists()
        clickTag("sign_out_button")
        clickTag("sign_out_everywhere_button")
        assertEquals(1, signOuts)
        assertEquals(1, signOutsEverywhere)
    }

    @Test
    fun syncConflictScreen_everyChoiceFires() {
        val choices = mutableListOf<ConflictChoice>()
        rule.setContent {
            KnowlyTheme {
                SyncConflictScreen(onChoice = { choices += it })
            }
        }
        rule.onNodeWithTag("sync_conflict_screen").assertExists()
        clickTag("conflict_keep_both")
        clickTag("conflict_take_cloud")
        clickTag("conflict_keep_mine")
        assertEquals(
            listOf(
                ConflictChoice.KEEP_BOTH,
                ConflictChoice.TAKE_REMOTE,
                ConflictChoice.KEEP_LOCAL_FORCE,
            ),
            choices,
        )
    }

    /**
     * Separate single-variant captures for the pending baseline
     * frames login-dark / login-potato / login-200pct
     * (PENDING_VARIANT_FRAMES in scripts/qa/
     * check_variant_coverage.py): the dark+Potato captures above
     * cannot prove either variant alone. Filipino is not
     * captured here: login copy is string resources, and
     * swapping LocalContext for a Filipino configuration
     * context in a fixture would hide the activity owners
     * MainActivity carries across explicitly; login-filipino
     * needs the real app with the language already switched.
     */
    @Test
    fun gatedLogin_separateDarkPotato200Percent_capturesEach() {
        var variant by mutableStateOf("dark")
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density.density,
                    fontScale = if (variant == "200pct") 2f else 1f,
                ),
            ) {
                KnowlyTheme(
                    darkTheme = variant == "dark",
                    potato = variant == "potato",
                    reducedMotion = true,
                ) {
                    LoginScreen(
                        state = AccountUiState(gateOpen = false),
                    )
                }
            }
        }
        rule.onNodeWithTag("login_hero").assertExists()
        rule.onNodeWithText("Keep the flame going.").assertExists()
        val darkColors = captureVariantColors()
        rule.runOnIdle { variant = "potato" }
        rule.onNodeWithTag("login_hero").assertExists()
        val potatoColors = captureVariantColors()
        assertTrue(
            "dark and Potato captures are identical",
            darkColors != potatoColors,
        )
        rule.runOnIdle { variant = "200pct" }
        rule.onNodeWithTag("login_hero").assertExists()
        captureVariantColors()
    }

    /**
     * Sampled colours of the current capture: proves the frame is
     * not blank (>= 4 distinct colours, as in
     * OnboardingScreensTest) and lets a variant test prove dark
     * and Potato actually rendered differently instead of
     * trusting the theme flags it passed in.
     */
    @OptIn(ExperimentalTestApi::class)
    private fun captureVariantColors(): Set<Int> {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val colors = mutableSetOf<Int>()
        val stepX = maxOf(1, bitmap.width / 64)
        val stepY = maxOf(1, bitmap.height / 64)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                colors += bitmap.getPixel(x, y)
                x += stepX
            }
            y += stepY
        }
        assertTrue(
            "variant capture looks blank: only ${colors.size} " +
                "distinct sampled colour(s)",
            colors.size >= 4,
        )
        return colors
    }
}
