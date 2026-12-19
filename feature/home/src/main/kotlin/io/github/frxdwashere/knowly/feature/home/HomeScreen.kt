package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDeckRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader

@Composable
internal fun ScreenScaffold(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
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

@Composable
internal fun DemoExitedCard(onReenterDemo: () -> Unit) {
    KnowlyCard {
        Text(
            text = stringResource(R.string.demo_exited_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.demo_exited_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        KnowlyPrimaryButton(
            text = stringResource(R.string.more_reenter_demo),
            onClick = onReenterDemo,
        )
    }
}

/**
 * Home: demo banner, due summary computed from the bundled demo decks, the
 * Daily Review entry point, and continue-studying deck rows.
 */
@Composable
fun HomeScreen(
    decks: List<DemoDeck>,
    demoExited: Boolean,
    onStartReview: () -> Unit,
    onOpenDeck: (String) -> Unit,
    onReenterDemo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenScaffold(title = stringResource(R.string.home_title), modifier = modifier) {
        if (demoExited) {
            DemoExitedCard(onReenterDemo)
            return@ScreenScaffold
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                KnowlyCard {
                    Text(
                        text = stringResource(R.string.demo_banner_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.demo_banner_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.home_due_title))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.home_due_body,
                            decks.sumOf { it.questionCount },
                            decks.size,
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.height(16.dp))
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.home_start_review),
                        onClick = onStartReview,
                    )
                }
            }
            item { KnowlySectionHeader(stringResource(R.string.home_continue)) }
            items(decks, key = { it.id }) { deck ->
                KnowlyDeckRow(
                    title = deck.title,
                    subtitle = deck.description,
                    meta = stringResource(R.string.deck_meta, deck.subject, deck.questionCount),
                    onClick = { onOpenDeck(deck.id) },
                )
            }
        }
    }
}
