package io.github.frxdwashere.knowly

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import io.github.frxdwashere.knowly.auth.AccountAuthGateway
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBottomBarTags
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.identity.AesGcmSessionCodec
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FakeAuthTransport
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.identity.InMemoryPendingAuthStore
import io.github.frxdwashere.knowly.core.identity.InMemorySessionStore
import io.github.frxdwashere.knowly.core.identity.SessionKeyProvider
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeviceSettings
import io.github.frxdwashere.knowly.data.library.DeviceSettingsStore
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.ReviewItem
import io.github.frxdwashere.knowly.data.library.SearchResult
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The real [KnowlyShell] composed end to end — the gated item in
 * docs/QA-WAVE3-CLICK-EVERY-BUTTON.md ("composing the shell itself
 * still is not [instrumented]"). ShellNavigationTest mirrors the
 * bottom-bar wiring with placeholder destinations; this suite runs
 * the shipped shell: settings load, locale/theme providers, profile
 * bootstrap, entry routing (login-first / onboarding / dashboard),
 * the real NavDisplay with the real tab screens over an empty local
 * library, and the shell's load-failure retry surfaces.
 *
 * Seams, all pre-existing interfaces: [KnowlyRepository] and
 * [DeviceSettingsStore] fakes, an in-memory Room database (only
 * handed to pushed routes this suite never opens), and an
 * unconfigured [AccountAuthGateway] (blank public config = login
 * fail-closed, no network, no Keystore) — plus, for the live-login
 * test, a configured gateway over [FakeAuthTransport] via the
 * gateway's existing `forTest` wiring, so the shell's
 * configured-config → live-form path is composed too, still with
 * zero network. KnowlyShell is `internal` for this suite; nothing
 * else in production changed.
 *
 * Not proved here: import preview/confirm/replace dialogs (still
 * need a staged-preview seam in feature:home or the real file
 * picker), live auth/sync, and any pushed destination's internals
 * (covered by the feature suites).
 */
class KnowlyShellComposeTest {

    @get:Rule
    val rule = createComposeRule()

    private var database: KnowlyDatabase? = null

    @After
    fun closeDatabase() {
        database?.close()
        database = null
    }

    /**
     * Guarded click: fail fast (5s) on a missing node instead of
     * burning minutes in scroll/touch, and fire the semantics
     * OnClick action (walking to parents for merged rows) when the
     * node is not fully visible, where touch injection can land on
     * a neighbouring row without throwing. Same helper contract as
     * ShellNavigationTest; raw performClick outside it is gated by
     * scripts/qa/check_instrumentation_coverage.py.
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
        val clippedByScrollable = runCatching {
            val targetBounds = bounds ?: return@runCatching false
            val target = node.fetchSemanticsNode()
            val scrollables = rule.onAllNodes(hasScrollAction())
                .fetchSemanticsNodes()
                .associateBy { it.id }
            var ancestor = target.parent
            var clipped = false
            var hops = 0
            while (ancestor != null && !clipped && hops < 64) {
                hops++
                val viewport = scrollables[ancestor.id]?.boundsInRoot
                if (viewport != null) {
                    val centreX =
                        (targetBounds.left + targetBounds.right) / 2f
                    val centreY =
                        (targetBounds.top + targetBounds.bottom) / 2f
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
            var hops = 0
            while (current != null && !fired && hops < 32) {
                hops++
                if (runCatching { current!!.fetchSemanticsNode() }
                        .isFailure
                ) break
                fired = runCatching {
                    current!!.performSemanticsAction(
                        SemanticsActions.OnClick,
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

    private fun clickTag(tag: String) {
        clickNode(
            rule.onAllNodes(
                hasClickAction() and
                    (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
            ).onFirst(),
        )
    }

    private fun clickText(text: String) {
        clickNode(
            rule.onAllNodes(hasClickAction() and hasText(text))
                .onFirst(),
        )
    }

    /** Type into the text field carrying [tag] (LoginScreensTest shape). */
    private fun typeInto(tag: String, text: String) {
        rule.onNodeWithTag(tag).performScrollTo()
        rule.onAllNodes(
            hasSetTextAction() and
                (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        ).onFirst().performTextInput(text)
        rule.waitForIdle()
    }

    /** The clickable carrying [tag] is enabled exactly when [enabled]. */
    private fun assertTagEnabled(tag: String, enabled: Boolean) {
        rule.onNodeWithTag(tag).performScrollTo()
        val node = rule.onAllNodes(
            hasClickAction() and
                (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        ).onFirst()
        if (enabled) node.assertIsEnabled() else node.assertIsNotEnabled()
    }

    /** Wait (bounded) for [text] to compose, then assert it exists. */
    private fun assertTextShown(text: String, substring: Boolean = false) {
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodesWithText(text, substring = substring)
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "expected text '$text' on screen",
            rule.onAllNodesWithText(text, substring = substring)
                .fetchSemanticsNodes().isNotEmpty(),
        )
    }

    private fun assertBarHidden() {
        rule.onNodeWithTag(KnowlyBottomBarTags.ROOT)
            .assertDoesNotExist()
        for (index in 0..4) {
            rule.onNodeWithTag(KnowlyBottomBarTags.item(index))
                .assertDoesNotExist()
        }
    }

    /** Bar up, exactly [index] selected. */
    private fun assertBarSelected(index: Int) {
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag(KnowlyBottomBarTags.ROOT))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(KnowlyBottomBarTags.ROOT).assertExists()
        for (other in 0..4) {
            if (other == index) {
                rule.onNodeWithTag(KnowlyBottomBarTags.item(other))
                    .assertIsSelected()
            } else {
                rule.onNodeWithTag(KnowlyBottomBarTags.item(other))
                    .assertIsNotSelected()
            }
        }
    }

    private fun setShell(
        settings: FakeSettingsStore,
        repository: FakeRepository = FakeRepository(),
        authGateway: AccountAuthGateway? = null,
    ): FakeRepository {
        val context = InstrumentationRegistry.getInstrumentation()
            .targetContext
        val db = Room.inMemoryDatabaseBuilder(
            context,
            KnowlyDatabase::class.java,
        ).allowMainThreadQueries().build()
        database = db
        rule.setContent {
            KnowlyShell(
                repository = repository,
                settingsStore = settings,
                database = db,
                // Default: blank public config, login fail-closed,
                // and constructing the gateway makes no network
                // request and touches no Keystore key. The
                // live-login test passes a configured gateway over
                // a fake transport instead.
                authGateway = authGateway ?: AccountAuthGateway.create(
                    context = context,
                    projectUrl = "",
                    publishableKey = "",
                ),
                deepLink = null,
                onDeepLinkConsumed = {},
            )
        }
        rule.waitForIdle()
        return repository
    }

    /**
     * A configured gateway (valid public config, ACCOUNT gate open)
     * over a fake transport: the same `forTest` wiring the JVM
     * gateway suite uses. Any real HTTP attempt fails the test.
     */
    private fun configuredGateway(
        transport: FakeAuthTransport,
    ): AccountAuthGateway {
        val keyProvider = object : SessionKeyProvider {
            private val key: SecretKey = KeyGenerator
                .getInstance("AES")
                .apply { init(256) }
                .generateKey()

            override fun key(): SecretKey = key
            override fun destroy() = Unit
        }
        return AccountAuthGateway.forTest(
            config = CloudConfig(
                projectUrl = "https://example.supabase.co",
                publishableKey = "sb_publishable_testkey",
            ),
            transport = transport,
            sessionStore = InMemorySessionStore(
                AesGcmSessionCodec(keyProvider),
            ),
            pendingAuthStore = InMemoryPendingAuthStore(),
            http = object : HttpExecutor {
                override suspend fun execute(
                    request: HttpRequest,
                ): HttpResponse {
                    // Signing in starts the shell social badge
                    // refresh (Track S): its REST reads are served
                    // empty here. Anything else is a real network
                    // attempt and fails loudly.
                    if (request.method == "GET" &&
                        "/rest/v1/" in request.url
                    ) {
                        return HttpResponse(200, "[]")
                    }
                    throw AssertionError(
                        "live-login shell test must make no network " +
                            "request, got ${request.url}",
                    )
                }
            },
        )
    }

    private fun dashboardSettings() = FakeSettingsStore(
        DeviceSettings(
            theme = "light",
            languageTag = "en",
            activeProfile = AppProfile.LOCAL,
            entryChoice = "existing_account",
            onboardingDone = true,
        ),
    )

    @Test
    fun dashboard_realShellComposes_allFiveTabsNavigate() {
        val repository = setShell(dashboardSettings())

        // Home root of the real NavDisplay, empty local library,
        // bar up with Home selected; profile was bootstrapped.
        assertTextShown("Your study desk")
        assertTextShown("No decks yet")
        assertBarSelected(0)
        assertEquals(listOf(AppProfile.LOCAL), repository.ensured)

        // Review root: real ReviewScreen empty state.
        clickTag(KnowlyBottomBarTags.item(1))
        assertTextShown("Daily Review mixes due", substring = true)
        assertBarSelected(1)

        // Library root: real LibraryScreen empty state.
        clickTag(KnowlyBottomBarTags.item(2))
        assertTextShown("Your library is empty")
        assertBarSelected(2)

        // Import root: its own bar item, real ImportExportScreen
        // idle state (nothing staged, picker present-gated, never
        // launched). Preview/confirm dialogs remain gated — see
        // the class doc.
        clickTag(KnowlyBottomBarTags.item(3))
        assertTextShown("No file chosen yet")
        assertTextShown("Choose a file to import")
        assertBarSelected(3)

        // More root: real MoreScreen header + quick access.
        clickTag(KnowlyBottomBarTags.item(4))
        assertTextShown("Quick access")
        assertBarSelected(4)

        // Back Home; re-tapping the current root is a no-op that
        // keeps Home composed and selected.
        clickTag(KnowlyBottomBarTags.item(0))
        assertTextShown("Your study desk")
        assertBarSelected(0)
        clickTag(KnowlyBottomBarTags.item(0))
        assertTextShown("Your study desk")
        assertBarSelected(0)
    }

    @Test
    fun loginFirst_noBar_localAccountOnboards_skipLandsDashboard() {
        val settings = FakeSettingsStore(
            DeviceSettings(
                theme = "light",
                languageTag = "en",
                activeProfile = AppProfile.LOCAL,
                entryChoice = "",
                onboardingDone = false,
            ),
        )
        val repository = setShell(settings)

        // Login page first, owning the window: no bottom bar leaks
        // below it even though Home sits underneath in the stack.
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("login_local_cta"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertBarHidden()

        // Local account: staged previews cancelled, profile
        // bootstrapped, choice persisted, onboarding next.
        clickTag("login_local_cta")
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("onboarding"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertBarHidden()
        assertEquals("local", settings.state.value.entryChoice)
        assertEquals(AppProfile.LOCAL, settings.state.value.activeProfile)
        assertTrue(repository.cancelAllImportsCalls >= 1)
        assertTrue(AppProfile.LOCAL in repository.ensured)

        // Skipping onboarding marks the plan done and lands on the
        // dashboard Home root with the bar up.
        clickTag("ob_secondary") // Skip on the intro step
        assertTextShown("Your study desk")
        assertBarSelected(0)
        assertTrue(settings.state.value.onboardingDone)
    }

    @Test
    fun loginFirst_filipinoDarkPotato_shellComposesLogin() {
        // Filipino login could not be fixture-composed in
        // LoginScreensTest (swapping LocalContext there hides the
        // activity owners); the real shell carries owners across
        // its locale provider, so prove it here, with dark theme
        // and Potato Mode on at the same time. This is composition
        // proof, not a baseline PNG: login stays unreachable in
        // the demo crawl (Exit demo lands on the local dashboard,
        // not login), so its variant frames remain pending.
        val settings = FakeSettingsStore(
            DeviceSettings(
                theme = "dark",
                languageTag = "fil",
                potatoMode = true,
                activeProfile = AppProfile.LOCAL,
                entryChoice = "",
                onboardingDone = false,
            ),
        )
        setShell(settings)

        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("login_local_cta"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("login_hero").assertExists()
        assertTextShown("Panatilihing nagliliyab.")
        assertBarHidden()
    }

    @Test
    fun configuredGateway_loginFormLive_createAccountOnboards() {
        // The Dec 24 failure class: config compiled in, yet the
        // shipped login form stayed disabled. Every other shell
        // test composes the blank-config (fail-closed) gateway and
        // LoginScreensTest composes the screen with gateOpen handed
        // to it — neither proves the shell derives a live form
        // from a configured gateway. This does, over a fake
        // transport (zero network; the HTTP executor fails loudly).
        val transport = FakeAuthTransport(confirmationRequired = false)
        val settings = FakeSettingsStore(
            DeviceSettings(
                theme = "light",
                languageTag = "en",
                activeProfile = AppProfile.LOCAL,
                entryChoice = "",
                onboardingDone = false,
            ),
        )
        val repository = setShell(
            settings,
            authGateway = configuredGateway(transport),
        )

        // Login-first, no bar, and no gated banner: the account
        // form is live in the real shell, not just present.
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("login_email_field"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertBarHidden()
        rule.onNodeWithTag("account_gated_banner").assertDoesNotExist()
        rule.onAllNodes(
            hasSetTextAction() and
                (hasTestTag("login_email_field") or
                    hasAnyAncestor(hasTestTag("login_email_field"))),
        ).onFirst().assertIsEnabled()
        // Live but not submittable until the form validates.
        assertTagEnabled("login_account_cta", enabled = false)

        // Create-account mode through the shell's own wiring:
        // valid credentials enable the CTA, submitting signs up
        // against the fake transport and routes a new account to
        // onboarding (never straight to the dashboard).
        clickTag("login_mode_new")
        typeInto("login_email_field", "new@example.com")
        typeInto("login_password_field", "password-123")
        typeInto("login_confirm_field", "password-123")
        assertTagEnabled("login_account_cta", enabled = true)
        clickTag("login_account_cta")
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("onboarding"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertBarHidden()
        assertEquals("new_account", settings.state.value.entryChoice)
        assertEquals(
            AppProfile.LOCAL,
            settings.state.value.activeProfile,
        )
        assertTrue(!settings.state.value.onboardingDone)
        assertTrue(AppProfile.LOCAL in repository.ensured)
        assertTrue(transport.requestCount >= 1)
    }

    @Test
    fun signedOut_returnsToLogin_noBar() {
        setShell(
            FakeSettingsStore(
                DeviceSettings(
                    theme = "light",
                    languageTag = "en",
                    activeProfile = AppProfile.LOCAL,
                    entryChoice = "signed_out",
                    // Onboarded before signing out: still login-first.
                    onboardingDone = true,
                ),
            ),
        )
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasTestTag("login_local_cta"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertTextShown("Continue with a local account")
        assertBarHidden()
    }

    @Test
    fun upgradePath_noChoiceButOnboarded_dashboardNoLogin() {
        // Installed before the login-first ruling and already
        // onboarded: an upgrade must not throw the user back to a
        // login page (ShellLogic entryDestination, composed here).
        setShell(
            FakeSettingsStore(
                DeviceSettings(
                    theme = "light",
                    languageTag = "en",
                    activeProfile = AppProfile.LOCAL,
                    entryChoice = "",
                    onboardingDone = true,
                ),
            ),
        )
        assertTextShown("Your study desk")
        assertBarSelected(0)
        rule.onAllNodes(hasTestTag("login_local_cta"))
            .fetchSemanticsNodes()
            .also { assertTrue(it.isEmpty()) }
    }

    @Test
    fun existingAccount_notOnboardedOnThisDevice_straightToDashboard() {
        // Existing account = already onboarded elsewhere; the
        // dashboard must not wait for local onboarding.
        setShell(
            FakeSettingsStore(
                DeviceSettings(
                    theme = "light",
                    languageTag = "en",
                    activeProfile = AppProfile.LOCAL,
                    entryChoice = "existing_account",
                    onboardingDone = false,
                ),
            ),
        )
        assertTextShown("Your study desk")
        assertBarSelected(0)
        rule.onAllNodes(hasTestTag("onboarding"))
            .fetchSemanticsNodes()
            .also { assertTrue(it.isEmpty()) }
    }

    @Test
    fun demoDashboard_stripOnHome_importGateNoPickerNoStrip() {
        // Demo entry lands on the dashboard with the shell demo
        // strip on Home only. The Import root shows the demo
        // explanation instead of a picker, so no preview/confirm/
        // replace dialog can ever be staged from the demo — and
        // the Home strip does not leak onto it.
        val repository = setShell(
            FakeSettingsStore(
                DeviceSettings(
                    theme = "light",
                    languageTag = "en",
                    activeProfile = AppProfile.DEMO,
                    entryChoice = "demo",
                    onboardingDone = true,
                ),
            ),
        )
        assertTextShown("Demo profile — sample decks only")
        assertBarSelected(0)
        assertTrue(AppProfile.DEMO in repository.ensured)

        clickTag(KnowlyBottomBarTags.item(3))
        assertTextShown(
            "Import and export are turned off in the demo",
            substring = true,
        )
        assertBarSelected(3)
        rule.onAllNodesWithText("Choose a file to import")
            .fetchSemanticsNodes()
            .also { assertTrue(it.isEmpty()) }
        rule.onAllNodesWithText("Demo profile — sample decks only")
            .fetchSemanticsNodes()
            .also { assertTrue(it.isEmpty()) }
    }

    @Test
    fun settingsLoadFailure_errorSurface_retryRecoversToDashboard() {
        val settings = dashboardSettings().apply { failLoads = true }
        setShell(settings)

        // No wrong-profile/theme first frame: the shell's error
        // surface with a real retry, and no bottom bar.
        assertTextShown("Knowly could not load")
        assertBarHidden()

        settings.failLoads = false
        clickText("Try again")
        assertTextShown("Your study desk")
        assertBarSelected(0)
    }

    @Test
    fun libraryLoadFailure_errorSurface_retryRecoversToDashboard() {
        val repository = FakeRepository().apply { failLibrary = true }
        setShell(dashboardSettings(), repository)

        // Settings loaded (dashboard entry) but the library did
        // not: error surface, never an empty-library flash, no bar.
        assertTextShown("Knowly could not load")
        assertBarHidden()

        repository.failLibrary = false
        clickText("Try again")
        assertTextShown("Your study desk")
        assertTextShown("No decks yet")
        assertBarSelected(0)
    }

    /** In-memory settings double; writes update the observed flow. */
    private class FakeSettingsStore(initial: DeviceSettings) :
        DeviceSettingsStore {
        val state = MutableStateFlow(initial)

        /** When true, collecting settings throws (load failure). */
        @Volatile
        var failLoads: Boolean = false

        override val settings: Flow<DeviceSettings>
            get() = flow {
                if (failLoads) error("settings load failed (test)")
                emitAll(state)
            }

        override suspend fun setTheme(theme: String) =
            state.update { it.copy(theme = theme) }

        override suspend fun setLanguageTag(tag: String) =
            state.update { it.copy(languageTag = tag) }

        override suspend fun setPotatoMode(enabled: Boolean) =
            state.update { it.copy(potatoMode = enabled) }

        override suspend fun setActiveProfile(profile: AppProfile) =
            state.update { it.copy(activeProfile = profile) }

        override suspend fun saveOnboarding(
            goal: String,
            subjects: String,
            level: String,
            dailyMinutes: Int,
            examDate: String,
            preferredMode: String,
            notificationsWanted: Boolean,
        ) = state.update {
            it.copy(
                onboardingDone = true,
                studyGoal = goal,
                subjects = subjects,
                studyLevel = level,
                dailyMinutes = dailyMinutes,
                examDate = examDate,
                preferredMode = preferredMode,
                notificationsWanted = notificationsWanted,
            )
        }

        override suspend fun setOnboardingDone(done: Boolean) =
            state.update { it.copy(onboardingDone = done) }

        override suspend fun setEntryChoice(
            choice: String,
            profile: AppProfile,
            onboardingDone: Boolean?,
        ) = state.update {
            it.copy(
                entryChoice = choice,
                activeProfile = profile,
                onboardingDone = onboardingDone ?: it.onboardingDone,
            )
        }
    }

    /** Empty-library repository double; defaults cover the rest. */
    private class FakeRepository : KnowlyRepository {
        val ensured = mutableListOf<AppProfile>()
        var cancelAllImportsCalls: Int = 0

        /** When true, observing the library throws (load failure). */
        @Volatile
        var failLibrary: Boolean = false

        override fun observeLibrary(
            profile: AppProfile,
        ): Flow<LibraryState> = flow {
            if (failLibrary) error("library load failed (test)")
            emit(
                LibraryState(
                    profile = profile,
                    isDemo = profile == AppProfile.DEMO,
                ),
            )
        }

        override suspend fun ensureProfile(
            profile: AppProfile,
            demoSeedJson: String?,
        ) {
            ensured += profile
        }

        override suspend fun deck(
            profile: AppProfile,
            deckId: String,
        ): Deck? = null

        override fun observeDeck(
            profile: AppProfile,
            deckId: String,
        ): Flow<Deck?> = flowOf(null)

        override suspend fun reviewQueue(
            profile: AppProfile,
            nowMs: Long,
            newCap: Int,
        ): List<ReviewItem> = emptyList()

        override suspend fun search(
            profile: AppProfile,
            query: String,
        ): List<SearchResult> = emptyList()

        override suspend fun previewImport(
            profile: AppProfile,
            fileName: String,
            text: String,
        ): ImportPreview = ImportPreview(
            id = "preview",
            kind = ImportSourceKind.UNKNOWN,
            title = fileName,
            report = ValidationReport(),
        )

        override suspend fun confirmImport(
            previewId: String,
        ): ImportOutcome = ImportOutcome(success = false)

        override suspend fun cancelImport(previewId: String) = Unit

        override suspend fun cancelAllImports() {
            cancelAllImportsCalls++
        }

        override suspend fun exportBackup(
            profile: AppProfile,
        ): ExportPayload? = null

        override suspend fun exportDeck(
            profile: AppProfile,
            deckId: String,
        ): ExportPayload? = null

        override suspend fun commitAnswer(
            profile: AppProfile,
            deckId: String,
            answer: CommittedAnswer,
            updatedSrs: SrsCard?,
            nowMs: Long,
            todayKey: String,
            yesterdayKey: String,
        ): Progress = Progress()

        override suspend fun finishSession(
            profile: AppProfile,
            sessionId: String,
            mode: SessionMode,
            deckId: String?,
            summary: SessionSummary,
            startedAtMs: Long,
            endedAtMs: Long,
        ) = Unit

        override suspend fun setBookmarked(
            profile: AppProfile,
            deckId: String,
            questionId: QuestionId,
            bookmarked: Boolean,
        ) = Unit

        override suspend fun setSuspended(
            profile: AppProfile,
            deckId: String,
            questionId: QuestionId,
            suspended: Boolean,
        ) = Unit
    }
}
