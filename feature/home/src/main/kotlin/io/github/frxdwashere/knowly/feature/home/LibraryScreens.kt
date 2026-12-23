package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEyebrow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySearchField
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import io.github.frxdwashere.knowly.core.domain.BinderLabelLogic
import io.github.frxdwashere.knowly.core.domain.DeckSplitMode
import io.github.frxdwashere.knowly.core.domain.splitDeckGroups
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.data.library.DeckSummary
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.SearchResult
import io.github.frxdwashere.knowly.feature.home.library.LibrarySelection
import io.github.frxdwashere.knowly.feature.home.library.bulkFavoriteTarget
import io.github.frxdwashere.knowly.feature.home.library.deckDetailCounts
import io.github.frxdwashere.knowly.feature.home.library.groupSearchResults
import io.github.frxdwashere.knowly.feature.home.library.libraryDecks
import io.github.frxdwashere.knowly.feature.home.library.normalizeBulkTag

/**
 * Library, spacious redesign: search is the one clear primary
 * surface, then light divider deck rows (no card per deck) for FTS
 * results or the deck list. Import/export and Explore sit a full
 * section gap below the decks, never above search.
 *
 * Multi-select (web PR #97 parity): outside demo, the deck list offers
 * a Select mode with select-all/clear and bulk favourite, add-tag,
 * duplicate and export actions. The screen owns only the pick set;
 * the caller runs the real repository work (see LibraryBulkActions)
 * and reports failures. There is no bulk delete: the repository
 * contract has no deck-delete API to call.
 *
 * Merge (web deck-tools parity) lives in the same selection toolbar:
 * two or more picks can fuse into one new deck, replacing the
 * originals. Split lives on deck detail, where the one deck being
 * broken up is already in hand.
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
    onOpenFeature: (String) -> Unit = {},
    onBulkSetFavorite: (List<String>, Boolean) -> Unit = { _, _ -> },
    onBulkAddTag: (List<String>, String) -> Unit = { _, _ -> },
    onBulkDuplicate: (List<String>, String) -> Unit = { _, _ -> },
    onBulkExport: (List<String>) -> Unit = {},
    /** Merge picks into one deck: ids, new title, subject (may be blank). */
    onMergeDecks: (List<String>, String, String) -> Unit = { _, _, _ -> },
    /** Binder labels for row chips + the label filter (web decks index). */
    binderLabels: List<BinderLabel> = emptyList(),
) {
    val trimmedQuery = query.trim()
    // Sorting/grouping/filtering the whole library on every
    // recomposition (each search keystroke, selection toggle) was
    // pure waste: memoise on the inputs that actually change them.
    val groups = remember(searchResults) { groupSearchResults(searchResults) }
    val decks = remember(state.decks) { libraryDecks(state.decks) }
    val deckIds = remember(decks) { decks.map { it.id.value } }
    var selection by remember { mutableStateOf(LibrarySelection()) }
    // Web label filter: "all" or one label id. A deleted label
    // resets the filter instead of stranding an empty list.
    var labelFilter by remember { mutableStateOf("all") }
    LaunchedEffect(binderLabels) {
        if (labelFilter != "all" &&
            binderLabels.none { it.id == labelFilter }
        ) {
            labelFilter = "all"
        }
    }
    val filteredDecks = remember(decks, labelFilter) {
        decks.filter {
            BinderLabelLogic.matchesFilter(it.labelIds, labelFilter)
        }
    }
    var showTagDialog by remember { mutableStateOf(false) }
    var showDuplicateDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }
    // Picks follow deck ids: prune vanished decks, and leave selection
    // mode for demo/search so the toolbar never floats over a list it
    // does not apply to.
    LaunchedEffect(state.isDemo, trimmedQuery, deckIds) {
        selection = if (state.isDemo || trimmedQuery.isNotEmpty()) {
            selection.exit()
        } else {
            selection.prune(deckIds)
        }
    }
    val selectedDecks = remember(decks, selection) {
        decks.filter { selection.isSelected(it.id.value) }
    }
    ScreenScaffold(
        title = stringResource(R.string.library_title),
        eyebrow = stringResource(R.string.w5_library_eyebrow),
        description = stringResource(R.string.w5_library_description),
        compactTitle = true,
    ) {
        // Light rows carry their own padding/divider; sections add
        // their own SectionGap top padding.
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(bottom = KnowlySpacing.Xl),
        ) {
            if (state.isDemo) {
                item(key = "demo-banner", contentType = "banner") { DemoBanner() }
            }
            // Keyed: the conditional banner above shifts this item's
            // position, and the search field carries focus state.
            // Web 1278dce: no decks, no filter/search chrome — the
            // empty state is the whole screen. A live query keeps
            // the field so it can always be cleared.
            if (!state.isEmpty || trimmedQuery.isNotEmpty()) {
            item(key = "search", contentType = "search") {
                if (state.isDemo) {
                    Spacer(Modifier.height(KnowlySpacing.Md))
                }
                KnowlySearchField(
                    value = query,
                    onValueChange = onQueryChange,
                    label = stringResource(R.string.library_search_label),
                    clearContentDescription = stringResource(R.string.w3l_clear_search),
                )
            }
            }
            when {
                searchFailed && trimmedQuery.isNotEmpty() -> item(contentType = "error") {
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                    ErrorCard(
                        title = stringResource(R.string.w4_load_error_title),
                        body = stringResource(R.string.w4_search_error),
                        retryText = stringResource(R.string.w4_retry),
                        onRetry = onRetrySearch,
                    )
                }
                searching -> item(contentType = "loading") {
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                    LoadingCard(stringResource(R.string.w3l_searching))
                }
                trimmedQuery.isNotEmpty() && groups.isEmpty -> item(contentType = "empty") {
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                    EmptyStateCard(
                        title = stringResource(R.string.library_no_results_title),
                        body = stringResource(R.string.library_no_results_body),
                        icon = KnowlyIcons.Search,
                    )
                }
                trimmedQuery.isNotEmpty() -> {
                    item(contentType = "note") {
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        Text(
                            text = pluralStringResource(R.plurals.w3l_search_results_count, groups.total, groups.total),
                            style = KnowlyTextStyles.Meta,
                            color = LocalKnowlyPalette.current.mutedForeground,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                    }
                    if (groups.deckHits.isNotEmpty()) {
                        item(contentType = "header") {
                            CalmSectionHeader(
                                stringResource(R.string.w3l_search_deck_hits),
                                modifier = Modifier.padding(
                                    top = SectionGap,
                                    bottom = KnowlySpacing.Xs,
                                ),
                            )
                        }
                        items(
                            groups.deckHits,
                            key = { "deck:${it.deckId}" },
                            contentType = { "deck-row" },
                        ) { result ->
                            LightDeckRow(
                                title = result.title,
                                subtitle = result.subtitle ?: "",
                                meta = result.deckTitle,
                                onClick = { onOpenDeck(result.deckId) },
                                actionLabel = stringResource(R.string.w4_open_deck),
                                deckColorIndex = deckColorIndexFor(result.deckId),
                            )
                        }
                    }
                    if (groups.questionHits.isNotEmpty()) {
                        item(contentType = "header") {
                            CalmSectionHeader(
                                stringResource(R.string.w3l_search_question_hits),
                                modifier = Modifier.padding(
                                    top = SectionGap,
                                    bottom = KnowlySpacing.Xs,
                                ),
                            )
                        }
                        items(
                            groups.questionHits,
                            key = { "card:${it.deckId}:${it.questionId}" },
                            contentType = { "deck-row" },
                        ) { result ->
                            LightDeckRow(
                                title = result.title,
                                subtitle = result.subtitle ?: "",
                                meta = stringResource(
                                    R.string.w3l_search_in_deck,
                                    result.deckTitle,
                                ),
                                onClick = { onOpenDeck(result.deckId) },
                                actionLabel = stringResource(R.string.w4_open_deck),
                                deckColorIndex = deckColorIndexFor(result.deckId),
                                icon = KnowlyIcons.BookOpen,
                            )
                        }
                    }
                }
                state.isEmpty -> item(contentType = "empty") {
                    Spacer(Modifier.height(KnowlySpacing.Lg))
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
                        icon = KnowlyIcons.Library,
                    )
                }
                else -> {
                    item(contentType = "summary") {
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(
                                KnowlySpacing.Sm,
                            ),
                        ) {
                            BodyText(
                                pluralStringResource(
                                    R.plurals.library_results,
                                    filteredDecks.size,
                                    filteredDecks.size,
                                ),
                            )
                            if (!state.isDemo && !selection.active) {
                                KnowlyChip(
                                    text = stringResource(R.string.w3l_bulk_select),
                                    icon = KnowlyIcons.ListChecks,
                                    onClick = { selection = selection.enter() },
                                )
                            }
                        }
                    }
                    item(contentType = "summary-gap") {
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                    }
                    if (selection.active) {
                        item(contentType = "selection-toolbar") {
                            LibrarySelectionToolbar(
                                selection = selection,
                                selectedDecks = selectedDecks,
                                allDeckIds = deckIds,
                                onSelectionChange = { selection = it },
                                onFavorite = {
                                    onBulkSetFavorite(
                                        selection.selectedIds.toList(),
                                        bulkFavoriteTarget(selectedDecks),
                                    )
                                    selection = selection.exit()
                                },
                                onAddTag = { showTagDialog = true },
                                onDuplicate = { showDuplicateDialog = true },
                                onExport = { showExportDialog = true },
                                onMerge = { showMergeDialog = true },
                            )
                        }
                    }
                    if (binderLabels.isNotEmpty()) {
                        item(contentType = "label-filter") {
                            FlowRow(
                                horizontalArrangement =
                                    Arrangement.spacedBy(KnowlySpacing.Xs),
                                verticalArrangement =
                                    Arrangement.spacedBy(KnowlySpacing.Xs),
                                modifier = Modifier
                                    .padding(bottom = KnowlySpacing.Sm)
                                    .testTag("labels-filter-row"),
                            ) {
                                KnowlyChip(
                                    text = stringResource(
                                        R.string.labels_filter_all,
                                    ),
                                    icon = KnowlyIcons.Tag,
                                    selected = labelFilter == "all",
                                    onClick = { labelFilter = "all" },
                                    modifier = Modifier.testTag(
                                        "labels-filter-all",
                                    ),
                                )
                                binderLabels.forEach { label ->
                                    KnowlyChip(
                                        text = label.emoji
                                            ?.takeIf { it.isNotBlank() }
                                            ?.let { "$it ${label.name}" }
                                            ?: label.name,
                                        swatchColor = binderLabelColor(
                                            label.color,
                                        ),
                                        selected =
                                            labelFilter == label.id,
                                        onClick = {
                                            labelFilter = label.id
                                        },
                                        modifier = Modifier.testTag(
                                            "labels-filter-${label.id}",
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    if (filteredDecks.isEmpty() && labelFilter != "all") {
                        item(contentType = "label-filter-empty") {
                            Column {
                                BodyText(
                                    stringResource(
                                        R.string.labels_filter_empty,
                                    ),
                                )
                                Spacer(Modifier.height(KnowlySpacing.Sm))
                                KnowlyChip(
                                    text = stringResource(
                                        R.string.labels_clear_filter,
                                    ),
                                    onClick = { labelFilter = "all" },
                                )
                            }
                        }
                    }
                    items(filteredDecks, key = { it.id.value }, contentType = { "deck-row" }) { deck ->
                        if (selection.active) {
                            SelectableDeckRow(
                                deck = deck,
                                selected = selection.isSelected(deck.id.value),
                                onToggle = {
                                    selection = selection.toggle(deck.id.value)
                                },
                                binderLabels = binderLabels,
                            )
                        } else {
                            DeckSummaryRow(
                                deck = deck,
                                onClick = { onOpenDeck(deck.id.value) },
                                binderLabels = binderLabels,
                            )
                        }
                    }
                }
            }
            if (!state.isDemo) {
                item(contentType = "action") {
                    Spacer(Modifier.height(SectionGap))
                    KnowlySecondaryButton(
                        text = stringResource(R.string.w3l_import_export),
                        onClick = onImportExport,
                        leadingIcon = KnowlyIcons.FileUp,
                        fillWidth = false,
                    )
                }
            }
            item(contentType = "feature-entries") {
                Spacer(Modifier.height(SectionGap))
                FeatureEntriesCard(
                    routes = FeatureRoute.LIBRARY_ENTRIES,
                    onOpenFeature = onOpenFeature,
                )
            }
        }
    }
    if (showTagDialog && selection.hasSelection) {
        var draft by remember { mutableStateOf("") }
        val normalized = normalizeBulkTag(draft)
        // Paper dialog, not stock M3 AlertDialog (generic tonal
        // surface + squeezed button row for long EN/FIL labels).
        KnowlyDialog(
            title = stringResource(R.string.w3l_bulk_tag_title),
            confirmText = stringResource(R.string.w3l_bulk_tag_save),
            dismissText = stringResource(R.string.w2_cancel),
            confirmEnabled = normalized != null,
            closeContentDescription = stringResource(R.string.w5_close),
            onConfirm = {
                if (normalized != null) {
                    onBulkAddTag(selection.selectedIds.toList(), normalized)
                    showTagDialog = false
                    selection = selection.exit()
                }
            },
            onDismiss = { showTagDialog = false },
        ) {
            BodyText(
                pluralStringResource(
                    R.plurals.w3l_bulk_tag_body,
                    selection.count,
                    selection.count,
                ),
            )
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyTextField(
                value = draft,
                onValueChange = { draft = it },
                label = stringResource(R.string.w3l_bulk_tag_label),
            )
        }
    }
    if (showDuplicateDialog && selection.hasSelection) {
        val copySuffix = stringResource(R.string.w3l_bulk_copy_suffix)
        KnowlyConfirmDialog(
            title = stringResource(R.string.w3l_bulk_duplicate_title),
            body = pluralStringResource(
                R.plurals.w3l_bulk_duplicate_body,
                selection.count,
                selection.count,
            ),
            confirmText = stringResource(R.string.w3l_bulk_duplicate_confirm),
            dismissText = stringResource(R.string.w4_cancel),
            onConfirm = {
                onBulkDuplicate(selection.selectedIds.toList(), copySuffix)
                showDuplicateDialog = false
                selection = selection.exit()
            },
            onDismiss = { showDuplicateDialog = false },
            closeContentDescription = stringResource(R.string.w5_close),
        )
    }
    if (showExportDialog && selection.hasSelection) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.w3l_bulk_export_title),
            body = pluralStringResource(
                R.plurals.w3l_bulk_export_body,
                selection.count,
                selection.count,
            ),
            confirmText = stringResource(R.string.w4_export_choose_place),
            dismissText = stringResource(R.string.w4_cancel),
            onConfirm = {
                onBulkExport(selection.selectedIds.toList())
                showExportDialog = false
                selection = selection.exit()
            },
            onDismiss = { showExportDialog = false },
            closeContentDescription = stringResource(R.string.w5_close),
        )
    }
    if (showMergeDialog && selection.count >= 2) {
        var mergeTitle by remember { mutableStateOf("") }
        var mergeSubject by remember { mutableStateOf("") }
        val defaultTitle = stringResource(R.string.deck_tools_merge_default_name)
        KnowlyDialog(
            title = stringResource(R.string.deck_tools_merge_title),
            confirmText = stringResource(R.string.deck_tools_merge_confirm),
            dismissText = stringResource(R.string.w2_cancel),
            closeContentDescription = stringResource(R.string.w5_close),
            onConfirm = {
                onMergeDecks(
                    // Library order, not tap order: first deck wins
                    // shared cards and notes, so the order the user
                    // sees is the order that decides.
                    selectedDecks.map { it.id.value },
                    mergeTitle.trim().ifBlank { defaultTitle },
                    mergeSubject.trim(),
                )
                showMergeDialog = false
                selection = selection.exit()
            },
            onDismiss = { showMergeDialog = false },
        ) {
            BodyText(
                pluralStringResource(
                    R.plurals.deck_tools_merge_body,
                    selection.count,
                    selection.count,
                ),
            )
            Spacer(Modifier.height(KnowlySpacing.Md))
            KnowlyTextField(
                value = mergeTitle,
                onValueChange = { mergeTitle = it },
                label = stringResource(R.string.deck_tools_merge_name_label),
                placeholder = stringResource(R.string.deck_tools_merge_name_hint),
                fieldTestTag = "merge-deck-name",
            )
            Spacer(Modifier.height(KnowlySpacing.Md))
            KnowlyTextField(
                value = mergeSubject,
                onValueChange = { mergeSubject = it },
                label = stringResource(R.string.deck_tools_merge_subject_label),
                placeholder = selectedDecks.firstOrNull()?.subject,
            )
        }
    }
}

