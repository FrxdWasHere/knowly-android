package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Track AD chat media: web-parity validation/markers/stickers/
 * mentions/drafts, fake-bucket upload->message->forward->unsend,
 * and Supabase Storage request shape via a recording
 * [ChatStorageHttp] (zero network).
 */
class ChatMediaTest {
    private val me = AccountId("me")
    private val friend = AccountId("friend")
    private val other = AccountId("other")
    // Real clock: repository unsend window reads wall time.
    private var now = System.currentTimeMillis()

    private fun fake(): FakeSocialTransport {
        val fake = FakeSocialTransport(clock = { now })
        fake.seedProfile(SocialProfile(me, "Me", "me"))
        fake.seedProfile(SocialProfile(friend, "Friend", "friend"))
        fake.seedProfile(SocialProfile(other, "Other", "other"))
        fake.seedFriendship(me, friend, FriendshipState.ACCEPTED)
        fake.seedFriendship(me, other, FriendshipState.ACCEPTED)
        fake.seedThread(
            ChatThread("t1", "Friend", listOf(me, friend), isGroup = false),
        )
        fake.seedThread(
            ChatThread("t2", "Other", listOf(me, other), isGroup = false),
        )
        return fake
    }

    private fun repository(transport: FakeSocialTransport) =
        SocialRepository(
            transport = transport,
            gates = FeatureGates.closed(),
            config = null,
            profileProvider = { ProfileKind.ACCOUNT },
            sessionProvider = {
                Session(
                    accountId = me,
                    email = "me@example.com",
                    accessToken = "fake-access",
                    refreshToken = "fake-refresh",
                    expiresAtEpochMs = Long.MAX_VALUE / 2,
                    authenticatedAtEpochMs = 0L,
                )
            },
            allowFakeTransportWithoutEvidence = true,
        )

    @Test fun validationMirrorsWebCapsAndBlocks() {
        assertEquals("image", validateChatFile("a.jpg", "image/jpeg", 10))
        assertEquals("video", validateChatFile("a.mp4", "video/mp4", 10))
        assertEquals("voice", validateChatFile("a.m4a", "audio/mp4", 10))
        assertEquals("file", validateChatFile("a.pdf", "application/pdf", 10))
        assertEquals(
            "image",
            validateChatFile("a.gif", "image/gif", 10),
        )
        fun failure(name: String, mime: String, size: Long) =
            try {
                validateChatFile(name, mime, size)
                fail("expected refusal for $name")
                SocialFailure.UNKNOWN
            } catch (e: SocialException) {
                e.failure
            }
        assertEquals(
            SocialFailure.ATTACHMENT_TOO_LARGE,
            failure("a.jpg", "image/jpeg", CHAT_MAX_IMAGE_BYTES + 1),
        )
        assertEquals(
            SocialFailure.ATTACHMENT_TOO_LARGE,
            failure("a.mp4", "video/mp4", CHAT_MAX_VIDEO_BYTES + 1),
        )
        assertEquals(
            SocialFailure.ATTACHMENT_TOO_LARGE,
            failure("a.pdf", "application/pdf", CHAT_MAX_FILE_BYTES + 1),
        )
        assertEquals(
            SocialFailure.ATTACHMENT_TOO_LARGE,
            failure("a.m4a", "audio/mp4", CHAT_MAX_VOICE_BYTES + 1),
        )
        assertEquals(
            SocialFailure.ATTACHMENT_BLOCKED_TYPE,
            failure("a.apk", "application/octet-stream", 10),
        )
        assertEquals(
            SocialFailure.ATTACHMENT_BLOCKED_TYPE,
            failure("a.html", "text/html", 10),
        )
        assertEquals(
            SocialFailure.ATTACHMENT_BLOCKED_TYPE,
            failure("a.svg", "image/svg+xml", 10),
        )
        assertEquals(
            SocialFailure.ATTACHMENT_INVALID,
            failure("a.jpg", "image/jpeg", 0),
        )
        // SEC-34/09: extension from MIME, files stored as downloads.
        assertEquals("jpg", chatStorageExtension("photo.html", "image/jpeg"))
        assertEquals("pdf", chatStorageExtension("notes.PDF", "application/pdf"))
        assertEquals("bin", chatStorageExtension("notes", "application/pdf"))
        assertEquals(
            "application/octet-stream",
            chatStoredContentType("file", "application/pdf"),
        )
        assertEquals("image/png", chatStoredContentType("image", "image/png"))
    }

