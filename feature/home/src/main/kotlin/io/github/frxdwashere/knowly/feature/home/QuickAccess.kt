package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette

/**
 * More Quick Access grid (Fred's inspo): pastel Knowly-tint tiles,
 * circular icon, title/subtitle, chevron, real badges only. Every
 * tile routes somewhere real — study tiles deep-link to their
 * surface (`study:<SURFACE>`), Forge/Goals/Journal open Create where
 * they live, Courses/Modules/Cheat sheets open the reader library.
 */
data class QuickTile(
    val titleRes: Int,
    val subtitleRes: Int,
    val icon: ImageVector,
    val route: String,
    val badge: String? = null,
)

data class QuickGroup(val titleRes: Int, val tiles: List<QuickTile>)

/**
 * Stable per-tile tint seed. Never seed from a resource id:
 * aapt renumbers `R.string.*` whenever strings are added or
 * removed, so `titleRes`-seeded tints rotated across builds
 * (356ff65 pixel review: More tile washes swapped with no
 * copy or layout change). Route + icon name are source-level
 * constants, unique across the catalogue, and `String.hashCode`
 * is specified, so a tile keeps its tint across builds and
 * search filtering.
 */
internal fun QuickTile.stableTintIndex(): Int =
    (route + "|" + icon.name).hashCode()

/**
 * Pure tile catalogue: badges arrive pre-resolved so the caller can
 * remember the whole list instead of rebuilding 29 tiles (and
 * re-resolving their search text) on every search keystroke.
 */
fun quickAccessGroups(
    dueBadge: String?,
    demoBadge: String?,
    /** Pre-resolved social notification badge; null when zero. */
    socialBadge: String? = null,
): List<QuickGroup> = listOf(
        QuickGroup(
            R.string.qa_group_create_read,
            listOf(
                QuickTile(R.string.qa_create, R.string.qa_create_sub, KnowlyIcons.Plus, FeatureRoute.CREATE),
                QuickTile(R.string.qa_forge, R.string.qa_forge_sub, KnowlyIcons.Sparkles, FeatureRoute.CREATE),
                QuickTile(R.string.qa_courses, R.string.qa_courses_sub, KnowlyIcons.GraduationCap, FeatureRoute.READER),
                QuickTile(R.string.qa_modules, R.string.qa_modules_sub, KnowlyIcons.BookOpen, FeatureRoute.READER),
                QuickTile(R.string.qa_cheat_sheets, R.string.qa_cheat_sheets_sub, KnowlyIcons.ListChecks, FeatureRoute.READER),
                QuickTile(R.string.w2_notebooks, R.string.qa_notebooks_sub, KnowlyIcons.Pencil, FeatureRoute.NOTEBOOKS),
            ),
        ),
        QuickGroup(
            R.string.qa_group_study,
            listOf(
                QuickTile(R.string.qa_exam, R.string.qa_exam_sub, KnowlyIcons.Timer, "study:EXAM", dueBadge),
                QuickTile(R.string.qa_cram, R.string.qa_cram_sub, KnowlyIcons.Zap, "study:CRAM"),
                QuickTile(R.string.qa_arena, R.string.qa_arena_sub, KnowlyIcons.Trophy, "study:ARENA"),
                QuickTile(R.string.qa_focus, R.string.qa_focus_sub, KnowlyIcons.Target, "study:FOCUS"),
                QuickTile(R.string.qa_stats, R.string.qa_stats_sub, KnowlyIcons.TrendingUp, "study:STATS"),
                QuickTile(R.string.qa_achievements, R.string.qa_achievements_sub, KnowlyIcons.Award, "study:ACHIEVEMENTS"),
                QuickTile(R.string.qa_goals, R.string.qa_goals_sub, KnowlyIcons.Flag, FeatureRoute.CREATE),
                QuickTile(R.string.qa_journal, R.string.qa_journal_sub, KnowlyIcons.BookOpen, FeatureRoute.CREATE),
                QuickTile(R.string.qa_gradebook, R.string.qa_gradebook_sub, KnowlyIcons.ListChecks, FeatureRoute.CREATE),
                QuickTile(R.string.qa_report, R.string.qa_report_sub, KnowlyIcons.TrendingUp, FeatureRoute.CREATE),
            ),
        ),
        QuickGroup(
            R.string.qa_group_tools,
            listOf(
                QuickTile(R.string.qa_tags, R.string.qa_tags_sub, KnowlyIcons.Bookmark, "study:TAGS"),
                QuickTile(R.string.qa_question_bank, R.string.qa_question_bank_sub, KnowlyIcons.Library, "study:QUESTION_BANK"),
                QuickTile(R.string.qa_card_browser, R.string.qa_card_browser_sub, KnowlyIcons.Layers, "study:CARD_BROWSER"),
                QuickTile(R.string.qa_weak_spots, R.string.qa_weak_spots_sub, KnowlyIcons.Brain, "study:WEAK_SPOTS"),
                QuickTile(R.string.qa_leeches, R.string.qa_leeches_sub, KnowlyIcons.RotateCcw, "study:LEECHES"),
                QuickTile(R.string.hub_bookmarks_title, R.string.hub_bookmarks_sub, KnowlyIcons.Star, FeatureRoute.BOOKMARKS),
                QuickTile(R.string.hub_timetable_title, R.string.hub_timetable_sub, KnowlyIcons.Calendar, FeatureRoute.TIMETABLE),
                QuickTile(R.string.labels_title, R.string.labels_sub, KnowlyIcons.Tag, FeatureRoute.LABELS),
                QuickTile(R.string.papers_title, R.string.papers_sub, KnowlyIcons.Layers, FeatureRoute.PAPERS),
                QuickTile(R.string.w2_print, R.string.qa_print_sub, KnowlyIcons.FileUp, FeatureRoute.PRINT),
            ),
        ),
        QuickGroup(
            R.string.qa_group_account,
            listOf(
                QuickTile(R.string.w3l_import_export, R.string.qa_import_export_sub, KnowlyIcons.Upload, "import-export", demoBadge),
                QuickTile(R.string.w2_account, R.string.qa_account_sub, KnowlyIcons.User, FeatureRoute.ACCOUNT),
                QuickTile(R.string.w2_social, R.string.qa_social_sub, KnowlyIcons.Heart, FeatureRoute.SOCIAL, socialBadge),
                QuickTile(R.string.qa_settings, R.string.qa_settings_sub, KnowlyIcons.Settings, "settings"),
            ),
        ),
    )

