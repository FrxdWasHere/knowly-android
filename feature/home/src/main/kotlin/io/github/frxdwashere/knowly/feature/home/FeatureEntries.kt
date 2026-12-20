package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing

/** Wave 2 feature route ids the shell maps to destinations. */
object FeatureRoute {
    const val READER = "reader"
    const val CREATE = "create"
    const val STUDY = "study"
    const val NOTEBOOKS = "notebooks"
    const val PRINT = "print"
    const val ACCOUNT = "account"
    const val SOCIAL = "social"
    val ALL = listOf(READER, CREATE, STUDY, NOTEBOOKS, PRINT, ACCOUNT, SOCIAL)
}

@Composable
fun FeatureEntriesCard(
    routes: List<String>,
    onOpenFeature: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    KnowlyCard(modifier = modifier) {
        KnowlySectionHeader(stringResource(R.string.w2_explore_title))
        Spacer(Modifier.height(KnowlySpacing.Xs))
        BodyText(stringResource(R.string.w2_explore_body))
        Spacer(Modifier.height(KnowlySpacing.Md))
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
            routes.forEach { route ->
                val (titleRes, bodyRes) = when (route) {
                    FeatureRoute.CREATE -> R.string.w2_create to R.string.w2_create_body
                    FeatureRoute.STUDY -> R.string.w2_study to R.string.w2_study_body
                    FeatureRoute.NOTEBOOKS -> R.string.w2_notebooks to R.string.w2_notebooks_body
                    FeatureRoute.PRINT -> R.string.w2_print to R.string.w2_print_body
                    FeatureRoute.ACCOUNT -> R.string.w2_account to R.string.w2_account_body
                    FeatureRoute.SOCIAL -> R.string.w2_social to R.string.w2_social_body
                    else -> R.string.w2_reader to R.string.w2_reader_body
                }
                val title = stringResource(titleRes)
                KnowlyCard(
                    onClick = { onOpenFeature(route) },
                    contentDescription = title,
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(KnowlySpacing.Xxs))
                    BodyText(stringResource(bodyRes))
                }
            }
        }
    }
}
