package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.TimetableLogic
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.TimetableSlot
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import java.util.Calendar
import java.util.UUID
import kotlinx.coroutines.delay

/**
 * Bookmarks & Notes hub (web `/bookmarks`) and Timetable (web
 * `/timetable`) — the two web surfaces Android was missing. Both
 * are pure over loaded data; the shell owns persistence through
 * the repository (deck bookmarks/notes, `state:timetable` blob).
 */

/**
 * One Bookmarks & Notes row, native or preserved exam-grade.
 * Bookmark/note state joins by question id in the owning deck for
 * both pools, so an exam-grade question the learner starred in
 * Card Browser / Question Bank must surface here too — a native-only
 * derivation silently hid it (and its note) from the hub.
 */
data class BookmarkEntry(
    val deckId: String,
    val deckTitle: String,
    val questionId: QuestionId,
    val prompt: String,
    val answer: String,
    val explanation: String?,
    val note: String,
    val bookmarked: Boolean,
    val examGrade: Boolean = false,
) {
    val key: String get() = "$deckId:${questionId.value}"
}

/**
 * Web entry derivation: bookmarked OR noted, deck order preserved.
 * Per deck, native questions in authored order, then that deck's
 * preserved exam-grade questions in authored-position order (the
 * Question Bank grouping; native questions carry no full-pool index
 * to interleave by). Duplicate preserved refs and refs colliding
 * with a native id never double-list; refs to a deck not in [decks]
 * are excluded.
 */
fun bookmarkEntries(
    decks: List<Deck>,
    preserved: List<PreservedExamQuestion> = emptyList(),
): List<BookmarkEntry> {
    val preservedByDeck = preserved
        .filter { it.container == "deck" }
        .groupBy { it.containerId }
    return decks.flatMap { deck ->
        val nativeIds = deck.questions.mapTo(HashSet()) { it.id }
        val native = deck.questions.mapNotNull { question ->
            val bookmarked = question.id in deck.bookmarks
            val note = deck.notes[question.id].orEmpty()
            if (bookmarked || note.isNotBlank()) {
                BookmarkEntry(
                    deckId = deck.id.value,
                    deckTitle = deck.title,
                    questionId = question.id,
                    prompt = question.question,
                    answer = question.answer,
                    explanation = question.explanation,
                    note = note,
                    bookmarked = bookmarked,
                )
            } else {
                null
            }
        }
        val seen = HashSet<QuestionId>()
        val exam = preservedByDeck[deck.id.value].orEmpty()
            .filter { QuestionId(it.question.id) !in nativeIds }
            .filter { seen.add(QuestionId(it.question.id)) }
            .sortedWith(
                compareBy<PreservedExamQuestion> {
                    it.position ?: Int.MAX_VALUE
                },
            )
            .mapNotNull { ref ->
                val questionId = QuestionId(ref.question.id)
                val bookmarked = questionId in deck.bookmarks
                val note = deck.notes[questionId].orEmpty()
                if (!bookmarked && note.isBlank()) {
                    null
                } else {
                    val q = ref.question
                    BookmarkEntry(
                        deckId = deck.id.value,
                        deckTitle = deck.title,
                        questionId = questionId,
                        prompt = q.question,
                        // Self-marked types may carry no canonical
                        // answer; show what the learner marks
                        // against instead of a blank answer block.
                        answer = q.answer.ifBlank {
                            q.correctOptions.joinToString(", ")
                        }.ifBlank {
                            q.rubric.joinToString("\n") { it.criterion }
                        },
                        explanation = q.explanation,
                        note = note,
                        bookmarked = bookmarked,
                        examGrade = true,
                    )
                }
            }
        native + exam
    }
}

