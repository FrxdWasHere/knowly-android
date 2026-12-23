package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing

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
    val ALL = listOf(READER, CREATE, STUDY, NOTEBOOKS, PRINT, EXAMS, ACCOUNT, SOCIAL)

    // Stable instances for FeatureEntriesCard: a fresh listOf at the
    // call site is an unstable parameter, so the card (and its rows)
    // recomposed on every parent recomposition.
    val LIBRARY_ENTRIES = listOf(READER, CREATE, NOTEBOOKS, PRINT, EXAMS)
    val REVIEW_ENTRIES = listOf(STUDY, READER)
}

@Composable
fun FeatureEntriesCard(
    routes: List<String>,
    onOpenFeature: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Secondary navigation, kept deliberately slim (one quiet row
    // per route, explanation in the spoken description): Explore
    // must never bury Review/Library's primary action again. The
    // one-line cap lifts at large text (>1.3x, the MoreScreen
    // gate): at 200% the ellipsis hid most of every Filipino
    // body line instead of letting the row grow.
    val lineCap = if (LocalDensity.current.fontScale > 1.3f) {
        Int.MAX_VALUE
    } else {
        1
    }
    KnowlyCard(
        modifier = modifier,
        contentPadding = PaddingValues(KnowlySpacing.Md),
    ) {
        KnowlySectionHeader(stringResource(R.string.w2_explore_title))
        Spacer(Modifier.height(KnowlySpacing.Sm))
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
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
                KnowlyCard(
                    onClick = { onOpenFeature(route) },
                    contentDescription = "$title. $body",
                    variant = KnowlyCardVariant.Quiet,
                    contentPadding = PaddingValues(
                        horizontal = KnowlySpacing.Md,
                        vertical = KnowlySpacing.Sm,
                    ),
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = lineCap,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        body,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = lineCap,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
