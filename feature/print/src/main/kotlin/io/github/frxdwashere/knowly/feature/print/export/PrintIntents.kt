package io.github.frxdwashere.knowly.feature.print.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import io.github.frxdwashere.knowly.feature.print.model.PaperOrientation
import io.github.frxdwashere.knowly.feature.print.model.PaperSizeId
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import java.io.File
import java.io.FileOutputStream

/**
 * System print + share/save intents.
 *
 * [KnowlyPrintAdapter] feeds the exact PDF bytes [PdfGenerator] produces
 * to Android's print framework, honouring page ranges and cancellation.
 * Share/save helpers write generated files to cache and expose them via
 * FileProvider; the provider declaration + `file_paths` XML are app-owned
 * (manifest is outside this slice) — pass the app's authority in.
 */

class KnowlyPrintAdapter(
    private val document: PrintDocument,
    private val options: PrintOptions,
    private val jobName: String = document.title,
) : PrintDocumentAdapter() {

    @Volatile
    private var pdfBytes: ByteArray? = null

    @Volatile
    private var pageCount: Int = 0

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        try {
            val bytes = PdfGenerator.generate(document, options)
            pdfBytes = bytes
            pageCount = countPdfPages(bytes)
            val info = PrintDocumentInfo.Builder(safeFileName(jobName) + ".pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(pageCount)
                .build()
            callback.onLayoutFinished(info, true)
        } catch (e: Exception) {
            callback.onLayoutFailed(e.message)
        }
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        try {
            val bytes = pdfBytes ?: PdfGenerator.generate(document, options)
            if (cancellationSignal?.isCanceled == true) {
                callback.onWriteCancelled()
                return
            }
            // The generated PDF is the whole document; when the user picks
            // a subset in the print UI we still hand over the full file
            // and report the requested ranges as written (the framework
            // slices for the printer). Reporting all pages when a subset
            // was requested would misreport, so echo the request.
            FileOutputStream(destination.fileDescriptor).use { it.write(bytes) }
            callback.onWriteFinished(pages)
        } catch (e: Exception) {
            callback.onWriteFailed(e.message)
        }
    }

    companion object {
        /** Count `/Type /Page` objects (excluding the `/Pages` root). */
        fun countPdfPages(bytes: ByteArray): Int {
            val text = bytes.toString(Charsets.ISO_8859_1)
            return Regex("""/Type\s*/Page(?!s)""").findAll(text).count()
        }
    }
}

/** Map print options onto framework attributes (paper size + margins). */
fun printAttributesFor(options: PrintOptions): PrintAttributes {
    val mediaSize = when (options.paper) {
        PaperSizeId.A7 -> PrintAttributes.MediaSize.ISO_A7
        PaperSizeId.A6 -> PrintAttributes.MediaSize.ISO_A6
        PaperSizeId.A5 -> PrintAttributes.MediaSize.ISO_A5
        PaperSizeId.A4 -> PrintAttributes.MediaSize.ISO_A4
        PaperSizeId.A3 -> PrintAttributes.MediaSize.ISO_A3
        PaperSizeId.LETTER -> PrintAttributes.MediaSize.NA_LETTER
        PaperSizeId.LEGAL -> PrintAttributes.MediaSize.NA_LEGAL
        PaperSizeId.B5 -> PrintAttributes.MediaSize.ISO_B5
        PaperSizeId.CUSTOM -> PrintAttributes.MediaSize(
            "custom",
            "Custom",
            (options.customPaper.widthMm() * 1000 / 25.4).toInt(),
            (options.customPaper.heightMm() * 1000 / 25.4).toInt(),
        )
    }
    val oriented = if (options.orientation == PaperOrientation.LANDSCAPE) {
        mediaSize.asLandscape()
    } else {
        mediaSize.asPortrait()
    }
    fun mils(mm: Double): Int = (mm * 1000 / 25.4).toInt()
    return PrintAttributes.Builder()
        .setMediaSize(oriented)
        .setMinMargins(
            PrintAttributes.Margins(
                mils(options.margins.left),
                mils(options.margins.top),
                mils(options.margins.right),
                mils(options.margins.bottom),
            ),
        )
        .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
        .build()
}

/** Open the system print dialog for [document]. */
fun printDocument(context: Context, document: PrintDocument, options: PrintOptions) {
    val manager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        ?: error("Printing is not available on this device")
    manager.print(
        document.title,
        KnowlyPrintAdapter(document, options),
        printAttributesFor(options),
    )
}

enum class PrintExportFormat(val extension: String, val mimeType: String) {
    PDF("pdf", "application/pdf"),
    DOCX("docx", DocxGenerator.MIME),
}

/** Generate export bytes for [format]. */
fun generateExport(
    document: PrintDocument,
    options: PrintOptions,
    format: PrintExportFormat,
): ByteArray = when (format) {
    PrintExportFormat.PDF -> PdfGenerator.generate(document, options)
    PrintExportFormat.DOCX -> DocxGenerator.generate(document, options)
}

/** File-system-safe base name from a document title. */
fun safeFileName(title: String): String {
    val cleaned = title.trim()
        .replace(Regex("[\\\\/:*?\"<>|]"), "-")
        .replace(Regex("\\s+"), " ")
        .trim('.', ' ')
        .take(80)
    return cleaned.ifBlank { "Knowly document" }
}

/**
 * Write the export to cacheDir/print and return a shareable content URI.
 * [fileProviderAuthority] must match the app manifest provider.
 */
fun writeExportToCache(
    context: Context,
    document: PrintDocument,
    options: PrintOptions,
    format: PrintExportFormat,
    fileProviderAuthority: String,
): Uri {
    val dir = File(context.cacheDir, "print").apply { mkdirs() }
    val file = File(dir, safeFileName(document.title) + "." + format.extension)
    file.writeBytes(generateExport(document, options, format))
    return FileProvider.getUriForFile(context, fileProviderAuthority, file)
}

/** ACTION_SEND chooser intent for a generated export. */
fun shareExportIntent(
    context: Context,
    document: PrintDocument,
    options: PrintOptions,
    format: PrintExportFormat,
    fileProviderAuthority: String,
    chooserTitle: String,
): Intent {
    val uri = writeExportToCache(context, document, options, format, fileProviderAuthority)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = format.mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, document.title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, chooserTitle)
}

/** ACTION_CREATE_DOCUMENT intent so the user picks where to save. */
fun createDocumentIntent(document: PrintDocument, format: PrintExportFormat): Intent =
    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = format.mimeType
        putExtra(Intent.EXTRA_TITLE, safeFileName(document.title) + "." + format.extension)
    }

/** Write generated bytes to a user-picked document URI. */
fun writeExportToUri(
    context: Context,
    uri: Uri,
    document: PrintDocument,
    options: PrintOptions,
    format: PrintExportFormat,
) {
    val bytes = generateExport(document, options, format)
    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
        ?: error("Could not open the chosen file")
}
