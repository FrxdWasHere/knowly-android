package io.github.frxdwashere.knowly

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import io.github.frxdwashere.knowly.core.domain.BinderLabelLogic
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.TimetableSlot
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.PaperSummary
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.feature.home.BookmarksNotesScreen
import io.github.frxdwashere.knowly.feature.home.LabelsScreen
import io.github.frxdwashere.knowly.feature.home.PapersScreen
import io.github.frxdwashere.knowly.feature.home.TimetableScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Shell hosts for the Bookmarks & Notes hub and Timetable (web
 * `/bookmarks`, `/timetable`). Loading is fail-soft: a failed deck
 * load shows the empty hub rather than crashing the shell, and
 * every mutation reloads from the repository so the screen always
 * shows persisted state (undo included).
 */
@Composable
internal fun BookmarksRoute(
    repository: KnowlyRepository,
    profile: AppProfile,
    deckIds: List<String>,
    isDemo: Boolean,
    onBack: () -> Unit,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var decks by remember(profile) { mutableStateOf<List<Deck>>(emptyList()) }
    var preserved by remember(profile) {
        mutableStateOf<List<PreservedExamQuestion>>(emptyList())
    }
    var reloadTick by remember(profile) { mutableIntStateOf(0) }
    LaunchedEffect(profile, deckIds, reloadTick) {
        // Batch deckPools() seam: decks and their exam-grade
        // pools from one snapshot. Exam-grade questions join
        // the hub by question id, exactly as native ones;
        // without this a starred essay was invisible here while
        // Card Browser showed it bookmarked. Only the requested
        // decks' pools surface (previously every deck's did).
        try {
            val pools = repository.deckPools(profile, deckIds)
            decks = deckIds.mapNotNull { pools[it]?.deck }
            preserved = deckIds.flatMap {
                pools[it]?.preserved.orEmpty()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            decks = emptyList()
            preserved = emptyList()
        }
    }
    BookmarksNotesScreen(
        decks = decks,
        preserved = preserved,
        readOnly = isDemo,
        onBack = onBack,
        onOpenDeck = onOpenDeck,
        onStudyDeck = onStudyDeck,
        onSetBookmarked = { deckId, questionId, bookmarked ->
            scope.launch {
                runCatching {
                    repository.setBookmarked(
                        profile, deckId, questionId, bookmarked,
                    )
                }
                reloadTick++
            }
        },
        onSetNote = { deckId, questionId, note ->
            scope.launch {
                runCatching {
                    repository.setQuestionNote(
                        profile, deckId, questionId, note,
                    )
                }
                reloadTick++
            }
        },
    )
}

@Composable
internal fun TimetableRoute(
    repository: KnowlyRepository,
    profile: AppProfile,
    deckOptions: List<Pair<String, String>>,
    isDemo: Boolean,
    onBack: () -> Unit,
    onOpenDeck: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var slots by remember(profile) {
        mutableStateOf<List<TimetableSlot>>(emptyList())
    }
    var reloadTick by remember(profile) { mutableIntStateOf(0) }
    LaunchedEffect(profile, reloadTick) {
        slots = try {
            repository.timetableSlots(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    TimetableScreen(
        slots = slots,
        deckOptions = deckOptions,
        readOnly = isDemo,
        onBack = onBack,
        onSaveSlots = { next ->
            // Optimistic: the editor already validated; reload then
            // confirms persisted state (demo writes are refused).
            slots = next
            scope.launch {
                runCatching { repository.saveTimetableSlots(profile, next) }
                reloadTick++
            }
        },
        onOpenDeck = onOpenDeck,
    )
}

/**
 * Binder Labels manager host (web `/labels`). Counts cover decks
 * (summaries in hand) + courses + modules (structured library) +
 * past papers (shelf summaries) — every carrier the picker can
 * stick a label on.
 */
@Composable
internal fun LabelsRoute(
    repository: KnowlyRepository,
    profile: AppProfile,
    deckLabelIds: List<List<String>>,
    isDemo: Boolean,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var labels by remember(profile) {
        mutableStateOf<List<BinderLabel>>(
            emptyList(),
        )
    }
    var structuredLabelIds by remember(profile) {
        mutableStateOf<List<List<String>>>(emptyList())
    }
    var reloadTick by remember(profile) { mutableIntStateOf(0) }
    LaunchedEffect(profile, reloadTick) {
        labels = try {
            repository.binderLabels(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        structuredLabelIds = try {
            val structured = repository.structuredLibrary(profile)
            structured.courses.map { it.labelIds } +
                structured.modules.map { it.labelIds } +
                repository.paperSummaries(profile)
                    .map { it.labelIds }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    val counts = labels.associate { label ->
        label.id to BinderLabelLogic.stuckCount(
            label.id, deckLabelIds, structuredLabelIds,
        )
    }
    LabelsScreen(
        labels = labels,
        counts = counts,
        readOnly = isDemo,
        onBack = onBack,
        onSaveLabels = { next ->
            labels = next
            scope.launch {
                runCatching { repository.saveBinderLabels(profile, next) }
                reloadTick++
            }
        },
        onDeleteLabel = { labelId ->
            labels = labels.filter { it.id != labelId }
            scope.launch {
                runCatching {
                    repository.deleteBinderLabel(profile, labelId)
                }
                reloadTick++
            }
        },
    )
}

/**
 * Past-paper shelf host (web `/papers`). Papers and labels load
 * fail-soft; label toggles, sitting logs/removals and paper
 * deletion write through the repository, then reload so the
 * shelf always shows persisted state.
 */
@Composable
internal fun PapersRoute(
    repository: KnowlyRepository,
    profile: AppProfile,
    isDemo: Boolean,
    onBack: () -> Unit,
    onManageLabels: () -> Unit,
    onReprint: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var papers by remember(profile) {
        mutableStateOf<List<PaperSummary>>(emptyList())
    }
    var labels by remember(profile) {
        mutableStateOf<List<BinderLabel>>(emptyList())
    }
    var reloadTick by remember(profile) { mutableIntStateOf(0) }
    LaunchedEffect(profile, reloadTick) {
        papers = try {
            repository.paperSummaries(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        labels = try {
            repository.binderLabels(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    PapersScreen(
        papers = papers,
        binderLabels = labels,
        readOnly = isDemo,
        onBack = onBack,
        onSetPaperLabelIds = { paperId, labelIds ->
            // Optimistic: picker toggles apply at once; the reload
            // confirms persisted state (demo writes are refused
            // and the picker is hidden there anyway).
            papers = papers.map { paper ->
                if (paper.id == paperId) {
                    paper.copy(labelIds = labelIds)
                } else {
                    paper
                }
            }
            scope.launch {
                runCatching {
                    repository.setPaperLabelIds(
                        profile, paperId, labelIds,
                    )
                }
                reloadTick++
            }
        },
        onManageLabels = onManageLabels,
        onLogSitting = { paperId, score, minutes, notes ->
            scope.launch {
                runCatching {
                    repository.addPaperSitting(
                        profile, paperId, score, minutes, notes,
                    )
                }
                reloadTick++
            }
        },
        onRemoveSitting = { paperId, sittingId ->
            scope.launch {
                runCatching {
                    repository.removePaperSitting(
                        profile, paperId, sittingId,
                    )
                }
                reloadTick++
            }
        },
        onDeletePaper = { paperId ->
            scope.launch {
                runCatching {
                    repository.deletePaper(profile, paperId)
                }
                reloadTick++
            }
        },
        onReprint = onReprint,
    )
}
