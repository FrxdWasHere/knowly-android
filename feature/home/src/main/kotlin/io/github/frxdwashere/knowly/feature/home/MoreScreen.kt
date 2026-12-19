package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyInfoRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader

/** In-memory appearance choice for the demo shell. Not persisted yet. */
enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/**
 * More: only controls that actually do something locally. Language and
 * theme apply immediately (in memory, honestly labelled as unsaved);
 * about/demo facts are plain info rows, never fake buttons.
 */
@Composable
fun MoreScreen(
    languageTag: String,
    onLanguageChange: (String) -> Unit,
    themeChoice: ThemeChoice,
    onThemeChange: (ThemeChoice) -> Unit,
    demoExited: Boolean,
    onExitDemo: () -> Unit,
    onReenterDemo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScreenScaffold(title = stringResource(R.string.more_title), modifier = modifier) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.more_language))
                    Spacer(Modifier.height(12.dp))
                    KnowlyOptionRow(
                        text = stringResource(R.string.more_language_en),
                        selected = languageTag == "en",
                        onClick = { onLanguageChange("en") },
                    )
                    Spacer(Modifier.height(12.dp))
                    KnowlyOptionRow(
                        text = stringResource(R.string.more_language_fil),
                        selected = languageTag == "fil",
                        onClick = { onLanguageChange("fil") },
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.more_language_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.more_theme))
                    Spacer(Modifier.height(12.dp))
                    KnowlyOptionRow(
                        text = stringResource(R.string.theme_system),
                        selected = themeChoice == ThemeChoice.SYSTEM,
                        onClick = { onThemeChange(ThemeChoice.SYSTEM) },
                    )
                    Spacer(Modifier.height(12.dp))
                    KnowlyOptionRow(
                        text = stringResource(R.string.theme_light),
                        selected = themeChoice == ThemeChoice.LIGHT,
                        onClick = { onThemeChange(ThemeChoice.LIGHT) },
                    )
                    Spacer(Modifier.height(12.dp))
                    KnowlyOptionRow(
                        text = stringResource(R.string.theme_dark),
                        selected = themeChoice == ThemeChoice.DARK,
                        onClick = { onThemeChange(ThemeChoice.DARK) },
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.more_theme_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.more_demo_title))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            if (demoExited) {
                                R.string.demo_exited_body
                            } else {
                                R.string.more_demo_body
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    if (demoExited) {
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.more_reenter_demo),
                            onClick = onReenterDemo,
                        )
                    } else {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.more_exit_demo),
                            onClick = onExitDemo,
                        )
                    }
                }
            }
            item {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.more_about_title))
                    KnowlyInfoRow(
                        title = stringResource(R.string.about_version_title),
                        body = stringResource(R.string.about_version_body),
                    )
                    KnowlyInfoRow(
                        title = stringResource(R.string.about_offline_title),
                        body = stringResource(R.string.about_offline_body),
                    )
                }
            }
        }
    }
}
