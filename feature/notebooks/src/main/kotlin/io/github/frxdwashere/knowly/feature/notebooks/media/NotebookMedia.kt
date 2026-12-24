package io.github.frxdwashere.knowly.feature.notebooks.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.graphics.pdf.PdfRenderer
import io.github.frxdwashere.knowly.feature.notebooks.data.BundleLimits
import io.github.frxdwashere.knowly.feature.notebooks.data.FileBundleMediaStore
import io.github.frxdwashere.knowly.feature.notebooks.data.readBytesCapped
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePage
import io.github.frxdwashere.knowly.feature.notebooks.model.PageTemplate
import io.github.frxdwashere.knowly.feature.notebooks.model.newNotebookId
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Image / audio / PDF annotation support, mirroring the web notes media
 * rules (`lib/notes/render.ts`, `audio.ts`, `pdf.ts`): images are
 * downscaled to a 1600px long edge before storage, voice notes cap at
 * 10 minutes with 48 waveform bars, PDF import caps at 50 MB / 100 pages
 * and renders each page as an annotatable background.
 *
 * Interfaces are the seam: the canvas talks to these, Android
 * implementations use BitmapFactory/ExifInterface, MediaRecorder/
 * MediaPlayer and PdfRenderer. No third-party media library is needed.
 */

// ------------------------------------------------------------ pure helpers

const val MAX_STORED_IMAGE_DIMENSION: Int = 1600

/**
 * Longest edge a page-media bitmap may decode to. App-produced media
 * is already inside this (stored images cap at
 * [MAX_STORED_IMAGE_DIMENSION], PDF backgrounds render at
 * [PDF_RENDER_SCALE]), so the cap only bites oversized bundle/web
 * media, which previously decoded at full camera resolution.
 */
const val MAX_DECODED_MEDIA_DIMENSION: Int = 2048
const val AUDIO_MAX_DURATION_MS: Long = 10 * 60 * 1000L
const val AUDIO_WAVEFORM_BARS: Int = 48
const val AUDIO_TRANSCRIPT_MAX_LENGTH: Int = 10_000
const val PDF_MAX_FILE_SIZE: Long = 50L * 1024 * 1024
const val PDF_MAX_PAGES: Int = 100
const val PDF_RENDER_SCALE: Double = 1.5

/** Downscale-to-fit dimensions; never upscales (web `scaledDimensions`). */
fun scaledDimensions(width: Int, height: Int, maxDimension: Int = MAX_STORED_IMAGE_DIMENSION): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return width to height
    val longest = max(width, height)
    if (longest <= maxDimension) return width to height
    val scale = maxDimension.toDouble() / longest
    return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
}

/**
 * Power-of-two `inSampleSize` bringing the longest edge to at most
 * [maxDimension]. Sampling only ever shrinks: media already inside
 * the budget (and undecodable bounds) sample by 1.
 */
fun mediaDecodeSampleSize(
    width: Int,
    height: Int,
    maxDimension: Int = MAX_DECODED_MEDIA_DIMENSION,
): Int {
    if (width <= 0 || height <= 0 || maxDimension <= 0) return 1
    val longest = max(width, height)
    var sample = 1
    while (longest / sample > maxDimension) {
        sample *= 2
    }
    return sample
}

