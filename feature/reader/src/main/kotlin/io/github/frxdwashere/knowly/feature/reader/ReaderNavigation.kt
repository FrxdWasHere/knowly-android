package io.github.frxdwashere.knowly.feature.reader

import android.content.Context
import android.content.Intent
import androidx.navigation3.runtime.NavKey
import io.github.frxdwashere.knowly.data.library.ExportPayload
import kotlinx.serialization.Serializable

/**
 * Reader navigation keys (real Navigation3 [NavKey]s) and the host
 * callbacks the shell wires up.
 *
 * Integration (coordinator): add `:feature:reader` to settings and the
 * app dependencies, then either
 *  - push [ReaderLibraryKey] and render [ReaderRoot] (self-contained
 *    stack: library → detail → reader → assessment), or
 *  - register one entry per key below and render [ReaderEntry], pushing
 *    the next key from [ReaderCallbacks.onNavigate].
 * Deck opening (activity blocks, linked decks) and export sharing are
 * host hooks: the reader never depends on feature:home.
 */

@Serializable
data object ReaderLibraryKey : NavKey

@Serializable
data class ReaderCourseKey(val courseId: String) : NavKey

@Serializable
data class ReaderLessonKey(
    val courseId: String,
    val lessonId: String,
    val focusBlockId: String? = null,
) : NavKey

@Serializable
data class ReaderModuleKey(
    val moduleId: String,
    val focusBlockId: String? = null,
) : NavKey

@Serializable
data class ReaderCheatSheetKey(val sheetId: String) : NavKey

@Serializable
data class ReaderAssessmentKey(
    val courseId: String,
    val assessmentId: String,
) : NavKey

/** Map a pure [ReaderDestination] to its nav key. */
fun ReaderDestination.toNavKey(): NavKey = when (this) {
    ReaderDestination.Library -> ReaderLibraryKey
    is ReaderDestination.CourseDetail -> ReaderCourseKey(courseId)
    is ReaderDestination.Lesson ->
        ReaderLessonKey(courseId, lessonId, focusBlockId)
    is ReaderDestination.Module -> ReaderModuleKey(moduleId, focusBlockId)
    is ReaderDestination.CheatSheet -> ReaderCheatSheetKey(sheetId)
    is ReaderDestination.Assessment ->
        ReaderAssessmentKey(courseId, assessmentId)
}

/**
 * Host hooks. [onNavigate] pushes the next reader destination,
 * [onOpenDeck] leaves the reader for a deck (activity/linked decks),
 * [onShareExport] receives a finished export payload; when it is null
 * the reader shares through the system share sheet itself.
 */
data class ReaderCallbacks(
    val onBack: () -> Unit,
    val onNavigate: (ReaderDestination) -> Unit,
    val onOpenDeck: (deckId: String) -> Unit = {},
    val onShareExport: ((ExportPayload) -> Unit)? = null,
    /**
     * Course/module Exam buttons (web): build a Proper Exam from
     * this course/module's questions and sit it, or open Prompt
     * Forge prefilled to generate one from it. Kind is
     * "course" | "module".
     */
    val onBuildExam: (
        kind: String,
        id: String,
        title: String,
        subject: String,
    ) -> Unit = { _, _, _, _ -> },
    val onForgeExam: (
        kind: String,
        id: String,
        title: String,
        subject: String,
    ) -> Unit = { _, _, _, _ -> },
    /** Label picker "Manage labels" leaves for the manager. */
    val onManageLabels: () -> Unit = {},
)

/** Default export sharing: system share sheet with the JSON payload. */
fun shareExportPayload(context: Context, payload: ExportPayload) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/json"
        putExtra(Intent.EXTRA_TITLE, payload.fileName)
        putExtra(Intent.EXTRA_SUBJECT, payload.fileName)
        putExtra(Intent.EXTRA_TEXT, payload.jsonText)
    }
    context.startActivity(Intent.createChooser(intent, payload.fileName))
}
