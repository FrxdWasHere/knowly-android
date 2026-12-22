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
 * apps, so the defence is layered (audit §5.3): the PKCE verifier never
 * leaves the device except to the token endpoint, and that verifier is
 * the binding — GoTrue's email PKCE redirect carries only `?code=`
 * (signup/recover accept no client `state` and echo none back, unlike
 * OAuth authorize), so a code minted for another device's challenge
 * simply fails exchange against this device's verifier. A link is
 * therefore accepted only while a matching pending flow exists on this
 * device; codes are consumed exactly once, wrong-flow / reused /
 * expired links fail without touching any existing session, and no
 * reusable secret ever rides a link (fragment tokens are rejected
 * outright). If a `state` parameter ever does arrive it must still
 * match the pending flow. Verified HTTPS App Links are the primary
 * route once Fred's domain exists (blocker B3); the scheme is the
 * documented fallback.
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

    /** Consume only on an exact state match; mismatch burns nothing. */
    fun consume(state: String): PendingAuth?

    /**
     * Consume the pending flow for [flow]. Real GoTrue email redirects
     * carry no `state`, so [state] is null for them and the pending
     * flow + PKCE verifier are the binding; when a state is present it
     * must match exactly. Wrong flow or wrong state burns nothing, so
     * a hostile link cannot kill the legitimate flow (a hostile
     * code-only link can consume it, but its code then fails PKCE
     * exchange and the account stays confirmable / sign-in-able).
     */
    fun consumeForFlow(flow: AuthFlow, state: String?): PendingAuth?

    fun clear()
}

class InMemoryPendingAuthStore : PendingAuthStore {
    private var pending: PendingAuth? = null

    @Synchronized
    override fun save(pending: PendingAuth) {
        this.pending = pending
    }

    @Synchronized
    override fun consume(state: String): PendingAuth? =
        consumeMatching { current -> stateMatches(current.state, state) }

    @Synchronized
    override fun consumeForFlow(flow: AuthFlow, state: String?): PendingAuth? =
        consumeMatching { current ->
            current.flow == flow &&
                (state == null || stateMatches(current.state, state))
        }

    private fun consumeMatching(match: (PendingAuth) -> Boolean): PendingAuth? {
        val current = pending ?: return null
        // A mismatch does not consume, so a hostile link cannot burn
        // the legitimate flow by guessing.
        if (!match(current)) return null
        pending = null
        return current
    }

    private fun stateMatches(expected: String, presented: String): Boolean =
        MessageDigest.isEqual(
            expected.toByteArray(Charsets.US_ASCII),
            presented.toByteArray(Charsets.US_ASCII),
        )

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
    /**
     * How long a pending email flow stays completable on-device. This
     * must cover the email round-trip (the user may click hours
     * later), not the auth code's own lifetime — GoTrue bounds that
     * server-side (the code minted at click time lasts minutes, and
     * the email link itself expires per project settings). The
     * verifier sits encrypted in noBackup storage meanwhile.
     */
    const val DEFAULT_TTL_MS: Long = 24 * 60 * 60_000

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
        // GoTrue reports a dead email link as error/error_code/
        // error_description — in the query on the PKCE flow and in the
        // fragment on the implicit flow. Either shape is a server
        // rejection, never a code to exchange.
        val fragmentParams = parseQuery(uri.rawFragment)
        if (listOf(params, fragmentParams).any {
                it.containsKey("error") || it.containsKey("error_code") ||
                    it.containsKey("error_description")
            }
        ) {
            return CallbackResult.Rejected(CallbackRejection.SERVER_ERROR)
        }
        val code = params["code"]?.takeIf { it.isNotBlank() }
            ?: return CallbackResult.Rejected(CallbackRejection.MISSING_CODE)
        // Wrong route for the flow the shell expects: reject before
        // consuming anything, so the pending flow survives.
        if (routeFlow != expectedFlow) {
            return CallbackResult.Rejected(CallbackRejection.WRONG_FLOW)
        }
        // `state` is absent on real GoTrue email redirects (see the
        // file header); when present it must match. No pending flow
        // on this device means the link is not ours to complete.
        val state = params["state"]?.takeIf { it.isNotBlank() }
        val pending = store.consumeForFlow(expectedFlow, state)
            ?: return CallbackResult.Rejected(CallbackRejection.STATE_MISMATCH_OR_REUSED)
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
