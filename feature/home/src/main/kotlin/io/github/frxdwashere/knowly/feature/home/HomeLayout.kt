package io.github.frxdwashere.knowly.feature.home

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySheet
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlySwitch
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette

/**
 * Home tile-layout customization (web dashboard parity: panels can
 * be reordered and widgets hidden, persisted in settings; web's
 * xl-only manual widths have no phone equivalent). Android Home is
 * one column, so the layout is the reading order of its six tiles
 * plus the hidden set. Device-local only: never exported, never
 * synced, exactly like theme/language/Potato.
 *
 * The shipped default keeps the web featured rule (due first when
 * anything is due, otherwise Continue leads — [todayTileOrder]).
 * Once the user edits, their saved order wins over that swap until
 * they reset; reset clears the save and the featured rule returns.
 */
enum class HomeTile(val section: DashboardSection?) {
    DUE(DashboardSection.TODAY),
    CONTINUE(DashboardSection.TODAY),
    PROGRESS(DashboardSection.PROGRESS),
    ACTIVITY(DashboardSection.PROGRESS),
    TOOLS(DashboardSection.TOOLS),
    PROFILE(null),
}

/** A resolved layout: every tile exactly once, plus the hidden set. */
data class HomeLayout(
    val order: List<HomeTile>,
    val hidden: Set<HomeTile> = emptySet(),
) {
    fun visibleTiles(): List<HomeTile> = order.filter { it !in hidden }

    /** Move [tile] one slot towards [delta] (-1 up, +1 down). */
    fun moved(tile: HomeTile, delta: Int): HomeLayout {
        val from = order.indexOf(tile)
        val to = from + delta
        if (from < 0 || to !in order.indices) return this
        val next = order.toMutableList()
        next.removeAt(from)
        next.add(to, tile)
        return copy(order = next)
    }

    fun withVisible(tile: HomeTile, visible: Boolean): HomeLayout =
        copy(hidden = if (visible) hidden - tile else hidden + tile)

    /** Tiles belonging to [section], in current layout order. */
    fun sectionTiles(section: DashboardSection): List<HomeTile> =
        order.filter { it.section == section }

    /** Sections present, by first tile occurrence in the order. */
    fun sectionsInOrder(): List<DashboardSection> =
        order.mapNotNull { it.section }.distinct()

    /** True only when every tile in [section] is shown. */
    fun isSectionFullyVisible(section: DashboardSection): Boolean =
        sectionTiles(section).all { it !in hidden }

    /** True when at least one tile in [section] is shown. */
    fun isSectionPartlyVisible(section: DashboardSection): Boolean =
        sectionTiles(section).any { it !in hidden }

    /** Show or hide every tile in [section] as one unit. */
    fun withSectionVisible(
        section: DashboardSection,
        visible: Boolean,
    ): HomeLayout {
        val tiles = sectionTiles(section).toSet()
        return copy(
            hidden = if (visible) hidden - tiles else hidden + tiles,
        )
    }

    /**
     * Move [section] one place among the sections ([delta] -1 up,
     * +1 down), regrouping its tiles contiguously while keeping
     * each section's internal tile order. Section-less tiles
     * (Profile) keep their exact slots: only sectioned slots are
     * refilled, so a section move never drags Profile with it.
     * Clamps at the ends, like [moved].
     */
    fun movedSection(
        section: DashboardSection,
        delta: Int,
    ): HomeLayout {
        val sections = sectionsInOrder()
        val from = sections.indexOf(section)
        val to = from + delta
        if (from < 0 || to !in sections.indices) return this
        val nextSections = sections.toMutableList()
        nextSections.removeAt(from)
        nextSections.add(to, section)
        val regrouped = nextSections.flatMap { sectionTiles(it) }
            .iterator()
        return copy(
            order = order.map { tile ->
                if (tile.section == null) tile else regrouped.next()
            },
        )
    }
}

