package io.github.frxdwashere.knowly

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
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
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.data.library.DeviceSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Onboarding screenshot hooks + flow proof: intro panels ->
 * six questions (Continue locked until answered) -> plan summary
 * -> finish. Runs after a new/local login choice; the shell owns
 * that routing (ShellLogicTest), this pins the screen's side.
 */
class OnboardingScreensTest {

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
        // Size alone passes a blank/single-colour render (the exact
        // failure this helper is named for). Sample a grid and
        // require several distinct colours: background, text and
        // controls/art can never collapse to one flat fill.
        val bitmap = image.asAndroidBitmap()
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
            "capture looks blank: only ${colors.size} distinct " +
                "sampled colour(s)",
            colors.size >= 4,
        )
    }

    private fun clickTag(tag: String) {
        runCatching { rule.onNodeWithTag(tag).performScrollTo() }
        clickNode(
            rule.onAllNodes(
                hasClickAction() and
                    (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
            ).onFirst(),
        )
    }

    @Test
    fun introPanels_nextThrough_captures() {
        rule.setContent {
            KnowlyTheme {
                OnboardingScreen(
                    initial = DeviceSettings(),
                    onSkip = {},
                    onFinish = {},
                )
            }
        }
        rule.onNodeWithTag("ob_intro_art").assertExists()
        // Skip/Next stay pinned in the intro footer.
        rule.onNodeWithTag("ob_footer").assertExists()
        rule.onNodeWithText("Study anything.").assertExists()
        captureNonBlank()
        clickTag("ob_primary")
        rule.onNodeWithText("Remember it with review.").assertExists()
        captureNonBlank()
        clickTag("ob_primary")
        rule.onNodeWithText("Create and forge your own.").assertExists()
        captureNonBlank()
    }

    @Test
    fun questionnaire_continueLockedUntilAnswered_finishFires() {
        var finished: OnboardingAnswers? = null
        rule.setContent {
            KnowlyTheme {
                OnboardingScreen(
                    initial = DeviceSettings(),
                    onSkip = {},
                    onFinish = { finished = it },
                )
            }
        }
        repeat(3) { clickTag("ob_primary") }
        // Step 1 of 6: progress + hero + locked Continue.
        rule.onNodeWithTag("ob_progress").assertExists()
        rule.onNodeWithTag("ob_hero").assertExists()
        rule.onNodeWithText("What are you studying for?").assertExists()
        rule.onAllNodes(
            hasClickAction() and
                (hasTestTag("ob_primary") or
                    hasAnyAncestor(hasTestTag("ob_primary"))),
        ).onFirst().assertIsNotEnabled()
        captureNonBlank()

        clickTag("ob_option_exams")
        clickTag("ob_primary")
        clickTag("ob_option_math")
        clickTag("ob_option_science")
        clickTag("ob_primary")
        clickTag("ob_option_some")
        clickTag("ob_primary")
        // Minutes step also carries the optional exam-date field,
        // above the pinned Continue footer.
        rule.onNodeWithTag("ob_exam_date").performScrollTo()
            .assertExists()
        rule.onNodeWithTag("ob_footer").assertExists()
        clickTag("ob_option_15")
        clickTag("ob_primary")
        clickTag("ob_option_review")
        clickTag("ob_primary")
        // Reminders step is pre-answered (No), Continue is live.
        clickTag("ob_option_yes")
        clickTag("ob_primary")
        // Summary rows, then Start studying.
        rule.onNodeWithText("Your study plan").assertExists()
        rule.onNodeWithText("Exams").assertExists()
        captureNonBlank()
        clickTag("ob_primary")
        assertEquals(
            OnboardingAnswers(
                goal = "exams",
                subjects = "math,science",
                level = "some",
                dailyMinutes = 15,
                examDate = "",
                preferredMode = "review",
                notificationsWanted = true,
            ),
            finished,
        )
    }

    /** The pinned Continue/Start button's merged clickable node. */
    private fun primaryButton() = rule.onAllNodes(
        hasClickAction() and
            (hasTestTag("ob_primary") or
                hasAnyAncestor(hasTestTag("ob_primary"))),
    ).onFirst()

    @Test
    fun prefilledPlanEdit_continueLiveThroughout_finishReturnsSameAnswers() {
        // Plan editing from Settings re-opens onboarding with the
        // saved answers: no step may re-lock Continue, and finishing
        // untouched returns the plan exactly as stored (exam date
        // trimmed).
        var finished: OnboardingAnswers? = null
        rule.setContent {
            KnowlyTheme {
                OnboardingScreen(
                    initial = DeviceSettings(
                        onboardingDone = true,
                        studyGoal = "daily",
                        subjects = "english,filipino",
                        studyLevel = "confident",
                        dailyMinutes = 30,
                        examDate = " 2027-03-15 ",
                        preferredMode = "courses",
                        notificationsWanted = false,
                    ),
                    onSkip = {},
                    onFinish = { finished = it },
                )
            }
        }
        repeat(3) { clickTag("ob_primary") }
        // Six questionnaire steps, Continue live at each one.
        repeat(6) {
            primaryButton().assertIsEnabled()
            clickTag("ob_primary")
        }
        rule.onNodeWithText("Your study plan").assertExists()
        primaryButton().assertIsEnabled()
        clickTag("ob_primary")
        assertEquals(
            OnboardingAnswers(
                goal = "daily",
                subjects = "english,filipino",
                level = "confident",
                dailyMinutes = 30,
                examDate = "2027-03-15",
                preferredMode = "courses",
                notificationsWanted = false,
            ),
            finished,
        )
    }

    @Test
    fun subjectsDeselectLast_relocksContinue_backKeepsAnswer() {
        rule.setContent {
            KnowlyTheme {
                OnboardingScreen(
                    initial = DeviceSettings(),
                    onSkip = {},
                    onFinish = {},
                )
            }
        }
        repeat(3) { clickTag("ob_primary") }
        clickTag("ob_option_exams")
        clickTag("ob_primary")
        // Subjects is multi-select: picking then unpicking the only
        // subject must re-lock Continue, not leave it live on an
        // empty answer.
        rule.onNodeWithText("Which subjects?").assertExists()
        primaryButton().assertIsNotEnabled()
        clickTag("ob_option_math")
        primaryButton().assertIsEnabled()
        clickTag("ob_option_math")
        primaryButton().assertIsNotEnabled()
        clickTag("ob_option_science")
        primaryButton().assertIsEnabled()
        clickTag("ob_primary")
        rule.onNodeWithText("Where are you starting from?")
            .assertExists()
        // Back returns to subjects with the answer kept: Continue
        // is still live and re-advancing lands on the level step.
        clickTag("ob_secondary") // Back
        rule.onNodeWithText("Which subjects?").assertExists()
        primaryButton().assertIsEnabled()
        clickTag("ob_primary")
        rule.onNodeWithText("Where are you starting from?")
            .assertExists()
    }

    @Test
    fun skipFromIntroAndQuestion_fires_darkPotatoCaptures() {
        var skips = 0
        rule.setContent {
            KnowlyTheme(darkTheme = true, potato = true) {
                OnboardingScreen(
                    initial = DeviceSettings(),
                    onSkip = { skips++ },
                    onFinish = {},
                )
            }
        }
        captureNonBlank()
        clickTag("ob_secondary") // Skip on intro
        assertEquals(1, skips)
        repeat(3) { clickTag("ob_primary") }
        captureNonBlank()
        clickTag("ob_skip")
        assertEquals(2, skips)
    }
}
