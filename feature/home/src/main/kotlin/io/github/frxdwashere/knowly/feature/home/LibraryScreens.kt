package io.github.frxdwashere.knowly.feature.home

import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDeckRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.SearchResult
import io.github.frxdwashere.knowly.feature.home.library.deckDetailCounts
import io.github.frxdwashere.knowly.feature.home.library.groupSearchResults
import io.github.frxdwashere.knowly.feature.home.library.libraryDecks

/**
 * Library: FTS search (results are computed by the caller/repository and
 * passed in — deck hits and card hits, tapping either opens its deck),
 * then the deck list with subject / card / due / new / favourite.
 */
@Composable
fun LibraryScreen(
    state: LibraryState,
    query: String,
    onQueryChange: (String) -> Unit,
    searchResults: List<SearchResult>,
    searching: Boolean,
    onOpenDeck: (String) -> Unit,
    onImportExport: () -> Unit,
    searchFailed: Boolean = false,
    onRetrySearch: () -> Unit = {},
) {
    val trimmedQuery = query.trim()
    val groups = groupSearchResults(searchResults)
    ScreenScaffold(title = stringResource(R.string.library_title)) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state.isDemo) {
                item { DemoBanner() }
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    label = { Text(stringResource(R.string.library_search_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().heightIn(min = KnowlyMinTarget),
                )
            }
            if (query.isNotEmpty()) {
                item {
                    TextButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.heightIn(min = KnowlyMinTarget),
                    ) {
                        Text(stringResource(R.string.w3l_clear_search))
                    }
                }
            }
            if (!state.isDemo) {
                item {
                    KnowlySecondaryButton(
                        text = stringResource(R.string.w3l_import_export),
                        onClick = onImportExport,
                    )
                }
            }
            when {
                searchFailed && trimmedQuery.isNotEmpty() -> item {
                    ErrorCard(
                        title = stringResource(R.string.w4_load_error_title),
                        body = stringResource(R.string.w4_search_error),
                        retryText = stringResource(R.string.w4_retry),
                        onRetry = onRetrySearch,
                    )
                }
                searching -> item {
                    LoadingCard(stringResource(R.string.w3l_searching))
                }
                trimmedQuery.isNotEmpty() && groups.isEmpty -> item {
                    EmptyStateCard(
                        title = stringResource(R.string.library_no_results_title),
                        body = stringResource(R.string.library_no_results_body),
                    )
                }
                trimmedQuery.isNotEmpty() -> {
                    item {
                        Text(
                            text = stringResource(
                                R.string.w3l_search_results_count,
                                groups.total,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                    }
                    if (groups.deckHits.isNotEmpty()) {
                        item {
                            KnowlySectionHeader(
                                stringResource(R.string.w3l_search_deck_hits),
                            )
                        }
                        items(
                            groups.deckHits,
                            key = { "deck:${it.deckId}" },
                        ) { result ->
                            KnowlyDeckRow(
                                title = result.title,
                                subtitle = result.subtitle ?: "",
                                meta = result.deckTitle,
                                onClick = { onOpenDeck(result.deckId) },
                                actionLabel = stringResource(R.string.w4_open_deck),
                            )
                        }
                    }
                    if (groups.questionHits.isNotEmpty()) {
                        item {
                            KnowlySectionHeader(
                                stringResource(R.string.w3l_search_question_hits),
                            )
                        }
                        items(
                            groups.questionHits,
                            key = { "card:${it.deckId}:${it.questionId}" },
                        ) { result ->
                            KnowlyDeckRow(
                                title = result.title,
                                subtitle = result.subtitle ?: "",
                                meta = stringResource(
                                    R.string.w3l_search_in_deck,
                                    result.deckTitle,
                                ),
                                onClick = { onOpenDeck(result.deckId) },
                                actionLabel = stringResource(R.string.w4_open_deck),
                            )
                        }
                    }
                }
                state.isEmpty -> item {
                    EmptyStateCard(
                        title = stringResource(R.string.library_empty_title),
                        body = stringResource(
                            if (state.isDemo) {
                                R.string.w3l_library_empty_demo_body
                            } else {
                                R.string.w3l_library_empty_local_body
                            },
                        ),
                        actionText = if (state.isDemo) {
                            null
                        } else {
                            stringResource(R.string.w3l_import_cta)
                        },
                        onAction = if (state.isDemo) null else onImportExport,
                    )
                }
                else -> {
                    item {
                        BodyText(
                            stringResource(R.string.library_results, state.decks.size),
                        )
                    }
                    items(libraryDecks(state.decks), key = { it.id.value }) { deck ->
                        DeckSummaryRow(deck = deck, onClick = { onOpenDeck(deck.id.value) })
                    }
                }
            }
        }
    }
}

/**
 * Deck detail: metadata, study/export actions, and every card with its
 * type, concept, and bookmark/suspend toggles. Toggle state is carried
 * by checkbox glyph + label text + `selected` semantics (48dp rows),
 * never colour alone. Suspended cards stay listed so they can return.
 */
