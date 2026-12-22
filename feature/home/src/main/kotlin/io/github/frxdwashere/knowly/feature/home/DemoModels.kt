package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDeckRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLoadingSpinner
import io.github.frxdwashere.knowly.core.designsystem.KnowlySkeletonCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.data.library.DeckSummary

/**
 * Shared Bound Edition UI helpers for the repository-fed
 * home/library/review/more screens. Screens render
 * [io.github.frxdwashere.knowly.data.library.LibraryState] and friends
 * from the frozen repository contract; every surface here is a design
 * system component (no glyph icons, no raw Material widgets).
 */

/**
 * Stable deck identity colour slot (0–5) from the deck id, so a deck
 * keeps its colour across Home/Library/Review and across visits.
 */
internal fun deckColorIndexFor(deckId: String): Int =
    Math.floorMod(deckId.hashCode(), 6)

/**
 * One deck row: deck-colour tile, subject, card/due/new counts, and a
 * coral star when favourite. The word "Favorite" also rides in the
 * spoken meta, so the star is never the only signal.
 */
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
            if (deck.favorite) R.string.w5_deck_meta_favorite else R.string.w3l_deck_meta,
            deck.subject.ifBlank { "—" },
            deck.cardCount,
            deck.dueCount,
            deck.newCount,
        ),
        onClick = onClick,
        actionLabel = stringResource(actionLabelRes),
        deckColorIndex = deckColorIndexFor(deck.id.value),
        favourite = deck.favorite,
    )
}

/** Honest empty state: dashed sheet, icon tile, real action or none. */
@Composable
internal fun EmptyStateCard(
    title: String,
    body: String,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    icon: ImageVector = KnowlyIcons.Inbox,
) {
    KnowlyEmptyState(
        title = title,
        body = body,
        icon = icon,
        actionText = actionText,
        onAction = onAction,
    )
}

/**
 * Loading state that preserves layout: skeleton sheet plus a spoken,
 * visible label with the ring spinner. Never a bare spinner, never a
 * layout jump when content lands.
 */
@Composable
internal fun LoadingCard(label: String) {
    Column(
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = label
            liveRegion = LiveRegionMode.Polite
        },
    ) {
        KnowlySkeletonCard()
        Row(verticalAlignment = Alignment.CenterVertically) {
            KnowlyLoadingSpinner()
            Spacer(Modifier.width(KnowlySpacing.Md))
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
internal fun BodyText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = LocalKnowlyPalette.current.mutedForeground,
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
 * is never mistaken for the user's own library. Status banner with a
 * Lucide flask icon and words; never colour or glyph alone.
 */
@Composable
internal fun DemoBanner(modifier: Modifier = Modifier) {
    val title = stringResource(R.string.w4_demo_label)
    val body = stringResource(R.string.w4_demo_banner_body)
    // One-line visual strip: the label itself says "sample decks
    // only", and the full separation/import-export explanation stays
    // in the spoken description instead of pushing the screen's
    // primary action below the fold on every demo surface.
    KnowlyBanner(
        title = title,
        status = KnowlyStatus.Info,
        icon = KnowlyIcons.FlaskConical,
        compact = true,
        modifier = modifier.clearAndSetSemantics {
            contentDescription = "$title. $body"
        },
    )
}

/** Load failure with a real retry; never a crash or infinite spinner (H13). */
@Composable
internal fun ErrorCard(
    title: String,
    body: String,
    retryText: String,
    onRetry: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        KnowlyBanner(
            title = title,
            body = body,
            status = KnowlyStatus.Destructive,
            icon = KnowlyIcons.CircleX,
            actionText = retryText,
            onAction = onRetry,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}
