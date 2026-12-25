package io.github.frxdwashere.knowly.feature.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEyebrow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.LabelPickerDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.examDisplayAnswer
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.ReadingStatus
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Lesson reader, standalone-module reader and assessment/final-exam
 * runner. Scroll position drives read progress (throttled persistence
 * in the ViewModels), blocks render through [ContentBlockView] with
 * bookmark toggles, checkpoints record through the repository, and
 * notes/completion persist per lesson/module.
 */

@Composable
private fun TrackReadProgress(
    listState: LazyListState,
    totalItems: Int,
    onFraction: (Double) -> Unit,
) {
    LaunchedEffect(listState, totalItems) {
        snapshotFlow {
            val info = listState.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull()
            // Whole-percent steps only: the raw fraction moves every
            // scroll pixel and each emission recomposed the reader.
            quantizeReadFraction(
                scrollReadFraction(
                    firstVisibleIndex = listState.firstVisibleItemIndex,
                    firstVisibleOffsetPx = listState.firstVisibleItemScrollOffset,
                    firstVisibleSizePx = first?.size ?: 0,
                    totalItems = info.totalItemsCount,
                    visibleItems = info.visibleItemsInfo.size,
                ),
            )
        }.distinctUntilChanged().collect { fraction ->
            onFraction(fraction)
        }
    }
}

