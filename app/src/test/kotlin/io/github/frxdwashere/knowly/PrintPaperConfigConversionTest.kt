package io.github.frxdwashere.knowly

import io.github.frxdwashere.knowly.core.model.DeckQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.data.library.PaperPrintConfig
import io.github.frxdwashere.knowly.feature.print.model.CustomPaperSize
import io.github.frxdwashere.knowly.feature.print.model.HeaderAlign
import io.github.frxdwashere.knowly.feature.print.model.NumberStyle
import io.github.frxdwashere.knowly.feature.print.model.OptionCase
import io.github.frxdwashere.knowly.feature.print.model.PaperFontScale
import io.github.frxdwashere.knowly.feature.print.model.PaperOrientation
import io.github.frxdwashere.knowly.feature.print.model.PaperSizeId
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PrintMarginsMm
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Saved-paper config (web ExamOptions wire values) <-> print-studio
 * options, the conversion pair in Wave2Screens.kt. This is the seam
 * a reprint/re-save crosses twice; a field dropped or a wire value
 * mis-mapped here silently changes a saved paper's print setup, and
 * neither direction had a test. Pure functions, JVM only.
 */
class PrintPaperConfigConversionTest {

    @Test fun fullConfigRoundTripsThroughStudioOptions() {
        val config = PaperPrintConfig(
            title = "Bio midterm",
            subject = "Biology",
            headerText = "LA SALETTE · BIO",
            columns = 2,
            spacing = "compact",
            answerLines = 4,
            includeAnswerKey = false,
            themeId = "ink",
            palette = "forest",
            printStyle = "friendly",
            fontFamily = "mono",
            fontSize = "large",
            fontSizePt = 12.5,
            headerAlign = "center",
            numberStyle = "paren",
            optionCase = "lower",
            paperSize = "legal",
            orientation = "landscape",
            marginTopMm = 10.0,
            marginRightMm = 11.0,
            marginBottomMm = 12.0,
            marginLeftMm = 13.0,
            customWidth = 8.5,
            customHeight = 11.0,
            customUnit = "in",
        )

        val options = printOptionsFromPaperConfig(config)
        assertEquals(PaperSizeId.LEGAL, options.paper)
        assertEquals(PaperOrientation.LANDSCAPE, options.orientation)
        assertEquals(PaperFontScale.LARGE, options.fontScale)
        assertEquals(12.5, options.fontSizePt ?: -1.0, 0.0)
        assertEquals(PaperTypeface.MONO, options.typeface)
        assertEquals(60, options.spacingPercent)
        assertEquals(false, options.includeAnswerKey)
        assertEquals(
            PrintMarginsMm(10.0, 11.0, 12.0, 13.0),
            options.margins,
        )
        assertEquals(CustomPaperSize(8.5, 11.0, true), options.customPaper)
        assertEquals(PrintStyle.FRIENDLY, options.printStyle)
        assertEquals(2, options.columns)
        assertEquals(NumberStyle.PAREN, options.numberStyle)
        assertEquals(OptionCase.LOWER, options.optionCase)
        assertEquals(4, options.answerLines)
        assertEquals(HeaderAlign.CENTER, options.headerAlign)
        assertEquals("ink", options.docThemeId)
        assertEquals("forest", options.paletteId)
        assertEquals("LA SALETTE · BIO", options.headerText)

        // Re-saving the untouched studio options over the same base
        // reproduces the saved config exactly.
        assertEquals(
            config,
            paperConfigFromPrintOptions(
                title = config.title,
                subject = config.subject,
                options = options,
                base = config,
            ),
        )
    }

    @Test fun roomySpacingAndDefaultsRoundTrip() {
        val config = PaperPrintConfig()
        val options = printOptionsFromPaperConfig(config)
        // Web roomy maps to 105% so the compact/roomy ratio survives;
        // the studio default (85) is a different, unsaved-paper value.
        assertEquals(105, options.spacingPercent)
        assertEquals(
            config,
            paperConfigFromPrintOptions(
                title = config.title,
                subject = config.subject,
                options = options,
                base = config,
            ),
        )
    }

    @Test fun unknownWireValuesFallBackNeverCrash() {
        // A config written by a newer web build (or hand-edited in a
        // backup) must open in the studio with safe defaults, not
        // throw or wedge the reprint.
        val options = printOptionsFromPaperConfig(
            PaperPrintConfig(
                paperSize = "tabloid-plus",
                orientation = "sideways",
                fontSize = "huge",
                fontFamily = "handwritten",
                spacing = "airy",
                printStyle = "neon",
                columns = 3,
                numberStyle = "roman",
                optionCase = "title",
                headerAlign = "right",
                customUnit = "cm",
            ),
        )
        assertEquals(PaperSizeId.A4, options.paper)
        assertEquals(PaperOrientation.PORTRAIT, options.orientation)
        assertEquals(PaperFontScale.NORMAL, options.fontScale)
        // rounded/handwritten/classic have no Android typeface.
        assertEquals(PaperTypeface.THEME, options.typeface)
        assertEquals(105, options.spacingPercent)
        assertEquals(PrintStyle.DESIGN, options.printStyle)
        assertEquals(1, options.columns)
        assertEquals(NumberStyle.DOT, options.numberStyle)
        assertEquals(OptionCase.UPPER, options.optionCase)
        assertEquals(HeaderAlign.LEFT, options.headerAlign)
        assertEquals(false, options.customPaper.unitInches)
    }

