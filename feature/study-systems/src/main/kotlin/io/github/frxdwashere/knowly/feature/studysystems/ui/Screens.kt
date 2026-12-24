package io.github.frxdwashere.knowly.feature.studysystems.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEyebrow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyKpi
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyProgressIndicator
import io.github.frxdwashere.knowly.core.designsystem.KnowlySearchField
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.feature.studysystems.AchievementFilter
import io.github.frxdwashere.knowly.feature.studysystems.AchievementState
import io.github.frxdwashere.knowly.feature.studysystems.CardFlag
import io.github.frxdwashere.knowly.feature.studysystems.CardSort
import io.github.frxdwashere.knowly.feature.studysystems.CramOrder
import io.github.frxdwashere.knowly.feature.studysystems.ExamBlueprint
import io.github.frxdwashere.knowly.feature.studysystems.LearningPath
import io.github.frxdwashere.knowly.feature.studysystems.LibraryStats
import io.github.frxdwashere.knowly.feature.studysystems.PathNode
import io.github.frxdwashere.knowly.feature.studysystems.PathNodeState
import io.github.frxdwashere.knowly.feature.studysystems.QuestionBankEntry
import io.github.frxdwashere.knowly.feature.studysystems.SittingConfig
import io.github.frxdwashere.knowly.feature.studysystems.SittingMode
import io.github.frxdwashere.knowly.feature.studysystems.SittingPhase
import io.github.frxdwashere.knowly.feature.studysystems.SittingState
import io.github.frxdwashere.knowly.feature.studysystems.StudyCard
import io.github.frxdwashere.knowly.feature.studysystems.StudyLibrary
import io.github.frxdwashere.knowly.feature.studysystems.StudyStrings
import io.github.frxdwashere.knowly.feature.studysystems.collectPoolLeeches
import io.github.frxdwashere.knowly.feature.studysystems.poolDrillableConcepts
import io.github.frxdwashere.knowly.feature.studysystems.poolDrillableTagKeys
import io.github.frxdwashere.knowly.feature.studysystems.filterAchievements
import io.github.frxdwashere.knowly.feature.studysystems.isWeak
import io.github.frxdwashere.knowly.feature.studysystems.libraryStats
import io.github.frxdwashere.knowly.feature.studysystems.poolArenaQueue
import io.github.frxdwashere.knowly.feature.studysystems.poolAssembleExam
import io.github.frxdwashere.knowly.feature.studysystems.poolCramQueue
import io.github.frxdwashere.knowly.feature.studysystems.poolFocusQueue
import io.github.frxdwashere.knowly.feature.studysystems.poolRepairQueue
import io.github.frxdwashere.knowly.feature.studysystems.poolWeakSpots
import io.github.frxdwashere.knowly.feature.studysystems.queryCardBrowser
import io.github.frxdwashere.knowly.feature.studysystems.queryQuestionBank
import io.github.frxdwashere.knowly.feature.studysystems.questionBankEntries
import io.github.frxdwashere.knowly.feature.studysystems.questionBankTypeFilters
import io.github.frxdwashere.knowly.feature.studysystems.result
import io.github.frxdwashere.knowly.feature.studysystems.tagStats

/** Every study-systems surface the shell can route to. */
enum class StudySurface {
    EXAM, CRAM, ARENA, FOCUS, LEECHES, WEAK_SPOTS, TAGS,
    QUESTION_BANK, CARD_BROWSER, REPAIR, LEARNING_PATH, ACHIEVEMENTS, STATS,
}

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) + 999) / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

@Composable
private fun SurfaceCard(
    title: String, body: String, count: Int?, strings: StudyStrings, onClick: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
        onClick = onClick,
        contentDescription = "$title. $body",
        variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Text(
            body, style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (count != null) KnowlyChip(text = strings.cards.format(count))
            Spacer(Modifier.weight(1f))
            KnowlyIcon(icon = KnowlyIcons.ChevronRight, tint = palette.mutedForeground)
        }
    }
}

@Composable
private fun HubSectionHeader(text: String) {
    Column {
        Spacer(Modifier.height(KnowlySpacing.Md))
        KnowlySectionHeader(text)
    }
}

