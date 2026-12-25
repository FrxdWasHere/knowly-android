package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEyebrow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySparkline
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlyProgressIndicator
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.designsystem.knowlyDotGrid
import io.github.frxdwashere.knowly.core.domain.currentStreak
import io.github.frxdwashere.knowly.core.domain.levelFromXp
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.feature.home.library.continueDecks
import io.github.frxdwashere.knowly.feature.home.library.reviewSummary

/**
 * Spacious redesign scaffold (Fred 2026-12-23, cramped layout):
 * 20dp phone gutter floor, a centred 720dp reading column on wide
 * windows, generous air under the header, and the PageHeader anatomy
 * at compact (calmer) title size on the main destinations. Paper
 * background shows through from the shell (Potato-flat there).
 *
 * The header takes focus on entry so TalkBack/keyboard users start at
 * the top of the new screen instead of wherever focus was (H12). At
 * 200% text the header simply grows; nothing is fixed-height.
 */
@Composable
internal fun ScreenScaffold(
    title: String,
    eyebrow: String? = null,
    description: String? = null,
    compactTitle: Boolean = false,
    dotGrid: Boolean = false,
    backLabel: String? = null,
    onBack: (() -> Unit)? = null,
    topContent: (@Composable () -> Unit)? = null,
    headerActions: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(title) {
        runCatching { titleFocus.requestFocus() }
    }
    BoxWithConstraints(
        // No own background paint: the shell's paper background
        // (lavender blobs/contours, Potato-flat) shows through every
        // destination; dotGrid param kept for call-site compatibility.
        modifier = Modifier.fillMaxSize(),
    ) {
        val gutter = maxOf(20.dp, KnowlySpacing.gutterForWidth(maxWidth))
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = ContentMaxWidth)
                .fillMaxSize()
                .padding(
                    start = gutter,
                    end = gutter,
                    top = KnowlySpacing.Lg,
                ),
        ) {
            if (topContent != null) {
                topContent()
                Spacer(Modifier.height(KnowlySpacing.Md))
            }
            if (backLabel != null && onBack != null) {
                KnowlyButton(
                    text = backLabel,
                    onClick = onBack,
                    variant = KnowlyButtonVariant.Ghost,
                    leadingIcon = KnowlyIcons.ChevronLeft,
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
            }
            // Auto-focus above is for TalkBack/keyboard start-at-top.
            // No visible ring: the header is not interactive, and the
            // initial programmatic focus painted a red box around the
            // title for touch users/screenshots (input mode defaults
            // to Keyboard, so gating on it did not help). Heading +
            // live-region semantics carry the accessibility signal.
            Box(
                modifier = Modifier
                    .focusRequester(titleFocus)
                    .focusable()
                    .semantics { heading() }
                    .padding(KnowlySpacing.Xxs),
            ) {
                KnowlyPageHeader(
                    title = title,
                    eyebrow = eyebrow,
                    description = description,
                    compactTitle = compactTitle,
                    actions = headerActions,
                )
            }
            Spacer(Modifier.height(KnowlySpacing.Xl))
            // Bound the content height: a LazyColumn inside a
            // wrap-height Column never scrolls (found by the API 26
            // smoke: Start Daily Review below the fold, unreachable).
            Box(Modifier.weight(1f).fillMaxWidth()) {
                content()
            }
        }
    }
}


/** Spacious-redesign geometry shared by Home/Review/Library/More. */
internal val ContentMaxWidth = 720.dp
internal val SectionGap = 32.dp
internal val CardPaddingRoomy = 24.dp
internal val CardPaddingCalm = 20.dp

/**
 * Calm section header: mono eyebrow over a 20sp semibold title.
 * Replaces the 22sp section header on the main destinations so
 * sections stop competing with the page title and the one primary
 * action; hierarchy comes from spacing, not size.
 */
@Composable
internal fun CalmSectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    description: String? = null,
) {
    Column(modifier = modifier) {
        if (eyebrow != null) {
            KnowlyEyebrow(text = eyebrow)
            Spacer(Modifier.height(KnowlySpacing.Xxs))
        }
        Text(
            text = text,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            color = LocalKnowlyPalette.current.foreground,
        )
        if (description != null) {
            Spacer(Modifier.height(KnowlySpacing.Xxs))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }
    }
}