/** `m:ss` recording clock (web `formatRecordingTime`). */
fun formatRecordingTime(elapsedMs: Long): String {
    val totalSeconds = (elapsedMs / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

fun recordingCapProgress(elapsedMs: Long): Double =
    (elapsedMs.toDouble() / AUDIO_MAX_DURATION_MS).coerceIn(0.0, 1.0)

fun recordingHitCap(elapsedMs: Long): Boolean = elapsedMs >= AUDIO_MAX_DURATION_MS

/** Bucket raw peaks into [bars] max-pooled bars, normalised 0–1. */
fun downsampleWaveform(peaks: List<Double>, bars: Int = AUDIO_WAVEFORM_BARS): List<Double> {
    if (peaks.isEmpty() || bars <= 0) return emptyList()
    val clamped = peaks.map { if (it.isFinite()) it.coerceIn(0.0, 1.0) else 0.0 }
    if (clamped.size <= bars) return clamped
    return (0 until bars).map { bar ->
        val start = bar * clamped.size / bars
        val end = max(start + 1, (bar + 1) * clamped.size / bars)
        clamped.subList(start, min(end, clamped.size)).maxOrNull() ?: 0.0
    }
}

fun normalizeTranscript(value: String?): String? =
    value?.trim()?.take(AUDIO_TRANSCRIPT_MAX_LENGTH)?.takeIf { it.isNotEmpty() }

/** How many PDF pages will actually import, and whether it truncates. */
data class PdfImportPlan(val pagesToImport: Int, val truncated: Boolean)

fun pdfImportPlan(pageCount: Int, fileSizeBytes: Long): PdfImportPlan {
    require(fileSizeBytes <= PDF_MAX_FILE_SIZE) { "PDF is larger than 50 MB" }
    val pages = pageCount.coerceAtLeast(0)
    return PdfImportPlan(
        pagesToImport = min(pages, PDF_MAX_PAGES),
        truncated = pages > PDF_MAX_PAGES,
    )
}

// ------------------------------------------------------------ interfaces

data class ImportedImage(
    val mediaId: String,
    val widthPx: Int,
    val heightPx: Int,
    val mimeType: String,
)

interface NotebookImageImporter {
    /** Decode, EXIF-rotate, downscale and store an image from [uri]. */
    suspend fun importImage(uri: Uri): ImportedImage

    /** Same, from raw bytes (camera capture, paste, tests). */
    suspend fun importImageBytes(bytes: ByteArray, mimeType: String = "image/jpeg"): ImportedImage
}

data class AudioRecordingResult(
    val mediaId: String,
    val durationMs: Long,
    val waveform: List<Double>,
)

data class AudioRecorderState(
    val recording: Boolean = false,
    val elapsedMs: Long = 0L,
    val peaks: List<Double> = emptyList(),
    val error: String? = null,
)

interface NotebookAudioRecorder {
    val state: StateFlow<AudioRecorderState>

    /**
     * Start recording into the media store. The caller must already hold
     * RECORD_AUDIO permission (the feature requests it; the manifest entry
     * is an integration need). Auto-stops at the 10-minute cap.
     */
    suspend fun start(): Boolean

    /** Stop and return the stored recording, or null if nothing usable. */
    suspend fun stop(): AudioRecordingResult?

    suspend fun cancel()
}

interface NotebookAudioPlayer {
    val playingMediaId: StateFlow<String?>
    val positionMs: StateFlow<Long>
    suspend fun play(mediaId: String, file: File)
    suspend fun pause()
    suspend fun stop()
    fun release()
}

data class PdfImportResult(
    val pages: List<NotePage>,
    val truncated: Boolean,
    val totalPages: Int,
)

interface NotebookPdfImporter {
    /**
     * Render each PDF page to a stored image and return annotatable pages
     * with that image as background. PdfRenderer exposes no text layer, so
     * [NotePage.searchText] stays null (honest, not fabricated).
     */
    suspend fun importPdf(uri: Uri, notebookId: String, sectionId: String?): PdfImportResult
}

// ------------------------------------------------------------ Android impls

class AndroidNotebookImageImporter(
    private val context: Context,
    private val mediaStore: FileBundleMediaStore,
) : NotebookImageImporter {

    override suspend fun importImage(uri: Uri): ImportedImage = withContext(Dispatchers.IO) {
        // Capped stream: stored media never exceeds MAX_MEDIA_BYTES,
        // so a larger pick is refused while reading, not after a
        // whole-file allocation (bounds decode comes later).
        val bytes = context.contentResolver.openInputStream(uri)
            ?.use { readBytesCapped(it, BundleLimits.MAX_MEDIA_BYTES) }
            ?: error("Could not open image, or it is larger than 25 MB")
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        importImageBytes(bytes, mime)
    }

    override suspend fun importImageBytes(bytes: ByteArray, mimeType: String): ImportedImage =
        withContext(Dispatchers.IO) {
            require(bytes.size <= BundleLimits.MAX_MEDIA_BYTES) {
                "Image is larger than 25 MB"
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Not a decodable image" }
            val (targetW, targetH) = scaledDimensions(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetW &&
                bounds.outHeight / (sample * 2) >= targetH
            ) {
                sample *= 2
            }
            val decoded = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: error("Could not decode image")
            val rotated = applyExifRotation(bytes, decoded)
            val scaled = if (rotated.width == targetW && rotated.height == targetH) {
                rotated
            } else {
                Bitmap.createScaledBitmap(rotated, targetW, targetH, true)
            }
            val hasAlpha = mimeType == "image/png" || mimeType == "image/webp"
            val outMime = if (hasAlpha) "image/png" else "image/jpeg"
            val encoded = ByteArrayOutputStream().use { out ->
                scaled.compress(
                    if (hasAlpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                    88,
                    out,
                )
                out.toByteArray()
            }
            val mediaId = mediaStore.write(encoded, outMime)
            ImportedImage(mediaId, scaled.width, scaled.height, outMime)
        }

    private fun applyExifRotation(bytes: ByteArray, bitmap: Bitmap): Bitmap {
        val orientation = try {
            ExifInterface(bytes.inputStream())
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}

class AndroidNotebookAudioRecorder(
    private val context: Context,
    private val mediaStore: FileBundleMediaStore,
) : NotebookAudioRecorder {
    private val _state = MutableStateFlow(AudioRecorderState())
    override val state: StateFlow<AudioRecorderState> = _state.asStateFlow()

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var outputId: String? = null
    private var startedAtMs: Long = 0L
    private val peaks = mutableListOf<Double>()

    override suspend fun start(): Boolean {
        if (_state.value.recording) return false
        // Directory creation is file IO; the recorder itself stays on
        // the caller's thread (MediaRecorder is not thread-safe and
        // the amplitude poll runs on Main).
        val (id, file) = withContext(Dispatchers.IO) {
            mediaStore.newMediaFile("audio/mp4")
        }
        val created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            created.setAudioSource(MediaRecorder.AudioSource.MIC)
            created.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            created.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            created.setAudioEncodingBitRate(96_000)
            created.setAudioSamplingRate(44_100)
            created.setOutputFile(file.absolutePath)
            created.prepare()
            created.start()
            recorder = created
            outputFile = file
            outputId = id
            startedAtMs = System.currentTimeMillis()
            peaks.clear()
            _state.value = AudioRecorderState(recording = true)
            pollJob = scope.launch { pollAmplitude() }
            true
        } catch (e: Exception) {
            runCatching { created.release() }
            withContext(Dispatchers.IO) { file.delete() }
            _state.value = AudioRecorderState(error = e.message)
            false
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pollJob: Job? = null

    private suspend fun pollAmplitude() {
        while (true) {
            if (!_state.value.recording) break
            // 200ms is plenty for a waveform meter and halves the
            // state emissions/recompositions while recording.
            delay(200)
            val active = recorder ?: break
            val elapsed = System.currentTimeMillis() - startedAtMs
            // maxAmplitude is 0..32767 since the last call.
            val amplitude = runCatching { active.maxAmplitude }.getOrDefault(0)
            peaks += (amplitude / 32767.0).coerceIn(0.0, 1.0)
            // Bound the raw peak list: downsampleWaveform is O(n) per
            // tick, so fold it back to bar resolution periodically
            // instead of letting a long recording grow it unbounded.
            if (peaks.size > AUDIO_WAVEFORM_BARS * 4) {
                val folded = downsampleWaveform(peaks)
                peaks.clear()
                peaks += folded
            }
            _state.value = _state.value.copy(
                elapsedMs = elapsed,
                peaks = downsampleWaveform(peaks),
            )
            if (recordingHitCap(elapsed)) {
                stop()
                break
            }
        }
    }

    override suspend fun stop(): AudioRecordingResult? {
        pollJob?.cancel(); pollJob = null
        val active = recorder ?: return null
        val duration = System.currentTimeMillis() - startedAtMs
        val id = outputId
        val file = outputFile
        recorder = null
        outputId = null
        outputFile = null
        val stopped = runCatching { active.stop() }.isSuccess
        runCatching { active.release() }
        _state.value = AudioRecorderState(elapsedMs = duration)
        // Stat/delete are file IO; keep them off the caller's thread.
        val usable = withContext(Dispatchers.IO) {
            val ok = stopped && id != null && file != null &&
                file.isFile && file.length() > 0L
            if (!ok) file?.delete()
            ok
        }
        if (!usable) return null
        return AudioRecordingResult(
            // usable implies id != null (checked on IO above).
            mediaId = checkNotNull(id),
            durationMs = duration.coerceAtMost(AUDIO_MAX_DURATION_MS),
            waveform = downsampleWaveform(peaks),
        )
    }

    override suspend fun cancel() {
        pollJob?.cancel(); pollJob = null
        val active = recorder
        recorder = null
        if (active != null) {
            runCatching { active.stop() }
            runCatching { active.release() }
        }
        val file = outputFile
        outputFile = null
        outputId = null
        withContext(Dispatchers.IO) { file?.delete() }
        _state.value = AudioRecorderState()
    }
}

class AndroidNotebookAudioPlayer : NotebookAudioPlayer {
    private val _playingMediaId = MutableStateFlow<String?>(null)
    override val playingMediaId: StateFlow<String?> = _playingMediaId.asStateFlow()
    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private var player: MediaPlayer? = null

    /** Media id whose player is still in prepareAsync, if any. */
    private var preparingMediaId: String? = null

    override suspend fun play(mediaId: String, file: File) {
        if (_playingMediaId.value == mediaId && player != null) {
            // Already preparing this clip, or paused: resume. Calling
            // start() mid-prepare would throw, so preparing is a no-op.
            if (preparingMediaId != mediaId && player?.isPlaying == false) {
                runCatching { player?.start() }
            }
            return
        }
        stop()
        val created = MediaPlayer()
        created.setOnCompletionListener {
            if (player === created) {
                _playingMediaId.value = null
                _positionMs.value = 0L
            }
        }
        created.setOnErrorListener { _, _, _ ->
            if (player === created) {
                preparingMediaId = null
                _playingMediaId.value = null
                _positionMs.value = 0L
                runCatching { created.release() }
                player = null
            }
            true
        }
        created.setOnPreparedListener {
            if (player === created) {
                preparingMediaId = null
                runCatching { created.start() }
            }
        }
        player = created
        preparingMediaId = mediaId
        _playingMediaId.value = mediaId
        // prepare() blocked the caller's thread (Main) on file IO for
        // the whole open/decode setup; prepareAsync does it on the
        // player's own thread and starts via the listener above.
        runCatching {
            created.setDataSource(file.absolutePath)
            created.prepareAsync()
        }.onFailure {
            if (player === created) {
                preparingMediaId = null
                player = null
                _playingMediaId.value = null
            }
            runCatching { created.release() }
        }
    }

    override suspend fun pause() {
        runCatching { player?.pause() }
        _positionMs.value = runCatching { player?.currentPosition?.toLong() }.getOrNull() ?: 0L
    }

    override suspend fun stop() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        preparingMediaId = null
        _playingMediaId.value = null
        _positionMs.value = 0L
    }

    override fun release() {
        runCatching { player?.release() }
        player = null
        preparingMediaId = null
        _playingMediaId.value = null
    }
}

class AndroidNotebookPdfImporter(
    private val context: Context,
    private val mediaStore: FileBundleMediaStore,
) : NotebookPdfImporter {

    override suspend fun importPdf(
        uri: Uri,
        notebookId: String,
        sectionId: String?,
    ): PdfImportResult = withContext(Dispatchers.IO) {
        val size = context.contentResolver.openAssetFileDescriptor(uri, "r")
            ?.use { it.length } ?: -1L
        if (size > PDF_MAX_FILE_SIZE) error("PDF is larger than 50 MB")
        val descriptor: ParcelFileDescriptor =
            context.contentResolver.openFileDescriptor(uri, "r")
                ?: error("Could not open PDF")
        descriptor.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val plan = pdfImportPlan(renderer.pageCount, if (size < 0) 0 else size)
                val now = System.currentTimeMillis()
                val pages = (0 until plan.pagesToImport).map { index ->
                    renderer.openPage(index).use { page ->
                        // Page size is in points (1/72in); scale to page units.
                        val widthPx = (page.width * PDF_RENDER_SCALE).roundToInt().coerceAtLeast(1)
                        val heightPx = (page.height * PDF_RENDER_SCALE).roundToInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(
                            widthPx, heightPx, Bitmap.Config.ARGB_8888,
                        )
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val encoded = ByteArrayOutputStream().use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                            out.toByteArray()
                        }
                        bitmap.recycle()
                        val mediaId = mediaStore.write(encoded, "image/jpeg")
                        // Page units at 96dpi: points * 96/72.
                        NotePage(
                            id = newNotebookId("pg"),
                            notebookId = notebookId,
                            template = PageTemplate.BLANK,
                            width = page.width * 96.0 / 72.0,
                            height = page.height * 96.0 / 72.0,
                            background = "media:$mediaId",
                            sectionId = sectionId,
                            createdAtMs = now,
                            updatedAtMs = now,
                        )
                    }
                }
                PdfImportResult(
                    pages = pages,
                    truncated = plan.truncated,
                    totalPages = renderer.pageCount,
                )
            }
        }
    }
}
