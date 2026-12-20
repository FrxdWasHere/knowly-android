package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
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
import io.github.frxdwashere.knowly.data.library.DeviceSettings

/** Appearance choice; persisted by the caller via DeviceSettingsStore. */
enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/** Wire value stored in [DeviceSettings.theme]. */
internal fun ThemeChoice.wireValue(): String = when (this) {
    ThemeChoice.SYSTEM -> "system"
    ThemeChoice.LIGHT -> "light"
    ThemeChoice.DARK -> "dark"
}

internal fun themeChoiceForWire(value: String): ThemeChoice = when (value) {
    "light" -> ThemeChoice.LIGHT
    "dark" -> ThemeChoice.DARK
    else -> ThemeChoice.SYSTEM
}

/**
 * More: theme / language / Potato settings (saved on this device through
 * the callbacks — Potato is device-local and never exported), profile
 * demo exit/re-enter, the import/export entry, and about/version.
 * Every control here does something real; facts are info rows.
 */
@Composable
fun MoreScreen(
    settings: DeviceSettings,
    isDemo: Boolean,
    onThemeChange: (ThemeChoice) -> Unit,
    onLanguageChange: (String) -> Unit,
    onPotatoChange: (Boolean) -> Unit,
    onExitDemo: () -> Unit,
    onReenterDemo: () -> Unit,
    onImportExport: () -> Unit,
) {
    val themeChoice = themeChoiceForWire(settings.theme)
    ScreenScaffold(title = stringResource(R.string.more_title)) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (isDemo) {
                item { DemoBanner() }
            }
            item {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.more_language))
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier.selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KnowlyOptionRow(
                            text = stringResource(R.string.w4_more_language_system),
                            selected = settings.languageTag == LANGUAGE_SYSTEM,
                            onClick = { onLanguageChange(LANGUAGE_SYSTEM) },
                        )
                        KnowlyOptionRow(
                            text = stringResource(R.string.more_language_en),
                            selected = settings.languageTag == LANGUAGE_ENGLISH,
                            onClick = { onLanguageChange(LANGUAGE_ENGLISH) },
                        )
                        KnowlyOptionRow(
                            text = stringResource(R.string.more_language_fil),
                            selected = settings.languageTag == LANGUAGE_FILIPINO,
                            onClick = { onLanguageChange(LANGUAGE_FILIPINO) },
                        )
                    }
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
                    Column(
                        modifier = Modifier.selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KnowlyOptionRow(
                            text = stringResource(R.string.theme_system),
                            selected = themeChoice == ThemeChoice.SYSTEM,
                            onClick = { onThemeChange(ThemeChoice.SYSTEM) },
                        )
                        KnowlyOptionRow(
                            text = stringResource(R.string.theme_light),
                            selected = themeChoice == ThemeChoice.LIGHT,
                            onClick = { onThemeChange(ThemeChoice.LIGHT) },
                        )
                        KnowlyOptionRow(
                            text = stringResource(R.string.theme_dark),
                            selected = themeChoice == ThemeChoice.DARK,
                            onClick = { onThemeChange(ThemeChoice.DARK) },
                        )
                    }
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
                    KnowlySectionHeader(stringResource(R.string.w3l_potato_title))
                    Spacer(Modifier.height(8.dp))
                    BodyText(stringResource(R.string.w3l_potato_body))
                    Spacer(Modifier.height(12.dp))
                    KnowlyOptionRow(
                        text = stringResource(
                            if (settings.potatoMode) {
                                R.string.w3l_potato_on
                            } else {
                                R.string.w3l_potato_off
                            },
                        ),
                        selected = settings.potatoMode,
                        checkbox = true,
                        onClick = { onPotatoChange(!settings.potatoMode) },
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.w3l_settings_saved_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.w3l_more_profile_title))
                    Spacer(Modifier.height(8.dp))
                    BodyText(
                        stringResource(
                            if (isDemo) {
                                R.string.more_demo_body
                            } else {
                                R.string.w3l_more_profile_local_body
                            },
                        ),
                    )
                    Spacer(Modifier.height(16.dp))
                    if (isDemo) {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.more_exit_demo),
                            onClick = onExitDemo,
                        )
                    } else {
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.more_reenter_demo),
                            onClick = onReenterDemo,
                        )
                    }
                }
            }
            item {
                KnowlyCard {
                    KnowlySectionHeader(
                        stringResource(R.string.w3l_more_import_export_title),
                    )
                    Spacer(Modifier.height(8.dp))
                    BodyText(
                        stringResource(
                            if (isDemo) {
                                R.string.w4_more_demo_import_export_off
                            } else {
                                R.string.w3l_more_import_export_body
                            },
                        ),
                    )
                    if (!isDemo) {
                        Spacer(Modifier.height(16.dp))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3l_import_export),
                            onClick = onImportExport,
                        )
                    }
                }
            }
            item {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.more_about_title))
                    KnowlyInfoRow(
                        title = stringResource(R.string.w3l_about_version_title),
                        body = stringResource(R.string.w3l_about_version_body),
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