/**
 * Column count for the tile grid, spacious redesign: TWO airy
 * columns on phone (three across at full bottom-bar width was the
 * cramped grid Fred flagged), three only on genuinely wide windows
 * (content itself caps at 720dp, so a fourth column would only
 * narrow tiles again). Large text (the 200% gate) drops to one
 * wide tile per row instead of squeezing until text truncates.
 */
internal fun quickAccessColumns(widthDp: Int, fontScale: Float): Int = when {
    fontScale >= 1.6f -> 1
    widthDp >= 600 -> 3
    else -> 2
}

/**
 * One pastel tile; whole tile is the 48dp+ target. Title and
 * subtitle are never line-capped: the tile grows (rows equalise
 * height in MoreScreen) so no description is truncated in English,
 * Filipino, or at 200% text. [wide] is the single-column large-text
 * layout: icon disc left, text column, chevron right. The badge
 * sits under the subtitle, never squeezed beside the icon disc
 * where it used to overlap the chevron in a narrow tile.
 */
@Composable
fun QuickAccessTile(
    tile: QuickTile,
    tintIndex: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
) {
    val palette = LocalKnowlyPalette.current
    val title = stringResource(tile.titleRes)
    val subtitle = stringResource(tile.subtitleRes)
    // Pastel Knowly tints: container washes cycle, icon disc is the
    // matching block colour with ink glyph (readable both modes).
    // containerFill, not the raw *Container fields: in dark those
    // are all the surface-hover grey, so every tile was the same
    // static grey box; the accent wash keeps each tile's tint.
    val containers = listOf(
        palette.containerFill(palette.accent, palette.accentContainer),
        palette.containerFill(palette.warning, palette.warningContainer),
        palette.containerFill(palette.success, palette.successContainer),
        palette.containerFill(palette.primary, palette.primaryContainer),
        palette.containerFill(palette.destructive, palette.destructiveContainer),
    )
    val disc: Color = palette.blockColors[
        Math.floorMod(tintIndex, palette.blockColors.size)
    ]
    val shape = RoundedCornerShape(KnowlyRadius.Card)
    val tileModifier = modifier
        .heightIn(min = 48.dp)
        .clip(shape)
        .background(
            containers[Math.floorMod(tintIndex, containers.size)],
            shape,
        )
        .border(KnowlyBorder.Hairline, palette.border, shape)
        .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = ripple(color = palette.primary),
            onClick = onClick,
        )
        .padding(KnowlySpacing.Lg)
        .semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = "$title. $subtitle" +
                (tile.badge?.let { ". $it" } ?: "")
        }
    val iconDisc: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(disc, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            KnowlyIcon(icon = tile.icon, tint = palette.ink)
        }
    }
    val texts: @Composable () -> Unit = {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = palette.foreground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = palette.mutedForeground,
        )
        if (tile.badge != null) {
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                text = tile.badge,
                style = MaterialTheme.typography.labelMedium,
                color = palette.onPrimary,
                modifier = Modifier
                    .background(palette.primary, RoundedCornerShape(50))
                    .padding(
                        horizontal = KnowlySpacing.Xs,
                        vertical = 2.dp,
                    ),
            )
        }
    }
    if (wide) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = tileModifier,
        ) {
            iconDisc()
            Spacer(Modifier.width(KnowlySpacing.Md))
            Column(modifier = Modifier.weight(1f)) { texts() }
            Spacer(Modifier.width(KnowlySpacing.Xs))
            KnowlyIcon(
                icon = KnowlyIcons.ChevronRight,
                tint = palette.mutedForeground,
            )
        }
    } else {
        Column(modifier = tileModifier) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                iconDisc()
                Spacer(Modifier.weight(1f))
                KnowlyIcon(
                    icon = KnowlyIcons.ChevronRight,
                    tint = palette.mutedForeground,
                )
            }
            Spacer(Modifier.height(KnowlySpacing.Md))
            texts()
        }
    }
}
