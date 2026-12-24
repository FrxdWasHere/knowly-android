package io.github.frxdwashere.knowly.core.identity

import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/**
 * Production [PendingAuthStore]: the PKCE verifier + state for an
 * in-flight confirmation/reset flow, encrypted with AES-256-GCM under
 * the same Keystore key as the session (see SessionStore.kt), in a
 * file the integration layer places in `Context.noBackupFilesDir`.
 *
 * Persistence matters: the user leaves the app to open the email link,
 * and Android may kill the process meanwhile. An in-memory verifier
 * would make every such link fail. Consumption deletes the file
 * before returning, so a replayed link finds nothing; a flow/state mismatch
 * does not consume, so a hostile link cannot burn the legitimate flow.
 * Corrupt/undecryptable contents are cleared and treated as absent —
 * the user simply requests a fresh link.
 */
class FilePendingAuthStore(
    private val file: File,
    private val keyProvider: SessionKeyProvider,
) : PendingAuthStore {

    @Synchronized
    override fun save(pending: PendingAuth) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(encrypt(pending))
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    @Synchronized
    override fun consume(state: String): PendingAuth? =
        consumeMatching { pending -> stateMatches(pending.state, state) }

    @Synchronized
    override fun consumeForFlow(flow: AuthFlow, state: String?): PendingAuth? =
        consumeMatching { pending ->
            pending.flow == flow &&
                (state == null || stateMatches(pending.state, state))
        }

    private fun consumeMatching(match: (PendingAuth) -> Boolean): PendingAuth? {
        val pending = load() ?: return null
        if (!match(pending)) return null
        clear()
        return pending
    }

    private fun stateMatches(expected: String, presented: String): Boolean =
        MessageDigest.isEqual(
            expected.toByteArray(Charsets.US_ASCII),
            presented.toByteArray(Charsets.US_ASCII),
        )

    @Synchronized
    override fun clear() {
        if (file.exists()) {
            runCatching {
                wipeFileCapped(file, IdentityLimits.MAX_PENDING_AUTH_FILE_BYTES)
            }
            file.delete()
        }
        File(file.parentFile, file.name + ".tmp").delete()
    }

    private fun load(): PendingAuth? {
        if (!file.exists()) return null
        return try {
            // Capped while reading; oversized is corrupt, cleared
            // by the catch below like any undecryptable contents.
            val bytes = readFileCapped(
                file, IdentityLimits.MAX_PENDING_AUTH_FILE_BYTES,
            ) ?: throw IllegalStateException("pending auth exceeds size cap")
            decrypt(bytes)
        } catch (e: Exception) {
            clear()
            null
        }
    }

    private fun encrypt(pending: PendingAuth): ByteArray {
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.key(), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(AAD)
        val encoder = Base64.getUrlEncoder().withoutPadding()
        fun field(value: String) = encoder.encodeToString(value.toByteArray(Charsets.UTF_8))
        val plaintext = listOf(
            pending.flow.name,
            field(pending.verifier),
            field(pending.state),
            pending.createdAtEpochMs.toString(),
        ).joinToString("\n")
        val bytes = MAGIC + iv + cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        // Never write a file load() would refuse as oversized.
        require(bytes.size <= IdentityLimits.MAX_PENDING_AUTH_FILE_BYTES) {
            "pending auth too large to store"
        }
        return bytes
    }

    private fun decrypt(bytes: ByteArray): PendingAuth {
        require(bytes.size <= IdentityLimits.MAX_PENDING_AUTH_FILE_BYTES) {
            "pending auth exceeds size cap"
        }
        require(bytes.size > MAGIC.size + IV_BYTES + 16) { "pending auth truncated" }
        require(bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            "pending auth has unknown format"
        }
        val iv = bytes.copyOfRange(MAGIC.size, MAGIC.size + IV_BYTES)
        val ciphertext = bytes.copyOfRange(MAGIC.size + IV_BYTES, bytes.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider.key(), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(AAD)
        val lines = String(cipher.doFinal(ciphertext), Charsets.UTF_8).split('\n')
        require(lines.size == 4) { "pending auth fields malformed" }
        val decoder = Base64.getUrlDecoder()
        fun field(index: Int) = String(decoder.decode(lines[index]), Charsets.UTF_8)
        return PendingAuth(
            flow = AuthFlow.valueOf(lines[0]),
            verifier = field(1),
            state = field(2),
            createdAtEpochMs = lines[3].toLong(),
        )
    }

    private companion object {
        val MAGIC = "KNP1".toByteArray(Charsets.US_ASCII)
        val AAD = "knowly-pending-auth-v1".toByteArray(Charsets.UTF_8)
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
