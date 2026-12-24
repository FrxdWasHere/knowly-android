package io.github.frxdwashere.knowly.core.identity

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BoundedReadsTest {

    private class TestKeyProvider : SessionKeyProvider {
        private val key: SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun key(): SecretKey = key
        override fun destroy() = Unit
    }

    @Test
    fun `capped stream read accepts at cap and refuses over`() {
        val bytes = ByteArray(1_000) { it.toByte() }
        assertArrayEquals(
            bytes,
            readStreamCapped(ByteArrayInputStream(bytes), bytes.size),
        )
        assertNull(readStreamCapped(ByteArrayInputStream(bytes), bytes.size - 1))
        assertEquals(
            0,
            readStreamCapped(ByteArrayInputStream(ByteArray(0)), 10)!!.size,
        )
    }

    @Test
    fun `capped stream read stops reading an endless stream at the cap`() {
        var consumed = 0L
        val endless = object : InputStream() {
            override fun read(): Int {
                consumed++
                return 0
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                consumed += length
                return length
            }
        }
        assertNull(readStreamCapped(endless, 64 * 1024))
        // Refused after at most cap + one buffer, never drained.
        assertTrue(consumed <= 64 * 1024 + 16 * 1024)
    }

    @Test
    fun `oversized response body fails closed as IOException`() {
        val body = ByteArrayInputStream(ByteArray(2_000) { 'x'.code.toByte() })
        try {
            readResponseBody(body, status = 200, maxBytes = 1_000)
            fail("expected HttpResponseTooLargeException")
        } catch (e: HttpResponseTooLargeException) {
            // Transports see a plain failed call, never a partial body.
            val asIo: IOException = e
            assertTrue(asIo.message!!.contains("ceiling"))
            assertEquals(200, e.status)
            assertEquals(1_000, e.maxBytes)
        }
        // At-cap bodies still decode.
        val exact = ByteArrayInputStream("ok".toByteArray(Charsets.UTF_8))
        assertEquals("ok", readResponseBody(exact, status = 200, maxBytes = 2))
    }

    @Test
    fun `http cap leaves headroom over the 10 MiB inline sync ceiling`() {
        assertTrue(
            IdentityLimits.MAX_HTTP_RESPONSE_BYTES > 10 * 1024 * 1024,
        )
    }

    @Test
    fun `oversized session file is corrupt not allocated, clear still deletes`() {
        val dir = Files.createTempDirectory("session-oversized").toFile()
        val file = File(dir, "session.bin")
        // Sparse 64 MiB: far past the 64 KiB cap.
        RandomAccessFile(file, "rw").use { it.setLength(64L * 1024 * 1024) }
        val store = FileSessionStore(file, AesGcmSessionCodec(TestKeyProvider()))
        try {
            store.load()
            fail("expected SessionCorruptException")
        } catch (e: SessionCorruptException) {
            assertTrue(e.message!!.contains("size cap"))
        }
        store.clear()
        assertFalse(file.exists())
        dir.deleteRecursively()
    }

    @Test
    fun `session file round trips under the cap`() {
        val dir = Files.createTempDirectory("session-roundtrip").toFile()
        val file = File(dir, "session.bin")
        val codec = AesGcmSessionCodec(TestKeyProvider())
        val session = Session(
            accountId = AccountId("acct-1"),
            email = "fred@example.com",
            accessToken = "access",
            refreshToken = "refresh",
            expiresAtEpochMs = 2_000L,
            authenticatedAtEpochMs = 1_000L,
        )
        FileSessionStore(file, codec).save(session)
        assertTrue(file.length() <= IdentityLimits.MAX_SESSION_FILE_BYTES)
        assertEquals(session, FileSessionStore(file, codec).load())
        dir.deleteRecursively()
    }

    @Test
    fun `oversized pending auth file is cleared and treated as absent`() {
        val dir = Files.createTempDirectory("pending-oversized").toFile()
        val file = File(dir, "pending-auth.bin")
        RandomAccessFile(file, "rw").use { it.setLength(8L * 1024 * 1024) }
        val store = FilePendingAuthStore(file, TestKeyProvider())
        assertNull(store.consume("anything"))
        assertFalse(file.exists())
        dir.deleteRecursively()
    }

    @Test
    fun `codec refuses to write what load would refuse`() {
        val codec = AesGcmSessionCodec(TestKeyProvider())
        val huge = Session(
            accountId = AccountId("acct-1"),
            email = "fred@example.com",
            accessToken = "x".repeat(IdentityLimits.MAX_SESSION_FILE_BYTES),
            refreshToken = "refresh",
            expiresAtEpochMs = 2_000L,
            authenticatedAtEpochMs = 1_000L,
        )
        try {
            codec.encrypt(huge)
            fail("expected refusal")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("too large"))
        }
        // And decrypt refuses oversized input before touching crypto.
        try {
            codec.decrypt(ByteArray(IdentityLimits.MAX_SESSION_FILE_BYTES + 1))
            fail("expected SessionCorruptException")
        } catch (e: SessionCorruptException) {
            assertTrue(e.message!!.contains("size cap"))
        }
    }
}
