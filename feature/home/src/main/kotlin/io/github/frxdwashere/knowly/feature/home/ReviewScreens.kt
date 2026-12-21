package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyKpi
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.feature.home.library.decksWithWork
import io.github.frxdwashere.knowly.feature.home.library.reviewSummary

/**
 * Review: due/new/total KPI figures and the mixed-review start first
 * (never below the demo strip or Explore), the plain-words cap
 * explanation under the button, then a per-deck review list for decks
 * that actually have work waiting, Explore last. Caught-up is a
 * dashed empty state, not a content card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewScreen(
    state: LibraryState,
    onStartReview: () -> Unit,
    onStartDeck: (String) -> Unit,
    onOpenFeature: (String) -> Unit = {},
) {
    val summary = reviewSummary(state)
    val workDecks = decksWithWork(state.decks)
    val palette = LocalKnowlyPalette.current
    ScreenScaffold(
        title = stringResource(R.string.review_title),
        eyebrow = stringResource(R.string.w5_review_eyebrow),
        description = stringResource(R.string.review_body),
    ) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            contentPadding = PaddingValues(bottom = KnowlySpacing.Xl),
        ) {
            if (state.isDemo) {
                item { DemoBanner() }
            }
            if (!summary.hasWork) {
                item {
                    EmptyStateCard(
                        title = stringResource(R.string.w3l_review_empty_title),
                        body = stringResource(
                            when {
                                state.isDemo -> R.string.w4_review_empty_demo_body
                                state.isEmpty -> R.string.w3l_review_empty_body
                                else -> R.string.w3l_review_caught_up_body
                            },
                        ),
                        icon = KnowlyIcons.Trophy,
                    )
                }
            } else {
                item {
                    KnowlyCard(contentPadding = PaddingValues(KnowlySpacing.Md)) {
                        KnowlySectionHeader(
                            stringResource(R.string.w3l_review_summary_title),
                            eyebrow = stringResource(R.string.w5_review_eyebrow),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg),
                            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            KnowlyKpi(
                                value = summary.due.toString(),
                                label = stringResource(R.string.w5_due_label),
                                valueColor = palette.primary,
                                icon = KnowlyIcons.RotateCcw,
                            )
                            KnowlyKpi(
                                value = summary.newIncluded.toString(),
                                label = stringResource(R.string.w5_new_label),
                                icon = KnowlyIcons.Sparkles,
                            )
                            KnowlyKpi(
                                value = summary.total.toString(),
                                label = stringResource(R.string.w5_total_label),
                                icon = KnowlyIcons.ListChecks,
                            )
                        }
                        Spacer(Modifier.height(KnowlySpacing.Sm))
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.home_start_review),
                            onClick = onStartReview,
                            leadingIcon = KnowlyIcons.Play,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Sm))
                        BodyText(
                            stringResource(
                                R.string.w3l_review_due_uncapped,
                                summary.due,
                            ),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        BodyText(
                            if (summary.newCapped) {
                                stringResource(
                                    R.string.w3l_review_new_capped,
                                    summary.newIncluded,
                                    summary.newAvailable,
                                    summary.newCap,
                                )
                            } else {
                                stringResource(
                                    R.string.w3l_review_new_all,
                                    summary.newIncluded,
                                    summary.newCap,
                                )
                            },
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        BodyText(
                            stringResource(R.string.w3l_review_total, summary.total),
                        )
                    }
                }
                if (workDecks.isNotEmpty()) {
                    item {
                        KnowlySectionHeader(
                            stringResource(R.string.review_by_deck),
                            modifier = Modifier.padding(top = KnowlySpacing.Xs),
                        )
                    }
                    items(workDecks, key = { it.id.value }) { deck ->
                        DeckSummaryRow(
                            deck = deck,
                            onClick = { onStartDeck(deck.id.value) },
                            actionLabelRes = R.string.w4_start_review_deck,
                        )
                    }
                }
            }
            item {
                FeatureEntriesCard(
                    routes = listOf(FeatureRoute.STUDY, FeatureRoute.READER),
                    onOpenFeature = onOpenFeature,
                )
            }
        }
    }
}
