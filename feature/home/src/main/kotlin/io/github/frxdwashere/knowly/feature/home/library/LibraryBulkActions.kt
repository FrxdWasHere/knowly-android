package io.github.frxdwashere.knowly.feature.home.library

import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckContentUpdate
import io.github.frxdwashere.knowly.data.library.DeckUpdateResult
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Bulk Library actions (web PR #97 parity), built only on real
 * [KnowlyRepository] APIs — no deck delete exists in the repository
 * contract, so there is deliberately no bulk delete here.
 *
 * Every action runs deck by deck and reports per-deck outcomes instead
 * of failing the whole batch on the first problem: [BulkResult.failed]
 * names the decks that did not change so the shell can say so honestly.
 * The demo profile is read-only in the repository, so bulk writes
 * against it simply land in [BulkResult.failed]; the UI additionally
 * hides selection mode in demo.
 */
data class BulkResult(
    val succeeded: List<String> = emptyList(),
    val failed: List<String> = emptyList(),
    /** Decks that needed no change (e.g. tag already present). */
    val skipped: List<String> = emptyList(),
) {
    val hasFailures: Boolean get() = failed.isNotEmpty()
}

/** Favourite/un-favourite every picked deck via `setDeckFavorite`. */
suspend fun bulkSetFavorite(
    repository: KnowlyRepository,
    profile: AppProfile,
    deckIds: List<String>,
    favorite: Boolean,
): BulkResult {
    val succeeded = mutableListOf<String>()
    val failed = mutableListOf<String>()
    for (deckId in deckIds.distinct()) {
        val ok = try {
            repository.setDeckFavorite(profile, deckId, favorite)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        if (ok) succeeded += deckId else failed += deckId
    }
    return BulkResult(succeeded = succeeded, failed = failed)
}

/**
 * Add [tag] to every picked deck. There is no tag-only repository API,
 * so this goes through `updateDeck` with the deck's own stored content
 * plus the new tag — `updateDeck` preserves colour, labels, favourite
 * and all study state by construction. Decks already carrying the tag
 * (any case) are skipped, not rewritten.
 */
suspend fun bulkAddTag(
    repository: KnowlyRepository,
    profile: AppProfile,
    deckIds: List<String>,
    tag: String,
): BulkResult {
    val normalized = normalizeBulkTag(tag)
        ?: return BulkResult(failed = deckIds.distinct())
    val succeeded = mutableListOf<String>()
    val failed = mutableListOf<String>()
    val skipped = mutableListOf<String>()
    for (deckId in deckIds.distinct()) {
        try {
            val deck = repository.deck(profile, deckId)
            when {
                deck == null -> failed += deckId
                deckHasTag(deck.tags, normalized) -> skipped += deckId
                else -> {
                    val result = repository.updateDeck(
                        profile,
                        deckId,
                        DeckContentUpdate(
                            title = deck.title,
                            subject = deck.subject,
                            description = deck.description,
                            tags = deck.tags + normalized,
                            isSTEM = deck.isSTEM,
                            needsEquations = deck.needsEquations,
                            needsGraphs = deck.needsGraphs,
                            questions = deck.questions,
                        ),
                    )
                    if (result is DeckUpdateResult.Updated) {
                        succeeded += deckId
                    } else {
                        failed += deckId
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed += deckId
        }
    }
    return BulkResult(succeeded = succeeded, failed = failed, skipped = skipped)
}

/**
 * Duplicate every picked deck. There is no duplicate repository API;
 * the real pipeline is strict single-deck export -> retitle -> the
 * normal preview/confirm import (transactional, recovery generation
 * kept, same-title decks kept side by side). The strict export shape
 * carries content and tags only, so a copy starts with fresh study
 * progress and no favourite — the UI copy says so before confirming.
 * Decks with no cards export as null and land in [BulkResult.failed].
 */
suspend fun bulkDuplicate(
    repository: KnowlyRepository,
    profile: AppProfile,
    deckIds: List<String>,
    copySuffix: String,
): BulkResult {
    val succeeded = mutableListOf<String>()
    val failed = mutableListOf<String>()
    for (deckId in deckIds.distinct()) {
        var previewId: String? = null
        try {
            val payload = repository.exportDeck(profile, deckId)
            val retitled = payload?.let { retitleDeckJson(it.jsonText, copySuffix) }
            if (payload == null || retitled == null) {
                failed += deckId
                continue
            }
            val preview = repository.previewImport(profile, payload.fileName, retitled)
            previewId = preview.id
            if (!preview.canConfirm) {
                repository.cancelImport(preview.id)
                previewId = null
                failed += deckId
                continue
            }
            val outcome = repository.confirmImport(preview.id)
            previewId = null
            if (outcome.success &&
                outcome.addedDecks + outcome.replacedDecks > 0
            ) {
                succeeded += deckId
            } else {
                failed += deckId
            }
        } catch (e: CancellationException) {
            // Best-effort: never leave a staged preview behind.
            previewId?.let { id ->
                try {
                    repository.cancelImport(id)
                } catch (ignored: Exception) {
                    // The preview registry is bounded; a stale stage is
                    // dropped on the next import/profile switch.
                }
            }
            throw e
        } catch (e: Exception) {
            previewId?.let { id ->
                runCatching { repository.cancelImport(id) }
            }
            failed += deckId
        }
    }
    return BulkResult(succeeded = succeeded, failed = failed)
}

/**
 * Retitle a strict deck-export JSON document by appending [copySuffix]
 * to its title. Null when the text is not a deck object with a title.
 */
internal fun retitleDeckJson(jsonText: String, copySuffix: String): String? {
    val root = try {
        Json.parseToJsonElement(jsonText).jsonObject
    } catch (e: Exception) {
        return null
    }
    val title = root["title"]?.let {
        runCatching { it.jsonPrimitive.content }.getOrNull()
    }?.takeIf { it.isNotBlank() } ?: return null
    val fields = LinkedHashMap(root)
    fields["title"] = JsonPrimitive(title + copySuffix)
    return JsonObject(fields).toString()
}

/** Payloads collected for a bulk export, plus decks that had none. */
data class BulkExportCollection(
    val payloads: List<ExportPayload> = emptyList(),
    val failedDeckIds: List<String> = emptyList(),
)

/**
 * Collect the strict single-deck export of every picked deck. A
 * combined multi-deck JSON file would not re-import (a top-level array
 * is a question pack in the import contract), so bulk export ships a
 * ZIP of the individual deck files instead — see [bulkExportZip].
 * Decks with no cards have no export payload and are reported failed.
 */
suspend fun collectBulkExport(
    repository: KnowlyRepository,
    profile: AppProfile,
    deckIds: List<String>,
): BulkExportCollection {
    val payloads = mutableListOf<ExportPayload>()
    val failed = mutableListOf<String>()
    for (deckId in deckIds.distinct()) {
        val payload = try {
            repository.exportDeck(profile, deckId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (payload == null) failed += deckId else payloads += payload
    }
    return BulkExportCollection(payloads = payloads, failedDeckIds = failed)
}

/** Suggested file name for the bulk-export ZIP. */
fun bulkExportFileName(deckCount: Int): String = "knowly-decks-$deckCount.zip"

/**
 * ZIP bytes holding one strict deck JSON per payload. Entry names come
 * from each payload's file name, de-duplicated with `-2`, `-3`, …
 * suffixes so two same-titled decks both survive. Entry timestamps are
 * pinned to the ZIP epoch so the same selection exports identically.
 */
fun bulkExportZip(payloads: List<ExportPayload>): ByteArray {
    val usedNames = HashSet<String>()
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        for (payload in payloads) {
            val entry = ZipEntry(uniqueEntryName(payload.fileName, usedNames))
            entry.time = ZIP_EPOCH_MS
            zip.putNextEntry(entry)
            zip.write(payload.jsonText.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }
    return bytes.toByteArray()
}

private fun uniqueEntryName(fileName: String, usedNames: MutableSet<String>): String {
    val safe = fileName.substringAfterLast('/').substringAfterLast('\\')
        .ifBlank { "deck.json" }
    if (usedNames.add(safe)) return safe
    val dot = safe.lastIndexOf('.')
    val base = if (dot > 0) safe.substring(0, dot) else safe
    val extension = if (dot > 0) safe.substring(dot) else ""
    var counter = 2
    while (true) {
        val candidate = "$base-$counter$extension"
        if (usedNames.add(candidate)) return candidate
        counter++
    }
}

/** 1980-01-01T00:00:00Z, the earliest representable ZIP timestamp. */
private const val ZIP_EPOCH_MS: Long = 315_532_800_000L
