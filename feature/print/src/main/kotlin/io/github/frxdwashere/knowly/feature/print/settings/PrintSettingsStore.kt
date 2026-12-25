package io.github.frxdwashere.knowly.feature.print.settings

import io.github.frxdwashere.knowly.core.model.QuestionSurface
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.feature.print.model.CustomPaperSize
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSelectionMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSheetLayout
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSubset
import io.github.frxdwashere.knowly.feature.print.model.HeaderAlign
import io.github.frxdwashere.knowly.feature.print.model.NumberStyle
import io.github.frxdwashere.knowly.feature.print.model.OptionCase
import io.github.frxdwashere.knowly.feature.print.model.PaperBreaks
import io.github.frxdwashere.knowly.feature.print.model.PaperFontScale
import io.github.frxdwashere.knowly.feature.print.model.PaperFooterStyle
import io.github.frxdwashere.knowly.feature.print.model.PaperOrientation
import io.github.frxdwashere.knowly.feature.print.model.PaperSizeId
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PdfExportMode
import io.github.frxdwashere.knowly.feature.print.model.PrintDocPalettes
import io.github.frxdwashere.knowly.feature.print.model.PrintDocThemes
import io.github.frxdwashere.knowly.feature.print.model.PrintMarginsMm
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintStyle
import java.io.File
import java.util.Properties

/**
 * Shared print base settings (#96): the paper/typography/layout
 * choices a learner makes once apply to every print document (deck,
 * module, course, cheat sheet, exam, notebook) instead of resetting
 * per visit. Persisted device-locally only — never exported, synced,
 * or part of a backup, matching device-settings handling elsewhere.
 *
 * Decoding is tolerant by design: unknown keys are ignored, unknown
 * enum names and out-of-range numbers fall back/clamp per field, so
 * a file written by a newer build (or hand-edited) degrades to sane
 * settings instead of breaking the print studio.
 */
interface PrintSettingsStore {
    /** Stored base settings, or null when none were ever saved. */
    fun load(): PrintOptions?

    fun save(options: PrintOptions)

    /** Forget stored settings; next visit starts from defaults. */
    fun clear()
}

/** In-memory store for tests/previews; same semantics, no disk. */
class InMemoryPrintSettingsStore(
    initial: PrintOptions? = null,
) : PrintSettingsStore {
    private var stored: PrintOptions? = initial

    override fun load(): PrintOptions? = stored

    override fun save(options: PrintOptions) {
        stored = options
    }

    override fun clear() {
        stored = null
    }
}

/**
 * File-backed store (one small properties file). Writes are atomic
 * (tmp + rename) so a crash mid-save cannot truncate the settings.
 */
class FilePrintSettingsStore(private val file: File) : PrintSettingsStore {

    @Synchronized
    override fun load(): PrintOptions? {
        // Settings are a few hundred bytes; an oversized file is
        // corrupt or planted, never ours to parse whole.
        if (!file.isFile || file.length() > MAX_SETTINGS_BYTES) return null
        return try {
            val properties = Properties()
            file.inputStream().use { properties.load(it) }
            PrintOptionsCodec.decode(
                properties.stringPropertyNames()
                    .associateWith { properties.getProperty(it) },
            )
        } catch (_: Exception) {
            null // A damaged settings file must not break printing.
        }
    }

    @Synchronized
    override fun save(options: PrintOptions) {
        try {
            file.parentFile?.mkdirs()
            val properties = Properties()
            PrintOptionsCodec.encode(options).forEach { (key, value) ->
                properties.setProperty(key, value)
            }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.outputStream().use { properties.store(it, "Knowly print settings") }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (_: Exception) {
            // Settings persistence is best-effort; printing still works.
        }
    }

    @Synchronized
    override fun clear() {
        try {
            file.delete()
        } catch (_: Exception) {
            // Best-effort, as above.
        }
    }

    companion object {
        /** The one shared settings file, under app-private storage. */
        fun inFilesDir(filesDir: File): FilePrintSettingsStore =
            FilePrintSettingsStore(File(filesDir, "print-settings.properties"))
    }
}

/** PrintOptions <-> flat string map. Every field round-trips. */
object PrintOptionsCodec {