    @Test fun markerParsingIsStrict() {
        val thread = "123e4567-e89b-12d3-a456-426614174000"
        val user = "123e4567-e89b-12d3-a456-426614174001"
        val marker = chatAttachmentMarker("$thread/$user/abc.jpg")
        assertEquals("$thread/$user/abc.jpg", parseChatAttachmentMarker(marker))
        assertNull(parseChatAttachmentMarker("https://x.example/a.jpg"))
        assertNull(parseChatAttachmentMarker("chat-attachment://../etc/passwd"))
        assertNull(parseChatAttachmentMarker("chat-attachment://t1/me/a.jpg"))
        assertNull(
            parseChatAttachmentMarker(
                "chat-attachment://$thread/$user/a/b.jpg",
            ),
        )
        assertNull(
            parseChatAttachmentMarker(
                "chat-attachment://$thread/$user/..jpg",
            ),
        )
        assertEquals(
            "chat-attachments/t1/a.pdf",
            legacyChatAttachmentPath(
                "https://x.supabase.co/storage/v1/object/public/" +
                    "knowly-images/chat-attachments/t1/a.pdf",
            ),
        )
        assertNull(
            legacyChatAttachmentPath(
                "https://x.supabase.co/storage/v1/object/public/" +
                    "knowly-images/banners/u1/a.jpg",
            ),
        )
        assertTrue(isSafeChatHttpsUrl("https://example.com/a.gif"))
        assertFalse(isSafeChatHttpsUrl("http://example.com/a.gif"))
        assertFalse(isSafeChatHttpsUrl("javascript:alert(1)"))
    }

    @Test fun stickersMentionsAndFormatting() {
        assertEquals(24, CHAT_STICKERS.size)
        assertEquals("🥳", findChatSticker("party")?.emoji)
        assertNull(findChatSticker("nope"))
        assertEquals(
            "📷 Photo", chatMediaDefaultBody("image", null),
        )
        assertEquals(
            "🎤 Voice note (1:05)",
            chatMediaDefaultBody(
                "voice", ChatAttachmentMeta(durationMs = 65_000),
            ),
        )
        assertEquals("842 KB", formatChatFileSize(842 * 1024))
        assertEquals("1.5 MB", formatChatFileSize(1_572_864))
        assertEquals("0:07", formatVoiceDuration(7_000))

        val query = parseChatMentionQuery("hi @fr", 6)
        assertEquals(ChatMentionQuery(3, 6, "fr"), query)
        assertNull(parseChatMentionQuery("mail a@b", 8))
        assertNull(parseChatMentionQuery("hi @ fr", 7))
        assertEquals(
            "hi @friend " to 11,
            insertChatMention("hi @fr", query!!, "friend"),
        )
        assertEquals(
            listOf("friend", "maryjane"),
            extractMentionedUsernames("@friend hi @MaryJane @friend"),
        )
        assertEquals(
            "maryjane",
            chatMentionToken(
                SocialProfile(me, "Mary Jane", ""),
            ).lowercase(),
        )
        assertEquals(
            "claimed",
            chatMentionToken(SocialProfile(me, "Mary Jane", "claimed")),
        )
    }

    @Test fun draftsPersistPerAccountAndThread() {
        val backing = mutableMapOf<String, String>()
        val store = object : ChatDraftKeyValueStore {
            override fun get(key: String) = backing[key]
            override fun put(key: String, value: String) {
                backing[key] = value
            }
            override fun remove(key: String) {
                backing.remove(key)
            }
        }
        val drafts = ChatDrafts(store)
        drafts.save(me, "t1", "hello draft")
        assertEquals("hello draft", drafts.read(me, "t1"))
        assertNull(drafts.read(friend, "t1"))
        assertNull(drafts.read(me, "t2"))
        // Whitespace-only clears instead of storing a blank.
        drafts.save(me, "t1", "   ")
        assertNull(drafts.read(me, "t1"))
        drafts.save(me, "t1", "again")
        drafts.clear(me, "t1")
        assertNull(drafts.read(me, "t1"))
    }

