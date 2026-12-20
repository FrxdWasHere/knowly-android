package io.github.frxdwashere.knowly.core.identity

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Android Keystore AES-256-GCM key for session ciphertext (API 26+).
 *
 * Deliberately NOT bound to biometric/PIN authentication: Knowly must
 * restore a session after process death without a prompt, and no
 * ruling asks for per-use auth. The key is non-exportable, app-scoped,
 * and excluded from backup by platform design. If the key is ever
 * invalidated (lock-screen reset, restore onto a new device), decrypt
 * fails cleanly and the repository asks for re-auth — the local
 * library is never touched.
 */
class AndroidKeystoreSessionKeyProvider(
    private val alias: String = DEFAULT_ALIAS,
) : SessionKeyProvider {

    override fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun destroy() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }

    companion object {
        const val DEFAULT_ALIAS = "knowly.session.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