/** The layout exactly as Home ships, featured tile first. */
fun defaultHomeLayout(dueCount: Int): HomeLayout {
    val today = todayTileOrder(dueCount).map {
        when (it) {
            TodayTile.DUE -> HomeTile.DUE
            TodayTile.CONTINUE -> HomeTile.CONTINUE
        }
    }
    return HomeLayout(
        order = today + listOf(
            HomeTile.PROGRESS,
            HomeTile.ACTIVITY,
            HomeTile.TOOLS,
            HomeTile.PROFILE,
        ),
    )
}

private const val HOME_LAYOUT_VERSION = "v1"

/** Compact persisted form: `v1|DUE,CONTINUE,...|ACTIVITY,TOOLS`. */
fun encodeHomeLayout(layout: HomeLayout): String =
    HOME_LAYOUT_VERSION + "|" +
        layout.order.joinToString(",") { it.name } + "|" +
        layout.order.filter { it in layout.hidden }
            .joinToString(",") { it.name }

/**
 * Repair a persisted layout, web `normalizeDashboardLayout` style:
 * unknown ids drop, duplicates collapse to first placement, tiles
 * missing from the save (added in a later release) append in
 * default order. Garbage or no save resolves to the shipped
 * default; never throws.
 */
fun decodeHomeLayout(raw: String?, dueCount: Int): HomeLayout {
    val fallback = defaultHomeLayout(dueCount)
    if (raw.isNullOrBlank()) return fallback
    val parts = raw.split("|")
    if (parts.size != 3 || parts[0] != HOME_LAYOUT_VERSION) return fallback
    fun parse(csv: String): List<HomeTile> = csv.split(",")
        .mapNotNull { name ->
            HomeTile.entries.firstOrNull { it.name == name.trim() }
        }
        .distinct()
    val placed = parse(parts[1])
    if (placed.isEmpty()) return fallback
    val order = placed + fallback.order.filter { it !in placed }
    return HomeLayout(order = order, hidden = parse(parts[2]).toSet())
}

/**
 * Device-local persistence + the one in-memory copy Home and the
 * More settings card share, so an edit in either place is live in
 * the other without a reload. Main-thread only (composition and
 * click handlers). Stored in its own preferences file, like the
 * other device settings it survives a profile erase; it holds tile
 * names only, no library content.
 */
object HomeLayoutStore {
    private const val PREFS_NAME = "knowly_home_layout"
    private const val KEY_LAYOUT = "layout"

    /** Encoded save, or null when the user has never customized. */
    var encoded: String? by mutableStateOf(null)
        private set

    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        encoded = prefs(context).getString(KEY_LAYOUT, null)
    }

    fun update(context: Context, layout: HomeLayout) {
        loaded = true
        encoded = encodeHomeLayout(layout)
        prefs(context).edit().putString(KEY_LAYOUT, encoded).apply()
    }

    fun reset(context: Context) {
        loaded = true
        encoded = null
        prefs(context).edit().remove(KEY_LAYOUT).apply()
    }

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

internal fun homeTileLabelRes(tile: HomeTile): Int = when (tile) {
    HomeTile.DUE -> R.string.w6_progress_today
    HomeTile.CONTINUE -> R.string.home_continue
    HomeTile.PROGRESS -> R.string.dashboard_progress
    HomeTile.ACTIVITY -> R.string.w6_activity_title
    HomeTile.TOOLS -> R.string.dashboard_tools
    HomeTile.PROFILE -> R.string.w3l_more_profile_title
}

/**
 * Customize sheet: one spacious row per tile in current order,
 * grouped under section header rows (Today / Progress / Tools)
 * carrying whole-section move/show controls — label +
 * shown/hidden, move up/down, show switch. Buttons rather
 * than drag so TalkBack, keyboard and 200% text all work; every
 * control is a full [KnowlyMinTarget]. Changes apply (and persist)
 * immediately, so Done only closes.
 */
