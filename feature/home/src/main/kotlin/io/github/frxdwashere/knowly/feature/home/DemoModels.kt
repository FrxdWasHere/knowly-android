package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDeckRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.data.library.DeckSummary

/**
 * Shared UI helpers for the repository-fed home/library/review/more
 * screens. (The demo-fed models that used to live here are gone: screens
 * now render [io.github.frxdwashere.knowly.data.library.LibraryState]
 * and friends from the frozen repository contract.)
 */

/** One deck row: subject, card/due/new counts, favourite as text (★ + word). */
@Composable
internal fun DeckSummaryRow(
    deck: DeckSummary,
    onClick: () -> Unit,
    actionLabelRes: Int = R.string.w4_open_deck,
) {
    KnowlyDeckRow(
        title = deck.title,
        subtitle = deck.description?.takeIf { it.isNotBlank() } ?: "",
        meta = stringResource(
            if (deck.favorite) R.string.w3l_deck_meta_favorite else R.string.w3l_deck_meta,
            deck.subject.ifBlank { "—" },
            deck.cardCount,
            deck.dueCount,
            deck.newCount,
        ),
        onClick = onClick,
        actionLabel = stringResource(actionLabelRes),
    )
}

/** Honest empty state; the action, when present, is a real one. */
@Composable
internal fun EmptyStateCard(
    title: String,
    body: String,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    KnowlyCard {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        BodyText(body)
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            KnowlyPrimaryButton(text = actionText, onClick = onAction)
        }
    }
}

/** Loading row with a spoken label, never a bare spinner. */
@Composable
internal fun LoadingCard(label: String) {
    KnowlyCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.semantics(mergeDescendants = true) {
                contentDescription = label
            },
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
internal fun BodyText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

internal fun questionTypeLabelRes(type: QuestionType): Int = when (type) {
    QuestionType.MULTIPLE_CHOICE -> R.string.type_multiple_choice
    QuestionType.MULTIPLE_SELECT -> R.string.type_multiple_select
    QuestionType.TRUE_FALSE -> R.string.type_true_false
    QuestionType.FILL_BLANK -> R.string.type_fill_blank
    QuestionType.SHORT_ANSWER -> R.string.type_short_answer
    QuestionType.FLASHCARD -> R.string.type_flashcard
    QuestionType.MATCHING -> R.string.type_matching
    QuestionType.ORDERING -> R.string.type_ordering
    QuestionType.WORD_BANK -> R.string.type_word_bank
}

/**
 * Demo label shown on every demo surface (Wave 4 H9): Review, Library,
 * deck detail, study, and import/export all carry it, so sample content
 * is never mistaken for the user's own library. Word + glyph, never
 * colour alone; announced as a heading with its explanation.
 */
@Composable
internal fun DemoBanner(modifier: Modifier = Modifier) {
    KnowlyCard(modifier = modifier) {
        Text(
            text = "◆ " + stringResource(R.string.w4_demo_label),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(4.dp))
        BodyText(stringResource(R.string.w4_demo_banner_body))
    }
}

/** Load failure with a real retry; never a crash or infinite spinner (H13). */
@Composable
internal fun ErrorCard(
    title: String,
    body: String,
    retryText: String,
    onRetry: () -> Unit,
) {
    KnowlyCard(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(
            text = "✕ $title",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        BodyText(body)
        Spacer(Modifier.height(16.dp))
        KnowlyPrimaryButton(text = retryText, onClick = onRetry)
    }
}