private enum class HubTab { STARRED, NOTES }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookmarksNotesScreen(
    decks: List<Deck>,
    preserved: List<PreservedExamQuestion> = emptyList(),
    readOnly: Boolean,
    onBack: () -> Unit,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
    onSetBookmarked: (deckId: String, questionId: QuestionId, Boolean) -> Unit,
    onSetNote: (deckId: String, questionId: QuestionId, String?) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val entries = remember(decks, preserved) {
        bookmarkEntries(decks, preserved)
    }
    // One pass, memoised: tab/expanded/undo recompositions must not
    // re-filter the whole bookmark pool twice.
    val (starred, noted) = remember(entries) {
        entries.filter { it.bookmarked } to
            entries.filter { it.note.isNotBlank() }
    }
    var tab by remember { mutableStateOf(HubTab.STARRED) }
    var expandedKey by remember { mutableStateOf<String?>(null) }
    // Undo affordance (web toast Undo): last removed bookmark/note.
    var undo by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val list = if (tab == HubTab.STARRED) starred else noted

    ScreenScaffold(
        title = stringResource(R.string.hub_bookmarks_title),
        eyebrow = stringResource(R.string.hub_bookmarks_eyebrow),
        description = stringResource(R.string.hub_bookmarks_desc),
        backLabel = stringResource(R.string.hub_back),
        onBack = onBack,
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                text = stringResource(
                    R.string.hub_bookmarks_counts, starred.size, noted.size,
                ),
                style = MaterialTheme.typography.labelLarge,
                color = palette.mutedForeground,
            )
            Spacer(Modifier.height(KnowlySpacing.Md))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                KnowlyChip(
                    text = stringResource(R.string.hub_starred_tab, starred.size),
                    icon = KnowlyIcons.Bookmark,
                    selected = tab == HubTab.STARRED,
                    onClick = { tab = HubTab.STARRED },
                    modifier = Modifier.testTag("hub-tab-starred"),
                )
                KnowlyChip(
                    text = stringResource(R.string.hub_notes_tab, noted.size),
                    icon = KnowlyIcons.Pencil,
                    selected = tab == HubTab.NOTES,
                    onClick = { tab = HubTab.NOTES },
                    modifier = Modifier.testTag("hub-tab-notes"),
                )
            }
            if (readOnly) {
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Text(
                    text = stringResource(R.string.hub_demo_readonly),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
            }
            undo?.let { (label, action) ->
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.foreground,
                        modifier = Modifier.weight(1f),
                    )
                    KnowlyChip(
                        text = stringResource(R.string.hub_undo),
                        icon = KnowlyIcons.RotateCcw,
                        onClick = { action(); undo = null },
                        modifier = Modifier.testTag("hub-undo"),
                    )
                }
            }
            Spacer(Modifier.height(KnowlySpacing.Md))
            if (list.isEmpty()) {
                Text(
                    text = stringResource(
                        if (tab == HubTab.STARRED) {
                            R.string.hub_starred_empty
                        } else {
                            R.string.hub_notes_empty
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("hub-empty"),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                    modifier = Modifier.fillMaxSize().testTag("hub-list"),
                ) {
                    items(list, key = { it.key }) { entry ->
                        BookmarkEntryCard(
                            entry = entry,
                            expanded = expandedKey == entry.key,
                            readOnly = readOnly,
                            onToggleExpanded = {
                                expandedKey =
                                    if (expandedKey == entry.key) null else entry.key
                            },
                            onOpenDeck = { onOpenDeck(entry.deckId) },
                            onStudyDeck = { onStudyDeck(entry.deckId) },
                            onRemoveBookmark = {
                                onSetBookmarked(
                                    entry.deckId, entry.questionId, false,
                                )
                                undo = entry.deckTitle to {
                                    onSetBookmarked(
                                        entry.deckId, entry.questionId, true,
                                    )
                                }
                            },
                            onSaveNote = { text ->
                                onSetNote(entry.deckId, entry.questionId, text)
                            },
                            onClearNote = {
                                val previous = entry.note
                                onSetNote(entry.deckId, entry.questionId, null)
                                undo = entry.deckTitle to {
                                    onSetNote(
                                        entry.deckId, entry.questionId, previous,
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookmarkEntryCard(
    entry: BookmarkEntry,
    expanded: Boolean,
    readOnly: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenDeck: () -> Unit,
    onStudyDeck: () -> Unit,
    onRemoveBookmark: () -> Unit,
    onSaveNote: (String) -> Unit,
    onClearNote: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    var draft by remember(entry.key, entry.note) { mutableStateOf(entry.note) }
    KnowlyCard(variant = KnowlyCardVariant.Flat) {
        Column {
            Text(
                text = entry.deckTitle,
                style = MaterialTheme.typography.labelMedium,
                color = palette.mutedForeground,
            )
            Spacer(Modifier.height(KnowlySpacing.Xxs))
            Text(
                text = entry.prompt,
                style = MaterialTheme.typography.titleMedium,
                color = palette.foreground,
            )
            if (entry.note.isNotBlank() && !expanded) {
                Spacer(Modifier.height(KnowlySpacing.Xs))
                Text(
                    text = entry.note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
            }
            Spacer(Modifier.height(KnowlySpacing.Sm))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                KnowlyChip(
                    text = stringResource(
                        if (expanded) R.string.hub_hide_answer
                        else R.string.hub_show_answer,
                    ),
                    icon = KnowlyIcons.ChevronDown,
                    selected = expanded,
                    onClick = onToggleExpanded,
                )
                KnowlyChip(
                    text = stringResource(R.string.hub_open_deck),
                    icon = KnowlyIcons.BookOpen,
                    onClick = onOpenDeck,
                )
                KnowlyChip(
                    text = stringResource(R.string.hub_study_deck),
                    icon = KnowlyIcons.Play,
                    onClick = onStudyDeck,
                )
                if (entry.bookmarked && !readOnly) {
                    KnowlyChip(
                        text = stringResource(R.string.hub_remove_bookmark),
                        icon = KnowlyIcons.Star,
                        selected = true,
                        onClick = onRemoveBookmark,
                    )
                }
            }
            if (expanded) {
                Spacer(Modifier.height(KnowlySpacing.Md))
                Text(
                    text = stringResource(R.string.hub_answer_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.mutedForeground,
                )
                Text(
                    text = entry.answer,
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.foreground,
                )
                entry.explanation?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.mutedForeground,
                    )
                }
                if (!readOnly) {
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    KnowlyTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = stringResource(R.string.hub_note_label),
                        placeholder = stringResource(R.string.hub_note_hint),
                        singleLine = false,
                        minLines = 2,
                        maxLines = 6,
                        fieldTestTag = "hub-note-field-${entry.key}",
                    )
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    FlowRow(
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                    ) {
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.hub_save_note),
                            onClick = { onSaveNote(draft.trim()) },
                            fillWidth = false,
                        )
                        if (entry.note.isNotBlank()) {
                            KnowlySecondaryButton(
                                text = stringResource(R.string.hub_clear_note),
                                onClick = onClearNote,
                                fillWidth = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Ms until the next wall-clock minute boundary, in (0, 60_000]. */
internal fun minuteBoundaryDelayMs(nowMs: Long): Long =
    60_000L - (nowMs % 60_000L).let { if (it < 0) it + 60_000L else it }

/**
 * "Happening now / next up" leaf: the minute clock lives here, so a
 * minute passing recomposes only this Text — previously nowMs sat at
 * the TimetableScreen root and recomposed the whole screen (header,
 * LazyColumn DSL, every visible day column) once a minute. Wakes on
 * minute boundaries only, never polls.
 */
@Composable
private fun TimetableComingUp(sorted: List<TimetableSlot>) {
    val palette = LocalKnowlyPalette.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(minuteBoundaryDelayMs(System.currentTimeMillis()))
            nowMs = System.currentTimeMillis()
        }
    }
    val current = remember(sorted, nowMs) {
        val now = Calendar.getInstance().apply { timeInMillis = nowMs }
        TimetableLogic.currentSlot(
            sorted,
            TimetableLogic.mondayIndex(now.get(Calendar.DAY_OF_WEEK)),
            now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
        )
    } ?: return
    Spacer(Modifier.height(KnowlySpacing.Sm))
    val room = current.slot.room?.let { " · $it" }.orEmpty()
    Text(
        text = if (current.kind == TimetableLogic.CurrentKind.NOW) {
            stringResource(
                R.string.hub_happening_now,
                current.slot.title + room,
            )
        } else {
            stringResource(
                R.string.hub_next_up,
                current.slot.title + room,
                TimetableLogic.DAY_SHORT[current.slot.day],
                TimetableLogic.prettyTime(current.slot.start),
            )
        },
        style = MaterialTheme.typography.titleMedium,
        color = palette.foreground,
        modifier = Modifier.testTag("hub-coming-up"),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimetableScreen(
    slots: List<TimetableSlot>,
    deckOptions: List<Pair<String, String>>,
    readOnly: Boolean,
    onBack: () -> Unit,
    onSaveSlots: (List<TimetableSlot>) -> Unit,
    onOpenDeck: (String) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val sorted = remember(slots) { TimetableLogic.sortSlots(slots) }
    val totalHours = remember(sorted) { TimetableLogic.totalHours(sorted) }
    val slotsByDay = remember(sorted) {
        (0..6).map { day -> TimetableLogic.slotsForDay(sorted, day) }
    }
    // Today chip: computed once per entry, not from a ticking clock.
    val todayIndex = remember {
        TimetableLogic.mondayIndex(
            Calendar.getInstance().get(Calendar.DAY_OF_WEEK),
        )
    }
    var draft by remember { mutableStateOf<TimetableSlot?>(null) }
    var confirmDelete by remember { mutableStateOf<TimetableSlot?>(null) }

    ScreenScaffold(
        title = stringResource(R.string.hub_timetable_title),
        eyebrow = stringResource(R.string.hub_timetable_eyebrow),
        description = stringResource(R.string.hub_timetable_desc),
        backLabel = stringResource(R.string.hub_back),
        onBack = onBack,
        headerActions = {
            if (!readOnly) {
                KnowlyPrimaryButton(
                    text = stringResource(R.string.hub_add_class),
                    onClick = {
                        draft = TimetableSlot(
                            id = "",
                            // Today at tap time, not captured from a
                            // ticking root clock (see below).
                            day = TimetableLogic.mondayIndex(
                                Calendar.getInstance()
                                    .get(Calendar.DAY_OF_WEEK),
                            ),
                            start = "09:00",
                            end = "10:00",
                            title = "",
                        )
                    },
                    fillWidth = false,
                    modifier = Modifier.testTag("hub-add-class"),
                )
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                text = stringResource(
                    R.string.hub_hours_week,
                    totalHours.toString()
                        .removeSuffix(".0"),
                ),
                style = MaterialTheme.typography.labelLarge,
                color = palette.mutedForeground,
            )
            TimetableComingUp(sorted)
            if (readOnly) {
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Text(
                    text = stringResource(R.string.hub_demo_readonly),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
            }
            Spacer(Modifier.height(KnowlySpacing.Md))
            if (sorted.isEmpty()) {
                Text(
                    text = stringResource(R.string.hub_timetable_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("hub-timetable-empty"),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg),
                    modifier = Modifier.fillMaxSize().testTag("hub-timetable-list"),
                ) {
                    items((0..6).toList(), key = { it }) { day ->
                        val daySlots = slotsByDay[day]
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = TimetableLogic.DAY_NAMES[day],
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.foreground,
                                    modifier = Modifier.semantics { heading() },
                                )
                                if (day == todayIndex) {
                                    Spacer(Modifier.width(KnowlySpacing.Xs))
                                    KnowlyChip(
                                        text = stringResource(R.string.hub_today),
                                        selected = true,
                                    )
                                }
                            }
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            if (daySlots.isEmpty()) {
                                Text(
                                    text = stringResource(
                                        R.string.hub_no_classes_day,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.mutedForeground,
                                )
                            } else {
                                daySlots.forEach { slot ->
                                    KnowlyCard(
                                        variant = KnowlyCardVariant.Flat,
                                        modifier = Modifier
                                            .padding(bottom = KnowlySpacing.Sm)
                                            .testTag("hub-slot-${slot.id}"),
                                    ) {
                                        Column {
                                            Text(
                                                text = "${TimetableLogic.prettyTime(slot.start)} – " +
                                                    TimetableLogic.prettyTime(slot.end),
                                                style = MaterialTheme
                                                    .typography.labelMedium,
                                                color = palette.mutedForeground,
                                            )
                                            Text(
                                                text = slot.title,
                                                style = MaterialTheme
                                                    .typography.titleMedium,
                                                color = palette.foreground,
                                            )
                                            val meta = listOfNotNull(
                                                slot.subject, slot.room,
                                                slot.teacher,
                                            ).joinToString(" · ")
                                            if (meta.isNotEmpty()) {
                                                Text(
                                                    text = meta,
                                                    style = MaterialTheme
                                                        .typography.bodyMedium,
                                                    color = palette
                                                        .mutedForeground,
                                                )
                                            }
                                            Spacer(
                                                Modifier.height(
                                                    KnowlySpacing.Sm,
                                                ),
                                            )
                                            FlowRow(
                                                horizontalArrangement =
                                                    Arrangement.spacedBy(
                                                        KnowlySpacing.Xs,
                                                    ),
                                                verticalArrangement =
                                                    Arrangement.spacedBy(
                                                        KnowlySpacing.Xs,
                                                    ),
                                            ) {
                                                slot.deckId?.let { deckId ->
                                                    KnowlyChip(
                                                        text = stringResource(
                                                            R.string.hub_open_deck,
                                                        ),
                                                        icon = KnowlyIcons.BookOpen,
                                                        onClick = {
                                                            onOpenDeck(deckId)
                                                        },
                                                    )
                                                }
                                                if (!readOnly) {
                                                    KnowlyChip(
                                                        text = stringResource(
                                                            R.string.hub_edit_class,
                                                        ),
                                                        icon = KnowlyIcons.Pencil,
                                                        onClick = { draft = slot },
                                                    )
                                                    KnowlyChip(
                                                        text = stringResource(
                                                            R.string.hub_delete,
                                                        ),
                                                        icon = KnowlyIcons.Trash,
                                                        onClick = {
                                                            confirmDelete = slot
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    draft?.let { initial ->
        SlotEditorDialog(
            initial = initial,
            existing = sorted,
            deckOptions = deckOptions,
            onDismiss = { draft = null },
            onSave = { saved ->
                val next = if (saved.id.isEmpty()) {
                    sorted + saved.copy(id = UUID.randomUUID().toString())
                } else {
                    sorted.map { if (it.id == saved.id) saved else it }
                }
                onSaveSlots(TimetableLogic.sortSlots(next))
                draft = null
            },
        )
    }
    confirmDelete?.let { slot ->
        KnowlyDialog(
            title = stringResource(R.string.hub_delete_class_title),
            confirmText = stringResource(R.string.hub_delete),
            dismissText = stringResource(R.string.hub_cancel),
            destructive = true,
            onConfirm = {
                onSaveSlots(sorted.filter { it.id != slot.id })
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null },
        ) {
            Text(
                text = stringResource(R.string.hub_delete_class_body, slot.title),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.foreground,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotEditorDialog(
    initial: TimetableSlot,
    existing: List<TimetableSlot>,
    deckOptions: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSave: (TimetableSlot) -> Unit,
) {
    var title by remember(initial.id) { mutableStateOf(initial.title) }
    var subject by remember(initial.id) { mutableStateOf(initial.subject.orEmpty()) }
    var room by remember(initial.id) { mutableStateOf(initial.room.orEmpty()) }
    var teacher by remember(initial.id) { mutableStateOf(initial.teacher.orEmpty()) }
    var day by remember(initial.id) { mutableStateOf(initial.day) }
    var start by remember(initial.id) { mutableStateOf(initial.start) }
    var end by remember(initial.id) { mutableStateOf(initial.end) }
    var deckId by remember(initial.id) { mutableStateOf(initial.deckId) }
    var error by remember { mutableStateOf<String?>(null) }
    val errTitle = stringResource(R.string.hub_err_title)
    val errTime = stringResource(R.string.hub_err_time)
    val errEnd = stringResource(R.string.hub_err_end)

    KnowlyDialog(
        title = stringResource(
            if (initial.id.isEmpty()) R.string.hub_add_class
            else R.string.hub_edit_class,
        ),
        confirmText = stringResource(R.string.hub_save),
        dismissText = stringResource(R.string.hub_cancel),
        onConfirm = {
            val candidate = initial.copy(
                day = day,
                start = start.trim(),
                end = end.trim(),
                title = title.trim(),
                subject = subject.trim().ifEmpty { null },
                room = room.trim().ifEmpty { null },
                teacher = teacher.trim().ifEmpty { null },
                deckId = deckId,
                color = initial.color,
            )
            when (TimetableLogic.validate(existing, candidate)) {
                null -> onSave(candidate)
                TimetableLogic.SlotError.TITLE -> error = errTitle
                TimetableLogic.SlotError.TIME_FORMAT -> error = errTime
                TimetableLogic.SlotError.END_NOT_AFTER_START -> error = errEnd
                TimetableLogic.SlotError.OVERLAP -> {
                    val clash = TimetableLogic.findOverlappingSlot(
                        existing, day, candidate.start, candidate.end,
                        excludeId = candidate.id.takeIf { it.isNotEmpty() },
                    )
                    error = clash?.title
                }
            }
        },
        onDismiss = onDismiss,
    ) {
        Column(
            // Bounded: the dialog measures content with unbounded
            // height, which a scrollable column refuses.
            Modifier.heightIn(max = 480.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            KnowlyTextField(
                value = title,
                onValueChange = { title = it },
                label = stringResource(R.string.hub_class_name),
                fieldTestTag = "hub-slot-title",
            )
            Text(
                text = stringResource(R.string.hub_day),
                style = MaterialTheme.typography.titleSmall,
                color = LocalKnowlyPalette.current.foreground,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                TimetableLogic.DAY_SHORT.forEachIndexed { index, label ->
                    KnowlyChip(
                        text = label,
                        selected = day == index,
                        onClick = { day = index },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                KnowlyTextField(
                    value = start,
                    onValueChange = { start = it },
                    label = stringResource(R.string.hub_start),
                    modifier = Modifier.weight(1f),
                    fieldTestTag = "hub-slot-start",
                )
                KnowlyTextField(
                    value = end,
                    onValueChange = { end = it },
                    label = stringResource(R.string.hub_end),
                    modifier = Modifier.weight(1f),
                    fieldTestTag = "hub-slot-end",
                )
            }
            KnowlyTextField(
                value = subject,
                onValueChange = { subject = it },
                label = stringResource(R.string.hub_subject),
            )
            KnowlyTextField(
                value = room,
                onValueChange = { room = it },
                label = stringResource(R.string.hub_room),
            )
            KnowlyTextField(
                value = teacher,
                onValueChange = { teacher = it },
                label = stringResource(R.string.hub_teacher),
            )
            if (deckOptions.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.hub_linked_deck),
                    style = MaterialTheme.typography.titleSmall,
                    color = LocalKnowlyPalette.current.foreground,
                )
                FlowRow(
                    horizontalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    KnowlyChip(
                        text = stringResource(R.string.hub_no_linked_deck),
                        selected = deckId == null,
                        onClick = { deckId = null },
                    )
                    deckOptions.forEach { (id, deckTitle) ->
                        KnowlyChip(
                            text = deckTitle,
                            selected = deckId == id,
                            onClick = { deckId = id },
                        )
                    }
                }
            }
        }
        // Outside the bounded scroll column: as its last item the
        // error sat below the 480dp fold, so tapping Save appeared
        // to do nothing (CI 51361037546: hub-slot-error composed
        // but not displayed). Beside the actions it is always
        // visible when Save is.
        error?.let { message ->
            Spacer(Modifier.height(KnowlySpacing.Sm))
            Text(
                text = if (message == errTitle || message == errTime ||
                    message == errEnd
                ) {
                    message
                } else {
                    stringResource(R.string.hub_err_overlap, message)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.destructive,
                modifier = Modifier
                    .testTag("hub-slot-error")
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
