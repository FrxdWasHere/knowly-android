package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyColors
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDeckRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.PaperSurface
import io.github.frxdwashere.knowly.core.model.QuestionType

/** Review root: mixed Daily Review entry point plus per-deck sessions. */
@Composable
fun ReviewScreen(
    decks: List<DemoDeck>,
    demoExited: Boolean,
    onStartMixed: () -> Unit,
    onStartDeck: (String) -> Unit,
    onReenterDemo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenScaffold(title = stringResource(R.string.review_title), modifier = modifier) {
        if (demoExited) {
            DemoExitedCard(onReenterDemo)
            return@ScreenScaffold
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                KnowlyCard {
                    Text(
                        text = stringResource(
                            R.string.review_due,
                            decks.sumOf { it.questionCount },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.review_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.home_start_review),
                        onClick = onStartMixed,
                    )
                }
            }
            item { KnowlySectionHeader(stringResource(R.string.review_by_deck)) }
            items(decks, key = { it.id }) { deck ->
                KnowlyDeckRow(
                    title = deck.title,
                    subtitle = deck.description,
                    meta = stringResource(R.string.deck_meta, deck.subject, deck.questionCount),
                    onClick = { onStartDeck(deck.id) },
                )
            }
        }
    }
}

/**
 * A working study session over demo questions. Multiple-choice and
 * true/false grade on tap, multiple-select on an explicit check, and
 * flashcard plus every other type reveal-then-self-grade — no type can
 * crash or dead-end the session. Options use the seeded shuffle.
 */
@Composable
fun StudyScreen(
    title: String,
    questions: List<DemoQuestion>,
    seed: Int,
    shuffleQuestions: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var session by remember(title, questions, seed, shuffleQuestions) {
        mutableStateOf(DemoSessionState.start(questions, seed, shuffleQuestions))
    }
    ScreenScaffold(title = title, modifier = modifier) {
        val current = session.current
        when {
            questions.isEmpty() -> {
                KnowlyCard {
                    Text(
                        text = stringResource(R.string.study_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.study_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    KnowlySecondaryButton(
                        text = stringResource(R.string.study_back),
                        onClick = onBack,
                    )
                }
            }
            session.finished || current == null -> {
                KnowlyCard {
                    Text(
                        text = stringResource(R.string.study_complete_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.study_score,
                            session.correct,
                            session.total,
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.height(16.dp))
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.study_again),
                        onClick = {
                            session = DemoSessionState.start(questions, seed, shuffleQuestions)
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    KnowlySecondaryButton(
                        text = stringResource(R.string.study_back),
                        onClick = onBack,
                    )
                }
            }
            else -> {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = stringResource(
                            R.string.study_question_of,
                            session.index + 1,
                            session.total,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { session.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(16.dp))
                    // The question sits on paper: always light, even in dark chrome.
                    PaperSurface(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text(
                                text = questionTypeLabel(current.type),
                                style = MaterialTheme.typography.labelMedium,
                                color = KnowlyColors.PaperSheetForeground,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = current.prompt,
                                style = MaterialTheme.typography.titleLarge,
                                color = KnowlyColors.PaperSheetForeground,
                                modifier = Modifier.semantics { heading() },
                            )
                            if (current.concept.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = stringResource(
                                        R.string.study_concept,
                                        current.concept,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = KnowlyColors.PaperSheetForeground,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    QuestionControls(
                        question = current,
                        session = session,
                        onSessionChange = { session = it },
                    )
                    if (session.graded) {
                        Spacer(Modifier.height(16.dp))
                        FeedbackCard(question = current, correct = session.lastCorrect == true)
                        Spacer(Modifier.height(16.dp))
                        KnowlyPrimaryButton(
                            text = stringResource(
                                if (session.index >= session.total - 1) {
                                    R.string.study_finish
                                } else {
                                    R.string.study_next
                                },
                            ),
                            onClick = { session = session.next() },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    KnowlySecondaryButton(
                        text = stringResource(R.string.study_back),
                        onClick = onBack,
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun QuestionControls(
    question: DemoQuestion,
    session: DemoSessionState,
    onSessionChange: (DemoSessionState) -> Unit,
) {
    when (question.type) {
        QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                presentedOptions(question, session.seed).forEach { option ->
                    KnowlyOptionRow(
                        text = optionLabel(question, option),
                        selected = option in session.selected,
                        enabled = !session.graded,
                        onClick = { onSessionChange(session.choose(option)) },
                    )
                }
            }
        }
        QuestionType.MULTIPLE_SELECT -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.study_select_all),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                presentedOptions(question, session.seed).forEach { option ->
                    KnowlyOptionRow(
                        text = option,
                        selected = option in session.selected,
                        enabled = !session.graded,
                        checkbox = true,
                        onClick = { onSessionChange(session.choose(option)) },
                    )
                }
                if (!session.graded) {
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.study_check),
                        enabled = session.selected.isNotEmpty(),
                        onClick = { onSessionChange(session.checkMultipleSelect()) },
                    )
                }
            }
        }
        else -> {
            // Flashcard and every generic type: reveal, then self-grade.
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!session.revealed) {
                    Text(
                        text = stringResource(R.string.study_generic_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.study_show_answer),
                        onClick = { onSessionChange(session.reveal()) },
                    )
                } else {
                    KnowlyCard {
                        Text(
                            text = stringResource(R.string.study_answer_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = displayAnswer(question),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        question.details.forEach { detail ->
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!session.graded) {
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.study_knew_it),
                            onClick = { onSessionChange(session.selfGrade(true)) },
                        )
                        KnowlySecondaryButton(
                            text = stringResource(R.string.study_still_learning),
                            onClick = { onSessionChange(session.selfGrade(false)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedbackCard(question: DemoQuestion, correct: Boolean) {
    KnowlyCard {
        // Word + glyph carry the result; colour is never the only signal.
        Text(
            text = (if (correct) "✓ " else "✕ ") + stringResource(
                if (correct) R.string.study_correct else R.string.study_incorrect,
            ),
            style = MaterialTheme.typography.titleMedium,
            color = if (correct) {
                MaterialTheme.colorScheme.secondary
            } else {
                MaterialTheme.colorScheme.primary
            },
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.study_correct_answer, displayAnswer(question)),
            style = MaterialTheme.typography.bodyLarge,
        )
        question.whyCorrect?.takeIf { it.isNotBlank() }?.let { why ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = why,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun optionLabel(question: DemoQuestion, option: String): String =
    if (question.type == QuestionType.TRUE_FALSE) {
        when (option.lowercase()) {
            "true" -> stringResource(R.string.study_true)
            "false" -> stringResource(R.string.study_false)
            else -> option
        }
    } else {
        option
    }

/** Human-readable correct answer for feedback (stored values stay untouched). */
@Composable
private fun displayAnswer(question: DemoQuestion): String = when (question.type) {
    QuestionType.TRUE_FALSE -> optionLabel(question, question.answer)
    QuestionType.MULTIPLE_SELECT ->
        question.correctOptions.joinToString(separator = ", ").ifBlank { question.answer }
    else -> question.answer
}
