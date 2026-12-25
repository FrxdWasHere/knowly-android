package io.github.frxdwashere.knowly.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEyebrow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.LabelChipsRow
import io.github.frxdwashere.knowly.core.designsystem.LabelFilterRow
import io.github.frxdwashere.knowly.core.designsystem.LabelPickerDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySearchField
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySegmented
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.BinderLabelLogic
import io.github.frxdwashere.knowly.core.domain.bestPercentage
import io.github.frxdwashere.knowly.core.domain.courseCompletion
import io.github.frxdwashere.knowly.core.domain.lesson
import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.core.model.CheatSheetId
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.ReadingStatus
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import kotlin.math.roundToInt

/**
 * Library (courses/modules/cheat sheets + structured search), course
 * detail (modules/lessons/quizzes/final exam/sources) and cheat-sheet
 * detail. All data comes from the structured repository APIs; nothing
 * here invents content.
 */

@Composable
fun ReaderLibraryScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    callbacks: ReaderCallbacks,
    modifier: Modifier = Modifier,
    showBack: Boolean = false,
) {
    val viewModel: ReaderLibraryViewModel = viewModel(
        key = "reader-library:${profile.name}",
        factory = viewModelFactory {
            initializer { ReaderLibraryViewModel(repository, profile) }
        },
    )
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showAllCourses by rememberSaveable { mutableStateOf(false) }
    // Web courses/modules index label filter: "all" or one label
    // id, applied over the All/Reading/Saved tab. Cheat sheets
    // carry no labels, so a label filter hides them rather than
    // pretending they match. A deleted label resets the filter.
    var labelFilter by rememberSaveable { mutableStateOf("all") }
    LaunchedEffect(viewModel.binderLabels) {
        if (labelFilter != "all" &&
            viewModel.binderLabels.none { it.id == labelFilter }
        ) {
            labelFilter = "all"
        }
    }
    val library = viewModel.library
    val isEmpty = library.courses.isEmpty() && library.modules.isEmpty() &&
        library.cheatSheets.isEmpty()
    // All / Reading / Saved filtering memoised here, not re-run inside
    // the LazyColumn DSL on every recomposition (search keystrokes
    // recompose this screen while the lists sit below).
    val courses = remember(library.courses, tab, labelFilter) {
        library.courses.filter { course ->
            BinderLabelLogic.matchesFilter(
                course.labelIds, labelFilter,
            ) && when (tab) {
                1 -> course.completionFraction > 0.0 &&
                    course.completionFraction < 1.0
                2 -> course.favorite
                else -> true
            }
        }
    }
    val modules = remember(library.modules, tab, labelFilter) {
        library.modules.filter { module ->
            BinderLabelLogic.matchesFilter(
                module.labelIds, labelFilter,
            ) && when (tab) {
                1 -> module.completionFraction > 0.0 &&
                    module.completionFraction < 1.0
                2 -> module.favorite
                else -> true
            }
        }
    }
    val sheets = if (tab == 0 && labelFilter == "all") {
        library.cheatSheets
    } else {
        emptyList()
    }
    val inProgress = remember(courses) {
        courses.filter {
            it.completionFraction > 0.0 && it.completionFraction < 1.0
        }
    }

    ReaderScaffold(
        title = stringResource(R.string.reader_library_title),
        eyebrow = stringResource(R.string.reader_library_eyebrow),
        onBack = if (showBack) callbacks.onBack else null,
        message = viewModel.message,
        onClearMessage = viewModel::clearMessage,
        modifier = modifier,
    ) {
        when (viewModel.phase) {
            LoadPhase.LOADING -> ReaderLoading()
            LoadPhase.FAILED -> ReaderLoadFailed(onRetry = viewModel::retryLoad)
            LoadPhase.NOT_FOUND -> ReaderNotFound()
            LoadPhase.READY -> BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
            ) {
                // Adaptive course grid: one calm column at large
                // font / narrow width (titles never clip), two on
                // phones, three once the reading column is wide.
                val fontScale = LocalDensity.current.fontScale
                val courseColumns = when {
                    maxWidth < 340.dp || fontScale >= 1.4f -> 1
                    maxWidth >= 620.dp && fontScale <= 1.15f -> 3
                    else -> 2
                }
                // Chunked once per (courses, expanded, columns): the
                // LazyColumn DSL re-runs on every search keystroke.
                val courseRows = remember(
                    courses, showAllCourses, courseColumns,
                ) {
                    (if (showAllCourses) courses else courses.take(4))
                        .chunked(courseColumns)
                }
                LazyColumn(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                if (profile == AppProfile.DEMO) {
                    item(contentType = "banner") { ReaderDemoBanner() }
                }
                item(contentType = "search") {
                    KnowlySearchField(
                        value = viewModel.query,
                        onValueChange = viewModel::onQueryChange,
                        label = stringResource(R.string.reader_search_label),
                        placeholder = stringResource(
                            R.string.reader_search_placeholder,
                        ),
                        clearContentDescription = stringResource(
                            R.string.reader_clear_search,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (viewModel.query.isNotBlank()) {
                    when {
                        viewModel.searching -> item(contentType = "loading") {
                            Text(
                                text = stringResource(R.string.reader_searching),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LocalKnowlyPalette.current.mutedForeground,
                            )
                        }
                        viewModel.searchFailed -> item(contentType = "empty") {
                            KnowlyEmptyState(
                                title = stringResource(
                                    R.string.reader_load_failed_title,
                                ),
                                body = stringResource(
                                    R.string.reader_search_failed,
                                ),
                                icon = KnowlyIcons.TriangleAlert,
                                actionText = stringResource(R.string.reader_retry),
                                onAction = viewModel::retrySearch,
                            )
                        }
                        viewModel.hits.isEmpty() -> item(contentType = "empty") {
                            KnowlyEmptyState(
                                title = stringResource(
                                    R.string.reader_search_no_results_title,
                                ),
                                body = stringResource(
                                    R.string.reader_search_no_results_body,
                                ),
                                icon = KnowlyIcons.Search,
                            )
                        }
                        else -> {
                            item(contentType = "note") {
                                Text(
                                    text = pluralStringResource(R.plurals.reader_search_results, viewModel.hits.size, viewModel.hits.size),
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.semantics { heading() },
                                )
                            }
                            items(
                                viewModel.hits,
                                key = {
                                    "${it.entityKind}:${it.entityId}:${it.childId}"
                                },
                                contentType = { "reader-row" },
                            ) { hit ->
                                val kindLabel = stringResource(
                                    when (hit.entityKind) {
                                        "course" -> R.string.reader_hit_course
                                        "module" -> R.string.reader_hit_module
                                        "lesson" -> R.string.reader_hit_lesson
                                        "cheat-sheet" ->
                                            R.string.reader_hit_cheat_sheet
                                        else -> R.string.reader_hit_block
                                    },
                                )
                                ReaderRowCard(
                                    title = hit.title,
                                    subtitle = hit.subtitle,
                                    meta = kindLabel,
                                    emoji = null,
                                    colorToken = null,
                                    fallbackIcon = when (hit.entityKind) {
                                        "course" -> KnowlyIcons.GraduationCap
                                        "module" -> KnowlyIcons.BookOpen
                                        "lesson" -> KnowlyIcons.BookOpen
                                        "cheat-sheet" -> KnowlyIcons.ListChecks
                                        else -> KnowlyIcons.Layers
                                    },
                                    onClick = {
                                        viewModel.openHit(
                                            hit, callbacks.onNavigate,
                                        )
                                    },
                                )
                            }
                        }
                    }
                } else if (isEmpty) {
                    item(contentType = "empty") {
                        KnowlyEmptyState(
                            title = stringResource(R.string.reader_empty_title),
                            body = stringResource(R.string.reader_empty_body),
                            icon = KnowlyIcons.BookOpen,
                        )
                    }
                } else {
                    // All / Reading / Saved filter (Fred's courses
                    // inspo), real local data only: Reading = started
                    // but unfinished, Saved = favourites.
                    item(key = "filter", contentType = "filter") {
                        KnowlySegmented(
                            options = listOf(
                                stringResource(R.string.reader_filter_all),
                                stringResource(R.string.reader_filter_reading),
                                stringResource(R.string.reader_filter_saved),
                            ),
                            selectedIndex = tab,
                            onSelect = { tab = it },
                        )
                    }
                    if (viewModel.binderLabels.isNotEmpty()) {
                        item(
                            key = "label-filter",
                            contentType = "filter",
                        ) {
                            LabelFilterRow(
                                labels = viewModel.binderLabels,
                                filter = labelFilter,
                                onFilter = { labelFilter = it },
                                testTagPrefix = "reader-labels-filter",
                            )
                        }
                    }
                    if (courses.isEmpty() && modules.isEmpty() && sheets.isEmpty()) {
                        item(key = "filter-empty", contentType = "empty") {
                            if (labelFilter != "all") {
                                KnowlyEmptyState(
                                    title = stringResource(
                                        R.string.reader_labels,
                                    ),
                                    body = stringResource(
                                        R.string
                                            .reader_labels_filter_empty,
                                    ),
                                    icon = KnowlyIcons.Tag,
                                    actionText = stringResource(
                                        R.string
                                            .reader_labels_clear_filter,
                                    ),
                                    onAction = { labelFilter = "all" },
                                )
                            } else {
                                KnowlyEmptyState(
                                    title = stringResource(
                                        when (tab) {
                                            1 -> R.string
                                                .reader_filter_reading
                                            2 -> R.string
                                                .reader_filter_saved
                                            else -> R.string
                                                .reader_tab_courses
                                        },
                                    ),
                                    body = stringResource(
                                        when (tab) {
                                            1 -> R.string
                                                .reader_filter_empty_reading
                                            2 -> R.string
                                                .reader_filter_empty_saved
                                            else -> R.string
                                                .reader_empty_courses
                                        },
                                    ),
                                    icon = KnowlyIcons.GraduationCap,
                                )
                            }
                        }
                    }
                    // Continue rail: in-progress first (All tab only,
                    // Reading tab already is that list).
                    if (tab == 0 && inProgress.isNotEmpty()) {
                        item(key = "continue-header", contentType = "header") {
                            KnowlySectionHeader(
                                stringResource(R.string.reader_continue_heading),
                                modifier = Modifier.padding(top = KnowlySpacing.Sm),
                            )
                        }
                        item(key = "continue-rail", contentType = "rail") {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(
                                    KnowlySpacing.Md,
                                ),
                            ) {
                                items(
                                    inProgress,
                                    key = { "rail:" + it.id.value },
                                    contentType = { "course-card" },
                                ) { course ->
                                    CourseGridCard(
                                        course = course,
                                        binderLabels =
                                            viewModel.binderLabels,
                                        modifier = Modifier.width(248.dp),
                                        onClick = {
                                            callbacks.onNavigate(
                                                ReaderDestination.CourseDetail(
                                                    course.id.value,
                                                ),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                    // Courses grid: strong colour covers, real meta.
                    if (courses.isNotEmpty()) {
                        item(key = "courses-header", contentType = "header") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                KnowlySectionHeader(
                                    stringResource(
                                        if (tab == 0 && inProgress.isEmpty()) {
                                            R.string.reader_get_started_heading
                                        } else {
                                            R.string.reader_tab_courses
                                        },
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                if (courses.size > 4) {
                                    KnowlySecondaryButton(
                                        text = stringResource(
                                            if (showAllCourses) {
                                                R.string.reader_show_less
                                            } else {
                                                R.string.reader_view_all
                                            },
                                        ),
                                        onClick = { showAllCourses = !showAllCourses },
                                        fillWidth = false,
                                    )
                                }
                            }
                        }
                        items(
                            courseRows,
                            key = { row -> row.joinToString(":") { it.id.value } },
                            contentType = { "course-row" },
                        ) { row ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(
                                    KnowlySpacing.Md,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                row.forEach { course ->
                                    CourseGridCard(
                                        course = course,
                                        binderLabels =
                                            viewModel.binderLabels,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            callbacks.onNavigate(
                                                ReaderDestination.CourseDetail(
                                                    course.id.value,
                                                ),
                                            )
                                        },
                                    )
                                }
                                repeat(courseColumns - row.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    if (modules.isNotEmpty()) {
                        item(key = "modules-header", contentType = "header") {
                            KnowlySectionHeader(
                                stringResource(R.string.reader_tab_modules),
                                modifier = Modifier.padding(top = KnowlySpacing.Sm),
                            )
                        }
                        items(modules, key = { it.id.value }, contentType = { "reader-row" }) { module ->
                            ReaderRowCard(
                                title = module.title,
                                subtitle = module.description,
                                meta = listOf(
                                    module.subject,
                                    pluralStringResource(R.plurals.reader_blocks_count, module.blockCount, module.blockCount),
                                    pluralStringResource(R.plurals.reader_checkpoints_count, module.checkpointCount, module.checkpointCount),
                                ).filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                emoji = module.emoji,
                                colorToken = module.color,
                                fallbackIcon = KnowlyIcons.BookOpen,
                                favorite = module.favorite,
                                archived = module.archived,
                                progressFraction = module.completionFraction,
                                binderLabels = viewModel.binderLabels,
                                labelIds = module.labelIds,
                                onClick = {
                                    callbacks.onNavigate(
                                        ReaderDestination.Module(module.id.value),
                                    )
                                },
                            )
                        }
                    }
                    if (sheets.isNotEmpty()) {
                        item(key = "sheets-header", contentType = "header") {
                            KnowlySectionHeader(
                                stringResource(R.string.reader_tab_cheat_sheets),
                                modifier = Modifier.padding(top = KnowlySpacing.Sm),
                            )
                        }
                        items(sheets, key = { it.id.value }, contentType = { "reader-row" }) { sheet ->
                            ReaderRowCard(
                                title = sheet.title,
                                subtitle = sheet.subject
                                    .takeIf { it.isNotBlank() },
                                meta = stringResource(
                                    R.string.reader_sections_points,
                                    pluralStringResource(
                                        R.plurals.reader_count_sections,
                                        sheet.sectionCount, sheet.sectionCount,
                                    ),
                                    pluralStringResource(
                                        R.plurals.reader_count_points,
                                        sheet.pointCount, sheet.pointCount,
                                    ),
                                ),
                                emoji = null,
                                colorToken = sheet.color,
                                fallbackIcon = KnowlyIcons.ListChecks,
                                onClick = {
                                    callbacks.onNavigate(
                                        ReaderDestination.CheatSheet(sheet.id.value),
                                    )
                                },
                            )
                        }
                    }
                }
                item(contentType = "spacer") { Spacer(Modifier.height(KnowlySpacing.Xxl)) }
                }
            }
        }
    }
}


/**
 * Course card with a strong colour cover (authored colour token when
 * present, else a Bound Edition block colour), real lessons/
 * checkpoints/progress meta. No prices, ratings, or fake featured.
 */
@Composable
private fun CourseGridCard(
    course: io.github.frxdwashere.knowly.data.library.CourseSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    binderLabels: List<BinderLabel> = emptyList(),
) {
    val palette = LocalKnowlyPalette.current
    val cover = parseHexColor(course.color)
        ?: palette.blockColors[
            Math.floorMod(course.id.value.hashCode(), palette.blockColors.size)
        ]
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(KnowlyRadius.Card))
            .background(palette.surface, RoundedCornerShape(KnowlyRadius.Card))
            .border(
                KnowlyBorder.Hairline,
                palette.border,
                RoundedCornerShape(KnowlyRadius.Card),
            )
            .heightIn(min = KnowlyMinTarget)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = palette.primary),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {},
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // Min, not fixed: the emoji is sp-sized and at 200%
                // text exceeds an 88dp cover and clips.
                .heightIn(min = 88.dp)
                .background(
                    cover,
                    RoundedCornerShape(
                        topStart = KnowlyRadius.Card,
                        topEnd = KnowlyRadius.Card,
                    ),
                )
                .padding(KnowlySpacing.Md),
            contentAlignment = Alignment.BottomStart,
        ) {
            val emoji = course.emoji
            if (!emoji.isNullOrBlank()) {
                Text(
                    text = emoji,
                    style = MaterialTheme.typography.headlineMedium,
                )
            } else {
                KnowlyIcon(
                    icon = KnowlyIcons.GraduationCap,
                    tint = palette.ink,
                )
            }
            if (course.favorite) {
                KnowlyIcon(
                    icon = KnowlyIcons.Star,
                    tint = palette.ink,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }
        Column(modifier = Modifier.padding(KnowlySpacing.Md)) {
            Text(
                text = course.title,
                style = KnowlyTextStyles.CardTitle,
                color = palette.foreground,
            )
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                text = listOf(
                    course.subject,
                    pluralStringResource(
                        R.plurals.reader_lessons_count,
                        course.lessonCount,
                        course.lessonCount,
                    ),
                    pluralStringResource(
                        R.plurals.reader_checkpoints_count,
                        course.checkpointCount,
                        course.checkpointCount,
                    ),
                ).filter { it.isNotBlank() }.joinToString(" · "),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
            )
            if (course.labelIds.isNotEmpty() &&
                binderLabels.isNotEmpty()
            ) {
                Spacer(Modifier.height(KnowlySpacing.Sm))
                LabelChipsRow(
                    labels = binderLabels,
                    labelIds = course.labelIds,
                )
            }
            if (course.completionFraction > 0.0) {
                Spacer(Modifier.height(KnowlySpacing.Sm))
                ReaderProgressRow(course.completionFraction)
            }
        }
    }
}

// ------------------------------------------------------------ course detail

@Composable
fun CourseDetailScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    courseId: String,
    callbacks: ReaderCallbacks,
    modifier: Modifier = Modifier,
) {
    val viewModel: CourseDetailViewModel = viewModel(
        key = "reader-course:${profile.name}:$courseId",
        factory = viewModelFactory {
            initializer {
                CourseDetailViewModel(repository, profile, CourseId(courseId))
            }
        },
    )
    // Refresh progress when returning from a lesson/assessment.
    LaunchedEffect(courseId) { viewModel.load() }
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var showLabelPicker by remember { mutableStateOf(false) }
    val course = viewModel.course

    ReaderScaffold(
        title = course?.title ?: stringResource(R.string.reader_tab_courses),
        eyebrow = course?.subject?.takeIf { it.isNotBlank() },
        onBack = callbacks.onBack,
        message = viewModel.message,
        onClearMessage = viewModel::clearMessage,
        modifier = modifier,
    ) {
        when {
            viewModel.phase == LoadPhase.LOADING -> ReaderLoading()
            viewModel.phase == LoadPhase.FAILED ->
                ReaderLoadFailed(onRetry = viewModel::load)
            viewModel.phase == LoadPhase.NOT_FOUND || course == null ->
                ReaderNotFound()
            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
            ) {
                if (viewModel.isDemo) {
                    item(contentType = "banner") { ReaderDemoBanner() }
                }
                item(contentType = "header") {
                    Column(
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Md),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ReaderIdentityTile(
                                emoji = course.emoji,
                                colorToken = course.color,
                                fallbackIcon = KnowlyIcons.GraduationCap,
                                size = 64.dp,
                            )
                            Spacer(Modifier.width(KnowlySpacing.Md))
                            ReaderMetaChips(
                                chips = listOfNotNull(
                                    course.level?.takeIf { it.isNotBlank() },
                                    wholeMinutes(course.estimatedMinutes)?.let {
                                        stringResource(R.string.reader_minutes, it)
                                    },
                                    pluralStringResource(R.plurals.reader_lessons_count, course.lessons.size, course.lessons.size),
                                    if (course.archived) {
                                        stringResource(R.string.reader_archived)
                                    } else {
                                        null
                                    },
                                ) + course.tags,
                            )
                        }
                        course.description?.takeIf { it.isNotBlank() }
                            ?.let { description ->
                                MarkdownText(markdown = description)
                            }
                        ReaderProgressRow(
                            courseCompletion(course, viewModel.progress),
                        )
                        ReaderDetailActions(
                            favorite = course.favorite,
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
                            labelIds = course.labelIds,
                            readOnly = viewModel.isDemo,
                            pickerTestTag = "course-labels-picker",
                            onOpenPicker = { showLabelPicker = true },
                        )
                        if (!viewModel.isDemo) {
                            ReaderExamActions(
                                onBuildExam = {
                                    callbacks.onBuildExam(
                                        "course",
                                        course.id.value,
                                        course.title,
                                        course.subject,
                                    )
                                },
                                onForgeExam = {
                                    callbacks.onForgeExam(
                                        "course",
                                        course.id.value,
                                        course.title,
                                        course.subject,
                                    )
                                },
                            )
                        }
                    }
                }
                if (course.objectives.isNotEmpty()) {
                    item(contentType = "section") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Sm),
                        ) {
                            KnowlySectionHeader(
                                text = stringResource(R.string.reader_objectives),
                            )
                            course.objectives.forEach { objective ->
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "•",
                                        color = LocalKnowlyPalette.current.primary,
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
                item(contentType = "header") {
                    KnowlySectionHeader(
                        text = stringResource(R.string.reader_modules_heading),
                    )
                }
                course.modules.forEach { module ->
                    item(key = "module:${module.id.value}", contentType = "module") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Sm),
                        ) {
                            Text(
                                text = module.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.semantics { heading() },
                            )
                            module.summary?.takeIf { it.isNotBlank() }
                                ?.let { summary ->
                                    MarkdownText(
                                        markdown = summary,
                                        style = MaterialTheme.typography
                                            .bodyMedium,
                                        color = LocalKnowlyPalette.current
                                            .mutedForeground,
                                    )
                                }
                        }
                    }
                    items(
                        module.lessons,
                        key = { "lesson:${it.id.value}" },
                        contentType = { "lesson-row" },
                    ) { lesson ->
                        val lessonProgress = viewModel.progress
                            ?.lesson(lesson.id)
                        val status = lessonProgress?.status
                            ?: ReadingStatus.NOT_STARTED
                        val statusLabel = stringResource(
                            when (status) {
                                ReadingStatus.COMPLETED ->
                                    R.string.reader_status_completed
                                ReadingStatus.IN_PROGRESS ->
                                    R.string.reader_status_in_progress
                                ReadingStatus.NOT_STARTED ->
                                    R.string.reader_status_not_started
                            },
                        )
                        ReaderRowCard(
                            title = lesson.title,
                            subtitle = lesson.summary,
                            meta = listOfNotNull(
                                statusLabel,
                                wholeMinutes(lesson.estimatedMinutes)?.let {
                                    stringResource(R.string.reader_minutes, it)
                                },
                                // Native checkpoints plus the
                                // lesson's preserved exam-grade
                                // pool — an exam-grade-only lesson
                                // still shows its count.
                                (lesson.questions.size +
                                    (viewModel.lessonExamCounts[
                                        lesson.id.value
                                    ] ?: 0)).takeIf { it > 0 }?.let {
                                    pluralStringResource(
                                        R.plurals.reader_checkpoints_count,
                                        it, it,
                                    )
                                },
                            ).joinToString(" · "),
                            emoji = null,
                            colorToken = course.color,
                            fallbackIcon = when (status) {
                                ReadingStatus.COMPLETED ->
                                    KnowlyIcons.CircleCheck
                                ReadingStatus.IN_PROGRESS ->
                                    KnowlyIcons.BookOpen
                                ReadingStatus.NOT_STARTED ->
                                    KnowlyIcons.Circle
                            },
                            progressFraction = lessonProgress?.readFraction
                                ?.takeIf {
                                    status == ReadingStatus.IN_PROGRESS
                                },
                            onClick = {
                                callbacks.onNavigate(
                                    ReaderDestination.Lesson(
                                        courseId, lesson.id.value,
                                    ),
                                )
                            },
                        )
                    }
                    module.quiz?.let { quiz ->
                        item(key = "quiz:${quiz.id.value}", contentType = "quiz") {
                            AssessmentRow(
                                assessment = quiz,
                                examQuestionCount = viewModel
                                    .assessmentExamCounts[quiz.id.value] ?: 0,
                                label = stringResource(R.string.reader_quiz),
                                bestPercentage = viewModel.progress
                                    ?.bestPercentage(quiz.id),
                                onClick = {
                                    callbacks.onNavigate(
                                        ReaderDestination.Assessment(
                                            courseId, quiz.id.value,
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
                course.finalExam?.let { exam ->
                    item(key = "final:${exam.id.value}", contentType = "final") {
                        AssessmentRow(
                            assessment = exam,
                            examQuestionCount = viewModel
                                .assessmentExamCounts[exam.id.value] ?: 0,
                            label = stringResource(R.string.reader_final_exam),
                            bestPercentage = viewModel.progress
                                ?.bestPercentage(exam.id),
                            onClick = {
                                callbacks.onNavigate(
                                    ReaderDestination.Assessment(
                                        courseId, exam.id.value,
                                    ),
                                )
                            },
                        )
                    }
                }
                if (course.linkedDeckIds.isNotEmpty()) {
                    item(contentType = "section") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Sm),
                        ) {
                            KnowlySectionHeader(
                                text = stringResource(
                                    R.string.reader_linked_decks,
                                ),
                            )
                            course.linkedDeckIds.forEach { deckId ->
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
                    }
                }
                if (course.sources.isNotEmpty()) {
                    item(contentType = "header") {
                        KnowlySectionHeader(
                            text = stringResource(R.string.reader_sources),
                        )
                    }
                    items(course.sources, key = { "source:${it.id}" }, contentType = { "source-row" }) { source ->
                        var expanded by remember(source.id) {
                            mutableStateOf(false)
                        }
                        KnowlyCard(
                            onClick = { expanded = !expanded },
                            contentDescription = source.title,
                            variant = KnowlyCardVariant.Flat,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = source.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                KnowlyIcon(
                                    icon = if (expanded) {
                                        KnowlyIcons.ChevronDown
                                    } else {
                                        KnowlyIcons.ChevronRight
                                    },
                                    tint = LocalKnowlyPalette.current
                                        .mutedForeground,
                                )
                            }
                            if (expanded && source.content.isNotBlank()) {
                                Spacer(Modifier.height(KnowlySpacing.Xs))
                                MarkdownText(
                                    markdown = source.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
                item(contentType = "spacer") { Spacer(Modifier.height(KnowlySpacing.Xxl)) }
            }
        }
    }
    if (showLabelPicker && course != null && !viewModel.isDemo) {
        LabelPickerDialog(
            labels = viewModel.binderLabels,
            labelIds = course.labelIds,
            description = stringResource(
                R.string.reader_labels_picker_course,
            ),
            onChange = viewModel::setLabelIds,
            onManage = {
                showLabelPicker = false
                callbacks.onManageLabels()
            },
            onDismiss = { showLabelPicker = false },
        )
    }
    if (confirmDelete && course != null) {
        KnowlyConfirmDialog(
            title = stringResource(
                R.string.reader_delete_confirm_title, course.title,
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

@Composable
private fun AssessmentRow(
    assessment: Assessment,
    examQuestionCount: Int = 0,
    label: String,
    bestPercentage: Double?,
    onClick: () -> Unit,
) {
    val meta = listOfNotNull(
        stringResource(
            R.string.reader_assessment_meta,
            pluralStringResource(
                R.plurals.reader_count_questions,
                assessment.questions.size + examQuestionCount,
                assessment.questions.size + examQuestionCount,
            ),
            assessment.passingScore.roundToInt(),
        ),
        wholeMinutes(assessment.timeLimitMinutes)?.let {
            stringResource(R.string.reader_assessment_time_limit, it)
        },
        bestPercentage?.let {
            stringResource(R.string.reader_best_score, it.roundToInt())
        } ?: stringResource(R.string.reader_not_taken),
    ).joinToString(" · ")
    ReaderRowCard(
        title = assessment.title.ifBlank { label },
        subtitle = label,
        meta = meta,
        emoji = null,
        colorToken = null,
        fallbackIcon = KnowlyIcons.Trophy,
        onClick = onClick,
    )
}

// ------------------------------------------------------------ cheat sheet

@Composable
fun CheatSheetScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    sheetId: String,
    callbacks: ReaderCallbacks,
    modifier: Modifier = Modifier,
) {
    val viewModel: CheatSheetViewModel = viewModel(
        key = "reader-sheet:${profile.name}:$sheetId",
        factory = viewModelFactory {
            initializer {
                CheatSheetViewModel(
                    repository, profile, CheatSheetId(sheetId),
                )
            }
        },
    )
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
    val sheet = viewModel.sheet

    ReaderScaffold(
        title = sheet?.title ?: stringResource(R.string.reader_cheat_sheet),
        eyebrow = sheet?.subject?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.reader_cheat_sheet),
        onBack = callbacks.onBack,
        message = viewModel.message,
        onClearMessage = viewModel::clearMessage,
        modifier = modifier,
    ) {
        when {
            viewModel.phase == LoadPhase.LOADING -> ReaderLoading()
            viewModel.phase == LoadPhase.FAILED ->
                ReaderLoadFailed(onRetry = viewModel::load)
            viewModel.phase == LoadPhase.NOT_FOUND || sheet == null ->
                ReaderNotFound()
            else -> {
                // Remembered per (sheet, filter): unremembered, every
                // recomposition (busy/message/favourite flips, not
                // just keystrokes) lowercased every point and handed
                // the LazyColumn a fresh sections list.
                val sections = remember(sheet, filter) {
                    filterCheatSections(sheet.sections, filter)
                }
                val pointCount = remember(sheet) {
                    sheet.sections.sumOf { it.points.size }
                }
                val bulletColor = remember(sheet.color) {
                    parseHexColor(sheet.color)
                } ?: LocalKnowlyPalette.current.primary
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    if (viewModel.isDemo) {
                        item(contentType = "banner") { ReaderDemoBanner() }
                    }
                    item(contentType = "header") {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Md),
                        ) {
                            ReaderMetaChips(
                                chips = listOf(
                                    stringResource(
                                        R.string.reader_sections_points,
                                        pluralStringResource(
                                            R.plurals.reader_count_sections,
                                            sheet.sections.size,
                                            sheet.sections.size,
                                        ),
                                        pluralStringResource(
                                            R.plurals.reader_count_points,
                                            pointCount,
                                            pointCount,
                                        ),
                                    ),
                                ),
                            )
                            ReaderDetailActions(
                                favorite = null,
                                busy = viewModel.busy,
                                onToggleFavorite = null,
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
                            KnowlySearchField(
                                value = filter,
                                onValueChange = { filter = it },
                                label = stringResource(
                                    R.string.reader_cheat_filter_label,
                                ),
                                placeholder = stringResource(
                                    R.string.reader_cheat_filter_placeholder,
                                ),
                                clearContentDescription = stringResource(
                                    R.string.reader_clear_search,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (sheet.sections.isEmpty()) {
                        item(contentType = "empty") {
                            KnowlyEmptyState(
                                title = stringResource(
                                    R.string.reader_cheat_sheet,
                                ),
                                body = stringResource(
                                    R.string.reader_cheat_empty,
                                ),
                                icon = KnowlyIcons.ListChecks,
                            )
                        }
                    } else if (sections.isEmpty()) {
                        item(contentType = "empty") {
                            KnowlyEmptyState(
                                title = stringResource(
                                    R.string.reader_search_no_results_title,
                                ),
                                body = stringResource(
                                    R.string.reader_cheat_no_matches,
                                ),
                                icon = KnowlyIcons.Search,
                            )
                        }
                    } else {
                        items(sections, key = { it.id.value }, contentType = { "cheat-section" }) { section ->
                            KnowlyCard(
                                variant = KnowlyCardVariant.Flat,
                                contentPadding = PaddingValues(
                                        KnowlySpacing.CardPaddingRoomy,
                                    ),
                            ) {
                                Text(
                                    text = section.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.semantics { heading() },
                                )
                                Spacer(Modifier.height(KnowlySpacing.Xs))
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(
                                        KnowlySpacing.Xs,
                                    ),
                                ) {
                                    section.points.forEach { point ->
                                        Row(modifier = Modifier.fillMaxWidth()) {
                                            Text(
                                                text = "•",
                                                color = bulletColor,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.width(
                                                    KnowlySpacing.Md,
                                                ),
                                            )
                                            MarkdownText(
                                                markdown = point.text,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(contentType = "spacer") { Spacer(Modifier.height(KnowlySpacing.Xxl)) }
                }
            }
        }
    }
    if (confirmDelete && sheet != null) {
        KnowlyConfirmDialog(
            title = stringResource(
                R.string.reader_delete_confirm_title, sheet.title,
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

/** Small labelled chip row helper for detail headers. */
@Composable
internal fun ReaderEyebrowChip(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        KnowlyEyebrow(text = text)
        Spacer(Modifier.width(KnowlySpacing.Xs))
        KnowlyChip(text = text)
    }
}
