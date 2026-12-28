package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyInfoRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLogo
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySearchField
import io.github.frxdwashere.knowly.core.designsystem.KnowlySegmented
import io.github.frxdwashere.knowly.core.designsystem.KnowlySheet
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlySwitch
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyMotion
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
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
 * More, spacious redesign: calm compact header, airy two-column
 * Quick Access grid (search first), then settings cards a full
 * section gap below — theme / language / Potato (real switch;
 * device-local, never exported), profile demo exit/re-enter,
 * import/export, erase, and about/version in a floating sheet.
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
    onOpenFeature: (String) -> Unit = {},
    dueCount: Int = 0,
    /** Pre-resolved social notification badge text; null when zero. */
    socialBadge: String? = null,
    onEditPlan: () -> Unit = {},
    /** Device erase (#101); true only when verified erased. */
    onEraseLocalData: suspend () -> Boolean = { false },
) {
    val themeChoice = themeChoiceForWire(settings.theme)
    val palette = LocalKnowlyPalette.current
    var showAbout by remember { mutableStateOf(false) }
    var showLayoutEditor by remember { mutableStateOf(false) }
    val layoutContext = LocalContext.current
    HomeLayoutStore.ensureLoaded(layoutContext)
    // dueCount only seeds the shipped default's featured tile; a
    // saved order is shown as-is.
    val encodedLayout = HomeLayoutStore.encoded
    val homeLayout = remember(encodedLayout, dueCount) {
        decodeHomeLayout(encodedLayout, dueCount)
    }
    var showEraseConfirm by remember { mutableStateOf(false) }
    var erasing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val motion = LocalKnowlyMotion.current
    val dueBadge = if (dueCount > 0) {
        stringResource(R.string.qa_due_badge, dueCount)
    } else {
        null
    }
    val demoBadge = if (isDemo) stringResource(R.string.qa_demo_badge) else null
    val groups = remember(dueBadge, demoBadge, socialBadge) {
        quickAccessGroups(
            dueBadge = dueBadge,
            demoBadge = demoBadge,
            socialBadge = socialBadge,
        )
    }
    // Resolve tile search text once per locale, not per recomposition:
    // every keystroke used to re-resolve + lowercase all 27 tiles'
    // title/subtitle and re-lowercase the query once per tile.
    val locale = androidx.compose.ui.platform.LocalConfiguration
        .current.locales[0]
    val tileTexts = groups.map { group ->
        group to group.tiles.map { tile ->
            tile to (stringResource(tile.titleRes) + " " +
                stringResource(tile.subtitleRes))
        }
    }
    // Keyed on groups/locale, NOT tileTexts: tileTexts is rebuilt
    // (fresh list identity) on every recomposition, so keying on it
    // re-lowercased all tiles on every search keystroke.
    val resolved = remember(groups, locale) {
        tileTexts.map { (group, tiles) ->
            group to tiles.map { (tile, text) ->
                tile to text.lowercase(locale)
            }
        }
    }
    val visibleGroups = remember(resolved, query, locale) {
        val needle = query.trim().lowercase(locale)
        resolved.mapNotNull { (group, tiles) ->
            val kept = tiles.filter { (_, text) ->
                needle.isEmpty() || needle in text
            }.map { it.first }
            if (kept.isEmpty()) null else group.copy(tiles = kept)
        }
    }
    val fontScale = LocalDensity.current.fontScale
    val focusManager = LocalFocusManager.current
    // The page header scrolls with the content (first LazyColumn
    // item) instead of sitting fixed above the list: with a fixed
    // header the first tile row was hard-clipped at the list's top
    // edge under the description (dab15c9 04-more.png). One scroll
    // surface, content padding at both ends, no sliced row at rest.
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val gutter = maxOf(20.dp, KnowlySpacing.gutterForWidth(maxWidth))
        val columns = quickAccessColumns(
            widthDp = maxWidth.value.toInt(),
            fontScale = fontScale,
        )
        // Index of the theme card for the Settings tile scroll:
        // header + demo? + search + groups/empty + study-plan +
        // home-layout.
        val settingsIndex = 1 + (if (isDemo) 1 else 0) + 1 +
            visibleGroups.sumOf {
                1 + (it.tiles.size + columns - 1) / columns
            } +
            (if (visibleGroups.isEmpty()) 1 else 0) + 2
        // Row chunking memoised: the LazyColumn DSL re-runs on every
        // search keystroke and must not re-chunk every group.
        val groupRows = remember(visibleGroups, columns) {
            visibleGroups.map { it to it.tiles.chunked(columns) }
        }
        LazyColumn(
            state = listState,
            // 16dp between rows/cards; section headers add 16dp
            // top padding, making true 32dp section gaps.
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
            contentPadding = PaddingValues(
                top = KnowlySpacing.Lg,
                bottom = KnowlySpacing.Xl,
            ),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = ContentMaxWidth)
                .fillMaxSize()
                .padding(horizontal = gutter),
        ) {
            item(key = "more-header", contentType = "header") {
                KnowlyPageHeader(
                    title = stringResource(R.string.more_title),
                    eyebrow = stringResource(R.string.w5_more_eyebrow),
                    description = stringResource(
                        R.string.w5_more_description,
                    ),
                    compactTitle = true,
                )
            }
            if (isDemo) {
                item(contentType = "banner") { DemoBanner() }
            }
            item(key = "quick-search", contentType = "search") {
                Column(modifier = Modifier.padding(top = KnowlySpacing.Md)) {
                    CalmSectionHeader(stringResource(R.string.qa_title))
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    KnowlySearchField(
                        value = query,
                        onValueChange = { query = it },
                        label = stringResource(R.string.qa_search_label),
                        placeholder = stringResource(R.string.qa_search_placeholder),
                        clearContentDescription = stringResource(
                            R.string.qa_search_clear,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (visibleGroups.isEmpty()) {
                item(key = "quick-empty", contentType = "empty") {
                    BodyText(stringResource(R.string.qa_no_matches))
                }
            }
            groupRows.forEach { (group, rows) ->
                item(key = "group:" + group.titleRes, contentType = "header") {
                    CalmSectionHeader(
                        stringResource(group.titleRes),
                        modifier = Modifier.padding(top = KnowlySpacing.Md),
                    )
                }
                items(
                    rows,
                    key = { row -> row.joinToString(":") { it.titleRes.toString() } },
                    contentType = { "quick-row" },
                ) { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                        // Equal-height tiles per row: a tile whose
                        // text wraps taller stretches its row-mates
                        // instead of leaving ragged bottoms.
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                    ) {
                        row.forEach { tile ->
                            QuickAccessTile(
                                tile = tile,
                                tintIndex = tile.stableTintIndex(),
                                onClick = {
                                    // Drop search focus so the
                                    // keyboard does not re-show
                                    // over the tiles on return.
                                    focusManager.clearFocus()
                                    when (tile.route) {
                                        "import-export" -> onImportExport()
                                        "settings" -> scope.launch {
                                            // Web #124: Potato/reduced-motion
                                            // stills imperative scrolling too,
                                            // not just CSS-style animation.
                                            if (motion.still) {
                                                listState.scrollToItem(settingsIndex)
                                            } else {
                                                listState.animateScrollToItem(settingsIndex)
                                            }
                                        }
                                        else -> onOpenFeature(tile.route)
                                    }
                                },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                wide = columns == 1,
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            item(key = "study-plan", contentType = "settings") {
                KnowlyCard(
                    contentPadding = PaddingValues(CardPaddingCalm),
                    modifier = Modifier.padding(top = KnowlySpacing.Md),
                ) {
                    CalmSectionHeader(stringResource(R.string.qa_plan_title))
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    NoteText(stringResource(R.string.qa_plan_body))
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    KnowlySecondaryButton(
                        text = stringResource(R.string.qa_plan_edit),
                        onClick = onEditPlan,
                    )
                }
            }
            item(key = "home-layout", contentType = "settings") {
                KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
                    CalmSectionHeader(
                        stringResource(R.string.home_layout_title),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    NoteText(
                        stringResource(R.string.home_layout_settings_body),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    NoteText(
                        stringResource(
                            if (HomeLayoutStore.encoded != null) {
                                R.string.home_layout_custom_note
                            } else {
                                R.string.home_layout_default_note
                            },
                        ) + if (homeLayout.hidden.isNotEmpty()) {
                            " " + pluralStringResource(
                                R.plurals.home_layout_hidden_count,
                                homeLayout.hidden.size,
                                homeLayout.hidden.size,
                            )
                        } else {
                            ""
                        },
                    )
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    KnowlySecondaryButton(
                        text = stringResource(
                            R.string.home_layout_customize,
                        ),
                        onClick = { showLayoutEditor = true },
                        leadingIcon = KnowlyIcons.Settings,
                    )
                }
            }
            item(contentType = "section") {
                KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
                    CalmSectionHeader(
                        stringResource(R.string.more_theme),
                        eyebrow = stringResource(R.string.w5_more_eyebrow),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    // Segmented at normal text sizes; at large text
                    // (200% gate) the same choices become full-width
                    // option rows so labels never squeeze or clip.
                    if (fontScale > 1.3f) {
                        Column(
                            modifier = Modifier.selectableGroup(),
                            verticalArrangement = Arrangement.spacedBy(
                                KnowlySpacing.Sm,
                            ),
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
                    } else {
                        KnowlySegmented(
                            options = listOf(
                                stringResource(R.string.theme_system),
                                stringResource(R.string.theme_light),
                                stringResource(R.string.theme_dark),
                            ),
                            selectedIndex = themeChoice.ordinal,
                            onSelect = { onThemeChange(ThemeChoice.entries[it]) },
                            icons = listOf(
                                KnowlyIcons.Monitor,
                                KnowlyIcons.Sun,
                                KnowlyIcons.Moon,
                            ),
                        )
                    }
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    NoteText(stringResource(R.string.more_theme_note))
                }
            }
            item(contentType = "section") {
                KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
                    CalmSectionHeader(stringResource(R.string.more_language))
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    Column(
                        modifier = Modifier.selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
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
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    NoteText(stringResource(R.string.more_language_note))
                }
            }
            item(contentType = "section") {
                KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            CalmSectionHeader(
                                stringResource(R.string.w3l_potato_title),
                            )
                            Spacer(Modifier.height(KnowlySpacing.Xxs))
                            Text(
                                text = stringResource(
                                    if (settings.potatoMode) {
                                        R.string.w3l_potato_on
                                    } else {
                                        R.string.w3l_potato_off
                                    },
                                ),
                                style = KnowlyTextStyles.Meta,
                                color = palette.mutedForeground,
                            )
                        }
                        Spacer(Modifier.width(KnowlySpacing.Md))
                        KnowlySwitch(
                            checked = settings.potatoMode,
                            onCheckedChange = onPotatoChange,
                            contentDescription = stringResource(
                                R.string.w3l_potato_title,
                            ),
                        )
                    }
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    BodyText(stringResource(R.string.w3l_potato_body))
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    NoteText(stringResource(R.string.w3l_settings_saved_note))
                }
            }
            item(contentType = "section") {
                KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
                    CalmSectionHeader(stringResource(R.string.w3l_more_profile_title))
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    BodyText(
                        stringResource(
                            if (isDemo) {
                                R.string.more_demo_body
                            } else {
                                R.string.w3l_more_profile_local_body
                            },
                        ),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    if (isDemo) {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.more_exit_demo),
                            onClick = onExitDemo,
                            fillWidth = false,
                        )
                    } else {
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.more_reenter_demo),
                            onClick = onReenterDemo,
                            leadingIcon = KnowlyIcons.FlaskConical,
                            fillWidth = false,
                        )
                    }
                }
            }
            item(contentType = "section") {
                KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
                    CalmSectionHeader(
                        stringResource(R.string.w3l_more_import_export_title),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Xs))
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
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3l_import_export),
                            onClick = onImportExport,
                            leadingIcon = KnowlyIcons.FileUp,
                            fillWidth = false,
                        )
                    }
                }
            }
            if (!isDemo) {
                item(key = "erase-device", contentType = "settings") {
                    KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
                        CalmSectionHeader(stringResource(R.string.erase_title))
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        BodyText(stringResource(R.string.erase_body))
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.erase_button),
                            onClick = { showEraseConfirm = true },
                            fillWidth = false,
                        )
                    }
                }
            }
            item(contentType = "section") {
                KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        KnowlyLogo()
                        Spacer(Modifier.width(KnowlySpacing.Sm))
                        CalmSectionHeader(
                            stringResource(R.string.more_about_title),
                        )
                    }
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    BodyText(stringResource(R.string.w3l_about_version_body))
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    KnowlySecondaryButton(
                        text = stringResource(R.string.w5_about_open),
                        onClick = { showAbout = true },
                        leadingIcon = KnowlyIcons.Info,
                        fillWidth = false,
                    )
                }
                Spacer(Modifier.height(KnowlySpacing.Xl))
            }
        }
    }
    if (showEraseConfirm) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.erase_confirm_title),
            body = stringResource(R.string.erase_confirm_body),
            confirmText = stringResource(R.string.erase_confirm),
            dismissText = stringResource(R.string.erase_cancel),
            destructive = true,
            loading = erasing,
            confirmEnabled = !erasing,
            onDismiss = { if (!erasing) showEraseConfirm = false },
            onConfirm = {
                if (!erasing) {
                    erasing = true
                    scope.launch {
                        val erased = runCatching { onEraseLocalData() }
                            .getOrDefault(false)
                        erasing = false
                        // On success the shell leaves More and reports
                        // the result; on failure stay and let the
                        // shell message explain nothing was erased.
                        if (!erased) showEraseConfirm = false
                    }
                }
            },
        )
    }
    if (showAbout) {
        KnowlySheet(onDismiss = { showAbout = false }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KnowlyLogo(contentDescription = stringResource(R.string.home_title))
                Spacer(Modifier.width(KnowlySpacing.Sm))
                Text(
                    text = stringResource(R.string.w3l_about_version_title),
                    style = KnowlyTextStyles.CardTitle,
                    color = palette.foreground,
                )
            }
            Spacer(Modifier.height(KnowlySpacing.Md))
            KnowlyInfoRow(
                title = stringResource(R.string.w3l_about_version_title),
                body = stringResource(R.string.w3l_about_version_body),
            )
            KnowlyInfoRow(
                title = stringResource(R.string.about_offline_title),
                body = stringResource(R.string.about_offline_body),
            )
            Spacer(Modifier.height(KnowlySpacing.Md))
            KnowlySecondaryButton(
                text = stringResource(R.string.w5_close),
                onClick = { showAbout = false },
            )
        }
    }
    if (showLayoutEditor) {
        HomeLayoutEditorSheet(
            layout = homeLayout,
            isCustom = HomeLayoutStore.encoded != null,
            onLayoutChange = { HomeLayoutStore.update(layoutContext, it) },
            onReset = { HomeLayoutStore.reset(layoutContext) },
            onDismiss = { showLayoutEditor = false },
        )
    }
}

@Composable
private fun NoteText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = LocalKnowlyPalette.current.mutedForeground,
    )
}
