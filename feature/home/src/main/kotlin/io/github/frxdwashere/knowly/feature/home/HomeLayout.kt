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
 * Customize sheet: one spacious row per tile in current order —
 * label + shown/hidden, move up/down, show switch. Buttons rather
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
                    val label = stringResource(homeTileLabelRes(tile))
                    val visible = tile !in layout.hidden
                    val controls: @Composable () -> Unit = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            KnowlyIconButton(
                                icon = KnowlyIcons.ChevronDown,
                                contentDescription = stringResource(
                                    R.string.home_layout_move_up,
                                    label,
                                ),
                                onClick = {
                                    onLayoutChange(layout.moved(tile, -1))
                                },
                                enabled = index > 0,
                                modifier = Modifier.rotate(180f),
                            )
                            KnowlyIconButton(
                                icon = KnowlyIcons.ChevronDown,
                                contentDescription = stringResource(
                                    R.string.home_layout_move_down,
                                    label,
                                ),
                                onClick = {
                                    onLayoutChange(layout.moved(tile, 1))
                                },
                                enabled = index < layout.order.lastIndex,
                            )
                            Spacer(Modifier.width(KnowlySpacing.Sm))
                            KnowlySwitch(
                                checked = visible,
                                onCheckedChange = { show ->
                                    onLayoutChange(
                                        layout.withVisible(tile, show),
                                    )
                                },
                                contentDescription = stringResource(
                                    R.string.home_layout_show_tile,
                                    label,
                                ),
                            )
                        }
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
