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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyKpi
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlyProgressIndicator
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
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
 * Bound Edition page scaffold: paper background (dot-grid only on
 * threshold surfaces such as Home, off in Potato via the design
 * system), window-class gutter, a centred reading column on wide
 * windows, and the web PageHeader anatomy — coral rule, mono eyebrow,
 * display title, calm description.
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
        val gutter = KnowlySpacing.gutterForWidth(maxWidth)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .padding(horizontal = gutter, vertical = KnowlySpacing.Sm),
        ) {
            if (topContent != null) {
                topContent()
                Spacer(Modifier.height(KnowlySpacing.Sm))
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
            Spacer(Modifier.height(KnowlySpacing.Sm))
            // Bound the content height: a LazyColumn inside a
            // wrap-height Column never scrolls (found by the API 26
            // smoke: Start Daily Review below the fold, unreachable).
            Box(Modifier.weight(1f).fillMaxWidth()) {
                content()
            }
        }
    }
}

/**
 * Home dashboard, fed only by repository [LibraryState] (real data —
 * no invented stats): Daily Review with today's plan first (the
 * primary action is never below stats or chrome), then quiet paper
 * stat tiles (streak/accuracy/level), a continue-studying rail, a
 * 7-day activity chart from `progress.studyDays`, quick actions, and
 * library counts. Bound Edition Paper & Ink: paper surfaces, ink
 * text, coral/grape accents only, no copied inspo assets.
 */