/**
 * Selection-mode toolbar: live pick count, select-all/clear/done, and
 * the bulk actions. Actions disable with an empty pick set; the
 * favourite action flips to "Remove favorite" when every pick is
 * already a favourite ([bulkFavoriteTarget]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibrarySelectionToolbar(
    selection: LibrarySelection,
    selectedDecks: List<DeckSummary>,
    allDeckIds: List<String>,
    onSelectionChange: (LibrarySelection) -> Unit,
    onFavorite: () -> Unit,
    onAddTag: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onMerge: () -> Unit,
) {
    KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
        Text(
            text = pluralStringResource(
                R.plurals.w3l_bulk_selected_count,
                selection.count,
                selection.count,
            ),
            style = KnowlyTextStyles.Meta,
            color = LocalKnowlyPalette.current.mutedForeground,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            modifier = Modifier.fillMaxWidth(),
        ) {
            KnowlyChip(
                text = stringResource(R.string.w3l_bulk_select_all),
                icon = KnowlyIcons.ListChecks,
                selected = selection.allSelected(allDeckIds),
                enabled = !selection.allSelected(allDeckIds),
                onClick = { onSelectionChange(selection.selectAll(allDeckIds)) },
            )
            KnowlyChip(
                text = stringResource(R.string.w3l_bulk_clear),
                icon = KnowlyIcons.X,
                enabled = selection.hasSelection,
                onClick = { onSelectionChange(selection.clear()) },
            )
            KnowlyChip(
                text = stringResource(R.string.w3l_bulk_done),
                icon = KnowlyIcons.Check,
                onClick = { onSelectionChange(selection.exit()) },
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            modifier = Modifier.fillMaxWidth(),
        ) {
            KnowlyChip(
                text = stringResource(
                    if (bulkFavoriteTarget(selectedDecks)) {
                        R.string.w3l_bulk_favorite
                    } else {
                        R.string.w3l_bulk_unfavorite
                    },
                ),
                icon = KnowlyIcons.Star,
                enabled = selection.hasSelection,
                onClick = onFavorite,
            )
            KnowlyChip(
                text = stringResource(R.string.w3l_bulk_add_tag),
                icon = KnowlyIcons.Plus,
                enabled = selection.hasSelection,
                onClick = onAddTag,
            )
            KnowlyChip(
                text = stringResource(R.string.w3l_bulk_duplicate),
                icon = KnowlyIcons.Layers,
                enabled = selection.hasSelection,
                onClick = onDuplicate,
            )
            KnowlyChip(
                text = stringResource(R.string.w3l_bulk_export),
                icon = KnowlyIcons.Download,
                enabled = selection.hasSelection,
                onClick = onExport,
            )
            KnowlyChip(
                text = stringResource(R.string.deck_tools_merge),
                icon = KnowlyIcons.GitMerge,
                enabled = selection.count >= 2,
                onClick = onMerge,
            )
        }
    }
}

/**
 * One deck row in selection mode: a labelled Selected/Not selected
 * chip (never colour or icon alone) beside the usual deck row, and
 * tapping either toggles the pick instead of opening the deck.
 */