/** One figure in a [SummaryStrip]; [detail] is the quiet second line. */
internal data class SummaryItem(
    val value: String,
    val label: String,
    val icon: ImageVector? = null,
    val accent: Color? = null,
    val valueColor: Color? = null,
    val detail: String? = null,
)

/**
 * One calm summary strip instead of competing stat tiles/KPIs:
 * figures share a single hairline surface (or sit unboxed inside a
 * hero card), separated by hairline dividers, values at card-title
 * size rather than 28sp KPI size. Spoken form stays "Label: value"
 * (plus detail), exactly as the old KPI semantics. At 200% text the
 * strip stacks into full-width rows so nothing squeezes or clips.
 */
@Composable
internal fun SummaryStrip(
    items: List<SummaryItem>,
    modifier: Modifier = Modifier,
    bordered: Boolean = true,
) {
    val palette = LocalKnowlyPalette.current
    val largeText = LocalDensity.current.fontScale >= 1.6f
    val boxModifier = if (bordered) {
        modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(KnowlyRadius.Card))
            .border(
                KnowlyBorder.Hairline,
                palette.border,
                RoundedCornerShape(KnowlyRadius.Card),
            )
            .padding(horizontal = CardPaddingCalm, vertical = KnowlySpacing.Md)
    } else {
        modifier.fillMaxWidth()
    }
    if (largeText) {
        Column(
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
            modifier = boxModifier,
        ) {
            items.forEach { item -> SummaryStripRow(item) }
        }
    } else {
        Row(
            modifier = boxModifier.height(IntrinsicSize.Max),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(KnowlyBorder.Hairline)
                            .background(palette.border),
                    )
                }
                SummaryStripCell(
                    item = item,
                    modifier = Modifier
                        .weight(1f)
                        .padding(
                            start = if (index == 0) 0.dp else KnowlySpacing.Md,
                            end = if (index == items.lastIndex) {
                                0.dp
                            } else {
                                KnowlySpacing.Md
                            },
                        ),
                )
            }
        }
    }
}

@Composable
private fun SummaryStripCell(item: SummaryItem, modifier: Modifier = Modifier) {
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = summarySpoken(item)
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (item.icon != null) {
                KnowlyIcon(
                    icon = item.icon,
                    tint = item.accent ?: item.valueColor ?: palette.foreground,
                )
                Spacer(Modifier.width(KnowlySpacing.Xs))
            }
            Text(
                text = item.value,
                style = KnowlyTextStyles.CardTitle,
                color = item.valueColor ?: palette.foreground,
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Xxs))
        Text(
            text = item.label,
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
        if (item.detail != null) {
            Text(
                text = item.detail,
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
        }
    }
}

@Composable
private fun SummaryStripRow(item: SummaryItem) {
    val palette = LocalKnowlyPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = KnowlyMinTarget)
            .semantics(mergeDescendants = true) {
                contentDescription = summarySpoken(item)
            },
    ) {
        if (item.icon != null) {
            KnowlyIcon(
                icon = item.icon,
                tint = item.accent ?: item.valueColor ?: palette.foreground,
            )
            Spacer(Modifier.width(KnowlySpacing.Sm))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.label,
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
            if (item.detail != null) {
                Text(
                    text = item.detail,
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )
            }
        }
        Spacer(Modifier.width(KnowlySpacing.Md))
        Text(
            text = item.value,
            style = KnowlyTextStyles.CardTitle,
            color = item.valueColor ?: palette.foreground,
        )
    }
}

private fun summarySpoken(item: SummaryItem): String =
    "${item.label}: ${item.value}" +
        (item.detail?.let { ". $it" } ?: "")

/**
 * Home dashboard, fed only by repository [LibraryState] (real data —
 * no invented stats), spacious redesign: one hero card whose only
 * loud element is Start Daily Review (due/new/total as a calm strip
 * inside it, explanation under the button), then a continue-studying
 * grid, ONE summary strip (streak/accuracy/level — no competing stat
 * tiles, no XP/streak chips duplicating it above the greeting), a
 * 7-day activity card, quick actions, and the profile strip, grouped
 * into web dashboard sections (Today / Progress / Tools; due featured
 * first in Today, see [todayTileOrder]). Tiles can be reordered or
 * hidden from Customize Home / More settings (see HomeLayout.kt);
 * section headers follow the tile order. Sections breathe at
 * [SectionGap]; Paper & Ink only, no copied inspo assets.
 */