    fun encode(options: PrintOptions): Map<String, String> = linkedMapOf(
        "version" to "1",
        "paper" to options.paper.wireName,
        "orientation" to options.orientation.name,
        "fontScale" to options.fontScale.name,
        "fontSizePt" to (options.fontSizePt?.toString() ?: ""),
        "typeface" to options.typeface.name,
        "spacingPercent" to options.spacingPercent.toString(),
        "breaks" to options.breaks.name,
        "footerStyle" to options.footerStyle.name,
        "includeCover" to options.includeCover.toString(),
        "coverAsPage" to options.coverAsPage.toString(),
        "includeToc" to options.includeToc.toString(),
        "includeAnswerKey" to options.includeAnswerKey.toString(),
        "includeNotesLines" to options.includeNotesLines.toString(),
        "runningHeader" to options.runningHeader.toString(),
        "marginTopMm" to options.margins.top.toString(),
        "marginRightMm" to options.margins.right.toString(),
        "marginBottomMm" to options.margins.bottom.toString(),
        "marginLeftMm" to options.margins.left.toString(),
        "customWidth" to options.customPaper.width.toString(),
        "customHeight" to options.customPaper.height.toString(),
        "customUnitInches" to options.customPaper.unitInches.toString(),
        "printStyle" to options.printStyle.name,
        "columns" to options.columns.toString(),
        "numberStyle" to options.numberStyle.name,
        "optionCase" to options.optionCase.name,
        "answerLines" to options.answerLines.toString(),
        "headerAlign" to options.headerAlign.name,
        "accentHex" to options.accentHex,
        "docThemeId" to (options.docThemeId ?: ""),
        "paletteId" to (options.paletteId ?: ""),
        "headerText" to (options.headerText ?: ""),
        "deckPrintMode" to options.deckPrintMode.name,
        "flashcardSubset" to options.flashcardSubset.name,
        "flashcardTypeFilter" to (options.flashcardTypeFilter?.wireName ?: ""),
        "flashcardSelectionMode" to options.flashcardSelectionMode.name,
        "flashcardSelectionCount" to options.flashcardSelectionCount.toString(),
        "flashcardSelectionStart" to options.flashcardSelectionStart.toString(),
        "flashcardSelectionEnd" to options.flashcardSelectionEnd.toString(),
        "flashcardSelectionSeed" to options.flashcardSelectionSeed,
        "flashcardCardsPerPage" to options.flashcardCardsPerPage.toString(),
        "pdfMode" to options.pdfMode.name,
        "flattenedDpi" to options.flattenedDpi.toString(),
    )

