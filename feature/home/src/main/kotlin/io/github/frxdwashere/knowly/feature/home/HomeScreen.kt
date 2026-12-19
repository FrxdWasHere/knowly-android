package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.domain.levelFromXp
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.feature.home.library.continueDecks
import io.github.frxdwashere.knowly.feature.home.library.reviewSummary

@Composable
internal fun ScreenScaffold(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

/**
 * Home, fed by the repository [LibraryState]: greeting + profile banner
 * (demo always labelled, with exit/re-enter), due + new counts, XP /
 * streak / level, continue-studying decks, and an import call to action
 * when the library is empty.
 */
@Composable
fun HomeScreen(
    state: LibraryState,
    onStartReview: () -> Unit,
    onOpenDeck: (String) -> Unit,
    onImportExport: () -> Unit,
    onExitDemo: () -> Unit,
    onReenterDemo: () -> Unit,
) {
    val summary = reviewSummary(state)
    ScreenScaffold(title = stringResource(R.string.home_title)) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Text(
                    text = stringResource(
                        if (state.isDemo) {
                            R.string.w3l_home_greeting_demo
                        } else {
                            R.string.w3l_home_greeting
                        },
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
            }
            item {
                KnowlyCard {
                    KnowlySectionHeader(
                        stringResource(
                            if (state.isDemo) {
                                R.string.demo_banner_title
                            } else {
                                R.string.w3l_profile_local_title
                            },
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    BodyText(
                        stringResource(
                            if (state.isDemo) {
                                R.string.demo_banner_body
                            } else {
                                R.string.w3l_profile_local_body
                            },
                        ),
                    )
                    Spacer(Modifier.height(16.dp))
                    if (state.isDemo) {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3l_profile_demo_exit),
                            onClick = onExitDemo,
                        )
                    } else {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3l_profile_demo_reenter),
                            onClick = onReenterDemo,
                        )
                    }
                }
            }
            if (state.isEmpty) {
                item {
                    EmptyStateCard(
                        title = stringResource(R.string.home_empty_title),
                        body = stringResource(R.string.home_empty_body),
                        actionText = stringResource(R.string.w3l_import_cta),
                        onAction = onImportExport,
                    )
                }
            } else {
                item {
                    KnowlyCard {
                        KnowlySectionHeader(stringResource(R.string.home_due_title))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = when {
                                summary.due > 0 && summary.newAvailable > 0 ->
                                    stringResource(
                                        R.string.w3l_due_new_body,
                                        summary.due,
                                        summary.newAvailable,
                                    )
                                summary.due > 0 ->
                                    stringResource(R.string.w3l_due_only_body, summary.due)
                                summary.newAvailable > 0 ->
                                    stringResource(
                                        R.string.w3l_new_only_body,
                                        summary.newAvailable,
                                    )
                                else -> stringResource(R.string.w3l_nothing_due_body)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (summary.hasWork) {
                            Spacer(Modifier.height(16.dp))
                            KnowlyPrimaryButton(
                                text = stringResource(R.string.home_start_review),
                                onClick = onStartReview,
                            )
                        }
                    }
                }
                item { KnowlySectionHeader(stringResource(R.string.home_continue)) }
                items(continueDecks(state.decks), key = { it.id.value }) { deck ->
                    DeckSummaryRow(deck = deck, onClick = { onOpenDeck(deck.id.value) })
                }
            }
            item {
                val level = levelFromXp(state.progress.xp)
                val levelProgressText = stringResource(
                    R.string.w3l_level_progress,
                    level.intoLevel,
                    level.needed,
                )
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.w3l_progress_title))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.w3l_level_xp,
                            level.level,
                            state.progress.xp,
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { (level.pct / 100.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = levelProgressText },
                    )
                    Spacer(Modifier.height(8.dp))
                    BodyText(levelProgressText)
                    Spacer(Modifier.height(4.dp))
                    BodyText(
                        if (state.progress.streak > 0) {
                            stringResource(R.string.w3l_streak_days, state.progress.streak)
                        } else {
                            stringResource(R.string.w3l_streak_none)
                        },
                    )
                }
            }
        }
    }
}
