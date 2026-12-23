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
import io.github.frxdwashere.knowly.feature.home.BookmarksNotesScreen
import io.github.frxdwashere.knowly.feature.home.LabelsScreen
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
    var reloadTick by remember(profile) { mutableIntStateOf(0) }
    LaunchedEffect(profile, deckIds, reloadTick) {
        decks = try {
            deckIds.mapNotNull { repository.deck(profile, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    BookmarksNotesScreen(
        decks = decks,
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
 * (summaries in hand) + courses + modules (structured library);
 * papers carry labels in their blob and are peeled on delete in
 * the repository, but Android has no paper shelf surface to count
 * from, so they are not counted here rather than guessed.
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
                structured.modules.map { it.labelIds }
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
