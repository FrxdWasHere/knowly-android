package io.github.frxdwashere.knowly.data.library.mapping

/**
 * Blob-promotion overlay registry.
 *
 * Every web AppState field is classified exactly once:
 * - [FieldClass.MODELLED]: stored in Room tables; backup export overlays
 *   the modelled rows and must ignore any `state:<field>` opaque blob
 *   (a stale blob resurrecting over newer modelled state is the parity
 *   trap this registry exists to prevent);
 * - [FieldClass.OPAQUE]: not modelled yet; round-trips as a
 *   `state:<field>` blob verbatim;
 * - [FieldClass.DEVICE_LOCAL]: never in backup state (Potato/theme live
 *   in device settings; listed so the classification is complete).
 *
 * Promoting a field means: add its tables, move it to MODELLED here,
 * teach import to stage rows instead of a blob, and teach export to
 * overlay rows — in the same change. The registry test fails on any
 * unclassified or double-classified AppState field.
 */
object BlobPromotionRegistry {

    enum class FieldClass { MODELLED, OPAQUE, DEVICE_LOCAL }

    /** Web AppState fields (types.ts `AppState`, v10). */
    val appStateFields: List<String> = listOf(
        "version",
        "onboardingComplete",
        "decks",
        "courses",
        "courseProgress",
        "modules",
        "moduleProgress",
        "cheatSheets",
        "settings",
        "progress",
        "history",
        "leagueXpByWeek",
        "results",
        "savedQuizSessions",
        "templates",
        "journal",
        "timetable",
        "labels",
        "papers",
        "readingHighlights",
        "exams",
        "examAttempts",
    )

    val classification: Map<String, FieldClass> = mapOf(
        // Modelled since 0.1.
        "version" to FieldClass.MODELLED,
        "decks" to FieldClass.MODELLED,
        "settings" to FieldClass.MODELLED,
        "progress" to FieldClass.MODELLED,
        "history" to FieldClass.MODELLED,
        // Promoted in schema v3 (Read layer).
        "courses" to FieldClass.MODELLED,
        "courseProgress" to FieldClass.MODELLED,
        "modules" to FieldClass.MODELLED,
        "moduleProgress" to FieldClass.MODELLED,
        "cheatSheets" to FieldClass.MODELLED,
        // Promoted with backup/sync carriage (web state v10,
        // PR #94/#95): Proper Exam papers + attempts are modelled
        // rows; a stale state:exams blob must never resurrect.
        "exams" to FieldClass.MODELLED,
        "examAttempts" to FieldClass.MODELLED,
        // Still opaque preservation.
        "onboardingComplete" to FieldClass.OPAQUE,
        "leagueXpByWeek" to FieldClass.OPAQUE,
        "results" to FieldClass.OPAQUE,
        "savedQuizSessions" to FieldClass.OPAQUE,
        "templates" to FieldClass.OPAQUE,
        "journal" to FieldClass.OPAQUE,
        "timetable" to FieldClass.OPAQUE,
        "labels" to FieldClass.OPAQUE,
        "papers" to FieldClass.OPAQUE,
        "readingHighlights" to FieldClass.OPAQUE,
    )

    /**
     * Fields modelled outside the generations by backup
     * participants (Wave 3): `journal` (+ settings.dailyGoal) by the
     * productivity participant, notebooks by the `notes` envelope
     * participant. They stay OPAQUE here because the participant may
     * be unregistered, in which case the blob is the preservation
     * fallback. Once a participant has supplied/restored a section,
     * its `meta:*-promoted` marker (backup/BackupSections.kt) is
     * staged and export must ignore the blob even if the participant
     * later disappears — otherwise a deleted journal/notebook would
     * resurrect from the stale blob.
     */
    val participantFields: Set<String> = setOf("journal")

    /** Structured fields promoted in v3; export overlays rows for these. */
    val structuredFields: Set<String> = setOf(
        "courses", "courseProgress", "modules", "moduleProgress", "cheatSheets",
    )

    /** Proper Exam fields modelled outside the generations (v6 tables). */
    val examFields: Set<String> = setOf("exams", "examAttempts")

    /**
     * Opaque-blob key recording that structured promotion has run for a
     * generation. Once present, the promoted `state:*` blobs are deleted
     * and export must never fall back to them — even when the modelled
     * tables are empty because the user deleted everything.
     */
    const val PROMOTED_MARKER_KEY: String = "meta:structured-promoted"

    fun isModelled(field: String): Boolean =
        classification[field] == FieldClass.MODELLED

    /** Blob keys that must not be staged for [field] once modelled. */
    fun blobKeyFor(field: String): String = "state:$field"

    /**
     * Export overlay decision for one AppState field: modelled fields
     * always win over blobs. [hasModelledValue] distinguishes "rows
     * exist (possibly empty after deletes)" from a legacy generation
     * that was never promoted, where the blob is the only copy and must
     * still be emitted rather than lost.
     */
    fun shouldEmitBlob(field: String, hasModelledValue: Boolean): Boolean =
        !hasModelledValue ||
            (!isModelled(field) && field !in participantFields)
}
