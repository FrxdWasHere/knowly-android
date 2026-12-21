package io.github.frxdwashere.knowly

import androidx.compose.ui.test.ExperimentalTestApi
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

    @OptIn(ExperimentalTestApi::class)
    private fun captureNonBlank() {
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    private fun clickTag(tag: String) {
        runCatching { rule.onNodeWithTag(tag).performScrollTo() }
        rule.onAllNodes(
            hasClickAction() and
                (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        ).onFirst().performClick()
        rule.waitForIdle()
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