@Composable
fun DeckDetailScreen(
    deck: Deck?,
    loading: Boolean,
    onBack: () -> Unit,
    onStudy: (String) -> Unit,
    onToggleBookmark: (QuestionId, Boolean) -> Unit,
    onToggleSuspended: (QuestionId, Boolean) -> Unit,
    onExportDeck: (String) -> Unit,
    isDemo: Boolean = false,
    loadFailed: Boolean = false,
    onRetryLoad: () -> Unit = {},
) {
    var showExportReview by remember { mutableStateOf(false) }
    var visibleQuestions by remember(deck?.id) { mutableIntStateOf(50) }
    ScreenScaffold(
        // "Deck not found" only after loading finished (H13); while
        // loading or failed the title says so instead of lying.
        title = deck?.title ?: stringResource(
            when {
                loading -> R.string.w3l_detail_loading
                loadFailed -> R.string.w4_detail_error_title
                else -> R.string.detail_not_found_title
            },
        ),
    ) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                TextButton(
                    onClick = onBack,
                    modifier = Modifier.heightIn(min = KnowlyMinTarget),
                ) {
                    Text("‹ ${stringResource(R.string.detail_back)}")
                }
            }
            if (isDemo) {
                item { DemoBanner() }
            }
            when {
                loading -> item {
                    LoadingCard(stringResource(R.string.w3l_detail_loading))
                }
                loadFailed && deck == null -> item {
                    ErrorCard(
                        title = stringResource(R.string.w4_detail_error_title),
                        body = stringResource(R.string.w4_detail_error_body),
                        retryText = stringResource(R.string.w4_retry),
                        onRetry = onRetryLoad,
                    )
                }
                deck == null -> item {
                    EmptyStateCard(
                        title = stringResource(R.string.detail_not_found_title),
                        body = stringResource(R.string.detail_not_found_body),
                        actionText = stringResource(R.string.detail_back),
                        onAction = onBack,
                    )
                }
                else -> {
                    val counts = deckDetailCounts(deck)
                    item {
                        KnowlyCard {
                            Text(
                                text = deck.subject,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (!deck.description.isNullOrBlank()) {
                                Spacer(Modifier.height(8.dp))
                                BodyText(deck.description.orEmpty())
                            }
                            if (deck.favorite) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.w3l_detail_favorite),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            BodyText(
                                stringResource(
                                    R.string.w3l_detail_counts,
                                    counts.total,
                                    counts.bookmarked,
                                    counts.suspended,
                                    counts.mastered,
                                ),
                            )
                            Spacer(Modifier.height(16.dp))
                            if (counts.active > 0) {
                                KnowlyPrimaryButton(
                                    text = stringResource(R.string.detail_study),
                                    onClick = { onStudy(deck.id.value) },
                                )
                                Spacer(Modifier.height(12.dp))
                            } else {
                                BodyText(
                                    stringResource(
                                        if (counts.total == 0) {
                                            R.string.w3l_detail_no_questions
                                        } else {
                                            R.string.w3l_detail_no_active
                                        },
                                    ),
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                            if (isDemo) {
                                BodyText(
                                    stringResource(R.string.w4_detail_demo_export_off),
                                )
                            } else {
                                KnowlySecondaryButton(
                                    text = stringResource(R.string.w3l_detail_export),
                                    onClick = { showExportReview = true },
                                )
                            }
                        }
                    }
                    if (deck.questions.isNotEmpty()) {
                        item {
                            KnowlySectionHeader(
                                stringResource(R.string.detail_questions_header),
                            )
                        }
                        if (isDemo) {
                            item {
                                BodyText(
                                    stringResource(R.string.w4_detail_demo_flags_off),
                                )
                            }
                        }
                        items(deck.questions.take(visibleQuestions), key = { it.id.value }) { question ->
                            val bookmarked = question.id in deck.bookmarks
                            val suspended = question.id in deck.suspended
                            KnowlyCard {
                                Text(
                                    text = question.question,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Spacer(Modifier.height(8.dp))
                                BodyText(
                                    if (question.concept.isNullOrBlank()) {
                                        stringResource(
                                            questionTypeLabelRes(question.type),
                                        )
                                    } else {
                                        stringResource(
                                            R.string.w3l_question_meta,
                                            stringResource(
                                                questionTypeLabelRes(question.type),
                                            ),
                                            question.concept.orEmpty(),
                                        )
                                    },
                                )
                                Spacer(Modifier.height(12.dp))
                                KnowlyOptionRow(
                                    text = stringResource(
                                        if (bookmarked) {
                                            R.string.w3l_bookmark_on
                                        } else {
                                            R.string.w3l_bookmark_off
                                        },
                                    ),
                                    selected = bookmarked,
                                    checkbox = true,
                                    enabled = !isDemo,
                                    onClick = {
                                        if (!isDemo) {
                                            onToggleBookmark(question.id, !bookmarked)
                                        }
                                    },
                                )
                                Spacer(Modifier.height(12.dp))
                                KnowlyOptionRow(
                                    text = stringResource(
                                        if (suspended) {
                                            R.string.w3l_suspend_on
                                        } else {
                                            R.string.w3l_suspend_off
                                        },
                                    ),
                                    selected = suspended,
                                    checkbox = true,
                                    enabled = !isDemo,
                                    onClick = {
                                        if (!isDemo) {
                                            onToggleSuspended(question.id, !suspended)
                                        }
                                    },
                                )
                            }
                        }
                        if (deck.questions.size > visibleQuestions) {
                            item {
                                KnowlySecondaryButton(
                                    text = stringResource(
                                        R.string.w4_detail_show_more,
                                        visibleQuestions,
                                        deck.questions.size,
                                    ),
                                    onClick = { visibleQuestions += 50 },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    val exportDeck = deck
    if (showExportReview && exportDeck != null && !isDemo) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.w4_detail_export_review_title),
            body = stringResource(
                R.string.w4_detail_export_review_body,
                exportDeck.title,
                exportDeck.questions.size,
            ),
            confirmText = stringResource(R.string.w4_export_choose_place),
            dismissText = stringResource(R.string.w4_cancel),
            onConfirm = {
                showExportReview = false
                onExportDeck(exportDeck.id.value)
            },
            onDismiss = { showExportReview = false },
        )
    }
}
