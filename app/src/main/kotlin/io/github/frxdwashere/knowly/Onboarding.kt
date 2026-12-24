package io.github.frxdwashere.knowly

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.data.library.DeviceSettings

/**
 * Onboarding after a new-account or local-account choice on the login
 * page (Fred's entry ruling): three full-bleed intro panels, then a
 * six-step personalization questionnaire, then a plan summary, then
 * the dashboard. Structure follows Fred's inspo only — huge abstract
 * art over a saturated panel with Skip/Next pinned low; question
 * screens with a curved hero band, centered question, full-width
 * pill option rows and a pinned Continue; segmented "Step X of 6"
 * progress — while Paper & Ink wins: Knowly block colors, ink
 * outlines, original book/flame/card motifs, no copied artwork,
 * data, or values. Static canvas, no animation, so Potato and
 * reduced-motion are inherent. Everything is skippable; answers are
 * stored device-locally and editable later from Settings.
 */
data class OnboardingAnswers(
    val goal: String,
    val subjects: String,
    val level: String,
    val dailyMinutes: Int,
    val examDate: String,
    val preferredMode: String,
    val notificationsWanted: Boolean,
)

@Composable
fun OnboardingScreen(
    initial: DeviceSettings,
    onSkip: () -> Unit,
    onFinish: (OnboardingAnswers) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    // Saveable so rotation/process death mid-questionnaire keeps the
    // step and every answer, not just the shell around it.
    var step by rememberSaveable { mutableStateOf(0) } // 0-2 intro, 3-8 questionnaire, 9 summary
    var goal by rememberSaveable { mutableStateOf(initial.studyGoal) }
    var subjectsCsv by rememberSaveable { mutableStateOf(initial.subjects) }
    val subjects = remember(subjectsCsv) {
        subjectsCsv.split(",").filter { it.isNotBlank() }.toSet()
    }
    var level by rememberSaveable { mutableStateOf(initial.studyLevel) }
    var minutes by rememberSaveable { mutableStateOf(initial.dailyMinutes) }
    var examDate by rememberSaveable { mutableStateOf(initial.examDate) }
    var mode by rememberSaveable { mutableStateOf(initial.preferredMode) }
    var notifications by rememberSaveable {
        mutableStateOf(initial.notificationsWanted)
    }

    // Full-bleed panels run under the status/navigation bars. The intro
    // colors are light in both themes, so their bars need dark icons
    // even when the app theme is dark; the questionnaire/summary follow
    // the theme background. Restore the theme style on the way out so
    // Home never inherits onboarding's bars.
    // LocalContext here is the shell's localized configuration context,
    // so unwrap to the hosting activity instead of casting directly.
    val localContext = LocalContext.current
    val activity = generateSequence(localContext) {
        (it as? ContextWrapper)?.baseContext
    }.filterIsInstance<ComponentActivity>().firstOrNull()
    val darkBackground = palette.isDark
    SideEffect {
        activity?.enableEdgeToEdge(
            statusBarStyle = if (step < 3) {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                )
            } else {
                SystemBarStyle.auto(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ) { darkBackground }
            },
            navigationBarStyle = if (step < 3) {
                SystemBarStyle.light(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                )
            } else {
                SystemBarStyle.auto(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ) { darkBackground }
            },
        )
    }
    DisposableEffect(activity, darkBackground) {
        onDispose {
            activity?.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.auto(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ) { darkBackground },
                navigationBarStyle = SystemBarStyle.auto(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ) { darkBackground },
            )
        }
    }

    val introColors = listOf(palette.blockCoral, palette.blockGrape, palette.blockLemon)
    val introTitles = listOf(
        stringResource(R.string.ob_intro1_title),
        stringResource(R.string.ob_intro2_title),
        stringResource(R.string.ob_intro3_title),
    )
    val introBodies = listOf(
        stringResource(R.string.ob_intro1_body),
        stringResource(R.string.ob_intro2_body),
        stringResource(R.string.ob_intro3_body),
    )
    val goalOptions = listOf(
        "exams" to stringResource(R.string.ob_goal_exams),
        "daily" to stringResource(R.string.ob_goal_daily),
        "courses" to stringResource(R.string.ob_goal_courses),
        "creating" to stringResource(R.string.ob_goal_creating),
        "focus" to stringResource(R.string.ob_goal_focus),
    )
    val modeOptions = listOf(
        "review" to stringResource(R.string.ob_mode_review),
        "courses" to stringResource(R.string.ob_mode_courses),
        "create" to stringResource(R.string.ob_mode_create),
        "focus" to stringResource(R.string.ob_mode_focus),
    )

    // Continue stays disabled until the step has an answer (the inspo
    // pattern); Skip is always there, so nobody is trapped by it.
    val canContinue = when (step) {
        3 -> goal.isNotBlank()
        4 -> subjects.isNotEmpty()
        5 -> level.isNotBlank()
        6 -> minutes > 0
        7 -> mode.isNotBlank()
        else -> true
    }

    // The panel color bleeds edge to edge (under the punch-hole and
    // gesture bar); only the content column is inset-safe. The shell
    // hands this screen the whole window — no paper pattern strip, no
    // demo banner, no bottom spacer around it.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (step < 3) introColors[step] else palette.background)
            .testTag("onboarding"),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.statusBars
                        .union(WindowInsets.displayCutout)
                        .union(WindowInsets.navigationBars),
                )
                .padding(
                    horizontal = KnowlySpacing.Lg,
                    vertical = KnowlySpacing.Md,
                ),
        ) {
            if (step < 3) {
                // Intro: art owns the top two-thirds, headline sits
                // low, Skip/Next pinned in the thumb zone.
                IntroArt(step = step, modifier = Modifier.weight(1f).fillMaxWidth())
                Spacer(Modifier.height(KnowlySpacing.Lg))
                Text(
                    introTitles[step],
                    style = KnowlyTextStyles.PageTitle,
                    color = palette.ink,
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Text(
                    introBodies[step],
                    style = KnowlyTextStyles.Description,
                    color = palette.ink,
                )
                Spacer(Modifier.height(KnowlySpacing.Lg))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(3) { index ->
                        Box(
                            Modifier
                                .size(if (index == step) 10.dp else 7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (index == step) {
                                        palette.ink
                                    } else {
                                        palette.ink.copy(alpha = 0.35f)
                                    },
                                ),
                        )
                        if (index < 2) Spacer(Modifier.width(6.dp))
                    }
                }
                Spacer(Modifier.height(KnowlySpacing.Md))
                Row(
                    modifier = Modifier.fillMaxWidth().testTag("ob_footer"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KnowlyButton(
                        text = stringResource(R.string.ob_skip),
                        onClick = onSkip,
                        variant = KnowlyButtonVariant.Ghost,
                        fillWidth = false,
                        modifier = Modifier.testTag("ob_secondary"),
                    )
                    // fillWidth inside a fixed width: widthIn(min=)
                    // alone sized only the offset-shadow box, leaving
                    // a content-width button on a full-width ink pill.
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.ob_next),
                        onClick = { step += 1 },
                        fillWidth = true,
                        size = KnowlyControlSize.Large,
                        modifier = Modifier
                            .width(168.dp)
                            .testTag("ob_primary"),
                    )
                }
            } else {
                // Questionnaire + summary scroll above the pinned
                // footer, so Continue stays in the thumb zone and
                // small screens / large fonts reach every option.
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(remember(step) { ScrollState(0) }),
                ) {
                    if (step in 3..8) {
                        SegmentedProgress(step = step - 2, total = 6)
                        Spacer(Modifier.height(KnowlySpacing.Sm))
                    }
                    when (step) {
                        3 -> Question(
                            step = step,
                            title = stringResource(R.string.ob_goal_title),
                            body = stringResource(R.string.ob_goal_body),
                        ) {
                            OptionRows(
                                options = goalOptions,
                                selected = setOf(goal),
                                multi = false,
                                onToggle = { goal = it },
                            )
                        }
                        4 -> Question(
                            step = step,
                            title = stringResource(R.string.ob_subjects_title),
                            body = stringResource(R.string.ob_subjects_body),
                        ) {
                            OptionRows(
                                options = listOf(
                                    "math" to stringResource(R.string.ob_subject_math),
                                    "science" to stringResource(R.string.ob_subject_science),
                                    "english" to stringResource(R.string.ob_subject_english),
                                    "filipino" to stringResource(R.string.ob_subject_filipino),
                                    "history" to stringResource(R.string.ob_subject_history),
                                    "other" to stringResource(R.string.ob_subject_other),
                                ),
                                selected = subjects,
                                multi = true,
                                onToggle = { value ->
                                    val next =
                                        if (value in subjects) subjects - value
                                        else subjects + value
                                    subjectsCsv = next.joinToString(",")
                                },
                            )
                        }
                        5 -> Question(
                            step = step,
                            title = stringResource(R.string.ob_level_title),
                            body = stringResource(R.string.ob_level_body),
                        ) {
                            OptionRows(
                                options = listOf(
                                    "beginner" to stringResource(R.string.ob_level_beginner),
                                    "some" to stringResource(R.string.ob_level_some),
                                    "confident" to stringResource(R.string.ob_level_confident),
                                    "advanced" to stringResource(R.string.ob_level_advanced),
                                ),
                                selected = setOf(level),
                                multi = false,
                                onToggle = { level = it },
                            )
                        }
                        6 -> Question(
                            step = step,
                            title = stringResource(R.string.ob_minutes_title),
                            body = stringResource(R.string.ob_minutes_body),
                        ) {
                            OptionRows(
                                options = listOf(5, 10, 15, 30, 60).map {
                                    it.toString() to
                                        stringResource(R.string.ob_minutes_value, it)
                                },
                                selected = setOf(minutes.toString()),
                                multi = false,
                                onToggle = { minutes = it.toInt() },
                            )
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            KnowlyTextField(
                                value = examDate,
                                onValueChange = { examDate = it },
                                label = stringResource(R.string.ob_exam_date),
                                placeholder = stringResource(R.string.ob_exam_date_hint),
                                modifier = Modifier.fillMaxWidth(),
                                fieldTestTag = "ob_exam_date",
                            )
                        }
                        7 -> Question(
                            step = step,
                            title = stringResource(R.string.ob_mode_title),
                            body = stringResource(R.string.ob_mode_body),
                        ) {
                            OptionRows(
                                options = modeOptions,
                                selected = setOf(mode),
                                multi = false,
                                onToggle = { mode = it },
                            )
                        }
                        8 -> Question(
                            step = step,
                            title = stringResource(R.string.ob_last_title),
                            body = stringResource(R.string.ob_last_body),
                        ) {
                            OptionRows(
                                options = listOf(
                                    "yes" to stringResource(R.string.ob_notifications_yes),
                                    "no" to stringResource(R.string.ob_notifications_no),
                                ),
                                selected = setOf(if (notifications) "yes" else "no"),
                                multi = false,
                                onToggle = { notifications = it == "yes" },
                            )
                            Spacer(Modifier.height(KnowlySpacing.Sm))
                            Text(
                                stringResource(R.string.ob_notifications_note),
                                style = KnowlyTextStyles.Meta,
                                color = palette.mutedForeground,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        else -> Summary(
                            goalLabel = goalOptions.firstOrNull { it.first == goal }
                                ?.second,
                            minutes = minutes,
                            modeLabel = modeOptions.firstOrNull { it.first == mode }
                                ?.second,
                            examDate = examDate.trim(),
                        )
                    }
                    // Last option/row scrolls clear of the pinned
                    // footer instead of resting flush against it.
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
                Column(
                    modifier = Modifier.fillMaxWidth().testTag("ob_footer"),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    KnowlyPrimaryButton(
                        text = if (step < 9) {
                            stringResource(R.string.ob_continue)
                        } else {
                            stringResource(R.string.ob_start)
                        },
                        enabled = canContinue,
                        size = KnowlyControlSize.Large,
                        modifier = Modifier.testTag("ob_primary"),
                        onClick = {
                            if (step < 9) {
                                step += 1
                            } else {
                                onFinish(
                                    OnboardingAnswers(
                                        goal = goal,
                                        subjects = subjects.joinToString(","),
                                        level = level,
                                        dailyMinutes = minutes,
                                        examDate = examDate.trim(),
                                        preferredMode = mode,
                                        notificationsWanted = notifications,
                                    ),
                                )
                            }
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        KnowlyButton(
                            text = stringResource(R.string.ob_back),
                            onClick = { step -= 1 },
                            variant = KnowlyButtonVariant.Ghost,
                            size = KnowlyControlSize.Small,
                            fillWidth = false,
                            modifier = Modifier.testTag("ob_secondary"),
                        )
                        KnowlyButton(
                            text = stringResource(R.string.ob_skip),
                            onClick = onSkip,
                            variant = KnowlyButtonVariant.Ghost,
                            size = KnowlyControlSize.Small,
                            fillWidth = false,
                            modifier = Modifier.testTag("ob_skip"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentedProgress(step: Int, total: Int) {
    val palette = LocalKnowlyPalette.current
    val percent = step * 100 / total
    Column(modifier = Modifier.testTag("ob_progress")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.ob_step_of, step, total),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
            Text(
                stringResource(R.string.ob_percent_complete, percent),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription =
                        "Step $step of $total, $percent percent complete"
                },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(total) { index ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(
                            if (index < step) palette.primary else palette.border,
                        ),
                )
            }
        }
    }
}

/**
 * Question scaffold: curved hero band with the flame motif, centered
 * question + reassuring sub, then the options. Hero color rotates
 * through the block palette so each step feels like its own panel.
 */
@Composable
private fun Question(
    step: Int,
    title: String,
    body: String,
    content: @Composable () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val heroColors = listOf(
        palette.blockCoral, palette.blockGrape, palette.blockLemon,
        palette.blockMint, palette.blockSky, palette.blockPink,
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(
                RoundedCornerShape(
                    topStart = KnowlyRadius.Card,
                    topEnd = KnowlyRadius.Card,
                    bottomStart = 48.dp,
                    bottomEnd = 48.dp,
                ),
            )
            .background(heroColors[(step - 3).mod(heroColors.size)])
            .testTag("ob_hero"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // Concentric rings behind the motif, original pattern.
            val center = Offset(size.width / 2f, size.height * 0.62f)
            listOf(0.95f, 0.72f, 0.5f).forEach { scale ->
                drawCircle(
                    color = palette.surface.copy(alpha = 0.22f),
                    radius = size.width * 0.42f * scale,
                    center = center,
                    style = Stroke(width = 26f),
                )
            }
        }
        KnowlyIcon(icon = KnowlyIcons.Flame, size = 40.dp, tint = palette.ink)
    }
    Spacer(Modifier.height(KnowlySpacing.Md))
    Text(
        title,
        style = KnowlyTextStyles.SectionTitle,
        color = palette.foreground,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(KnowlySpacing.Xs))
    Text(
        body,
        style = KnowlyTextStyles.Description,
        color = palette.mutedForeground,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(KnowlySpacing.Md))
    content()
}

/**
 * Full-width pill option rows: unselected is a paper row with a
 * hairline, selected fills foreground with background text and a
 * check (ink-on-background would vanish in dark) — the
 * choice is readable at a glance, not a tint to squint at.
 */
@Composable
private fun OptionRows(
    options: List<Pair<String, String>>,
    selected: Set<String>,
    multi: Boolean,
    onToggle: (String) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = if (multi) Modifier else Modifier.selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
    ) {
        options.forEach { (value, label) ->
            key(value) {
                val isSelected = value in selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(if (isSelected) palette.foreground else palette.surface)
                        .border(
                            1.dp,
                            if (isSelected) palette.foreground else palette.border,
                            RoundedCornerShape(percent = 50),
                        )
                        // Canonical state semantics: multi rows are
                        // toggleable checkboxes, single rows
                        // selectable radios — one merge root with
                        // OnClick + state + role. The old clickable
                        // announced the role but never the chosen
                        // state (check-icon-only).
                        .then(
                            if (multi) {
                                Modifier.toggleable(
                                    value = isSelected,
                                    interactionSource = remember {
                                        MutableInteractionSource()
                                    },
                                    indication = ripple(
                                        color = palette.primary,
                                    ),
                                    role = Role.Checkbox,
                                    onValueChange = { onToggle(value) },
                                )
                            } else {
                                Modifier.selectable(
                                    selected = isSelected,
                                    interactionSource = remember {
                                        MutableInteractionSource()
                                    },
                                    indication = ripple(
                                        color = palette.primary,
                                    ),
                                    role = Role.RadioButton,
                                    onClick = { onToggle(value) },
                                )
                            },
                        )
                        .semantics { contentDescription = label }
                        .padding(
                            horizontal = KnowlySpacing.Lg,
                            vertical = KnowlySpacing.Sm,
                        )
                        .testTag("ob_option_$value"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = KnowlyTextStyles.Stem,
                        color = if (isSelected) palette.background else palette.foreground,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    // Slot always reserved: the centred label must not
                    // jump sideways when the check appears.
                    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                        if (isSelected) {
                            KnowlyIcon(
                                icon = KnowlyIcons.Check,
                                size = 20.dp,
                                tint = palette.background,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(
    goalLabel: String?,
    minutes: Int,
    modeLabel: String?,
    examDate: String,
) {
    val palette = LocalKnowlyPalette.current
    val any = stringResource(R.string.ob_summary_any)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(
                RoundedCornerShape(
                    topStart = KnowlyRadius.Card,
                    topEnd = KnowlyRadius.Card,
                    bottomStart = 48.dp,
                    bottomEnd = 48.dp,
                ),
            )
            .background(palette.blockLemon)
            .testTag("ob_hero"),
        contentAlignment = Alignment.Center,
    ) {
        KnowlyIcon(icon = KnowlyIcons.Flame, size = 40.dp, tint = palette.ink)
    }
    Spacer(Modifier.height(KnowlySpacing.Md))
    Text(
        stringResource(R.string.ob_summary_title),
        style = KnowlyTextStyles.SectionTitle,
        color = palette.foreground,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(KnowlySpacing.Md))
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        SummaryRow(
            icon = KnowlyIcons.Target,
            tile = palette.blockCoral,
            label = stringResource(R.string.ob_summary_goal_label),
            value = goalLabel ?: any,
        )
        SummaryRow(
            icon = KnowlyIcons.Clock,
            tile = palette.blockSky,
            label = stringResource(R.string.ob_summary_minutes_label),
            value = if (minutes > 0) {
                pluralStringResource(R.plurals.ob_summary_minutes_value, minutes, minutes)
            } else {
                any
            },
        )
        SummaryRow(
            icon = KnowlyIcons.BookOpen,
            tile = palette.blockMint,
            label = stringResource(R.string.ob_summary_mode_label),
            value = modeLabel ?: any,
        )
        if (examDate.isNotBlank()) {
            SummaryRow(
                icon = KnowlyIcons.Bell,
                tile = palette.blockPink,
                label = stringResource(R.string.ob_summary_exam_label),
                value = examDate,
            )
        }
    }
    Spacer(Modifier.height(KnowlySpacing.Md))
    Text(
        stringResource(R.string.ob_summary_editable),
        style = KnowlyTextStyles.Meta,
        color = palette.mutedForeground,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SummaryRow(icon: ImageVector, tile: Color, label: String, value: String) {
    val palette = LocalKnowlyPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(KnowlyRadius.Card))
            .background(palette.surface)
            .border(1.dp, palette.border, RoundedCornerShape(KnowlyRadius.Card))
            .padding(KnowlySpacing.Md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(tile),
            contentAlignment = Alignment.Center,
        ) {
            KnowlyIcon(icon = icon, size = 24.dp, tint = palette.ink)
        }
        Column {
            Text(
                label,
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
            Text(
                value,
                style = KnowlyTextStyles.CardTitle,
                color = palette.foreground,
            )
        }
    }
}

/**
 * Abstract book / flame / card art per intro panel, drawn large and
 * directly on the panel color with ink outlines (Paper & Ink) — no
 * boxed card, no copied artwork. Static canvas.
 */
@Composable
private fun IntroArt(step: Int, modifier: Modifier = Modifier) {
    val palette = LocalKnowlyPalette.current
    Box(modifier = modifier.testTag("ob_intro_art"), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val inkStroke = Stroke(width = 6f)
            // Dot grid.
            var x = 28f
            while (x < w) {
                var y = 28f
                while (y < h) {
                    drawCircle(
                        palette.ink.copy(alpha = 0.14f),
                        radius = 3f,
                        center = Offset(x, y),
                    )
                    y += 42f
                }
                x += 42f
            }
            // Sparkles: four-point stars.
            listOf(0.14f to 0.16f, 0.86f to 0.12f, 0.78f to 0.78f, 0.18f to 0.84f)
                .forEach { (fx, fy) ->
                    val cx = w * fx
                    val cy = h * fy
                    val r = 16f
                    val sparkle = Path().apply {
                        moveTo(cx, cy - r)
                        quadraticTo(cx, cy, cx + r, cy)
                        quadraticTo(cx, cy, cx, cy + r)
                        quadraticTo(cx, cy, cx - r, cy)
                        quadraticTo(cx, cy, cx, cy - r)
                        close()
                    }
                    drawPath(sparkle, palette.surface.copy(alpha = 0.9f))
                }
            when (step) {
                0 -> {
                    // Open book: two page shapes + spine, ink-outlined.
                    val left = Path().apply {
                        moveTo(w * 0.5f, h * 0.30f)
                        cubicTo(w * 0.36f, h * 0.20f, w * 0.20f, h * 0.22f, w * 0.10f, h * 0.27f)
                        lineTo(w * 0.10f, h * 0.74f)
                        cubicTo(w * 0.22f, h * 0.67f, w * 0.38f, h * 0.65f, w * 0.5f, h * 0.74f)
                        close()
                    }
                    val right = Path().apply {
                        moveTo(w * 0.5f, h * 0.30f)
                        cubicTo(w * 0.64f, h * 0.20f, w * 0.80f, h * 0.22f, w * 0.90f, h * 0.27f)
                        lineTo(w * 0.90f, h * 0.74f)
                        cubicTo(w * 0.78f, h * 0.67f, w * 0.62f, h * 0.65f, w * 0.5f, h * 0.74f)
                        close()
                    }
                    drawPath(left, palette.blockSky)
                    drawPath(left, palette.ink, style = inkStroke)
                    drawPath(right, palette.blockMint)
                    drawPath(right, palette.ink, style = inkStroke)
                }
                1 -> {
                    // Stacked review cards, ink-outlined.
                    listOf(
                        Triple(palette.blockPink, 0.20f, 0.16f),
                        Triple(palette.blockLemon, 0.14f, 0.32f),
                        Triple(palette.surface, 0.24f, 0.48f),
                    ).forEach { (color, fx, fy) ->
                        drawRoundRect(
                            color,
                            topLeft = Offset(w * fx, h * fy),
                            size = Size(w * 0.62f, h * 0.34f),
                            cornerRadius = CornerRadius(36f, 36f),
                        )
                        drawRoundRect(
                            palette.ink,
                            topLeft = Offset(w * fx, h * fy),
                            size = Size(w * 0.62f, h * 0.34f),
                            cornerRadius = CornerRadius(36f, 36f),
                            style = inkStroke,
                        )
                    }
                }
                else -> {
                    // Forge blocks, ink-outlined.
                    drawCircle(
                        palette.blockGrape,
                        radius = w * 0.22f,
                        center = Offset(w * 0.32f, h * 0.40f),
                    )
                    drawCircle(
                        palette.ink,
                        radius = w * 0.22f,
                        center = Offset(w * 0.32f, h * 0.40f),
                        style = inkStroke,
                    )
                    drawRoundRect(
                        palette.blockCoral,
                        topLeft = Offset(w * 0.52f, h * 0.20f),
                        size = Size(w * 0.36f, h * 0.36f),
                        cornerRadius = CornerRadius(32f, 32f),
                    )
                    drawRoundRect(
                        palette.ink,
                        topLeft = Offset(w * 0.52f, h * 0.20f),
                        size = Size(w * 0.36f, h * 0.36f),
                        cornerRadius = CornerRadius(32f, 32f),
                        style = inkStroke,
                    )
                    drawRoundRect(
                        palette.blockSky,
                        topLeft = Offset(w * 0.28f, h * 0.60f),
                        size = Size(w * 0.48f, h * 0.20f),
                        cornerRadius = CornerRadius(32f, 32f),
                    )
                    drawRoundRect(
                        palette.ink,
                        topLeft = Offset(w * 0.28f, h * 0.60f),
                        size = Size(w * 0.48f, h * 0.20f),
                        cornerRadius = CornerRadius(32f, 32f),
                        style = inkStroke,
                    )
                }
            }
        }
        if (step == 1) {
            KnowlyIcon(icon = KnowlyIcons.Flame, size = 88.dp, tint = palette.primary)
        }
    }
}