/** Hub: live counts from the real library; empty library says so. */
@Composable
fun StudySystemsHub(
    library: StudyLibrary,
    strings: StudyStrings,
    nowMs: Long,
    onOpen: (StudySurface) -> Unit,
    modifier: Modifier = Modifier,
) {
    val stats = remember(library, nowMs) {
        libraryStats(
            library.decks, library.progress, nowMs,
            examGrade = library.examGrade,
        )
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        item(contentType = "header") { KnowlyPageHeader(title = strings.hubTitle, eyebrow = strings.hubEyebrow) }
        if (library.decks.isEmpty()) {
            item(contentType = "empty") {
                KnowlyEmptyState(
                    title = strings.emptyLibrary, body = strings.emptyLibraryBody,
                    icon = KnowlyIcons.Library,
                )
            }
        } else {
            item(contentType = "summary") {
                // One hero card, one clear primary action; the modes
                // below are grouped instead of 13 competing cards.
                KnowlyCard(
                    contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        KnowlyKpi(stats.dueCount.toString(), strings.due)
                        KnowlyKpi(stats.weakCount.toString(), strings.weak)
                        KnowlyKpi(stats.leechCount.toString(), strings.leeches)
                        KnowlyKpi(stats.level.toString(), strings.level)
                    }
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                    KnowlyPrimaryButton(
                        text = strings.start + " · " + if (stats.dueCount > 0) {
                            strings.focus
                        } else {
                            strings.exam
                        },
                        onClick = {
                            onOpen(
                                if (stats.dueCount > 0) {
                                    StudySurface.FOCUS
                                } else {
                                    StudySurface.EXAM
                                },
                            )
                        },
                    )
                }
            }
            item(key = "hub-practice", contentType = "hub-section") { HubSectionHeader(strings.hubPractice) }
            item(key = "surface-EXAM", contentType = "surface-card") { SurfaceCard(strings.exam, strings.examBody, stats.cardCount, strings) { onOpen(StudySurface.EXAM) } }
            item(key = "surface-CRAM", contentType = "surface-card") { SurfaceCard(strings.cram, strings.cramBody, stats.cardCount, strings) { onOpen(StudySurface.CRAM) } }
            item(key = "surface-ARENA", contentType = "surface-card") { SurfaceCard(strings.arena, strings.arenaBody, stats.dueCount, strings) { onOpen(StudySurface.ARENA) } }
            item(key = "surface-FOCUS", contentType = "surface-card") { SurfaceCard(strings.focus, strings.focusBody, stats.dueCount, strings) { onOpen(StudySurface.FOCUS) } }
            item(key = "hub-fix", contentType = "hub-section") { HubSectionHeader(strings.hubFixWeak) }
            item(key = "surface-REPAIR", contentType = "surface-card") { SurfaceCard(strings.repairQueue, strings.repairQueueBody, stats.weakCount, strings) { onOpen(StudySurface.REPAIR) } }
            item(key = "surface-LEECHES", contentType = "surface-card") { SurfaceCard(strings.leeches, strings.leechesBody, stats.leechCount, strings) { onOpen(StudySurface.LEECHES) } }
            item(key = "surface-WEAK_SPOTS", contentType = "surface-card") { SurfaceCard(strings.weakSpots, strings.weakSpotsBody, null, strings) { onOpen(StudySurface.WEAK_SPOTS) } }
            item(key = "surface-LEARNING_PATH", contentType = "surface-card") { SurfaceCard(strings.learningPath, strings.learningPathBody, stats.cardCount, strings) { onOpen(StudySurface.LEARNING_PATH) } }
            item(key = "hub-browse", contentType = "hub-section") { HubSectionHeader(strings.hubBrowse) }
            item(key = "surface-TAGS", contentType = "surface-card") { SurfaceCard(strings.tagExplorer, strings.tagExplorerBody, null, strings) { onOpen(StudySurface.TAGS) } }
            item(key = "surface-QUESTION_BANK", contentType = "surface-card") { SurfaceCard(strings.questionBank, strings.questionBankBody, stats.cardCount, strings) { onOpen(StudySurface.QUESTION_BANK) } }
            item(key = "surface-CARD_BROWSER", contentType = "surface-card") { SurfaceCard(strings.cardBrowser, strings.cardBrowserBody, stats.cardCount, strings) { onOpen(StudySurface.CARD_BROWSER) } }
            item(key = "hub-progress", contentType = "hub-section") { HubSectionHeader(strings.hubProgress) }
            item(key = "surface-ACHIEVEMENTS", contentType = "surface-card") { SurfaceCard(strings.achievements, strings.achievementsBody, null, strings) { onOpen(StudySurface.ACHIEVEMENTS) } }
            item(key = "surface-STATS", contentType = "surface-card") { SurfaceCard(strings.stats, strings.statsBody, null, strings) { onOpen(StudySurface.STATS) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudyCardRow(
    card: StudyCard,
    strings: StudyStrings,
    nowMs: Long,
    modifier: Modifier = Modifier,
    onToggleBookmark: ((StudyCard) -> Unit)? = null,
    onToggleSuspended: ((StudyCard) -> Unit)? = null,
) {
    KnowlyCard(
        modifier = modifier, variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
        KnowlyEyebrow(
            "${card.deckTitle} · ${strings.typeLabel(card.question.type.wireName)}" +
                " · ${strings.difficultyLabel(card.question.difficulty.wireName)}",
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Text(card.question.question, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(KnowlySpacing.Md))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            if (card.isDueAt(nowMs)) KnowlyChip(strings.due)
            if (isWeak(card.srs)) KnowlyChip(strings.weak)
            if ((card.srs?.lapses ?: 0) > 0) KnowlyChip(strings.lapses.format(card.srs?.lapses ?: 0))
            if (card.mastered) KnowlyChip(strings.mastered)
            if (card.suspended) KnowlyChip(strings.suspendedLabel)
            card.allTags.take(3).forEach { KnowlyChip(it) }
        }
        if (onToggleBookmark != null || onToggleSuspended != null) {
            Spacer(Modifier.height(KnowlySpacing.Xs))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                if (onToggleBookmark != null) KnowlyChip(
                    text = strings.bookmark, selected = card.bookmarked,
                    onClick = { onToggleBookmark(card) },
                )
                if (onToggleSuspended != null) KnowlyChip(
                    text = if (card.suspended) strings.unsuspend else strings.suspend,
                    selected = card.suspended,
                    onClick = { onToggleSuspended(card) },
                )
            }
        }
    }
}

/**
 * Whole-pool row list for Leeches / Repair: native + preserved
 * exam-grade entries, the same rows Question Bank / Card Browser
 * render. Analytics entries carry no search haystack (see
 * `questionBankEntries(includeSearchHaystack = false)`).
 */
@Composable
private fun EntryList(
    title: String, body: String, entries: List<QuestionBankEntry>,
    strings: StudyStrings, nowMs: Long, modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    onToggleSuspended: ((QuestionBankEntry) -> Unit)? = null,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        item(key = "list-header", contentType = "header") {
            KnowlyPageHeader(title = title, description = body)
        }
        if (header != null) item(key = "list-controls", contentType = "header") { header() }
        if (entries.isEmpty()) {
            item(contentType = "empty") {
                KnowlyEmptyState(
                    title = strings.noCards, body = strings.noCardsBody,
                )
            }
        }
        items(entries, key = { it.key }, contentType = { "pool-entry-row" }) { entry ->
            QuestionBankEntryRow(
                entry, strings, nowMs,
                onToggleSuspended = onToggleSuspended,
            )
        }
    }
}

@Composable
fun LeechesScreen(
    library: StudyLibrary, strings: StudyStrings, nowMs: Long,
    onDrill: (List<QuestionBankEntry>) -> Unit,
    onToggleSuspended: (QuestionBankEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Whole deck pool: an exam-grade leech is listed (and can be
    // paused) here, matching hub/stats leech counts, and drills in
    // the heterogeneous drill sitting beside native leeches.
    // Suspended leeches stay listed but never drill.
    val leeches = remember(library) {
        collectPoolLeeches(
            library.questionBankEntries(includeSearchHaystack = false),
        )
    }
    val leechEntries = remember(leeches) { leeches.map { it.entry } }
    val drillEntries = remember(leeches) {
        leeches.map { it.entry }.filter { !it.suspended }
    }
    EntryList(
        strings.leeches, strings.leechesBody, leechEntries,
        strings, nowMs, modifier,
        header = {
            if (drillEntries.isNotEmpty()) KnowlyButton(
                text = "${strings.start} · ${strings.repairQueue}",
                onClick = { onDrill(drillEntries) },
            )
        },
        onToggleSuspended = onToggleSuspended,
    )
}

@Composable
fun WeakSpotsScreen(
    library: StudyLibrary, strings: StudyStrings, nowMs: Long,
    onDrillConcept: (String) -> Unit, modifier: Modifier = Modifier,
) {
    val spots = remember(library) {
        poolWeakSpots(
            library.progress,
            library.questionBankEntries(includeSearchHaystack = false),
        )
    }
    // Counts and the drill both span the whole pool: an
    // exam-grade-only concept drills. A suspended-only or
    // measured-only row stays listed with its real counts and
    // inert (no click action), never an empty sitting. One set
    // per library, not a scan per row.
    val drillable = remember(library) {
        poolDrillableConcepts(
            library.questionBankEntries(includeSearchHaystack = false),
        )
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        item(contentType = "header") { KnowlyPageHeader(title = strings.weakSpots, description = strings.weakSpotsBody) }
        if (spots.isEmpty()) item(contentType = "empty") {
            KnowlyEmptyState(title = strings.noCards, body = strings.noCardsBody)
        }
        items(spots, key = { it.concept }, contentType = { "weak-spot-row" }) { spot ->
            KnowlyCard(
                onClick = if (spot.concept in drillable) {
                    { onDrillConcept(spot.concept) }
                } else {
                    null
                },
                variant = KnowlyCardVariant.Flat,
                contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
            ) {
                Text(spot.concept, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(KnowlySpacing.Xxs))
                Text(
                    "${strings.accuracy}: ${"%.0f".format(spot.accuracyPercent)}% " +
                        "(${spot.correct}/${spot.total}) · ${strings.weak}: ${spot.weakCards}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
                KnowlyProgressIndicator(
                    progress = { (spot.accuracyPercent / 100.0).toFloat() },
                    contentDescription = "${spot.concept} ${strings.accuracy} " +
                        "${"%.0f".format(spot.accuracyPercent)}%",
                )
            }
        }
    }
}

@Composable
fun TagExplorerScreen(
    library: StudyLibrary, strings: StudyStrings, nowMs: Long,
    onOpenTag: (String) -> Unit, modifier: Modifier = Modifier,
) {
    // Whole deck pool, native + preserved exam-grade, matching the
    // hub/stats counts (Question Bank and Card Browser do the same).
    val tags = remember(library, nowMs) { library.tagStats(nowMs) }
    // The drill spans the whole pool: an exam-grade-only tag
    // drills. A suspended-only tag row stays listed with its real
    // counts and inert (no click action), never an empty sitting.
    // Trimmed, lower-cased keys, matching tagStats' membership.
    val drillable = remember(library) {
        poolDrillableTagKeys(
            library.questionBankEntries(includeSearchHaystack = false),
        )
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        item(contentType = "header") { KnowlyPageHeader(title = strings.tagExplorer, description = strings.tagExplorerBody) }
        if (tags.isEmpty()) item(contentType = "empty") {
            KnowlyEmptyState(title = strings.noCards, body = strings.noCardsBody)
        }
        items(tags, key = { it.tag }, contentType = { "tag-row" }) { tag ->
            KnowlyCard(
                onClick = if (tag.tag.trim().lowercase() in drillable) {
                    { onOpenTag(tag.tag) }
                } else {
                    null
                },
                variant = KnowlyCardVariant.Flat,
                contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
            ) {
                Text(tag.tag, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() })
                Text(
                    "${strings.cards.format(tag.cardCount)} · ${strings.due}: ${tag.dueCount}" +
                        " · ${strings.weak}: ${tag.weakCount} · ${strings.mastered}: ${tag.masteredCount}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuestionBankScreen(
    library: StudyLibrary, strings: StudyStrings, nowMs: Long,
    modifier: Modifier = Modifier,
    onToggleBookmark: ((QuestionBankEntry) -> Unit)? = null,
    onToggleSuspended: ((QuestionBankEntry) -> Unit)? = null,
) {
    var text by remember { mutableStateOf("") }
    var wireType by remember { mutableStateOf<String?>(null) }
    // The bank covers the whole deck pool: native nine-type cards
    // plus preserved exam-grade questions (hub/stats counts already
    // include both). Entries carry precomputed search haystacks, so
    // each keystroke is a substring scan with no per-card joining;
    // derivation happens once per library, not per keystroke.
    val entries = remember(library) { library.questionBankEntries() }
    val typeFilters = remember(entries) { questionBankTypeFilters(entries) }
    val results = remember(entries, text, wireType) {
        queryQuestionBank(entries, text = text, wireType = wireType)
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        item(key = "list-header", contentType = "header") {
            KnowlyPageHeader(
                title = strings.questionBank,
                description = strings.questionBankBody,
            )
        }
        item(key = "list-controls", contentType = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                KnowlySearchField(
                    value = text, onValueChange = { text = it },
                    label = strings.searchCards, modifier = Modifier.fillMaxWidth(),
                    // Web #121: the clear affordance must actually clear
                    // (it renders only with a description, and was dead).
                    clearContentDescription = strings.clearSearch,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                    KnowlyChip(strings.cards.format(results.size), selected = wireType == null,
                        onClick = { wireType = null })
                    typeFilters.forEach { candidate ->
                        KnowlyChip(strings.typeLabel(candidate), selected = wireType == candidate,
                            onClick = { wireType = candidate })
                    }
                }
            }
        }
        if (results.isEmpty()) {
            item(contentType = "empty") {
                val clearable = text.isNotEmpty() || wireType != null
                KnowlyEmptyState(
                    title = strings.noCards, body = strings.noCardsBody,
                    actionText = if (clearable) strings.clearFilters else null,
                    onAction = if (clearable) {
                        { text = ""; wireType = null }
                    } else {
                        null
                    },
                )
            }
        }
        items(results, key = { it.key }, contentType = { "question-bank-row" }) { entry ->
            QuestionBankEntryRow(
                entry, strings, nowMs,
                onToggleBookmark = onToggleBookmark,
                onToggleSuspended = onToggleSuspended,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuestionBankEntryRow(
    entry: QuestionBankEntry,
    strings: StudyStrings,
    nowMs: Long,
    modifier: Modifier = Modifier,
    onToggleBookmark: ((QuestionBankEntry) -> Unit)? = null,
    onToggleSuspended: ((QuestionBankEntry) -> Unit)? = null,
) {
    KnowlyCard(
        modifier = modifier, variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
        KnowlyEyebrow(
            "${entry.deckTitle} \u00b7 ${strings.typeLabel(entry.wireType)}" +
                " \u00b7 ${strings.difficultyLabel(entry.difficulty.wireName)}",
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Text(entry.prompt, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(KnowlySpacing.Md))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            if (entry.isDueAt(nowMs)) KnowlyChip(strings.due)
            if (isWeak(entry.srs)) KnowlyChip(strings.weak)
            if ((entry.srs?.lapses ?: 0) > 0) {
                KnowlyChip(strings.lapses.format(entry.srs?.lapses ?: 0))
            }
            if (entry.mastered) KnowlyChip(strings.mastered)
            if (entry.suspended) KnowlyChip(strings.suspendedLabel)
            entry.tags.take(3).forEach { KnowlyChip(it) }
        }
        if (onToggleBookmark != null || onToggleSuspended != null) {
            Spacer(Modifier.height(KnowlySpacing.Xs))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                if (onToggleBookmark != null) KnowlyChip(
                    text = strings.bookmark, selected = entry.bookmarked,
                    onClick = { onToggleBookmark(entry) },
                )
                if (onToggleSuspended != null) KnowlyChip(
                    text = if (entry.suspended) strings.unsuspend else strings.suspend,
                    selected = entry.suspended,
                    onClick = { onToggleSuspended(entry) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CardBrowserScreen(
    library: StudyLibrary, strings: StudyStrings, nowMs: Long,
    modifier: Modifier = Modifier,
    onToggleBookmark: ((QuestionBankEntry) -> Unit)? = null,
    onToggleSuspended: ((QuestionBankEntry) -> Unit)? = null,
) {
    var flag by remember { mutableStateOf(CardFlag.ANY) }
    var sort by remember { mutableStateOf(CardSort.WEAKEST) }
    // The browser spans the whole deck pool, native + preserved
    // exam-grade, matching the hub count (Question Bank does the
    // same). Entries derive once per library, not per flag/sort tap;
    // flag/sort semantics are queryCards' exactly (queryCardBrowser).
    val entries = remember(library) { library.questionBankEntries() }
    val results = remember(entries, flag, sort, nowMs) {
        queryCardBrowser(entries, flag = flag, sort = sort, nowMs = nowMs)
    }
    val clearable = flag != CardFlag.ANY || sort != CardSort.WEAKEST
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        item(key = "list-header", contentType = "header") {
            KnowlyPageHeader(
                title = strings.cardBrowser,
                description = strings.cardBrowserBody,
            )
        }
        item(key = "list-controls", contentType = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                    CardFlag.entries.forEach { candidate ->
                        KnowlyChip(strings.flagLabel(candidate.name), selected = flag == candidate,
                            onClick = { flag = candidate })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                    CardSort.entries.forEach { candidate ->
                        KnowlyChip(strings.sortLabel(candidate.name), selected = sort == candidate,
                            onClick = { sort = candidate })
                    }
                }
            }
        }
        if (results.isEmpty()) {
            item(contentType = "empty") {
                KnowlyEmptyState(
                    title = strings.noCards, body = strings.noCardsBody,
                    actionText = if (clearable) strings.clearFilters else null,
                    onAction = if (clearable) {
                        { flag = CardFlag.ANY; sort = CardSort.WEAKEST }
                    } else {
                        null
                    },
                )
            }
        }
        items(results, key = { it.key }, contentType = { "card-browser-row" }) { entry ->
            QuestionBankEntryRow(
                entry, strings, nowMs,
                onToggleBookmark = onToggleBookmark,
                onToggleSuspended = onToggleSuspended,
            )
        }
    }
}

/**
 * Exam / Cram / Arena / Focus queue preview over the whole pool:
 * the selected queue (native + preserved exam-grade) is listed
 * before the sitting, and Start carries the whole queue into the
 * heterogeneous mode sitting exactly as shown — an exam-grade-only
 * queue starts too.
 */
@Composable
private fun ModeQueueScreen(
    title: String, body: String, queue: List<QuestionBankEntry>,
    strings: StudyStrings, nowMs: Long,
    onStart: (List<QuestionBankEntry>) -> Unit,
    modifier: Modifier = Modifier,
    extraHeader: (@Composable () -> Unit)? = null,
) {
    EntryList(
        title, body, queue, strings, nowMs, modifier,
        header = {
            extraHeader?.invoke()
            if (queue.isNotEmpty()) KnowlyButton(
                text = strings.start,
                onClick = { onStart(queue) },
            )
        },
    )
}

/**
 * Assembled exam paper preview: assembly spans native +
 * preserved exam-grade questions (stratified by difficulty band
 * and type), the paper is listed before the sitting, and Start
 * carries the whole paper exactly as shown.
 */
@Composable
fun ExamQueueScreen(
    library: StudyLibrary, strings: StudyStrings, nowMs: Long,
    seed: Int, onStart: (List<QuestionBankEntry>) -> Unit, modifier: Modifier = Modifier,
    count: Int = 30,
) {
    val queue = remember(library, seed, count) {
        poolAssembleExam(
            library.questionBankEntries(includeSearchHaystack = false),
            ExamBlueprint(count = count, seed = seed),
        )
    }
    ModeQueueScreen(
        strings.exam, strings.examBody, queue, strings, nowMs,
        onStart = onStart, modifier = modifier,
    )
}

@Composable
fun CramQueueScreen(
    library: StudyLibrary, strings: StudyStrings, nowMs: Long,
    seed: Int, onStart: (List<QuestionBankEntry>) -> Unit, modifier: Modifier = Modifier,
    order: CramOrder = CramOrder.RANDOM, count: Int = 20,
) {
    val queue = remember(library, seed, order, count) {
        poolCramQueue(
            library.questionBankEntries(includeSearchHaystack = false),
            order, count, seed,
        )
    }
    ModeQueueScreen(
        strings.cram, strings.cramBody, queue, strings, nowMs,
        onStart = onStart, modifier = modifier,
    )
}

@Composable
fun ArenaQueueScreen(
    library: StudyLibrary, strings: StudyStrings, nowMs: Long,
    seed: Int, onStart: (List<QuestionBankEntry>) -> Unit, modifier: Modifier = Modifier,
    count: Int = 20,
) {
    val queue = remember(library, nowMs, seed, count) {
        poolArenaQueue(
            library.questionBankEntries(includeSearchHaystack = false),
            nowMs, count, seed,
        )
    }
    ModeQueueScreen(
        strings.arena, strings.arenaBody, queue, strings, nowMs,
        onStart = onStart, modifier = modifier,
    )
}

@Composable
fun FocusQueueScreen(
    library: StudyLibrary, strings: StudyStrings, nowMs: Long,
    onStart: (List<QuestionBankEntry>, SittingConfig) -> Unit,
    modifier: Modifier = Modifier,
    count: Int = 50,
) {
    val queue = remember(library, nowMs, count) {
        poolFocusQueue(
            library.questionBankEntries(includeSearchHaystack = false),
            nowMs, count,
        )
    }
    // Web block lengths (focus.tsx): focus 5–120, short 1–30,
    // long 5–60, rounds 2–8; defaults 25/5/15/4. Session state,
    // like web — chosen lengths ride the sitting config (and its
    // snapshot), they are not a persisted setting.
    var focusMin by remember { mutableStateOf(25) }
    var shortMin by remember { mutableStateOf(5) }
    var longMin by remember { mutableStateOf(15) }
    var rounds by remember { mutableStateOf(4) }
    ModeQueueScreen(
        strings.focus, strings.focusBody, queue, strings, nowMs,
        onStart = { entries ->
            onStart(
                entries,
                SittingConfig(
                    SittingMode.FOCUS,
                    focusWorkMs = focusMin * 60_000L,
                    focusBreakMs = shortMin * 60_000L,
                    focusLongBreakMs = longMin * 60_000L,
                    focusRoundsBeforeLongBreak = rounds,
                ),
            )
        },
        modifier = modifier,
        extraHeader = {
            Text(
                strings.blockLengths,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(KnowlySpacing.Sm))
            FocusLengthRow(
                strings, strings.focusMinutes, focusMin, "min",
                min = 5, max = 120, onChange = { focusMin = it },
            )
            FocusLengthRow(
                strings, strings.shortBreakMinutes, shortMin, "min",
                min = 1, max = 30, onChange = { shortMin = it },
            )
            FocusLengthRow(
                strings, strings.longBreakMinutes, longMin, "min",
                min = 5, max = 60, onChange = { longMin = it },
            )
            FocusLengthRow(
                strings, strings.roundsToLongBreak, rounds, "x",
                min = 2, max = 8, onChange = { rounds = it },
            )
            Spacer(Modifier.height(KnowlySpacing.Md))
        },
    )
}

@Composable
fun RepairQueueScreen(
    library: StudyLibrary, strings: StudyStrings, nowMs: Long,
    onStart: (List<QuestionBankEntry>) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Whole deck pool, ranked together; Start carries the whole
    // ranked queue into the heterogeneous drill sitting.
    val queue = remember(library, nowMs) {
        poolRepairQueue(
            library.questionBankEntries(includeSearchHaystack = false),
            library.progress, nowMs,
        )
    }
    val queueEntries = remember(queue) { queue.map { it.entry } }
    EntryList(
        strings.repairQueue, strings.repairQueueBody, queueEntries,
        strings, nowMs, modifier,
        header = {
            if (queueEntries.isNotEmpty()) KnowlyButton(
                text = strings.start,
                onClick = { onStart(queueEntries) },
            )
        },
    )
}

@Composable
fun LearningPathScreen(
    path: LearningPath, strings: StudyStrings,
    onStartNode: (List<String>) -> Unit, modifier: Modifier = Modifier,
    /**
     * Whether an AVAILABLE node can actually start a drill. Path
     * derivation and the drill both span the whole pool, so the
     * shell passes false only when no node entry is drillable
     * (all suspended / vanished): listed, inert, never empty.
     */
    canStartNode: (PathNode) -> Boolean = { true },
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        item(contentType = "header") {
            KnowlyPageHeader(title = strings.learningPath, description = path.title)
            Spacer(Modifier.height(KnowlySpacing.Xs))
            KnowlyProgressIndicator(
                progress = { path.fraction.toFloat() },
                contentDescription = "${strings.learningPath} ${"%.0f".format(path.fraction * 100)}%",
            )
        }
        if (path.nodes.isEmpty()) item(contentType = "empty") {
            KnowlyEmptyState(title = strings.noCards, body = strings.noCardsBody)
        }
        items(path.nodes, key = { it.id }, contentType = { "path-node-row" }) { node ->
            KnowlyCard(
                onClick = if (node.state == PathNodeState.AVAILABLE &&
                    canStartNode(node)
                ) ({ onStartNode(node.cardKeys) }) else null,
                variant = KnowlyCardVariant.Flat,
                contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
            ) {
                KnowlyEyebrow(strings.pathStateLabel(node.state.name))
                Text(node.title, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() })
                Text(
                    "${node.doneCards}/${node.totalCards} · ${strings.weak}: ${node.weakCards}" +
                        " · ~${node.estimatedMinutes} min",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
                KnowlyProgressIndicator(progress = { node.fraction.toFloat() })
            }
        }
    }
}

@Composable
fun AchievementsScreen(
    achievements: List<AchievementState>, strings: StudyStrings,
    modifier: Modifier = Modifier,
) {
    // Web #121: All / Unlocked / Locked filter with an empty-state
    // recovery; locked cards say so instead of only fading.
    var filter by remember { mutableStateOf(AchievementFilter.ALL) }
    val visible = remember(achievements, filter) {
        filterAchievements(achievements, filter)
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        item(contentType = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                KnowlyPageHeader(title = strings.achievements)
                Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                    KnowlyChip(
                        strings.filterAll,
                        selected = filter == AchievementFilter.ALL,
                        onClick = { filter = AchievementFilter.ALL },
                    )
                    KnowlyChip(
                        strings.filterUnlocked,
                        selected = filter == AchievementFilter.UNLOCKED,
                        onClick = { filter = AchievementFilter.UNLOCKED },
                    )
                    KnowlyChip(
                        strings.filterLocked,
                        selected = filter == AchievementFilter.LOCKED,
                        onClick = { filter = AchievementFilter.LOCKED },
                    )
                }
            }
        }
        if (visible.isEmpty()) item(contentType = "empty") {
            KnowlyEmptyState(
                title = strings.noAchievementsMatch,
                body = strings.noAchievementsMatchBody,
                actionText = strings.showAll,
                onAction = { filter = AchievementFilter.ALL },
            )
        }
        items(visible, key = { it.id }, contentType = { "achievement-row" }) { achievement ->
            KnowlyCard(
                variant = KnowlyCardVariant.Flat,
                contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                    Text(
                        strings.achievementTitle(achievement.id),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    KnowlyChip(if (achievement.unlocked) strings.correct else strings.locked)
                }
                Spacer(Modifier.height(KnowlySpacing.Xs))
                KnowlyProgressIndicator(
                    progress = { achievement.fraction.toFloat() },
                    contentDescription = "${strings.achievementTitle(achievement.id)} " +
                        "${achievement.current} / ${achievement.target}",
                )
                Text("${achievement.current} / ${achievement.target}",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(stats: LibraryStats, strings: StudyStrings, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        item(contentType = "header") { KnowlyPageHeader(title = strings.stats) }
        item(contentType = "summary") {
            KnowlyCard(
                contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    KnowlyKpi(stats.level.toString(), strings.level)
                    KnowlyKpi(stats.lifetimeXp.toString(), strings.xp)
                    KnowlyKpi("${"%.0f".format(stats.accuracyPercent)}%", strings.accuracy)
                    KnowlyKpi(stats.streak.toString(), strings.streak)
                }
                Spacer(Modifier.height(KnowlySpacing.Lg))
                KnowlyProgressIndicator(
                    progress = {
                        if (stats.xpNeededForLevel <= 0) 0f
                        else (stats.xpIntoLevel.toFloat() / stats.xpNeededForLevel)
                    },
                    contentDescription = "${strings.level} ${stats.level}, " +
                        "${stats.xpIntoLevel} / ${stats.xpNeededForLevel} ${strings.xp}",
                )
            }
        }
        item(contentType = "forecast") {
            KnowlyCard(
                contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
            ) {
                Text(strings.due, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() })
                Text(
                    stats.forecast7Days.joinToString(" · "),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.semantics {
                        contentDescription = "${strings.due}: " +
                            stats.forecast7Days.joinToString(", ")
                    },
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
                stats.stageCounts.forEach { (stage, count) ->
                    Text("${strings.stageLabel(stage.wireName)}: $count", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        items(stats.subjects, key = { it.subject }, contentType = { "subject-row" }) { subject ->
            KnowlyCard(
                variant = KnowlyCardVariant.Flat,
                contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
            ) {
                Text(subject.subject, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() })
                Text(
                    "${strings.cards.format(subject.cards)} · ${strings.due}: ${subject.due}" +
                        " · ${strings.weak}: ${subject.weak} · ${strings.mastered}: ${subject.mastered}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

// ----------------------------------------------------------------- sitting

/**
 * Sitting UI for every mode. The parent owns [state] and a 1s timer
 * calling `tick(nowMs)`; this screen renders and emits intents.
 * The tick arrives as [nowMsProvider], a deferred read invoked
 * only by the countdown text, so a tick recomposes that one Text
 * instead of the whole sitting (question card, controls, jump
 * grid) every second.
 * Exam: draft-on-change, flag, jump grid, submit. Others: Check →
 * feedback (live region) → Next. Arena shows lives/combo/countdown,
 * Focus shows the break surface. Results replace the question.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SittingScreen(
    state: SittingState,
    strings: StudyStrings,
    nowMsProvider: () -> Long,
    onDraft: (AnswerSubmission) -> Unit,
    onAnswer: (AnswerSubmission) -> Unit,
    onSkip: () -> Unit,
    onNext: () -> Unit,
    onFlag: () -> Unit,
    onGoTo: (Int) -> Unit,
    onSubmitExam: () -> Unit,
    onFinishEarly: () -> Unit,
    onResume: () -> Unit = {},
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    onSkipPhase: () -> Unit = {},
    chimeOn: Boolean = true,
    onToggleChime: () -> Unit = {},
) {
    var pending by remember(state.index, state.phase) {
        mutableStateOf<AnswerSubmission?>(null)
    }
    // Derivations that do not depend on the clock must not re-run
    // when state changes (presentation
    // shuffle, queue/attempt set building, result aggregation).
    val distinctTotal = remember(state.queue) {
        state.queue.map { it.key }.toSet().size
    }
    val presented = remember(
        state.sessionId, state.index, state.current?.key,
        state.current?.question, state.config.seed,
    ) { state.currentPresentation() }
    val unanswered = remember(state.queue, state.attempts, state.drafts) {
        state.unansweredCount
    }
    val sittingResult = remember(state.attempts, state.queue, state.phase) {
        if (state.isComplete) state.result() else null
    }
    val reviewAttempts = remember(state.attempts) {
        state.attempts.filter { it.firstAttempt }
    }
    val reviewByKey = remember(state.queue) {
        state.queue.associateBy { it.key }
    }
    // One question in focus; Check/Next/Submit pinned below with
    // safe insets instead of scrolling with the options.
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg),
    ) {
        item(contentType = "header") {
            val title = when (state.config.mode) {
                SittingMode.EXAM -> strings.exam
                SittingMode.CRAM -> strings.cram
                SittingMode.ARENA -> strings.arena
                SittingMode.FOCUS -> strings.focus
                SittingMode.REPAIR -> strings.repairQueue
            }
            KnowlyEyebrow(strings.hubEyebrow)
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                title, style = KnowlyTextStyles.SectionTitle,
                modifier = Modifier.semantics { heading() },
            )
            if (distinctTotal > 0 && !state.isComplete) {
                Spacer(Modifier.height(KnowlySpacing.Md))
                Text(
                    strings.questionOf.format(
                        minOf(state.index + 1, state.queue.size), state.queue.size,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
                KnowlyProgressIndicator(
                    progress = {
                        if (state.queue.isEmpty()) 0f
                        else state.index.toFloat() / state.queue.size
                    },
                )
            }
            Spacer(Modifier.height(KnowlySpacing.Sm))
            SittingCountdownText(state, strings, nowMsProvider)
            if (state.config.mode == SittingMode.FOCUS &&
                !state.isComplete
            ) {
                Spacer(Modifier.height(KnowlySpacing.Sm))
                FocusPhaseControls(
                    strings = strings,
                    round = state.focusRound,
                    roundsBeforeLongBreak =
                        state.config.focusRoundsBeforeLongBreak,
                    chimeOn = chimeOn,
                    onToggleChime = onToggleChime,
                    onSkipPhase = onSkipPhase,
                )
            }
            if (state.config.mode == SittingMode.ARENA && !state.isComplete) {
                Spacer(Modifier.height(KnowlySpacing.Sm))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    KnowlyChip(strings.livesLeft.format(state.livesLeft))
                    KnowlyChip(strings.combo.format(state.combo))
                    KnowlyChip("${strings.score}: ${state.score}")
                }
            }
        }

        when {
            state.isComplete && sittingResult != null -> item(contentType = "result") {
                val result = sittingResult
                KnowlyCard(
                    contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
                ) {
                    Text(strings.results, style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() })
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                    ) {
                        KnowlyKpi("${result.correct}/${result.total}", strings.correct)
                        KnowlyKpi("${"%.0f".format(result.accuracyPercent)}%", strings.accuracy)
                        KnowlyKpi(result.xpEarned.toString(), strings.xpEarned)
                    }
                    result.passed?.let { passed ->
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        KnowlyChip(if (passed) strings.passed else strings.notPassed)
                    }
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                    KnowlyPrimaryButton(text = strings.next, onClick = onDone)
                }
                Spacer(Modifier.height(KnowlySpacing.Lg))
                Text(strings.reviewAnswers, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() })
            }
            state.phase == SittingPhase.BREAK -> item(contentType = "empty") {
                KnowlyEmptyState(
                    title = strings.breakTime, body = strings.breakBody,
                    icon = KnowlyIcons.Clock,
                )
                Spacer(Modifier.height(KnowlySpacing.Lg))
                KnowlyPrimaryButton(text = strings.resume, onClick = onResume)
                Spacer(Modifier.height(KnowlySpacing.Sm))
                KnowlyButton(
                    text = strings.finishEarly, variant = KnowlyButtonVariant.Outline,
                    onClick = onFinishEarly,
                )
            }
            else -> {
                val card = state.current
                if (presented == null || card == null) {
                    item(contentType = "empty") { KnowlyEmptyState(title = strings.noCards, body = strings.noCardsBody) }
                } else {
                    item(contentType = "question-card") {
                        KnowlyCard(
                            contentPadding =
                                PaddingValues(KnowlySpacing.CardPaddingRoomy),
                        ) {
                            KnowlyEyebrow(
                                "${card.deckTitle} · " +
                                    strings.typeLabel(card.question.type.wireName) +
                                    " · " +
                                    strings.difficultyLabel(
                                        card.question.difficulty.wireName,
                                    ),
                            )
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            Text(card.question.question,
                                style = KnowlyTextStyles.SectionTitle)
                            // Hint is revealed on demand, like Home/Reader,
                            // never shown by default (QA SS-D6).
                            card.question.hint?.takeIf { it.isNotBlank() }
                                ?.let { hint ->
                                    var hintShown by remember(card.key) {
                                        mutableStateOf(false)
                                    }
                                    Spacer(Modifier.height(KnowlySpacing.Md))
                                    if (hintShown) {
                                        Text(
                                            strings.hintLabel.format(hint),
                                            style = MaterialTheme.typography
                                                .bodyMedium,
                                            modifier = Modifier.semantics {
                                                liveRegion =
                                                    LiveRegionMode.Polite
                                            },
                                        )
                                    } else {
                                        KnowlyButton(
                                            text = strings.showHint,
                                            variant = KnowlyButtonVariant.Ghost,
                                            onClick = { hintShown = true },
                                        )
                                    }
                                }
                            Spacer(Modifier.height(KnowlySpacing.SectionGap))
                            val lastAttempt = state.attempts.lastOrNull()
                            QuestionInput(
                                presented = presented, strings = strings,
                                enabled = state.phase == SittingPhase.ANSWERING,
                                revealedCorrect = if (state.phase == SittingPhase.FEEDBACK)
                                    lastAttempt?.correct else null,
                                onChange = { submission ->
                                    pending = submission
                                    if (state.config.mode == SittingMode.EXAM &&
                                        submission != null
                                    ) onDraft(submission)
                                },
                            )
                        }
                    }
                    if (state.phase == SittingPhase.FEEDBACK) {
                        item(contentType = "feedback") {
                            val attempt = state.attempts.lastOrNull()
                            val feedback = when {
                                attempt == null -> ""
                                attempt.skipped -> strings.skipped
                                attempt.correct -> strings.correct
                                else -> strings.incorrect
                            }
                            KnowlyCard(
                                contentPadding =
                                    PaddingValues(KnowlySpacing.CardPaddingRoomy),
                            ) {
                                Text(
                                    feedback, style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.semantics {
                                        liveRegion = LiveRegionMode.Polite
                                        heading()
                                    },
                                )
                                card.question.explanation?.takeIf { it.isNotBlank() }?.let {
                                    Spacer(Modifier.height(KnowlySpacing.Md))
                                    Text(it, style = MaterialTheme.typography.bodyLarge)
                                }
                                if (!attempt?.correct.orFalse()) {
                                    Spacer(Modifier.height(KnowlySpacing.Md))
                                    Text(
                                        card.question.canonicalAnswer(),
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                }
                            }
                        }
                    } else {
                        item(contentType = "controls") {
                            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                                if (state.config.mode == SittingMode.EXAM) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                                        KnowlyChip(
                                            text = if (card.key in state.flagged)
                                                strings.flagged else strings.flag,
                                            selected = card.key in state.flagged,
                                            onClick = onFlag,
                                        )
                                        KnowlyChip(
                                            text = "${strings.unanswered}: $unanswered",
                                        )
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                                        state.queue.indices.forEach { position ->
                                            val key = state.queue[position].key
                                            KnowlyChip(
                                                text = (position + 1).toString() +
                                                    if (key in state.flagged)
                                                        " · ${strings.flagged}"
                                                    else "",
                                                selected = position == state.index,
                                                onClick = { onGoTo(position) },
                                            )
                                        }
                                    }
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                                    ) {
                                        KnowlyButton(
                                            text = strings.previous,
                                            variant = KnowlyButtonVariant.Outline,
                                            enabled = state.index > 0,
                                            onClick = { onGoTo(state.index - 1) },
                                        )
                                        KnowlyButton(
                                            text = strings.next,
                                            variant = KnowlyButtonVariant.Outline,
                                            enabled = state.index < state.queue.size - 1,
                                            onClick = { onGoTo(state.index + 1) },
                                        )
                                    }
                                } else {
                                    // Check/Skip live in the pinned bar.
                                    KnowlyButton(
                                        text = strings.finishEarly,
                                        variant = KnowlyButtonVariant.Outline,
                                        onClick = onFinishEarly,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (state.isComplete) {
            items(reviewAttempts, key = { it.eventId }, contentType = { "review-row" }) { attempt ->
                val card = reviewByKey[attempt.cardKey]
                if (card != null) KnowlyCard(
                variant = KnowlyCardVariant.Flat,
                contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
            ) {
                    KnowlyEyebrow(
                        when {
                            attempt.skipped -> strings.skipped
                            attempt.correct -> strings.correct
                            else -> strings.incorrect
                        },
                    )
                    Text(card.question.question, style = MaterialTheme.typography.bodyLarge)
                    Text(card.question.canonicalAnswer(),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    if (!state.isComplete && state.phase != SittingPhase.BREAK &&
        presented != null && state.current != null
    ) {
        val palette = LocalKnowlyPalette.current
        Column(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .background(palette.background)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(palette.border),
            )
            Column(
                modifier = Modifier.padding(
                    start = KnowlySpacing.GutterCompact,
                    end = KnowlySpacing.GutterCompact,
                    top = KnowlySpacing.Sm,
                    bottom = KnowlySpacing.Md,
                ),
            ) {
                when {
                    state.phase == SittingPhase.FEEDBACK ->
                        KnowlyPrimaryButton(text = strings.next, onClick = onNext)
                    state.config.mode == SittingMode.EXAM ->
                        KnowlyPrimaryButton(
                            text = strings.submitExam, onClick = onSubmitExam,
                        )
                    LocalDensity.current.fontScale > 1.3f ->
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Xs),
                        ) {
                            KnowlyPrimaryButton(
                                text = strings.check, enabled = pending != null,
                                onClick = { pending?.let(onAnswer) },
                            )
                            KnowlyButton(
                                text = strings.skipped,
                                variant = KnowlyButtonVariant.Ghost,
                                fillWidth = true,
                                onClick = onSkip,
                            )
                        }
                    else -> Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KnowlyButton(
                            text = strings.skipped,
                            variant = KnowlyButtonVariant.Ghost,
                            onClick = onSkip,
                        )
                        KnowlyPrimaryButton(
                            text = strings.check, enabled = pending != null,
                            onClick = { pending?.let(onAnswer) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
    }
}

private fun Boolean?.orFalse(): Boolean = this == true

/**
 * Countdown line (overall deadline, else Arena per-question
 * clock). The only composable in the sitting that reads the
 * tick, so each second recomposes this one Text. Sittings with
 * no clock (untimed, or already complete) never subscribe.
 */
@Composable
private fun SittingCountdownText(
    state: SittingState,
    strings: StudyStrings,
    nowMsProvider: () -> Long,
) {
    val hasClock = !state.isComplete && (state.deadlineMs != null ||
        (state.config.mode == SittingMode.ARENA &&
            state.phase == SittingPhase.ANSWERING))
    if (!hasClock) return
    val nowMs = nowMsProvider()
    val remaining = state.remainingMs(nowMs)
        ?: state.questionRemainingMs(nowMs)
        ?: return
    Text(
        strings.timeLeft.format(formatClock(remaining)),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics {
            contentDescription = strings.timeLeft.format(formatClock(remaining))
        },
    )
}
