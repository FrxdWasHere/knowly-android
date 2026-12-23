package io.github.frxdwashere.knowly.feature.reader

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.KnowlyRepository

/**
 * Reader entry points for the shell.
 *
 * Two integration shapes (coordinator's choice):
 * 1. [ReaderRoot] — one destination (e.g. [ReaderLibraryKey]) with a
 *    self-contained internal stack. [onExit] fires when back is pressed
 *    at the library root.
 * 2. [ReaderEntry] — one NavDisplay entry per reader key; the shell
 *    pushes `destination.toNavKey()` from [ReaderCallbacks.onNavigate].
 */

@Composable
fun ReaderRoot(
    repository: KnowlyRepository,
    profile: AppProfile,
    modifier: Modifier = Modifier,
    onExit: () -> Unit = {},
    onOpenDeck: (String) -> Unit = {},
    onShareExport: ((ExportPayload) -> Unit)? = null,
    onBuildExam: (String, String, String, String) -> Unit =
        { _, _, _, _ -> },
    onForgeExam: (String, String, String, String) -> Unit =
        { _, _, _, _ -> },
    onManageLabels: () -> Unit = {},
    initialDestination: ReaderDestination = ReaderDestination.Library,
) {
    val stack = remember(profile) {
        mutableStateListOf<ReaderDestination>().apply {
            if (initialDestination != ReaderDestination.Library) {
                add(ReaderDestination.Library)
            }
            add(initialDestination)
        }
    }
    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else onExit()
    }
    BackHandler(enabled = stack.size > 1) { pop() }
    val callbacks = ReaderCallbacks(
        onBack = ::pop,
        onNavigate = { destination ->
            if (stack.lastOrNull() != destination) stack.add(destination)
        },
        onOpenDeck = onOpenDeck,
        onShareExport = onShareExport,
        onBuildExam = onBuildExam,
        onForgeExam = onForgeExam,
        onManageLabels = onManageLabels,
    )
    ReaderDestinationScreen(
        destination = stack.last(),
        repository = repository,
        profile = profile,
        callbacks = callbacks,
        modifier = modifier,
        libraryShowBack = stack.size > 1,
    )
}

/** Render one reader nav key; unknown keys render nothing. */
@Composable
fun ReaderEntry(
    key: NavKey,
    repository: KnowlyRepository,
    profile: AppProfile,
    callbacks: ReaderCallbacks,
    modifier: Modifier = Modifier,
) {
    val destination = when (key) {
        ReaderLibraryKey -> ReaderDestination.Library
        is ReaderCourseKey -> ReaderDestination.CourseDetail(key.courseId)
        is ReaderLessonKey -> ReaderDestination.Lesson(
            key.courseId, key.lessonId, key.focusBlockId,
        )
        is ReaderModuleKey -> ReaderDestination.Module(
            key.moduleId, key.focusBlockId,
        )
        is ReaderCheatSheetKey -> ReaderDestination.CheatSheet(key.sheetId)
        is ReaderAssessmentKey -> ReaderDestination.Assessment(
            key.courseId, key.assessmentId,
        )
        else -> return
    }
    ReaderDestinationScreen(
        destination = destination,
        repository = repository,
        profile = profile,
        callbacks = callbacks,
        modifier = modifier,
        libraryShowBack = true,
    )
}

@Composable
fun ReaderDestinationScreen(
    destination: ReaderDestination,
    repository: KnowlyRepository,
    profile: AppProfile,
    callbacks: ReaderCallbacks,
    modifier: Modifier = Modifier,
    libraryShowBack: Boolean = false,
) {
    when (destination) {
        ReaderDestination.Library -> ReaderLibraryScreen(
            repository = repository,
            profile = profile,
            callbacks = callbacks,
            modifier = modifier,
            showBack = libraryShowBack,
        )
        is ReaderDestination.CourseDetail -> CourseDetailScreen(
            repository = repository,
            profile = profile,
            courseId = destination.courseId,
            callbacks = callbacks,
            modifier = modifier,
        )
        is ReaderDestination.Lesson -> LessonReaderScreen(
            repository = repository,
            profile = profile,
            courseId = destination.courseId,
            lessonId = destination.lessonId,
            callbacks = callbacks,
            modifier = modifier,
            focusBlockId = destination.focusBlockId,
        )
        is ReaderDestination.Module -> ModuleReaderScreen(
            repository = repository,
            profile = profile,
            moduleId = destination.moduleId,
            callbacks = callbacks,
            modifier = modifier,
            focusBlockId = destination.focusBlockId,
        )
        is ReaderDestination.CheatSheet -> CheatSheetScreen(
            repository = repository,
            profile = profile,
            sheetId = destination.sheetId,
            callbacks = callbacks,
            modifier = modifier,
        )
        is ReaderDestination.Assessment -> AssessmentScreen(
            repository = repository,
            profile = profile,
            courseId = destination.courseId,
            assessmentId = destination.assessmentId,
            callbacks = callbacks,
            modifier = modifier,
        )
    }
}
