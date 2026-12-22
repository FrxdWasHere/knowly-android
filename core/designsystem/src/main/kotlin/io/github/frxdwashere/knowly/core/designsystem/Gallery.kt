package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Component sheet for screenshot comparison (parity audit row 17):
 * every primitive in its states, light/dark/Potato by wrapping in
 * [KnowlyTheme]. Not shipped UI — screenshot tests and manual QA render
 * this; features never call it.
 */
@Composable
fun KnowlyDesignSystemGallery(modifier: Modifier = Modifier) {
    val palette = LocalKnowlyPalette.current
    var switchOn by remember { mutableStateOf(true) }
    var segment by remember { mutableIntStateOf(0) }
    var field by remember { mutableStateOf("") }
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(KnowlySpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        Row {
            KnowlyLogo()
            Spacer(Modifier.padding(horizontal = KnowlySpacing.Xs))
            KnowlyPageHeader(
                title = "Bound Edition",
                eyebrow = "Design system",
                description = "Sheets on paper, hairlines, one accent per surface.",
                compactTitle = true,
            )
        }
        KnowlySectionHeader(text = "Buttons", eyebrow = "Controls")
        KnowlyButton(text = "Primary", onClick = {}, leadingIcon = KnowlyIcons.Zap)
        KnowlyButton(text = "Loading", onClick = {}, loading = true)
        KnowlyButton(text = "Disabled", onClick = {}, enabled = false)
        Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            KnowlyButton(text = "Outline", onClick = {}, variant = KnowlyButtonVariant.Outline)
            KnowlyButton(text = "Secondary", onClick = {}, variant = KnowlyButtonVariant.Secondary)
            KnowlyButton(text = "Ghost", onClick = {}, variant = KnowlyButtonVariant.Ghost)
        }
        KnowlyButton(
            text = "Delete deck",
            onClick = {},
            variant = KnowlyButtonVariant.Destructive,
            leadingIcon = KnowlyIcons.Trash,
        )
        KnowlySectionHeader(text = "Cards and KPI")
        KnowlyCard {
            KnowlyEyebrow(text = "Today")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                KnowlyKpi(value = "24", label = "Due", valueColor = palette.primary, icon = KnowlyIcons.Flame)
                KnowlyKpi(value = "1,240", label = "XP", icon = KnowlyIcons.Zap)
                KnowlyKpi(value = "7", label = "Day streak", icon = KnowlyIcons.Trophy)
            }
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyProgressIndicator(progress = { 0.62f }, contentDescription = "Progress")
        }
        KnowlyCard(variant = KnowlyCardVariant.Flat) {
            Text(text = "Flat list card", style = KnowlyTextStyles.CardTitle)
            Text(text = "Sheet fill, hairline, no shadow layer — for list rows.", style = KnowlyTextStyles.Meta, color = palette.mutedForeground)
        }
        KnowlyCard(variant = KnowlyCardVariant.Quiet) {
            Text(text = "Quiet well", style = KnowlyTextStyles.CardTitle)
            Text(text = "Recessed grouping, no elevation.", style = KnowlyTextStyles.Meta, color = palette.mutedForeground)
        }
        KnowlyCard(variant = KnowlyCardVariant.Outline) {
            Text(text = "Outline panel", style = KnowlyTextStyles.CardTitle)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            KnowlyChip(text = "Biology", icon = KnowlyIcons.BookOpen)
            KnowlyChip(text = "Due today", selected = true)
            KnowlyBadge(count = 128, contentDescription = "128 due")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            palette.blockColors.indices.forEach { index ->
                KnowlyBlockTile(blockIndex = index) {
                    Text(text = "Aa", style = KnowlyTextStyles.CardTitle)
                }
            }
        }
        KnowlySectionHeader(text = "Options")
        KnowlyOptionRow(text = "Unselected option", selected = false, onClick = {})
        KnowlyOptionRow(text = "Selected option", selected = true, onClick = {})
        KnowlyOptionRow(
            text = "Correct answer",
            selected = true,
            onClick = {},
            revealedState = KnowlyOptionState.Correct,
            stateDescription = "Correct",
        )
        KnowlyOptionRow(
            text = "Incorrect answer",
            selected = false,
            onClick = {},
            revealedState = KnowlyOptionState.Incorrect,
            stateDescription = "Incorrect",
        )
        KnowlyDeckRow(
            title = "Cell Biology",
            subtitle = "Grade 10 Science",
            meta = "48 questions, 12 due",
            onClick = {},
            actionLabel = "Open deck",
            deckColorIndex = 3,
            favourite = true,
        )
        KnowlySectionHeader(text = "Fields and toggles")
        KnowlyTextField(
            value = field,
            onValueChange = { field = it },
            label = "Deck name",
            placeholder = "e.g. Cell Biology",
            supportingText = "Shown in your library.",
        )
        KnowlySearchField(
            value = field,
            onValueChange = { field = it },
            label = "Search decks",
            placeholder = "Search",
            clearContentDescription = "Clear search",
        )
        Row {
            Text(text = "Potato Mode", style = KnowlyTextStyles.CardTitle, modifier = Modifier.weight(1f))
            KnowlySwitch(
                checked = switchOn,
                onCheckedChange = { switchOn = it },
                contentDescription = "Potato Mode",
            )
        }
        KnowlySegmented(
            options = listOf("Light", "Dark", "System"),
            selectedIndex = segment,
            onSelect = { segment = it },
            icons = listOf(KnowlyIcons.Sun, KnowlyIcons.Moon, KnowlyIcons.Monitor),
        )
        KnowlySectionHeader(text = "Feedback")
        KnowlyBanner(title = "Import complete", body = "48 questions added.", status = KnowlyStatus.Success)
        KnowlyBanner(title = "Check these cards", body = "3 need review.", status = KnowlyStatus.Warning)
        KnowlyBanner(title = "Import failed", body = "The file was not a Knowly deck.", status = KnowlyStatus.Destructive)
        KnowlyToast(
            title = "Export saved",
            description = "Deck written to Downloads.",
            status = KnowlyStatus.Success,
            actionText = "Open",
            onAction = {},
        )
        KnowlyEmptyState(
            title = "No decks yet",
            body = "Import a deck or create your first one to start studying.",
            actionText = "Import deck",
            onAction = {},
        )
        KnowlySkeletonCard()
        // Adaptive sidebar in both modes: icon rail + expanded sheet.
        // Bounded height: the sidebar fills its container vertically.
        val sidebarItems = listOf(
            KnowlyNavItem("Home", KnowlyIcons.Home),
            KnowlyNavItem("Review", KnowlyIcons.RotateCcw, badgeCount = 24, badgeContentDescription = "24 due"),
            KnowlyNavItem("Library", KnowlyIcons.Library),
            KnowlyNavItem("Import", KnowlyIcons.Download),
            KnowlyNavItem("More", KnowlyIcons.Ellipsis),
        )
        Box(modifier = Modifier.height(480.dp)) {
            Row {
                KnowlySidebar(
                    items = sidebarItems,
                    selectedIndex = 0,
                    onSelect = {},
                    expanded = false,
                    onToggleExpanded = {},
                    brandLabel = "Knowly",
                    expandLabel = "Expand sidebar",
                    collapseLabel = "Collapse sidebar",
                )
                Spacer(Modifier.width(KnowlySpacing.Md))
                KnowlySidebar(
                    items = sidebarItems,
                    selectedIndex = 3,
                    onSelect = {},
                    expanded = true,
                    onToggleExpanded = {},
                    brandLabel = "Knowly",
                    expandLabel = "Expand sidebar",
                    collapseLabel = "Collapse sidebar",
                )
            }
        }
        PaperSurface(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(KnowlySpacing.Lg)) {
                Text(text = "Paper sheet", style = KnowlyTextStyles.CardTitle)
                Text(
                    text = "Always light, even in dark chrome.",
                    style = KnowlyTextStyles.Meta,
                    color = KnowlyPalettes.Paper.mutedForeground,
                )
            }
        }
    }
}