    @Test fun uploadSendForwardUnsendThroughFakeBucket() = runBlocking {
        val transport = fake()
        val repo = repository(transport)
        val bytes = byteArrayOf(1, 2, 3, 4)
        val sent = repo.sendChatMedia(
            "t1",
            ChatUploadSource.ofBytes("photo.jpg", "image/jpeg", bytes, 4, 3),
            caption = "look",
        )
        assertEquals("image", sent.kind)
        assertEquals("look", sent.body)
        assertTrue(
            sent.attachmentId!!.startsWith("chat-attachment://t1/me/"),
        )
        assertEquals("photo.jpg", sent.attachmentMeta?.name)
        assertEquals(4L, sent.attachmentMeta?.sizeBytes)
        // Member can fetch bytes; non-member cannot.
        assertTrue(
            repo.fetchAttachmentThumbnail(sent)!!.contentEquals(bytes),
        )
        assertNull(
            transport.fetchChatAttachmentBytes(
                other, sent.attachmentId, 1024, "tok",
            ),
        )
        assertNull(
            transport.resolveChatAttachmentUrl(
                other, sent.attachmentId, "tok",
            ),
        )

        // Forward copies the object into the destination thread.
        val forwarded = repo.forwardMessage(sent, "t2")
        assertEquals("t2", forwarded.threadId)
        assertEquals(sent.id, forwarded.forwardedFrom?.messageId)
        assertEquals(me, forwarded.forwardedFrom?.senderId)
        assertTrue(
            forwarded.attachmentId!!.startsWith("chat-attachment://t2/me/"),
        )
        assertTrue(
            transport.fetchChatAttachmentBytes(
                other, forwarded.attachmentId, 1024, "tok",
            )!!.contentEquals(bytes),
        )

        // Unsend deletes the file first, then the row; the
        // forwarded copy is a separate object and survives.
        repo.unsendMessage(sent)
        assertTrue(repo.messages("t1").isEmpty())
        assertNull(repo.fetchAttachmentThumbnail(sent))
        assertTrue(
            transport.fetchChatAttachmentBytes(
                other, forwarded.attachmentId, 1024, "tok",
            )!!.contentEquals(bytes),
        )
        Unit
    }

