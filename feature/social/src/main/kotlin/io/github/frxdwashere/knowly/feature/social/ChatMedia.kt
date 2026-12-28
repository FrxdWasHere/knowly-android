package io.github.frxdwashere.knowly.feature.social

import android.content.Context
import io.github.frxdwashere.knowly.core.identity.AccountId
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Chat media (Track AD), mirroring web `chat-express.ts` +
 * `chat-attachments.ts` + `chat-actions.ts` (forward) +
 * `chat-organize.ts` (drafts) + `chat-logic.ts` (mentions),
 * audited against knowly-web-source e12f1dc.
 *
 * Server shape (web migrations + generated types):
 * - Private Supabase Storage bucket `chat-attachments`
 *   (50 MB bucket ceiling, allowed-MIME list), objects at
 *   `<thread-id>/<uploader-user-id>/<uuid>.<ext>`; thread members
 *   read via 1-hour signed URLs and upload into their own folder,
 *   only the uploader updates/deletes.
 * - `chat_messages.kind` (text/image/video/file/voice/sticker/gif),
 *   `attachment_url` holds a `chat-attachment://<path>` MARKER for
 *   private objects (never a URL), `sticker://<id>` for stickers,
 *   an https URL for GIFs / legacy pre-split public objects;
 *   `attachment_meta` jsonb {name,size_bytes,mime,duration_ms,
 *   width,height}; `forwarded_from` jsonb {sender_id,thread_id,
 *   message_id}. Body stays required: caption or a default label.
 * - Client caps: image 5 MB, video 50 MB, file 25 MB, voice
 *   10 MB / 5 min. Executables/scripts/web content are refused;
 *   plain files are stored as application/octet-stream (SEC-09)
 *   with the original MIME kept in meta; media extensions derive
 *   from the validated MIME type (SEC-34).
 * - GIF search needs a Tenor API key (web VITE_TENOR_API_KEY);
 *   Android has no such key configured, so there is no GIF picker
 *   here — received GIFs still render, and a picked .gif file
 *   sends as kind=image exactly like web classifyChatFile.
 */

/** Attachment details (`attachment_meta` jsonb, web shape). */
data class ChatAttachmentMeta(
    val name: String? = null,
    val sizeBytes: Long? = null,
    val mime: String? = null,
    val durationMs: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
)

/** Forward provenance (`forwarded_from` jsonb, web shape). */
data class ChatForwardedFrom(
    val senderId: AccountId,
    val threadId: String,
    val messageId: String,
)

const val CHAT_ATTACHMENT_BUCKET = "chat-attachments"
const val CHAT_ATTACHMENT_MARKER = "chat-attachment://"
const val CHAT_SIGNED_URL_TTL_SECONDS = 60 * 60
const val CHAT_MAX_IMAGE_BYTES: Long = 5L * 1024 * 1024
const val CHAT_MAX_VIDEO_BYTES: Long = 50L * 1024 * 1024
const val CHAT_MAX_FILE_BYTES: Long = 25L * 1024 * 1024
const val CHAT_MAX_VOICE_BYTES: Long = 10L * 1024 * 1024
const val CHAT_MAX_VOICE_DURATION_MS: Long = 5L * 60 * 1000

private val CHAT_IMAGE_TYPES =
    setOf("image/jpeg", "image/png", "image/webp", "image/gif")
private val CHAT_VIDEO_TYPES =
    setOf("video/mp4", "video/webm", "video/quicktime", "video/x-m4v")
private val CHAT_AUDIO_TYPES = setOf(
    "audio/webm", "audio/ogg", "audio/mp4", "audio/mpeg",
    "audio/wav", "audio/x-wav",
)

/** Extensions never accepted as a chat file (web SEC-09 list). */
private val CHAT_BLOCKED_EXTENSIONS = setOf(
    "exe", "bat", "cmd", "com", "scr", "msi", "apk", "appimage",
    "deb", "dmg", "sh", "ps1", "js", "jar", "vbs", "php", "py",
    "rb", "pl", "html", "htm", "xhtml", "xml", "svg", "hta",
    "mhtml",
)
private val CHAT_BLOCKED_TYPES = setOf(
    "text/html", "application/xhtml+xml", "image/svg+xml",
    "text/javascript", "application/javascript",
)