@Composable
internal fun HomeLayoutEditorSheet(
    layout: HomeLayout,
    isCustom: Boolean,
    onLayoutChange: (HomeLayout) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val largeText = LocalDensity.current.fontScale > 1.3f
    KnowlySheet(onDismiss = onDismiss) {
        Text(
            text = stringResource(R.string.home_layout_title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            color = palette.foreground,
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        BodyText(stringResource(R.string.home_layout_body))
        Spacer(Modifier.height(KnowlySpacing.Md))
        KnowlyCard(contentPadding = PaddingValues(CardPaddingCalm)) {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                layout.order.forEachIndexed { index, tile ->
                    // Section header whenever the section changes,
                    // mirroring Home itself, with whole-section
                    // move/show controls. An interleaved layout
                    // repeats the header, exactly as Home repeats
                    // its section labels; the controls always act
                    // on the whole section. Profile has no section:
                    // its tile row below is its only control.
                    val section = tile.section
                    if (section != null &&
                        (index == 0 ||
                            layout.order[index - 1].section != section)
                    ) {
                        HomeSectionHeaderRow(
                            layout = layout,
                            section = section,
                            largeText = largeText,
                            onLayoutChange = onLayoutChange,
                        )
                    }
                    val label = stringResource(homeTileLabelRes(tile))
                    val visible = tile !in layout.hidden
                    val controls: @Composable () -> Unit = {
                        HomeLayoutControls(
                            moveUpDescription = stringResource(
                                R.string.home_layout_move_up,
                                label,
                            ),
                            moveDownDescription = stringResource(
                                R.string.home_layout_move_down,
                                label,
                            ),
                            showDescription = stringResource(
                                R.string.home_layout_show_tile,
                                label,
                            ),
                            visible = visible,
                            canMoveUp = index > 0,
                            canMoveDown = index < layout.order.lastIndex,
                            onMove = { delta ->
                                onLayoutChange(layout.moved(tile, delta))
                            },
                            onVisibleChange = { show ->
                                onLayoutChange(
                                    layout.withVisible(tile, show),
                                )
                            },
                        )
                    }
                    if (largeText) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = KnowlyMinTarget)
                                .padding(vertical = KnowlySpacing.Xs),
                        ) {
                            HomeTileRowLabel(label, visible)
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            controls()
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = KnowlyMinTarget)
                                .padding(vertical = KnowlySpacing.Xs),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                HomeTileRowLabel(label, visible)
                            }
                            Spacer(Modifier.width(KnowlySpacing.Md))
                            controls()
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(KnowlySpacing.Md))
        if (largeText) {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                KnowlySecondaryButton(
                    text = stringResource(R.string.home_layout_reset),
                    onClick = onReset,
                    enabled = isCustom,
                    leadingIcon = KnowlyIcons.RotateCcw,
                )
                KnowlyButton(
                    text = stringResource(R.string.home_layout_done),
                    onClick = onDismiss,
                    fillWidth = true,
                )
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                KnowlySecondaryButton(
                    text = stringResource(R.string.home_layout_reset),
                    onClick = onReset,
                    enabled = isCustom,
                    leadingIcon = KnowlyIcons.RotateCcw,
                    fillWidth = false,
                )
                Spacer(Modifier.weight(1f))
                KnowlyButton(
                    text = stringResource(R.string.home_layout_done),
                    onClick = onDismiss,
                    variant = KnowlyButtonVariant.Primary,
                )
            }
        }
    }
}

@Composable
private fun HomeTileRowLabel(label: String, visible: Boolean) {
    val palette = LocalKnowlyPalette.current
    Text(
        text = label,
        style = KnowlyTextStyles.CardTitle,
        color = if (visible) palette.foreground else palette.mutedForeground,
    )
    Text(
        text = stringResource(
            if (visible) {
                R.string.home_layout_shown
            } else {
                R.string.home_layout_hidden
            },
        ),
        style = KnowlyTextStyles.Meta,
        color = palette.mutedForeground,
    )
}