    @Test fun themeTypefacePreservesStoredFontFamilyOnResave() {
        // The studio shows THEME for a web-only family; re-saving
        // must keep the stored value, not reset it to a default.
        val base = PaperPrintConfig(fontFamily = "handwritten")
        val options = printOptionsFromPaperConfig(base)
        assertEquals(PaperTypeface.THEME, options.typeface)
        assertEquals(
            "handwritten",
            paperConfigFromPrintOptions("T", "S", options, base)
                .fontFamily,
        )
        // Picking a real typeface in the studio does overwrite it.
        assertEquals(
            "serif",
            paperConfigFromPrintOptions(
                "T",
                "S",
                options.copy(typeface = PaperTypeface.SERIF),
                base,
            ).fontFamily,
        )
    }

    @Test fun spacingThresholdIsTheStudioDefault() {
        // Below 85% saves as web "compact", at/above as "roomy" —
        // the boundary itself is roomy, matching the 85 default.
        fun spacing(percent: Int) = paperConfigFromPrintOptions(
            "T",
            "S",
            PrintOptions(spacingPercent = percent),
        ).spacing
        assertEquals("compact", spacing(60))
        assertEquals("compact", spacing(84))
        assertEquals("roomy", spacing(85))
        assertEquals("roomy", spacing(150))
    }

    @Test fun baseOnlyFieldsSurviveResave() {
        // Fields the studio has no control for ride through [base]:
        // footer/instructions/student lines/points must not reset
        // when a reprint is re-saved to the shelf.
        val base = PaperPrintConfig(
            footerText = "Good luck",
            date = "2026-12-25",
            studentName = "Fred",
            studentClass = "10-A",
            instructions = "No phones.",
            showNameLines = false,
            showInstructions = false,
            showPoints = false,
            pointsPerQuestion = 2.5,
        )
        val saved = paperConfigFromPrintOptions(
            title = "Renamed",
            subject = "Bio",
            options = PrintOptions(),
            base = base,
        )
        assertEquals("Renamed", saved.title)
        assertEquals("Good luck", saved.footerText)
        assertEquals("2026-12-25", saved.date)
        assertEquals("Fred", saved.studentName)
        assertEquals("10-A", saved.studentClass)
        assertEquals("No phones.", saved.instructions)
        assertEquals(false, saved.showNameLines)
        assertEquals(false, saved.showInstructions)
        assertEquals(false, saved.showPoints)
        assertEquals(2.5, saved.pointsPerQuestion, 0.0)
    }

    @Test fun nullThemeAndHeaderFallBackToBase_blankHeaderStaysBlank() {
        val base = PaperPrintConfig(
            themeId = "classic",
            headerText = "KNOWLY",
        )
        // Studio options that never picked a theme/header keep the
        // saved paper's own.
        val kept = paperConfigFromPrintOptions(
            "T",
            "S",
            PrintOptions(docThemeId = null, headerText = null),
            base,
        )
        assertEquals("classic", kept.themeId)
        assertEquals("KNOWLY", kept.headerText)
        // A deliberately blank header (masthead hidden) is a value,
        // not an absence: it must not resurrect the base header.
        val blanked = paperConfigFromPrintOptions(
            "T",
            "S",
            PrintOptions(headerText = ""),
            base,
        )
        assertEquals("", blanked.headerText)
        // Palette is studio-controlled: clearing it clears the save.
        assertNull(
            paperConfigFromPrintOptions(
                "T",
                "S",
                PrintOptions(paletteId = null),
                base.copy(palette = "forest"),
            ).palette,
        )
    }

    @Test fun everyPaperSizeWireNameRoundTrips() {
        for (paper in PaperSizeId.entries) {
            val options = printOptionsFromPaperConfig(
                PaperPrintConfig(paperSize = paper.wireName),
            )
            assertEquals(paper, options.paper)
            assertEquals(
                paper.wireName,
                paperConfigFromPrintOptions("T", "S", options)
                    .paperSize,
            )
        }
        // Custom geometry + unit survive in both directions.
        val custom = printOptionsFromPaperConfig(
            PaperPrintConfig(
                paperSize = "custom",
                customWidth = 100.0,
                customHeight = 200.0,
                customUnit = "mm",
            ),
        )
        assertEquals(PaperSizeId.CUSTOM, custom.paper)
        assertEquals(CustomPaperSize(100.0, 200.0, false), custom.customPaper)
    }

    @Test fun deckPrintEntriesKeepAuthoredPoolIndex() {
        fun native(id: String) = DeckQuestion.ofNative(
            Question(
                id = QuestionId(id),
                type = QuestionType.FLASHCARD,
                question = "Front $id",
                answer = "Back $id",
            ),
        )
        fun preserved(id: String) = DeckQuestion(
            preserved = ExamQuestion(
                id = id,
                type = ExamQuestionType.ESSAY,
                question = "Q $id",
            ),
        )
        // Unified authored pool: native, preserved, native, then
        // a legacy unpositioned preserved entry appended by the
        // seam. Print entries carry the pool index as the
        // authored position, so interleaving reproduces this
        // order (legacy entry after every native item).
        val entries = deckPrintEntries(
            listOf(
                native("n1"),
                preserved("e-mid"),
                native("n2"),
                preserved("e-legacy"),
            ),
            deckId = "deck-a",
        )
        assertEquals(
            listOf("e-mid", "e-legacy"),
            entries.map { it.question.id },
        )
        assertEquals(listOf(1, 3), entries.map { it.position })
        assertEquals(
            listOf("deck", "deck"),
            entries.map { it.container },
        )
        assertEquals(
            listOf("deck-a", "deck-a"),
            entries.map { it.containerId },
        )
        // Native-only and empty pools print no exam-grade entries.
        assertEquals(
            emptyList<String>(),
            deckPrintEntries(listOf(native("n1")), "deck-a")
                .map { it.question.id },
        )
        assertEquals(
            emptyList<String>(),
            deckPrintEntries(emptyList(), "deck-a")
                .map { it.question.id },
        )
    }
}
