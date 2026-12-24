package io.github.frxdwashere.knowly.core.identity

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Session persistence: refresh token + PKCE material encrypted with
 * AES-256-GCM under an Android Keystore key (audit §5.3). Plaintext
 * SDK-default persistence is a ship-blocker; deprecated
 * EncryptedSharedPreferences is not used. Ciphertext lives in
 * app-private no-backup storage, so a backup restore can restore a
 * library but never a session.
 *
 * The codec is plain JVM crypto so it is unit-testable; only the key
 * provider touches Android (AndroidKeystoreSessionKeyProvider).
 */

interface SessionKeyProvider {
    /** Returns the wrapping key, creating it on first use. */
    fun key(): SecretKey

    /** Drops the key (sign-out-everywhere / deletion / invalidation). */
    fun destroy()
}

class SessionCorruptException(message: String) : Exception(message)

/**
 * Wire format: magic "KNS1" | accountIdLen(1) | accountId | iv(12) |
 * AES-GCM ciphertext. The account id + format version are the GCM
 * associated data, so ciphertext cannot be transplanted between
 * accounts or format versions. The account id itself is not secret;
 * every token field is inside the ciphertext.
 */
class AesGcmSessionCodec(private val keyProvider: SessionKeyProvider) {

    fun encrypt(session: Session): ByteArray {
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider.key(), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad(session.accountId))
        val plaintext = encodeFields(session).toByteArray(Charsets.UTF_8)
        val ciphertext = cipher.doFinal(plaintext)
        val account = session.accountId.value.toByteArray(Charsets.UTF_8)
        require(account.size <= 255) { "account id too long to store" }
        val bytes = MAGIC + byteArrayOf(account.size.toByte()) + account + iv + ciphertext
        // Never write a file load() would refuse as oversized.
        require(bytes.size <= IdentityLimits.MAX_SESSION_FILE_BYTES) {
            "session too large to store"
        }
        return bytes
    }

    /** Throws [SessionCorruptException] on any tamper/corruption/invalidation. */
    fun decrypt(bytes: ByteArray): Session {
        try {
            if (bytes.size > IdentityLimits.MAX_SESSION_FILE_BYTES) {
                throw SessionCorruptException("stored session exceeds size cap")
            }
            if (bytes.size < MAGIC.size + 1 + IV_BYTES + 16) {
                throw SessionCorruptException("stored session is truncated")
            }
            if (!bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
                throw SessionCorruptException("stored session has unknown format")
            }
            val accountLen = bytes[MAGIC.size].toInt() and 0xFF
            val accountStart = MAGIC.size + 1
            val ivStart = accountStart + accountLen
            if (bytes.size < ivStart + IV_BYTES + 16) {
                throw SessionCorruptException("stored session is truncated")
            }
            val accountId = AccountId(
                String(bytes.copyOfRange(accountStart, ivStart), Charsets.UTF_8),
            )
            val iv = bytes.copyOfRange(ivStart, ivStart + IV_BYTES)
            val ciphertext = bytes.copyOfRange(ivStart + IV_BYTES, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keyProvider.key(), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(aad(accountId))
            val plaintext = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
            val session = decodeFields(plaintext)
            if (session.accountId != accountId) {
                throw SessionCorruptException("stored session account mismatch")
            }
            return session
        } catch (e: SessionCorruptException) {
            throw e
        } catch (e: Exception) {
            // AEAD failure, invalidated Keystore key, malformed fields:
            // all mean clean re-auth, library intact.
            throw SessionCorruptException("stored session cannot be opened: ${e.javaClass.simpleName}")
        }
    }

    private fun aad(accountId: AccountId): ByteArray =
        "knowly-session-v1|${accountId.value}".toByteArray(Charsets.UTF_8)

    private fun encodeFields(session: Session): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        fun field(value: String) = encoder.encodeToString(value.toByteArray(Charsets.UTF_8))
        return listOf(
            field(session.accountId.value),
            field(session.email),
            field(session.accessToken),
            field(session.refreshToken),
            session.expiresAtEpochMs.toString(),
            session.authenticatedAtEpochMs.toString(),
        ).joinToString("\n")
    }

    private fun decodeFields(plaintext: String): Session {
        val lines = plaintext.split('\n')
        if (lines.size != 6) throw SessionCorruptException("stored session fields malformed")
        val decoder = Base64.getUrlDecoder()
        fun field(index: Int) = String(decoder.decode(lines[index]), Charsets.UTF_8)
        return Session(
            accountId = AccountId(field(0)),
            email = field(1),
            accessToken = field(2),
            refreshToken = field(3),
            expiresAtEpochMs = lines[4].toLong(),
            authenticatedAtEpochMs = lines[5].toLong(),
        )
    }

    private companion object {
        val MAGIC = byteArrayOf('K'.code.toByte(), 'N'.code.toByte(), 'S'.code.toByte(), '1'.code.toByte())
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

interface SessionStore {
    /** Null when signed out. Throws [SessionCorruptException] when unreadable. */
    fun load(): Session?
    fun save(session: Session)
    fun clear()
}

/** Ciphertext-only in-memory store for tests and previews. */
class InMemorySessionStore(private val codec: AesGcmSessionCodec) : SessionStore {
    private var ciphertext: ByteArray? = null

    override fun load(): Session? = ciphertext?.let { codec.decrypt(it) }

    override fun save(session: Session) {
        ciphertext = codec.encrypt(session)
    }

    override fun clear() {
        ciphertext?.fill(0)
        ciphertext = null
    }

    /** Test hook: proves only ciphertext is retained. */
    fun rawBytesForTest(): ByteArray? = ciphertext?.copyOf()
}

/**
 * File-backed store. The integration layer passes a file inside
 * `Context.noBackupFilesDir` so cloud backup / device transfer can
 * never carry a session (audit §4). Writes are atomic (tmp + rename).
 */
class FileSessionStore(
    private val file: File,
    private val codec: AesGcmSessionCodec,
) : SessionStore {
    override fun load(): Session? {
        if (!file.exists()) return null
        // Capped while reading: an oversized file is corrupt by
        // definition here, never allocated whole first.
        val bytes = readFileCapped(file, IdentityLimits.MAX_SESSION_FILE_BYTES)
            ?: throw SessionCorruptException("stored session exceeds size cap")
        return codec.decrypt(bytes)
    }

    override fun save(session: Session) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(codec.encrypt(session))
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    override fun clear() {
        if (file.exists()) {
            // Best-effort overwrite before unlink; flash wear-levelling
            // means this is hygiene, not a guarantee — the Keystore key
            // is the real protection.
            runCatching {
                wipeFileCapped(file, IdentityLimits.MAX_SESSION_FILE_BYTES)
            }
            file.delete()
        }
        File(file.parentFile, file.name + ".tmp").delete()
    }
}
