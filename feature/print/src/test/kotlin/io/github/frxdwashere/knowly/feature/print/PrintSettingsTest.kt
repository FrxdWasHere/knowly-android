package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.model.CustomPaperSize
import io.github.frxdwashere.knowly.feature.print.model.HeaderAlign
import io.github.frxdwashere.knowly.feature.print.model.NumberStyle
import io.github.frxdwashere.knowly.feature.print.model.OptionCase
import io.github.frxdwashere.knowly.feature.print.model.PaperBreaks
import io.github.frxdwashere.knowly.feature.print.model.PaperFontScale
import io.github.frxdwashere.knowly.feature.print.model.PaperFooterStyle
import io.github.frxdwashere.knowly.feature.print.model.PaperOrientation
import io.github.frxdwashere.knowly.feature.print.model.PaperSizeId
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PrintMarginsMm
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintStyle
import io.github.frxdwashere.knowly.feature.print.settings.FilePrintSettingsStore
import io.github.frxdwashere.knowly.feature.print.settings.InMemoryPrintSettingsStore
import io.github.frxdwashere.knowly.feature.print.settings.PrintOptionsCodec
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrintSettingsTest {

    private val custom = PrintOptions(
        paper = PaperSizeId.CUSTOM,
        orientation = PaperOrientation.LANDSCAPE,
        fontScale = PaperFontScale.LARGE,
        fontSizePt = 12.5,
        typeface = PaperTypeface.SERIF,
        spacingPercent = 110,
        breaks = PaperBreaks.LESSONS,
        footerStyle = PaperFooterStyle.OF,
        includeCover = false,
        coverAsPage = false,
        includeToc = false,
        includeAnswerKey = false,
        includeNotesLines = true,
        runningHeader = false,
        margins = PrintMarginsMm(8.0, 9.0, 10.0, 11.0),
        customPaper = CustomPaperSize(8.5, 11.0, unitInches = true),
        printStyle = PrintStyle.FRIENDLY,
        columns = 2,
        numberStyle = NumberStyle.Q,
        optionCase = OptionCase.LOWER,
        answerLines = 5,
        headerAlign = HeaderAlign.CENTER,
        accentHex = "#2563eb",
    )

    @Test
    fun codecRoundTripsEveryField() {
        assertEquals(custom, PrintOptionsCodec.decode(PrintOptionsCodec.encode(custom)))
        assertEquals(
            PrintOptions(),
            PrintOptionsCodec.decode(PrintOptionsCodec.encode(PrintOptions())),
        )
    }

    @Test
    fun decodeIsTolerantAndClamps() {
        val decoded = PrintOptionsCodec.decode(
            mapOf(
                "paper" to "tabloid",
                "orientation" to "SIDEWAYS",
                "spacingPercent" to "999",
                "answerLines" to "-3",
                "columns" to "7",
                "fontSizePt" to "not-a-number",
                "accentHex" to "red;evil",
                "marginTopMm" to "500",
                "includeCover" to "maybe",
                "futureField" to "ignored",
            ),
        )
        assertEquals(PaperSizeId.A4, decoded.paper)
        assertEquals(PaperOrientation.PORTRAIT, decoded.orientation)
        assertEquals(PrintOptions.SPACING_MAX, decoded.spacingPercent)
        assertEquals(0, decoded.answerLines)
        assertEquals(1, decoded.columns)
        assertNull(decoded.fontSizePt)
        assertEquals(PrintOptions().accentHex, decoded.accentHex)
        assertEquals(60.0, decoded.margins.top, 0.0)
        assertTrue(decoded.includeCover)
    }

    @Test
    fun fileStorePersistsAcrossInstancesAndClears() {
        val dir = Files.createTempDirectory("print-settings").toFile()
        try {
            val file = File(dir, "print-settings.properties")
            val store = FilePrintSettingsStore(file)
            assertNull(store.load())
            store.save(custom)
            // A fresh instance (next print document / app launch)
            // sees the same shared base settings.
            assertEquals(custom, FilePrintSettingsStore(file).load())
            store.clear()
            assertNull(FilePrintSettingsStore(file).load())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun damagedFileLoadsAsNoSettings() {
        val dir = Files.createTempDirectory("print-settings").toFile()
        try {
            val file = File(dir, "print-settings.properties")
            file.writeBytes(byteArrayOf(0, 1, 2, 3))
            // Binary garbage decodes to defaults or null, never throws.
            val loaded = FilePrintSettingsStore(file).load()
            assertTrue(loaded == null || loaded == PrintOptions())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun inMemoryStoreSemantics() {
        val store = InMemoryPrintSettingsStore()
        assertNull(store.load())
        store.save(custom)
        assertEquals(custom, store.load())
        store.clear()
        assertNull(store.load())
    }
}
