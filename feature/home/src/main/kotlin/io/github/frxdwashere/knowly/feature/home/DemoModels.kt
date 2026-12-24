package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.LabelChipsRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLoadingSpinner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySkeletonCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.designsystem.wash
import io.github.frxdwashere.knowly.core.model.BinderLabel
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
 * One deck row, light form (spacious redesign): no card box — a
 * colour tile, title/subtitle/meta, chevron, and a hairline under
 * the row. The word "Favorite" also rides in the spoken meta, so
 * the star is never the only signal.
 */
@Composable
internal fun DeckSummaryRow(
    deck: DeckSummary,
    onClick: () -> Unit,
    actionLabelRes: Int = R.string.w4_open_deck,
    binderLabels: List<BinderLabel> = emptyList(),
) {
    LightDeckRow(
        title = deck.title,
        subtitle = deck.description?.takeIf { it.isNotBlank() } ?: "",
        meta = stringResource(
            if (deck.favorite) R.string.w5_deck_meta_favorite else R.string.w3l_deck_meta,
            deck.subject.ifBlank { "—" },
            pluralStringResource(
                R.plurals.home_count_cards, deck.cardCount, deck.cardCount,
            ),
            deck.dueCount,
            deck.newCount,
        ),
        onClick = onClick,
        actionLabel = stringResource(actionLabelRes),
        deckColorIndex = deckColorIndexFor(deck.id.value),
        favourite = deck.favorite,
        binderLabels = binderLabels,
        labelIds = deck.labelIds,
    )
}

/**
 * Light list row shared by Library/Review/search: generous vertical
 * padding and a hairline divider instead of a bordered card per deck
 * (the card-per-row stack was the cramped feel). Subtitle caps at
 * two lines at normal text so rows stay scannable; the cap lifts at
 * large text and the full subtitle/meta always ride in the spoken
 * description, so no data is lost. Whole row is the 48dp+ target,
 * with a visible focus outline for keyboard users.
 */
@Composable
internal fun LightDeckRow(
    title: String,
    subtitle: String,
    meta: String,
    onClick: () -> Unit,
    actionLabel: String? = null,
    deckColorIndex: Int? = null,
    favourite: Boolean = false,
    icon: ImageVector = KnowlyIcons.BookOpen,
    modifier: Modifier = Modifier,
    binderLabels: List<BinderLabel> = emptyList(),
    labelIds: List<String> = emptyList(),
) {
    val palette = LocalKnowlyPalette.current
    var focused by remember { mutableStateOf(false) }
    val description = listOfNotNull(
        actionLabel?.takeIf { it.isNotBlank() },
        title,
        subtitle.takeIf { it.isNotBlank() },
        meta.takeIf { it.isNotBlank() },
    ).joinToString(". ")
    val deckColor = deckColorIndex?.let { palette.deckColor(it) }
        ?: palette.primary
    val subtitleCap = if (LocalDensity.current.fontScale > 1.3f) {
        Int.MAX_VALUE
    } else {
        2
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = KnowlyMinTarget)
                .clip(RoundedCornerShape(KnowlyRadius.Md))
                .border(
                    width = if (focused) {
                        KnowlyBorder.Focus
                    } else {
                        KnowlyBorder.Hairline
                    },
                    color = if (focused) palette.primary else Color.Transparent,
                    shape = RoundedCornerShape(KnowlyRadius.Md),
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = palette.primary),
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(vertical = KnowlySpacing.Md)
                .semantics(mergeDescendants = true) {
                    contentDescription = description
                },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .background(
                        deckColor.wash(
                            if (palette.isDark) {
                                palette.background
                            } else {
                                palette.surface
                            },
                            0.12f,
                        ),
                        RoundedCornerShape(KnowlyRadius.IconTile),
                    ),
            ) {
                KnowlyIcon(icon = icon, tint = deckColor)
            }
            Spacer(Modifier.width(KnowlySpacing.Md))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.foreground,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (favourite) {
                        Spacer(Modifier.width(KnowlySpacing.Xs))
                        KnowlyIcon(
                            icon = KnowlyIcons.Star,
                            tint = palette.primary,
                        )
                    }
                }
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(KnowlySpacing.Xxs))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.mutedForeground,
                        maxLines = subtitleCap,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (meta.isNotBlank()) {
                    Spacer(Modifier.height(KnowlySpacing.Xxs))
                    Text(
                        text = meta,
                        style = KnowlyTextStyles.Meta,
                        color = palette.mutedForeground,
                    )
                }
                // Web LabelChips under the deck meta; names ride
                // the row's merged spoken description too.
                if (labelIds.isNotEmpty() && binderLabels.isNotEmpty()) {
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    LabelChipsRow(
                        labels = binderLabels,
                        labelIds = labelIds,
                    )
                }
            }
            Spacer(Modifier.width(KnowlySpacing.Sm))
            KnowlyIcon(
                icon = KnowlyIcons.ChevronRight,
                tint = palette.mutedForeground,
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(KnowlyBorder.Hairline)
                .background(palette.border),
        )
    }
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