    @Test fun stickerVoiceAndRefusals() = runBlocking {
        val repo = repository(fake())
        val sticker = repo.sendChatSticker("t1", "party")
        assertEquals("sticker", sticker.kind)
        assertEquals("sticker://party", sticker.attachmentId)
        assertEquals("Sticker: Party", sticker.body)
        try {
            repo.sendChatSticker("t1", "nope")
            fail("unknown sticker must refuse")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.ATTACHMENT_INVALID, e.failure)
        }
        val voice = repo.sendVoiceNote(
            "t1",
            ChatUploadSource.ofBytes(
                "voice-note.m4a", "audio/mp4", byteArrayOf(9, 9),
            ),
            durationMs = 65_000,
        )
        assertEquals("voice", voice.kind)
        assertEquals("🎤 Voice note (1:05)", voice.body)
        assertEquals(65_000L, voice.attachmentMeta?.durationMs)
        try {
            repo.sendVoiceNote(
                "t1",
                ChatUploadSource.ofBytes(
                    "voice-note.m4a", "audio/mp4", byteArrayOf(9),
                ),
                durationMs = CHAT_MAX_VOICE_DURATION_MS + 1,
            )
            fail("over-long voice note must refuse")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.ATTACHMENT_INVALID, e.failure)
        }
        try {
            repo.sendChatMedia(
                "t1",
                ChatUploadSource.ofBytes(
                    "evil.apk", "application/octet-stream",
                    byteArrayOf(1),
                ),
            )
            fail("blocked type must refuse")
        } catch (e: SocialException) {
            assertEquals(
                SocialFailure.ATTACHMENT_BLOCKED_TYPE, e.failure,
            )
        }
        Unit
    }

    /** Recording storage HTTP: routes by URL, zero network. */
    private class RecordingStorageHttp : ChatStorageHttp {
        data class Call(
            val method: String,
            val url: String,
            val headers: Map<String, String>,
            val body: ByteArray?,
        )

        val calls = mutableListOf<Call>()
        var responder: (Call) -> ChatStorageResponse = {
            ChatStorageResponse(200, "{}".toByteArray())
        }

        override suspend fun execute(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: InputStream?,
            contentLength: Long?,
            maxResponseBytes: Int,
        ): ChatStorageResponse {
            val call = Call(method, url, headers, body?.readBytes())
            calls += call
            return responder(call)
        }
    }

    @Test fun supabaseStorageRequestShape() = runBlocking {
        val thread = "123e4567-e89b-12d3-a456-426614174000"
        val user = AccountId("123e4567-e89b-12d3-a456-426614174001")
        val storage = RecordingStorageHttp()
        val restCalls = mutableListOf<HttpRequest>()
        val transport = SupabaseSocialTransport(
            CloudConfig(
                "https://example.supabase.co", "sb_publishable_test",
            ),
            FeatureGates.live(),
            object : HttpExecutor {
                override suspend fun execute(
                    request: HttpRequest,
                ): HttpResponse {
                    restCalls += request
                    return HttpResponse(
                        201,
                        """[{"id":"m1","thread_id":"$thread",""" +
                            """"sender_id":"${user.value}","body":"📷 Photo",""" +
                            """"created_at":"2026-12-29T00:00:00Z",""" +
                            """"kind":"image"}]""",
                    )
                }
            },
            storage,
        )

        // Upload: private bucket, own-folder path, MIME content
        // type, no upsert, session bearer (never a service key).
        val uploaded = transport.uploadChatAttachment(
            user, thread,
            ChatUploadSource.ofBytes(
                "photo.jpg", "image/jpeg", byteArrayOf(1, 2, 3),
            ),
            "token",
        )
        val upload = storage.calls.single()
        assertEquals("POST", upload.method)
        assertTrue(
            upload.url.startsWith(
                "https://example.supabase.co/storage/v1/object/" +
                    "chat-attachments/$thread/${user.value}/",
            ),
        )
        assertTrue(upload.url.endsWith(".jpg"))
        assertEquals("image/jpeg", upload.headers["Content-Type"])
        assertEquals("false", upload.headers["x-upsert"])
        assertEquals("Bearer token", upload.headers["Authorization"])
        assertTrue(upload.body!!.contentEquals(byteArrayOf(1, 2, 3)))
        assertEquals(
            "chat-attachment://" +
                upload.url.substringAfter("chat-attachments/"),
            uploaded.marker,
        )

        // Plain files store as octet-stream (SEC-09).
        storage.calls.clear()
        transport.uploadChatAttachment(
            user, thread,
            ChatUploadSource.ofBytes(
                "notes.pdf", "application/pdf", byteArrayOf(1),
            ),
            "token",
        )
        assertEquals(
            "application/octet-stream",
            storage.calls.single().headers["Content-Type"],
        )

        // Message insert carries kind/marker/meta columns.
        transport.sendMessage(
            me = user, threadId = thread, body = "📷 Photo",
            clientMutationId = "mut-1", accessToken = "token",
            kind = "image", attachmentUrl = uploaded.marker,
            attachmentMeta = uploaded.meta,
        )
        val insert = restCalls.single().body!!
        assertTrue(insert.contains("\"kind\":\"image\""))
        assertTrue(insert.contains(uploaded.marker))
        assertTrue(insert.contains("\"attachment_meta\""))
        assertTrue(insert.contains("\"size_bytes\":3"))

        // Signed URL exchange + cache (second resolve: no call).
        storage.calls.clear()
        storage.responder = {
            ChatStorageResponse(
                200,
                ("""{"signedURL":"/object/sign/chat-attachments/""" +
                    """x?token=abc"}""").toByteArray(),
            )
        }
        val signed = transport.resolveChatAttachmentUrl(
            user, uploaded.marker, "token",
        )
        assertEquals(
            "https://example.supabase.co/storage/v1/object/sign/" +
                "chat-attachments/x?token=abc",
            signed,
        )
        assertEquals(
            signed,
            transport.resolveChatAttachmentUrl(
                user, uploaded.marker, "token",
            ),
        )
        assertEquals(1, storage.calls.size)
        assertTrue(
            storage.calls.single().url.contains(
                "/storage/v1/object/sign/chat-attachments/",
            ),
        )
        assertTrue(
            String(storage.calls.single().body!!)
                .contains("\"expiresIn\":3600"),
        )

        // Bucket-not-set-up maps to the honest unavailable failure.
        storage.responder = {
            ChatStorageResponse(
                404, """{"message":"Bucket not found"}""".toByteArray(),
            )
        }
        try {
            transport.uploadChatAttachment(
                user, thread,
                ChatUploadSource.ofBytes(
                    "photo.jpg", "image/jpeg", byteArrayOf(1),
                ),
                "token",
            )
            fail("missing bucket must refuse")
        } catch (e: SocialException) {
            assertEquals(
                SocialFailure.ATTACHMENT_UNAVAILABLE, e.failure,
            )
        }

        // Delete verifies absence when remove returns empty.
        storage.calls.clear()
        storage.responder = { call ->
            if (call.method == "DELETE") {
                ChatStorageResponse(200, "[]".toByteArray())
            } else {
                ChatStorageResponse(200, "[]".toByteArray())
            }
        }
        assertTrue(
            transport.deleteChatAttachmentFile(
                user, uploaded.marker, "token",
            ),
        )
        assertEquals(
            listOf("DELETE", "POST"),
            storage.calls.map { it.method },
        )
        Unit
    }
}
