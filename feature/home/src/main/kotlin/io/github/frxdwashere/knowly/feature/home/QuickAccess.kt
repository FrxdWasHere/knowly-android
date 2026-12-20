package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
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

@Composable
fun quickAccessGroups(dueCount: Int, isDemo: Boolean): List<QuickGroup> {
    val dueBadge = if (dueCount > 0) {
        stringResource(R.string.qa_due_badge, dueCount)
    } else {
        null
    }
    val demoBadge = if (isDemo) stringResource(R.string.qa_demo_badge) else null
    return listOf(
        QuickGroup(
            R.string.qa_group_create_read,
            listOf(
                QuickTile(R.string.qa_create, R.string.qa_create_sub, KnowlyIcons.Plus, FeatureRoute.CREATE),
                QuickTile(R.string.qa_forge, R.string.qa_forge_sub, KnowlyIcons.Sparkles, FeatureRoute.CREATE),
                QuickTile(R.string.qa_courses, R.string.qa_courses_sub, KnowlyIcons.GraduationCap, FeatureRoute.READER),
                QuickTile(R.string.qa_modules, R.string.qa_modules_sub, KnowlyIcons.BookOpen, FeatureRoute.READER),
                QuickTile(R.string.qa_cheat_sheets, R.string.qa_cheat_sheets_sub, KnowlyIcons.ListChecks, FeatureRoute.READER),
                QuickTile(R.string.w2_notebooks, R.string.w2_notebooks_body, KnowlyIcons.Pencil, FeatureRoute.NOTEBOOKS),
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
                QuickTile(R.string.w2_print, R.string.w2_print_body, KnowlyIcons.FileUp, FeatureRoute.PRINT),
            ),
        ),
        QuickGroup(
            R.string.qa_group_account,
            listOf(
                QuickTile(R.string.w3l_import_export, R.string.w3l_more_import_export_body, KnowlyIcons.Upload, "import-export", demoBadge),
                QuickTile(R.string.w2_account, R.string.w2_account_body, KnowlyIcons.User, FeatureRoute.ACCOUNT),
                QuickTile(R.string.w2_social, R.string.w2_social_body, KnowlyIcons.Heart, FeatureRoute.SOCIAL),
                QuickTile(R.string.qa_settings, R.string.qa_settings_sub, KnowlyIcons.Settings, "settings"),
            ),
        ),
    )
}

/** One pastel tile; whole tile is the 48dp+ target. */
@Composable
fun QuickAccessTile(
    tile: QuickTile,
    tintIndex: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    val title = stringResource(tile.titleRes)
    val subtitle = stringResource(tile.subtitleRes)
    // Pastel Knowly tints: container washes cycle, icon disc is the
    // matching block colour with ink glyph (readable both modes).
    val containers = listOf(
        palette.accentContainer,
        palette.warningContainer,
        palette.successContainer,
        palette.primaryContainer,
        palette.destructiveContainer,
    )
    val disc: Color = palette.blockColors[
        Math.floorMod(tintIndex, palette.blockColors.size)
    ]
    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .background(
                containers[Math.floorMod(tintIndex, containers.size)],
                RoundedCornerShape(KnowlyRadius.Card),
            )
            .border(
                KnowlyBorder.Hairline,
                palette.border,
                RoundedCornerShape(KnowlyRadius.Card),
            )
            .clickable(onClick = onClick)
            .padding(KnowlySpacing.Sm)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "$title. $subtitle" +
                    (tile.badge?.let { ". $it" } ?: "")
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(disc, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                KnowlyIcon(icon = tile.icon, tint = palette.ink)
            }
            Spacer(Modifier.weight(1f))
            if (tile.badge != null) {
                Text(
                    text = tile.badge,
                    style = KnowlyTextStyles.Meta,
                    color = palette.onPrimary,
                    modifier = Modifier
                        .background(palette.primary, RoundedCornerShape(50))
                        .padding(horizontal = KnowlySpacing.Xs, vertical = 2.dp),
                )
                Spacer(Modifier.width(KnowlySpacing.Xxs))
            }
            KnowlyIcon(
                icon = KnowlyIcons.ChevronRight,
                tint = palette.mutedForeground,
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Text(
            text = title,
            style = KnowlyTextStyles.CardTitle,
            color = palette.foreground,
            maxLines = 2,
        )
        Text(
            text = subtitle,
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
            maxLines = 2,
        )
    }
}