@Composable
fun HomeScreen(
    state: LibraryState,
    onStartReview: () -> Unit,
    onOpenDeck: (String) -> Unit,
    onImportExport: () -> Unit,
    onExitDemo: () -> Unit,
    onReenterDemo: () -> Unit,
    onOpenFeature: (String) -> Unit = {},
    preferredMode: String = "",
) {
    val summary = remember(state) { reviewSummary(state) }
    // Sorted once per library state, not per recomposition: the sort
    // lowercases titles inside its comparator.
    val continueOrdered = remember(state.decks) { continueDecks(state.decks) }
    val palette = LocalKnowlyPalette.current
    val progress = state.progress
    // #109: a stored streak decays on display — today/yesterday or 0.
    val displayStreak = remember(progress) {
        val today = java.time.LocalDate.now()
        currentStreak(progress, today.toString(), today.minusDays(1).toString())
    }
    val level = remember(progress.xp) { levelFromXp(progress.xp) }
    val accuracyPct = if (progress.totalAnswered > 0) {
        (progress.totalCorrect * 100 / progress.totalAnswered)
    } else {
        null
    }
    val context = LocalContext.current
    HomeLayoutStore.ensureLoaded(context)
    // Decode (split + enum lookup per tile) once per stored value,
    // not on every recomposition of the dashboard root.
    val encodedLayout = HomeLayoutStore.encoded
    val layout = remember(encodedLayout, summary.due) {
        decodeHomeLayout(encodedLayout, summary.due)
    }
    val visibleTiles = remember(layout, state.isEmpty) {
        layout.visibleTiles().filter {
            !state.isEmpty ||
                (it != HomeTile.DUE && it != HomeTile.CONTINUE)
        }
    }
    val decksWithWork = remember(state.decks) {
        state.decks.count { it.dueCount + it.newCount > 0 }
    }
    var showLayoutEditor by rememberSaveable { mutableStateOf(false) }
    ScreenScaffold(
        title = stringResource(
            if (state.isDemo) {
                R.string.w3l_home_greeting_demo
            } else {
                R.string.w3l_home_greeting
            },
        ),
        eyebrow = stringResource(R.string.w5_home_eyebrow),
        compactTitle = true,
        dotGrid = true,
        headerActions = {
            KnowlyButton(
                text = stringResource(R.string.home_layout_customize_short),
                onClick = { showLayoutEditor = true },
                variant = KnowlyButtonVariant.Ghost,
                size = KnowlyControlSize.Small,
                leadingIcon = KnowlyIcons.Settings,
            )
        },
    ) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(SectionGap),
            // Last card always scrolls clear of the shell's floating
            // nav (and the demo strip above it) instead of resting
            // clipped against them.
            contentPadding = PaddingValues(bottom = KnowlySpacing.Xl),
        ) {
            if (state.isEmpty) {
                item(key = "empty", contentType = "empty") {
                    if (state.isDemo) {
                        EmptyStateCard(
                            title = stringResource(R.string.w4_home_empty_demo_title),
                            body = stringResource(R.string.w4_home_empty_demo_body),
                            icon = KnowlyIcons.FlaskConical,
                        )
                    } else {
                        EmptyStateCard(
                            title = stringResource(R.string.home_empty_title),
                            body = stringResource(R.string.home_empty_body),
                            actionText = stringResource(R.string.w3l_import_cta),
                            onAction = onImportExport,
                            icon = KnowlyIcons.Library,
                        )
                    }
                }
            }
            // Tiles in the user's saved order (shipped default:
            // due featured first when anything is due, otherwise
            // Continue leads). With no decks the Today tiles have
            // nothing to show and the empty card above stands in.
            // Also with an empty library: hiding every remaining
            // tile must still explain itself (the empty card above
            // only covers having no decks).
            if (visibleTiles.isEmpty()) {
                item(key = "all-hidden", contentType = "empty") {
                    EmptyStateCard(
                        title = stringResource(
                            R.string.home_layout_all_hidden_title,
                        ),
                        body = stringResource(
                            R.string.home_layout_all_hidden_body,
                        ),
                        actionText = stringResource(
                            R.string.home_layout_customize,
                        ),
                        onAction = { showLayoutEditor = true },
                        icon = KnowlyIcons.EyeOff,
                    )
                }
            }
            visibleTiles.forEachIndexed { index, tile ->
                // Section header whenever the section changes, so
                // a reordered layout stays labelled (default order
                // yields Today / Progress / Tools exactly as before).
                val section = tile.section
                if (section != null &&
                    (index == 0 || visibleTiles[index - 1].section != section)
                ) {
                    item(
                        key = "section-${section.name}-$index",
                        contentType = "section",
                    ) {
                        CalmSectionHeader(
                            stringResource(
                                when (section) {
                                    DashboardSection.TODAY ->
                                        R.string.dashboard_today
                                    DashboardSection.PROGRESS ->
                                        R.string.dashboard_progress
                                    DashboardSection.TOOLS ->
                                        R.string.dashboard_tools
                                },
                            ),
                        )
                    }
                }
                when (tile) {
                    HomeTile.DUE -> {
                // Progress today + Daily Review + today's plan.
                item(key = "today", contentType = "today") {
                    KnowlyCard(contentPadding = PaddingValues(CardPaddingRoomy)) {
                        CalmSectionHeader(
                            stringResource(R.string.w6_progress_today),
                            eyebrow = stringResource(R.string.w5_review_eyebrow),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ProgressRing(
                                fraction = (level.pct / 100.0).toFloat()
                                    .coerceIn(0f, 1f),
                                centreText = "${level.pct.toInt()}%",
                                contentDescription = stringResource(
                                    R.string.w3l_level_progress,
                                    level.intoLevel,
                                    level.needed,
                                ),
                            )
                            Spacer(Modifier.width(KnowlySpacing.Md))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(
                                        R.string.w3l_level_xp,
                                        level.level,
                                        progress.xp.toInt(),
                                    ),
                                    style = KnowlyTextStyles.CardTitle,
                                    color = palette.foreground,
                                )
                                BodyText(
                                    stringResource(
                                        R.string.w3l_level_progress,
                                        level.intoLevel,
                                        level.needed,
                                    ),
                                )
                            }
                        }
                        Spacer(Modifier.height(KnowlySpacing.Lg))
                        SummaryStrip(
                            bordered = false,
                            items = listOf(
                                SummaryItem(
                                    value = summary.due.toString(),
                                    label = stringResource(R.string.w5_due_label),
                                    icon = KnowlyIcons.RotateCcw,
                                    accent = palette.primary,
                                    valueColor = palette.primary,
                                ),
                                SummaryItem(
                                    value = summary.newIncluded.toString(),
                                    label = stringResource(R.string.w5_new_label),
                                    icon = KnowlyIcons.Sparkles,
                                    accent = palette.accent,
                                ),
                                SummaryItem(
                                    value = summary.total.toString(),
                                    label = stringResource(R.string.w5_total_label),
                                    icon = KnowlyIcons.ListChecks,
                                    accent = palette.accent,
                                ),
                            ),
                        )
                        if (summary.hasWork) {
                            Spacer(Modifier.height(KnowlySpacing.Lg))
                            KnowlyPrimaryButton(
                                text = stringResource(R.string.home_start_review),
                                onClick = onStartReview,
                                leadingIcon = KnowlyIcons.Play,
                            )
                        }
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        // Decks but nothing due/new: say caught up
                        // (Review's copy) instead of a bare zero
                        // plan line under a missing Start button.
                        val todayPlan = homeTodayPlan(
                            hasWork = summary.hasWork,
                            isDemo = state.isDemo,
                        )
                        if (todayPlan != HomeTodayPlan.WORK) {
                            Text(
                                text = stringResource(
                                    R.string.w3l_review_empty_title,
                                ),
                                style = KnowlyTextStyles.CardTitle,
                                color = palette.foreground,
                            )
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            BodyText(
                                stringResource(
                                    if (todayPlan ==
                                        HomeTodayPlan.CAUGHT_UP_DEMO
                                    ) {
                                        R.string.w4_review_empty_demo_body
                                    } else {
                                        R.string.w3l_review_caught_up_body
                                    },
                                ),
                            )
                        } else {
                            BodyText(
                                stringResource(
                                    R.string.w6_plan_body,
                                    summary.due,
                                    summary.newAvailable,
                                    pluralStringResource(
                                        R.plurals.home_count_decks_with_work,
                                        decksWithWork,
                                        decksWithWork,
                                    ),
                                ),
                            )
                            // Strip "New" is today's capped queue while
                            // the plan line counts every new card; say
                            // so (same copy as Review) instead of
                            // showing two different "new" numbers
                            // unexplained.
                            if (summary.newCapped) {
                                Spacer(Modifier.height(KnowlySpacing.Xs))
                                BodyText(
                                    stringResource(
                                        R.string.w3l_review_new_capped,
                                        summary.newIncluded,
                                        pluralStringResource(
                                            R.plurals.home_count_new_cards,
                                            summary.newAvailable,
                                            summary.newAvailable,
                                        ),
                                        summary.newCap,
                                    ),
                                )
                            }
                        }
                    }
                }
                        }
                    HomeTile.CONTINUE -> {
                // Continue studying: adaptive deck grid (2 across on
                // phone, 3 on wide, 1 at 200% text) — every deck
                // visible, nothing cut off at a rail edge.
                item(key = "continue", contentType = "continue") {
                    Column {
                        CalmSectionHeader(
                            stringResource(R.string.home_continue),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val columns = when {
                                LocalDensity.current.fontScale >= 1.6f -> 1
                                maxWidth >= 600.dp -> 3
                                else -> 2
                            }
                            Column(
                                verticalArrangement = Arrangement.spacedBy(
                                    KnowlySpacing.Md,
                                ),
                            ) {
                                val rows = remember(
                                    continueOrdered, columns,
                                ) { continueOrdered.chunked(columns) }
                                rows.forEach { row ->
                                    Row(
                                        horizontalArrangement =
                                            Arrangement.spacedBy(KnowlySpacing.Md),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(IntrinsicSize.Max),
                                    ) {
                                        row.forEach { deck ->
                                            DeckGridCard(
                                                deck = deck,
                                                onClick = {
                                                    onOpenDeck(deck.id.value)
                                                },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight(),
                                            )
                                        }
                                        repeat(columns - row.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                    }
                    // Progress tiles: one calm summary strip
                    // (streak/accuracy/level) instead of three
                    // competing stat tiles, then 7-day activity.
                    HomeTile.PROGRESS -> {
            item(key = "summary", contentType = "summary") {
                SummaryStrip(
                    items = listOf(
                        SummaryItem(
                            value = displayStreak.toString(),
                            label = stringResource(R.string.w5_streak_label),
                            icon = KnowlyIcons.Flame,
                            accent = palette.primary,
                        ),
                        SummaryItem(
                            value = accuracyPct?.let { "$it%" }
                                ?: stringResource(R.string.w6_no_answers_yet),
                            label = stringResource(R.string.w5_accuracy_label),
                            icon = KnowlyIcons.Target,
                            accent = palette.accent,
                            detail = if (accuracyPct != null) {
                                stringResource(
                                    R.string.w6_accuracy_of,
                                    progress.totalCorrect,
                                    progress.totalAnswered,
                                )
                            } else {
                                null
                            },
                        ),
                        SummaryItem(
                            value = level.level.toString(),
                            label = stringResource(R.string.w5_level_label),
                            icon = KnowlyIcons.Trophy,
                            accent = palette.primary,
                        ),
                    ),
                )
            }
                    }
                    HomeTile.ACTIVITY -> {
            // 7-day activity chart (real studyDays) + library counts.
            item(key = "activity", contentType = "activity") {
                KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
                    CalmSectionHeader(stringResource(R.string.w6_activity_title))
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    ActivityChart(studyDays = progress.studyDays)
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    BodyText(
                        stringResource(
                            R.string.w6_library_counts,
                            pluralStringResource(
                                R.plurals.home_count_decks,
                                state.decks.size, state.decks.size,
                            ),
                            pluralStringResource(
                                R.plurals.home_count_cards,
                                state.totalQuestions, state.totalQuestions,
                            ),
                            progress.totalAnswered,
                            pluralStringResource(
                                R.plurals.home_count_quizzes_done,
                                progress.quizzesCompleted,
                                progress.quizzesCompleted,
                            ),
                        ),
                    )
                }
            }
                    }
                    HomeTile.TOOLS -> {
            // Quick actions into the feature surfaces.
            item(key = "quick", contentType = "quick") {
                Column {
                    // Three airy tiles across; at large text they
                    // stack as full-width rows instead of squeezing.
                    // Onboarding preferred mode puts that action first.
                    val actions = listOf(
                        Triple("review", stringResource(R.string.w2_study), FeatureRoute.STUDY),
                        Triple("courses", stringResource(R.string.w2_reader), FeatureRoute.READER),
                        Triple("create", stringResource(R.string.w2_create), FeatureRoute.CREATE),
                    ).sortedByDescending { it.first == preferredMode }
                    if (LocalDensity.current.fontScale > 1.3f) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(
                                KnowlySpacing.Md,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            actions.forEach { (modeKey, label, route) ->
                                QuickAction(
                                    label = label,
                                    icon = quickActionIcon(modeKey),
                                    accent = quickActionAccent(modeKey, palette),
                                    onClick = { onOpenFeature(route) },
                                    wide = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(
                                KnowlySpacing.Md,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            actions.forEach { (modeKey, label, route) ->
                                QuickAction(
                                    label = label,
                                    icon = quickActionIcon(modeKey),
                                    accent = quickActionAccent(modeKey, palette),
                                    onClick = { onOpenFeature(route) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
                    }
                    HomeTile.PROFILE -> {
            // Profile strip (demo always labelled, exit/re-enter).
            item(key = "profile", contentType = "profile") {
                KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
                    CalmSectionHeader(
                        stringResource(
                            if (state.isDemo) {
                                R.string.demo_banner_title
                            } else {
                                R.string.w3l_profile_local_title
                            },
                        ),
                        eyebrow = stringResource(
                            if (state.isDemo) {
                                R.string.w4_profile_demo
                            } else {
                                R.string.w4_profile_local
                            },
                        ),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    BodyText(
                        stringResource(
                            if (state.isDemo) {
                                R.string.demo_banner_body
                            } else {
                                R.string.w3l_profile_local_body
                            },
                        ),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    if (state.isDemo) {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3l_profile_demo_exit),
                            onClick = onExitDemo,
                            fillWidth = false,
                        )
                    } else {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3l_profile_demo_reenter),
                            onClick = onReenterDemo,
                            fillWidth = false,
                        )
                    }
                }
            }
                    }
                }
            }
        }
    }
    if (showLayoutEditor) {
        HomeLayoutEditorSheet(
            layout = layout,
            isCustom = HomeLayoutStore.encoded != null,
            onLayoutChange = { HomeLayoutStore.update(context, it) },
            onReset = { HomeLayoutStore.reset(context) },
            onDismiss = { showLayoutEditor = false },
        )
    }
}

private fun quickActionIcon(modeKey: String): ImageVector = when (modeKey) {
    "courses" -> KnowlyIcons.BookOpen
    "create" -> KnowlyIcons.Sparkles
    else -> KnowlyIcons.Brain
}

private fun quickActionAccent(
    modeKey: String,
    palette: io.github.frxdwashere.knowly.core.designsystem.KnowlyPalette,
): Color = if (modeKey == "create") palette.primary else palette.accent

/** Level progress ring with a centred percentage. */
@Composable
private fun ProgressRing(
    fraction: Float,
    centreText: String,
    contentDescription: String,
) {
    val palette = LocalKnowlyPalette.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(64.dp)
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val inset = stroke / 2
            val arcSize = androidx.compose.ui.geometry.Size(
                size.width - stroke,
                size.height - stroke,
            )
            drawArc(
                // Dark surface2 ~= background: the track vanished
                // and 0% read as bare text. Border is the dark
                // track token (same choice as KnowlyProgressIndicator).
                color = if (palette.isDark) palette.border else palette.surface2,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = arcSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = stroke,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                ),
            )
            drawArc(
                color = palette.primary,
                startAngle = -90f,
                sweepAngle = 360f * fraction.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = arcSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = stroke,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                ),
            )
        }
        Text(
            text = centreText,
            style = KnowlyTextStyles.CardTitle,
            color = palette.foreground,
        )
    }
}

/** Light deck card for the continue grid: slim colour cover + real meta. */
@Composable
private fun DeckGridCard(
    deck: io.github.frxdwashere.knowly.data.library.DeckSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    val cover = palette.blockColors[
        Math.floorMod(deckColorIndexFor(deck.id.value), palette.blockColors.size)
    ]
    // At 200% text the grid is one column; a fixed 2-line cap would
    // clip long titles/meta instead of wrapping (same rule as
    // LightDeckRow's subtitleCap).
    val lineCap = homeCardLineCap(LocalDensity.current.fontScale)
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
                .height(40.dp)
                .background(
                    cover,
                    RoundedCornerShape(
                        topStart = KnowlyRadius.Card,
                        topEnd = KnowlyRadius.Card,
                    ),
                )
                .padding(KnowlySpacing.Sm),
            contentAlignment = Alignment.BottomStart,
        ) {
            KnowlyIcon(icon = KnowlyIcons.Layers, tint = palette.ink)
            if (deck.favorite) {
                KnowlyIcon(
                    icon = KnowlyIcons.Star,
                    tint = palette.ink,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }
        Column(modifier = Modifier.padding(KnowlySpacing.Md)) {
            Text(
                text = deck.title,
                style = MaterialTheme.typography.titleMedium,
                color = palette.foreground,
                maxLines = lineCap,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(KnowlySpacing.Xxs))
            Text(
                text = stringResource(
                    R.string.w3l_deck_meta,
                    deck.subject.ifBlank { "—" },
                    pluralStringResource(
                        R.plurals.home_count_cards,
                        deck.cardCount, deck.cardCount,
                    ),
                    deck.dueCount,
                    deck.newCount,
                ),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                maxLines = lineCap,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class ActivityStats(
    val total: Int,
    val activeDays: Int,
    val max: Int,
    val values: List<Float>,
)

/**
 * Last-7-days activity bars from `progress.studyDays` (answered per
 * local day). Honest empty state when the week has no answers.
 */
@Composable
private fun ActivityChart(studyDays: Map<String, Int>) {
    val palette = LocalKnowlyPalette.current
    val today = remember { java.time.LocalDate.now() }
    val days = remember(studyDays, today) {
        (6 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong())
            date to (studyDays[date.toString()] ?: 0)
        }
    }
    val (total, activeDays, max, values) = remember(days) {
        ActivityStats(
            total = days.sumOf { it.second },
            activeDays = days.count { it.second > 0 },
            max = days.maxOf { it.second }.coerceAtLeast(1),
            values = days.map { it.second.toFloat() },
        )
    }
    val locale = androidx.compose.ui.platform.LocalConfiguration
        .current.locales[0]
    if (total == 0) {
        BodyText(stringResource(R.string.w6_activity_empty))
        return
    }
    BodyText(pluralStringResource(R.plurals.w6_activity_body, total, total))
    // Index Edition sparkline (web #117/#120): the same real 7-day
    // series as the bars below, shown only with 2+ active days —
    // never an invented trend.
    if (activeDays >= 2) {
        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlySparkline(
            values = values,
            contentDescription = pluralStringResource(R.plurals.w6_activity_body, total, total),
        )
    }
    Spacer(Modifier.height(KnowlySpacing.Sm))
    Row(
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier
            .fillMaxWidth()
            // Min, not fixed: count + weekday labels at 200% text
            // plus a full-height bar exceed 88dp and clipped.
            .heightIn(min = 88.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        days.forEach { (date, count) ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = count.toString(),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                )
                Spacer(Modifier.height(KnowlySpacing.Xxs))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((8 + 44 * count / max).dp)
                        .background(
                            if (date == today) {
                                palette.primary
                            } else {
                                palette.accent
                            },
                            RoundedCornerShape(KnowlyRadius.Index),
                        ),
                )
                Spacer(Modifier.height(KnowlySpacing.Xxs))
                Text(
                    text = date.dayOfWeek.getDisplayName(
                        java.time.format.TextStyle.SHORT,
                        locale,
                    ),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                )
            }
        }
    }
}

/** Airy quick-action tile: paper surface, coral/grape icon only.
 * [wide] is the large-text full-width row form. */
@Composable
private fun QuickAction(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
) {
    val palette = LocalKnowlyPalette.current
    val tileModifier = modifier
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
        .padding(KnowlySpacing.Md)
        .semantics(mergeDescendants = true) {}
    if (wide) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = tileModifier,
        ) {
            KnowlyIcon(icon = icon, tint = accent)
            Spacer(Modifier.width(KnowlySpacing.Md))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = palette.foreground,
            )
        }
    } else {
        Column(modifier = tileModifier) {
            KnowlyIcon(icon = icon, tint = accent)
            Spacer(Modifier.height(KnowlySpacing.Sm))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = palette.foreground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