internal fun dashboardSectionLabelRes(section: DashboardSection): Int =
    when (section) {
        DashboardSection.TODAY -> R.string.dashboard_today
        DashboardSection.PROGRESS -> R.string.dashboard_progress
        DashboardSection.TOOLS -> R.string.dashboard_tools
    }

/** Move up/down + show switch, shared by tile and section rows. */
@Composable
private fun HomeLayoutControls(
    moveUpDescription: String,
    moveDownDescription: String,
    showDescription: String,
    visible: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onVisibleChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        KnowlyIconButton(
            icon = KnowlyIcons.ChevronDown,
            contentDescription = moveUpDescription,
            onClick = { onMove(-1) },
            enabled = canMoveUp,
            modifier = Modifier.rotate(180f),
        )
        KnowlyIconButton(
            icon = KnowlyIcons.ChevronDown,
            contentDescription = moveDownDescription,
            onClick = { onMove(1) },
            enabled = canMoveDown,
        )
        Spacer(Modifier.width(KnowlySpacing.Sm))
        KnowlySwitch(
            checked = visible,
            onCheckedChange = onVisibleChange,
            contentDescription = showDescription,
        )
    }
}

/**
 * Whole-section row: section name + shown/partial/hidden, move the
 * section among sections, show/hide all its tiles at once. The
 * switch reads on only when every tile in the section shows, so a
 * partial section's first tap shows the rest instead of hiding the
 * visible remainder. Same 48dp controls and large-text stacking as
 * the tile rows.
 */
@Composable
private fun HomeSectionHeaderRow(
    layout: HomeLayout,
    section: DashboardSection,
    largeText: Boolean,
    onLayoutChange: (HomeLayout) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val label = stringResource(dashboardSectionLabelRes(section))
    val fullyVisible = layout.isSectionFullyVisible(section)
    val partlyVisible = layout.isSectionPartlyVisible(section)
    val sections = layout.sectionsInOrder()
    val sectionIndex = sections.indexOf(section)
    val controls: @Composable () -> Unit = {
        HomeLayoutControls(
            moveUpDescription = stringResource(
                R.string.home_layout_move_section_up,
                label,
            ),
            moveDownDescription = stringResource(
                R.string.home_layout_move_section_down,
                label,
            ),
            showDescription = stringResource(
                R.string.home_layout_show_section,
                label,
            ),
            visible = fullyVisible,
            canMoveUp = sectionIndex > 0,
            canMoveDown = sectionIndex < sections.lastIndex,
            onMove = { delta ->
                onLayoutChange(layout.movedSection(section, delta))
            },
            onVisibleChange = { show ->
                onLayoutChange(layout.withSectionVisible(section, show))
            },
        )
    }
    val labelColumn: @Composable () -> Unit = {
        Text(
            text = label,
            modifier = Modifier.semantics { heading() },
            style = KnowlyTextStyles.Eyebrow,
            color = if (partlyVisible) {
                palette.foreground
            } else {
                palette.mutedForeground
            },
        )
        Text(
            text = stringResource(
                when {
                    fullyVisible -> R.string.home_layout_shown
                    partlyVisible -> R.string.home_layout_section_partial
                    else -> R.string.home_layout_hidden
                },
            ),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
    }
    if (largeText) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = KnowlyMinTarget)
                .padding(vertical = KnowlySpacing.Xs),
        ) {
            labelColumn()
            Spacer(Modifier.height(KnowlySpacing.Xs))
            controls()
        }
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = KnowlyMinTarget)
                .padding(vertical = KnowlySpacing.Xs),
        ) {
            Column(modifier = Modifier.weight(1f)) { labelColumn() }
            Spacer(Modifier.width(KnowlySpacing.Md))
            controls()
        }
    }
}
