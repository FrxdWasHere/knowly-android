package io.github.frxdwashere.knowly

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.data.library.DeviceSettings

/**
 * First-run onboarding: three full-bleed intro panels (coral / grape /
 * paper, abstract book-flame-card pattern drawn in Canvas — no copied
 * artwork, no animation, so Potato/reduced-motion are inherent), then a
 * six-step personalization questionnaire with segmented coral progress,
 * then a plan summary. Everything is skippable; answers are stored
 * device-locally and editable later from Settings.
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
    var step by remember { mutableStateOf(0) } // 0-2 intro, 3-8 questionnaire, 9 summary
    var goal by remember { mutableStateOf(initial.studyGoal) }
    var subjects by remember { mutableStateOf(initial.subjects.split(",").filter { it.isNotBlank() }.toSet()) }
    var level by remember { mutableStateOf(initial.studyLevel) }
    var minutes by remember { mutableStateOf(initial.dailyMinutes) }
    var examDate by remember { mutableStateOf(initial.examDate) }
    var mode by remember { mutableStateOf(initial.preferredMode) }
    var notifications by remember { mutableStateOf(initial.notificationsWanted) }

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
            // Content scrolls in the space above the pinned footer, so
            // Skip/Next stay in the thumb zone on tall phones instead
            // of stranding dead space below them, and small screens /
            // large fonts can still reach every option.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
            if (step in 3..8) {
                SegmentedProgress(step = step - 2, total = 6)
                Spacer(Modifier.height(KnowlySpacing.Md))
            }
            when (step) {
                0, 1, 2 -> {
                    IntroArt(step = step)
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                    Text(introTitles[step], style = KnowlyTextStyles.PageTitle, color = palette.ink)
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    Text(introBodies[step], style = KnowlyTextStyles.Description, color = palette.ink)
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(3) { index ->
                            Box(
                                Modifier
                                    .size(if (index == step) 10.dp else 7.dp)
                                    .clip(CircleShape)
                                    .background(if (index == step) palette.ink else palette.ink.copy(alpha = 0.35f)),
                            )
                        }
                    }
                }
                3 -> Question(
                    title = stringResource(R.string.ob_goal_title),
                    body = stringResource(R.string.ob_goal_body),
                ) {
                    PillOptions(
                        options = listOf(
                            "exams" to stringResource(R.string.ob_goal_exams),
                            "daily" to stringResource(R.string.ob_goal_daily),
                            "courses" to stringResource(R.string.ob_goal_courses),
                            "creating" to stringResource(R.string.ob_goal_creating),
                            "focus" to stringResource(R.string.ob_goal_focus),
                        ),
                        selected = setOf(goal),
                        onToggle = { goal = it },
                    )
                }
                4 -> Question(
                    title = stringResource(R.string.ob_subjects_title),
                    body = stringResource(R.string.ob_subjects_body),
                ) {
                    PillOptions(
                        options = listOf(
                            "math" to stringResource(R.string.ob_subject_math),
                            "science" to stringResource(R.string.ob_subject_science),
                            "english" to stringResource(R.string.ob_subject_english),
                            "filipino" to stringResource(R.string.ob_subject_filipino),
                            "history" to stringResource(R.string.ob_subject_history),
                            "other" to stringResource(R.string.ob_subject_other),
                        ),
                        selected = subjects,
                        onToggle = { subjects = if (it in subjects) subjects - it else subjects + it },
                    )
                }
                5 -> Question(
                    title = stringResource(R.string.ob_level_title),
                    body = stringResource(R.string.ob_level_body),
                ) {
                    PillOptions(
                        options = listOf(
                            "beginner" to stringResource(R.string.ob_level_beginner),
                            "some" to stringResource(R.string.ob_level_some),
                            "confident" to stringResource(R.string.ob_level_confident),
                            "advanced" to stringResource(R.string.ob_level_advanced),
                        ),
                        selected = setOf(level),
                        onToggle = { level = it },
                    )
                }
                6 -> Question(
                    title = stringResource(R.string.ob_minutes_title),
                    body = stringResource(R.string.ob_minutes_body),
                ) {
                    PillOptions(
                        options = listOf(5, 10, 15, 30, 60).map {
                            it.toString() to stringResource(R.string.ob_minutes_value, it)
                        },
                        selected = setOf(minutes.toString()),
                        onToggle = { minutes = it.toInt() },
                    )
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    KnowlyTextField(
                        value = examDate,
                        onValueChange = { examDate = it },
                        label = stringResource(R.string.ob_exam_date),
                        placeholder = stringResource(R.string.ob_exam_date_hint),
                        modifier = Modifier.fillMaxWidth().testTag("ob_exam_date"),
                    )
                }
                7 -> Question(
                    title = stringResource(R.string.ob_mode_title),
                    body = stringResource(R.string.ob_mode_body),
                ) {
                    PillOptions(
                        options = listOf(
                            "review" to stringResource(R.string.ob_mode_review),
                            "courses" to stringResource(R.string.ob_mode_courses),
                            "create" to stringResource(R.string.ob_mode_create),
                            "focus" to stringResource(R.string.ob_mode_focus),
                        ),
                        selected = setOf(mode),
                        onToggle = { mode = it },
                    )
                }
                8 -> Question(
                    title = stringResource(R.string.ob_last_title),
                    body = stringResource(R.string.ob_last_body),
                ) {
                    PillOptions(
                        options = listOf(
                            "yes" to stringResource(R.string.ob_notifications_yes),
                            "no" to stringResource(R.string.ob_notifications_no),
                        ),
                        selected = setOf(if (notifications) "yes" else "no"),
                        onToggle = { notifications = it == "yes" },
                    )
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    Text(
                        stringResource(R.string.ob_notifications_note),
                        style = KnowlyTextStyles.Meta,
                        color = palette.mutedForeground,
                    )
                }
                else -> {
                    KnowlyIcon(icon = KnowlyIcons.Flame, size = 56.dp, tint = palette.primary)
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    Text(stringResource(R.string.ob_summary_title), style = KnowlyTextStyles.PageTitle, color = palette.foreground)
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    Text(
                        stringResource(
                            R.string.ob_summary_body,
                            goal.ifBlank { stringResource(R.string.ob_summary_any) },
                            if (minutes > 0) minutes.toString() else stringResource(R.string.ob_summary_any),
                            mode.ifBlank { stringResource(R.string.ob_summary_any) },
                        ),
                        style = KnowlyTextStyles.Description,
                        color = palette.mutedForeground,
                    )
                    if (examDate.isNotBlank()) {
                        Spacer(Modifier.height(KnowlySpacing.Sm))
                        Text(
                            stringResource(R.string.ob_summary_exam, examDate),
                            style = KnowlyTextStyles.Description,
                            color = palette.mutedForeground,
                        )
                    }
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    Text(
                        stringResource(R.string.ob_summary_editable),
                        style = KnowlyTextStyles.Meta,
                        color = palette.mutedForeground,
                    )
                }
            }
            }
            Spacer(Modifier.height(KnowlySpacing.Md))
            Row(
                modifier = Modifier.fillMaxWidth().testTag("ob_footer"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KnowlySecondaryButton(
                    text = if (step in 3..9) stringResource(R.string.ob_back) else stringResource(R.string.ob_skip),
                    onClick = { if (step in 3..9) step -= 1 else onSkip() },
                    modifier = Modifier.weight(1f).testTag("ob_secondary"),
                )
                Spacer(Modifier.size(KnowlySpacing.Sm))
                KnowlyPrimaryButton(
                    text = when {
                        step < 3 -> stringResource(R.string.ob_next)
                        step < 9 -> stringResource(R.string.ob_continue)
                        else -> stringResource(R.string.ob_start)
                    },
                    modifier = Modifier.weight(1f).testTag("ob_primary"),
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
            }
            if (step in 3..9) {
                Spacer(Modifier.height(KnowlySpacing.Sm))
                KnowlySecondaryButton(
                    text = stringResource(R.string.ob_skip),
                    onClick = onSkip,
                    modifier = Modifier.testTag("ob_skip"),
                )
            }
        }
    }
}

@Composable
private fun SegmentedProgress(step: Int, total: Int) {
    val palette = LocalKnowlyPalette.current
    val percent = step * 100 / total
    Column {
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
                .semantics { contentDescription = "Step $step of $total, $percent percent complete" },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(total) { index ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(if (index < step) palette.primary else palette.border),
                )
            }
        }
    }
}

@Composable
private fun Question(title: String, body: String, content: @Composable () -> Unit) {
    val palette = LocalKnowlyPalette.current
    // Warm hero band: coral wash with the flame motif, original pattern.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(palette.blockCoral),
        contentAlignment = Alignment.Center,
    ) {
        KnowlyIcon(icon = KnowlyIcons.Flame, size = 52.dp, tint = palette.ink)
    }
    Spacer(Modifier.height(KnowlySpacing.Md))
    Text(title, style = KnowlyTextStyles.SectionTitle, color = palette.foreground)
    Spacer(Modifier.height(KnowlySpacing.Xs))
    Text(body, style = KnowlyTextStyles.Description, color = palette.mutedForeground)
    Spacer(Modifier.height(KnowlySpacing.Md))
    content()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PillOptions(
    options: List<Pair<String, String>>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        options.forEach { (value, label) ->
            KnowlyChip(
                text = label,
                selected = value in selected,
                onClick = { onToggle(value) },
            )
        }
    }
}

/** Abstract book / flame / card pattern per intro panel. Static canvas. */
@Composable
private fun IntroArt(step: Int) {
    val palette = LocalKnowlyPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(228.dp)
            .clip(RoundedCornerShape(24.dp))
            .border(2.dp, palette.ink, RoundedCornerShape(24.dp))
            .background(palette.surface),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Dot grid.
            var x = 28f
            while (x < w) {
                var y = 28f
                while (y < h) {
                    drawCircle(palette.ink.copy(alpha = 0.14f), radius = 3f, center = Offset(x, y))
                    y += 42f
                }
                x += 42f
            }
            when (step) {
                0 -> {
                    // Open book: two page shapes + spine.
                    val left = Path().apply {
                        moveTo(w * 0.5f, h * 0.32f)
                        cubicTo(w * 0.36f, h * 0.24f, w * 0.22f, h * 0.26f, w * 0.14f, h * 0.3f)
                        lineTo(w * 0.14f, h * 0.72f)
                        cubicTo(w * 0.24f, h * 0.66f, w * 0.38f, h * 0.64f, w * 0.5f, h * 0.72f)
                        close()
                    }
                    val right = Path().apply {
                        moveTo(w * 0.5f, h * 0.32f)
                        cubicTo(w * 0.64f, h * 0.24f, w * 0.78f, h * 0.26f, w * 0.86f, h * 0.3f)
                        lineTo(w * 0.86f, h * 0.72f)
                        cubicTo(w * 0.76f, h * 0.66f, w * 0.62f, h * 0.64f, w * 0.5f, h * 0.72f)
                        close()
                    }
                    drawPath(left, palette.blockSky)
                    drawPath(right, palette.blockMint)
                }
                1 -> {
                    // Stacked review cards.
                    drawRoundRect(
                        palette.blockPink,
                        topLeft = Offset(w * 0.2f, h * 0.2f),
                        size = Size(w * 0.6f, h * 0.34f),
                        cornerRadius = CornerRadius(28f, 28f),
                    )
                    drawRoundRect(
                        palette.blockLemon,
                        topLeft = Offset(w * 0.16f, h * 0.34f),
                        size = Size(w * 0.6f, h * 0.34f),
                        cornerRadius = CornerRadius(28f, 28f),
                    )
                    drawRoundRect(
                        palette.surface,
                        topLeft = Offset(w * 0.24f, h * 0.48f),
                        size = Size(w * 0.6f, h * 0.34f),
                        cornerRadius = CornerRadius(28f, 28f),
                    )
                }
                else -> {
                    // Forge blocks.
                    drawCircle(palette.blockGrape, radius = w * 0.2f, center = Offset(w * 0.34f, h * 0.42f))
                    drawRoundRect(
                        palette.blockCoral,
                        topLeft = Offset(w * 0.5f, h * 0.24f),
                        size = Size(w * 0.34f, h * 0.34f),
                        cornerRadius = CornerRadius(24f, 24f),
                    )
                    drawRoundRect(
                        palette.blockSky,
                        topLeft = Offset(w * 0.3f, h * 0.58f),
                        size = Size(w * 0.44f, h * 0.2f),
                        cornerRadius = CornerRadius(24f, 24f),
                    )
                }
            }
        }
        if (step == 1) {
            KnowlyIcon(icon = KnowlyIcons.Flame, size = 72.dp, tint = palette.primary)
        }
    }
}