fun chatFileExtension(name: String): String =
    name.substringAfterLast('.', "").lowercase()

/** Which media kind a MIME type is; null = plain file (web). */
fun classifyChatFile(mime: String): String? {
    val type = mime.substringBefore(';').trim().lowercase()
    return when (type) {
        in CHAT_IMAGE_TYPES -> "image"
        in CHAT_VIDEO_TYPES -> "video"
        in CHAT_AUDIO_TYPES -> "voice"
        else -> null
    }
}

/** Byte cap for a classified kind (web validateChatFile). */
fun chatByteCap(kind: String): Long = when (kind) {
    "image" -> CHAT_MAX_IMAGE_BYTES
    "video" -> CHAT_MAX_VIDEO_BYTES
    "voice" -> CHAT_MAX_VOICE_BYTES
    else -> CHAT_MAX_FILE_BYTES
}

/**
 * Validate a picked file, returning its kind. Throws
 * [SocialException] with a specific failure so the UI can say
 * which limit was hit instead of a generic error.
 */
fun validateChatFile(name: String, mime: String, sizeBytes: Long): String {
    if (sizeBytes <= 0L) {
        throw SocialException(SocialFailure.ATTACHMENT_INVALID)
    }
    val type = mime.substringBefore(';').trim().lowercase()
    if (chatFileExtension(name) in CHAT_BLOCKED_EXTENSIONS ||
        type in CHAT_BLOCKED_TYPES
    ) {
        throw SocialException(SocialFailure.ATTACHMENT_BLOCKED_TYPE)
    }
    val kind = classifyChatFile(type) ?: "file"
    if (sizeBytes > chatByteCap(kind)) {
        throw SocialException(SocialFailure.ATTACHMENT_TOO_LARGE)
    }
    return kind
}

/** Storage extension from validated MIME (SEC-34), web parity. */
fun chatStorageExtension(name: String, mime: String): String {
    val byType = mapOf(
        "image/jpeg" to "jpg", "image/png" to "png",
        "image/webp" to "webp", "image/gif" to "gif",
        "video/mp4" to "mp4", "video/webm" to "webm",
        "video/quicktime" to "mov", "video/x-m4v" to "m4v",
        "audio/webm" to "webm", "audio/ogg" to "ogg",
        "audio/mp4" to "m4a", "audio/mpeg" to "mp3",
        "audio/wav" to "wav", "audio/x-wav" to "wav",
    )
    byType[mime.substringBefore(';').trim().lowercase()]?.let { return it }
    val fromName = chatFileExtension(name)
    return if (fromName.matches(Regex("[a-z0-9]{2,5}")) &&
        fromName !in CHAT_BLOCKED_EXTENSIONS
    ) {
        fromName
    } else {
        "bin"
    }
}

/** Content-Type stored in the bucket (SEC-09: files as downloads). */
fun chatStoredContentType(kind: String, mime: String): String =
    if (kind == "file") {
        "application/octet-stream"
    } else {
        mime.substringBefore(';').trim().lowercase()
    }

/** Default body for a media send with no caption (web labels). */
fun chatMediaDefaultBody(kind: String, meta: ChatAttachmentMeta?): String =
    when (kind) {
        "image" -> "📷 Photo"
        "video" -> "🎥 Video"
        "voice" -> "🎤 Voice note" +
            (meta?.durationMs?.let { " (${formatVoiceDuration(it)})" } ?: "")
        "file" -> meta?.name?.let { "📎 $it" } ?: "📎 File"
        "sticker" -> meta?.name?.let { "Sticker: $it" } ?: "Sticker"
        "gif" -> "GIF"
        else -> "Attachment"
    }

/** "1.5 MB", "842 KB", "12 B" (web formatFileSize). */
fun formatChatFileSize(bytes: Long): String = when {
    bytes < 0 -> "0 B"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> {
        val kb = bytes / 1024.0
        "${trimDecimal(kb, bytes % 1024L == 0L)} KB"
    }
    else -> "${trimDecimal(bytes / (1024.0 * 1024), false)} MB"
}