@OptIn(ExperimentalLayoutApi::class)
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
        topContent = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                modifier = Modifier.fillMaxWidth(),
            ) {
                // No logo/wordmark here: the sidebar rail already
                // carries it a thumb-width away, and repeating it
                // pushed the greeting + primary action down-screen.
                if (displayStreak > 0) {
                    KnowlyChip(
                        text = stringResource(
                            R.string.w3l_streak_days,
                            displayStreak,
                        ),
                        icon = KnowlyIcons.Flame,
                    )
                }
                KnowlyChip(
                    text = stringResource(R.string.w3s_xp, progress.xp.toInt()),
                    icon = KnowlyIcons.Zap,
                )
            }
        },
    ) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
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
            } else {
                // Progress today + Daily Review + today's plan.
                item(key = "today", contentType = "today") {
                    KnowlyCard(contentPadding = PaddingValues(KnowlySpacing.Md)) {
                        KnowlySectionHeader(
                            stringResource(R.string.w6_progress_today),
                            eyebrow = stringResource(R.string.w5_review_eyebrow),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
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
                            Spacer(Modifier.width(KnowlySpacing.Sm))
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
                                if (accuracyPct != null) {
                                    BodyText(
                                        stringResource(
                                            R.string.w6_accuracy_of,
                                            progress.totalCorrect,
                                            progress.totalAnswered,
                                        ),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg),
                            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            KnowlyKpi(
                                value = summary.due.toString(),
                                label = stringResource(R.string.w5_due_label),
                                valueColor = palette.primary,
                                icon = KnowlyIcons.RotateCcw,
                            )
                            KnowlyKpi(
                                value = summary.newIncluded.toString(),
                                label = stringResource(R.string.w5_new_label),
                                icon = KnowlyIcons.Sparkles,
                            )
                            KnowlyKpi(
                                value = summary.total.toString(),
                                label = stringResource(R.string.w5_total_label),
                                icon = KnowlyIcons.ListChecks,
                            )
                        }
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        BodyText(
                            stringResource(
                                R.string.w6_plan_body,
                                summary.due,
                                summary.newAvailable,
                                state.decks.count { it.dueCount + it.newCount > 0 },
                            ),
                        )
                        // KPI "New" is today's capped queue while the
                        // plan line counts every new card; say so
                        // (same copy as Review) instead of showing
                        // two different "new" numbers unexplained.
                        if (summary.newCapped) {
                            Spacer(Modifier.height(KnowlySpacing.Xxs))
                            BodyText(
                                stringResource(
                                    R.string.w3l_review_new_capped,
                                    summary.newIncluded,
                                    summary.newAvailable,
                                    summary.newCap,
                                ),
                            )
                        }
                        if (summary.hasWork) {
                            Spacer(Modifier.height(KnowlySpacing.Sm))
                            KnowlyPrimaryButton(
                                text = stringResource(R.string.home_start_review),
                                onClick = onStartReview,
                                leadingIcon = KnowlyIcons.Play,
                            )
                        }
                    }
                }
                // Continue studying: horizontal rail of deck cards.
                item(key = "continue-header", contentType = "header") {
                    KnowlySectionHeader(
                        stringResource(R.string.home_continue),
                        modifier = Modifier.padding(top = KnowlySpacing.Xs),
                    )
                }
                item(key = "continue-rail", contentType = "rail") {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        items(
                            continueOrdered,
                            key = { it.id.value },
                            contentType = { "deck-card" },
                        ) { deck ->
                            DeckRailCard(
                                deck = deck,
                                onClick = { onOpenDeck(deck.id.value) },
                            )
                        }
                    }
                }
            }
            // Quiet paper stat tiles, below the primary review card.
            item(key = "tiles", contentType = "tiles") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    StatTile(
                        value = displayStreak.toString(),
                        label = stringResource(R.string.w5_streak_label),
                        icon = KnowlyIcons.Flame,
                        accent = palette.primary,
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        value = accuracyPct?.let { "$it%" }
                            ?: stringResource(R.string.w6_no_answers_yet),
                        label = stringResource(R.string.w5_accuracy_label),
                        icon = KnowlyIcons.Target,
                        accent = palette.accent,
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        value = level.level.toString(),
                        label = stringResource(R.string.w5_level_label),
                        icon = KnowlyIcons.Trophy,
                        accent = palette.primary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            // 7-day activity chart (real studyDays) + library counts.
            item(key = "activity", contentType = "activity") {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.w6_activity_title))
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    ActivityChart(studyDays = progress.studyDays)
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    BodyText(
                        stringResource(
                            R.string.w6_library_counts,
                            state.decks.size,
                            state.totalQuestions,
                            progress.totalAnswered,
                            progress.quizzesCompleted,
                        ),
                    )
                }
            }
            // Quick actions into the feature surfaces.
            item(key = "quick", contentType = "quick") {
                Column {
                    KnowlySectionHeader(stringResource(R.string.w6_quick_actions))
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        // Onboarding preferred mode puts that action first.
                        val actions = listOf(
                            Triple("review", stringResource(R.string.w2_study), FeatureRoute.STUDY),
                            Triple("courses", stringResource(R.string.w2_reader), FeatureRoute.READER),
                            Triple("create", stringResource(R.string.w2_create), FeatureRoute.CREATE),
                        ).sortedByDescending { it.first == preferredMode }
                        actions.forEach { (modeKey, label, route) ->
                            QuickAction(
                                label = label,
                                icon = when (modeKey) {
                                    "courses" -> KnowlyIcons.BookOpen
                                    "create" -> KnowlyIcons.Sparkles
                                    else -> KnowlyIcons.Brain
                                },
                                accent = when (modeKey) {
                                    "courses" -> palette.accent
                                    "create" -> palette.primary
                                    else -> palette.accent
                                },
                                onClick = { onOpenFeature(route) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            // Profile strip (demo always labelled, exit/re-enter).
            item(key = "profile", contentType = "profile") {
                KnowlyCard {
                    KnowlySectionHeader(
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
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    BodyText(
                        stringResource(
                            if (state.isDemo) {
                                R.string.demo_banner_body
                            } else {
                                R.string.w3l_profile_local_body
                            },
                        ),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Sm))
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

/** Quiet paper stat tile: surface + hairline, coral/grape icon only. */
@Composable
private fun StatTile(
    value: String,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(palette.surface, RoundedCornerShape(KnowlyRadius.Card))
            .border(
                KnowlyBorder.Hairline,
                palette.border,
                RoundedCornerShape(KnowlyRadius.Card),
            )
            .padding(horizontal = KnowlySpacing.Sm, vertical = KnowlySpacing.Sm)
            .semantics(mergeDescendants = true) {},
    ) {
        KnowlyIcon(icon = icon, tint = accent)
        Spacer(Modifier.width(KnowlySpacing.Xs))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = value,
                style = KnowlyTextStyles.CardTitle,
                color = palette.foreground,
                maxLines = 1,
            )
            Text(
                text = label,
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                maxLines = 2,
            )
        }
    }
}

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
            .size(72.dp)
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

/** Strong deck card for the continue rail: colour cover + real meta. */
@Composable
private fun DeckRailCard(
    deck: io.github.frxdwashere.knowly.data.library.DeckSummary,
    onClick: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val cover = palette.blockColors[
        Math.floorMod(deckColorIndexFor(deck.id.value), palette.blockColors.size)
    ]
    Column(
        modifier = Modifier
            .width(220.dp)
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
                .height(48.dp)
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
        Column(modifier = Modifier.padding(KnowlySpacing.Sm)) {
            Text(
                text = deck.title,
                style = KnowlyTextStyles.CardTitle,
                color = palette.foreground,
                maxLines = 2,
            )
            Spacer(Modifier.height(KnowlySpacing.Xxs))
            Text(
                text = stringResource(
                    R.string.w3l_deck_meta,
                    deck.subject.ifBlank { "—" },
                    deck.cardCount,
                    deck.dueCount,
                    deck.newCount,
                ),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                maxLines = 2,
            )
        }
    }
}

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
    val total = days.sumOf { it.second }
    if (total == 0) {
        BodyText(stringResource(R.string.w6_activity_empty))
        return
    }
    BodyText(stringResource(R.string.w6_activity_body, total))
    Spacer(Modifier.height(KnowlySpacing.Sm))
    val max = days.maxOf { it.second }.coerceAtLeast(1)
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
                            RoundedCornerShape(KnowlyRadius.Sm),
                        ),
                )
                Spacer(Modifier.height(KnowlySpacing.Xxs))
                Text(
                    text = date.dayOfWeek.getDisplayName(
                        java.time.format.TextStyle.SHORT,
                        androidx.compose.ui.platform.LocalConfiguration.current.locales[0],
                    ),
                    style = KnowlyTextStyles.Description,
                    color = palette.mutedForeground,
                )
            }
        }
    }
}

/** Compact quick-action tile: paper surface, coral/grape icon only. */
@Composable
private fun QuickAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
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
            .padding(KnowlySpacing.Sm)
            .semantics(mergeDescendants = true) {},
    ) {
        KnowlyIcon(icon = icon, tint = accent)
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Text(
            text = label,
            style = KnowlyTextStyles.Description,
            color = palette.foreground,
            maxLines = 2,
        )
    }
}
