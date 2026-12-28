package io.github.frxdwashere.knowly

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import io.github.frxdwashere.knowly.feature.social.CHAT_MAX_VOICE_DURATION_MS
import io.github.frxdwashere.knowly.feature.social.ChatUploadSource
import io.github.frxdwashere.knowly.feature.social.SocialException
import io.github.frxdwashere.knowly.feature.social.SocialFailure
import io.github.frxdwashere.knowly.feature.social.chatByteCap
import io.github.frxdwashere.knowly.feature.social.validateChatFile
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * App-side chat-media wiring (Track AD): system-picker result ->
 * validated cache temp file -> [ChatUploadSource] for
 * SocialRepository.sendChatMedia, plus the voice-note recorder.
 *
 * The picked Uri is copied to cache with the web byte cap for its
 * kind enforced WHILE copying (a provider-reported size is never
 * trusted alone), so an oversized pick aborts instead of filling
 * the device. Still images are re-encoded (web SEC-33: EXIF/GPS
 * stripped, 4096px decode cap; PNG stays PNG, everything else
 * JPEG q92; GIF passes through so animation survives). A still
 * image that cannot be decoded is refused honestly rather than
 * uploaded with its EXIF intact. Temp files are the caller's to
 * delete after the send settles ([PreparedChatUpload.cleanup]).
 */
internal class PreparedChatUpload(
    val source: ChatUploadSource,
    private val tempFiles: List<File>,
) {
    fun cleanup() {
        tempFiles.forEach { runCatching { it.delete() } }
    }
}

internal suspend fun prepareChatUpload(
    context: Context,
    uri: Uri,
): PreparedChatUpload = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    var name = "attachment"
    var reportedSize = -1L
    resolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null, null, null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val nameIndex =
                cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0) {
                cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }
                    ?.let { name = it }
            }
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                reportedSize = cursor.getLong(sizeIndex)
            }
        }
    }
    val mime = resolver.getType(uri)?.substringBefore(';')?.trim()
        ?.lowercase() ?: "application/octet-stream"
    // Blocked-type check + kind first (size 1 placeholder), then
    // the real cap is enforced against reported AND copied bytes.
    val kind = validateChatFile(name, mime, maxOf(reportedSize, 1L))
    val cap = chatByteCap(kind)
    val cacheDir = File(context.cacheDir, "chat-media").apply { mkdirs() }
    val raw = File.createTempFile("pick-", ".tmp", cacheDir)
    val temps = mutableListOf(raw)
    try {
        val input = resolver.openInputStream(uri)
            ?: throw SocialException(SocialFailure.ATTACHMENT_INVALID)
        var copied = 0L
        input.use { stream ->
            FileOutputStream(raw).use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    copied += read
                    if (copied > cap) {
                        throw SocialException(
                            SocialFailure.ATTACHMENT_TOO_LARGE,
                        )
                    }
                    out.write(buffer, 0, read)
                }
            }
        }
        if (copied == 0L) {
            throw SocialException(SocialFailure.ATTACHMENT_INVALID)
        }
        if (kind == "image" && mime != "image/gif") {
            val reencoded = reencodeChatImage(raw, mime, cacheDir)
            temps += reencoded.file
            return@withContext PreparedChatUpload(
                source = ChatUploadSource(
                    name = name,
                    mime = reencoded.mime,
                    sizeBytes = reencoded.file.length(),
                    width = reencoded.width,
                    height = reencoded.height,
                ) { reencoded.file.inputStream() },
                tempFiles = temps,
            )
        }
        val dims = if (kind == "image") {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(raw.absolutePath, bounds)
            if (bounds.outWidth > 0) {
                bounds.outWidth to bounds.outHeight
            } else {
                null
            }
        } else {
            null
        }
        PreparedChatUpload(
            source = ChatUploadSource(
                name = name,
                mime = mime,
                sizeBytes = copied,
                width = dims?.first,
                height = dims?.second,
            ) { raw.inputStream() },
            tempFiles = temps,
        )
    } catch (failure: Throwable) {
        temps.forEach { runCatching { it.delete() } }
        throw failure
    }
}

private class ReencodedImage(
    val file: File,
    val mime: String,
    val width: Int,
    val height: Int,
)