@Composable
private fun SelectableDeckRow(
    deck: DeckSummary,
    selected: Boolean,
    onToggle: () -> Unit,
    binderLabels: List<BinderLabel> = emptyList(),
) {
    val chip: @Composable () -> Unit = {
        KnowlyChip(
            text = stringResource(
                if (selected) {
                    R.string.w3l_bulk_selected
                } else {
                    R.string.w3l_bulk_not_selected
                },
            ),
            icon = if (selected) KnowlyIcons.SquareCheck else KnowlyIcons.Square,
            selected = selected,
            onClick = onToggle,
        )
    }
    val row: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier = modifier) {
            DeckSummaryRow(
                deck = deck,
                onClick = onToggle,
                binderLabels = binderLabels,
                actionLabelRes = if (selected) {
                    R.string.w3l_bulk_deselect_deck
                } else {
                    R.string.w3l_bulk_select_deck
                },
            )
        }
    }
    // Chip beside the row at normal text; stacked above it at large
    // text so neither squeezes the other.
    if (LocalDensity.current.fontScale > 1.3f) {
        Column(modifier = Modifier.padding(top = KnowlySpacing.Sm)) {
            chip()
            row(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
        ) {
            chip()
            row(Modifier.weight(1f))
        }
    }
}

/**
 * Deck detail, spacious redesign: calm page header, one summary
 * card (counts as a 2x2 calm strip, Study the one primary action,
 * favourite/exam/export/print quieter), then light divider question
 * rows with type, concept, editable learner note (repository
 * setQuestionNote), and bookmark/suspend toggle chips. Suspended
 * cards stay listed so they can return.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    onToggleFavorite: (Boolean) -> Unit = {},
    onSaveNote: (QuestionId, String?) -> Unit = { _, _ -> },
    onPrintDeck: (String) -> Unit = {},
    /** Preserved exam-grade question ids in this deck (web 20 types). */
    examGradeIds: Set<QuestionId> = emptySet(),
    onExamGradePractice: (String) -> Unit = {},
    /** Split this deck (web deck-tools): mode, size, picked tags. */
    onSplitDeck: (DeckSplitMode, Double, List<String>) -> Unit =
        { _, _, _ -> },
    /** Binder labels + picker (web deck detail label picker). */
    binderLabels: List<BinderLabel> = emptyList(),
    onSetDeckLabelIds: (List<String>) -> Unit = {},
    onManageLabels: () -> Unit = {},
) {
    val examGradeCount = examGradeIds.size
    // Header/export counts include the preserved exam-grade pool.
    val detailCounts = remember(deck, examGradeIds) {
        deck?.let { deckDetailCounts(it, examGradeIds) }
    }
    var showExportReview by remember { mutableStateOf(false) }
    var showSplitDialog by remember { mutableStateOf(false) }
    var showLabelPicker by remember { mutableStateOf(false) }
    var noteTarget by remember { mutableStateOf<Pair<QuestionId, String>?>(null) }
    var visibleQuestions by remember(deck?.id) { mutableIntStateOf(50) }
    // Sliced once per deck/page-size, not a fresh list on every
    // recomposition of the LazyColumn scope.
    val visibleDeckQuestions = remember(deck, visibleQuestions) {
        deck?.questions?.take(visibleQuestions).orEmpty()
    }
    val palette = LocalKnowlyPalette.current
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
        eyebrow = deck?.subject?.takeIf { it.isNotBlank() },
        description = deck?.description?.takeIf { it.isNotBlank() },
        compactTitle = true,
        backLabel = stringResource(R.string.detail_back),
        onBack = onBack,
    ) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(bottom = KnowlySpacing.Xl),
        ) {
            if (isDemo) {
                item(contentType = "banner") { DemoBanner() }
            }
            when {
                loading -> item(contentType = "loading") {
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    LoadingCard(stringResource(R.string.w3l_detail_loading))
                }
                loadFailed && deck == null -> item(contentType = "error") {
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    ErrorCard(
                        title = stringResource(R.string.w4_detail_error_title),
                        body = stringResource(R.string.w4_detail_error_body),
                        retryText = stringResource(R.string.w4_retry),
                        onRetry = onRetryLoad,
                    )
                }
                deck == null -> item(contentType = "empty") {
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    EmptyStateCard(
                        title = stringResource(R.string.detail_not_found_title),
                        body = stringResource(R.string.detail_not_found_body),
                        actionText = stringResource(R.string.detail_back),
                        onAction = onBack,
                        icon = KnowlyIcons.Search,
                    )
                }
                else -> {
                    item(key = "detail-summary", contentType = "detail-summary") {
                        val counts = detailCounts
                            ?: deckDetailCounts(deck, examGradeIds)
                        if (isDemo) {
                            Spacer(Modifier.height(KnowlySpacing.Md))
                        }
                        KnowlyCard(contentPadding = PaddingValues(CardPaddingRoomy)) {
                            KnowlyChip(
                                text = stringResource(
                                    if (deck.favorite) {
                                        R.string.w2_favorite_on
                                    } else {
                                        R.string.w2_favorite_off
                                    },
                                ),
                                icon = KnowlyIcons.Star,
                                selected = deck.favorite,
                                enabled = !isDemo,
                                onClick = {
                                    if (!isDemo) onToggleFavorite(!deck.favorite)
                                },
                            )
                            if (deck.labelIds.isNotEmpty() &&
                                binderLabels.isNotEmpty()
                            ) {
                                Spacer(Modifier.height(KnowlySpacing.Sm))
                                LabelChipsRow(
                                    labels = binderLabels,
                                    labelIds = deck.labelIds,
                                )
                            }
                            if (!isDemo) {
                                Spacer(Modifier.height(KnowlySpacing.Sm))
                                KnowlyChip(
                                    text = stringResource(
                                        R.string.labels_picker_title,
                                    ),
                                    icon = KnowlyIcons.Tag,
                                    onClick = { showLabelPicker = true },
                                    modifier = Modifier.testTag(
                                        "deck-labels-picker",
                                    ),
                                )
                            }
                            Spacer(Modifier.height(KnowlySpacing.Lg))
                            SummaryStrip(
                                bordered = false,
                                items = listOf(
                                    SummaryItem(
                                        value = counts.total.toString(),
                                        label = stringResource(R.string.w5_cards_label),
                                        icon = KnowlyIcons.Layers,
                                        accent = palette.accent,
                                    ),
                                    SummaryItem(
                                        value = counts.bookmarked.toString(),
                                        label = stringResource(R.string.w5_bookmarked_label),
                                        icon = KnowlyIcons.Bookmark,
                                        accent = palette.accent,
                                    ),
                                ),
                            )
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            SummaryStrip(
                                bordered = false,
                                items = listOf(
                                    SummaryItem(
                                        value = counts.suspended.toString(),
                                        label = stringResource(R.string.w5_suspended_label),
                                        icon = KnowlyIcons.EyeOff,
                                        accent = palette.accent,
                                    ),
                                    SummaryItem(
                                        value = counts.mastered.toString(),
                                        label = stringResource(R.string.w5_mastered_label),
                                        icon = KnowlyIcons.Trophy,
                                        accent = palette.success,
                                        valueColor = palette.success,
                                    ),
                                ),
                            )
                            Spacer(Modifier.height(KnowlySpacing.Lg))
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            if (counts.active > 0) {
                                KnowlyPrimaryButton(
                                    text = stringResource(R.string.detail_study),
                                    onClick = { onStudy(deck.id.value) },
                                    leadingIcon = KnowlyIcons.Play,
                                )
                                Spacer(Modifier.height(KnowlySpacing.Md))
                            } else if (counts.total == 0 ||
                                examGradeCount == 0
                            ) {
                                // Exam-grade-only decks skip this:
                                // the practice button below is the
                                // entry point, not "no active cards".
                                BodyText(
                                    stringResource(
                                        if (counts.total == 0) {
                                            R.string.w3l_detail_no_questions
                                        } else {
                                            R.string.w3l_detail_no_active
                                        },
                                    ),
                                )
                                Spacer(Modifier.height(KnowlySpacing.Md))
                            }
                            if (examGradeCount > 0) {
                                KnowlySecondaryButton(
                                    text = stringResource(
                                        R.string.detail_exam_grade_practice,
                                        examGradeCount,
                                    ),
                                    onClick = {
                                        onExamGradePractice(deck.id.value)
                                    },
                                    leadingIcon = KnowlyIcons.ListChecks,
                                )
                                Spacer(Modifier.height(KnowlySpacing.Md))
                            }
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            BodyText(
                                stringResource(
                                    R.string.w3l_detail_counts,
                                    counts.total,
                                    counts.bookmarked,
                                    counts.suspended,
                                    counts.mastered,
                                ),
                            )
                            if (isDemo) {
                                Spacer(Modifier.height(KnowlySpacing.Xs))
                                BodyText(
                                    stringResource(R.string.w4_detail_demo_export_off),
                                )
                            }
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (!isDemo) {
                                    KnowlySecondaryButton(
                                        text = stringResource(R.string.w3l_detail_export),
                                        onClick = { showExportReview = true },
                                        leadingIcon = KnowlyIcons.Download,
                                        fillWidth = false,
                                    )
                                }
                                KnowlySecondaryButton(
                                    text = stringResource(R.string.w2_print_deck),
                                    onClick = { onPrintDeck(deck.id.value) },
                                    fillWidth = false,
                                )
                                if (!isDemo && counts.total >= 2) {
                                    KnowlySecondaryButton(
                                        text = stringResource(
                                            R.string.deck_tools_split,
                                        ),
                                        onClick = { showSplitDialog = true },
                                        leadingIcon = KnowlyIcons.Split,
                                        fillWidth = false,
                                    )
                                }
                            }
                        }
                    }
                    if (deck.questions.isNotEmpty()) {
                        item(contentType = "header") {
                            CalmSectionHeader(
                                stringResource(R.string.detail_questions_header),
                                modifier = Modifier.padding(
                                    top = SectionGap,
                                    bottom = KnowlySpacing.Xs,
                                ),
                            )
                        }
                        if (isDemo) {
                            item(contentType = "note") {
                                BodyText(
                                    stringResource(R.string.w4_detail_demo_flags_off),
                                )
                                Spacer(Modifier.height(KnowlySpacing.Sm))
                            }
                        }
                        items(
                            visibleDeckQuestions,
                            key = { it.id.value },
                            contentType = { "question-row" },
                        ) { question ->
                            val bookmarked = question.id in deck.bookmarks
                            val suspended = question.id in deck.suspended
                            val note = deck.notes[question.id]
                                ?.takeIf { it.isNotBlank() }
                            // Light row: padding + hairline, no card box.
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = KnowlySpacing.Lg),
                            ) {
                                KnowlyEyebrow(
                                    text = if (question.concept.isNullOrBlank()) {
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
                                Spacer(Modifier.height(KnowlySpacing.Sm))
                                Text(
                                    text = question.question,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = palette.foreground,
                                )
                                if (note != null) {
                                    Spacer(Modifier.height(KnowlySpacing.Md))
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .heightIn(min = KnowlySpacing.Xl)
                                                .background(palette.accent),
                                        )
                                        Spacer(Modifier.width(KnowlySpacing.Sm))
                                        Column(modifier = Modifier.weight(1f)) {
                                            KnowlyEyebrow(
                                                text = stringResource(
                                                    R.string.w5_your_note,
                                                ),
                                            )
                                            Spacer(
                                                Modifier.height(KnowlySpacing.Xxs),
                                            )
                                            Text(
                                                text = note,
                                                style = MaterialTheme.typography
                                                    .bodyMedium,
                                                color = palette.foreground,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(KnowlySpacing.Md))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(
                                        KnowlySpacing.Sm,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(
                                        KnowlySpacing.Sm,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    KnowlyChip(
                                        text = stringResource(
                                            if (bookmarked) {
                                                R.string.w3l_bookmark_on
                                            } else {
                                                R.string.w3l_bookmark_off
                                            },
                                        ),
                                        icon = KnowlyIcons.Bookmark,
                                        selected = bookmarked,
                                        enabled = !isDemo,
                                        onClick = {
                                            if (!isDemo) {
                                                onToggleBookmark(
                                                    question.id,
                                                    !bookmarked,
                                                )
                                            }
                                        },
                                    )
                                    KnowlyChip(
                                        text = stringResource(
                                            if (suspended) {
                                                R.string.w3l_suspend_on
                                            } else {
                                                R.string.w3l_suspend_off
                                            },
                                        ),
                                        icon = KnowlyIcons.EyeOff,
                                        selected = suspended,
                                        enabled = !isDemo,
                                        onClick = {
                                            if (!isDemo) {
                                                onToggleSuspended(
                                                    question.id,
                                                    !suspended,
                                                )
                                            }
                                        },
                                    )
                                    KnowlyChip(
                                        text = stringResource(
                                            if (note != null) {
                                                R.string.w2_note_edit
                                            } else {
                                                R.string.w2_note_add
                                            },
                                        ),
                                        enabled = !isDemo,
                                        onClick = {
                                            if (!isDemo) {
                                                noteTarget = question.id to (note ?: "")
                                            }
                                        },
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(KnowlyBorder.Hairline)
                                    .background(palette.border),
                            )
                        }
                        if (deck.questions.size > visibleQuestions) {
                            item(contentType = "action") {
                                Spacer(Modifier.height(KnowlySpacing.Md))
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
    noteTarget?.let { (questionId, initial) ->
        var draft by remember(questionId) { mutableStateOf(initial) }
        KnowlyDialog(
            title = stringResource(R.string.w2_note_label),
            confirmText = stringResource(R.string.w2_note_save),
            dismissText = stringResource(R.string.w2_cancel),
            extraText = stringResource(R.string.w2_note_clear),
            closeContentDescription = stringResource(R.string.w5_close),
            onConfirm = {
                onSaveNote(questionId, draft)
                noteTarget = null
            },
            onExtra = {
                onSaveNote(questionId, null)
                noteTarget = null
            },
            onDismiss = { noteTarget = null },
        ) {
            KnowlyTextField(
                value = draft,
                onValueChange = { draft = it },
                label = stringResource(R.string.w2_note_label),
            )
        }
    }
    val exportDeck = deck
    if (showExportReview && exportDeck != null && !isDemo) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.w4_detail_export_review_title),
            body = stringResource(
                R.string.w4_detail_export_review_body,
                exportDeck.title,
                detailCounts?.total ?: exportDeck.questions.size,
            ),
            confirmText = stringResource(R.string.w4_export_choose_place),
            dismissText = stringResource(R.string.w4_cancel),
            onConfirm = {
                showExportReview = false
                onExportDeck(exportDeck.id.value)
            },
            onDismiss = { showExportReview = false },
            closeContentDescription = stringResource(R.string.w5_close),
        )
    }
    val labelDeck = deck
    if (showLabelPicker && labelDeck != null && !isDemo) {
        LabelPickerDialog(
            labels = binderLabels,
            labelIds = labelDeck.labelIds,
            onChange = onSetDeckLabelIds,
            onManage = {
                showLabelPicker = false
                onManageLabels()
            },
            onDismiss = { showLabelPicker = false },
        )
    }
    val splitDeck = deck
    if (showSplitDialog && splitDeck != null && !isDemo) {
        DeckSplitDialog(
            deck = splitDeck,
            examGradeCount = examGradeCount,
            onDismiss = { showSplitDialog = false },
            onConfirm = { mode, size, pickedTags ->
                showSplitDialog = false
                onSplitDeck(mode, size, pickedTags)
            },
        )
    }
}

/**
 * Split dialog (web deck-tools): by tag (chips over the deck's card
 * tags; none picked means every tag, as web defaults) or by size
 * (cards per deck). The preview counts native pieces with the same
 * domain grouping the repository plans with; when the deck also
 * holds exam-grade cards the piece count can only grow, so the
 * preview stays silent instead of understating it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeckSplitDialog(
    deck: Deck,
    examGradeCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (DeckSplitMode, Double, List<String>) -> Unit,
) {
    var mode by remember(deck.id) { mutableStateOf(DeckSplitMode.TAGS) }
    var sizeText by remember(deck.id) { mutableStateOf("20") }
    var pickedTags by remember(deck.id) { mutableStateOf<Set<String>>(emptySet()) }
    val allTags = remember(deck) {
        deck.questions.flatMap { it.tags }.distinct().sorted()
    }
    val size = sizeText.toDoubleOrNull() ?: Double.NaN
    val pieceCount = remember(deck, mode, size, pickedTags, allTags) {
        splitDeckGroups(
            deck = deck,
            mode = mode,
            size = size,
            pickedTags = pickedTags.ifEmpty { allTags.toSet() }.toList(),
        ).count { it.questions.isNotEmpty() }
    }
    val canSplit = pieceCount >= 2 || examGradeCount > 0
    KnowlyDialog(
        title = stringResource(R.string.deck_tools_split_title),
        confirmText = stringResource(R.string.deck_tools_split_confirm),
        dismissText = stringResource(R.string.w2_cancel),
        confirmEnabled = canSplit,
        closeContentDescription = stringResource(R.string.w5_close),
        onConfirm = {
            onConfirm(
                mode,
                size,
                // Picked order is tag order, not tap order: the
                // first picked tag a card carries decides its piece.
                allTags.filter { it in pickedTags },
            )
        },
        onDismiss = onDismiss,
    ) {
        BodyText(stringResource(R.string.deck_tools_split_body))
        Spacer(Modifier.height(KnowlySpacing.Md))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            modifier = Modifier.fillMaxWidth(),
        ) {
            KnowlyChip(
                text = stringResource(R.string.deck_tools_split_by_tag),
                selected = mode == DeckSplitMode.TAGS,
                onClick = { mode = DeckSplitMode.TAGS },
            )
            KnowlyChip(
                text = stringResource(R.string.deck_tools_split_by_size),
                selected = mode == DeckSplitMode.SIZE,
                onClick = { mode = DeckSplitMode.SIZE },
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Md))
        if (mode == DeckSplitMode.TAGS) {
            if (allTags.isEmpty()) {
                BodyText(stringResource(R.string.deck_tools_split_no_tags))
            } else {
                BodyText(stringResource(R.string.deck_tools_split_tags_hint))
                Spacer(Modifier.height(KnowlySpacing.Sm))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    for (tag in allTags) {
                        KnowlyChip(
                            text = tag,
                            selected = tag in pickedTags,
                            onClick = {
                                pickedTags = if (tag in pickedTags) {
                                    pickedTags - tag
                                } else {
                                    pickedTags + tag
                                }
                            },
                        )
                    }
                }
            }
        } else {
            KnowlyTextField(
                value = sizeText,
                onValueChange = { sizeText = it.filter(Char::isDigit) },
                label = stringResource(R.string.deck_tools_split_size_label),
                supportingText = stringResource(
                    R.string.deck_tools_split_size_hint,
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                ),
                fieldTestTag = "split-deck-size",
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Md))
        if (examGradeCount == 0) {
            BodyText(
                if (pieceCount >= 2) {
                    pluralStringResource(
                        R.plurals.deck_tools_split_preview,
                        pieceCount,
                        pieceCount,
                    )
                } else {
                    stringResource(R.string.deck_tools_split_cannot)
                },
            )
        }
    }
}
