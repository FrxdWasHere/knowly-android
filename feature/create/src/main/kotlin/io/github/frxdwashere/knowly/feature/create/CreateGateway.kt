package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.contracts.ValidationError
import io.github.frxdwashere.knowly.core.model.CheatSheetId
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.StructuredLibraryState
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * The slice's write/read port.
 *
 * There is no repository create/update API yet, so saving is real
 * persistence through the import pipeline the repository already
 * owns: serialize the draft to authored JSON, `previewImport`
 * (parse + validate, writes nothing), then confirm. Deck edits use
 * `confirmImportReplacing` so the deck keeps its id and study state
 * is preserved by question id; module/course/cheat-sheet drafts
 * carry their id in the JSON so a re-save replaces the same row.
 * A save is only reported successful when the repository outcome
 * says so — never optimistically.
 */

sealed interface SaveResult {
    data class Saved(val outcome: ImportOutcome) : SaveResult
    /** Draft-level validation failed; nothing was sent to import. */
    data class InvalidDraft(val issues: List<DraftIssue>) : SaveResult
    /** Repository validation refused the authored JSON. */
    data class InvalidImport(val errors: List<ValidationError>) : SaveResult
    /** Confirm ran but did not apply (stale preview, demo, ...). */
    data class Failed(val problems: List<String>, val stale: Boolean = false) : SaveResult
}

interface CreateGateway {
    suspend fun library(profile: AppProfile): LibraryState
    suspend fun structuredLibrary(profile: AppProfile): StructuredLibraryState

    suspend fun loadDeckDraft(profile: AppProfile, deckId: String): DeckDraft?
    suspend fun loadModuleDraft(profile: AppProfile, moduleId: String): ModuleDraft?
    suspend fun loadCourseDraft(profile: AppProfile, courseId: String): CourseDraft?
    suspend fun loadCheatSheetDraft(profile: AppProfile, sheetId: String): CheatSheetDraft?

    suspend fun saveDeck(profile: AppProfile, draft: DeckDraft): SaveResult
    suspend fun saveModule(profile: AppProfile, draft: ModuleDraft, nowMs: Long): SaveResult
    suspend fun saveCourse(profile: AppProfile, draft: CourseDraft, nowMs: Long): SaveResult
    suspend fun saveCheatSheet(
        profile: AppProfile,
        draft: CheatSheetDraft,
        nowMs: Long,
    ): SaveResult

    /** Forge import handoff: stage a preview the user reviews. */
    suspend fun previewForgeImport(
        profile: AppProfile,
        fileName: String,
        jsonText: String,
    ): ImportPreview

    suspend fun confirmForgeImport(
        previewId: String,
        replaceDeckId: String? = null,
    ): ImportOutcome

    suspend fun cancelForgeImport(previewId: String)

    /** Decks where every question is mastered (achievement input). */
    suspend fun masteredDeckCount(profile: AppProfile, library: LibraryState): Int
}