/** Web reencodeImageFile parity: strip EXIF, cap at 4096px. */
private fun reencodeChatImage(
    raw: File,
    mime: String,
    cacheDir: File,
): ReencodedImage {
    val bounds = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }
    BitmapFactory.decodeFile(raw.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        throw SocialException(SocialFailure.ATTACHMENT_INVALID)
    }
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 4096 ||
        bounds.outHeight / (sample * 2) >= 4096
    ) {
        sample *= 2
    }
    val bitmap = BitmapFactory.decodeFile(
        raw.absolutePath,
        BitmapFactory.Options().apply { inSampleSize = sample },
    ) ?: throw SocialException(SocialFailure.ATTACHMENT_INVALID)
    try {
        val maxDim = maxOf(bitmap.width, bitmap.height)
        val scaled = if (maxDim > 4096) {
            val scale = 4096f / maxDim
            Bitmap.createScaledBitmap(
                bitmap,
                maxOf(1, (bitmap.width * scale).toInt()),
                maxOf(1, (bitmap.height * scale).toInt()),
                true,
            )
        } else {
            bitmap
        }
        val isPng = mime == "image/png"
        val out = File.createTempFile(
            "img-", if (isPng) ".png" else ".jpg", cacheDir,
        )
        val ok = FileOutputStream(out).use { stream ->
            scaled.compress(
                if (isPng) Bitmap.CompressFormat.PNG
                else Bitmap.CompressFormat.JPEG,
                92, stream,
            )
        }
        val outWidth = scaled.width
        val outHeight = scaled.height
        if (scaled !== bitmap) scaled.recycle()
        if (!ok || out.length() == 0L) {
            runCatching { out.delete() }
            throw SocialException(SocialFailure.ATTACHMENT_INVALID)
        }
        // Re-encoded size must still respect the image cap.
        validateChatFile(
            out.name, if (isPng) "image/png" else "image/jpeg",
            out.length(),
        )
        return ReencodedImage(
            file = out,
            mime = if (isPng) "image/png" else "image/jpeg",
            width = outWidth,
            height = outHeight,
        )
    } finally {
        bitmap.recycle()
    }
}

/**
 * Voice-note recorder: AAC in an MPEG-4 container (audio/mp4,
 * bucket-allowed, playable on web). Max duration is enforced by
 * the caller auto-stopping at [CHAT_MAX_VOICE_DURATION_MS] and by
 * MediaRecorder's own max-duration cap.
 */
internal class ChatVoiceRecorder {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L

    val isRecording: Boolean get() = recorder != null

    fun start(context: Context): Boolean {
        if (recorder != null) return false
        val dir = File(context.cacheDir, "chat-media").apply { mkdirs() }
        val file = File.createTempFile("voice-", ".m4a", dir)
        val created = if (Build.VERSION.SDK_INT >= 31) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            created.setAudioSource(MediaRecorder.AudioSource.MIC)
            created.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            created.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            created.setAudioSamplingRate(44_100)
            created.setAudioEncodingBitRate(64_000)
            created.setMaxDuration(CHAT_MAX_VOICE_DURATION_MS.toInt())
            created.setOutputFile(file.absolutePath)
            created.prepare()
            created.start()
            recorder = created
            outputFile = file
            startedAtMs = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            runCatching { created.release() }
            runCatching { file.delete() }
            false
        }
    }

    /** Stop and return (file, durationMs); null when not recording. */
    fun stop(): Pair<File, Long>? {
        val active = recorder ?: return null
        val file = outputFile
        val duration = System.currentTimeMillis() - startedAtMs
        recorder = null
        outputFile = null
        try {
            active.stop()
        } catch (e: Exception) {
            // Stopped too early / no valid data: discard honestly.
            runCatching { active.release() }
            file?.let { runCatching { it.delete() } }
            return null
        }
        runCatching { active.release() }
        if (file == null || file.length() == 0L) {
            file?.let { runCatching { it.delete() } }
            return null
        }
        return file to duration.coerceAtLeast(1L)
    }

    fun cancel() {
        val active = recorder ?: return
        recorder = null
        try {
            active.stop()
        } catch (e: Exception) {
            // Discarding anyway.
        }
        runCatching { active.release() }
        outputFile?.let { runCatching { it.delete() } }
        outputFile = null
    }
}

/** Voice upload source for a stopped recording file. */
internal fun voiceUploadSource(file: File, durationMs: Long) =
    ChatUploadSource(
        name = "voice-note.m4a",
        mime = "audio/mp4",
        sizeBytes = file.length(),
        durationMs = durationMs,
    ) { file.inputStream() }