@Composable
private fun NotesEditor(
    initialNotes: String?,
    saving: Boolean,
    onSave: (String) -> Unit,
) {
    var notes by remember(initialNotes) { mutableStateOf(initialNotes.orEmpty()) }
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        KnowlySectionHeader(text = stringResource(R.string.reader_notes_label))
        KnowlyTextField(
            value = notes,
            onValueChange = { notes = it },
            label = stringResource(R.string.reader_notes_label),
            placeholder = stringResource(R.string.reader_notes_hint),
            singleLine = false,
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        KnowlySecondaryButton(
            text = stringResource(
                if (saving) R.string.reader_saving else R.string.reader_save_notes,
            ),
            enabled = !saving && notes != initialNotes.orEmpty(),
            onClick = { onSave(notes) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookmarkedBlocksRow(
    // Precomputed by the caller (remembered): resolving each chip
    // with a linear block scan re-ran on every reader recomposition.
    bookmarkedIndices: List<Int>,
    onJump: (Int) -> Unit,
) {
    if (bookmarkedIndices.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        KnowlyEyebrow(text = stringResource(R.string.reader_bookmarked_blocks))
        // FlowRow: a plain Row clipped bookmark chips off the edge
        // once there were more than a few (or at 200% text).
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
        ) {
            bookmarkedIndices.forEach { index ->
                KnowlyChip(
                    text = stringResource(
                        R.string.reader_bookmark_block_n, index + 1,
                    ),
                    icon = KnowlyIcons.Bookmark,
                    selected = true,
                    onClick = { onJump(index) },
                )
            }
        }
    }
}

/** Indices of [bookmarkedIds] within [blocks], in bookmark order. */
private fun bookmarkedIndices(
    blocks: List<io.github.frxdwashere.knowly.core.model.ContentBlock>,
    bookmarkedIds: List<String>,
): List<Int> {
    if (bookmarkedIds.isEmpty()) return emptyList()
    val indexById = HashMap<String, Int>(blocks.size)
    blocks.forEachIndexed { index, block -> indexById[block.id.value] = index }
    return bookmarkedIds.mapNotNull { indexById[it] }
}

// ------------------------------------------------------------ lesson reader

@Composable
fun LessonReaderScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    courseId: String,
    lessonId: String,
    callbacks: ReaderCallbacks,
    modifier: Modifier = Modifier,
    focusBlockId: String? = null,
) {
    val viewModel: LessonReaderViewModel = viewModel(
        key = "reader-lesson:${profile.name}:$courseId:$lessonId",
        factory = viewModelFactory {
            initializer {
                LessonReaderViewModel(
                    repository, profile,
                    CourseId(courseId), LessonId(lessonId),
                )
            }
        },
    )
    val course = viewModel.course
    val lesson = viewModel.lesson
    val listState = rememberLazyListState()
    val headerItems = 2 // meta/progress + summary/objectives
    val totalItems = headerItems + (lesson?.blocks?.size ?: 0) + 1

    TrackReadProgress(listState, totalItems, viewModel::onReadFraction)
    LaunchedEffect(lesson, focusBlockId) {
        if (lesson != null && focusBlockId != null) {
            val index = lesson.blocks.indexOfFirst { it.id.value == focusBlockId }
            if (index >= 0) listState.scrollToItem(headerItems + index)
        }
    }

    ReaderScaffold(
        title = lesson?.title ?: stringResource(R.string.reader_hit_lesson),
        eyebrow = course?.title,
        onBack = callbacks.onBack,
        message = viewModel.message,
        onClearMessage = viewModel::clearMessage,
        modifier = modifier,
    ) {
        when {
            viewModel.phase == LoadPhase.LOADING -> ReaderLoading()
            viewModel.phase == LoadPhase.FAILED -> ReaderLoadFailed(
                onRetry = viewModel::load,
            )
            viewModel.phase == LoadPhase.NOT_FOUND ||
                course == null || lesson == null -> ReaderNotFound()
            else -> {
                // course.lessons flatMaps every module on each access;
                // progress writes recompose this screen, so derive the
                // static pieces once per course/lesson instead.
                val lessons = remember(course) { course.lessons }
                val lessonIndex = remember(lessons, lessonId) {
                    lessons.indexOfFirst { it.id.value == lessonId }
                }
                val progress = viewModel.lessonProgress
                val stats = viewModel.progress?.questionStats.orEmpty()
                val (attempts, correctCount) = remember(stats, lesson) {
                    val ids = lesson.questions.mapTo(HashSet()) { it.id }
                    var attemptTotal = 0
                    var correctTotal = 0
                    for ((id, stat) in stats) {
                        if (id in ids) {
                            attemptTotal += stat.attempts
                            correctTotal += stat.correct
                        }
                    }
                    attemptTotal to correctTotal
                }
                val bookmarked = remember(lesson, progress.bookmarks) {
                    bookmarkedIndices(lesson.blocks, progress.bookmarks)
                }
                val bookmarkSet = remember(progress.bookmarks) {
                    progress.bookmarks.toHashSet()
                }
                // One stable render context for every block: a fresh
                // context + lambdas per item per recomposition defeated
                // skipping for all visible blocks on any progress write.
                // Question lookup is a map, not a linear pool scan.
                val blockContext = remember(lesson, viewModel, callbacks.onOpenDeck) {
                    val questionsById = lesson.questions.associateBy { it.id }
                    BlockRenderContext(
                        questionFor = { id -> questionsById[id] },
                        onCheckpointAnswered = { question, correct ->
                            viewModel.recordCheckpoint(question, correct)
                        },
                        onOpenDeck = callbacks.onOpenDeck,
                        seedBase = lessonId.hashCode(),
                        examQuestionFor = { id -> viewModel.examQuestions[id] },
                        onExamCheckpointAnswered = { question, fraction ->
                            viewModel.recordExamCheckpoint(question, fraction)
                        },
                    )
                }
                LazyColumn(
                    state = listState,
                    // Generous block rhythm: one idea, then air.
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                ) {
                    item(key = "header", contentType = "header") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Md),
                        ) {
                            if (viewModel.isDemo) ReaderDemoBanner()
                            ReaderMetaChips(
                                chips = listOfNotNull(
                                    if (lessonIndex >= 0) {
                                        stringResource(
                                            R.string.reader_lesson_of,
                                            lessonIndex + 1,
                                            lessons.size,
                                        )
                                    } else {
                                        null
                                    },
                                    wholeMinutes(lesson.estimatedMinutes)?.let {
                                        stringResource(R.string.reader_minutes, it)
                                    },
                                    stringResource(
                                        when (progress.status) {
                                            ReadingStatus.COMPLETED ->
                                                R.string.reader_status_completed
                                            ReadingStatus.IN_PROGRESS ->
                                                R.string.reader_status_in_progress
                                            ReadingStatus.NOT_STARTED ->
                                                R.string.reader_status_not_started
                                        },
                                    ),
                                ),
                            )
                            ReaderProgressRow(progress.readFraction ?: 0.0)
                            BookmarkedBlocksRow(
                                bookmarkedIndices = bookmarked,
                                onJump = { index ->
                                    // Scroll handled by focus effect on
                                    // re-entry; immediate jump below.
                                    jumpToBlock(listState, headerItems + index)
                                },
                            )
                        }
                    }
                    item(key = "summary", contentType = "summary") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Md),
                        ) {
                            lesson.summary?.takeIf { it.isNotBlank() }
                                ?.let { summary ->
                                    MarkdownText(markdown = summary)
                                }
                            if (lesson.objectives.isNotEmpty()) {
                                KnowlySectionHeader(
                                    text = stringResource(
                                        R.string.reader_objectives,
                                    ),
                                )
                                lesson.objectives.forEach { objective ->
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = "•",
                                            color = LocalKnowlyPalette.current
                                                .primary,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.width(
                                                KnowlySpacing.Md,
                                            ),
                                        )
                                        MarkdownText(
                                            markdown = objective,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(
                        lesson.blocks,
                        key = { _, block -> "block:${block.id.value}" },
                        contentType = { _, block -> block.typeName },
                    ) { _, block ->
                        val toggleBookmark = remember(block.id, viewModel) {
                            { viewModel.toggleBookmark(block.id.value) }
                        }
                        ContentBlockView(
                            block = block,
                            context = blockContext,
                            bookmarked = block.id.value in bookmarkSet,
                            onToggleBookmark = toggleBookmark,
                        )
                    }
                    item(key = "footer", contentType = "footer") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Lg),
                        ) {
                            if (attempts > 0) {
                                Text(
                                    text = stringResource(
                                        R.string.reader_checkpoint_stats,
                                        correctCount,
                                        pluralStringResource(
                                            R.plurals.reader_count_checkpoint_answers,
                                            attempts, attempts,
                                        ),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LocalKnowlyPalette.current
                                        .mutedForeground,
                                )
                            }
                            if (lesson.linkedDeckIds.isNotEmpty()) {
                                KnowlySectionHeader(
                                    text = stringResource(
                                        R.string.reader_linked_decks,
                                    ),
                                )
                                lesson.linkedDeckIds.forEach { deckId ->
                                    KnowlySecondaryButton(
                                        text = stringResource(
                                            R.string.reader_open_deck,
                                        ) + " · " + deckId.value,
                                        leadingIcon = KnowlyIcons.Layers,
                                        onClick = {
                                            callbacks.onOpenDeck(deckId.value)
                                        },
                                    )
                                }
                            }
                            NotesEditor(
                                initialNotes = progress.notes,
                                saving = viewModel.saving,
                                onSave = viewModel::saveNotes,
                            )
                            if (progress.status != ReadingStatus.COMPLETED) {
                                KnowlyPrimaryButton(
                                    text = stringResource(
                                        R.string.reader_mark_complete,
                                    ),
                                    leadingIcon = KnowlyIcons.Check,
                                    onClick = viewModel::markComplete,
                                )
                            } else {
                                Text(
                                    text = stringResource(
                                        R.string.reader_completed,
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = LocalKnowlyPalette.current.success,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            // Previous/next stack full width at
                            // large font / narrow width instead of
                            // squeezing both labels into half rows.
                            BoxWithConstraints(
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                val previous = lessons
                                    .getOrNull(lessonIndex - 1)
                                val next = lessons
                                    .getOrNull(lessonIndex + 1)
                                val stacked = maxWidth < 440.dp ||
                                    LocalDensity.current.fontScale >= 1.3f
                                @Composable
                                fun PreviousButton(
                                    modifier: Modifier = Modifier,
                                ) {
                                    if (previous != null) {
                                        KnowlySecondaryButton(
                                            text = stringResource(
                                                R.string.reader_previous_lesson,
                                            ),
                                            fillWidth = stacked,
                                            modifier = modifier,
                                            onClick = {
                                                callbacks.onNavigate(
                                                    ReaderDestination.Lesson(
                                                        courseId,
                                                        previous.id.value,
                                                    ),
                                                )
                                            },
                                        )
                                    }
                                }
                                @Composable
                                fun NextButton(
                                    modifier: Modifier = Modifier,
                                ) {
                                    if (next != null) {
                                        KnowlyPrimaryButton(
                                            text = stringResource(
                                                R.string.reader_next_lesson,
                                            ),
                                            fillWidth = stacked,
                                            modifier = modifier,
                                            onClick = {
                                                callbacks.onNavigate(
                                                    ReaderDestination.Lesson(
                                                        courseId, next.id.value,
                                                    ),
                                                )
                                            },
                                        )
                                    }
                                }
                                if (stacked) {
                                    Column(
                                        verticalArrangement =
                                            Arrangement.spacedBy(
                                                KnowlySpacing.Sm,
                                            ),
                                    ) {
                                        NextButton()
                                        PreviousButton()
                                    }
                                } else {
                                    Row(
                                        horizontalArrangement =
                                            Arrangement.spacedBy(
                                                KnowlySpacing.Md,
                                            ),
                                    ) {
                                        PreviousButton(Modifier.weight(1f))
                                        NextButton(Modifier.weight(1f))
                                    }
                                }
                            }
                            Spacer(Modifier.height(KnowlySpacing.Xxl))
                        }
                    }
                }
            }
        }
    }
}

/** Fire-and-forget scroll used by bookmark chips (composition scope). */
private fun jumpToBlock(listState: LazyListState, index: Int) {
    // LazyListState.scrollToItem is suspend; the chip click runs in
    // composition, so use the state's own coroutine-free request via
    // a launched effect alternative: requestScrollToItem.
    listState.requestScrollToItem(index)
}

// ------------------------------------------------------------ module reader

@Composable
fun ModuleReaderScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    moduleId: String,
    callbacks: ReaderCallbacks,
    modifier: Modifier = Modifier,
    focusBlockId: String? = null,
) {
    val viewModel: ModuleReaderViewModel = viewModel(
        key = "reader-module:${profile.name}:$moduleId",
        factory = viewModelFactory {
            initializer {
                ModuleReaderViewModel(
                    repository, profile, ModuleId(moduleId),
                )
            }
        },
    )
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var showLabelPicker by remember { mutableStateOf(false) }
    val module = viewModel.module
    val listState = rememberLazyListState()
    val headerItems = 2
    val totalItems = headerItems + (module?.blocks?.size ?: 0) + 1
    TrackReadProgress(listState, totalItems, viewModel::onReadFraction)
    LaunchedEffect(module, focusBlockId) {
        if (module != null && focusBlockId != null) {
            val index = module.blocks.indexOfFirst { it.id.value == focusBlockId }
            if (index >= 0) listState.scrollToItem(headerItems + index)
        }
    }

    ReaderScaffold(
        title = module?.title ?: stringResource(R.string.reader_hit_module),
        eyebrow = module?.subject?.takeIf { it.isNotBlank() },
        onBack = callbacks.onBack,
        message = viewModel.message,
        onClearMessage = viewModel::clearMessage,
        modifier = modifier,
    ) {
        when {
            viewModel.phase == LoadPhase.LOADING -> ReaderLoading()
            viewModel.phase == LoadPhase.FAILED -> ReaderLoadFailed(
                onRetry = viewModel::load,
            )
            viewModel.phase == LoadPhase.NOT_FOUND || module == null ->
                ReaderNotFound()
            else -> {
                val progress = viewModel.progress
                val stats = progress?.questionStats.orEmpty()
                val (attempts, correctCount) = remember(stats) {
                    stats.values.sumOf { it.attempts } to
                        stats.values.sumOf { it.correct }
                }
                val bookmarked = remember(module, progress?.bookmarks) {
                    bookmarkedIndices(
                        module.blocks, progress?.bookmarks.orEmpty(),
                    )
                }
                val bookmarkSet = remember(progress?.bookmarks) {
                    progress?.bookmarks.orEmpty().toHashSet()
                }
                val blockContext = remember(module, viewModel, callbacks.onOpenDeck) {
                    val questionsById = module.questions.associateBy { it.id }
                    BlockRenderContext(
                        questionFor = { id -> questionsById[id] },
                        onCheckpointAnswered = { question, correct ->
                            viewModel.recordCheckpoint(question, correct)
                        },
                        onOpenDeck = callbacks.onOpenDeck,
                        seedBase = moduleId.hashCode(),
                        examQuestionFor = { id -> viewModel.examQuestions[id] },
                        onExamCheckpointAnswered = { question, fraction ->
                            viewModel.recordExamCheckpoint(question, fraction)
                        },
                    )
                }
                LazyColumn(
                    state = listState,
                    // Generous block rhythm: one idea, then air.
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                ) {
                    item(key = "header", contentType = "header") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Md),
                        ) {
                            if (viewModel.isDemo) ReaderDemoBanner()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ReaderIdentityTile(
                                    emoji = module.emoji,
                                    colorToken = module.color,
                                    fallbackIcon = KnowlyIcons.BookOpen,
                                    size = 56.dp,
                                )
                                Spacer(Modifier.width(KnowlySpacing.Sm))
                                ReaderMetaChips(
                                    chips = listOfNotNull(
                                        stringResource(
                                            when (module.difficulty) {
                                                1 -> R.string
                                                    .reader_difficulty_foundation
                                                3 -> R.string
                                                    .reader_difficulty_advanced
                                                else -> R.string
                                                    .reader_difficulty_core
                                            },
                                        ),
                                        wholeMinutes(module.estimatedMinutes)
                                            ?.let {
                                                stringResource(
                                                    R.string.reader_minutes, it,
                                                )
                                            },
                                        pluralStringResource(R.plurals.reader_blocks_count, module.blocks.size, module.blocks.size),
                                        if (module.archived) {
                                            stringResource(
                                                R.string.reader_archived,
                                            )
                                        } else {
                                            null
                                        },
                                    ) + module.tags,
                                )
                            }
                            ReaderProgressRow(progress?.readFraction ?: 0.0)
                            ReaderDetailActions(
                                favorite = module.favorite,
                                busy = viewModel.busy,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onExport = {
                                    viewModel.export { payload ->
                                        val share = callbacks.onShareExport
                                        if (share != null) {
                                            share(payload)
                                        } else {
                                            shareExportPayload(context, payload)
                                        }
                                    }
                                },
                                onDelete = { confirmDelete = true },
                            )
                            ReaderLabelActions(
                                binderLabels = viewModel.binderLabels,
                                labelIds = module.labelIds,
                                readOnly = viewModel.isDemo,
                                pickerTestTag = "module-labels-picker",
                                onOpenPicker = {
                                    showLabelPicker = true
                                },
                            )
                            if (!viewModel.isDemo) {
                                ReaderExamActions(
                                    onBuildExam = {
                                        callbacks.onBuildExam(
                                            "module",
                                            module.id.value,
                                            module.title,
                                            module.subject,
                                        )
                                    },
                                    onForgeExam = {
                                        callbacks.onForgeExam(
                                            "module",
                                            module.id.value,
                                            module.title,
                                            module.subject,
                                        )
                                    },
                                )
                            }
                            BookmarkedBlocksRow(
                                bookmarkedIndices = bookmarked,
                                onJump = { index ->
                                    jumpToBlock(listState, headerItems + index)
                                },
                            )
                        }
                    }
                    item(key = "summary", contentType = "summary") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Md),
                        ) {
                            module.description?.takeIf { it.isNotBlank() }
                                ?.let { description ->
                                    MarkdownText(markdown = description)
                                }
                            if (module.objectives.isNotEmpty()) {
                                KnowlySectionHeader(
                                    text = stringResource(
                                        R.string.reader_objectives,
                                    ),
                                )
                                module.objectives.forEach { objective ->
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            text = "•",
                                            color = LocalKnowlyPalette.current
                                                .primary,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.width(
                                                KnowlySpacing.Md,
                                            ),
                                        )
                                        MarkdownText(
                                            markdown = objective,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(
                        module.blocks,
                        key = { _, block -> "block:${block.id.value}" },
                        contentType = { _, block -> block.typeName },
                    ) { _, block ->
                        val toggleBookmark = remember(block.id, viewModel) {
                            { viewModel.toggleBookmark(block.id.value) }
                        }
                        ContentBlockView(
                            block = block,
                            context = blockContext,
                            bookmarked = block.id.value in bookmarkSet,
                            onToggleBookmark = toggleBookmark,
                        )
                    }
                    item(key = "footer", contentType = "footer") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Lg),
                        ) {
                            if (attempts > 0) {
                                Text(
                                    text = stringResource(
                                        R.string.reader_checkpoint_stats,
                                        correctCount,
                                        pluralStringResource(
                                            R.plurals.reader_count_checkpoint_answers,
                                            attempts, attempts,
                                        ),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LocalKnowlyPalette.current
                                        .mutedForeground,
                                )
                            }
                            if (module.linkedDeckIds.isNotEmpty()) {
                                KnowlySectionHeader(
                                    text = stringResource(
                                        R.string.reader_linked_decks,
                                    ),
                                )
                                module.linkedDeckIds.forEach { deckId ->
                                    KnowlySecondaryButton(
                                        text = stringResource(
                                            R.string.reader_open_deck,
                                        ) + " · " + deckId.value,
                                        leadingIcon = KnowlyIcons.Layers,
                                        onClick = {
                                            callbacks.onOpenDeck(deckId.value)
                                        },
                                    )
                                }
                            }
                            NotesEditor(
                                initialNotes = progress?.notes,
                                saving = viewModel.saving,
                                onSave = viewModel::saveNotes,
                            )
                            if (progress?.status != ReadingStatus.COMPLETED) {
                                KnowlyPrimaryButton(
                                    text = stringResource(
                                        R.string.reader_mark_complete,
                                    ),
                                    leadingIcon = KnowlyIcons.Check,
                                    onClick = viewModel::markComplete,
                                )
                            } else {
                                Text(
                                    text = stringResource(
                                        R.string.reader_completed,
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = LocalKnowlyPalette.current.success,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(Modifier.height(KnowlySpacing.Xxl))
                        }
                    }
                }
            }
        }
    }
    if (showLabelPicker && module != null && !viewModel.isDemo) {
        LabelPickerDialog(
            labels = viewModel.binderLabels,
            labelIds = module.labelIds,
            description = stringResource(
                R.string.reader_labels_picker_module,
            ),
            onChange = viewModel::setLabelIds,
            onManage = {
                showLabelPicker = false
                callbacks.onManageLabels()
            },
            onDismiss = { showLabelPicker = false },
        )
    }
    if (confirmDelete && module != null) {
        KnowlyConfirmDialog(
            title = stringResource(
                R.string.reader_delete_confirm_title, module.title,
            ),
            body = stringResource(R.string.reader_delete_confirm_body),
            confirmText = stringResource(R.string.reader_delete),
            dismissText = stringResource(R.string.reader_cancel),
            destructive = true,
            loading = viewModel.busy,
            closeContentDescription = stringResource(R.string.reader_cancel),
            onConfirm = {
                confirmDelete = false
                viewModel.delete(onDeleted = callbacks.onBack)
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

// ------------------------------------------------------------ assessment

private fun formatAssessmentMarks(value: Double): String =
    if (value == value.toLong().toDouble()) {
        value.toLong().toString()
    } else {
        value.toString()
    }

@Composable
private fun AssessmentExamQuestion(
    question: ExamQuestion,
    seed: Int,
    value: String,
    enabled: Boolean,
    revealed: Boolean,
    onChange: (String) -> Unit,
) {
    val filipino = androidx.compose.ui.platform.LocalConfiguration
        .current.locales[0].language.startsWith("fil")
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        MarkdownText(markdown = question.question)
        io.github.frxdwashere.knowly.feature.studysystems.ui
            .ExamQuestionAnswerInput(
                question = question,
                seed = seed,
                value = value,
                enabled = enabled,
                revealed = revealed,
                onChange = onChange,
                strings = if (filipino) {
                    io.github.frxdwashere.knowly.feature.studysystems
                        .ui.ExamPaperStrings.Filipino
                } else {
                    io.github.frxdwashere.knowly.feature.studysystems
                        .ui.ExamPaperStrings.English
                },
            )
        question.hint?.takeIf { it.isNotBlank() && !revealed }?.let { hint ->
            var shown by remember(question.id) { mutableStateOf(false) }
            if (shown) {
                Text(
                    text = stringResource(R.string.reader_hint_label) +
                        ": " + hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            } else {
                io.github.frxdwashere.knowly.core.designsystem.KnowlyButton(
                    text = stringResource(R.string.reader_show_hint),
                    variant = io.github.frxdwashere.knowly.core
                        .designsystem.KnowlyButtonVariant.Ghost,
                    onClick = { shown = true },
                )
            }
        }
    }
}

/**
 * Visible countdown, ticking in isolation: its state lives here so
 * each second recomposes only this Text. Wakes once per displayed
 * second ([countdownTickDelayMs]), never polls. Expiry itself is
 * the screen root's deadline effect, not this composable's job —
 * this item can be disposed by scrolling without losing the timeout.
 */
@Composable
private fun AssessmentCountdown(
    timeLimitMinutes: Double?,
    startedAtMs: Long,
) {
    var nowMs by remember(startedAtMs) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(timeLimitMinutes, startedAtMs) {
        while (true) {
            val remaining = remainingMs(
                timeLimitMinutes, startedAtMs, System.currentTimeMillis(),
            ) ?: return@LaunchedEffect
            if (remaining <= 0L) {
                nowMs = System.currentTimeMillis()
                break
            }
            delay(countdownTickDelayMs(remaining))
            nowMs = System.currentTimeMillis()
        }
    }
    remainingMs(timeLimitMinutes, startedAtMs, nowMs)?.let { remaining ->
        Text(
            text = stringResource(
                R.string.reader_time_remaining,
                formatCountdown(remaining),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = if (remaining < 60_000) {
                LocalKnowlyPalette.current.destructive
            } else {
                LocalKnowlyPalette.current.mutedForeground
            },
            // No liveRegion: the text changes every second, so a
            // polite live region made TalkBack announce the
            // countdown continuously over the questions. It stays
            // readable on demand by focusing it.
        )
    }
}

@Composable
fun AssessmentScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    courseId: String,
    assessmentId: String,
    callbacks: ReaderCallbacks,
    modifier: Modifier = Modifier,
) {
    val viewModel: AssessmentViewModel = viewModel(
        key = "reader-assessment:${profile.name}:$courseId:$assessmentId",
        factory = viewModelFactory {
            initializer {
                AssessmentViewModel(
                    repository, profile, CourseId(courseId), assessmentId,
                )
            }
        },
    )
    val assessment = viewModel.assessment
    // Filtered once per (pool, answers), not on every recomposition
    // and twice per self-mark render (items + finish enabled check).
    val selfMarkQuestions = remember(
        viewModel.examQuestions, viewModel.examAnswers,
    ) { viewModel.selfMarkQuestions }
    var confirmSubmit by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }

    val answering = viewModel.phase == AssessmentPhase.ANSWERING
    BackHandler(enabled = answering) { confirmLeave = true }

    // Deadline only: one sleep to expiry, no ticking state at the
    // screen root. The visible countdown owns its own tick inside
    // AssessmentCountdown, so a second passing recomposes that one
    // Text — not the whole answering screen / question input (the
    // old root nowMs state did, 1x/s, after a 250ms poll loop).
    // This effect stays at the root so expiry still fires when the
    // progress item is scrolled out of the LazyColumn.
    LaunchedEffect(
        answering,
        viewModel.startedAtMs,
        assessment?.timeLimitMinutes,
    ) {
        if (!answering) return@LaunchedEffect
        val remaining = remainingMs(
            assessment?.timeLimitMinutes,
            viewModel.startedAtMs,
            System.currentTimeMillis(),
        ) ?: return@LaunchedEffect
        if (remaining > 0L) delay(remaining)
        viewModel.submit(fromTimeout = true)
    }

    ReaderScaffold(
        title = assessment?.title
            ?: stringResource(R.string.reader_final_exam),
        eyebrow = viewModel.courseTitle.takeIf { it.isNotBlank() },
        onBack = {
            if (answering) confirmLeave = true else callbacks.onBack()
        },
        message = viewModel.message,
        onClearMessage = viewModel::clearMessage,
        modifier = modifier,
    ) {
        when {
            viewModel.phase == AssessmentPhase.LOADING -> ReaderLoading()
            viewModel.phase == AssessmentPhase.FAILED -> ReaderLoadFailed(
                onRetry = viewModel::load,
            )
            viewModel.phase == AssessmentPhase.NOT_FOUND || assessment == null ->
                ReaderNotFound()
            viewModel.totalCount == 0 -> KnowlyCard {
                Text(
                    text = stringResource(R.string.reader_assessment_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
                Text(
                    text = stringResource(R.string.reader_assessment_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            }
            viewModel.phase == AssessmentPhase.INTRO -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg),
            ) {
                if (viewModel.isDemo) {
                    item(contentType = "banner") { ReaderDemoBanner() }
                }
                item(contentType = "section") {
                    Column(
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Md),
                    ) {
                        Text(
                            text = pluralStringResource(
                                R.plurals.reader_assessment_intro,
                                viewModel.totalCount,
                                viewModel.totalCount,
                                assessment.passingScore.roundToInt(),
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        ReaderMetaChips(
                            chips = listOfNotNull(
                                wholeMinutes(assessment.timeLimitMinutes)?.let {
                                    stringResource(
                                        R.string.reader_assessment_time_limit,
                                        it,
                                    )
                                },
                            ),
                        )
                        KnowlyPrimaryButton(
                            text = stringResource(
                                R.string.reader_start_assessment,
                            ),
                            leadingIcon = KnowlyIcons.Play,
                            onClick = { viewModel.start() },
                        )
                    }
                }
            }
            viewModel.phase == AssessmentPhase.ANSWERING -> {
                val presented = viewModel.presented
                    .getOrNull(viewModel.index)
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg),
                ) {
                    item(key = "progress", contentType = "progress") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Sm),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.reader_question_of,
                                    viewModel.index + 1,
                                    viewModel.totalCount,
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.semantics { heading() },
                            )
                            ReaderProgressRow(
                                (viewModel.index + 1).toDouble() /
                                    viewModel.totalCount,
                            )
                            AssessmentCountdown(
                                timeLimitMinutes = assessment
                                    .timeLimitMinutes,
                                startedAtMs = viewModel.startedAtMs,
                            )
                        }
                    }
                    if (presented != null) {
                        item(key = "question:${presented.question.id.value}", contentType = "question") {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(
                                    KnowlySpacing.Sm,
                                ),
                            ) {
                                QuestionAnswerView(
                                    presented = presented,
                                    draft = viewModel.drafts
                                        .getOrElse(viewModel.index) {
                                            draftFor(presented)
                                        },
                                    onDraftChange = viewModel::updateDraft,
                                )
                                AssessmentHint(presented.question)
                            }
                        }
                    } else {
                        val examIndex = viewModel.index -
                            assessment.questions.size
                        val examQuestion = viewModel.examQuestions
                            .getOrNull(examIndex)
                        if (examQuestion != null) {
                            item(key = "exam:${examQuestion.id}", contentType = "exam") {
                                AssessmentExamQuestion(
                                    question = examQuestion,
                                    seed = viewModel.seed +
                                        examIndex * 1_000_003,
                                    value = viewModel.examAnswers[
                                        examQuestion.id
                                    ] ?: "",
                                    enabled = true,
                                    revealed = false,
                                    onChange = { given ->
                                        viewModel.updateExamAnswer(
                                            examQuestion.id, given,
                                        )
                                    },
                                )
                            }
                        }
                    }
                    item(key = "nav", contentType = "nav") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(
                                KnowlySpacing.Xs,
                            ),
                        ) {
                            KnowlySecondaryButton(
                                text = stringResource(R.string.reader_previous),
                                enabled = viewModel.index > 0,
                                fillWidth = false,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    viewModel.goTo(viewModel.index - 1)
                                },
                            )
                            if (viewModel.index <
                                viewModel.totalCount - 1
                            ) {
                                KnowlyPrimaryButton(
                                    text = stringResource(R.string.reader_next),
                                    fillWidth = false,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        viewModel.goTo(viewModel.index + 1)
                                    },
                                )
                            } else {
                                KnowlyPrimaryButton(
                                    text = stringResource(R.string.reader_submit),
                                    fillWidth = false,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        if (unansweredCount(
                                                assessment, viewModel.drafts,
                                                viewModel.examQuestions,
                                                viewModel.examAnswers,
                                            ) > 0
                                        ) {
                                            confirmSubmit = true
                                        } else {
                                            viewModel.submit()
                                        }
                                    },
                                )
                            }
                        }
                    }
                    item(contentType = "spacer") { Spacer(Modifier.height(KnowlySpacing.Xxl)) }
                }
            }
            viewModel.phase == AssessmentPhase.SELF_MARK -> {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    item(key = "self-mark-heading", contentType = "self-mark-heading") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Md),
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.reader_self_mark_title,
                                ),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                text = stringResource(
                                    R.string.reader_self_mark_body,
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    itemsIndexed(
                        selfMarkQuestions,
                        key = { _, q -> "self-mark:${q.id}" },
                        contentType = { _, _ -> "self-mark-row" },
                    ) { _, question ->
                        KnowlyCard(variant = KnowlyCardVariant.Flat) {
                            MarkdownText(markdown = question.question)
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            Text(
                                text = stringResource(
                                    R.string.reader_your_answer,
                                    viewModel.examAnswers[question.id]
                                        ?.takeIf { it.isNotBlank() }
                                        ?: stringResource(
                                            R.string.reader_no_answer,
                                        ),
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            KnowlyEyebrow(
                                text = stringResource(
                                    R.string.reader_answer_key,
                                ),
                            )
                            val key = examDisplayAnswer(question)
                            if (key.isNotBlank()) {
                                MarkdownText(markdown = key)
                            }
                            question.rubric.forEach { criterion ->
                                Text(
                                    text = "• ${criterion.criterion} " +
                                        "[${formatAssessmentMarks(criterion.points)}]",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            question.explanation
                                ?.takeIf { it.isNotBlank() }
                                ?.let { MarkdownText(markdown = it) }
                            Spacer(Modifier.height(KnowlySpacing.Sm))
                            Row(
                                horizontalArrangement = Arrangement
                                    .spacedBy(KnowlySpacing.Xs),
                            ) {
                                listOf(
                                    R.string.reader_self_mark_got to 1.0,
                                    R.string.reader_self_mark_partly to 0.5,
                                    R.string.reader_self_mark_missed to 0.0,
                                ).forEach { (label, mark) ->
                                    KnowlyChip(
                                        text = stringResource(label),
                                        selected = viewModel
                                            .selfMarks[question.id] == mark,
                                        onClick = {
                                            viewModel.selfMark(
                                                question.id, mark,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                    item(key = "self-mark-finish", contentType = "self-mark-finish") {
                        KnowlyPrimaryButton(
                            text = stringResource(
                                R.string.reader_self_mark_finish,
                            ),
                            enabled = selfMarkQuestions.all {
                                it.id in viewModel.selfMarks
                            },
                            onClick = viewModel::finishSelfMark,
                        )
                    }
                    item(contentType = "spacer") { Spacer(Modifier.height(KnowlySpacing.Xxl)) }
                }
            }
            else -> {
                // SUBMITTED: score, pass/fail, per-question review.
                val outcome = viewModel.outcome
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    item(key = "result", contentType = "result") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Md),
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        ) {
                            if (viewModel.timedOut) {
                                Text(
                                    text = stringResource(R.string.reader_time_up),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LocalKnowlyPalette.current.warning,
                                )
                            }
                            if (outcome != null) {
                                Text(
                                    text = stringResource(
                                        if (outcome.passed) {
                                            R.string.reader_passed
                                        } else {
                                            R.string.reader_failed
                                        },
                                    ),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = if (outcome.passed) {
                                        LocalKnowlyPalette.current.success
                                    } else {
                                        LocalKnowlyPalette.current.destructive
                                    },
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.semantics { heading() },
                                )
                                Text(
                                    text = if (
                                        outcome.earnedMarks ==
                                        outcome.score.toDouble() &&
                                        outcome.possibleMarks ==
                                        outcome.total.toDouble()
                                    ) {
                                        stringResource(
                                            R.string.reader_score_result,
                                            outcome.score,
                                            outcome.total,
                                            outcome.percentage.roundToInt(),
                                        )
                                    } else {
                                        stringResource(
                                            R.string.reader_score_marks,
                                            formatAssessmentMarks(
                                                outcome.earnedMarks,
                                            ),
                                            pluralStringResource(
                                                R.plurals.reader_count_marks,
                                                if (
                                                    outcome.possibleMarks ==
                                                    1.0
                                                ) {
                                                    1
                                                } else {
                                                    2
                                                },
                                                formatAssessmentMarks(
                                                    outcome.possibleMarks,
                                                ),
                                            ),
                                            outcome.percentage.roundToInt(),
                                        )
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.reader_passing_needed,
                                        assessment.passingScore.roundToInt(),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LocalKnowlyPalette.current
                                        .mutedForeground,
                                )
                            }
                            when {
                                viewModel.isDemo -> Text(
                                    text = stringResource(
                                        R.string.reader_demo_not_saved,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LocalKnowlyPalette.current
                                        .mutedForeground,
                                )
                                viewModel.resultSaved == true -> Text(
                                    text = stringResource(
                                        R.string.reader_result_saved,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LocalKnowlyPalette.current.success,
                                )
                                viewModel.resultSaved == false -> Column(
                                    verticalArrangement = Arrangement.spacedBy(
                                        KnowlySpacing.Xs,
                                    ),
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.reader_result_not_saved,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = LocalKnowlyPalette.current
                                            .destructive,
                                    )
                                    KnowlySecondaryButton(
                                        text = stringResource(
                                            R.string.reader_retry_save_result,
                                        ),
                                        onClick = viewModel::retrySaveResult,
                                    )
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(
                                    KnowlySpacing.Xs,
                                ),
                            ) {
                                KnowlySecondaryButton(
                                    text = stringResource(R.string.reader_retake),
                                    fillWidth = false,
                                    modifier = Modifier.weight(1f),
                                    onClick = { viewModel.start() },
                                )
                                KnowlyPrimaryButton(
                                    text = stringResource(
                                        R.string.reader_back_to_course,
                                    ),
                                    fillWidth = false,
                                    modifier = Modifier.weight(1f),
                                    onClick = callbacks.onBack,
                                )
                            }
                        }
                    }
                    item(key = "review-heading", contentType = "review-heading") {
                        KnowlySectionHeader(
                            text = stringResource(
                                R.string.reader_review_answers,
                            ),
                        )
                    }
                    itemsIndexed(
                        assessment.questions,
                        key = { _, question -> "review:${question.id.value}" },
                        contentType = { _, _ -> "review-row" },
                    ) { index, question ->
                        val presented = viewModel.presented.getOrNull(index)
                        val draft = viewModel.drafts.getOrNull(index)
                            ?: AnswerDraft()
                        val correct = outcome?.correctByIndex
                            ?.getOrNull(index) ?: false
                        KnowlyCard(variant = KnowlyCardVariant.Flat) {
                            Text(
                                text = stringResource(
                                    R.string.reader_question_of,
                                    index + 1,
                                    viewModel.totalCount,
                                ) + " · " + stringResource(
                                    if (correct) {
                                        R.string.reader_correct
                                    } else {
                                        R.string.reader_incorrect
                                    },
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (correct) {
                                    LocalKnowlyPalette.current.success
                                } else {
                                    LocalKnowlyPalette.current.destructive
                                },
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            if (presented != null) {
                                QuestionAnswerView(
                                    presented = presented,
                                    draft = draft,
                                    onDraftChange = {},
                                    enabled = false,
                                    revealedCorrect = correct,
                                )
                            } else {
                                MarkdownText(markdown = question.question)
                            }
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            Text(
                                text = stringResource(
                                    R.string.reader_your_answer,
                                    draftAnswerText(
                                        question, draft,
                                        stringResource(R.string.reader_true),
                                        stringResource(R.string.reader_false),
                                    )
                                        ?: stringResource(
                                            R.string.reader_no_answer,
                                        ),
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (!correct) {
                                Text(
                                    text = stringResource(
                                        R.string.reader_correct_answer,
                                        correctAnswerText(
                                            question,
                                            stringResource(R.string.reader_true),
                                            stringResource(R.string.reader_false),
                                        ),
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                            question.explanation?.takeIf { it.isNotBlank() }
                                ?.let { explanation ->
                                    Spacer(Modifier.height(KnowlySpacing.Xs))
                                    MarkdownText(markdown = explanation)
                                }
                        }
                    }
                    itemsIndexed(
                        viewModel.examQuestions,
                        key = { _, q -> "review-exam:${q.id}" },
                        contentType = { _, _ -> "review-exam-row" },
                    ) { examIndex, question ->
                        val index = assessment.questions.size + examIndex
                        val fraction = outcome?.fractionByIndex
                            ?.getOrNull(index) ?: 0.0
                        val correct = fraction >= 1.0
                        KnowlyCard(variant = KnowlyCardVariant.Flat) {
                            Text(
                                text = stringResource(
                                    R.string.reader_question_of,
                                    index + 1,
                                    viewModel.totalCount,
                                ) + " · " + stringResource(
                                    when {
                                        correct -> R.string.reader_correct
                                        fraction > 0.0 ->
                                            R.string.reader_partly_correct
                                        else -> R.string.reader_incorrect
                                    },
                                ) + " · " + stringResource(
                                    R.string.reader_marks_earned,
                                    formatAssessmentMarks(
                                        fraction * question.points,
                                    ),
                                    formatAssessmentMarks(question.points),
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = when {
                                    correct ->
                                        LocalKnowlyPalette.current.success
                                    fraction > 0.0 ->
                                        LocalKnowlyPalette.current.warning
                                    else ->
                                        LocalKnowlyPalette.current.destructive
                                },
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            AssessmentExamQuestion(
                                question = question,
                                seed = viewModel.seed +
                                    examIndex * 1_000_003,
                                value = viewModel.examAnswers[question.id]
                                    ?: "",
                                enabled = false,
                                revealed = true,
                                onChange = {},
                            )
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            Text(
                                text = stringResource(
                                    R.string.reader_your_answer,
                                    viewModel.examAnswers[question.id]
                                        ?.takeIf { it.isNotBlank() }
                                        ?: stringResource(
                                            R.string.reader_no_answer,
                                        ),
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (!correct) {
                                val key = examDisplayAnswer(question)
                                if (key.isNotBlank()) {
                                    Text(
                                        text = stringResource(
                                            R.string.reader_correct_answer,
                                            key,
                                        ),
                                        style = MaterialTheme.typography
                                            .bodyLarge,
                                    )
                                }
                            }
                            question.explanation
                                ?.takeIf { it.isNotBlank() }
                                ?.let { explanation ->
                                    Spacer(Modifier.height(KnowlySpacing.Xs))
                                    MarkdownText(markdown = explanation)
                                }
                        }
                    }
                    item(contentType = "spacer") { Spacer(Modifier.height(KnowlySpacing.Xxl)) }
                }
            }
        }
    }

    if (confirmSubmit && assessment != null) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.reader_submit_confirm_title),
            body = stringResource(
                R.string.reader_submit_confirm_body,
                unansweredCount(
                    assessment, viewModel.drafts,
                    viewModel.examQuestions, viewModel.examAnswers,
                ),
                pluralStringResource(
                    R.plurals.reader_count_questions,
                    viewModel.totalCount, viewModel.totalCount,
                ),
            ),
            confirmText = stringResource(R.string.reader_submit),
            dismissText = stringResource(R.string.reader_cancel),
            closeContentDescription = stringResource(R.string.reader_cancel),
            onConfirm = {
                confirmSubmit = false
                viewModel.submit()
            },
            onDismiss = { confirmSubmit = false },
        )
    }
    if (confirmLeave) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.reader_leave_title),
            body = stringResource(R.string.reader_leave_body),
            confirmText = stringResource(R.string.reader_leave_confirm),
            dismissText = stringResource(R.string.reader_cancel),
            closeContentDescription = stringResource(R.string.reader_cancel),
            onConfirm = {
                confirmLeave = false
                callbacks.onBack()
            },
            onDismiss = { confirmLeave = false },
        )
    }
}

@Composable
private fun AssessmentHint(question: Question) {
    var shown by remember(question.id) { mutableStateOf(false) }
    val hint = question.hint?.takeIf { it.isNotBlank() } ?: return
    if (shown) {
        Text(
            text = stringResource(R.string.reader_hint_label) + ": " + hint,
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
    } else {
        io.github.frxdwashere.knowly.core.designsystem.KnowlyButton(
            text = stringResource(R.string.reader_show_hint),
            variant = io.github.frxdwashere.knowly.core.designsystem
                .KnowlyButtonVariant.Ghost,
            onClick = { shown = true },
        )
    }
}
