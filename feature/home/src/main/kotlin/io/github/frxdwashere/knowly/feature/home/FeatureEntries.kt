package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette

/** Wave 2 feature route ids the shell maps to destinations. */
object FeatureRoute {
    const val READER = "reader"
    const val CREATE = "create"
    const val STUDY = "study"
    const val NOTEBOOKS = "notebooks"
    const val PRINT = "print"
    const val EXAMS = "exams"
    const val ACCOUNT = "account"
    const val SOCIAL = "social"
    const val BOOKMARKS = "bookmarks"
    const val TIMETABLE = "timetable"
    const val LABELS = "labels"
    const val PAPERS = "papers"
    val ALL = listOf(
        READER, CREATE, STUDY, NOTEBOOKS, PRINT, EXAMS, ACCOUNT, SOCIAL,
        BOOKMARKS, TIMETABLE, LABELS, PAPERS,
    )

    // Stable instances for FeatureEntriesCard: a fresh listOf at the
    // call site is an unstable parameter, so the card (and its rows)
    // recomposed on every parent recomposition.
    val LIBRARY_ENTRIES = listOf(READER, CREATE, NOTEBOOKS, PRINT, EXAMS)
    val REVIEW_ENTRIES = listOf(STUDY, READER)
}

/**
 * Explore entries, light form (spacious redesign): a calm section
 * header and divider rows — no outer card wrapping inner cards.
 * Secondary navigation stays quiet so it never buries the screen's
 * primary action. Body caps at two lines at normal text; the cap
 * lifts at large text (>1.3x) and the full body always rides in
 * the spoken description.
 */
@Composable
fun FeatureEntriesCard(
    routes: List<String>,
    onOpenFeature: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    val lineCap = if (LocalDensity.current.fontScale > 1.3f) {
        Int.MAX_VALUE
    } else {
        2
    }
    Column(modifier = modifier.fillMaxWidth()) {
        CalmSectionHeader(stringResource(R.string.w2_explore_title))
        Spacer(Modifier.height(KnowlySpacing.Xs))
        routes.forEach { route ->
            val (titleRes, bodyRes) = when (route) {
                FeatureRoute.CREATE -> R.string.w2_create to R.string.w2_create_body
                FeatureRoute.STUDY -> R.string.w2_study to R.string.w2_study_body
                FeatureRoute.NOTEBOOKS -> R.string.w2_notebooks to R.string.w2_notebooks_body
                FeatureRoute.PRINT -> R.string.w2_print to R.string.w2_print_body
                FeatureRoute.EXAMS -> R.string.w2_exams to R.string.w2_exams_body
                FeatureRoute.ACCOUNT -> R.string.w2_account to R.string.w2_account_body
                FeatureRoute.SOCIAL -> R.string.w2_social to R.string.w2_social_body
                else -> R.string.w2_reader to R.string.w2_reader_body
            }
            val title = stringResource(titleRes)
            val body = stringResource(bodyRes)
            var focused by remember(route) { mutableStateOf(false) }
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = KnowlyMinTarget)
                        .clip(RoundedCornerShape(KnowlyRadius.Md))
                        .border(
                            width = if (focused) {
                                KnowlyBorder.Focus
                            } else {
                                KnowlyBorder.Hairline
                            },
                            color = if (focused) {
                                palette.primary
                            } else {
                                Color.Transparent
                            },
                            shape = RoundedCornerShape(KnowlyRadius.Md),
                        )
                        .onFocusChanged { focused = it.isFocused }
                        .clickable(
                            interactionSource = remember {
                                MutableInteractionSource()
                            },
                            indication = ripple(color = palette.primary),
                            role = Role.Button,
                            onClick = { onOpenFeature(route) },
                        )
                        .padding(vertical = KnowlySpacing.Md)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "$title. $body"
                        },
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.foreground,
                            maxLines = lineCap,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xxs))
                        Text(
                            body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.mutedForeground,
                            maxLines = lineCap,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(KnowlySpacing.Sm))
                    KnowlyIcon(
                        icon = KnowlyIcons.ChevronRight,
                        tint = palette.mutedForeground,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(KnowlyBorder.Hairline)
                        .background(palette.border),
                )
            }
        }
    }
}