private fun trimDecimal(value: Double, whole: Boolean): String =
    if (whole) {
        value.toLong().toString()
    } else {
        String.format(java.util.Locale.US, "%.1f", value)
    }

/** 0:07, 1:05, 12:34 (web formatVoiceDuration). */
fun formatVoiceDuration(ms: Long): String {
    val totalSeconds = maxOf(0L, ms / 1000)
    return "${totalSeconds / 60}:" +
        (totalSeconds % 60).toString().padStart(2, '0')
}

/* ------------------------------------------------------------------ */
/* Attachment markers (web chat-attachments.ts)                        */
/* ------------------------------------------------------------------ */

fun chatAttachmentMarker(path: String): String =
    "$CHAT_ATTACHMENT_MARKER$path"

private val CHAT_UUID_LIKE = Regex(
    "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
    RegexOption.IGNORE_CASE,
)
private val CHAT_FILE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")

fun isChatUuid(value: String): Boolean = CHAT_UUID_LIKE.matches(value)

/**
 * The private-bucket path inside a marker, or null when not a
 * well-formed marker: exactly <thread-id>/<uploader-id>/<file>,
 * no traversal (web parseChatAttachmentMarker).
 */
fun parseChatAttachmentMarker(value: String?): String? {
    if (value == null || !value.startsWith(CHAT_ATTACHMENT_MARKER)) {
        return null
    }
    val path = value.removePrefix(CHAT_ATTACHMENT_MARKER)
        .substringBefore('?')
    val parts = path.split('/')
    if (parts.size != 3) return null
    val (threadId, uploaderId, fileName) = parts
    if (!isChatUuid(threadId) || !isChatUuid(uploaderId)) return null
    if (!CHAT_FILE_NAME.matches(fileName) || ".." in fileName) return null
    return path
}

/**
 * Storage path inside a legacy public chat-attachment URL
 * (pre-split `knowly-images/chat-attachments/...`), or null.
 * Only that prefix is ever returned, so deletion can never remove
 * banners/group icons (SEC-15).
 */
fun legacyChatAttachmentPath(url: String): String? {
    val marker = "/storage/v1/object/public/knowly-images/"
    val at = url.indexOf(marker)
    if (at == -1) return null
    val encoded = url.substring(at + marker.length).substringBefore('?')
    val path = runCatching {
        java.net.URLDecoder.decode(encoded, "UTF-8")
    }.getOrNull() ?: return null
    return path.takeIf { it.startsWith("chat-attachments/") }
}

/** True for an https URL safe to render/open (web SEC-36). */
fun isSafeChatHttpsUrl(value: String?): Boolean {
    if (value == null) return false
    val uri = runCatching { java.net.URI(value) }.getOrNull()
        ?: return false
    return uri.scheme == "https" && !uri.host.isNullOrBlank() &&
        uri.userInfo == null
}

/* ------------------------------------------------------------------ */
/* Stickers (web built-in pack: 24 local, zero network)                */
/* ------------------------------------------------------------------ */

data class ChatSticker(val id: String, val emoji: String, val label: String)

val CHAT_STICKERS: List<ChatSticker> = listOf(
    ChatSticker("party", "🥳", "Party"),
    ChatSticker("love", "😍", "In love"),
    ChatSticker("laugh", "🤣", "Laughing"),
    ChatSticker("cool", "😎", "Cool"),
    ChatSticker("mind-blown", "🤯", "Mind blown"),
    ChatSticker("pleading", "🥺", "Pleading"),
    ChatSticker("sleepy", "😴", "Sleepy"),
    ChatSticker("angry", "😡", "Angry"),
    ChatSticker("heart", "❤️", "Heart"),
    ChatSticker("fire", "🔥", "Fire"),
    ChatSticker("star", "⭐", "Star"),
    ChatSticker("trophy", "🏆", "Trophy"),
    ChatSticker("books", "📚", "Books"),
    ChatSticker("pencil", "✏️", "Pencil"),
    ChatSticker("bulb", "💡", "Idea"),
    ChatSticker("muscle", "💪", "Strong"),
    ChatSticker("pray", "🙏", "Please"),
    ChatSticker("clap", "👏", "Applause"),
    ChatSticker("thumbs-up", "👍", "Thumbs up"),
    ChatSticker("thumbs-down", "👎", "Thumbs down"),
    ChatSticker("eyes", "👀", "Looking"),
    ChatSticker("ghost", "👻", "Ghost"),
    ChatSticker("rocket", "🚀", "Rocket"),
    ChatSticker("sun", "🌞", "Sunny"),
)