class RepositoryCreateGateway(
    private val repository: KnowlyRepository,
) : CreateGateway {

    override suspend fun library(profile: AppProfile): LibraryState =
        repository.observeLibrary(profile).first()

    override suspend fun structuredLibrary(
        profile: AppProfile,
    ): StructuredLibraryState = repository.structuredLibrary(profile)

    override suspend fun loadDeckDraft(
        profile: AppProfile,
        deckId: String,
    ): DeckDraft? {
        val deck = repository.deck(profile, deckId) ?: return null
        // Carry the learning path (and length preset) through the
        // edit: they live in the deck payload, not the domain model,
        // and the authored export is the read path that exposes them.
        var learningPathJson: String? = null
        var lengthPreset: String? = null
        repository.exportDeck(profile, deckId)?.let { payload ->
            val root = runCatching {
                Json.parseToJsonElement(payload.jsonText) as? JsonObject
            }.getOrNull()
            learningPathJson = root?.get("learningPath")?.toString()
            lengthPreset = (root?.get("lengthPreset") as?
                kotlinx.serialization.json.JsonPrimitive)
                ?.takeIf { it.isString }?.content
        }
        return deck.toDraft(learningPathJson, lengthPreset)
    }

    override suspend fun loadModuleDraft(
        profile: AppProfile,
        moduleId: String,
    ): ModuleDraft? =
        repository.studyModule(profile, ModuleId(moduleId))?.toDraft()

    override suspend fun loadCourseDraft(
        profile: AppProfile,
        courseId: String,
    ): CourseDraft? =
        repository.course(profile, CourseId(courseId))?.toDraft()

    override suspend fun loadCheatSheetDraft(
        profile: AppProfile,
        sheetId: String,
    ): CheatSheetDraft? =
        repository.cheatSheet(profile, CheatSheetId(sheetId))?.toDraft()

    override suspend fun saveDeck(
        profile: AppProfile,
        draft: DeckDraft,
    ): SaveResult {
        val issues = validateDeck(draft)
        if (issues.errors().isNotEmpty()) return SaveResult.InvalidDraft(issues)
        return importAuthored(
            profile = profile,
            kind = ArtifactKind.DECK,
            title = draft.title,
            json = draft.toAuthoredJson(),
            replaceDeckId = draft.existingDeckId,
        )
    }

    override suspend fun saveModule(
        profile: AppProfile,
        draft: ModuleDraft,
        nowMs: Long,
    ): SaveResult {
        val issues = validateModule(draft)
        if (issues.errors().isNotEmpty()) return SaveResult.InvalidDraft(issues)
        return importAuthored(
            profile, ArtifactKind.MODULE, draft.title,
            draft.toAuthoredJson(nowMs), replaceDeckId = null,
        )
    }

    override suspend fun saveCourse(
        profile: AppProfile,
        draft: CourseDraft,
        nowMs: Long,
    ): SaveResult {
        val issues = validateCourse(draft)
        if (issues.errors().isNotEmpty()) return SaveResult.InvalidDraft(issues)
        return importAuthored(
            profile, ArtifactKind.COURSE, draft.title,
            draft.toAuthoredJson(nowMs), replaceDeckId = null,
        )
    }

    override suspend fun saveCheatSheet(
        profile: AppProfile,
        draft: CheatSheetDraft,
        nowMs: Long,
    ): SaveResult {
        val issues = validateCheatSheet(draft)
        if (issues.errors().isNotEmpty()) return SaveResult.InvalidDraft(issues)
        return importAuthored(
            profile, ArtifactKind.CHEAT_SHEET, draft.title,
            draft.toAuthoredJson(nowMs), replaceDeckId = null,
        )
    }

    private suspend fun importAuthored(
        profile: AppProfile,
        kind: ArtifactKind,
        title: String,
        json: String,
        replaceDeckId: String?,
    ): SaveResult {
        if (profile == AppProfile.DEMO) {
            return SaveResult.Failed(
                listOf("The demo profile cannot save. Exit demo to create your own content."),
            )
        }
        val preview = repository.previewImport(
            profile, authoredFileName(kind, title), json,
        )
        if (!preview.canConfirm) {
            runCatching { repository.cancelImport(preview.id) }.getOrNull()
            return SaveResult.InvalidImport(preview.report.errors)
        }
        val outcome = if (replaceDeckId != null) {
            repository.confirmImportReplacing(preview.id, replaceDeckId)
        } else {
            repository.confirmImport(preview.id)
        }
        return if (outcome.success) {
            SaveResult.Saved(outcome)
        } else {
            SaveResult.Failed(outcome.problems, stale = outcome.stalePreview)
        }
    }

    override suspend fun previewForgeImport(
        profile: AppProfile,
        fileName: String,
        jsonText: String,
    ): ImportPreview = repository.previewImport(profile, fileName, jsonText)

    override suspend fun confirmForgeImport(
        previewId: String,
        replaceDeckId: String?,
    ): ImportOutcome =
        if (replaceDeckId != null) {
            repository.confirmImportReplacing(previewId, replaceDeckId)
        } else {
            repository.confirmImport(previewId)
        }

    override suspend fun cancelForgeImport(previewId: String) {
        repository.cancelImport(previewId)
    }

    override suspend fun masteredDeckCount(
        profile: AppProfile,
        library: LibraryState,
    ): Int {
        var mastered = 0
        for (summary in library.decks) {
            if (summary.cardCount == 0) continue
            val deck = repository.deck(profile, summary.id.value) ?: continue
            if (deck.questions.isNotEmpty() &&
                deck.masteredIds.size >= deck.questions.size
            ) {
                mastered++
            }
        }
        return mastered
    }
}
