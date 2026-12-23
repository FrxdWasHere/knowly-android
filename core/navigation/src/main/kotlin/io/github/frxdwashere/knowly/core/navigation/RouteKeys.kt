package io.github.frxdwashere.knowly.core.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Typed route keys. Cross-feature movement goes through these keys; features
 * never depend on each other. Every key here has a working destination —
 * no placeholder tabs (Phase 0 ruling).
 *
 * The four bottom-navigation roots are [HomeKey], [ReviewKey], [LibraryKey]
 * and [MoreKey]. [DeckDetailKey] and [StudyKey] are pushed on top of a root.
 */
@Serializable
data object HomeKey : NavKey

@Serializable
data object ReviewKey : NavKey

@Serializable
data object LibraryKey : NavKey

@Serializable
data object MoreKey : NavKey

/** A single deck's detail surface. [deckId] is an opaque wire id. */
@Serializable
data class DeckDetailKey(val deckId: String) : NavKey

/**
 * A study session. [deckId] is an opaque wire id, or [MIXED_DECK_ID] for a
 * mixed Daily Review session across every available deck.
 */
@Serializable
data class StudyKey(val deckId: String, val mode: String = "study") : NavKey

/** Import / export surface (file picker, staged preview, share/storage). */
@Serializable
data object ImportExportKey : NavKey

/** Reserved [StudyKey.deckId] value meaning "all decks, mixed". */
const val MIXED_DECK_ID: String = "mixed"

/** Wave 2 destinations. Reader keys live in :feature:reader. */
/**
 * Create / Forge. With [forgeKind] set (an ArtifactKind name, e.g.
 * "EXAM") the route opens straight in Prompt Forge prefilled:
 * topic/subject from the source course/module/deck and that source
 * preselected in the source picker ([forgeSourceKey] is a
 * ForgeSourceOption key, "COURSE:<id>" / "MODULE:<id>").
 */
@Serializable
data class CreateKey(
    val forgeKind: String = "",
    val forgeTopic: String = "",
    val forgeSubject: String = "",
    val forgeSourceKey: String = "",
) : NavKey

/** Study-systems hub/surface; [surface] is a StudySurface name or "HUB". */
@Serializable
data class StudySystemsKey(val surface: String = "HUB") : NavKey

@Serializable
data object NotebooksKey : NavKey

@Serializable
data class NotebookEditorKey(val notebookId: String) : NavKey

/** Print studio; [kind] deck|module|course|cheat-sheet|exam, [id] may be empty for picker. */
@Serializable
data class PrintKey(val kind: String = "picker", val id: String = "") : NavKey

@Serializable
data object AccountKey : NavKey

@Serializable
data object SocialKey : NavKey

/** Bookmarks & Notes hub (web `/bookmarks`). */
@Serializable
data object BookmarksKey : NavKey

/** Weekly class timetable (web `/timetable`). */
@Serializable
data object TimetableKey : NavKey

/** Binder labels manager (web `/labels`). */
@Serializable
data object LabelsKey : NavKey

/** Past-paper shelf (web `/papers`). */
@Serializable
data object PapersKey : NavKey

/** Proper Exams list (web `/exams`). */
@Serializable
data object ExamsKey : NavKey

/** One Proper Exam paper sitting (web `/exams/$examId`). */
@Serializable
data class ExamPaperKey(val examId: String) : NavKey

/**
 * Ephemeral exam-grade practice sitting for preserved questions of
 * one container (deck|lesson|module|assessment). Graded in place;
 * no stored paper or attempt is created.
 */
@Serializable
data class ExamPracticeKey(
    val container: String,
    val containerId: String,
    val title: String = "",
) : NavKey
