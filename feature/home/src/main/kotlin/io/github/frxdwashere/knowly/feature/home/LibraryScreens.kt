package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDeckRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.model.QuestionType

/** Library: live search over the demo decks, then the deck list. */
@Composable
fun LibraryScreen(
    decks: List<DemoDeck>,
    demoExited: Boolean,
    onOpenDeck: (String) -> Unit,
    onReenterDemo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenScaffold(title = stringResource(R.string.library_title), modifier = modifier) {
        if (demoExited) {
            DemoExitedCard(onReenterDemo)
            return@ScreenScaffold
        }
        var query by rememberSaveable { mutableStateOf("") }
        val results = filterDecks(decks, query)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.library_search_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.library_results, results.size),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        if (results.isEmpty()) {
            KnowlyCard {
                Text(
                    text = stringResource(
                        if (decks.isEmpty()) {
                            R.string.library_empty_title
                        } else {
                            R.string.library_no_results_title
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        if (decks.isEmpty()) {
                            R.string.library_empty_body
                        } else {
                            R.string.library_no_results_body
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(results, key = { it.id }) { deck ->
                    KnowlyDeckRow(
                        title = deck.title,
                        subtitle = deck.description,
                        meta = stringResource(
                            R.string.deck_meta,
                            deck.subject,
                            deck.questionCount,
                        ),
                        onClick = { onOpenDeck(deck.id) },
                    )
                }
            }
        }
    }
}

/** Deck detail: metadata, study entry point, and the full question list. */
@Composable
fun DeckDetailScreen(
    deck: DemoDeck?,
    onBack: () -> Unit,
    onStudy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenScaffold(
        title = deck?.title ?: stringResource(R.string.detail_not_found_title),
        modifier = modifier,
    ) {
        if (deck == null) {
            KnowlyCard {
                Text(
                    text = stringResource(R.string.detail_not_found_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                KnowlySecondaryButton(
                    text = stringResource(R.string.detail_back),
                    onClick = onBack,
                )
            }
            return@ScreenScaffold
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                KnowlyCard {
                    Text(
                        text = stringResource(
                            R.string.deck_meta,
                            deck.subject,
                            deck.questionCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(text = deck.description, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(16.dp))
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.detail_study),
                        onClick = { onStudy(deck.id) },
                    )
                    Spacer(Modifier.height(12.dp))
                    KnowlySecondaryButton(
                        text = stringResource(R.string.detail_back),
                        onClick = onBack,
                    )
                }
            }
            item { KnowlySectionHeader(stringResource(R.string.detail_questions_header)) }
            items(deck.questions, key = { it.id }) { question ->
                KnowlyCard {
                    Text(text = question.prompt, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = questionTypeLabel(question.type),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (question.concept.isNotBlank()) {
                        Text(
                            text = stringResource(R.string.study_concept, question.concept),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun questionTypeLabel(type: QuestionType?): String = stringResource(
    when (type) {
        QuestionType.MULTIPLE_CHOICE -> R.string.type_multiple_choice
        QuestionType.MULTIPLE_SELECT -> R.string.type_multiple_select
        QuestionType.TRUE_FALSE -> R.string.type_true_false
        QuestionType.FILL_BLANK -> R.string.type_fill_blank
        QuestionType.SHORT_ANSWER -> R.string.type_short_answer
        QuestionType.FLASHCARD -> R.string.type_flashcard
        QuestionType.MATCHING -> R.string.type_matching
        QuestionType.ORDERING -> R.string.type_ordering
        QuestionType.WORD_BANK -> R.string.type_word_bank
        null -> R.string.type_unknown
    },
)