    fun decode(values: Map<String, String>): PrintOptions {
        val defaults = PrintOptions()
        fun bool(key: String, fallback: Boolean): Boolean =
            when (values[key]?.lowercase()) {
                "true" -> true
                "false" -> false
                else -> fallback
            }

        fun double(key: String, fallback: Double): Double =
            values[key]?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: fallback

        fun int(key: String, fallback: Int): Int =
            values[key]?.toIntOrNull() ?: fallback

        val spacing = int("spacingPercent", defaults.spacingPercent)
            .coerceIn(PrintOptions.SPACING_MIN, PrintOptions.SPACING_MAX)
        val snappedSpacing = (spacing / PrintOptions.SPACING_STEP) *
            PrintOptions.SPACING_STEP
        return PrintOptions(
            paper = PaperSizeId.fromWireName(values["paper"]),
            orientation = enumOr(values["orientation"], defaults.orientation),
            fontScale = enumOr(values["fontScale"], defaults.fontScale),
            fontSizePt = values["fontSizePt"]?.toDoubleOrNull()
                ?.takeIf { it.isFinite() }?.coerceIn(7.0, 24.0),
            typeface = enumOr(values["typeface"], defaults.typeface),
            spacingPercent = snappedSpacing,
            breaks = enumOr(values["breaks"], defaults.breaks),
            footerStyle = enumOr(values["footerStyle"], defaults.footerStyle),
            includeCover = bool("includeCover", defaults.includeCover),
            coverAsPage = bool("coverAsPage", defaults.coverAsPage),
            includeToc = bool("includeToc", defaults.includeToc),
            includeAnswerKey = bool("includeAnswerKey", defaults.includeAnswerKey),
            includeNotesLines = bool(
                "includeNotesLines", defaults.includeNotesLines,
            ),
            runningHeader = bool("runningHeader", defaults.runningHeader),
            margins = PrintMarginsMm(
                top = double("marginTopMm", defaults.margins.top),
                right = double("marginRightMm", defaults.margins.right),
                bottom = double("marginBottomMm", defaults.margins.bottom),
                left = double("marginLeftMm", defaults.margins.left),
            ).coerced(),
            customPaper = CustomPaperSize(
                width = double("customWidth", defaults.customPaper.width)
                    .coerceIn(1.0, 2000.0),
                height = double("customHeight", defaults.customPaper.height)
                    .coerceIn(1.0, 2000.0),
                unitInches = bool(
                    "customUnitInches", defaults.customPaper.unitInches,
                ),
            ),
            printStyle = enumOr(values["printStyle"], defaults.printStyle),
            columns = if (int("columns", defaults.columns) == 2) 2 else 1,
            numberStyle = enumOr(values["numberStyle"], defaults.numberStyle),
            optionCase = enumOr(values["optionCase"], defaults.optionCase),
            answerLines = int("answerLines", defaults.answerLines)
                .coerceIn(0, 8),
            headerAlign = enumOr(values["headerAlign"], defaults.headerAlign),
            accentHex = values["accentHex"]
                ?.takeIf { ACCENT_HEX.matches(it.trim()) }
                ?.trim()?.lowercase()
                ?: defaults.accentHex,
            docThemeId = values["docThemeId"]?.trim()
                ?.takeIf { PrintDocThemes.isKnown(it) },
            paletteId = values["paletteId"]?.trim()
                ?.takeIf { PrintDocPalettes.isKnown(it) },
            headerText = values["headerText"]
                ?.takeIf { it.isNotEmpty() },
            // Flashcard selection (#113): old saves without these
            // keys load as All; corrupt values fall back per field.
            deckPrintMode = enumOr(
                values["deckPrintMode"], defaults.deckPrintMode,
            ),
            flashcardSubset = enumOr(
                values["flashcardSubset"], defaults.flashcardSubset,
            ),
            // Wire-name filter over the types that print
            // (registry PRINT capability; all 29 today): a legacy
            // native wire name loads as itself, an unknown one
            // as All.
            flashcardTypeFilter = values["flashcardTypeFilter"]
                ?.let { wire ->
                    QuestionTypeRegistry.fromWireName(wire)
                        ?.takeIf { it.supports(QuestionSurface.PRINT) }
                        ?.exam
                },
            flashcardSelectionMode = enumOr(
                values["flashcardSelectionMode"],
                defaults.flashcardSelectionMode,
            ),
            flashcardSelectionCount = int(
                "flashcardSelectionCount", defaults.flashcardSelectionCount,
            ).coerceAtLeast(1),
            flashcardSelectionStart = int(
                "flashcardSelectionStart", defaults.flashcardSelectionStart,
            ).coerceAtLeast(1),
            flashcardSelectionEnd = int(
                "flashcardSelectionEnd", defaults.flashcardSelectionEnd,
            ).coerceAtLeast(1),
            flashcardSelectionSeed = values["flashcardSelectionSeed"]
                ?.takeIf { it.isNotEmpty() }
                ?: defaults.flashcardSelectionSeed,
            // Typed cards per page (#116): stored as typed, clamped
            // to the sheet ceiling when used; corrupt -> default.
            flashcardCardsPerPage = FlashcardSheetLayout.clampCardsPerPage(
                values["flashcardCardsPerPage"]?.toIntOrNull(),
            ),
            // Flattened printer-safe PDF (#115).
            pdfMode = enumOr(values["pdfMode"], defaults.pdfMode),
            flattenedDpi = int("flattenedDpi", defaults.flattenedDpi)
                .takeIf { it in PrintOptions.FLATTENED_DPI_CHOICES }
                ?: defaults.flattenedDpi,
        )
    }

    private val ACCENT_HEX = Regex("#[0-9a-fA-F]{6}")

    private inline fun <reified T : Enum<T>> enumOr(
        name: String?,
        fallback: T,
    ): T = enumValues<T>().firstOrNull { it.name == name } ?: fallback
}

/** Print-settings file ceiling (a few hundred bytes in practice). */
private const val MAX_SETTINGS_BYTES: Long = 1024L * 1024L
