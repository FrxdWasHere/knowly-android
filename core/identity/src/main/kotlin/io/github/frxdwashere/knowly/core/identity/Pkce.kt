package io.github.frxdwashere.knowly.core.identity

import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * PKCE (S256) + state for email confirmation / password-reset links.
 *
 * Custom-scheme callbacks (`knowly://auth/...`) are hijackable by other
 * apps, so the defence is layered (audit §5.3): PKCE verifier never
 * leaves the device except to the token endpoint, a random state binds
 * the link to the flow this device started, codes are consumed exactly
 * once, wrong-flow / reused / expired links fail without touching any
 * existing session, and no reusable secret ever rides a link (fragment
 * tokens are rejected outright). Verified HTTPS App Links are the
 * primary route once Fred's domain exists (blocker B3); the scheme is
 * the documented fallback.
 */
object Pkce {
    private const val UNRESERVED =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    fun newVerifier(random: SecureRandom = SecureRandom(), length: Int = 64): String {
        require(length in 43..128) { "PKCE verifier length must be 43..128" }
        return buildString(length) {
            repeat(length) { append(UNRESERVED[random.nextInt(UNRESERVED.length)]) }
        }
    }

    fun challengeS256(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun newState(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(32).also { random.nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}

enum class AuthFlow(val pathSegment: String) {
    CALLBACK("callback"),
    RESET_PASSWORD("reset-password"),
}

/** A flow this device started; the verifier stays on-device. */
data class PendingAuth(
    val flow: AuthFlow,
    val verifier: String,
    val state: String,
    val createdAtEpochMs: Long,
) {
    override fun toString(): String = "PendingAuth(flow=$flow, verifier=<redacted>)"
}

/**
 * One-time consumption store. The production implementation persists
 * the verifier encrypted beside the session (same Keystore codec);
 * consumption deletes before returning, so a replayed link finds
 * nothing.
 */
interface PendingAuthStore {
    fun save(pending: PendingAuth)
    fun consume(state: String): PendingAuth?
    fun clear()
}

class InMemoryPendingAuthStore : PendingAuthStore {
    private var pending: PendingAuth? = null

    @Synchronized
    override fun save(pending: PendingAuth) {
        this.pending = pending
    }

    @Synchronized
    override fun consume(state: String): PendingAuth? {
        val current = pending ?: return null
        // Constant-shape compare; a mismatched state does not consume,
        // so a hostile link cannot burn the legitimate flow.
        if (!MessageDigest.isEqual(
                current.state.toByteArray(Charsets.US_ASCII),
                state.toByteArray(Charsets.US_ASCII),
            )
        ) {
            return null
        }
        pending = null
        return current
    }

    @Synchronized
    override fun clear() {
        pending = null
    }
}

data class CallbackCode(val code: String, val verifier: String, val flow: AuthFlow)

enum class CallbackRejection {
    MALFORMED_LINK,
    UNEXPECTED_ROUTE,
    FRAGMENT_TOKEN_PRESENT,
    SERVER_ERROR,
    MISSING_CODE,
    STATE_MISMATCH_OR_REUSED,
    WRONG_FLOW,
    EXPIRED,
}

sealed interface CallbackResult {
    data class Accepted(val callback: CallbackCode) : CallbackResult
    data class Rejected(val reason: CallbackRejection) : CallbackResult
}

object AuthCallbackParser {
    const val DEFAULT_TTL_MS: Long = 15 * 60_000

    /**
     * Validates an incoming auth link against the pending flow.
     * Accepted routes: `knowly://auth/callback`,
     * `knowly://auth/reset-password`, and HTTPS App Links ending in
     * `/auth/callback` or `/auth/reset-password` (host allowlisting is
     * the manifest/App-Link layer's job; state+PKCE bind the flow).
     */
    fun parse(
        link: String,
        expectedFlow: AuthFlow,
        store: PendingAuthStore,
        nowEpochMs: Long,
        ttlMs: Long = DEFAULT_TTL_MS,
    ): CallbackResult {
        val uri = runCatching { URI(link.trim()) }.getOrNull()
            ?: return CallbackResult.Rejected(CallbackRejection.MALFORMED_LINK)

        val fragment = uri.rawFragment.orEmpty()
        if (fragment.contains("access_token") || fragment.contains("refresh_token")) {
            return CallbackResult.Rejected(CallbackRejection.FRAGMENT_TOKEN_PRESENT)
        }

        val routeFlow = routeFlow(uri)
            ?: return CallbackResult.Rejected(CallbackRejection.UNEXPECTED_ROUTE)

        val params = parseQuery(uri.rawQuery)
        if (params.containsKey("error") || params.containsKey("error_description")) {
            return CallbackResult.Rejected(CallbackRejection.SERVER_ERROR)
        }
        val code = params["code"]?.takeIf { it.isNotBlank() }
            ?: return CallbackResult.Rejected(CallbackRejection.MISSING_CODE)
        val state = params["state"]?.takeIf { it.isNotBlank() }
            ?: return CallbackResult.Rejected(CallbackRejection.STATE_MISMATCH_OR_REUSED)

        val pending = store.consume(state)
            ?: return CallbackResult.Rejected(CallbackRejection.STATE_MISMATCH_OR_REUSED)
        if (pending.flow != expectedFlow || routeFlow != expectedFlow) {
            return CallbackResult.Rejected(CallbackRejection.WRONG_FLOW)
        }
        if (nowEpochMs - pending.createdAtEpochMs > ttlMs) {
            return CallbackResult.Rejected(CallbackRejection.EXPIRED)
        }
        return CallbackResult.Accepted(
            CallbackCode(code = code, verifier = pending.verifier, flow = pending.flow),
        )
    }

    internal fun routeFlow(uri: URI): AuthFlow? {
        val path = uri.path.orEmpty().trimEnd('/')
        return when {
            uri.scheme == "knowly" && uri.host == "auth" ->
                AuthFlow.entries.firstOrNull { path == "/${it.pathSegment}" }
            uri.scheme == "https" ->
                AuthFlow.entries.firstOrNull { path.endsWith("/auth/${it.pathSegment}") }
            else -> null
        }
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            key to value
        }.toMap()
    }
}

/** Redirect targets handed to the auth server; allowlisted dashboard-side (B3). */
object AuthRedirects {
    const val CALLBACK = "knowly://auth/callback"
    const val RESET_PASSWORD = "knowly://auth/reset-password"

    fun forFlow(flow: AuthFlow): String = when (flow) {
        AuthFlow.CALLBACK -> CALLBACK
        AuthFlow.RESET_PASSWORD -> RESET_PASSWORD
    }
}

/**
 * Route-only deep-link classification for the Activity layer: which
 * auth flow (if any) an incoming `knowly://auth/...` link belongs to,
 * without extracting or logging the one-time code. The Activity hands
 * the full link to `IdentityRepository.handleAuthLink(link, flow)`;
 * state + PKCE validation happens there, never in routing.
 */
object AuthDeepLinkRouter {
    fun flowFor(link: String?): AuthFlow? {
        if (link.isNullOrBlank()) return null
        val uri = runCatching { URI(link.trim()) }.getOrNull() ?: return null
        return AuthCallbackParser.routeFlow(uri)
    }
}