fun findChatSticker(stickerId: String): ChatSticker? =
    CHAT_STICKERS.firstOrNull { it.id == stickerId }

/* ------------------------------------------------------------------ */
/* Mentions (web chat-logic.ts)                                        */
/* ------------------------------------------------------------------ */

data class ChatMentionQuery(val start: Int, val end: Int, val query: String)

/**
 * The @mention query at [caret]: an "@" at the start or after
 * whitespace, followed by non-space text up to the caret. Null
 * mid-word (emails) or after "@ ".
 */
fun parseChatMentionQuery(draft: String, caret: Int): ChatMentionQuery? {
    val end = caret.coerceIn(0, draft.length)
    val before = draft.substring(0, end)
    val at = before.lastIndexOf('@')
    if (at == -1) return null
    if (at > 0 && !before[at - 1].isWhitespace()) return null
    val query = before.substring(at + 1)
    if (query.any { it.isWhitespace() || it == '@' }) return null
    return ChatMentionQuery(at, end, query)
}

/** Replace the mention query with "@token "; returns text+caret. */
fun insertChatMention(
    draft: String,
    mention: ChatMentionQuery,
    token: String,
): Pair<String, Int> {
    val inserted = "@$token "
    val text = draft.substring(0, mention.start) + inserted +
        draft.substring(mention.end)
    return text to (mention.start + inserted.length)
}

/** Mentioned @usernames in order, deduped, lowercased (web). */
fun extractMentionedUsernames(body: String): List<String> {
    val seen = linkedSetOf<String>()
    for (match in Regex("(?:^|\\s)@([A-Za-z0-9_.-]{1,20})")
        .findAll(body)) {
        seen += match.groupValues[1].lowercase()
    }
    return seen.toList()
}

/**
 * Token inserted for a mention: claimed username, else the
 * display name collapsed to one token ("Mary Jane" -> "MaryJane")
 * so it still parses as a single @token (web Items 72-73).
 */
fun chatMentionToken(profile: SocialProfile): String {
    if (profile.username.isNotBlank()) return profile.username
    val collapsed = profile.displayName.replace(Regex("\\s+"), "")
    return collapsed.ifEmpty { "Someone" }
}

/* ------------------------------------------------------------------ */
/* Drafts (web chat-organize.ts: local-only, per thread)               */
/* ------------------------------------------------------------------ */

/** Minimal key-value seam so draft rules are JVM-testable. */
interface ChatDraftKeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
}

/**
 * Composer drafts, device-local like web localStorage. Keyed by
 * account + thread (web is per-browser-profile; Android can switch
 * accounts on one device, so another account must never inherit a
 * draft). Whitespace-only clears instead of storing a blank.
 */
class ChatDrafts(private val store: ChatDraftKeyValueStore) {
    fun save(accountId: AccountId, threadId: String, text: String) {
        val key = key(accountId, threadId)
        if (text.isBlank()) store.remove(key) else store.put(key, text)
    }

    fun read(accountId: AccountId, threadId: String): String? =
        store.get(key(accountId, threadId))?.takeIf { it.isNotBlank() }

    fun clear(accountId: AccountId, threadId: String) {
        store.remove(key(accountId, threadId))
    }

    private fun key(accountId: AccountId, threadId: String): String =
        "draft:${accountId.value}:$threadId"
}

/** SharedPreferences-backed drafts (private, device-only). */
class SharedPrefsChatDraftStore(context: Context) : ChatDraftKeyValueStore {
    private val prefs = context.getSharedPreferences(
        PREFS_NAME, Context.MODE_PRIVATE,
    )

    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    private companion object {
        const val PREFS_NAME = "chat_drafts"
    }
}

