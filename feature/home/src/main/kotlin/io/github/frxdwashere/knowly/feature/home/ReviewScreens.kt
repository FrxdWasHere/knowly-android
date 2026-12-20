package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.feature.home.library.decksWithWork
import io.github.frxdwashere.knowly.feature.home.library.reviewSummary

/**
 * Review: the Daily Review summary (due cards uncapped, new cards capped
 * per day — explained in plain words), the mixed-review start, and a
 * per-deck review list for decks that actually have work waiting.
 */
@Composable
fun ReviewScreen(
    state: LibraryState,
    onStartReview: () -> Unit,
    onStartDeck: (String) -> Unit,
) {
    val summary = reviewSummary(state)
    val workDecks = decksWithWork(state.decks)
    ScreenScaffold(title = stringResource(R.string.review_title)) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
                    )
                }
            } else {
                item {
                    KnowlyCard {
                        KnowlySectionHeader(
                            stringResource(R.string.w3l_review_summary_title),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                R.string.w3l_review_due_uncapped,
                                summary.due,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(Modifier.height(8.dp))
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
                        Spacer(Modifier.height(8.dp))
                        BodyText(
                            stringResource(R.string.w3l_review_total, summary.total),
                        )
                        Spacer(Modifier.height(16.dp))
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.home_start_review),
                            onClick = onStartReview,
                        )
                    }
                }
                if (workDecks.isNotEmpty()) {
                    item {
                        KnowlySectionHeader(stringResource(R.string.review_by_deck))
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
        }
    }
}
