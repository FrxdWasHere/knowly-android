package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.IdentityLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SyncCodecTest {

    @Test
    fun `chunk download page fits the http response cap`() {
        // Worst-case row: full chunk base64 + JSON overhead. A full
        // page must stay under the executor's fail-closed cap or
        // large-library downloads would be refused mid-sync.
        val rowBytes = SyncLimits.CHUNK_BYTES * 4 / 3 + 1_024
        assertTrue(
            SyncLimits.DOWNLOAD_PAGE * rowBytes <
                IdentityLimits.MAX_HTTP_RESPONSE_BYTES,
        )
        // Inline/plain snapshot rows (10 MiB ceiling) fit too.
        assertTrue(
            SyncLimits.MAX_INLINE_BYTES <
                IdentityLimits.MAX_HTTP_RESPONSE_BYTES,
        )
    }

    @Test
    fun `multi-chunk round trip`() {
        // Incompressible-ish payload spanning several 512 KiB chunks.
        val random = java.util.Random(42)
        val payload = buildString {
            append("{\"decks\":[")
            repeat(40_000) { i ->
                if (i > 0) append(',')
                append("{\"id\":").append(i).append(",\"noise\":\"")
                repeat(24) { append('a' + random.nextInt(26)) }
                append("\"}")
            }
            append("]}")
        }
        val raw = payload.toByteArray(Charsets.UTF_8)
        val encoded = SyncCodec.encode(raw, "gen-1")
        assertTrue("expected multiple chunks", encoded.chunks.size > 1)
        assertEquals(raw.size.toLong(), encoded.manifest.rawBytes)
        assertEquals(SyncCodec.sha256Hex(raw), encoded.manifest.sha256)
        val decoded = SyncCodec.decode(encoded.manifest, encoded.chunks)
        assertTrue(raw.contentEquals(decoded))
    }

    @Test
    fun `corruption is refused`() {
        val raw = """{"decks":[{"title":"Biology"}]}""".toByteArray()
        val encoded = SyncCodec.encode(raw, "gen-1")
        val corrupt = encoded.chunks.map { it.copyOf() }
        corrupt[0][corrupt[0].size - 5] =
            (corrupt[0][corrupt[0].size - 5] + 1).toByte()
        try {
            SyncCodec.decode(encoded.manifest, corrupt)
            fail("corrupt chunk must be refused")
        } catch (expected: SyncCorruptionException) {
            // expected
        }
        try {
            SyncCodec.decode(encoded.manifest, encoded.chunks.drop(1))
            fail("missing chunk must be refused")
        } catch (expected: SyncCorruptionException) {
            // expected
        }
        val wrongHash = encoded.manifest.copy(sha256 = "0".repeat(64))
        try {
            SyncCodec.decode(wrongHash, encoded.chunks)
            fail("hash mismatch must be refused")
        } catch (expected: SyncCorruptionException) {
            // expected
        }
    }

    @Test
    fun `manifest payload parses back and unknown versions refuse`() {
        val raw = """{"decks":[]}""".toByteArray()
        val encoded = SyncCodec.encode(raw, "gen-9")
        val payload = SyncCodec.manifestPayload(encoded.manifest)
        val parsed = SyncCodec.parsePayload(payload, Revision(123))
        assertTrue(parsed is RemoteSnapshot.Chunked)
        assertEquals("gen-9", (parsed as RemoteSnapshot.Chunked).manifest.generation)

        val future = payload.replace("\"__knowly_sync\":2", "\"__knowly_sync\":99")
        assertTrue(
            SyncCodec.parsePayload(future, Revision(123)) is RemoteSnapshot.Unknown,
        )
        // Format 1 plain snapshot still reads.
        assertTrue(
            SyncCodec.parsePayload("""{"decks":[]}""", Revision(1))
                is RemoteSnapshot.Plain,
        )
        // Garbage refuses rather than guessing.
        assertTrue(
            SyncCodec.parsePayload("not json", Revision(1)) is RemoteSnapshot.Unknown,
        )
    }

    @Test
    fun `device-local fields are stripped recursively`() {
        val json = """{"decks":[{"title":"Bio","potatoMode":true}],""" +
            """"settings":{"deviceId":"abc","theme":"dark","isDemo":false}}"""
        val stripped = SyncGuards.stripDeviceLocal(json)
        assertFalse(stripped.contains("potatoMode"))
        assertFalse(stripped.contains("deviceId"))
        assertFalse(stripped.contains("isDemo"))
        assertTrue(stripped.contains("Biology".substring(0, 3)))
        assertTrue(stripped.contains("dark"))
    }

    @Test
    fun `guards catch empty shrink and account mismatch`() {
        assertTrue(
            GuardViolation.EMPTY_LOCAL in SyncGuards.checkPush(
                "{}", null, "acct-1", remoteRawBytes = null,
            ),
        )
        assertTrue(
            GuardViolation.SUSPICIOUS_SHRINK in SyncGuards.checkPush(
                """{"decks":[1]}""", null, "acct-1", remoteRawBytes = 10_000_000,
            ),
        )
        assertTrue(
            GuardViolation.ACCOUNT_MISMATCH in SyncGuards.checkPush(
                """{"decks":[1]}""", "acct-2", "acct-1", remoteRawBytes = null,
            ),
        )
        assertTrue(
            SyncGuards.checkPush(
                """{"decks":[1,2,3]}""", "acct-1", "acct-1", remoteRawBytes = 100,
            ).isEmpty(),
        )
    }
}