/* ------------------------------------------------------------------ */
/* Upload source + binary storage HTTP seam                            */
/* ------------------------------------------------------------------ */

/**
 * A picked/recorded file ready to upload. Bytes stream from
 * [open] (a cache temp file in the app) so a 50 MB video never
 * sits in memory; [sizeBytes] is the validated length.
 */
class ChatUploadSource(
    val name: String,
    val mime: String,
    val sizeBytes: Long,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
    val open: () -> InputStream,
) {
    companion object {
        fun ofBytes(
            name: String,
            mime: String,
            bytes: ByteArray,
            width: Int? = null,
            height: Int? = null,
            durationMs: Long? = null,
        ): ChatUploadSource = ChatUploadSource(
            name, mime, bytes.size.toLong(), width, height, durationMs,
        ) { bytes.inputStream() }
    }
}

/** Result of a bucket upload: the marker to store + meta. */
data class UploadedChatAttachment(
    val marker: String,
    val kind: String,
    val meta: ChatAttachmentMeta,
)

data class ChatStorageResponse(val status: Int, val body: ByteArray) {
    val isSuccess: Boolean get() = status in 200..299
    val bodyText: String get() = String(body, Charsets.UTF_8)
}

/**
 * Binary HTTP for Storage (the shared HttpExecutor is JSON-string
 * only and forces a JSON content type). Injectable so request
 * shape is unit-testable with zero network.
 */
interface ChatStorageHttp {
    suspend fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: InputStream?,
        contentLength: Long?,
        maxResponseBytes: Int,
    ): ChatStorageResponse
}

/**
 * HttpURLConnection implementation: https only, bounded timeouts,
 * response capped while reading. Redirects are followed manually
 * for GET only (signed URLs answer directly; an external GIF CDN
 * may redirect), https-to-https only, and Authorization/apikey
 * are stripped when the host changes so a redirect can never
 * bounce the session token to another origin.
 */
class UrlConnectionChatStorageHttp(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000,
) : ChatStorageHttp {
    override suspend fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: InputStream?,
        contentLength: Long?,
        maxResponseBytes: Int,
    ): ChatStorageResponse = withContext(Dispatchers.IO) {
        var currentUrl = url
        var currentHeaders = headers
        var redirects = 0
        var response: ChatStorageResponse? = null
        while (response == null) {
            val parsed = URL(currentUrl)
            require(parsed.protocol == "https") {
                "storage requests must be https"
            }
            val connection =
                (parsed.openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    instanceFollowRedirects = false
                    currentHeaders.forEach { (name, value) ->
                        setRequestProperty(name, value)
                    }
                    if (body != null) {
                        doOutput = true
                        if (contentLength != null && contentLength >= 0) {
                            setFixedLengthStreamingMode(contentLength)
                        } else {
                            setChunkedStreamingMode(64 * 1024)
                        }
                    }
                }
            try {
                if (body != null) {
                    connection.outputStream.use { out ->
                        body.use { it.copyTo(out, 64 * 1024) }
                    }
                }
                val status = connection.responseCode
                if (method == "GET" && status in REDIRECT_STATUSES &&
                    redirects < MAX_REDIRECTS
                ) {
                    val location = connection.getHeaderField("Location")
                    if (location != null) {
                        val next = URL(parsed, location)
                        if (next.protocol == "https") {
                            if (next.host != parsed.host) {
                                currentHeaders = currentHeaders.filterKeys {
                                    !it.equals("Authorization", true) &&
                                        !it.equals("apikey", true)
                                }
                            }
                            currentUrl = next.toString()
                            redirects++
                            continue
                        }
                    }
                }
                val stream = if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val bytes = stream?.use {
                    readCapped(it, maxResponseBytes)
                } ?: ByteArray(0)
                response = ChatStorageResponse(status, bytes)
            } finally {
                connection.disconnect()
            }
        }
        response!!
    }

    private fun readCapped(stream: InputStream, maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw IOException(
                    "storage response exceeds $maxBytes byte ceiling",
                )
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private companion object {
        val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
        const val MAX_REDIRECTS = 3
    }
}
